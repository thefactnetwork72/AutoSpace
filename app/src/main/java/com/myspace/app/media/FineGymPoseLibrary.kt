package com.myspace.app.media

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Online FineGym-skeleton V2 2D pose sequences.
 * Only CC BY 4.0 keypoint annotations are downloaded; no RGB/video or 3D data.
 */
internal object FineGymPoseLibrary {
    data class Point(val x: Float, val y: Float, val confidence: Float)
    data class PoseFrame(val points: List<Point>)
    private data class Sequence(val label: Int, val frames: List<PoseFrame>)

    private const val ENDPOINT =
        "https://raw.githubusercontent.com/thefactnetwork72/AutoSpace/main/motion-library/finegym/v1/sequences.json"
    private const val CACHE_FILE = "finegym-2d-v1.json"
    private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile private var sequences: List<Sequence> = emptyList()

    fun shouldUse(prompt: String): Boolean = listOf(
        "gymnast", "gymnastics", "gymnastic", "acrobat", "acrobatics",
        "somersault", "backflip", "back flip", "frontflip", "front flip",
        "cartwheel", "flic-flac", "handstand", "vault", "balance beam",
        "floor exercise", "salto", "tumbling", "कलाबाज़ी", "कलाबाजी",
        "जिम्नास्ट", "हैंडस्टैंड", "हाथों के बल", "पलटी", "करतब"
    ).any(prompt::contains)

    fun frameFor(sceneId: Int, progress: Float): PoseFrame? {
        val available = sequences
        if (available.isEmpty()) return null
        val seed = kotlin.math.abs(sceneId.toLong()).rem(available.size).toInt()
        val frames = available[seed].frames
        if (frames.isEmpty()) return null
        val position = progress.coerceIn(0f, 1f) * (frames.size - 1)
        val lower = floor(position).toInt().coerceIn(0, frames.lastIndex)
        val upper = (lower + 1).coerceAtMost(frames.lastIndex)
        val blend = position - lower
        val a = frames[lower].points
        val b = frames[upper].points
        return PoseFrame(a.indices.map { index ->
            val first = a[index]
            val second = b[index]
            Point(
                first.x + (second.x - first.x) * blend,
                first.y + (second.y - first.y) * blend,
                first.confidence + (second.confidence - first.confidence) * blend
            )
        })
    }

    /** Load cache first, then refresh. A failed request never blocks rendering. */
    suspend fun refresh(context: Context): Boolean = withContext(Dispatchers.IO) {
        val cache = File(context.filesDir, CACHE_FILE)
        if (sequences.isEmpty() && cache.isFile) {
            runCatching { parse(cache.readText()) }.getOrNull()?.let { sequences = it }
        }
        val request = Request.Builder().url(ENDPOINT)
            .header("Accept", "application/json")
            .header("User-Agent", "AutoSpace-Android")
            .build()
        val downloaded = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                if (body.contentLength() > MAX_RESPONSE_BYTES) return@use null
                body.string().takeIf {
                    it.toByteArray(Charsets.UTF_8).size <= MAX_RESPONSE_BYTES
                }
            }
        }.getOrNull() ?: return@withContext false

        val parsed = runCatching { parse(downloaded) }.getOrNull()
            ?: return@withContext false
        runCatching {
            cache.parentFile?.mkdirs()
            val temp = File(cache.parentFile, cache.name + ".tmp")
            temp.writeText(downloaded)
            if (cache.exists()) cache.delete()
            check(temp.renameTo(cache))
        }
        sequences = parsed
        true
    }

    private fun parse(raw: String): List<Sequence> {
        val root = JSONObject(raw)
        require(root.optString("format") == "autospace-finegym-2d-v1")
        require(root.optString("license") == "CC-BY-4.0")
        val array = root.optJSONArray("sequences")
            ?: throw IllegalArgumentException("FineGym sequences missing")
        require(array.length() in 20..400)
        val result = ArrayList<Sequence>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val label = item.getInt("label")
            require(label in 0..98)
            val frameArray = item.getJSONArray("frames")
            require(frameArray.length() in 2..32)
            val frameList = ArrayList<PoseFrame>(frameArray.length())
            for (frameIndex in 0 until frameArray.length()) {
                val joints = frameArray.getJSONArray(frameIndex)
                require(joints.length() == 17)
                val points = ArrayList<Point>(17)
                for (jointIndex in 0 until joints.length()) {
                    val joint = joints.getJSONArray(jointIndex)
                    require(joint.length() == 3)
                    val x = joint.getDouble(0).toFloat()
                    val y = joint.getDouble(1).toFloat()
                    val confidence = joint.getDouble(2).toFloat()
                    require(x.isFinite() && x in 0f..1f)
                    require(y.isFinite() && y in 0f..1f)
                    require(confidence.isFinite() && confidence in 0f..1f)
                    points += Point(x, y, confidence)
                }
                frameList += PoseFrame(points)
            }
            result += Sequence(label, frameList)
        }
        require(result.map { it.label }.distinct().size >= 20)
        return result
    }
}
