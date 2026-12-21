package com.myspace.app.media

import com.microsoft.onnxruntime.OnnxTensor
import com.microsoft.onnxruntime.OrtEnvironment
import com.microsoft.onnxruntime.OrtSession
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min

/**
 * Android CPU inference for Kitten TTS 2 Nano Hindi.
 *
 * The caller must supply phonemes produced by the model's matching Hindi
 * phonemizer (eSpeak-NG, Hindi voice "hi"). This class intentionally rejects
 * raw Devanagari text rather than silently feeding text as phonemes.
 */
class KittenHindiOnnx(
    private val assets: KittenHindiModelStore.Assets,
    private val voice: String = "vikram",
    private val speed: Float = 1.0f
) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val vocabulary: Map<String, Int>
    private val voicePack: NpyFloatArray

    init {
        require(speed in 0.5f..2.0f) { "Kitten TTS speed must be between 0.5 and 2.0." }
        vocabulary = loadVocabulary(assets.vocabulary)
        voicePack = loadVoicePack(assets.voices, voice)
        session = environment.createSession(assets.model.absolutePath, OrtSession.SessionOptions())
        val inputNames = session.inputNames
        require(inputNames.containsAll(listOf("input_ids", "style", "speed"))) {
            "The downloaded Kitten Hindi model has an unexpected input signature."
        }
        require(session.outputNames.containsAll(listOf("waveform", "durations"))) {
            "The downloaded Kitten Hindi model has an unexpected output signature."
        }
    }

    /**
     * Synthesize one phoneme chunk into mono PCM-16 WAV at 24 kHz.
     * Hindi G2P must be provided separately; see KittenHindiPhonemizer contract.
     */
    @Synchronized
    fun synthesizePhonemes(phonemes: String, output: File, keepStartPause: Boolean = true): File {
        require(phonemes.isNotBlank()) { "Hindi phonemizer returned no phonemes." }
        val tokens = ArrayList<Long>(phonemes.length + 2)
        tokens += 0L
        phonemes.forEach { symbol ->
            val id = vocabulary[symbol.toString()]
            if (id != null) tokens += id.toLong()
            else if (symbol == '(' || symbol == ')') {
                vocabulary[","]?.let { tokens += it.toLong() }
            }
        }
        tokens += END_TOKEN
        tokens += 0L
        require(tokens.size > 3) {
            "Hindi phonemes did not match the Kitten model vocabulary. Check the phonemizer version."
        }

        val tokenBuffer = ByteBuffer.allocateDirect(tokens.size * 8).order(ByteOrder.nativeOrder()).asLongBuffer()
        tokens.forEach(tokenBuffer::put)
        tokenBuffer.rewind()

        val styleRow = voicePack.row(min(tokens.size - 1, voicePack.rows - 1))
        val styleBuffer = ByteBuffer.allocateDirect(styleRow.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        styleRow.forEach(styleBuffer::put)
        styleBuffer.rewind()

        val speedBuffer = ByteBuffer.allocateDirect(4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        speedBuffer.put(speed).rewind()

        val inputIds = OnnxTensor.createTensor(environment, tokenBuffer, longArrayOf(1, tokens.size.toLong()))
        val style = OnnxTensor.createTensor(environment, styleBuffer, longArrayOf(1, STYLE_SIZE.toLong()))
        val speedTensor = OnnxTensor.createTensor(environment, speedBuffer, longArrayOf(1))
        try {
            session.run(mapOf("input_ids" to inputIds, "style" to style, "speed" to speedTensor)).use { result ->
                val waveform = result["waveform"] as? OnnxTensor
                    ?: error("Kitten model did not return a waveform tensor.")
                val durations = result["durations"] as? OnnxTensor
                    ?: error("Kitten model did not return duration data.")
                val samples = waveform.floatBuffer.let { buffer ->
                    FloatArray(buffer.remaining()).also(buffer::get)
                }
                val frameDurations = durations.longBuffer.let { buffer ->
                    LongArray(buffer.remaining()).also(buffer::get)
                }
                require(samples.isNotEmpty() && frameDurations.isNotEmpty()) {
                    "Kitten model returned empty audio."
                }
                val durationTotal = frameDurations.sum().coerceAtLeast(1L)
                val samplesPerFrame = max(1, (samples.size / durationTotal).toInt())
                val lead = if (keepStartPause) 0 else max(0, frameDurations.first().toInt() - 1) * samplesPerFrame
                val trail = max(0, frameDurations.last().toInt() - 1) * samplesPerFrame
                val start = min(lead, samples.size)
                val end = max(start, samples.size - trail)
                val trimmed = samples.copyOfRange(start, end)
                require(trimmed.isNotEmpty()) { "Kitten model produced no usable speech samples." }
                applyEdgeFade(trimmed)
                writePcm16Wav(output, trimmed)
            }
        } finally {
            inputIds.close()
            style.close()
            speedTensor.close()
        }
        return output
    }

    private fun applyEdgeFade(samples: FloatArray) {
        val fadeSamples = min(120, samples.size / 8) // 5 ms at 24 kHz
        if (fadeSamples <= 0) return
        for (i in 0 until fadeSamples) {
            val gain = i.toFloat() / fadeSamples
            samples[i] *= gain
            samples[samples.lastIndex - i] *= gain
        }
    }

    private fun writePcm16Wav(file: File, samples: FloatArray) {
        file.parentFile?.mkdirs()
        val pcm = ByteArrayOutputStream(samples.size * 2)
        DataOutputStream(pcm).use { data ->
            samples.forEach { sample ->
                val value = (sample.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767)
                data.writeByte(value and 0xff)
                data.writeByte((value ushr 8) and 0xff)
            }
        }
        val audio = pcm.toByteArray()
        file.outputStream().use { stream ->
            fun writeAscii(value: String) = stream.write(value.toByteArray(Charsets.US_ASCII))
            fun le16(value: Int) {
                stream.write(value and 0xff)
                stream.write((value ushr 8) and 0xff)
            }
            fun le32(value: Long) {
                repeat(4) { shift -> stream.write(((value ushr (8 * shift)) and 0xffL).toInt()) }
            }
            writeAscii("RIFF")
            le32(36L + audio.size)
            writeAscii("WAVEfmt ")
            le32(16)
            le16(1)
            le16(1)
            le32(SAMPLE_RATE.toLong())
            le32((SAMPLE_RATE * 2).toLong())
            le16(2)
            le16(16)
            writeAscii("data")
            le32(audio.size.toLong())
            stream.write(audio)
        }
    }

    override fun close() {
        session.close()
    }

    private fun loadVocabulary(file: File): Map<String, Int> {
        val json = JSONObject(file.readText(Charsets.UTF_8))
        return buildMap(json.length()) {
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                put(key, json.getInt(key))
            }
        }
    }

    private fun loadVoicePack(file: File, voiceName: String): NpyFloatArray {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("$voiceName.npy")
                ?: error("Hindi voice '$voiceName' is missing from the Kitten voice pack.")
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            return NpyFloatArray.parse(bytes)
        }
    }

    private data class NpyFloatArray(
        val rows: Int,
        val columns: Int,
        private val values: FloatArray
    ) {
        fun row(index: Int): FloatArray {
            require(index in 0 until rows && columns == STYLE_SIZE) {
                "Kitten Hindi voice style pack has an unsupported shape."
            }
            return values.copyOfRange(index * columns, (index + 1) * columns)
        }

        companion object {
            fun parse(bytes: ByteArray): NpyFloatArray {
                require(bytes.size > 16 && bytes.copyOfRange(0, 6)
                    .contentEquals(byteArrayOf(0x93.toByte(), 0x4e, 0x55, 0x4d, 0x50, 0x59))) {
                    "Hindi voice pack contains an invalid NumPy array."
                }
                val major = bytes[6].toInt() and 0xff
                val headerLengthBytes = if (major >= 2) 4 else 2
                val headerLength = if (headerLengthBytes == 2) {
                    (bytes[8].toInt() and 0xff) or ((bytes[9].toInt() and 0xff) shl 8)
                } else {
                    ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
                }
                val dataOffset = 8 + headerLengthBytes + headerLength
                require(headerLength > 0 && dataOffset < bytes.size) { "Hindi voice array header is truncated." }
                val header = String(bytes, 8 + headerLengthBytes, headerLength, Charsets.US_ASCII)
                require(header.contains("<f4") && header.contains("False")) {
                    "Hindi voice pack must contain little-endian float32 data."
                }
                val shapeMatch = Regex("shape['\\s]*:[\\s]*\\((\\d+),\\s*(\\d+)\\)")
                    .find(header) ?: error("Hindi voice pack has no two-dimensional style matrix.")
                val rows = shapeMatch.groupValues[1].toInt()
                val columns = shapeMatch.groupValues[2].toInt()
                require(rows >= 2 && columns == STYLE_SIZE) { "Hindi voice pack dimensions are invalid." }
                val count = rows.toLong() * columns
                require(count <= Int.MAX_VALUE && dataOffset.toLong() + count * 4L <= bytes.size) {
                    "Hindi voice pack data is truncated."
                }
                val buffer = ByteBuffer.wrap(bytes, dataOffset, (count * 4L).toInt())
                    .order(ByteOrder.LITTLE_ENDIAN)
                val values = FloatArray(count.toInt())
                for (i in values.indices) values[i] = buffer.float
                return NpyFloatArray(rows, columns, values)
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = 24_000
        private const val STYLE_SIZE = 256
        private const val END_TOKEN = 10L
    }
}
