package com.myspace.app.data.remote

import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiService @Inject constructor() {
    companion object {
        private const val STORY_SYSTEM_PROMPT = """
You are an engaging short-video storyteller. Write a complete, compelling story designed for an approximately 1-minute video.
Write natural, easy-to-speak narration in the exact language specified by the user. Target approximately 110–125 spoken words so the narration naturally fills about 60 seconds at a normal speaking pace.
Use a clear hook, meaningful development, and a satisfying or memorable ending. Include concrete events and emotional progression; do not pad with repetition or filler. Avoid headings, hashtags, and long visual descriptions.
Return only the story text.
"""
        private const val SCENE_SYSTEM_PROMPT = """
Split the supplied story into exactly 8, 9, or 10 short video scenes.
Return ONLY valid JSON in this exact shape:
{"title":"short title","scenes":[{"id":1,"narration":"A concise narration line.","scene":"A concise English visual scene description.","durationSec":6}]}
For EVERY scene:
- narration MUST be natural, concise spoken narration in the exact language specified by the user (about 11–15 words per scene).
- scene MUST be ENGLISH ONLY, concise (about 6–12 words), describing the actual visible setting, subjects, objects and action for an illustrator. It is a visual scene description, NOT search keywords.
- narration and scene must describe the SAME moment. Do not add unrelated visual details.
- Keep both fields short and concrete. No camera jargon, no captions, no text overlays, no explanations.
Across all scenes, narration must preserve the complete story in order without adding unrelated content. Keep the combined narration around 110–125 words, enough for approximately one minute of natural narration.
All durationSec values must be positive integers and their sum should be approximately 60 seconds; any total from 55 to 65 seconds is acceptable. Prefer balanced scene durations.
Do not include markdown fences or text outside the JSON object.
"""
        private const val TEXT_MODEL = "gemini-3.5-flash-lite"
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

     suspend fun writeStory(apiKey: String, type: StoryType, topic: String, language: AudioLanguage): String {
        val languageInstruction = if (language == AudioLanguage.HINDI) {
            "Write the complete story and spoken narration in natural Hindi using Devanagari script only."
        } else {
            "Write the complete story and spoken narration in natural, fluent English only. Do not use Hindi or Devanagari."
        }
        return generateText(
            apiKey, TEXT_MODEL, STORY_SYSTEM_PROMPT,
            "$languageInstruction\nGenre: ${type.name.lowercase()}.\nTopic/idea: ${topic.ifBlank { "Choose an original inspiring idea." }}"
        )
    }

    suspend fun createScenes(apiKey: String, story: String, language: AudioLanguage): Pair<String, List<Scene>> {
        val languageInstruction = if (language == AudioLanguage.HINDI) {
            "Narration MUST be concise, natural Hindi written in Devanagari script only. Do not write English narration."
        } else {
            "Narration MUST be concise, natural English only. Do not write Hindi or Devanagari narration."
        } + " The scene field MUST remain concise English visual description only, never image-search keywords. Each English scene must depict the exact moment spoken in its narration."
        val raw = generateText(apiKey, TEXT_MODEL, "$SCENE_SYSTEM_PROMPT\n$languageInstruction", "Story to storyboard:\n$story", "application/json")
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = JSONObject(cleaned)
        val array = json.getJSONArray("scenes")
        val scenes = buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(Scene(id = item.optInt("id", i + 1), narration = item.getString("narration"), visualPrompt = item.optString("scene", item.optString("visualPrompt")), durationSec = item.getInt("durationSec")))
            }
        }
        require(scenes.size in 8..10) { "Gemini must return 8, 9, or 10 scenes for a one-minute video." }
        require(scenes.map { it.id }.distinct().size == scenes.size) { "Every scene must have a unique ID. Duplicate scene IDs can overwrite scene images." }
        require(scenes.all { it.durationSec > 0 && it.narration.isNotBlank() && it.visualPrompt.isNotBlank() && it.narration.length <= 180 && it.visualPrompt.length <= 180 }) { "Gemini returned incomplete or overly long scene text." }
        val totalDuration = scenes.sumOf { it.durationSec }
        require(totalDuration in 55..65) { "Scene durations must total approximately 60 seconds (55–65 seconds)." }
        return json.optString("title", "My Space Story") to scenes
    }

    private suspend fun generateText(
        apiKey: String,
        model: String,
        systemPrompt: String,
        prompt: String,
        responseMimeType: String = "text/plain"
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            put("generationConfig", JSONObject().put("responseMimeType", responseMimeType))
        }
        val response = execute(apiKey, model, body)
        val candidates = response.optJSONArray("candidates") ?: throw IOException("Gemini returned no candidates.")
        val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IOException("Gemini returned an empty response.")
        buildString {
            for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text").orEmpty())
        }.trim().also { if (it.isBlank()) throw IOException("Gemini returned empty text.") }
    }

    private fun execute(apiKey: String, model: String, body: JSONObject): JSONObject {
        require(apiKey.isNotBlank()) { "Gemini API key is missing. Open Settings to add it." }
        val request = Request.Builder()
            .url("$ENDPOINT/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val httpResponse = try {
            client.newCall(request).execute()
        } catch (error: java.net.UnknownHostException) {
            throw IOException("No internet connection. Connect to the internet and try again.", error)
        } catch (error: java.net.SocketTimeoutException) {
            throw IOException("Gemini took too long to respond. Please try again.", error)
        }
        httpResponse.use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching { JSONObject(text).getJSONObject("error").optString("message") }.getOrDefault(text)
                when (response.code) {
                    400, 401, 403 -> throw IOException("API key invalid or request rejected: $message")
                    429 -> throw IOException("Gemini quota exceeded or rate limited. Try again later.")
                    else -> throw IOException("Gemini error (${response.code}): $message")
                }
            }
            return JSONObject(text)
        }
    }
}
