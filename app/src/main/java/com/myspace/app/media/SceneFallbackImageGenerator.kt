package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.myspace.app.domain.Scene
import java.io.File
import java.io.FileOutputStream
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Searches Openverse for relevant CC0/public-domain photographs when AI image generation is unavailable.
 * A locally drawn scene illustration is used only if no suitable photograph can be downloaded.
 */
class SceneFallbackImageGenerator {
    suspend fun create(scene: Scene, output: File) = withContext(Dispatchers.IO) {
        output.parentFile?.mkdirs()
        if (downloadRelatedPhoto(scene.visualPrompt, output)) return@withContext
        createIllustration(scene, output)
    }

    private fun createIllustration(scene: Scene, output: File) {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val prompt = scene.visualPrompt.lowercase()
        val seed = Math.floorMod(prompt.hashCode(), PALETTES.size)
        val colors = PALETTES[seed]
        val night = listOf("night", "evening", "dark", "moon", "stars").any { prompt.contains(it) }
        val isCity = listOf("city", "street", "building", "urban", "office").any { prompt.contains(it) }
        val isWater = listOf("ocean", "sea", "beach", "river", "lake", "water").any { prompt.contains(it) }
        val isForest = listOf("forest", "tree", "jungle", "garden", "park").any { prompt.contains(it) }
        val isRoom = listOf("room", "home", "house", "interior", "bedroom", "living").any { prompt.contains(it) }
        val hasPerson = listOf("person", "man", "woman", "boy", "girl", "child", "human", "character", "walking", "standing", "sitting").any { prompt.contains(it) }

        val sky = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, height.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), sky)

        // Atmospheric light, sun/moon and subtle stars.
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (night) 0x668DA8FF else 0x66FFE3A1 }
        canvas.drawCircle(790f, 490f, 310f, glow)
        val orb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (night) 0xFFE8EEFF.toInt() else 0xFFFFD58A.toInt() }
        canvas.drawCircle(790f, 490f, if (night) 74f else 112f, orb)
        if (night) {
            val stars = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDDEFFFFF.toInt() }
            for (i in 0 until 42) {
                val x = ((seed + i * 173) % 1000 + 40).toFloat()
                val y = ((seed / 7 + i * 97) % 760 + 40).toFloat()
                canvas.drawCircle(x, y, if (i % 5 == 0) 5f else 2.5f, stars)
            }
        }

        // Layered distant hills create depth in every scene.
        drawHill(canvas, colors[2], 1120f, 250f, 0.82f)
        drawHill(canvas, colors[3], 1300f, 190f, 1.12f)

        when {
            isWater -> drawWater(canvas, colors[4])
            isCity -> drawCity(canvas, colors[4], seed)
            isForest -> drawForest(canvas, colors[4], seed)
            isRoom -> drawRoom(canvas, colors[4])
            else -> drawMountainForeground(canvas, colors[4])
        }

        if (hasPerson) drawPerson(canvas, 540f, if (isWater || isCity || isForest) 1450f else 1510f, colors[4])

        // Custom branding is composited by SceneImageLabeler after scene generation.

        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }


    private fun downloadRelatedPhoto(prompt: String, output: File): Boolean {
        val query = prompt.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length > 3 && it !in COMMON_PROMPT_WORDS }
            .distinct()
            .take(8)
            .joinToString(" ")
            .ifBlank { prompt.take(100) }
        if (query.isBlank()) return false

        val encoded = URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url("https://api.openverse.org/v1/images/?q=$encoded&page_size=8&license=cc0%2Cpdm")
            .header("User-Agent", "AutoSpace-Android/1.0 (scene image fallback)")
            .get()
            .build()
        return try {
            val response = PHOTO_CLIENT.newCall(request).execute()
            response.use responseUse@ {
                if (!it.isSuccessful) return@responseUse false
                val results = JSONObject(it.body?.string().orEmpty()).optJSONArray("results")
                    ?: return@responseUse false
                for (index in 0 until results.length()) {
                    val item = results.optJSONObject(index) ?: continue
                    val thumbnail = item.optString("thumbnail").takeIf(String::isNotBlank)
                        ?: item.optString("url").takeIf(String::isNotBlank)
                        ?: continue
                    val imageRequest = Request.Builder()
                        .url(thumbnail)
                        .header("User-Agent", "AutoSpace-Android/1.0")
                        .get()
                        .build()
                    val imageResponse = PHOTO_CLIENT.newCall(imageRequest).execute()
                    val downloaded = imageResponse.use imageUse@ { image ->
                        if (!image.isSuccessful) return@imageUse null
                        val bytes = image.body?.bytes() ?: return@imageUse null
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: return@imageUse null
                        val valid = bitmap.width >= 480 && bitmap.height >= 480
                        bitmap.recycle()
                        if (valid) bytes else null
                    }
                    if (downloaded != null) {
                        output.writeBytes(downloaded)
                        return@responseUse true
                    }
                }
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private companion object {
        val PHOTO_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()

        val COMMON_PROMPT_WORDS = setOf(
            "photorealistic", "cinematic", "photo", "image", "frame", "detailed",
            "high", "quality", "lighting", "camera", "angle", "composition",
            "foreground", "background", "realistic", "professional", "shot",
            "wide", "close", "view", "scene", "visual", "beautiful"
        )
    }

    private fun drawHill(canvas: Canvas, color: Int, base: Float, peak: Float, spread: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val path = Path().apply {
            moveTo(0f, base)
            cubicTo(260f, base - 380f * spread, 470f, base - 300f * spread, 680f, base - 120f)
            cubicTo(830f, base - 420f * spread, 990f, base - 260f * spread, 1080f, base - 170f)
            lineTo(1080f, 1920f)
            lineTo(0f, 1920f)
            close()
        }
        canvas.drawPath(path, paint)
    }

    private fun drawWater(canvas: Canvas, color: Int) {
        val water = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 1120f, 0f, 1920f, color, 0xFF071D35.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 1120f, 1080f, 1920f, water)
        val wave = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x88DDF8FF.toInt(); style = Paint.Style.STROKE; strokeWidth = 5f }
        for (i in 0 until 12) {
            val y = 1190f + i * 58f
            val path = Path().apply {
                moveTo(-30f, y)
                cubicTo(220f, y - 28f, 360f, y + 30f, 560f, y)
                cubicTo(760f, y - 28f, 900f, y + 30f, 1110f, y)
            }
            canvas.drawPath(path, wave)
        }
    }

    private fun drawCity(canvas: Canvas, color: Int, seed: Int) {
        val building = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        val windows = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFD88A.toInt() }
        var x = -20f
        for (i in 0 until 11) {
            val w = 70f + ((seed shr (i % 12)) and 63)
            val h = 250f + ((seed / (i + 3)) and 360)
            val top = 1500f - h
            canvas.drawRect(x, top, x + w, 1920f, building)
            var wy = top + 35f
            while (wy < 1470f) {
                canvas.drawRect(x + 14f, wy, x + 25f, wy + 20f, windows)
                canvas.drawRect(x + 42f, wy, x + 53f, wy + 20f, windows)
                wy += 58f
            }
            x += w + 22f
        }
    }

    private fun drawForest(canvas: Canvas, color: Int, seed: Int) {
        val trunk = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF35251E.toInt() }
        val leaves = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        for (i in 0 until 9) {
            val x = 40f + i * 130f
            val h = 340f + ((seed shr (i % 10)) and 180)
            canvas.drawRect(x - 13f, 1450f - h / 2, x + 13f, 1920f, trunk)
            for (j in 0..2) {
                val y = 1450f - h + j * 125f
                val path = Path().apply {
                    moveTo(x, y - 100f)
                    lineTo(x - 95f, y + 85f)
                    lineTo(x + 95f, y + 85f)
                    close()
                }
                canvas.drawPath(path, leaves)
            }
        }
    }

    private fun drawRoom(canvas: Canvas, color: Int) {
        val wall = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRect(0f, 900f, 1080f, 1920f, wall)
        val window = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0x99FFE9B0.toInt() }
        canvas.drawRoundRect(RectF(130f, 520f, 540f, 1130f), 18f, 18f, window)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF3B2D2A.toInt(); style = Paint.Style.STROKE; strokeWidth = 24f }
        canvas.drawRect(130f, 520f, 540f, 1130f, frame)
        canvas.drawLine(335f, 520f, 335f, 1130f, frame)
        canvas.drawLine(130f, 820f, 540f, 820f, frame)
        val furniture = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF342B3B.toInt() }
        canvas.drawRoundRect(RectF(180f, 1350f, 900f, 1730f), 65f, 65f, furniture)
    }

    private fun drawMountainForeground(canvas: Canvas, color: Int) {
        val path = Path().apply {
            moveTo(0f, 1550f); lineTo(300f, 1110f); lineTo(510f, 1450f)
            lineTo(760f, 980f); lineTo(1080f, 1530f); lineTo(1080f, 1920f)
            lineTo(0f, 1920f); close()
        }
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }

    private fun drawPerson(canvas: Canvas, centerX: Float, groundY: Float, color: Int) {
        val silhouette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0xFF101827.toInt()
            style = Paint.Style.FILL
        }
        canvas.drawOval(RectF(centerX - 55f, groundY - 430f, centerX + 55f, groundY - 320f), silhouette)
        canvas.drawRoundRect(RectF(centerX - 78f, groundY - 320f, centerX + 78f, groundY - 90f), 58f, 58f, silhouette)
        val limbs = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFF101827.toInt(); strokeWidth = 42f; strokeCap = Paint.Cap.ROUND }
        canvas.drawLine(centerX - 50f, groundY - 270f, centerX - 155f, groundY - 105f, limbs)
        canvas.drawLine(centerX + 50f, groundY - 270f, centerX + 155f, groundY - 105f, limbs)
        canvas.drawLine(centerX - 35f, groundY - 105f, centerX - 65f, groundY, limbs)
        canvas.drawLine(centerX + 35f, groundY - 105f, centerX + 75f, groundY, limbs)
    }

    companion object {
        private val PALETTES = arrayOf(
            intArrayOf(0xFF102B4E.toInt(), 0xFF397B91.toInt(), 0xFF416A7B.toInt(), 0xFF1D465B.toInt(), 0xFF092A3A.toInt()),
            intArrayOf(0xFF3A1F54.toInt(), 0xFFB05C82.toInt(), 0xFF71436F.toInt(), 0xFF422B55.toInt(), 0xFF20152F.toInt()),
            intArrayOf(0xFF7B3E24.toInt(), 0xFFE5A65B.toInt(), 0xFFB56B39.toInt(), 0xFF75452D.toInt(), 0xFF3A261F.toInt()),
            intArrayOf(0xFF142B5A.toInt(), 0xFF5266B1.toInt(), 0xFF48548F.toInt(), 0xFF29386D.toInt(), 0xFF111B42.toInt()),
            intArrayOf(0xFF174B3D.toInt(), 0xFF72A77D.toInt(), 0xFF3C7757.toInt(), 0xFF20553F.toInt(), 0xFF0C3329.toInt())
        )
    }
}
