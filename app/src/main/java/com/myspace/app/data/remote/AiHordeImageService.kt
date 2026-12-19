package com.myspace.app.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Anonymous, no-personal-key image generation through the community-run AI Horde.
 * Anonymous jobs share the public queue and may be delayed or refused when busy.
 */
@Singleton
class AiHordeImageService @Inject constructor() {
    companion object {
        private const val BASE_URL = "https://aihorde.net/api"
        private const val ANONYMOUS_KEY = "0000000000"
        private const val CLIENT_AGENT = "AutoSpace:1.0.0:https://github.com/thefactnetwork72/AutoSpace"
        private const val MAX_WAIT_MS = 240_000L
        private const val POLL_INTERVAL_MS = 2_000L
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun generateSceneImage(prompt: String, output: File, ratio: String = "9:16") {
        require(prompt.isNotBlank()) { "AI Horde received an empty scene prompt." }
        val (width, height) = if (ratio == "16:9") 1024 to 576 else 576 to 1024
        val cinematicPrompt = buildString {
            append("Photorealistic cinematic film still, highly detailed realistic photography, ")
            append("vertical composition, natural lighting, realistic people and environments. ")
            append(prompt.trim())
            append(" ### cartoon, anime, illustration, painting, sketch, text, subtitles, captions, logo, watermark, blurry, low quality, deformed anatomy")
        }
        val payload = JSONObject().apply {
            put("prompt", cinematicPrompt)
            // Omitting models lets AI Horde select its public default stable-diffusion model.
            put("params", JSONObject().apply {
                put("width", width)
                put("height", height)
                put("steps", 20)
                put("n", 1)
                put("cfg_scale", 7.0)
            })
        }

        val submitted = requestJson(
            Request.Builder()
                .url("$BASE_URL/v2/generate/async")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
        )
        val requestId = submitted.optString("id").takeIf { it.isNotBlank() }
            ?: throw IOException("AI Horde did not accept the image request.")

        var completed = false
        try {
            val deadline = System.currentTimeMillis() + MAX_WAIT_MS
            while (System.currentTimeMillis() < deadline) {
                delay(POLL_INTERVAL_MS)
                val check = requestJson(
                    Request.Builder().url("$BASE_URL/v2/generate/check/$requestId").get().build()
                )
                if (check.optBoolean("faulted")) {
                    throw IOException("AI Horde could not process this scene image.")
                }
                if (check.optBoolean("done")) {
                    val status = requestJson(
                        Request.Builder().url("$BASE_URL/v2/generate/status/$requestId").get().build()
                    )
                    val generations = status.optJSONArray("generations")
                        ?: throw IOException("AI Horde finished without returning an image.")
                    val imagePayload = (0 until generations.length())
                        .asSequence()
                        .mapNotNull { generations.optJSONObject(it)?.optString("img") }
                        .firstOrNull { it.isNotBlank() && it != "null" }
                        ?: throw IOException("AI Horde returned no scene image.")
                    saveImagePayload(imagePayload, output)
                    completed = true
                    return
                }
            }
            throw IOException("AI Horde image queue timed out. The free anonymous queue may be busy.")
        } finally {
            if (!completed) {
                runCatching {
                    withContext(NonCancellable + Dispatchers.IO) {
                        val request = Request.Builder()
                            .url("$BASE_URL/v2/generate/status/$requestId")
                            .delete()
                            .build()
                        client.newCall(withHeaders(request)).execute().use { }
                    }
                }
            }
        }
    }

    private suspend fun requestJson(request: Request): JSONObject = withContext(Dispatchers.IO) {
        client.newCall(withHeaders(request)).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("message") }.getOrDefault("")
                val reason = when (response.code) {
                    429 -> "AI Horde anonymous queue is busy. Try again later."
                    503 -> "AI Horde image workers are temporarily unavailable."
                    else -> "AI Horde request failed (${response.code})${if (detail.isBlank()) "." else ": $detail"}"
                }
                throw IOException(reason)
            }
            JSONObject(body)
        }
    }

    private fun withHeaders(request: Request): Request = request.newBuilder()
        .header("apikey", ANONYMOUS_KEY)
        .header("Client-Agent", CLIENT_AGENT)
        .header("Accept", "application/json")
        .build()

    private suspend fun saveImagePayload(payload: String, output: File) = withContext(Dispatchers.IO) {
        val bytes = if (payload.startsWith("https://") || payload.startsWith("http://")) {
            val request = Request.Builder().url(payload).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("AI Horde image download failed (${response.code}).")
                response.body?.bytes() ?: throw IOException("AI Horde returned an empty image.")
            }
        } else {
            // AI Horde native image status returns a Base64-encoded WebP payload.
            val encoded = payload.substringAfter("base64,", payload).replace(Regex("\\s"), "")
            try {
                Base64.decode(encoded, Base64.DEFAULT)
            } catch (error: IllegalArgumentException) {
                throw IOException("AI Horde returned an unreadable Base64 image.", error)
            }
        }
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE_BYTES) {
            throw IOException("AI Horde returned an invalid or oversized image.")
        }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw IOException("AI Horde returned an image that Android could not decode.")
        if (bitmap.width < 256 || bitmap.height < 256) {
            bitmap.recycle()
            throw IOException("AI Horde returned an image that is too small.")
        }
        output.parentFile?.mkdirs()
        output.outputStream().use { stream ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                bitmap.recycle()
                throw IOException("Could not save the AI Horde scene image.")
            }
        }
        bitmap.recycle()
    }
}
