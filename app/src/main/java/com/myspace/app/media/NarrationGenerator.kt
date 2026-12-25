package com.myspace.app.media

import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.RandomAccessFile
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Uses the Android device's installed/default text-to-speech engine. */
data class SceneTimelineResult(val audioFile: File, val sceneDurationsMs: List<Long>)

@Singleton
class NarrationGenerator @Inject constructor() {
    suspend fun create(context: Context, text: String, output: File, musicFile: File): File =
        withContext(Dispatchers.IO) {
            val spokenText = text.replace(Regex("\\s+"), " ").trim()
            require(spokenText.isNotBlank()) { "Hindi narration is empty." }
            output.parentFile?.mkdirs()
            synthesizeWithSystemTts(context, spokenText, output, 1.0f)
            normalizeOrDecodeToPcm16(output)
            mixBackgroundMusic(output, musicFile)
            output
        }

    /**
     * Builds a scene-aligned voice track. Each image duration is measured from
     * its own synthesized narration clip; no fixed video duration or padding is used.
     */
    suspend fun createSceneTimeline(
        context: Context,
        scenes: List<Scene>,
        output: File,
        musicFile: File? = null,
        language: AudioLanguage = AudioLanguage.HINDI
    ): SceneTimelineResult = withContext(Dispatchers.IO) {
        require(scenes.size in 8..10) { "A video must contain 8–10 scenes." }
        val timeline = ByteArrayOutputStream()
        val sceneDurationsMs = MutableList(scenes.size) { 0L }
        var commonSampleRate = 0
        var commonChannels = 0
        scenes.forEachIndexed { index, scene ->
            require(scene.narration.isNotBlank()) { "Scene ${scene.id} narration is empty." }
            val clip = File(context.cacheDir, "scene_voice_${scene.id}_${UUID.randomUUID()}.wav")
            try {
                val spokenText = scene.narration.replace(Regex("\\s+"), " ").trim()
                synthesizeWithSystemTts(context, spokenText, clip, 1.20f, language)
                normalizeOrDecodeToPcm16(clip)
                val bytes = clip.readBytes()
                require(bytes.size > 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
                    "Scene ${scene.id} narration WAV is invalid."
                }
                fun u16(offset: Int) = (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)
                fun u32(offset: Int) =
                    (bytes[offset].toLong() and 0xff) or ((bytes[offset + 1].toLong() and 0xff) shl 8) or
                    ((bytes[offset + 2].toLong() and 0xff) shl 16) or ((bytes[offset + 3].toLong() and 0xff) shl 24)
                val channels = u16(22)
                val sampleRate = u32(24).toInt()
                val blockAlign = u16(32)
                val dataSize = u32(40).toInt()
                require(channels in 1..2 && sampleRate in 8_000..192_000 && blockAlign == channels * 2 &&
                    dataSize > 0 && 44L + dataSize <= bytes.size) {
                    "Scene ${scene.id} narration has an unsupported PCM format."
                }
                if (commonSampleRate == 0) {
                    commonSampleRate = sampleRate
                    commonChannels = channels
                }
                require(sampleRate == commonSampleRate && channels == commonChannels) {
                    "The phone's speech engine changed audio format between scenes. Try rendering again."
                }
                // Keep the complete spoken clip; fixed six-second padding caused artificial pauses.
                val usableBytes = dataSize / blockAlign * blockAlign
                sceneDurationsMs[index] = (usableBytes.toLong() * 1_000L) / (sampleRate.toLong() * blockAlign)
                require(sceneDurationsMs[index] > 0L) { "Scene ${scene.id} narration duration is empty." }
                val voice = bytes.copyOfRange(44, 44 + usableBytes)
                if (usableBytes > 0) {
                    val fadeFrames = minOf(sampleRate / 12, usableBytes / blockAlign)
                    for (frame in 0 until fadeFrames) {
                        val gain = (fadeFrames - frame).toDouble() / fadeFrames
                        for (channel in 0 until channels) {
                            val offset = usableBytes - (fadeFrames - frame) * blockAlign + channel * 2
                            val raw = (voice[offset].toInt() and 0xff) or ((voice[offset + 1].toInt() and 0xff) shl 8)
                            val value = (raw.toShort().toDouble() * gain).toInt().coerceIn(-32768, 32767)
                            voice[offset] = (value and 0xff).toByte()
                            voice[offset + 1] = ((value ushr 8) and 0xff).toByte()
                        }
                    }
                }
                // Keep narration continuous across visual scene transitions.
                timeline.write(voice)
            } finally {
                clip.delete()
            }
        }
        require(timeline.size() > 0 && commonSampleRate > 0 && commonChannels > 0) {
            "Narration audio is empty. Generate the narration again."
        }
        output.parentFile?.mkdirs()
        writePcm16Wav(output, timeline.toByteArray(), commonSampleRate, commonChannels)
        musicFile?.takeIf { it.exists() && it.length() > 44L }?.let { runCatching { mixBackgroundMusic(output, it) } }
        SceneTimelineResult(output, sceneDurationsMs)
    }


    private suspend fun synthesizeWithSystemTts(context: Context, text: String, output: File, rate: Float, language: AudioLanguage = AudioLanguage.HINDI) {
        var instance: TextToSpeech? = null
        val engine = suspendCancellableCoroutine<TextToSpeech> { continuation ->
            instance = TextToSpeech(context.applicationContext) { status ->
                val tts = instance
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    if (continuation.isActive) continuation.resume(tts) else tts.shutdown()
                } else {
                    tts?.shutdown()
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(
                        "Android Text-to-Speech is unavailable. Enable a speech engine and install the selected voice in phone settings."
                    ))
                }
            }
            continuation.invokeOnCancellation { instance?.shutdown() }
        }
        try {
            val locale = Locale.forLanguageTag(language.localeTag)
            require(engine.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                "${language.label} voice data is not installed. Download a ${language.label} voice in your phone's Text-to-Speech settings."
            }
            require(engine.setLanguage(locale) >= TextToSpeech.LANG_AVAILABLE) {
                "The default speech engine does not support ${language.label}. Install a compatible voice in Android settings."
            }
            engine.setSpeechRate(rate)
            val utteranceId = UUID.randomUUID().toString()
            suspendCancellableCoroutine<Unit> { continuation ->
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        if (id == utteranceId && continuation.isActive) continuation.resume(Unit)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) {
                        if (id == utteranceId && continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException("Android Text-to-Speech could not generate narration."))
                        }
                    }
                    override fun onError(id: String?, errorCode: Int) {
                        if (id == utteranceId && continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException("Android Text-to-Speech failed (error $errorCode)."))
                        }
                    }
                })
                val result = engine.synthesizeToFile(text, Bundle(), output, utteranceId)
                if (result != TextToSpeech.SUCCESS && continuation.isActive) {
                    continuation.resumeWithException(IllegalStateException("Android Text-to-Speech rejected the narration request."))
                }
                continuation.invokeOnCancellation { engine.stop() }
            }
            require(output.exists() && output.length() > 44L) {
                "Android Text-to-Speech did not create an audio file."
            }
        } finally {
            engine.stop()
            engine.shutdown()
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


    /**
     * Normalize ordinary WAV directly. If its container or codec is not handled
     * by the lightweight WAV reader, use Android's installed decoder stack.
     */
    private fun normalizeOrDecodeToPcm16(file: File) {
        val directError = runCatching { normalizeWavToPcm16(file) }.exceptionOrNull()
        if (directError == null) return

        val decoded = File(file.parentFile, "${file.nameWithoutExtension}_decoded.wav")
        try {
            decodeWithAndroidCodec(file, decoded)
            require(decoded.exists() && decoded.length() > 44L) {
                "Android audio decoder produced an empty narration."
            }
            normalizeWavToPcm16(decoded)
            if (!file.delete()) error("Could not replace the original narration audio.")
            if (!decoded.renameTo(file)) {
                decoded.copyTo(file, overwrite = true)
                decoded.delete()
            }
        } catch (error: Exception) {
            decoded.delete()
            throw IllegalStateException(
                "This phone's Android decoder could not convert the narration format. " +
                    "Use a supported system speech engine. Details: ${error.message ?: directError.message}",
                error
            )
        }
    }

    /** Decode audio formats supported by the device into signed PCM-16 WAV. */
    private fun decodeWithAndroidCodec(input: File, output: File) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(input.absolutePath)
            var audioTrack = -1
            var inputFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                if (candidate.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioTrack = index
                    inputFormat = candidate
                    break
                }
            }
            require(audioTrack >= 0 && inputFormat != null) { "No decodable audio track was found." }
            extractor.selectTrack(audioTrack)
            val formatIn = requireNotNull(inputFormat)
            val mime = formatIn.getString(MediaFormat.KEY_MIME)
                ?: error("Audio track has no codec MIME type.")
            val codec = MediaCodec.createDecoderByType(mime)
            decoder = codec
            codec.configure(formatIn, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            val decoded = ByteArrayOutputStream()
            var inputEnded = false
            var outputEnded = false
            var outputFormat: MediaFormat? = null
            var idleLoops = 0
            while (!outputEnded) {
                var progressed = false
                if (!inputEnded) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex >= 0) {
                        val buffer = codec.getInputBuffer(inputIndex)
                            ?: error("Audio decoder input buffer is unavailable.")
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                        progressed = true
                    }
                }
                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = codec.outputFormat
                        progressed = true
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    else -> if (outputIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0 &&
                            (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                        ) {
                            val chunk = buffer.duplicate()
                            chunk.position(info.offset)
                            chunk.limit(info.offset + info.size)
                            val bytes = ByteArray(chunk.remaining())
                            chunk.get(bytes)
                            decoded.write(bytes)
                        }
                        outputEnded = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outputIndex, false)
                        progressed = true
                    }
                }
                idleLoops = if (progressed) 0 else idleLoops + 1
                require(idleLoops < 6000) { "Android audio decoding timed out." }
            }

            val decodedFormat = outputFormat ?: codec.outputFormat
            val sampleRate = decodedFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val channels = decodedFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val encoding = if (decodedFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                decodedFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else AudioFormat.ENCODING_PCM_16BIT
            require(sampleRate in 8_000..192_000 && channels in 1..2) {
                "Decoded narration has an unsupported sample rate or channel count."
            }
            val source = decoded.toByteArray()
            val bytesPerSample = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> 1
                AudioFormat.ENCODING_PCM_16BIT -> 2
                AudioFormat.ENCODING_PCM_FLOAT -> 4
                21 -> 3 // PCM 24-bit packed
                22 -> 4 // PCM 32-bit
                else -> error("Android decoder returned unsupported PCM encoding $encoding.")
            }
            val frameBytes = channels * bytesPerSample
            require(source.isNotEmpty() && source.size % frameBytes == 0) {
                "Android decoder returned incomplete PCM audio frames."
            }
            val pcm = ByteArray((source.size / bytesPerSample) * 2)
            var sourceOffset = 0
            var targetOffset = 0
            while (sourceOffset < source.size) {
                val sample = when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT ->
                        ((source[sourceOffset].toInt() and 0xff) - 128) / 128.0
                    AudioFormat.ENCODING_PCM_16BIT -> {
                        val raw = (source[sourceOffset].toInt() and 0xff) or
                            ((source[sourceOffset + 1].toInt() and 0xff) shl 8)
                        raw.toShort().toDouble() / 32768.0
                    }
                    AudioFormat.ENCODING_PCM_FLOAT -> ByteBuffer.wrap(source, sourceOffset, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).float.toDouble()
                    21 -> {
                        var raw = (source[sourceOffset].toInt() and 0xff) or
                            ((source[sourceOffset + 1].toInt() and 0xff) shl 8) or
                            ((source[sourceOffset + 2].toInt() and 0xff) shl 16)
                        if ((raw and 0x800000) != 0) raw = raw or -0x1000000
                        raw / 8388608.0
                    }
                    else -> ByteBuffer.wrap(source, sourceOffset, 4)
                        .order(ByteOrder.LITTLE_ENDIAN).int.toDouble() / 2147483648.0
                }
                val safe = if (sample.isFinite()) sample.coerceIn(-1.0, 1.0) else 0.0
                val value = (safe * if (safe < 0.0) 32768.0 else 32767.0)
                    .toInt().coerceIn(-32768, 32767)
                pcm[targetOffset++] = (value and 0xff).toByte()
                pcm[targetOffset++] = ((value ushr 8) and 0xff).toByte()
                sourceOffset += bytesPerSample
            }
            writePcm16Wav(output, pcm, sampleRate, channels)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun writePcm16Wav(file: File, pcm: ByteArray, sampleRate: Int, channels: Int) {
        val blockAlign = channels * 2
        val header = ByteArrayOutputStream(44)
        fun ascii(value: String) = header.write(value.toByteArray(Charsets.US_ASCII))
        fun le16(value: Int) { header.write(value and 0xff); header.write((value ushr 8) and 0xff) }
        fun le32(value: Long) {
            repeat(4) { shift -> header.write(((value ushr (shift * 8)) and 0xffL).toInt()) }
        }
        ascii("RIFF"); le32(36L + pcm.size)
        ascii("WAVEfmt "); le32(16); le16(1); le16(channels)
        le32(sampleRate.toLong()); le32(sampleRate.toLong() * blockAlign)
        le16(blockAlign); le16(16); ascii("data"); le32(pcm.size.toLong())
        file.writeBytes(header.toByteArray() + pcm)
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

    /** Mixes background music without changing the narration's natural duration. */
    private fun mixBackgroundMusic(file: File, musicFile: File) {
        val voice = file.readBytes()
        require(voice.size >= 44 && String(voice, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(voice, 8, 4, Charsets.US_ASCII) == "WAVE") {
            "Generated narration WAV is invalid."
        }
        fun u16(data: ByteArray, offset: Int) =
            (data[offset].toInt() and 0xff) or ((data[offset + 1].toInt() and 0xff) shl 8)
        fun u32(data: ByteArray, offset: Int) =
            (data[offset].toLong() and 0xff) or ((data[offset + 1].toLong() and 0xff) shl 8) or
                ((data[offset + 2].toLong() and 0xff) shl 16) or ((data[offset + 3].toLong() and 0xff) shl 24)
        val channels = u16(voice, 22)
        val sampleRate = u32(voice, 24).toInt()
        val blockAlign = u16(voice, 32)
        val dataSize = u32(voice, 40).toInt()
        require(u16(voice, 20) == 1 && u16(voice, 34) == 16 && channels in 1..2 &&
            blockAlign == channels * 2 && dataSize > 0 && 44L + dataSize <= voice.size) {
            "Narration must be PCM-16 WAV before mixing."
        }
        val music = musicFile.readBytes()
        require(music.size >= 44 && String(music, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(music, 8, 4, Charsets.US_ASCII) == "WAVE" && u16(music, 20) == 1 &&
            u16(music, 22) == 1 && u16(music, 34) == 16) {
            "Web Audio background music must be mono PCM-16 WAV."
        }
        val musicRate = u32(music, 24).toInt()
        val musicSize = u32(music, 40).toInt()
        require(musicRate in 8_000..48_000 && musicSize >= 2 && 44L + musicSize <= music.size) {
            "Web Audio music file is invalid."
        }
        val voiceFrames = dataSize / blockAlign
        val musicFrames = musicSize / 2
        val mixed = voice.copyOfRange(44, 44 + dataSize)
        for (frame in 0 until voiceFrames) {
            val musicPosition = frame.toDouble() * musicRate / sampleRate
            val musicIndex = musicPosition.toLong().rem(musicFrames.toLong()).toInt()
            val nextIndex = (musicIndex + 1) % musicFrames
            val fraction = musicPosition - kotlin.math.floor(musicPosition / musicFrames) * musicFrames - musicIndex
            fun musicSample(index: Int): Double {
                val offset = 44 + index * 2
                val raw = (music[offset].toInt() and 0xff) or ((music[offset + 1].toInt() and 0xff) shl 8)
                return raw.toShort().toDouble() / 32768.0
            }
            val bg = (musicSample(musicIndex) * (1.0 - fraction) +
                musicSample(nextIndex) * fraction) * 0.12
            for (channel in 0 until channels) {
                val offset = frame * blockAlign + channel * 2
                val raw = (mixed[offset].toInt() and 0xff) or ((mixed[offset + 1].toInt() and 0xff) shl 8)
                val speech = raw.toShort().toDouble() / 32768.0
                val duck = if (kotlin.math.abs(speech) > 0.018) 0.30 else 1.0
                val value = ((speech + bg * duck).coerceIn(-1.0, 1.0) * 32767.0)
                    .toInt().coerceIn(-32768, 32767)
                mixed[offset] = (value and 0xff).toByte()
                mixed[offset + 1] = ((value ushr 8) and 0xff).toByte()
            }
        }
        file.writeBytes(voice.copyOfRange(0, 44) + mixed)
    }

}
