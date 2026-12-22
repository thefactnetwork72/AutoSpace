package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

/** Adds optional branding and visible Unsplash photographer credit to scene images. */
object SceneImageLabeler {
    fun applyLogo(file: File, logoFile: File? = null, attribution: String? = null) {
        if (!file.exists()) return
        val decoded = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("Scene image is invalid or could not be decoded: ${file.name}")
        val bitmap = decoded.copy(Bitmap.Config.ARGB_8888, true)
        decoded.recycle()
        val canvas = Canvas(bitmap)
        val scale = bitmap.width / 1080f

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

        if (!attribution.isNullOrBlank()) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 24f * scale
                setShadowLayer(4f * scale, 1f * scale, 1f * scale, android.graphics.Color.BLACK)
            }
            val credit = attribution.take(90)
            canvas.drawText(credit, 24f * scale, bitmap.height - 24f * scale, paint)
        }

        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}
