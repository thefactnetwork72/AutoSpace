package com.myspace.app.media

import android.content.Context
import com.myspace.app.data.settings.SecureKeyStore
import com.myspace.app.data.settings.UserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Hindi Neural narration via Azure AI Speech F0. */
@Singleton
class NarrationGenerator @Inject constructor() {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    suspend fun create(context: Context, text: String, output: File, musicFile: File): File =
        withContext(Dispatchers.IO) {
            require(text.isNotBlank()) { "Hindi narration is empty." }
            val settings = UserSettings(context, SecureKeyStore())
            val key = settings.getAzureSpeechKey()
                ?: error("Add your Azure AI Speech key in Settings before rendering.")
            val region = settings.azureSpeechRegionValue.first()
            require(region.matches(Regex("[a-z0-9-]{3,32}"))) { "Azure Speech region is invalid." }
            output.parentFile?.mkdirs()
            var duration = 0.0
            var rate = 0
            for (attempt in 0..2) {
                synthesizeAzure(text, key, region, rate, output)
                normalizeWavToPcm16(output)
                duration = wavDurationSeconds(output)
                    ?: error("Azure Speech returned an unreadable WAV file.")
                if (duration in 29.0..30.0) break
                if (attempt < 2) {
                    require(duration in 12.0..58.0) {
                        "Narration is too short or long for a 30-second video. Adjust the story length."
                    }
                    val correction = ((duration / 29.75 - 1.0) * 100.0).toInt()
                    rate = (rate + correction).coerceIn(-50, 50)
                }
            }
            require(duration in 29.0..30.0) {
                "Azure Hindi narration could not fit the 30-second timeline. Adjust the narration length and try again."
            }
            fitWavTo30Seconds(output, musicFile)
            output
        }

    private fun synthesizeAzure(text: String, key: String, region: String, rate: Int, output: File) {
        val safeText = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val rateText = when { rate > 0 -> "+${rate}%"; rate < 0 -> "${rate}%"; else -> "0%" }
        val ssml = """<speak version="1.0" xmlns="http://www.w3.org/2001/10/synthesis" xml:lang="hi-IN"><voice name="hi-IN-SwaraNeural"><prosody rate="$rateText">$safeText</prosody></voice></speak>"""
        val request = Request.Builder()
            .url("https://${region}.tts.speech.microsoft.com/cognitiveservices/v1")
            .header("Ocp-Apim-Subscription-Key", key)
            .header("X-Microsoft-OutputFormat", "riff-24khz-16bit-mono-pcm")
            .header("User-Agent", "AutoSpace-Android")
            .post(ssml.toRequestBody("application/ssml+xml; charset=utf-8".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string()?.take(400).orEmpty()
                val message = when (response.code) {
                    401, 403 -> "Azure Speech rejected the key or region. Check the Speech resource credentials in Settings."
                    429 -> "Azure Speech free-tier quota or request rate limit reached. Try again later."
                    else -> "Azure Speech request failed (${response.code}). $detail"
                }
                error(message)
            }
            val bytes = response.body?.bytes() ?: error("Azure Speech returned an empty audio response.")
            require(bytes.size > 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
                "Azure Speech did not return PCM WAV audio."
            }
            output.writeBytes(bytes)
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
