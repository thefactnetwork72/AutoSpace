package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.myspace.app.data.settings.SceneImageSource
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

/** Scene-aware photo search using one of five selectable providers. */
class SceneFallbackImageGenerator {
    suspend fun create(scene: Scene, output: File, source: SceneImageSource, apiKey: String?) = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        val query = buildSearchQuery(scene.visualPrompt)
        if (query.isBlank()) throw IllegalStateException("Could not create a search query for scene ${scene.id}.")
        if (source.requiresApiKey && apiKey.isNullOrBlank()) {
            throw IllegalStateException("Add the free ${source.label} API key in Settings, or select Openverse/Wikimedia Commons.")
        }
        val downloaded = when (source) {
            SceneImageSource.OPENVERSE -> downloadOpenverse(query, output)
            SceneImageSource.WIKIMEDIA -> downloadWikimedia(query, output)
            SceneImageSource.PIXABAY -> downloadPixabay(query, apiKey!!, output)
            SceneImageSource.PEXELS -> downloadPexels(query, apiKey!!, output)
            SceneImageSource.UNSPLASH -> downloadUnsplash(query, apiKey!!, output)
        }
        if (!downloaded) throw IllegalStateException("${source.label} could not find/download a suitable image for scene ${scene.id}. Try another image source in Settings.")
    }

    private fun buildSearchQuery(prompt: String): String = prompt.lowercase()
        .replace(Regex("[^a-z0-9 ]"), " ")
        .split(Regex("\\s+"))
        .filter { it.length > 2 && it !in COMMON_WORDS }
        .distinct().take(8).joinToString(" ").take(120)

    private fun downloadOpenverse(query: String, output: File): Boolean {
        val url = "https://api.openverse.org/v1/images/?q=${enc(query)}&page_size=15&license=cc0%2Cpdm"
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
                    if (!license.contains("CC0", true) && !license.contains("public domain", true)) continue
                    (info.optString("thumburl").takeIf(String::isNotBlank) ?: info.optString("url").takeIf(String::isNotBlank))?.let(::add)
                }
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadPixabay(query: String, key: String, output: File): Boolean {
        val url = "https://pixabay.com/api/?key=${enc(key)}&q=${enc(query)}&image_type=photo&orientation=vertical&safesearch=true&per_page=15"
        return fetchJson(url) { json ->
            val hits = json.optJSONArray("hits") ?: return@fetchJson false
            val urls = (0 until hits.length()).mapNotNull { i ->
                val item = hits.optJSONObject(i) ?: return@mapNotNull null
                item.optString("largeImageURL").takeIf(String::isNotBlank) ?: item.optString("webformatURL").takeIf(String::isNotBlank)
            }
            downloadFirstValid(urls, output)
        }
    }

    private fun downloadPexels(query: String, key: String, output: File): Boolean {
        val request = Request.Builder().url("https://api.pexels.com/v1/search?query=${enc(query)}&orientation=portrait&per_page=15")
            .header("Authorization", key).header("User-Agent", USER_AGENT).get().build()
        return runCatching {
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val photos = JSONObject(response.body?.string().orEmpty()).optJSONArray("photos") ?: return@use false
                val urls = (0 until photos.length()).mapNotNull { i ->
                    photos.optJSONObject(i)?.optJSONObject("src")?.optString("large2x")?.takeIf(String::isNotBlank)
                }
                downloadFirstValid(urls, output)
            }
        }.getOrDefault(false)
    }

    private fun downloadUnsplash(query: String, key: String, output: File): Boolean {
        val request = Request.Builder().url("https://api.unsplash.com/search/photos?query=${enc(query)}&orientation=portrait&per_page=15")
            .header("Authorization", "Client-ID $key").header("User-Agent", USER_AGENT).get().build()
        return runCatching {
            CLIENT.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val results = JSONObject(response.body?.string().orEmpty()).optJSONArray("results") ?: return@use false
                val urls = (0 until results.length()).mapNotNull { i ->
                    results.optJSONObject(i)?.optJSONObject("urls")?.optString("regular")?.takeIf(String::isNotBlank)
                }
                downloadFirstValid(urls, output)
            }
        }.getOrDefault(false)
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
            "people", "man", "woman", "boy", "girl"
        )
    }
}
