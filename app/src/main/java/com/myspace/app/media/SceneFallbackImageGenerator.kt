package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.myspace.app.domain.Scene
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Downloads real, openly licensed scene photos.
 * Openverse is tried first, followed by Wikimedia Commons (CC0/public-domain only).
 * No locally drawn illustrations are generated.
 */
class SceneFallbackImageGenerator {
    suspend fun create(scene: Scene, output: File) = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        val query = buildSearchQuery(scene.visualPrompt)
        if (query.isBlank()) throw IllegalStateException("Could not create a search query for scene ${scene.id}.")
        if (downloadFromOpenverse(query, output)) return@withContext
        if (downloadFromWikimedia(query, output)) return@withContext
        throw IllegalStateException("Free image search could not find a suitable photo for scene ${scene.id}. Please try again or switch to AI Horde in Settings.")
    }

    private fun buildSearchQuery(prompt: String): String {
        val terms = prompt.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 2 && it !in COMMON_WORDS }
            .distinct()
            .take(8)
        return terms.joinToString(" ").take(120)
    }

    private fun downloadFromOpenverse(query: String, output: File): Boolean {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://api.openverse.org/v1/images/?q=$encoded&page_size=10&license=cc0%2Cpdm")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return runCatching {
            val response = CLIENT.newCall(request).execute()
            response.use {
                if (!it.isSuccessful) return@use false
                val results = JSONObject(it.body?.string().orEmpty()).optJSONArray("results")
                    ?: return@use false
                val urls = buildList {
                    for (index in 0 until results.length()) {
                        val item = results.optJSONObject(index) ?: continue
                        val url = item.optString("thumbnail").takeIf(String::isNotBlank)
                            ?: item.optString("url").takeIf(String::isNotBlank)
                        if (url != null) add(url)
                    }
                }
                downloadFirstValid(urls, output)
            }
        }.getOrDefault(false)
    }

    private fun downloadFromWikimedia(query: String, output: File): Boolean {
        val encoded = URLEncoder.encode("filetype:bitmap $query", "UTF-8")
        val request = Request.Builder()
            .url("https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=12&gsrsearch=$encoded&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=1080&format=json&formatversion=2")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        return runCatching {
            val response = CLIENT.newCall(request).execute()
            response.use {
                if (!it.isSuccessful) return@use false
                val pages = JSONObject(it.body?.string().orEmpty())
                    .optJSONObject("query")?.optJSONArray("pages") ?: return@use false
                val urls = buildList {
                    for (index in 0 until pages.length()) {
                        val page = pages.optJSONObject(index) ?: continue
                        val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                        val license = info.optJSONObject("extmetadata")
                            ?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
                        val isReusableWithoutAttribution = license.contains("CC0", ignoreCase = true) ||
                            license.contains("public domain", ignoreCase = true)
                        if (!isReusableWithoutAttribution) continue
                        val url = info.optString("thumburl").takeIf(String::isNotBlank)
                            ?: info.optString("url").takeIf(String::isNotBlank)
                        if (url != null) add(url)
                    }
                }
                downloadFirstValid(urls, output)
            }
        }.getOrDefault(false)
    }

    private fun downloadFirstValid(urls: List<String>, output: File): Boolean {
        for (url in urls) {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
            val bytes = runCatching {
                CLIENT.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.bytes()
                }
            }.getOrNull() ?: continue
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val valid = bitmap.width >= 480 && bitmap.height >= 480
            if (valid) {
                FileOutputStream(output).use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
                bitmap.recycle()
                if (output.exists() && output.length() > 0L) return true
            } else {
                bitmap.recycle()
            }
        }
        return false
    }

    companion object {
        private const val USER_AGENT = "AutoSpace-Android/1.0 (free scene image search)"
        private val CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()

        private val COMMON_WORDS = setOf(
            "photorealistic", "cinematic", "photo", "image", "frame", "detailed",
            "high", "quality", "lighting", "camera", "angle", "composition",
            "foreground", "background", "realistic", "professional", "shot",
            "wide", "close", "view", "scene", "visual", "beautiful", "with",
            "from", "that", "this", "their", "there", "they", "into", "over",
            "under", "person", "people", "man", "woman", "boy", "girl"
        )
    }
}
