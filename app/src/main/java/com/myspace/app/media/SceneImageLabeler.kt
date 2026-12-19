package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/** Burns scene narration captions and the user's logo into each scene image. */
object SceneImageLabeler {
    fun apply(file: File, narration: String, logoFile: File? = null) {
        if (!file.exists()) return
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("Scene image is invalid or could not be decoded: ${file.name}")
        val bitmap = decoded.copy(Bitmap.Config.ARGB_8888, true)
        decoded.recycle()
        val canvas = Canvas(bitmap)
        val scale = bitmap.width / 1080f

        // Brand mark stays on the left side near the top of every video scene.
        if (logoFile != null && logoFile.exists()) {
            val logo = BitmapFactory.decodeFile(logoFile.absolutePath)
            if (logo != null) {
                val factor = min((190f * scale) / logo.width, (112f * scale) / logo.height).coerceAtMost(1f)
                val width = logo.width * factor
                val height = logo.height * factor
                val left = 32f * scale
                val top = 32f * scale
                canvas.drawRoundRect(
                    RectF(left - 10f * scale, top - 8f * scale, left + width + 10f * scale, top + height + 8f * scale),
                    12f * scale, 12f * scale,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
                )
                canvas.drawBitmap(
                    logo, null, RectF(left, top, left + width, top + height),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                logo.recycle()
            }
        }

        // Each scene's spoken line is centered in the frame with a readable backdrop.
        val maxTextWidth = bitmap.width * 0.86f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textAlign = Paint.Align.CENTER
            textSize = 38f * scale
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setShadowLayer(3f * scale, 0f, 1f * scale, 0x99000000.toInt())
        }
        val words = narration.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val lines = mutableListOf<String>()
        var line = ""
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) <= maxTextWidth || line.isEmpty()) {
                line = candidate
            } else {
                lines += line
                line = word
            }
        }
        if (line.isNotEmpty()) lines += line
        val visibleLines = if (lines.size > 4) lines.take(3) + (lines[3].take(24) + "…") else lines
        if (visibleLines.isNotEmpty()) {
            val lineHeight = 48f * scale
            val boxHeight = visibleLines.size * lineHeight + 34f * scale
            val boxWidth = bitmap.width * 0.92f
            val boxLeft = (bitmap.width - boxWidth) / 2f
            val boxTop = (bitmap.height - boxHeight) / 2f
            val box = RectF(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight)
            canvas.drawRoundRect(box, 20f * scale, 20f * scale, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x99000000.toInt()
            })
            val firstBaseline = box.centerY() - ((visibleLines.size - 1) * lineHeight / 2f) + 12f * scale
            visibleLines.forEachIndexed { index, caption ->
                canvas.drawText(caption, bitmap.width / 2f, firstBaseline + index * lineHeight, paint)
            }
        }

        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}