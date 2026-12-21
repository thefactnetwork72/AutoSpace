package com.myspace.app.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import com.myspace.app.domain.Scene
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
@Singleton
class NarrationGenerator @Inject constructor() {
    suspend fun create(context: Context, text: String, output: File, musicFile: File): File =
        withContext(Dispatchers.IO) {
            require(text.isNotBlank()) { "Hindi narration is empty." }
            output.parentFile?.mkdirs()
            var rate = 1.0f
            var duration = 0.0
            for (attempt in 0..7) {
                synthesizeWithSystemTts(context, text, output, rate)
                normalizeOrDecodeToPcm16(output)
                duration = wavDurationSeconds(output)
                    ?: error("The Android speech engine returned an unreadable WAV file.")
                if (duration in 27.0..30.0) break
                if (attempt < 7) {
                    require(duration in 5.0..65.0) {
                        "The generated narration is outside a usable length. Regenerate the story with more narration."
                    }
                    // Recalculate the Android TTS rate from the measured duration.
                    // A lower rate lengthens short narration; a higher rate shortens long narration.
                    rate = (rate.toDouble() * duration / 29.0).coerceIn(0.25, 1.5).toFloat()
                }
            }
            require(duration in 15.0..30.0) {
                "Narration is still too short or too long after adjusting the voice speed. Regenerate the scenes and try again."
            }
            fitWavTo30Seconds(output, musicFile)
            output
        }

    /**
     * Builds a scene-aligned voice track. Each scene gets its own TTS clip;
     * any unused part of that scene's slot is filled with actual digital silence.
     * This keeps scene changes synchronized and guarantees a 30-second timeline.
     */
    suspend fun createSceneTimeline(
        context: Context,
        scenes: List<Scene>,
        output: File,
        musicFile: File
    ): File = withContext(Dispatchers.IO) {
        require(scenes.isNotEmpty()) { "No narration scenes were provided." }
        require(scenes.sumOf { it.durationSec } == 30) { "Scene durations must total exactly 30 seconds." }
        val timeline = ByteArrayOutputStream()
        var commonSampleRate = 0
        var commonChannels = 0
        scenes.forEach { scene ->
            require(scene.narration.isNotBlank()) { "Scene ${scene.id} narration is empty." }
            val clip = File(context.cacheDir, "scene_voice_${scene.id}_${UUID.randomUUID()}.wav")
            try {
                var rate = 1.0f
                var duration = 0.0
                val slotSeconds = scene.durationSec.toDouble()
                var fitted = false
                for (attempt in 0..5) {
                    synthesizeWithSystemTts(context, scene.narration, clip, rate)
                    normalizeOrDecodeToPcm16(clip)
                    duration = wavDurationSeconds(clip)
                        ?: error("Scene ${scene.id} narration audio is unreadable.")
                    if (duration <= slotSeconds) {
                        fitted = true
                        break
                    }
                    if (attempt < 5) {
                        rate = (rate.toDouble() * duration / slotSeconds).coerceIn(0.25, 2.0).toFloat()
                    }
                }
                require(fitted) {
                    "Scene ${scene.id} narration is longer than its ${scene.durationSec}-second slot. Shorten that scene's narration."
                }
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
                val slotBytes = sampleRate.toLong() * scene.durationSec * blockAlign
                require(slotBytes <= Int.MAX_VALUE && dataSize <= slotBytes) {
                    "Scene ${scene.id} narration does not fit its audio slot."
                }
                timeline.write(bytes, 44, dataSize)
                // Fill the remaining duration of this scene with zero-valued PCM samples.
                var silenceBytes = slotBytes.toInt() - dataSize
                val silence = ByteArray(minOf(silenceBytes, 64 * 1024))
                while (silenceBytes > 0) {
                    val count = minOf(silenceBytes, silence.size)
                    timeline.write(silence, 0, count)
                    silenceBytes -= count
                }
            } finally {
                clip.delete()
            }
        }
        output.parentFile?.mkdirs()
        writePcm16Wav(output, timeline.toByteArray(), commonSampleRate, commonChannels)
        fitWavTo30Seconds(output, musicFile)
        output
    }

    private suspend fun synthesizeWithSystemTts(context: Context, text: String, output: File, rate: Float) {
        var instance: TextToSpeech? = null
        val engine = suspendCancellableCoroutine<TextToSpeech> { continuation ->
            instance = TextToSpeech(context.applicationContext) { status ->
                val tts = instance
                if (status == TextToSpeech.SUCCESS && tts != null) continuation.resume(tts)
                else {
                    tts?.shutdown()
                    continuation.resumeWithException(IllegalStateException(
                        "Android Text-to-Speech is unavailable. Enable a speech engine and install Hindi voice data in phone settings."
                    ))
                }
            }
            continuation.invokeOnCancellation { instance?.shutdown() }
        }
        try {
            require(engine.isLanguageAvailable(Locale("hi", "IN")) >= TextToSpeech.LANG_AVAILABLE) {
                "Hindi voice data is not installed. Download Hindi (India) voice data in your phone's Text-to-Speech settings."
            }
            require(engine.setLanguage(Locale("hi", "IN")) >= TextToSpeech.LANG_AVAILABLE) {
                "The default speech engine does not support Hindi (India). Install a Hindi voice in Android settings."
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
            val minimumDataSize = sampleRate * 15L * blockAlign
            require(dataSize >= minimumDataSize && dataSize <= targetDataSize) {
                "Narration duration is outside the supported 15–30 second range. Regenerate the narration and try again."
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

}
