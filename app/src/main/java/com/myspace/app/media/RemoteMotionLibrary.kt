package com.myspace.app.media

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Online-first 2D motion profile catalog with an on-device cache.
 * Remote data is metadata/derived action timing, never RGB or 3D motion.
 * ProceduralMotionEngine remains the renderer and offline fallback.
 */
internal object RemoteMotionLibrary {
    data class Profile(
        val actionId: Int,
        val contactPhase: Float,
        val reach: Float,
        val toolAmplitude: Float,
        val rootTravel: Float
    )

    private const val ENDPOINT =
        "https://raw.githubusercontent.com/thefactnetwork72/AutoSpace/main/motion-library/v1/index.json"
    private const val CACHE_FILE = "motion-library-v1.json"
    private const val MAX_RESPONSE_BYTES = 256 * 1024
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    @Volatile private var profiles: Map<Int, Profile> = emptyMap()
    @Volatile private var lastLoadedVersion: String? = null

    fun profileFor(actionId: Int): Profile? = profiles[actionId]

    /**
     * Loads cached profiles immediately, then refreshes from the online catalog.
     * Network errors are intentionally non-fatal: cached/local motion remains usable.
     */
    suspend fun refresh(context: Context): Boolean = withContext(Dispatchers.IO) {
        val cache = File(context.filesDir, CACHE_FILE)
        if (profiles.isEmpty() && cache.isFile) {
            runCatching { parse(cache.readText()) }.getOrNull()?.let(::publish)
        }

        val request = Request.Builder()
            .url(ENDPOINT)
            .header("Accept", "application/json")
            .header("User-Agent", "AutoSpace-Android")
            .build()

        val downloaded = runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body ?: return@use null
                if (body.contentLength() > MAX_RESPONSE_BYTES) return@use null
                body.string().takeIf { it.toByteArray(Charsets.UTF_8).size <= MAX_RESPONSE_BYTES }
            }
        }.getOrNull() ?: return@withContext false

        val parsed = runCatching { parse(downloaded) }.getOrNull()
            ?: return@withContext false

        runCatching {
            cache.parentFile?.mkdirs()
            val temp = File(cache.parentFile, cache.name + ".tmp")
            temp.writeText(downloaded)
            if (cache.exists()) cache.delete()
            check(temp.renameTo(cache)) { "Could not save motion cache." }
        }
        publish(parsed)
        true
    }

    private fun parse(raw: String): Pair<String, Map<Int, Profile>> {
        val root = JSONObject(raw)
        require(root.optInt("schemaVersion", -1) == 1) { "Unsupported motion library schema." }
        val version = root.optString("libraryVersion", "").take(32)
        require(version.isNotBlank()) { "Missing motion library version." }
        val array = root.optJSONArray("profiles")
            ?: throw IllegalArgumentException("Motion profiles are missing.")
        require(array.length() in 1..128) { "Invalid motion profile count." }
        val parsed = LinkedHashMap<Int, Profile>()
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.getInt("actionId")
            val phase = item.getDouble("contactPhase").toFloat()
            val reach = item.getDouble("reach").toFloat()
            val amplitude = item.getDouble("toolAmplitude").toFloat()
            val travel = item.optDouble("rootTravel", 0.0).toFloat()
            require(id in 0..100 && phase.isFinite() && phase in 0f..1f)
            require(reach.isFinite() && reach in 0f..2f)
            require(amplitude.isFinite() && amplitude in 0f..60f)
            require(travel.isFinite() && travel in 0f..500f)
            parsed[id] = Profile(id, phase, reach, amplitude, travel)
        }
        require(parsed.isNotEmpty()) { "No valid motion profiles." }
        return version to parsed
    }

    private fun publish(parsed: Pair<String, Map<Int, Profile>>) {
        profiles = parsed.second
        lastLoadedVersion = parsed.first
    }
}
