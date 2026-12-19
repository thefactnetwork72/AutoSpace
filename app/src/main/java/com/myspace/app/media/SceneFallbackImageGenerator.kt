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

/** Searches public image catalogues using each scene's visual description. No image-search API keys. */
class SceneFallbackImageGenerator {
    suspend fun create(scene: Scene, output: File): Boolean = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        val query = buildSearchQuery(scene.visualPrompt)
        if (query.isBlank()) { createLastResortImage(scene, output); return@withContext false }
        val providers = listOf(
            ::downloadOpenverse,
            ::downloadWikimedia,
            ::downloadFlickr,
            ::downloadNasa,
            ::downloadLoc,
            ::downloadLoremFlickr
        )
        val downloaded = providers.any { search -> runCatching { search(query, output) }.getOrDefault(false) }
        if (!downloaded) createLastResortImage(scene, output)
        downloaded
    }

    private fun createLastResortImage(scene: Scene, output: File) {
        val bitmap = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(24, 36, 52))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 38f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val words = scene.narration.split(Regex("\\s+")).filter { it.isNotBlank() }.take(18)
        var y = 590f
        words.chunked(4).forEach { line ->
            canvas.drawText(line.joinToString(" "), 360f, y, paint)
            y += 54f
        }
        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun buildSearchQuery(prompt: String): String = prompt.lowercase()
        .replace(Regex("[^a-z0-9 ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length > 2 && it !in COMMON_WORDS }
        .take(10)
        .distinct().take(12).joinToString(" ").take(140)

    private fun downloadOpenverse(query: String, output: File): Boolean {
        val url = "https://api.openverse.org/v1/images/?q=${enc(query)}&page_size=15&license=cc0%2Cpdm%2Cby%2Cby-sa"
        return fetchJson(url) { json ->
            val results = json.optJSONArray("results") ?: return@fetchJson false
            val urls = (0 until results.length()).mapNotNull { i ->
                val item = results.optJSONObject(i) ?: return@mapNotNull null
                item.optString("thumbnail").takeIf(String::isNotBlank) ?: item.optString("url").takeIf(String::isNotBlank)
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadWikimedia(query: String, output: File): Boolean {
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrlimit=20&gsrsearch=${enc("filetype:bitmap $query")}&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=1080&format=json&formatversion=2"
        return fetchJson(url) { json ->
            val pages = json.optJSONObject("query")?.optJSONArray("pages") ?: return@fetchJson false
            val urls = buildList {
                for (i in 0 until pages.length()) {
                    val info = pages.optJSONObject(i)?.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                    val license = info.optJSONObject("extmetadata")?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
                    if (!license.contains("CC0", true) && !license.contains("public domain", true) &&
                        !license.contains("CC BY", true) && !license.contains("CC BY-SA", true)) continue
                    (info.optString("thumburl").takeIf(String::isNotBlank) ?: info.optString("url").takeIf(String::isNotBlank))?.let(::add)
                }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadFlickr(query: String, output: File): Boolean {
        val tags = query.split(" ").take(8).joinToString(",")
        val url = "https://www.flickr.com/services/feeds/photos_public.gne?tags=${enc(tags)}&tagmode=all&format=json&nojsoncallback=1"
        return fetchJson(url) { json ->
            val items = json.optJSONArray("items") ?: return@fetchJson false
            val urls = (0 until items.length()).mapNotNull { i ->
                items.optJSONObject(i)?.optJSONObject("media")?.optString("m")?.takeIf(String::isNotBlank)
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadNasa(query: String, output: File): Boolean {
        val url = "https://images-api.nasa.gov/search?q=${enc(query)}&media_type=image&page_size=20"
        return fetchJson(url) { json ->
            val items = json.optJSONObject("collection")?.optJSONArray("items") ?: return@fetchJson false
            val urls = (0 until items.length()).mapNotNull { i ->
                val item = items.optJSONObject(i) ?: return@mapNotNull null
                val links = item.optJSONArray("links") ?: return@mapNotNull null
                (0 until links.length()).mapNotNull { j ->
                    links.optJSONObject(j)?.optString("href")?.takeIf(String::isNotBlank)
                }.firstOrNull { it.contains("~thumb") || it.contains("~small") || it.endsWith(".jpg", true) || it.endsWith(".png", true) }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadLoc(query: String, output: File): Boolean {
        val url = "https://www.loc.gov/photos/?q=${enc(query)}&fo=json&c=30"
        return fetchJson(url) { json ->
            val results = json.optJSONArray("results") ?: return@fetchJson false
            val urls = (0 until results.length()).mapNotNull { i ->
                val item = results.optJSONObject(i) ?: return@mapNotNull null
                val image = item.optJSONArray("image")
                image?.optString(0)?.takeIf(String::isNotBlank)
                    ?: item.optString("image_url").takeIf(String::isNotBlank)
            }
            downloadFirstValid(urls, output)
        }
    }

    /** Last network fallback: query-driven real photos, no API key required. */
    private fun downloadLoremFlickr(query: String, output: File): Boolean {
        val words = query.split(Regex("\\s+")).filter(String::isNotBlank)
        if (words.isEmpty()) return false
        // Exact long prompts often return no match. Retry with shorter subject-focused
        // queries before giving up and using the emergency placeholder.
        val tagQueries = listOf(
            words.take(8).joinToString(","),
            words.take(5).joinToString(","),
            words.take(3).joinToString(","),
            words.take(2).joinToString(",")
        ).distinct()
        for (tags in tagQueries) {
            val url = "https://loremflickr.com/1080/1920/${enc(tags).replace("+", "%20")}"
            if (downloadFirstValid(listOf(url), output)) return true
        }
        return false
    }

    private fun fetchJson(url: String, consume: (JSONObject) -> Boolean): Boolean {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
        return runCatching {
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                consume(JSONObject(response.body?.string().orEmpty()))
            }
        }.getOrDefault(false)
    }

    private fun downloadFirstValid(urls: List<String>, output: File): Boolean {
        for (url in urls) {
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
            val bytes = runCatching {
                CLIENT.newCall(request).execute().use { response -> if (response.isSuccessful) response.body?.bytes() else null }
            }.getOrNull() ?: continue
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            val valid = bitmap.width >= 480 && bitmap.height >= 480
            if (valid) {
                FileOutputStream(output).use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) }
                bitmap.recycle()
                if (output.exists() && output.length() > 0L) return true
            } else bitmap.recycle()
        }
        return false
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val USER_AGENT = "AutoSpace-Android/1.0 (scene photo search)"
        private val CLIENT = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS).callTimeout(45, TimeUnit.SECONDS).build()
        private val COMMON_WORDS = setOf(
            "photorealistic", "cinematic", "photo", "image", "frame", "detailed", "high", "quality",
            "lighting", "camera", "angle", "composition", "foreground", "background", "realistic",
            "professional", "shot", "wide", "close", "view", "scene", "visual", "beautiful", "with",
            "from", "that", "this", "their", "there", "they", "into", "over", "under", "person",
            "people", "man", "woman", "boy", "girl", "portrait", "vertical", "resolution", "style"
        )
    }
}
