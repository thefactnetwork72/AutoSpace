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

data class ImageSearchResult(val attribution: String? = null, val attributionUrl: String? = null)

/** Scene-matched image search: Unsplash first when configured, then open-license sources. */
class SceneImageSearch {
    suspend fun create(scene: Scene, output: File, unsplashAccessKey: String?): ImageSearchResult? =
        withContext(Dispatchers.IO) {
            output.parentFile?.mkdirs()
            output.delete()
            val query = normalizeQuery(scene.visualPrompt)
            require(query.split(" ").size >= 3) {
                "Scene ${scene.id} has too few specific image keywords. Regenerate the scene."
            }

            val unsplash = unsplashAccessKey?.takeIf { it.isNotBlank() }?.let {
                runCatching { downloadUnsplash(query, it, output) }.getOrNull()
            }
            if (unsplash != null && isUsableImage(output)) return@withContext unsplash

            val openverse = runCatching { downloadOpenverse(query, output) }.getOrDefault(false)
            if (openverse && isUsableImage(output)) return@withContext ImageSearchResult()
            val wikimedia = runCatching { downloadWikimedia(query, output) }.getOrDefault(false)
            if (wikimedia && isUsableImage(output)) return@withContext ImageSearchResult()

            output.delete()
            null
        }

    private fun normalizeQuery(prompt: String): String =
        prompt.lowercase().replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 2 && it !in COMMON_WORDS }
            .distinct().take(10).joinToString(" ").take(120)

    private fun relevance(text: String, query: String): Int {
        val wanted = query.split(" ").filter { it.length > 2 }.toSet()
        val actual = text.lowercase().replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+")).toSet()
        return wanted.count { it in actual }
    }

    private fun downloadUnsplash(query: String, key: String, output: File): ImageSearchResult? {
        val url = "https://api.unsplash.com/search/photos?query=${enc(query)}&per_page=30&orientation=portrait&content_filter=high"
        val request = Request.Builder().url(url)
            .header("Authorization", "Client-ID $key")
            .header("Accept-Version", "v1")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT).get().build()
        return CLIENT.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                if (response.code == 401 || response.code == 403) {
                    throw IllegalStateException("Unsplash key is invalid or not authorized. Check it in Settings.")
                }
                return@use null
            }
            val json = JSONObject(response.body?.string().orEmpty())
            val results = json.optJSONArray("results") ?: return@use null
            data class Candidate(val score: Int, val image: String, val download: String, val credit: String, val profile: String)
            val candidates = buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val user = item.optJSONObject("user") ?: continue
                    val metadata = buildString {
                        append(item.optString("alt_description")).append(' ')
                        append(item.optString("description")).append(' ')
                        append(item.optString("slug")).append(' ')
                    }
                    val score = relevance(metadata, query)
                    if (score < minOf(2, query.split(" ").size)) continue
                    val image = item.optJSONObject("urls")?.optString("regular").orEmpty()
                    val download = item.optJSONObject("links")?.optString("download_location").orEmpty()
                    val name = user.optString("name").takeIf { it.isNotBlank() } ?: "Unsplash photographer"
                    val profile = user.optJSONObject("links")?.optString("html").orEmpty()
                    if (image.startsWith("https://") && download.startsWith("https://") && profile.startsWith("https://")) {
                        add(Candidate(score, image, download, "Photo by $name on Unsplash", profile + "?utm_source=autospacestudio&utm_medium=referral"))
                    }
                }
            }.sortedByDescending { it.score }

            for (candidate in candidates) {
                // Unsplash requires a download event when a photo is selected for use in a video.
                runCatching {
                    val track = Request.Builder().url(candidate.download)
                        .header("Authorization", "Client-ID $key")
                        .header("Accept-Version", "v1").get().build()
                    CLIENT.newCall(track).execute().use { }
                }
                if (downloadImage(candidate.image, output)) {
                    return@use ImageSearchResult(candidate.credit, candidate.profile)
                }
            }
            null
        }
    }

    private fun downloadOpenverse(query: String, output: File): Boolean {
        val url = "https://api.openverse.org/v1/images/?q=" + enc(query) +
            "&page_size=30&license=cc0%2Cpdm%2Cby%2Cby-sa"
        return fetchJson(url) { json ->
            val results = json.optJSONArray("results") ?: return@fetchJson false
            val candidates = buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val metadata = buildString {
                        append(item.optString("title")).append(' ')
                        append(item.optString("description")).append(' ')
                        val tags = item.optJSONArray("tags")
                        if (tags != null) for (j in 0 until tags.length()) {
                            append(tags.optJSONObject(j)?.optString("name").orEmpty()).append(' ')
                        }
                    }
                    val matches = relevance(metadata, query)
                    if (matches >= minOf(3, query.split(" ").size)) {
                        item.optString("thumbnail").takeIf(String::isNotBlank)?.let { add(matches to it) }
                        item.optString("url").takeIf(String::isNotBlank)?.let { add(matches to it) }
                    }
                }
            }.sortedByDescending { it.first }.map { it.second }
            downloadFirstValid(candidates, output)
        }
    }

    private fun downloadWikimedia(query: String, output: File): Boolean {
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=40&gsrsearch=" +
            enc(query) + "&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=1200&format=json&formatversion=2"
        return fetchJson(url) { json ->
            val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return@fetchJson false
            val candidates = buildList {
                for (i in 0 until pages.length()) {
                    val page = pages.optJSONObject(i) ?: continue
                    val title = page.optString("title")
                    val matches = relevance(title, query)
                    if (matches < minOf(3, query.split(" ").size)) continue
                    val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                    val license = info.optJSONObject("extmetadata")?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
                    val allowed = license.contains("CC0", true) || license.contains("public domain", true) ||
                        license.contains("CC BY", true) || license.contains("CC BY-SA", true)
                    if (!allowed) continue
                    info.optString("thumburl").takeIf(String::isNotBlank)?.let { add(matches to it) }
                    info.optString("url").takeIf(String::isNotBlank)?.let { add(matches to it) }
                }
            }.sortedByDescending { it.first }.map { it.second }
            downloadFirstValid(candidates, output)
        }
    }

    private fun fetchJson(url: String, consume: (JSONObject) -> Boolean): Boolean {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .header("Accept", "application/json").get().build()
        return runCatching {
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@use false
                consume(JSONObject(body))
            }
        }.getOrDefault(false)
    }

    private fun downloadFirstValid(urls: List<String>, output: File): Boolean {
        for (url in urls.distinct()) if (downloadImage(url, output)) return true
        return false
    }

    private fun downloadImage(url: String, output: File): Boolean {
        if (!url.startsWith("https://")) return false
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8").get().build()
        val bytes = runCatching {
            CLIENT.newCall(request).execute().use { response -> if (response.isSuccessful) response.body?.bytes() else null }
        }.getOrNull() ?: return false
        if (bytes.isEmpty()) return false
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
        val valid = maxOf(bitmap.width, bitmap.height) >= 480 && minOf(bitmap.width, bitmap.height) >= 200
        if (!valid) { bitmap.recycle(); return false }
        val written = runCatching {
            FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.getOrDefault(false)
        bitmap.recycle()
        return written && isUsableImage(output)
    }

    private fun isUsableImage(file: File): Boolean {
        if (!file.exists() || file.length() < 8_000L) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth >= 200 && bounds.outHeight >= 200
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val USER_AGENT = "AutoSpace-Android/1.0 (scene image search)"
        private val CLIENT = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true).build()
        private val COMMON_WORDS = setOf(
            "photorealistic", "cinematic", "photo", "image", "frame", "detailed", "high",
            "quality", "lighting", "camera", "angle", "composition", "foreground", "background",
            "realistic", "professional", "shot", "wide", "close", "view", "scene", "visual",
            "beautiful", "with", "from", "that", "this", "their", "there", "they", "into",
            "over", "under", "person", "people", "portrait", "vertical", "resolution", "style",
            "the", "and", "for", "are", "was", "were", "been", "being", "have", "has", "had",
            "its", "his", "her", "very", "more", "most", "some", "many", "each", "every",
            "against", "during", "while", "showing", "shows", "depicting", "depicts"
        )
    }
}
