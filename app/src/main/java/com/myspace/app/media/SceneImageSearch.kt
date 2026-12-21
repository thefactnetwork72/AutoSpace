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

/** Downloads real scene photos to app-private storage; never substitutes a placeholder. */
class SceneImageSearch {
    suspend fun create(scene: Scene, output: File): Boolean = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        output.delete()
        val queries = buildSearchQueries(scene.visualPrompt)
        require(queries.isNotEmpty()) { "Scene " + scene.id + " has no usable image-search keywords. Regenerate the scene." }

        val providers: List<(String, File) -> Boolean> = listOf(
            ::downloadOpenverse, ::downloadWikimedia, ::downloadFlickr, ::downloadNasa, ::downloadLoc
        )
        var found = false
        for (query in queries) {
            for (provider in providers) {
                output.delete()
                val success = runCatching { provider(query, output) }.getOrDefault(false)
                if (success && isUsableImage(output)) {
                    found = true
                    break
                }
                output.delete()
            }
            if (found) break
        }
        require(found) {
            "No downloadable image was found for scene " + scene.id +
                ". Tried " + queries.size + " relevant searches across 5 providers. Check internet and retry."
        }
        true
    }

    private fun buildSearchQueries(prompt: String): List<String> {
        val words = prompt.lowercase().replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+")).filter { it.length > 2 && it !in COMMON_WORDS }.distinct()
        return listOf(
            words.take(8).joinToString(" "),
            words.take(5).joinToString(" "),
            words.take(3).joinToString(" "),
            words.takeLast(5).joinToString(" ")
        ).map { it.trim().take(120) }.filter { it.split(" ").size >= 2 }.distinct()
    }

    private fun downloadOpenverse(query: String, output: File): Boolean {
        val url = "https://api.openverse.org/v1/images/?q=" + enc(query) + "&page_size=20&license=cc0%2Cpdm%2Cby%2Cby-sa"
        return fetchJson(url) { json ->
            val results = json.optJSONArray("results") ?: return@fetchJson false
            val urls = buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    item.optString("thumbnail").takeIf(String::isNotBlank)?.let(::add)
                    item.optString("url").takeIf(String::isNotBlank)?.let(::add)
                }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadWikimedia(query: String, output: File): Boolean {
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=30&gsrsearch=" +
            enc(query) + "&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=1200&format=json&formatversion=2"
        return fetchJson(url) { json ->
            val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return@fetchJson false
            val urls = buildList {
                for (i in 0 until pages.length()) {
                    val info = pages.optJSONObject(i)?.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                    val license = info.optJSONObject("extmetadata")?.optJSONObject("LicenseShortName")
                        ?.optString("value").orEmpty()
                    val allowed = license.contains("CC0", true) || license.contains("public domain", true) ||
                        license.contains("CC BY", true) || license.contains("CC BY-SA", true)
                    if (!allowed) continue
                    info.optString("thumburl").takeIf(String::isNotBlank)?.let(::add)
                    info.optString("url").takeIf(String::isNotBlank)?.let(::add)
                }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadFlickr(query: String, output: File): Boolean {
        val tags = query.split(" ").take(6).joinToString(",")
        val url = "https://www.flickr.com/services/feeds/photos_public.gne?tags=" + enc(tags) +
            "&tagmode=any&format=json&nojsoncallback=1"
        return fetchJson(url) { json ->
            val items = json.optJSONArray("items") ?: return@fetchJson false
            val urls = (0 until items.length()).mapNotNull { i ->
                items.optJSONObject(i)?.optJSONObject("media")?.optString("m")?.takeIf(String::isNotBlank)
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadNasa(query: String, output: File): Boolean {
        val url = "https://images-api.nasa.gov/search?q=" + enc(query) + "&media_type=image&page_size=30"
        return fetchJson(url) { json ->
            val items = json.optJSONObject("collection")?.optJSONArray("items") ?: return@fetchJson false
            val urls = (0 until items.length()).mapNotNull { i ->
                val item = items.optJSONObject(i) ?: return@mapNotNull null
                val links = item.optJSONArray("links") ?: return@mapNotNull null
                (0 until links.length()).mapNotNull { j ->
                    links.optJSONObject(j)?.optString("href")?.takeIf(String::isNotBlank)
                }.firstOrNull { it.contains("~medium") || it.contains("~large") ||
                    it.contains("~orig") || it.endsWith(".jpg", true) || it.endsWith(".png", true) }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadLoc(query: String, output: File): Boolean {
        val url = "https://www.loc.gov/photos/?q=" + enc(query) + "&fo=json&c=30"
        return fetchJson(url) { json ->
            val results = json.optJSONArray("results") ?: return@fetchJson false
            val urls = buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    item.optJSONArray("image")?.optString(0)?.takeIf(String::isNotBlank)?.let(::add)
                    item.optString("image_url").takeIf(String::isNotBlank)?.let(::add)
                }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun fetchJson(url: String, consume: (JSONObject) -> Boolean): Boolean {
        val request = Request.Builder().url(url.replaceFirst("http://", "https://"))
            .header("User-Agent", USER_AGENT).header("Accept", "application/json").get().build()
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
        for (url in urls.distinct()) {
            if (!url.startsWith("https://") && !url.startsWith("http://")) continue
            val request = Request.Builder().url(url.replaceFirst("http://", "https://"))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8").get().build()
            val bytes = runCatching {
                CLIENT.newCall(request).execute().use { response ->
                    if (response.isSuccessful) response.body?.bytes() else null
                }
            }.getOrNull() ?: continue
            if (bytes.isEmpty()) continue
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val valid = maxOf(bitmap.width, bitmap.height) >= 480 && minOf(bitmap.width, bitmap.height) >= 200
            if (valid) {
                val written = runCatching {
                    FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                }.getOrDefault(false)
                bitmap.recycle()
                if (written && isUsableImage(output)) return true
            } else bitmap.recycle()
        }
        return false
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
            "against", "during", "while"
        )
    }
}
