package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream

object SceneImageLabeler {
    fun apply(file: File, label: String) {
        val cleanLabel = label.trim().take(32)
        if (cleanLabel.isEmpty() || !file.exists()) return
        val source = android.graphics.BitmapFactory.decodeFile(file.absolutePath) ?: return
        val bitmap = source.copy(Bitmap.Config.ARGB_8888, true)
        source.recycle()
        val canvas = Canvas(bitmap)
        val scale = bitmap.width / 1080f
        val text = cleanLabel
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 30f * scale
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setShadowLayer(5f * scale, 0f, 2f * scale, 0xCC000000.toInt())
        }
        val pad = 28f * scale
        val textWidth = textPaint.measureText(text).coerceAtMost(bitmap.width - pad * 2 - 30f * scale)
        val boxWidth = textWidth + 30f * scale
        val left = ((bitmap.width - boxWidth) / 2f).coerceAtLeast(0f)
        val bounds = RectF(left, pad, left + boxWidth, pad + 64f * scale)
        val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
        canvas.drawRoundRect(bounds, 14f * scale, 14f * scale, background)
        canvas.drawText(text, bounds.left + 15f * scale, bounds.top + 42f * scale, textPaint)
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}