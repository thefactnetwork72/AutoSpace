package com.myspace.app.media

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

/**
 * Synthesizes the complete narration and adaptively adjusts TTS speech rate so
 * spoken audio fills the 30-second video instead of ending early.
 */
@Singleton
class NarrationGenerator @Inject constructor() {
    suspend fun create(context: Context, text: String, output: File, languageTag: String): File =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                var engine: TextToSpeech? = null
                var speechRate = 0.9f
                var attempt = 0
                var activeId = ""
                var activeFile: File? = null
                val targetSeconds = 29.65
                val maxAttempts = 5

                fun finishWithError(message: String) {
                    engine?.shutdown()
                    activeFile?.delete()
                    if (continuation.isActive) {
                        continuation.resumeWithException(IllegalStateException(message))
                    }
                }

                fun finishWithFile(source: File, tts: TextToSpeech) {
                    try {
                        source.copyTo(output, overwrite = true)
                        fitWavTo30Seconds(output)
                        source.delete()
                        tts.shutdown()
                        if (continuation.isActive) continuation.resume(output)
                    } catch (error: Exception) {
                        finishWithError(error.message ?: "Could not finalize narration audio.")
                    }
                }

                lateinit var synthesize: () -> Unit
                synthesize = {
                    if (!continuation.isActive) {
                        engine?.shutdown()
                    } else {
                        attempt++
                        activeId = UUID.randomUUID().toString()
                        val temp = File(context.cacheDir, "my_space_voice_$activeId.wav")
                        activeFile = temp
                        temp.delete()
                        val tts = engine
                        if (tts == null) {
                            finishWithError("Text-to-speech engine is unavailable.")
                        } else {
                            tts.setSpeechRate(speechRate)
                            val result = tts.synthesizeToFile(text, Bundle(), temp, activeId)
                            if (result == TextToSpeech.ERROR) {
                                finishWithError("Could not synthesize narration audio.")
                            }
                        }
                    }
                }

                engine = TextToSpeech(context) { status ->
                    if (!continuation.isActive) {
                        engine?.shutdown()
                        return@TextToSpeech
                    }
                    if (status != TextToSpeech.SUCCESS) {
                        finishWithError("Text-to-speech initialization failed.")
                        return@TextToSpeech
                    }
                    val tts = engine ?: return@TextToSpeech
                    val locale = Locale.forLanguageTag(languageTag)
                    val languageStatus = tts.setLanguage(locale)
                    if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                        languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        finishWithError("The selected $languageTag voice is not installed. Install its voice data in Android Text-to-Speech settings.")
                        return@TextToSpeech
                    }

                    tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) = Unit

                        override fun onDone(id: String?) {
                            if (id != activeId || !continuation.isActive) return
                            val temp = activeFile ?: return
                            val duration = wavDurationSeconds(temp)
                            if (duration == null || duration <= 0.0) {
                                finishWithError("Could not measure the generated voice-over duration.")
                                return
                            }

                            if (duration in 29.0..30.0) {
                                finishWithFile(temp, tts)
                                return
                            }

                            if (attempt >= maxAttempts) {
                                // Do not fail the whole video when device TTS cannot hit the target rate.
                                finalizeTake(temp, output, tts)
                                return
                            }

                            val adjusted = (speechRate.toDouble() * duration / targetSeconds).toFloat().coerceIn(0.35f, 1.15f)
                            if (abs(adjusted - speechRate) < 0.015f) {
                                // The TTS engine reached its rate limit; fit the final PCM take during finalization.
                                finalizeTake(temp, output, tts)
                            } else {
                                speechRate = adjusted
                                synthesize()
                            }
                        }

                        @Deprecated("Deprecated in Android")
                        override fun onError(id: String?) {
                            if (id == activeId) finishWithError("Narration generation failed.")
                        }

                        override fun onError(id: String?, errorCode: Int) {
                            if (id == activeId) finishWithError("Narration generation failed ($errorCode).")
                        }
                    })
                    output.parentFile?.mkdirs()
                    synthesize()
                }

                continuation.invokeOnCancellation {
                    engine?.shutdown()
                    activeFile?.delete()
                }
            }
        }

    private fun wavDurationSeconds(file: File): Double? {
        if (!file.exists() || file.length() <= 44L) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(44)
                raf.readFully(header)
                val byteRate = (header[28].toLong() and 0xff) or
                    ((header[29].toLong() and 0xff) shl 8) or
                    ((header[30].toLong() and 0xff) shl 16) or
                    ((header[31].toLong() and 0xff) shl 24)
                if (byteRate <= 0L) null else (file.length() - 44L).toDouble() / byteRate
            }
        }.getOrNull()
    }

    /**
     * Fits PCM WAV playback duration to 30 seconds by updating WAV sample-rate
     * metadata. This preserves every spoken sample and avoids a silent tail or
     * failure when a device TTS engine cannot reach the requested speech rate.
     */
    private fun fitWavTo30Seconds(file: File) {
        RandomAccessFile(file, "rw").use { raf ->
            require(raf.length() >= 44L) { "Generated narration WAV is incomplete." }
            fun readLeInt(offset: Long): Long {
                raf.seek(offset)
                return (raf.read() and 0xff).toLong() or
                    ((raf.read() and 0xff).toLong() shl 8) or
                    ((raf.read() and 0xff).toLong() shl 16) or
                    ((raf.read() and 0xff).toLong() shl 24)
            }
            fun tag(offset: Long): String {
                raf.seek(offset)
                return buildString { repeat(4) { append(raf.read().toChar()) } }
            }

            require(tag(0) == "RIFF" && tag(8) == "WAVE") { "Unsupported narration audio format." }
            var cursor = 12L
            var formatOffset = -1L
            var dataSize = -1L
            while (cursor + 8L <= raf.length()) {
                val chunkTag = tag(cursor)
                val chunkSize = readLeInt(cursor + 4L)
                if (chunkSize < 0L || cursor + 8L + chunkSize > raf.length()) break
                if (chunkTag == "fmt " && chunkSize >= 16L) formatOffset = cursor + 8L
                if (chunkTag == "data") dataSize = chunkSize
                cursor += 8L + chunkSize + (chunkSize and 1L)
            }
            require(formatOffset >= 0L && dataSize > 0L) { "Narration WAV has no audio data." }
            require(readLeInt(formatOffset) == 1L) { "Only PCM narration audio is supported for synchronization." }
            val blockAlign = readLeInt(formatOffset + 12L)
            require(blockAlign > 0L) { "Invalid narration WAV format." }
            val newSampleRate = (dataSize.toDouble() / 30.0 / blockAlign).toLong()
            require(newSampleRate in 8_000L..96_000L) {
                "Narration length is too far from 30 seconds. Please regenerate the story."
            }
            val newByteRate = newSampleRate * blockAlign
            fun writeLeInt(offset: Long, value: Long) {
                raf.seek(offset)
                repeat(4) { shift -> raf.write(((value ushr (8 * shift)) and 0xffL).toInt()) }
            }
            writeLeInt(formatOffset + 4L, newSampleRate)
            writeLeInt(formatOffset + 8L, newByteRate)
        }
    }
}
