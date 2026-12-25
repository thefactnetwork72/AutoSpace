package com.myspace.app.media

import com.myspace.app.domain.Scene
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Offline soundtrack mixer. Adds a quiet tonal background bed and scene-aware
 * procedural sound effects directly to the narration PCM WAV.
 */
class ProceduralAudioEngine {
    fun mixSceneAudio(file: File, scenes: List<Scene>, durationsMs: List<Long>) {
        require(scenes.isNotEmpty() && scenes.size == durationsMs.size)
        val wav = file.readBytes()
        require(wav.size >= 44 && String(wav, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(wav, 8, 4, Charsets.US_ASCII) == "WAVE") { "Narration WAV is invalid for audio mixing." }
        fun u16(o: Int) = (wav[o].toInt() and 255) or ((wav[o + 1].toInt() and 255) shl 8)
        fun u32(o: Int) = (wav[o].toLong() and 255) or ((wav[o + 1].toLong() and 255) shl 8) or
            ((wav[o + 2].toLong() and 255) shl 16) or ((wav[o + 3].toLong() and 255) shl 24)
        require(u16(20) == 1 && u16(34) == 16) { "Narration must be PCM-16 WAV before soundtrack mixing." }
        val channels = u16(22)
        val rate = u32(24).toInt()
        val block = u16(32)
        val size = u32(40).toInt()
        require(channels in 1..2 && rate in 8_000..192_000 && block == channels * 2 &&
            size > 0 && 44L + size <= wav.size) { "Narration PCM format is not supported." }
        val frames = size / block
        val pcm = wav.copyOfRange(44, 44 + size)
        var sceneStartMs = 0L

        scenes.forEachIndexed { index, scene ->
            val durationMs = durationsMs[index].coerceAtLeast(1L)
            val start = (sceneStartMs * rate / 1000L).toInt().coerceIn(0, frames)
            val end = ((sceneStartMs + durationMs) * rate / 1000L).toInt().coerceIn(start, frames)
            val text = (scene.narration + " " + scene.visualPrompt).lowercase()
            val mood = when {
                listOf("sad", "cry", "death", "loss", "दुख", "रो", "आंसू", "अकेला").any(text::contains) -> 1
                listOf("suspense", "डर", "रहस्य", "खतरा", "अंधेरा", "चोरी", "secret").any(text::contains) -> 2
                listOf("happy", "success", "जीत", "सफल", "खुश", "जश्न", "celebrate").any(text::contains) -> 3
                listOf("motivat", "मेहनत", "सपना", "लक्ष्य", "हिम्मत", "आगे बढ़").any(text::contains) -> 4
                else -> 0
            }
            val root = when (mood) { 1 -> 196.0; 2 -> 110.0; 3 -> 261.63; 4 -> 220.0; else -> 174.61 }
            val beatHz = when (mood) { 2 -> 1.4; 3 -> 2.2; 4 -> 1.8; else -> 1.1 }
            val cue = when {
                listOf("walk", "चल", "कदम", "footstep", "running", "दौड़").any(text::contains) -> 1
                listOf("rain", "बारिश", "वर्षा", "thunder", "बादल").any(text::contains) -> 2
                listOf("door", "दरवाजा", "खोल", "बंद").any(text::contains) -> 3
                listOf("car", "गाड़ी", "vehicle", "engine", "हॉर्न").any(text::contains) -> 4
                listOf("clap", "तालियां", "भीड़", "cheer", "जश्न").any(text::contains) -> 5
                listOf("wind", "हवा", "forest", "जंगल", "पेड़").any(text::contains) -> 6
                else -> 0
            }
            val sceneFrames = max(1, end - start)
            for (frame in start until end) {
                val local = (frame - start).toDouble() / rate
                val fade = minOf(1.0, local / 0.45) *
                    minOf(1.0, (durationMs / 1000.0 - local) / 0.55).coerceAtLeast(0.0)
                val pulse = 0.72 + 0.28 * sin(2.0 * PI * beatHz * local)
                val chord = sin(2.0 * PI * root * local) * 0.42 +
                    sin(2.0 * PI * root * 1.25 * local) * 0.25 +
                    sin(2.0 * PI * root * 1.5 * local) * 0.18 +
                    sin(2.0 * PI * root * 2.0 * local) * 0.12
                var effect = 0.0
                if (cue != 0) {
                    val period = when (cue) { 1 -> 0.62; 2 -> 0.19; 3 -> 1.8; 4 -> 2.4; 5 -> 0.8; else -> 0.12 }
                    val phase = local % period
                    val envelope = when (cue) {
                        1, 5 -> exp(-phase * 12.0)
                        3 -> if (phase < 0.16) exp(-phase * 24.0) else 0.0
                        4 -> 0.35 + 0.25 * sin(2.0 * PI * 24.0 * local)
                        else -> 0.25 + 0.18 * sin(2.0 * PI * 3.0 * local)
                    }
                    val frequency = when (cue) {
                        1 -> 72.0 + 18.0 * sin(2.0 * PI * 2.0 * local)
                        2 -> 38.0 + 12.0 * sin(2.0 * PI * 0.7 * local)
                        3 -> 95.0
                        4 -> 48.0
                        5 -> 720.0
                        else -> 95.0 + 28.0 * sin(2.0 * PI * 0.23 * local)
                    }
                    val tone = if (cue == 3) sin(2.0 * PI * frequency * local) +
                        0.4 * sin(2.0 * PI * 170.0 * local) else sin(2.0 * PI * frequency * local)
                    effect = tone * envelope * if (cue == 2 || cue == 6) 0.055 else 0.10
                }
                val music = chord * pulse * 0.075 * fade
                for (channel in 0 until channels) {
                    val offset = frame * block + channel * 2
                    val raw = (pcm[offset].toInt() and 255) or ((pcm[offset + 1].toInt() and 255) shl 8)
                    val voice = raw.toShort().toDouble() / 32768.0
                    val duck = if (abs(voice) > 0.012) 0.22 else 1.0
                    val mixed = voice + music * duck + effect * 0.55
                    // Smooth saturation preserves peaks without the harsh flat-topping
                    // caused by hard clipping when narration and effects overlap.
                    val limiterDrive = 1.15
                    val limited = tanh(mixed * limiterDrive) / tanh(limiterDrive)
                    val value = (limited * 32767.0).toInt().coerceIn(-32768, 32767)
                    pcm[offset] = (value and 255).toByte()
                    pcm[offset + 1] = ((value ushr 8) and 255).toByte()
                }
            }
            sceneStartMs += durationMs + if (index != scenes.lastIndex) 2_000L else 0L
        }
        file.writeBytes(wav.copyOfRange(0, 44) + pcm)
    }
}
