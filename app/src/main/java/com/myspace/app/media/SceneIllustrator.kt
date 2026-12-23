package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.myspace.app.domain.Scene
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.random.Random

/**
 * Offline procedural scene illustrator. Builds a scene-specific illustrated background
 * from the storyboard prompt; it performs no network requests and needs no API key.
 */
class SceneIllustrator {
    fun create(scene: Scene, output: File) {
        output.parentFile?.mkdirs()
        val width = 720
        val height = 1280
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val seed = (scene.visualPrompt + scene.narration + scene.id).hashCode()
        val random = Random(seed)
        val prompt = (scene.visualPrompt + " " + scene.narration).lowercase()
        val night = listOf("night", "midnight", "dark", "stars", "moon").any(prompt::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior").any(prompt::contains)
        val city = listOf("city", "town", "street", "building", "urban", "road", "market").any(prompt::contains)
        val water = listOf("sea", "ocean", "river", "lake", "beach", "water", "boat").any(prompt::contains)
        val mountain = listOf("mountain", "hill", "valley", "forest", "village", "nature").any(prompt::contains)
        val warm = listOf("sunset", "sunrise", "hope", "dream", "success", "golden").any(prompt::contains)

        val top = when {
            night -> 0xFF101B3D.toInt()
            warm -> 0xFFEF8B65.toInt()
            else -> 0xFF4D9FD1.toInt()
        }
        val bottom = when {
            night -> 0xFF29345A.toInt()
            warm -> 0xFFFFD19A.toInt()
            else -> 0xFFB9E2E9.toInt()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        // Sun / moon and soft atmospheric glow.
        val orbX = width * (0.66f + random.nextFloat() * 0.16f)
        val orbY = height * (0.18f + random.nextFloat() * 0.12f)
        paint.color = if (night) 0xFFE7EAF4.toInt() else 0xFFFFE5A3.toInt()
        canvas.drawCircle(orbX, orbY, 76f, paint)
        paint.color = if (night) 0x22DDE7FF else 0x22FFF2C7
        canvas.drawCircle(orbX, orbY, 112f, paint)

        if (!night) {
            repeat(5) {
                val x = random.nextInt(-80, width + 80).toFloat()
                val y = random.nextInt(90, 430).toFloat()
                paint.color = 0x55FFFFFF
                canvas.drawOval(RectF(x, y, x + 130f, y + 32f), paint)
                canvas.drawOval(RectF(x + 30f, y - 18f, x + 100f, y + 35f), paint)
            }
        } else {
            repeat(70) {
                paint.color = 0x99FFFFFF.toInt()
                val x = random.nextInt(width).toFloat()
                val y = random.nextInt((height * 0.52f).toInt()).toFloat()
                canvas.drawCircle(x, y, random.nextFloat() * 2.2f + 0.6f, paint)
            }
        }

        if (indoor) {
            drawRoom(canvas, paint, random, width, height, night)
        } else {
            drawHills(canvas, paint, random, width, height, mountain, warm)
            if (water) drawWater(canvas, paint, width, height, night)
            if (city) drawCity(canvas, paint, random, width, height, night)
            if (mountain && !city) drawTrees(canvas, paint, random, width, height)
            drawForeground(canvas, paint, width, height, city, water)
        }

        // Subtle vignette gives the illustrated scene depth without covering details.
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), 0f,
            intArrayOf(0x33000000, 0x00000000, 0x33000000), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        FileOutputStream(output).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun drawHills(c: Canvas, p: Paint, r: Random, w: Int, h: Int, nature: Boolean, warm: Boolean) {
        val horizon = h * 0.58f
        p.color = if (nature) 0xFF527C69.toInt() else if (warm) 0xFFB97862.toInt() else 0xFF7899A0.toInt()
        val back = Path().apply {
            moveTo(0f, horizon)
            var x = 0f
            while (x <= w) { lineTo(x, horizon - r.nextInt(30, 210)); x += 90f }
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }
        c.drawPath(back, p)
        p.color = if (nature) 0xFF315D4C.toInt() else if (warm) 0xFF8E6A57.toInt() else 0xFF587E78.toInt()
        val front = Path().apply {
            moveTo(0f, h * 0.72f)
            var x = 0f
            while (x <= w) { lineTo(x, h * 0.72f - r.nextInt(10, 115)); x += 65f }
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }
        c.drawPath(front, p)
    }

    private fun drawWater(c: Canvas, p: Paint, w: Int, h: Int, night: Boolean) {
        p.color = if (night) 0xFF243F59.toInt() else 0xFF3F9EAD.toInt()
        c.drawRect(0f, h * 0.62f, w.toFloat(), h.toFloat(), p)
        p.color = 0x66E5F5F3
        for (i in 0..22) {
            val y = h * 0.65f + i * 25f
            val x = (i * 47 % w).toFloat()
            c.drawRoundRect(RectF(x, y, x + 70f + (i % 4) * 18f, y + 4f), 3f, 3f, p)
        }
    }

    private fun drawCity(c: Canvas, p: Paint, r: Random, w: Int, h: Int, night: Boolean) {
        var x = -12f
        while (x < w) {
            val bw = r.nextInt(42, 105).toFloat()
            val bh = r.nextInt(130, 360).toFloat()
            val top = h * 0.67f - bh
            p.color = if (night) 0xFF202D43.toInt() else 0xFF526B79.toInt()
            c.drawRect(x, top, x + bw, h * 0.68f, p)
            p.color = if (night) 0xFFFFD98A.toInt() else 0x668FE0E4
            var wy = top + 24f
            while (wy < h * 0.65f) {
                var wx = x + 12f
                while (wx < x + bw - 8f) {
                    c.drawRect(wx, wy, wx + 9f, wy + 15f, p)
                    wx += 22f
                }
                wy += 34f
            }
            x += bw + 8f
        }
    }

    private fun drawTrees(c: Canvas, p: Paint, r: Random, w: Int, h: Int) {
        repeat(18) {
            val x = r.nextInt(w).toFloat()
            val y = h * (0.60f + r.nextFloat() * 0.25f)
            val size = r.nextInt(35, 85).toFloat()
            p.color = 0xFF493D32.toInt()
            c.drawRect(x - 5f, y, x + 5f, y + size, p)
            p.color = if (it % 2 == 0) 0xFF244F40.toInt() else 0xFF35664B.toInt()
            c.drawCircle(x, y - 12f, size * 0.55f, p)
        }
    }

    private fun drawForeground(c: Canvas, p: Paint, w: Int, h: Int, city: Boolean, water: Boolean) {
        if (!water) {
            p.color = if (city) 0xFF34444B.toInt() else 0xFF294C3E.toInt()
            c.drawRect(0f, h * 0.88f, w.toFloat(), h.toFloat(), p)
        }
        if (city) {
            p.color = 0xFFB8A68A.toInt()
            val road = Path().apply { moveTo(w * 0.42f, h * 0.69f); lineTo(w * 0.58f, h * 0.69f); lineTo(w * 0.96f, h.toFloat()); lineTo(w * 0.04f, h.toFloat()); close() }
            c.drawPath(road, p)
            p.color = 0xFFFFE7B0.toInt()
            for (i in 0..4) c.drawRect(w * 0.495f, h * (0.76f + i * 0.055f), w * 0.505f, h * (0.78f + i * 0.055f), p)
        }
    }

    private fun drawRoom(c: Canvas, p: Paint, r: Random, w: Int, h: Int, night: Boolean) {
        p.color = if (night) 0xFF273044.toInt() else 0xFFD7C5AC.toInt()
        c.drawRect(0f, h * 0.68f, w.toFloat(), h.toFloat(), p)
        p.color = if (night) 0xFF34445B.toInt() else 0xFFB18E70.toInt()
        c.drawRect(0f, h * 0.72f, w.toFloat(), h.toFloat(), p)
        p.color = if (night) 0xFF7D9AB0.toInt() else 0xFF8BC3D0.toInt()
        c.drawRoundRect(RectF(70f, 190f, 340f, 570f), 12f, 12f, p)
        p.color = 0xFFEEE2C9.toInt()
        p.strokeWidth = 12f
        c.drawLine(205f, 190f, 205f, 570f, p)
        c.drawLine(70f, 380f, 340f, 380f, p)
        p.color = 0xFF684A3B.toInt()
        c.drawRect(390f, 660f, 650f, 760f, p)
        c.drawRect(415f, 760f, 440f, 980f, p)
        c.drawRect(600f, 760f, 625f, 980f, p)
        p.color = 0xFFB77B50.toInt()
        c.drawRoundRect(RectF(60f, 930f, 660f, 1110f), 38f, 38f, p)
        p.color = 0xFFDFB58A.toInt()
        c.drawRoundRect(RectF(85f, 900f, 635f, 1005f), 34f, 34f, p)
        p.color = 0xFF594A42.toInt()
        c.drawRect(0f, h * 0.91f, w.toFloat(), h.toFloat(), p)
    }
}
