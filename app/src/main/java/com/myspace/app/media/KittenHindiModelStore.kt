package com.myspace.app.media

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Downloads and verifies the official Hindi-only Kitten TTS 2 Nano runtime assets.
 *
 * This class deliberately does not report the model as ready until all three
 * required files are present and validated. Phonemizer/G2P assets and inference
 * are separate integration steps; downloading weights alone is not TTS.
 */
class KittenHindiModelStore(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.MINUTES)
        .callTimeout(4, TimeUnit.MINUTES)
        .build()
) {
    data class Assets(
        val model: File,
        val voices: File,
        val vocabulary: File
    )

    data class DownloadProgress(
        val assetName: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    )

    suspend fun ensureDownloaded(
        context: Context,
        onProgress: (DownloadProgress) -> Unit = {}
    ): Assets = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "tts/kitten-hi").apply {
            if (!exists() && !mkdirs()) error("Could not create Hindi voice model directory.")
        }

        val model = download(
            directory = directory,
            fileName = MODEL_FILE,
            url = "$MODEL_BASE/$MODEL_FILE",
            expectedSha256 = MODEL_SHA256,
            minBytes = 10_000_000L,
            onProgress = onProgress
        )
        val voices = download(
            directory = directory,
            fileName = VOICES_FILE,
            url = "$MODEL_BASE/$VOICES_FILE",
            expectedSha256 = null,
            minBytes = 1_000_000L,
            onProgress = onProgress
        )
        val vocabulary = download(
            directory = directory,
            fileName = VOCAB_FILE,
            url = "$MODEL_BASE/$VOCAB_FILE",
            expectedSha256 = null,
            minBytes = 500L,
            onProgress = onProgress
        )

        require(isZipFile(voices)) { "Hindi voice pack is corrupt. Please retry its download." }
        require(vocabulary.readText(Charsets.UTF_8).trim().let {
            it.startsWith("{") && it.endsWith("}")
        }) { "Hindi phoneme vocabulary is invalid. Please retry its download." }

        Assets(model, voices, vocabulary)
    }

    fun isInstalled(context: Context): Boolean {
        val directory = File(context.filesDir, "tts/kitten-hi")
        val model = File(directory, MODEL_FILE)
        val voices = File(directory, VOICES_FILE)
        val vocabulary = File(directory, VOCAB_FILE)
        return model.isFile && model.length() >= 10_000_000L &&
            sha256(model).equals(MODEL_SHA256, ignoreCase = true) &&
            isZipFile(voices) && voices.length() >= 1_000_000L &&
            vocabulary.isFile && vocabulary.length() >= 500L
    }

    private fun download(
        directory: File,
        fileName: String,
        url: String,
        expectedSha256: String?,
        minBytes: Long,
        onProgress: (DownloadProgress) -> Unit
    ): File {
        val target = File(directory, fileName)
        if (target.isFile && target.length() >= minBytes &&
            (expectedSha256 == null || sha256(target).equals(expectedSha256, true))
        ) return target

        target.delete()
        val partial = File(directory, "$fileName.download")
        partial.delete()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AutoSpace-Android/1.0")
            .build()

        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) {
                "Could not download $fileName (HTTP ${response.code}). Please check your internet connection."
            }
            val body = response.body ?: error("The download for $fileName was empty.")
            val total = body.contentLength()
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            body.byteStream().use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        onProgress(DownloadProgress(fileName, downloaded, total))
                    }
                    output.fd.sync()
                }
            }
            check(downloaded >= minBytes) {
                "The downloaded $fileName file is incomplete ($downloaded bytes)."
            }
            if (expectedSha256 != null) {
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                check(actual.equals(expectedSha256, ignoreCase = true)) {
                    "The $fileName checksum did not match. The incomplete file was rejected."
                }
            }
        }

        check(partial.renameTo(target)) {
            partial.delete()
            "Could not save the downloaded Hindi voice model."
        }
        return target
    }

    private fun isZipFile(file: File): Boolean = runCatching {
        ZipFile(file).use { zip -> zip.entries().hasMoreElements() }
    }.getOrDefault(false)

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val MODEL_BASE = "https://huggingface.co/KittenML/kitten-tts-2-nano/resolve/main"
        const val MODEL_FILE = "kitten_tts_2_nano_hi.onnx"
        const val VOICES_FILE = "voices_hi.npz"
        const val VOCAB_FILE = "vocab.json"
        const val MODEL_SHA256 = "6345d5d67974741e7e6c60f3e90bb0df0785ee759c439150755f32b5c7e138b3"
    }
}
