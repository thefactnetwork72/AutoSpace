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
                            try {
                                normalizeWavToPcm16(temp)
                            } catch (error: Exception) {
                                finishWithError(error.message ?: "Could not convert narration to PCM audio.")
                                return
                            }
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
                                finishWithFile(temp, tts)
                                return
                            }

                            val adjusted = (speechRate.toDouble() * duration / targetSeconds).toFloat().coerceIn(0.35f, 1.15f)
                            if (abs(adjusted - speechRate) < 0.015f) {
                                // The TTS engine reached its rate limit; fit the final PCM take during finalization.
                                finishWithFile(temp, tts)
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

    /**
     * Reads the actual RIFF chunks (TTS engines may add metadata before "data")
     * and converts PCM/IEEE-float WAV variants to a canonical signed PCM-16 WAV.
     */
    private fun normalizeWavToPcm16(file: File) {
        val bytes = file.readBytes()
        require(bytes.size >= 44) { "Generated narration WAV is incomplete." }
        fun tag(offset: Int) = String(bytes, offset, 4, Charsets.US_ASCII)
        fun u16(offset: Int): Int =
            (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
        fun u32(offset: Int): Long =
            (bytes[offset].toLong() and 0xff) or
                ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                ((bytes[offset + 2].toLong() and 0xff) shl 16) or
                ((bytes[offset + 3].toLong() and 0xff) shl 24)

        require(tag(0) == "RIFF" && tag(8) == "WAVE") { "Unsupported narration audio container. Expected WAV." }
        var cursor = 12
        var fmtOffset = -1
        var fmtSize = 0
        var dataOffset = -1
        var dataSize = 0
        while (cursor + 8 <= bytes.size) {
            val chunkSizeLong = u32(cursor + 4)
            if (chunkSizeLong > Int.MAX_VALUE) break
            val chunkSize = chunkSizeLong.toInt()
            val body = cursor + 8
            if (chunkSize < 0 || body.toLong() + chunkSize > bytes.size) break
            when (tag(cursor)) {
                "fmt " -> { fmtOffset = body; fmtSize = chunkSize }
                "data" -> { dataOffset = body; dataSize = chunkSize }
            }
            cursor = body + chunkSize + (chunkSize and 1)
        }
        require(fmtOffset >= 0 && fmtSize >= 16 && dataOffset >= 0 && dataSize > 0) {
            "Narration WAV is missing its format or audio-data chunk."
        }

        var encoding = u16(fmtOffset)
        val channels = u16(fmtOffset + 2)
        val sampleRate = u32(fmtOffset + 4)
        val blockAlign = u16(fmtOffset + 12)
        val bitsPerSample = u16(fmtOffset + 14)
        if (encoding == 0xfffe && fmtSize >= 40) {
            // WAVE_FORMAT_EXTENSIBLE: the first WORD of SubFormat GUID is the codec tag.
            encoding = u16(fmtOffset + 24)
        }
        require(channels in 1..2 && sampleRate in 8_000L..192_000L && blockAlign > 0) {
            "Unsupported narration WAV channel count or sample rate."
        }
        require(encoding == 1 || encoding == 3) {
            "Unsupported narration WAV encoding ($encoding). Expected PCM or IEEE-float audio."
        }
        require(
            (encoding == 1 && bitsPerSample in listOf(8, 16, 24, 32)) ||
                (encoding == 3 && bitsPerSample in listOf(32, 64))
        ) { "Unsupported narration sample format: $bitsPerSample-bit encoding $encoding." }

        val bytesPerSample = bitsPerSample / 8
        require(blockAlign >= channels * bytesPerSample && dataSize % blockAlign == 0) {
            "Invalid narration WAV frame alignment."
        }
        val frames = dataSize / blockAlign
        val pcm = ByteArray(frames * channels * 2)
        var out = 0
        fun sampleToFloat(offset: Int): Double {
            return if (encoding == 3) {
                if (bitsPerSample == 32) {
                    java.lang.Float.intBitsToFloat(
                        (bytes[offset].toInt() and 0xff) or
                            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
                            ((bytes[offset + 3].toInt() and 0xff) shl 24)
                    ).toDouble()
                } else {
                    val bits = java.lang.Long.reverseBytes(
                        java.nio.ByteBuffer.wrap(bytes, offset, 8).order(java.nio.ByteOrder.BIG_ENDIAN).long
                    )
                    java.lang.Double.longBitsToDouble(bits)
                }
            } else {
                when (bitsPerSample) {
                    8 -> ((bytes[offset].toInt() and 0xff) - 128) / 128.0
                    16 -> {
                        val value = (bytes[offset].toInt() and 0xff) or
                            ((bytes[offset + 1].toInt() and 0xff) shl 8)
                        value.toShort().toDouble() / 32768.0
                    }
                    24 -> {
                        var value = (bytes[offset].toInt() and 0xff) or
                            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
                            ((bytes[offset + 2].toInt() and 0xff) shl 16)
                        if ((value and 0x800000) != 0) value = value or -0x1000000
                        value / 8388608.0
                    }
                    else -> {
                        val value = (bytes[offset].toLong() and 0xff) or
                            ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                            ((bytes[offset + 2].toLong() and 0xff) shl 16) or
                            ((bytes[offset + 3].toLong() and 0xff) shl 24)
                        value.toInt().toDouble() / 2147483648.0
                    }
                }
            }
        }
        for (frame in 0 until frames) {
            for (channel in 0 until channels) {
                val sourceOffset = dataOffset + frame * blockAlign + channel * bytesPerSample
                val value = sampleToFloat(sourceOffset).let { if (it.isFinite()) it else 0.0 }
                    .coerceIn(-1.0, 1.0)
                val pcmValue = (value * if (value < 0) 32768.0 else 32767.0).toInt()
                    .coerceIn(-32768, 32767)
                pcm[out++] = (pcmValue and 0xff).toByte()
                pcm[out++] = ((pcmValue ushr 8) and 0xff).toByte()
            }
        }

        val output = java.io.ByteArrayOutputStream(44 + pcm.size)
        fun writeAscii(value: String) = output.write(value.toByteArray(Charsets.US_ASCII))
        fun writeLe16(value: Int) {
            output.write(value and 0xff)
            output.write((value ushr 8) and 0xff)
        }
        fun writeLe32(value: Long) {
            repeat(4) { shift -> output.write(((value ushr (8 * shift)) and 0xffL).toInt()) }
        }
        val outBlockAlign = channels * 2
        writeAscii("RIFF")
        writeLe32(36L + pcm.size)
        writeAscii("WAVEfmt ")
        writeLe32(16)
        writeLe16(1)
        writeLe16(channels)
        writeLe32(sampleRate)
        writeLe32(sampleRate * outBlockAlign)
        writeLe16(outBlockAlign)
        writeLe16(16)
        writeAscii("data")
        writeLe32(pcm.size.toLong())
        output.write(pcm)
        file.writeBytes(output.toByteArray())
    }

    private fun wavDurationSeconds(file: File): Double? {
        if (!file.exists() || file.length() <= 44L) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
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
                if (tag(0) != "RIFF" || tag(8) != "WAVE") return@use null
                var cursor = 12L
                var byteRate = 0L
                var dataSize = 0L
                while (cursor + 8L <= raf.length()) {
                    val chunkTag = tag(cursor)
                    val chunkSize = readLeInt(cursor + 4L)
                    if (chunkSize < 0L || cursor + 8L + chunkSize > raf.length()) break
                    if (chunkTag == "fmt " && chunkSize >= 16L) byteRate = readLeInt(cursor + 12L)
                    if (chunkTag == "data") { dataSize = chunkSize; break }
                    cursor += 8L + chunkSize + (chunkSize and 1L)
                }
                if (byteRate <= 0L || dataSize <= 0L) null else dataSize.toDouble() / byteRate
            }
        }.getOrNull()
    }

    /**
     * The input is normalized to canonical PCM-16 above. Adjusting its playback
     * sample rate is retained as the final fallback when device TTS cannot hit 30s.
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
            fun readLeShort(offset: Long): Int {
                raf.seek(offset)
                return (raf.read() and 0xff) or ((raf.read() and 0xff) shl 8)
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
                if (chunkTag == "data") { dataSize = chunkSize; break }
                cursor += 8L + chunkSize + (chunkSize and 1L)
            }
            require(formatOffset >= 0L && dataSize > 0L) { "Narration WAV has no audio data." }
            // Read WORD fields as 16-bit values. Reading four bytes here
            // accidentally included the adjacent channel/byte-rate fields,
            // causing valid PCM16 WAV files to fail normalization.
            require(readLeShort(formatOffset) == 1 && readLeShort(formatOffset + 14L) == 16) {
                "Narration audio normalization failed: expected PCM 16-bit WAV."
            }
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
