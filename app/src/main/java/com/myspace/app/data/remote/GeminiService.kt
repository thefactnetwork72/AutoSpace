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
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class GeminiService @Inject constructor() {
    companion object {
        private const val STORY_SYSTEM_PROMPT = """
You are a skilled short-film storyteller. Create an original, emotionally engaging story that can be divided into 8–10 chronological scenes, preferably 8 for a video near one minute.
Build a clear beginning, rising action, meaningful turning point, and satisfying ending. Give the main character a recognizable goal, a believable obstacle, and a visible change by the end. Use concrete events rather than generic motivational statements. Keep cause and effect clear: every major event should follow naturally from the previous one.
Use specific, memorable details and natural human emotion, but avoid melodrama, repeated ideas, clichés, random twists, and unnecessary side characters. Maintain consistent character names, relationships, clothing-relevant details, locations, and important objects throughout the story.
Write fluent, easy-to-speak narration in the exact language requested. Keep each scene's spoken line concise enough for about 6 seconds (usually 8–14 words); distribute information across scenes instead of rushing. Make the final beat emotionally earned and memorable.
Avoid headings, hashtags, production notes, and long visual descriptions. Return only the story text.
"""
        private const val SCENE_SYSTEM_PROMPT = """
Split the supplied story into exactly 8, 9, or 10 chronological video scenes.
Return ONLY valid JSON in this exact shape:
{"title":"short title","scenes":[{"id":1,"narration":"A concise narration line.","scene":"A concise English visual scene description.","subject":"A specific visible subject.","action":"A single explicit physical action with movement and contact.","objects":["Exact object one"],"environment":"Specific setting and relevant layout.","durationSec":6}]}
For EVERY scene:
- narration MUST be natural, engaging spoken narration in the exact language specified by the user, concise enough for about 6 seconds of speech (usually 8–14 words).
- scene MUST be ENGLISH ONLY (about 25–35 words) and describe one specific, drawable moment. Also fill subject, action, objects, and environment as separate structured fields. subject identifies every visible actor; action is one precise physical verb phrase; objects lists only the exact named objects the actor touches or uses; environment names the actual place and useful layout.\n- action MUST be animatable as a short sequence: start pose, root/body movement, limb/joint movement, exact contact point, object response/state change, and end pose. For travel, the character's root position must change across the scene; for stationary work, feet remain planted while the relevant joints and tool/object move.
- narration and scene MUST describe the exact SAME event at the same point in the story. Translate the spoken action into visible physical action; do not merely illustrate the general topic or mood.
- Every important person, animal, and object explicitly mentioned in that narration line must appear in subject/objects/scene as appropriate. Preserve who does what to whom/what; never omit the target of an action.
- Do not replace a concrete event with a generic landscape, a standing character, symbolic scenery, or unrelated props. Do not invent a different action.
- Describe actions as observable physical behavior, not abstract intent: show hands touching/gripping/moving the named object, feet moving or staying planted as appropriate, and the object changing position/state when the narration says it does.
- If an action has multiple steps, show the most important visible step in this scene; preserve the story's action sequence across later scenes. Never substitute walking/idle gestures for a different action.
- Keep the story beats in chronological order. Each scene must advance the story and must not repeat a previous scene's action.
- Preserve character identity, clothing, relationships, important object ownership, and location continuity across all scenes. If an object is picked up, moved, damaged, or handed over, carry that changed state into later scenes.
- Vary shot-worthy physical actions across scenes; do not make every scene a standing pose or repeat the same hand gesture. Use a clear start, action/contact moment, and end state suitable for animation.
- Match facial emotion and body language to the narration's emotional beat without replacing the narrated physical action.
- No camera jargon, captions, text overlays, or explanations. Do not add props that are not named or logically required by the exact action. Before returning JSON, check each narration/scene pair individually for exact event alignment and rewrite any mismatched pair.
Across all scenes, narration must preserve the complete story in order without adding unrelated content. Set durationSec to 6 for every scene. The renderer holds each scene for exactly 6 seconds; transitions are separate 2-second clips. Prefer 8 scenes, and use 9 or 10 only when the story genuinely needs them. Target a complete video close to one minute.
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

    suspend fun validateApiKey(apiKey: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", "Reply OK.")))
            ))
            put("generationConfig", JSONObject().put("maxOutputTokens", 1))
        }
        execute(apiKey.trim(), TEXT_MODEL, body)
        Unit
    }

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
                val objectsJson = item.optJSONArray("objects") ?: JSONArray()
                val objects = buildList {
                    for (objectIndex in 0 until objectsJson.length()) add(objectsJson.optString(objectIndex).trim())
                }.filter { it.isNotBlank() }.distinct().take(8)
                add(Scene(
                    id = item.optInt("id", i + 1),
                    narration = item.getString("narration"),
                    visualPrompt = item.optString("scene", item.optString("visualPrompt")),
                    durationSec = item.getInt("durationSec"),
                    subjectDescription = item.optString("subject"),
                    actionDescription = item.optString("action"),
                    objectDescriptions = objects,
                    environmentDescription = item.optString("environment")
                ))
            }
        }
        require(scenes.size in 8..10) { "Gemini must return 8, 9, or 10 story scenes." }
        require(scenes.map { it.id }.distinct().size == scenes.size) { "Every scene must have a unique ID. Duplicate scene IDs can overwrite scene images." }
        require(scenes.all { it.durationSec > 0 && it.narration.isNotBlank() && it.visualPrompt.isNotBlank() && it.visualPrompt.length <= 260 && it.subjectDescription.isNotBlank() && it.actionDescription.isNotBlank() && it.environmentDescription.isNotBlank() }) { "Gemini returned an incomplete scene action plan. Regenerate scenes with a subject, physical action, and setting." }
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

    private suspend fun execute(apiKey: String, model: String, body: JSONObject): JSONObject {
        require(apiKey.isNotBlank()) { "Gemini API key is missing. Open Settings to add it." }
        val request = Request.Builder()
            .url("$ENDPOINT/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        for (attempt in 0..4) {
            val response = try {
                client.newCall(request).execute()
            } catch (error: java.net.UnknownHostException) {
                throw IOException("No internet connection. Connect to the internet and try again.", error)
            } catch (error: java.net.SocketTimeoutException) {
                if (attempt == 4) throw IOException("Gemini took too long to respond after 5 attempts. Please try again.", error)
                delay(1_500L * (1L shl attempt))
                continue
            }
            response.use { result ->
                val text = result.body?.string().orEmpty()
                if (result.isSuccessful) return JSONObject(text)

                val message = runCatching {
                    JSONObject(text).getJSONObject("error").optString("message")
                }.getOrDefault(text)
                val rateLimited = result.code == 429 &&
                    (message.contains("rate", true) || message.contains("too many", true) ||
                     message.contains("high demand", true) || message.contains("overloaded", true))
                val retryable = result.code in setOf(500, 502, 503, 504) || rateLimited

                if (retryable && attempt < 4) {
                    val retryAfterMs = result.header("Retry-After")?.toLongOrNull()?.times(1_000L)
                    delay((retryAfterMs ?: (1_500L * (1L shl attempt))).coerceIn(1_000L, 20_000L))
                    return@use
                }
                when (result.code) {
                    400, 401, 403 -> throw IOException("Incorrect API key")
                    429 -> throw IOException("Gemini quota/rate limit reached: $message")
                    503 -> throw IOException("Gemini is under high demand. Automatic retries were attempted across 5 attempts; please wait briefly and try again. $message")
                    else -> throw IOException("Gemini error (${result.code}): $message")
                }
            }
            if (attempt == 4) break
        }
        throw IOException("Gemini is temporarily busy. Please try again in a moment.")
    }
}
