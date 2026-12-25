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
            val source = BitmapFactory.decodeFile(logoFile.absolutePath)
            if (source != null) {
                // Center-crop any source aspect ratio to a square before masking it as a circle.
                val cropSize = min(source.width, source.height)
                val cropLeft = (source.width - cropSize) / 2
                val cropTop = (source.height - cropSize) / 2
                val square = Bitmap.createBitmap(source, cropLeft, cropTop, cropSize, cropSize)
                if (square !== source) source.recycle()

                val diameter = 112f * scale
                val left = 32f * scale
                val top = 32f * scale
                val bounds = RectF(left, top, left + diameter, top + diameter)
                val centerX = bounds.centerX()
                val centerY = bounds.centerY()
                val radius = diameter / 2f

                // Subtle dark circular backing keeps transparent/light logos visible.
                canvas.drawCircle(
                    centerX, centerY, radius + 5f * scale,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
                )
                val saveCount = canvas.save()
                val circlePath = android.graphics.Path().apply {
                    addCircle(centerX, centerY, radius, android.graphics.Path.Direction.CW)
                }
                canvas.clipPath(circlePath)
                canvas.drawBitmap(
                    square, null, bounds,
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                canvas.restoreToCount(saveCount)
                canvas.drawCircle(
                    centerX, centerY, radius,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.WHITE
                        style = Paint.Style.STROKE
                        strokeWidth = 2f * scale
                        alpha = 150
                    }
                )
                square.recycle()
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
