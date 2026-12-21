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
        const val STORY_SYSTEM_PROMPT = """
You are a professional short-form storyteller. Write one complete, emotionally engaging story suitable for a 30-second short video.
Use the requested genre and optional topic. The story must have a clear beginning, development, and satisfying ending.
Write natural, vivid narration in Hindi by default; if the user topic is clearly written in another language, use that language. Write about 115–130 spoken words, paced naturally for a full 30-second voice-over. Include enough meaningful detail and a complete emotional arc; do not compress the narration into a short script. The narration must remain complete and must not be summarized. Avoid filler, headings, hashtags, and unsupported factual claims.
Return only the story text, not markdown or commentary.
"""
        const val SCENE_SYSTEM_PROMPT = """
Convert the supplied complete story into a concise narration-and-image-keyword storyboard for a 30-second video.
Return ONLY valid JSON with this exact shape:
{"title":"short title","scenes":[{"id":1,"narration":"spoken line only","imageKeywords":"specific English image search keywords","durationSec":6}]}
Create exactly 5 or 6 scenes. Each scene must contain ONLY these content fields: narration, imageKeywords, and durationSec (plus its id). Do not add scene descriptions, camera directions, visualPrompt prose, subtitles, captions, dialogue labels, or explanations.
The narration fields together must tell the complete supplied story in order, without omissions or added material. Write natural spoken sentences in the selected language only. Each scene narration should be a consecutive part of the story and contain enough words to be spoken naturally during that scene's allocated time. Preserve the full story text across all scenes; do not shorten, summarize, or omit sentences. The combined scene narration should be at least 105 spoken words.
For every narration line, create imageKeywords that describe the actual people, objects, action, and setting explicitly mentioned or clearly implied by THAT narration line. imageKeywords MUST be ENGLISH ONLY, 5–10 specific searchable words, suitable for finding an existing real photograph. Use concrete nouns and action words, not abstract emotions alone or generic terms. Never use a visual subject unrelated to its narration. Do not include Hindi/Devanagari, text overlays, captions, camera jargon, artistic style words, or generic filler in imageKeywords.
All durationSec values must be positive integers and sum to exactly 30. Use 5–6 seconds per scene and distribute narration evenly so the voice naturally covers the full timeline.
Do not include markdown fences or any text outside the JSON object.
"""
        private const val TEXT_MODEL = "gemini-3.5-flash-lite"
        private const val ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun writeStory(apiKey: String, type: StoryType, topic: String, language: AudioLanguage): String =
        generateText(
            apiKey, TEXT_MODEL, STORY_SYSTEM_PROMPT,
            "Write the complete story and spoken narration in ${language.label}.\nGenre: ${type.name.lowercase()}.\nTopic/idea: ${topic.ifBlank { "Choose an original inspiring idea." }}"
        )

    suspend fun createScenes(apiKey: String, story: String, language: AudioLanguage): Pair<String, List<Scene>> {
        val languageInstruction = "All spoken narration must be natural ${language.label}. imageKeywords MUST remain ENGLISH ONLY for image search, regardless of narration language. Keep the image keywords culturally and contextually consistent with each narration line. Never mix English words into Hindi narration or Hindi words into English narration."
        val raw = generateText(apiKey, TEXT_MODEL, "$SCENE_SYSTEM_PROMPT\n$languageInstruction", "Story to storyboard:\n$story", "application/json")
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = JSONObject(cleaned)
        val array = json.getJSONArray("scenes")
        val scenes = buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(Scene(id = item.optInt("id", i + 1), narration = item.getString("narration"), visualPrompt = item.optString("imageKeywords", item.optString("visualPrompt")), durationSec = item.getInt("durationSec")))
            }
        }
        require(scenes.size in 5..6) { "Gemini must return 5 or 6 scenes." }
        require(scenes.all { it.durationSec > 0 && it.narration.isNotBlank() && it.visualPrompt.isNotBlank() }) { "Gemini returned incomplete narration or image keywords." }
        require(scenes.sumOf { it.durationSec } == 30) { "Scene durations must total exactly 30 seconds." }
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
            put("generationConfig", JSONObject().put("temperature", 0.8).put("responseMimeType", responseMimeType))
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
