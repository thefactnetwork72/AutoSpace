package com.myspace.app.media

import android.content.Context
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Offline Hindi grapheme-to-phoneme bridge backed by eSpeak-NG.
 * eSpeak data is unpacked once into app-private storage; no extra app is needed.
 */
internal class EspeakHindiBridge(private val context: Context) : AutoCloseable {
    companion object {
        init { System.loadLibrary("kitten_espeak") }
        private const val DATA_ASSET = "espeak-ng-data.zip"
    }

    @Volatile private var initialized = false

    private external fun nativeInitialize(dataParent: String, voiceName: String): Boolean
    private external fun nativePhonemize(text: String): String?
    private external fun nativeShutdown()

    @Synchronized
    fun initialize() {
        if (initialized) return
        val dataDirectory = File(context.filesDir, "espeak-ng-data")
        val marker = File(dataDirectory, "phontab")
        if (!marker.isFile || marker.length() == 0L) {
            extractData(dataDirectory)
        }
        check(marker.isFile && marker.length() > 0L) {
            "Hindi phonemizer data is missing. Reinstall or update AutoSpace."
        }
        check(nativeInitialize(context.filesDir.absolutePath, "hi")) {
            "eSpeak-NG could not initialize the Hindi phonemizer."
        }
        initialized = true
    }

    @Synchronized
    fun phonemize(text: String): String {
        require(text.isNotBlank()) { "Narration text is empty." }
        if (!initialized) initialize()
        return nativePhonemize(text)?.trim()?.takeIf(String::isNotBlank)
            ?: error("Hindi phonemizer returned no phonemes.")
    }

    private fun extractData(destination: File) {
        destination.deleteRecursively()
        check(destination.mkdirs()) { "Could not create Hindi phonemizer data directory." }
        try {
            context.assets.open(DATA_ASSET).use { raw ->
                ZipInputStream(raw.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val relativeName = entry.name.removePrefix("espeak-ng-data/").trimEnd('/')
                        if (relativeName.isBlank()) {
                            zip.closeEntry()
                            continue
                        }
                        val output = File(destination, relativeName).canonicalFile
                        check(output.path.startsWith(destination.canonicalPath + File.separator) ||
                            output == destination.canonicalFile) { "Invalid eSpeak data archive path." }
                        if (entry.isDirectory) {
                            check(output.mkdirs() || output.isDirectory) { "Could not unpack phonemizer data." }
                        } else {
                            output.parentFile?.let { check(it.mkdirs() || it.isDirectory) }
                            output.outputStream().buffered().use { zip.copyTo(it) }
                        }
                        zip.closeEntry()
                    }
                }
            }
        } catch (error: Exception) {
            destination.deleteRecursively()
            throw IllegalStateException("Could not install offline Hindi phonemizer data.", error)
        }
    }

    @Synchronized
    override fun close() {
        if (initialized) {
            nativeShutdown()
            initialized = false
        }
    }
}
