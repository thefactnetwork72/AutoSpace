package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.myspace.app.domain.Scene
import java.io.File
import java.io.FileOutputStream

/**
 * Creates a lightweight, locally rendered storyboard frame when Gemini image quota is unavailable.
 * These are illustrative motion-graphic backgrounds, not AI-generated photorealistic images.
 */
class SceneFallbackImageGenerator {
    fun create(scene: Scene, output: File) {
        output.parentFile?.mkdirs()
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val seed = (scene.visualPrompt.hashCode().toLong().ushr(1) % PALETTES.size).toInt()
        val colors = PALETTES[seed]

        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), colors[0], colors[1], Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), background)

        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[2]; alpha = 95 }
        canvas.drawCircle(820f, 420f, 330f, glow)
        canvas.drawCircle(180f, 1370f, 440f, glow)

        val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[3]; alpha = 150 }
        canvas.drawOval(RectF(-180f, 1120f, 1260f, 2080f), horizonPaint)
        val foreground = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colors[4]; alpha = 210 }
        canvas.drawRoundRect(RectF(70f, 80f, 1010f, 1840f), 44f, 44f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x22000000
        })

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 34f
            letterSpacing = 0.12f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        }
        canvas.drawText("MY SPACE  /  SCENE ${scene.id.toString().padStart(2, '0')}", 120f, 190f, labelPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 72f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            setShadowLayer(12f, 0f, 5f, 0x66000000)
        }
        drawWrapped(canvas, scene.narration, 120f, 1320f, 840f, titlePaint, 88f, 5)

        val footer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xCCFFFFFF.toInt()
            textSize = 30f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        canvas.drawText("STORY VISUAL  •  ${scene.durationSec}s", 120f, 1740f, footer)

        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 92, it) }
        bitmap.recycle()
    }

    private fun drawWrapped(canvas: Canvas, text: String, x: Float, startY: Float, maxWidth: Float, paint: Paint, lineHeight: Float, maxLines: Int) {
        val words = text.trim().split(Regex("\\s+"))
        var line = ""
        var y = startY
        var count = 0
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                canvas.drawText(line, x, y, paint)
                y += lineHeight
                count++
                if (count >= maxLines) return
                line = word
            } else line = candidate
        }
        if (line.isNotEmpty() && count < maxLines) canvas.drawText(line, x, y, paint)
    }

    companion object {
        private val PALETTES = arrayOf(
            intArrayOf(0xFF172554.toInt(), 0xFF0F766E.toInt(), 0xFF67E8F9.toInt(), 0xFF164E63.toInt(), 0xFF083344.toInt()),
            intArrayOf(0xFF581C87.toInt(), 0xFFBE185D.toInt(), 0xFFF0ABFC.toInt(), 0xFF701A75.toInt(), 0xFF4A044E.toInt()),
            intArrayOf(0xFF7C2D12.toInt(), 0xFFB45309.toInt(), 0xFFFDE68A.toInt(), 0xFF78350F.toInt(), 0xFF451A03.toInt()),
            intArrayOf(0xFF1E3A8A.toInt(), 0xFF4338CA.toInt(), 0xFFA5B4FC.toInt(), 0xFF312E81.toInt(), 0xFF1E1B4B.toInt()),
            intArrayOf(0xFF14532D.toInt(), 0xFF0F766E.toInt(), 0xFF86EFAC.toInt(), 0xFF166534.toInt(), 0xFF052E16.toInt())
        )
    }
}
