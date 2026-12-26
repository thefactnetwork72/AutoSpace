package com.myspace.app.media

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Original AutoSpace 2D character-design set.
 * All silhouettes, palettes and role accessories are drawn procedurally in-app;
 * no third-party character artwork or unlicensed sprite sheets are bundled.
 */
internal object CharacterDesignLibrary {
    enum class Accessory { NONE, CHEF_HAT, FARMER_HAT, MEDICAL_STETHOSCOPE, POLICE_CAP, HARD_HAT, TEACHER_GLASSES, STUDENT_BAG, SHOP_APRON, ELDER_GLASSES, ARTIST_BERET, NURSE_CROSS }

    data class Design(
        val id: String,
        val outfit: Int,
        val trousers: Int,
        val accent: Int,
        val accessory: Accessory
    )

    private val designs = listOf(
        Design("teacher", 0xFF315B78.toInt(), 0xFF343D4C.toInt(), 0xFFFFD16A.toInt(), Accessory.TEACHER_GLASSES),
        Design("doctor", 0xFFE8ECEB.toInt(), 0xFF536D7C.toInt(), 0xFFCE5B58.toInt(), Accessory.MEDICAL_STETHOSCOPE),
        Design("nurse", 0xFF79B9B2.toInt(), 0xFF3C6574.toInt(), 0xFFFFFFFF.toInt(), Accessory.NURSE_CROSS),
        Design("farmer", 0xFF63834B.toInt(), 0xFF79543A.toInt(), 0xFFD7B36A.toInt(), Accessory.FARMER_HAT),
        Design("chef", 0xFFF0EDE4.toInt(), 0xFF414A56.toInt(), 0xFFB95B46.toInt(), Accessory.CHEF_HAT),
        Design("police", 0xFF263F68.toInt(), 0xFF24354D.toInt(), 0xFFFFD16A.toInt(), Accessory.POLICE_CAP),
        Design("builder", 0xFFE28A32.toInt(), 0xFF4C5962.toInt(), 0xFFFFD16A.toInt(), Accessory.HARD_HAT),
        Design("student", 0xFFB95D50.toInt(), 0xFF344E70.toInt(), 0xFFFFD16A.toInt(), Accessory.STUDENT_BAG),
        Design("shopkeeper", 0xFF8A5D86.toInt(), 0xFF554B4A.toInt(), 0xFFE8C58C.toInt(), Accessory.SHOP_APRON),
        Design("artist", 0xFF557E82.toInt(), 0xFF3E4653.toInt(), 0xFFE6A45E.toInt(), Accessory.ARTIST_BERET),
        Design("elder", 0xFF776A91.toInt(), 0xFF4D5260.toInt(), 0xFFC8B99A.toInt(), Accessory.ELDER_GLASSES)
    )

    fun resolve(prompt: String, seed: Int): Design {
        val text = prompt.lowercase()
        val aliases = listOf(
            designs[0] to listOf("teacher", " शिक्ष", "अध्यापक", "शिक्षक", "गुरु"),
            designs[1] to listOf("doctor", "surgeon", "physician", "डॉक्टर", "चिकित्सक"),
            designs[2] to listOf("nurse", "नर्स"),
            designs[3] to listOf("farmer", "किसान", "खेती", "खेत में"),
            designs[4] to listOf("chef", "cook", "कुक", "रसोइया", "बावर्ची"),
            designs[5] to listOf("police", "policeman", "officer", "पुलिस", "सिपाही"),
            designs[6] to listOf("builder", "construction worker", "worker", "मजदूर", "निर्माण"),
            designs[7] to listOf("student", "schoolboy", "schoolgirl", "विद्यार्थी", "छात्र", "छात्रा"),
            designs[8] to listOf("shopkeeper", "shop owner", "vendor", "दुकानदार", "विक्रेता"),
            designs[9] to listOf("artist", "painter", "कलाकार", "चित्रकार"),
            designs[10] to listOf("elder", "grandfather", "grandmother", "बुजुर्ग", "दादा", "दादी", "नाना", "नानी")
        )
        return aliases.firstOrNull { (_, words) -> words.any(text::contains) }?.first
            ?: run {
                // A story without an explicit profession gets an ordinary character,
                // not an arbitrary teacher/doctor/farmer role costume.
                val outfits = intArrayOf(0xFF315B78.toInt(), 0xFFB95D50.toInt(), 0xFF557E82.toInt(),
                    0xFF8A5D86.toInt(), 0xFF63834B.toInt(), 0xFF776A91.toInt())
                val trousers = intArrayOf(0xFF343D4C.toInt(), 0xFF344E70.toInt(), 0xFF3E4653.toInt(),
                    0xFF554B4A.toInt(), 0xFF79543A.toInt(), 0xFF4D5260.toInt())
                val index = Math.floorMod(seed, outfits.size)
                Design("story_character", outfits[index], trousers[index],
                    0xFFE8C58C.toInt(), Accessory.NONE)
            }
    }

    fun applyPalette(palette: IntArray, design: Design) {
        palette[0] = design.outfit
        palette[3] = design.trousers
        palette[4] = 0xFF292D35.toInt()
    }

    fun drawDetails(
        canvas: Canvas, paint: Paint, design: Design,
        cx: Float, headY: Float, shoulderY: Float, hip: Float, scale: Float
    ) {
        paint.style = Paint.Style.FILL
        when (design.accessory) {
            Accessory.CHEF_HAT -> {
                paint.color = 0xFFF5F2E9.toInt()
                canvas.drawRoundRect(RectF(cx - 27f * scale, headY - 60f * scale, cx + 27f * scale, headY - 29f * scale), 8f * scale, 8f * scale, paint)
                canvas.drawCircle(cx - 15f * scale, headY - 57f * scale, 15f * scale, paint)
                canvas.drawCircle(cx + 15f * scale, headY - 57f * scale, 15f * scale, paint)
            }
            Accessory.FARMER_HAT, Accessory.POLICE_CAP, Accessory.HARD_HAT -> {
                paint.color = when (design.accessory) {
                    Accessory.FARMER_HAT -> 0xFFD2A65F.toInt()
                    Accessory.POLICE_CAP -> 0xFF243B61.toInt()
                    else -> 0xFFE9A52E.toInt()
                }
                canvas.drawOval(RectF(cx - 43f * scale, headY - 54f * scale, cx + 43f * scale, headY - 31f * scale), paint)
                canvas.drawRoundRect(RectF(cx - 29f * scale, headY - 72f * scale, cx + 29f * scale, headY - 43f * scale), 12f * scale, 12f * scale, paint)
                if (design.accessory == Accessory.POLICE_CAP) {
                    paint.color = design.accent
                    canvas.drawCircle(cx, headY - 55f * scale, 6f * scale, paint)
                }
            }
            Accessory.MEDICAL_STETHOSCOPE -> {
                paint.color = 0xFF425A68.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 4f * scale
                val path = Path().apply {
                    moveTo(cx - 20f * scale, shoulderY + 2f * scale)
                    lineTo(cx - 20f * scale, shoulderY + 39f * scale)
                    quadTo(cx, shoulderY + 60f * scale, cx + 20f * scale, shoulderY + 39f * scale)
                    lineTo(cx + 20f * scale, shoulderY + 2f * scale)
                }
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx, shoulderY + 43f * scale, 7f * scale, paint)
            }
            Accessory.NURSE_CROSS -> {
                paint.color = design.accent
                canvas.drawRect(cx - 4f * scale, shoulderY + 17f * scale, cx + 4f * scale, shoulderY + 37f * scale, paint)
                canvas.drawRect(cx - 10f * scale, shoulderY + 23f * scale, cx + 10f * scale, shoulderY + 31f * scale, paint)
            }
            Accessory.TEACHER_GLASSES, Accessory.ELDER_GLASSES -> {
                paint.color = 0xFF343B43.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.7f * scale
                canvas.drawCircle(cx - 13f * scale, headY + 2f * scale, 9f * scale, paint)
                canvas.drawCircle(cx + 13f * scale, headY + 2f * scale, 9f * scale, paint)
                canvas.drawLine(cx - 4f * scale, headY + 2f * scale, cx + 4f * scale, headY + 2f * scale, paint)
                paint.style = Paint.Style.FILL
            }
            Accessory.STUDENT_BAG -> {
                paint.color = 0xFF6B526F.toInt()
                paint.strokeWidth = 9f * scale
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(cx - 42f * scale, shoulderY + 8f * scale, cx - 28f * scale, hip - 12f * scale, paint)
                canvas.drawLine(cx + 42f * scale, shoulderY + 8f * scale, cx + 28f * scale, hip - 12f * scale, paint)
                canvas.drawRoundRect(RectF(cx - 42f * scale, shoulderY + 16f * scale, cx - 27f * scale, hip - 16f * scale), 7f * scale, 7f * scale, paint)
            }
            Accessory.SHOP_APRON -> {
                paint.color = 0xFF4C5360.toInt()
                val apron = Path().apply {
                    moveTo(cx - 27f * scale, shoulderY + 28f * scale)
                    lineTo(cx + 27f * scale, shoulderY + 28f * scale)
                    lineTo(cx + 35f * scale, hip - 8f * scale)
                    lineTo(cx - 35f * scale, hip - 8f * scale)
                    close()
                }
                canvas.drawPath(apron, paint)
                paint.color = design.accent
                canvas.drawRect(cx - 12f * scale, shoulderY + 48f * scale, cx + 12f * scale, shoulderY + 53f * scale, paint)
            }
            Accessory.ARTIST_BERET -> {
                paint.color = 0xFF39434E.toInt()
                canvas.drawOval(RectF(cx - 36f * scale, headY - 59f * scale, cx + 28f * scale, headY - 36f * scale), paint)
                canvas.drawCircle(cx + 20f * scale, headY - 59f * scale, 6f * scale, paint)
            }
            Accessory.NONE -> Unit
        }
    }
}
