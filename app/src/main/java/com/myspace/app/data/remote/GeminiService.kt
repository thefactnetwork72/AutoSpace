package com.myspace.app.data.remote

import android.util.Base64
import com.myspace.app.domain.Scene
import com.myspace.app.domain.AudioLanguage
import com.myspace.app.domain.StoryType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiService @Inject constructor() {
    companion object {
        const val STORY_SYSTEM_PROMPT = """
You are a professional short-form storyteller. Write one complete, emotionally engaging story suitable for a 30-second short video.
Use the requested genre and optional topic. The story must have a clear beginning, development, and satisfying ending.
Write natural, vivid narration in Hindi by default; if the user topic is clearly written in another language, use that language. Write about 70–85 spoken words, paced naturally for a full 30-second voice-over. Include enough meaningful detail and a complete emotional arc; do not compress the narration into a 15–20 second script. Avoid filler, headings, hashtags, and unsupported factual claims.
Return only the story text, not markdown or commentary.
"""
        const val SCENE_SYSTEM_PROMPT = """
Convert the supplied complete story into a production-ready video storyboard.
Return ONLY valid JSON with this exact shape:
{"title":"short title","story":"complete story","scenes":[{"id":1,"narration":"spoken line","visualPrompt":"detailed cinematic image prompt","durationSec":6}]}
Create exactly 5 or 6 scenes. Each scene narration must cover a consecutive part of the story without omissions.
Every visualPrompt MUST be written in ENGLISH ONLY, even when narration is Hindi. Treat visualPrompt as a search-engine query for finding an existing real photograph, not as an artistic image-generation prompt. Use 5–10 specific, concrete, commonly searchable English words or a short natural English phrase naming the exact people/subject, action, place, time/setting, and important story objects. Keep the words tightly related to that scene; prefer specific nouns and action words (for example: "Indian farmer planting rice seedlings monsoon paddy field"), not vague terms such as beautiful, cinematic, realistic, professional, high quality, lighting, camera angle, composition, or detailed. Do not translate narration word-for-word; identify the actual visual subject and search for that. Do not include Hindi/Devanagari words, text overlays, captions, or generic filler in visualPrompt. The searched photograph should visually match the scene and contain no prominent writing, logos, or watermarks where possible. Keep spoken narration in the selected language only.
All durationSec values must be positive integers and sum to exactly 30. Prefer 5-6 seconds per scene. Distribute the full 70–85 spoken words across the scenes so narration continues naturally throughout the entire 30-second timeline; avoid very short one-line scenes.
Do not include markdown fences or any text outside the JSON object.
"""
        private const val TEXT_MODEL = "gemini-3.5-flash-lite"
        private const val IMAGE_MODEL = "gemini-3.1-flash-lite-image"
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
        val languageInstruction = "All spoken narration must be natural ${language.label}. visualPrompt MUST remain ENGLISH ONLY for image search, regardless of narration language. Keep the visuals culturally and contextually consistent with the story. Never mix English words into Hindi narration or Hindi words into English narration."
        val raw = generateText(apiKey, TEXT_MODEL, "$SCENE_SYSTEM_PROMPT\n$languageInstruction", "Story to storyboard:\n$story", "application/json")
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = JSONObject(cleaned)
        val array = json.getJSONArray("scenes")
        val scenes = buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(Scene(id = item.optInt("id", i + 1), narration = item.getString("narration"), visualPrompt = item.getString("visualPrompt"), durationSec = item.getInt("durationSec")))
            }
        }
        require(scenes.size in 5..6) { "Gemini must return 5 or 6 scenes." }
        require(scenes.all { it.durationSec > 0 && it.narration.isNotBlank() && it.visualPrompt.isNotBlank() }) { "Gemini returned incomplete scene data." }
        require(scenes.sumOf { it.durationSec } == 30) { "Scene durations must total exactly 30 seconds." }
        return json.optString("title", "My Space Story") to scenes
    }

    suspend fun generateSceneImage(apiKey: String, prompt: String, output: File, ratio: String = "9:16") {
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", "Create a cinematic, high-quality $ratio aspect-ratio image. $prompt")
                ))))
                put("generationConfig", JSONObject()
                    .put("responseModalities", JSONArray().put("IMAGE"))
                    .put("imageConfig", JSONObject().put("aspectRatio", ratio)))
            }
            val response = execute(apiKey, IMAGE_MODEL, body)
            val candidates = response.optJSONArray("candidates") ?: throw IOException("Image response had no candidates.")
            val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw IOException("Image response was empty.")
            var saved = false
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i)
                val inline = part?.optJSONObject("inlineData") ?: part?.optJSONObject("inline_data")
                val encoded = inline?.optString("data").orEmpty()
                if (encoded.isNotBlank()) {
                    output.parentFile?.mkdirs()
                    output.writeBytes(Base64.decode(encoded, Base64.DEFAULT))
                    saved = true
                    break
                }
            }
            if (!saved) throw IOException("Gemini did not return an image. Check image model access and API quota.")
        }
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
