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
                                try {
                                    temp.copyTo(output, overwrite = true)
                                    padWavTo30Seconds(output)
                                    temp.delete()
                                    tts.shutdown()
                                    if (continuation.isActive) continuation.resume(output)
                                } catch (error: Exception) {
                                    finishWithError(error.message ?: "Could not finalize narration audio.")
                                }
                                return
                            }

                            if (attempt >= maxAttempts) {
                                // Keep the final take only when it is close enough to avoid a large silent tail.
                                if (duration >= 27.5 && duration < 30.0) {
                                    runCatching {
                                        temp.copyTo(output, overwrite = true)
                                        padWavTo30Seconds(output)
                                    }.onSuccess {
                                        tts.shutdown()
                                        if (continuation.isActive) continuation.resume(output)
                                    }.onFailure {
                                        finishWithError(it.message ?: "Could not finalize narration audio.")
                                    }
                                } else {
                                    finishWithError("Could not fit the voice-over to 30 seconds. Try generating a slightly shorter or longer narration.")
                                }
                                return
                            }

                            val adjusted = (speechRate.toDouble() * duration / targetSeconds).toFloat().coerceIn(0.35f, 1.15f)
                            if (abs(adjusted - speechRate) < 0.015f) {
                                finishWithError("Could not synchronize the voice-over to the 30-second video.")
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

    /** Adds only trailing digital silence so the audio stream ends with the 30s video. */
    private fun padWavTo30Seconds(file: File) {
        RandomAccessFile(file, "rw").use { raf ->
            if (raf.length() < 44L) return
            val header = ByteArray(44)
            raf.seek(0)
            raf.readFully(header)
            val byteRate = (header[28].toLong() and 0xff) or
                ((header[29].toLong() and 0xff) shl 8) or
                ((header[30].toLong() and 0xff) shl 16) or
                ((header[31].toLong() and 0xff) shl 24)
            if (byteRate <= 0L) return
            val targetLength = 44L + byteRate * 30L
            if (raf.length() >= targetLength) return
            val originalLength = raf.length()
            raf.setLength(targetLength)
            raf.seek(targetLength - 1)
            raf.write(0)
            val dataSize = (targetLength - 44L).toInt()
            val riffSize = (targetLength - 8L).toInt()
            for (i in 0..3) {
                header[40 + i] = ((dataSize ushr (8 * i)) and 0xff).toByte()
                header[4 + i] = ((riffSize ushr (8 * i)) and 0xff).toByte()
            }
            raf.seek(0)
            raf.write(header)
            if (originalLength > targetLength) raf.setLength(targetLength)
        }
    }
}
