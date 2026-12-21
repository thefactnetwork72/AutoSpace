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
    suspend fun create(context: Context, text: String, output: File, languageTag: String, engineId: String, musicFile: File, kittenVoice: String = "vikram"): File =
        if (engineId == "kitten_hindi") {
            withContext(Dispatchers.IO) {
                val temporary = File(context.cacheDir, "kitten_hindi_${UUID.randomUUID()}.wav")
                try {
                    val assets = KittenHindiModelStore().ensureDownloaded(context)
                    EspeakHindiBridge(context).use { phonemizer ->
                        phonemizer.initialize()
                        val phonemes = phonemizer.phonemize(text)
                        // Probe once, then let Kitten adjust its own speaking rate.
                        // Resampling a short voice track to 30 seconds would lower pitch
                        // and make the narration sound unnaturally slow.
                        KittenHindiOnnx(assets, kittenVoice, speed = 1.0f).use { probe ->
                            probe.synthesizePhonemes(phonemes, temporary)
                        }
                        val probeDuration = wavDurationSeconds(temporary)
                            ?: error("Could not measure the generated Hindi narration.")
                        require(probeDuration in 15.0..59.5) {
                            "This narration cannot naturally fit 30 seconds at Kitten's supported speed. Adjust the story length and try again."
                        }

                        var speed = (probeDuration / 29.75).toFloat().coerceIn(0.5f, 2.0f)
                        var matched = false
                        for (attempt in 0 until 3) {
                            KittenHindiOnnx(assets, kittenVoice, speed = speed).use { model ->
                                model.synthesizePhonemes(phonemes, temporary)
                            }
                            val actualDuration = wavDurationSeconds(temporary)
                                ?: error("Could not measure the adjusted Hindi narration.")
                            if (actualDuration in 29.5..30.0) {
                                matched = true
                                break
                            }
                            speed = (speed * actualDuration / 29.75).toFloat().coerceIn(0.5f, 2.0f)
                        }
                        val finalDuration = wavDurationSeconds(temporary)
                        require(matched || finalDuration != null && finalDuration in 29.5..30.0) {
                            "Kitten Hindi could not match the narration to 30 seconds without distorting speech. Adjust the story length and try again."
                        }
                    }
                    output.parentFile?.mkdirs()
                    temporary.copyTo(output, overwrite = true)
                    fitWavTo30Seconds(output, musicFile)
                    output
                } finally {
                    temporary.delete()
                }
            }
        } else withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                var engine: TextToSpeech? = null
                var speechRate = 0.85f
                var attempt = 0
                var activeId = ""
                var activeFile: File? = null
                val targetSeconds = 29.75
                val maxAttempts = 16

                fun finishWithError(message: String) {
                    engine?.shutdown()
                    activeFile?.delete()
                    if (continuation.isActive) {
                        continuation.resumeWithException(IllegalStateException(message))
                    }
                }

                fun finishWithFile(source: File, tts: TextToSpeech) {
                    try {
                        val sourceDuration = wavDurationSeconds(source)
                        require(sourceDuration != null && sourceDuration in 29.5..30.0) {
                            "Could not fit the complete narration to 30 seconds. Please retry or shorten the story slightly."
                        }
                        source.copyTo(output, overwrite = true)
                        fitWavTo30Seconds(output, musicFile)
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

                engine = TextToSpeech(context, { status ->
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

                    // Never silently switch engines: only use a voice belonging to the selected provider.
                    val matchingVoices = tts.voices.orEmpty()
                        .filter { it.locale.language.equals(locale.language, ignoreCase = true) }
                    val selectedVoice = matchingVoices
                        .filter { it.isNetworkConnectionRequired }
                        .maxByOrNull { it.quality }
                        ?: run {
                            finishWithError("No online ${locale.language} voice is available in the Android Text-to-Speech engine. Enable a network voice in Android TTS settings.")
                            return@TextToSpeech
                        }
                    val voiceResult = tts.setVoice(selectedVoice)
                    if (voiceResult == TextToSpeech.ERROR) {
                        finishWithError("The selected narration voice could not be activated.")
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

                            if (duration in 29.5..30.0) {
                                finishWithFile(temp, tts)
                                return
                            }

                            if (attempt >= maxAttempts) {
                                finishWithError("The complete narration could not be adjusted to the 30-second timeline. Please retry or shorten the story slightly.")
                                return
                            }

                            val adjusted = (speechRate.toDouble() * duration / targetSeconds).toFloat().coerceIn(0.25f, 2.0f)
                            if (abs(adjusted - speechRate) < 0.005f) {
                                finishWithError("This device voice cannot match the narration to 30 seconds. Try another online Hindi TTS voice in Android settings.")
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
                })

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
     * Keeps the original sample rate and pitch. The narration is padded with
     * silence or safely trimmed to exactly 30 seconds instead of changing WAV
     * sample-rate metadata (which changes playback speed and pitch).
     */
    private fun fitWavTo30Seconds(file: File, musicFile: File) {
        RandomAccessFile(file, "rw").use { raf ->
            require(raf.length() >= 44L) { "Generated narration WAV is incomplete." }
            fun readLe16(offset: Long): Int {
                raf.seek(offset)
                val lo = raf.read()
                val hi = raf.read()
                require(lo >= 0 && hi >= 0) { "Narration WAV header is incomplete." }
                return lo or (hi shl 8)
            }
            fun readLe32(offset: Long): Long {
                raf.seek(offset)
                var value = 0L
                repeat(4) { shift ->
                    val byte = raf.read()
                    require(byte >= 0) { "Narration WAV header is incomplete." }
                    value = value or (byte.toLong() shl (8 * shift))
                }
                return value
            }
            fun writeLe32(offset: Long, value: Long) {
                raf.seek(offset)
                repeat(4) { shift ->
                    raf.write(((value ushr (8 * shift)) and 0xffL).toInt())
                }
            }
            fun tag(offset: Long): String {
                raf.seek(offset)
                return buildString {
                    repeat(4) {
                        val byte = raf.read()
                        require(byte >= 0) { "Narration WAV header is incomplete." }
                        append(byte.toChar())
                    }
                }
            }

            require(tag(0) == "RIFF" && tag(8) == "WAVE") {
                "Unsupported narration audio format. Expected WAV."
            }
            // normalizeWavToPcm16() writes a canonical 44-byte PCM WAV.
            require(tag(12) == "fmt " && readLe32(16) == 16L && tag(36) == "data") {
                "Narration audio normalization failed: invalid PCM WAV header."
            }
            require(readLe16(20) == 1 && readLe16(34) == 16) {
                "Narration audio normalization failed: expected PCM 16-bit WAV."
            }
            val channels = readLe16(22)
            val sampleRate = readLe32(24)
            val blockAlign = readLe16(32)
            val dataSize = readLe32(40)
            require(channels in 1..2 && sampleRate in 8_000L..192_000L &&
                blockAlign == channels * 2 && dataSize >= 0L &&
                dataSize % blockAlign == 0L && 44L + dataSize <= raf.length()
            ) { "Narration audio has an invalid PCM format or data length." }

            val targetDataSize = sampleRate * 30L * blockAlign
            require(targetDataSize <= Int.MAX_VALUE.toLong() - 44L) {
                "Narration audio is too large to fit the 30-second video."
            }
            val minimumDataSize = sampleRate * 29L * blockAlign
            require(dataSize >= minimumDataSize && dataSize <= targetDataSize) {
                "Narration duration is outside the supported 29–30 second range. No silence or substitute audio will be added."
            }
            val sourceBytes = ByteArray(dataSize.toInt())
            raf.seek(44L)
            raf.readFully(sourceBytes)
            val sourceFrames = dataSize / blockAlign
            val targetFrames = targetDataSize / blockAlign
            require(sourceFrames > 0L && targetFrames > 0L) {
                "Narration contains no audio samples."
            }
            // Stretch the complete generated narration very slightly to exactly 30 seconds.
            // This preserves speech content without inserting silence or substitute audio.
            val pcm = ByteArray(targetDataSize.toInt())
            for (frame in 0 until targetFrames.toInt()) {
                val position = if (targetFrames <= 1L) 0.0 else
                    frame.toDouble() * (sourceFrames - 1L).toDouble() / (targetFrames - 1L).toDouble()
                val first = position.toInt().coerceIn(0, sourceFrames.toInt() - 1)
                val second = (first + 1).coerceAtMost(sourceFrames.toInt() - 1)
                val fraction = position - first
                for (channel in 0 until channels) {
                    fun sample(sourceFrame: Int): Double {
                        val offset = sourceFrame * blockAlign + channel * 2
                        val value = (sourceBytes[offset].toInt() and 0xff) or
                            ((sourceBytes[offset + 1].toInt() and 0xff) shl 8)
                        return value.toShort().toDouble()
                    }
                    val value = (sample(first) * (1.0 - fraction) + sample(second) * fraction)
                        .toInt().coerceIn(-32768, 32767)
                    val offset = frame * blockAlign + channel * 2
                    pcm[offset] = (value and 0xff).toByte()
                    pcm[offset + 1] = ((value ushr 8) and 0xff).toByte()
                }
            }
            raf.setLength(44L + targetDataSize)
            writeLe32(4, 36L + targetDataSize)
            writeLe32(40, targetDataSize)

            // Mix a 30-second Web Audio API track generated in an isolated WebView.
            require(musicFile.exists() && musicFile.length() >= 44L) {
                "Web Audio background music was not generated."
            }
            val musicBytes = musicFile.readBytes()
            fun musicU16(offset: Int): Int =
                (musicBytes[offset].toInt() and 0xff) or ((musicBytes[offset + 1].toInt() and 0xff) shl 8)
            fun musicU32(offset: Int): Long =
                (musicBytes[offset].toLong() and 0xff) or
                    ((musicBytes[offset + 1].toLong() and 0xff) shl 8) or
                    ((musicBytes[offset + 2].toLong() and 0xff) shl 16) or
                    ((musicBytes[offset + 3].toLong() and 0xff) shl 24)
            require(String(musicBytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
                String(musicBytes, 8, 4, Charsets.US_ASCII) == "WAVE" &&
                musicU16(20) == 1 && musicU16(22) == 1 && musicU16(34) == 16
            ) { "Web Audio music must be mono PCM-16 WAV." }
            val musicRate = musicU32(24).toInt()
            val musicSize = musicU32(40).toInt()
            require(musicRate in 8_000..48_000 && musicSize > 0 && 44L + musicSize <= musicBytes.size) {
                "Web Audio music file is invalid."
            }
            // Mix directly into the stretched PCM buffer created above.
            // Re-reading the file here would discard the stretched samples because
            // they have not yet been written to disk.
            val frames = targetDataSize / blockAlign
            val musicFrames = musicSize / 2
            for (frame in 0 until frames.toInt()) {
                val sourcePosition = frame.toDouble() * musicRate.toDouble() / sampleRate.toDouble()
                val sourceIndex = sourcePosition.toInt().coerceIn(0, musicFrames - 1)
                val nextIndex = (sourceIndex + 1).coerceAtMost(musicFrames - 1)
                fun musicSample(index: Int): Double {
                    val offset = 44 + index * 2
                    val value = (musicBytes[offset].toInt() and 0xff) or
                        ((musicBytes[offset + 1].toInt() and 0xff) shl 8)
                    return value.toShort().toDouble() / 32768.0
                }
                val fraction = sourcePosition - sourceIndex
                val music = (musicSample(sourceIndex) * (1.0 - fraction) +
                    musicSample(nextIndex) * fraction) * 0.16
                for (channel in 0 until channels) {
                    val offset = frame * blockAlign + channel * 2
                    val original = (pcm[offset].toInt() and 0xff) or
                        ((pcm[offset + 1].toInt() and 0xff) shl 8)
                    val narration = original.toShort().toDouble() / 32768.0
                    val duck = if (kotlin.math.abs(narration) > 0.018) 0.45 else 1.0
                    val mixed = (narration + music * duck).coerceIn(-1.0, 1.0)
                    val value = (mixed * 32767.0).toInt().coerceIn(-32768, 32767)
                    pcm[offset] = (value and 0xff).toByte()
                    pcm[offset + 1] = ((value ushr 8) and 0xff).toByte()
                }
            }
            raf.seek(44L)
            raf.write(pcm)
        }
    }

    companion object {
        private const val KOKORO_ENGINE_PACKAGE = "com.labsii.voices"
    }

}
