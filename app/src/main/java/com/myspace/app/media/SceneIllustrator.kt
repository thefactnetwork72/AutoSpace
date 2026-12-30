package com.myspace.app.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlin.math.absoluteValue
import kotlin.random.Random

/**
 * Offline procedural scene illustrator. Builds a scene-specific illustrated background
 * from the storyboard prompt; it performs no network requests and needs no API key.
 */
enum class IllustrationStyle {
    STICK_FIGURE, COMIC, PAPER_CUTOUT, PIXEL_ART, SKETCH, FLAT_VECTOR, STORYBOOK, WATERCOLOR, CLAY_3D, NEON, CHALKBOARD, ANIME, BLUEPRINT, STAINED_GLASS, VINTAGE_POSTER, LOW_POLY, MOSAIC, INK_WASH, POP_ART, UKIYO_E, ORIGAMI, LINOCUT, PASTEL, NEWSPAPER, SYNTHWAVE, SILHOUETTE, LINE_ART, GEOMETRIC, EMBROIDERY, CRAYON,
    ART_DECO, BAUHAUS, MEMPHIS, GOUACHE, TEMPERA, FRESCO, GRAFFITI, STENCIL, WOODBLOCK, ETCHING, CHARCOAL, PENCIL_COLOR, OIL_PAINT, ACRYLIC, GOLD_LEAF, ART_NOUVEAU, CUBISM, SURREALISM, IMPRESSIONIST, EXPRESSIONIST, MINIMALIST, MAXIMALIST, DUOTONE, TRITONE, MONOCHROME, SEPIA, GRAYSCALE, PASTEL_GOTHIC, DREAMCORE, COTTAGECORE, CYBERPUNK, STEAMPUNK, SOLARPUNK, RETRO_FUTURE, SPACE_AGE, VAPORWAVE, Y2K, TECHNICAL_INK, COMIC_HALFTONE, MANGA_SCREEN, CHILDRENS_BOOK, FAIRYTALE, FOLK_ART, TRIBAL_PATTERN, MANDALA, KALEIDOSCOPE, PSYCHEDELIC, FRACTAL, OP_ART, ISOMETRIC, DIORAMA, PAPER_QUILLING, PAPER_MACHE, FELT_CRAFT, KNITTED, PATCHWORK, QUILTED, BEADED, CERAMIC_GLAZE, PORCELAIN, CHROME, HOLOGRAPHIC, IRIDESCENT, METALLIC, GLITCH, DATAMOSH, VHS, RISOGRAPH, SCREEN_PRINT, BLUE_INK
}

class SceneIllustrator {

    /** Resolve story props during preparation so rendering consumes a saved manifest. */
    fun preparePropAssets(scene: Scene): List<PreparedPropAsset> {
        val ids = preparePropIds(scene)
        val prompt = listOf(scene.narration, scene.visualPrompt, scene.actionDescription,
            scene.objectDescriptions.joinToString(" "), scene.subjectDescription,
            scene.environmentDescription).joinToString(" ").lowercase()
        val random = Random(scene.id xor prompt.hashCode())
        return ids.mapIndexed { index, id ->
            val scale = (0.72f + random.nextFloat() * 0.32f) * 1.20f
            PreparedPropAsset(
                assetId = id,
                anchorX = if (index % 2 == 0) (48f + index * 20f) / 720f else (720f - 145f - index * 15f) / 720f,
                groundY = 0.90f,
                scale = scale,
                phaseOffset = index * 1.37f + (scene.id % 7),
                motionType = when (id) {
                    "ball" -> "bounce_roll"
                    "bicycle" -> "wheel_rotation"
                    "plant", "tree", "flower", "sailboat", "boat", "candle" -> "sway"
                    else -> "static_anchor"
                }
            )
        }
    }

    /**
     * Measure the non-transparent silhouette of a prepared prop sprite.
     * Bounds are normalized to the sprite canvas and stored in the scene manifest.
     */
    fun measurePreparedPropBounds(asset: PreparedPropAsset): FloatArray {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            val spriteAsset = asset.copy(anchorX = 0.20f, groundY = 0.78f, scale = 1f)
            drawSceneProps(
                Canvas(bitmap), Paint(Paint.ANTI_ALIAS_FLAG), asset.assetId,
                256, 256, false, 0, 0f, listOf(asset.assetId), listOf(spriteAsset)
            )
            var minX = 256
            var minY = 256
            var maxX = -1
            var maxY = -1
            val row = IntArray(256)
            for (y in 0 until 256) {
                bitmap.getPixels(row, 0, 256, 0, y, 256, 1)
                for (x in 0 until 256) {
                    if ((row[x] ushr 24) > 12) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            if (maxX < minX || maxY < minY) return floatArrayOf(0f, 0f, 1f, 1f)
            return floatArrayOf(
                minX / 256f, minY / 256f,
                (maxX + 1) / 256f, (maxY + 1) / 256f
            )
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Rasterize each prepared prop into transparent, reusable animation frames.
     * These files are created during the preparation stage, before video rendering.
     */
    fun preparePropSpriteFrames(asset: PreparedPropAsset, outputDir: File): List<File> {
        outputDir.mkdirs()
        val frameCount = when (asset.motionType) {
            "wheel_rotation" -> 12
            "bounce_roll", "sway" -> 8
            else -> 1
        }
        val output = mutableListOf<File>()
        repeat(frameCount) { frame ->
            val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            try {
                val spriteAsset = asset.copy(anchorX = 0.20f, groundY = 0.78f, scale = 1f)
                drawSceneProps(
                    Canvas(bitmap),
                    Paint(Paint.ANTI_ALIAS_FLAG),
                    asset.assetId,
                    256,
                    256,
                    false,
                    0,
                    frame.toFloat() / frameCount,
                    listOf(asset.assetId),
                    listOf(spriteAsset)
                )
                val file = File(outputDir, "frame_${frame.toString().padStart(2, '0')}.png")
                FileOutputStream(file).use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                        "Could not save prepared prop sprite: ${file.name}"
                    }
                }
                output += file
            } finally {
                bitmap.recycle()
            }
        }
        check(output.isNotEmpty() && output.all { it.isFile && it.length() > 0L }) {
            "Prepared prop sprite frames are incomplete for ${asset.assetId}."
        }
        return output
    }

    fun preparePropIds(scene: Scene): List<String> = emptyList()

    fun create(scene: Scene, output: File, includeStaticSubject: Boolean = true, style: IllustrationStyle = IllustrationStyle.FLAT_VECTOR, includeSceneElements: Boolean = true, targetWidth: Int = 720, targetHeight: Int = 1280) {
        output.parentFile?.mkdirs()
        val width = targetWidth.coerceAtLeast(180)
        val height = targetHeight.coerceAtLeast(320)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Drawing helpers already use the requested output dimensions; do not scale again.
        val seed = (scene.visualPrompt + scene.subjectDescription + scene.actionDescription + scene.objectDescriptions.joinToString() + scene.environmentDescription + scene.id).hashCode()
        val random = Random(seed)
        // The concise English scene description controls the visible illustration.
        // Use both the spoken beat and its visual description when selecting visible
        // subjects and props; otherwise Hindi narration details can be silently ignored.
        val prompt = "${scene.visualPrompt} ${scene.narration} ${scene.subjectDescription} ${scene.actionDescription} ${scene.objectDescriptions.joinToString(" ")} ${scene.environmentDescription}".lowercase()
        // Classify environments from both English visual prompts and Hindi narration.
        val night = listOf("night", "midnight", "dark", "stars", "moon", "रात", "अंधेरा", "चाँद", "तारे").any(prompt::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "stage", "concert", "music venue", "studio", "कमरा", "घर", "रसोई", "दफ्तर", "कार्यालय", "कक्षा", "मंच").any(prompt::contains)
        val city = listOf("city", "town", "street", "building", "urban", "road", "market", "शहर", "सड़क", "बाजार", "दुकान", "गली", "स्टेशन").any(prompt::contains)
        val water = listOf("sea", "ocean", "river", "lake", "beach", "water", "boat", "समुद्र", "नदी", "झील", "तालाब", "नाव", "पानी").any(prompt::contains)
        val mountain = listOf("mountain", "hill", "valley", "forest", "village", "nature", "पहाड़", "पर्वत", "घाटी", "जंगल", "वन", "गाँव", "खेत", "पेड़").any(prompt::contains)
        val warm = listOf("sunset", "sunrise", "hope", "dream", "success", "golden", "सूर्योदय", "सूर्यास्त", "सफलता", "सपना", "उम्मीद").any(prompt::contains)

        // Scene-specific atmosphere: use a deterministic palette derived from the
        // actual scene text so different stories do not all inherit the same blue sky.
        val paletteVariant = random.nextInt(6)
        val top = when {
            night -> intArrayOf(0xFF101B3D.toInt(), 0xFF211B3D.toInt(), 0xFF102A38.toInt())[paletteVariant % 3]
            warm -> intArrayOf(0xFFEF8B65.toInt(), 0xFFB96B62.toInt(), 0xFFDAA45B.toInt())[paletteVariant % 3]
            else -> intArrayOf(
                0xFF4D9FD1.toInt(), 0xFF5A9E91.toInt(), 0xFF8A9CCB.toInt(),
                0xFF6E9DB8.toInt(), 0xFFB58C9C.toInt(), 0xFF789B73.toInt()
            )[paletteVariant]
        }
        val bottom = when {
            night -> intArrayOf(0xFF29345A.toInt(), 0xFF3A2E52.toInt(), 0xFF1D4650.toInt())[paletteVariant % 3]
            warm -> intArrayOf(0xFFFFD19A.toInt(), 0xFFE6B3A2.toInt(), 0xFFF2C77F.toInt())[paletteVariant % 3]
            else -> intArrayOf(
                0xFFB9E2E9.toInt(), 0xFFC4E1D1.toInt(), 0xFFD5D8F0.toInt(),
                0xFFC7DCE8.toInt(), 0xFFE6D2DA.toInt(), 0xFFD4E2B8.toInt()
            )[paletteVariant]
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
            drawEnvironmentDetails(canvas, paint, random, width, height, night, city, water, mountain)
        }
        if (includeStaticSubject) drawStorySubjects(canvas, paint, prompt, width, height, night, indoor, city, scene.characterSeed)
        if (includeSceneElements) {
            drawSceneProps(canvas, paint, prompt, width, height, indoor, scene.id, 0f)
            drawSupportingCharacters(canvas, paint, prompt, width, height, scene.characterSeed, scene.id, 0f)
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

    /** Adds restrained mid-ground and foreground detail without obscuring story subjects. */
    private fun drawEnvironmentDetails(
        c: Canvas, p: Paint, r: Random, w: Int, h: Int,
        night: Boolean, city: Boolean, water: Boolean, nature: Boolean
    ) {
        val horizon = h * 0.68f
        if (city) {
            // Distant skyline creates a second depth plane behind the main buildings.
            p.color = if (night) 0x55303C55 else 0x55718A91
            var x = -18f
            while (x < w) {
                val bw = r.nextInt(34, 76).toFloat()
                val bh = r.nextInt(90, 205).toFloat()
                c.drawRect(x, horizon - bh, x + bw, horizon + 8f, p)
                x += bw + 9f
            }
            // Sidewalk edges and subtle paving joints give streets a readable scale.
            p.color = if (night) 0xFF59616A.toInt() else 0xFFB8B4A7.toInt()
            c.drawRect(0f, h * 0.865f, w.toFloat(), h * 0.885f, p)
            p.color = if (night) 0x66515A62 else 0x556F7777
            for (i in 0..8) {
                val y = h * (0.89f + i * 0.014f)
                c.drawLine(w * 0.08f, y, w * 0.92f, y, p)
            }
            // A few warm shopfront lights add detail without introducing text or clutter.
            p.color = if (night) 0xFFFFD78A.toInt() else 0x6689B6B2
            for (i in 0..4) {
                val x0 = w * (0.08f + i * 0.19f)
                c.drawRoundRect(RectF(x0, h * 0.57f, x0 + w * 0.075f, h * 0.64f), 5f, 5f, p)
            }
        } else if (nature) {
            // Layered field furrows and small shrubs make rural scenes less empty.
            p.color = if (night) 0x443A684E else 0x554B8654
            for (i in 0..8) {
                val y = h * (0.75f + i * 0.027f)
                c.drawLine(w * 0.04f, y, w * 0.96f, y + h * 0.018f, p)
            }
            p.color = if (night) 0xFF244638.toInt() else 0xFF47794A.toInt()
            for (i in 0..13) {
                val x0 = (i * 83f + 31f) % w
                val y0 = h * (0.77f + (i % 4) * 0.035f)
                c.drawCircle(x0, y0, 8f + (i % 3) * 3f, p)
            }
        }
        if (water) {
            // A soft shoreline and layered reflections distinguish river, lake and sea scenes.
            p.color = if (night) 0xFF263E48.toInt() else 0xFFB8A47A.toInt()
            c.drawRect(0f, h * 0.615f, w.toFloat(), h * 0.635f, p)
            p.color = if (night) 0x66D5E5F2 else 0x66F4F0D2
            for (i in 0..17) {
                val y = h * (0.65f + i * 0.018f)
                val x0 = (i * 59f) % w
                c.drawRoundRect(RectF(x0, y, (x0 + w * (0.10f + (i % 3) * 0.035f)).coerceAtMost(w.toFloat()), y + 3f), 2f, 2f, p)
            }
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

    /**
     * Adds a clear focal subject when the English scene description mentions people.
     * The restrained silhouette style keeps rendering fast and fully offline.
     */
    // 60 named character presets selected automatically from each story seed.
    // 240+ automatically selectable character archetypes. The first 60 are named
    // story characters and roles; profession variants expand the pool to 240.
    private val characterArchetypes = listOf(
        "Aarav", "Maya", "Kabir", "Anaya", "Vihaan", "Meera", "Arjun", "Ishita", "Rehan", "Tara",
        "Dev", "Kiara", "Rohan", "Zoya", "Aditya", "Sana", "Ibrahim", "Diya", "Neel", "Aisha",
        "Farmer", "Teacher", "Doctor", "Nurse", "Chef", "Artist", "Engineer", "Builder", "Scientist", "Pilot",
        "Athlete", "Dancer", "Musician", "Photographer", "Explorer", "Gardener", "Shopkeeper", "Mechanic", "Firefighter", "Police Officer",
        "Grandfather", "Grandmother", "Father", "Mother", "Teenager", "Young Child", "Student", "Professor", "Businessperson", "Volunteer",
        "Traveler", "Rider", "Fisher", "Craftsperson", "Office Worker", "Delivery Rider", "Coach", "Veterinarian", "Astronaut", "Storyteller"
    ) + listOf(
        "Doctor", "Nurse", "Teacher", "Professor", "Farmer", "Chef", "Baker", "Engineer", "Architect", "Scientist",
        "Astronaut", "Pilot", "Driver", "Mechanic", "Builder", "Electrician", "Plumber", "Carpenter", "Artist", "Sculptor",
        "Painter", "Photographer", "Musician", "Singer", "Dancer", "Actor", "Writer", "Journalist", "Athlete", "Coach"
    ).flatMap { role ->
        listOf("Young $role", "Senior $role", "Urban $role", "Rural $role", "Field $role", "Expert $role")
    }

    private fun characterPalette(seed: Int): IntArray {
        val palettes = arrayOf(
            intArrayOf(0xFFB85F49.toInt(), 0xFFB87958.toInt(), 0xFF302522.toInt(), 0xFF273849.toInt(), 0xFF342C2B.toInt()),
            intArrayOf(0xFF426D91.toInt(), 0xFF8D5B43.toInt(), 0xFF211C1A.toInt(), 0xFF35414D.toInt(), 0xFF292522.toInt()),
            intArrayOf(0xFF6B8B55.toInt(), 0xFFD09A72.toInt(), 0xFF493326.toInt(), 0xFF4B4438.toInt(), 0xFF342B25.toInt()),
            intArrayOf(0xFF9A6B9B.toInt(), 0xFFA96F50.toInt(), 0xFF17191F.toInt(), 0xFF3D3448.toInt(), 0xFF29242B.toInt()),
            intArrayOf(0xFFCE8A45.toInt(), 0xFF9B6348.toInt(), 0xFF3B211C.toInt(), 0xFF344D43.toInt(), 0xFF292D35.toInt()),
            intArrayOf(0xFF477C78.toInt(), 0xFFC58D68.toInt(), 0xFF1E252D.toInt(), 0xFF57415A.toInt(), 0xFF29252B.toInt()),
            intArrayOf(0xFFB85F83.toInt(), 0xFFAA765A.toInt(), 0xFF29202C.toInt(), 0xFF3D526C.toInt(), 0xFF252B36.toInt()),
            intArrayOf(0xFF7B6CBA.toInt(), 0xFF8B5C45.toInt(), 0xFF29201C.toInt(), 0xFF526B8B.toInt(), 0xFF33303B.toInt())
        )
        return palettes[(seed and Int.MAX_VALUE) % palettes.size]
    }

    private fun drawStorySubjects(
        c: Canvas, p: Paint, prompt: String, w: Int, h: Int,
        night: Boolean, indoor: Boolean, city: Boolean, characterSeed: Int
    ) {
        val people = listOf("person", "people", "man", "woman", "boy", "girl", "child",
            "student", "teacher", "farmer", "worker", "family", "mother", "father",
            "friend", "traveler", "traveller", "character", "hero", "व्यक्ति", "लड़का",
            "लड़की", "महिला", "आदमी", "बच्चा", "परिवार", "दोस्त", "किसान", "शिक्षक",
            "बेटी", "बेटा", "माँ", "माता", "पिता").any(prompt::contains)
        if (!people) return

        val cx = if (city) w * 0.52f else w * 0.48f
        val ground = if (indoor) h * 0.88f else h * 0.91f
        val scale = if (indoor) 0.88f else 1f
        c.save()
        c.scale(1.16f, 1.16f, cx, ground)
        val head = 34f * scale
        val bodyTop = ground - 250f * scale
        val shoulder = bodyTop + 52f * scale

        val palette = characterPalette(characterSeed)

        // Soft ground shadow anchors the subject in the environment.
        p.color = 0x44000000
        c.drawOval(RectF(cx - 76f * scale, ground - 13f, cx + 76f * scale, ground + 8f), p)

        // Legs and shoes.
        p.color = palette[3]
        c.drawRoundRect(RectF(cx - 34f * scale, ground - 104f * scale, cx - 5f * scale, ground - 8f), 12f, 12f, p)
        c.drawRoundRect(RectF(cx + 5f * scale, ground - 104f * scale, cx + 34f * scale, ground - 8f), 12f, 12f, p)
        p.color = palette[4]
        c.drawRoundRect(RectF(cx - 43f * scale, ground - 17f, cx - 1f * scale, ground), 9f, 9f, p)
        c.drawRoundRect(RectF(cx + 1f * scale, ground - 17f, cx + 46f * scale, ground), 9f, 9f, p)

        // Clothing uses a warm/cool palette according to the scene lighting.
        p.color = palette[0]
        val torso = Path().apply {
            moveTo(cx - 48f * scale, shoulder)
            quadTo(cx, bodyTop + 24f * scale, cx + 48f * scale, shoulder)
            lineTo(cx + 37f * scale, ground - 92f * scale)
            lineTo(cx - 37f * scale, ground - 92f * scale)
            close()
        }
        c.drawPath(torso, p)

        // Arms rest naturally at the sides.
        p.color = palette[1]
        p.strokeWidth = 19f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx - 42f * scale, shoulder + 8f * scale, cx - 60f * scale, ground - 118f * scale, p)
        c.drawLine(cx + 42f * scale, shoulder + 8f * scale, cx + 60f * scale, ground - 118f * scale, p)

        // Head and hair silhouette.
        c.drawCircle(cx, bodyTop, head, p)
        p.color = palette[2]
        c.drawArc(RectF(cx - head - 3f, bodyTop - head - 5f, cx + head + 3f, bodyTop + head * 0.55f),
            180f, 180f, true, p)

        // Small facial features and garment details make the flat character easier to read.
        p.color = 0xFF2A211E.toInt()
        c.drawCircle(cx - 12f * scale, bodyTop + 2f * scale, 3.8f * scale, p)
        c.drawCircle(cx + 12f * scale, bodyTop + 2f * scale, 3.8f * scale, p)
        p.color = 0xFF704B3B.toInt()
        p.strokeWidth = 2.5f * scale
        p.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx, bodyTop + 7f * scale, cx - 2f * scale, bodyTop + 14f * scale, p)
        c.drawLine(cx - 7f * scale, bodyTop + 20f * scale, cx + 7f * scale, bodyTop + 20f * scale, p)
        p.color = 0x55FFFFFF
        p.strokeWidth = 3f * scale
        c.drawLine(cx - 25f * scale, shoulder + 15f * scale, cx - 12f * scale, ground - 105f * scale, p)
        c.drawLine(cx + 25f * scale, shoulder + 15f * scale, cx + 12f * scale, ground - 105f * scale, p)
        c.restore()
    }


    /** Precompute wrist/object contact coordinates before video rendering. */
    fun prepareInteractionFrames(
        scene: Scene,
        actionId: Int,
        motionFrames: List<PreparedCharacterMotionFrame>,
        preparedPropAssets: List<PreparedPropAsset> = emptyList()
    ): List<PreparedInteractionFrame> {
        if (actionId !in setOf(8, 9, 13, 14, 15, 16, 19, 20, 22, 23, 24, 25, 26, 33, 34, 35, 36, 37, 42, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)) return emptyList()
        val objectText = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
        // Resolve the actual contact surface before broad object families.
        // Offsets are local to the illustrated prop origin and are persisted in
        // every interaction frame so rendering does not invent a new grip point.
        val grip = when {
            listOf("door knob", "doorknob", "दरवाज़े का हैंडल", "दरवाजे का हैंडल", "कुंडी").any(objectText::contains) -> 25f to -34f
            listOf("mug handle", "cup handle", "गिलास का हैंडल", "कप का हैंडल").any(objectText::contains) -> 29f to -20f
            listOf("bottle", "water bottle", "बोतल").any(objectText::contains) -> 12f to -48f
            listOf("pen", "pencil", "marker", "कलम", "पेंसिल").any(objectText::contains) -> 5f to -54f
            listOf("wrench", "spanner", "screwdriver", "पेचकस", "पाना").any(objectText::contains) -> 18f to -42f
            listOf("scissors", "कैंची").any(objectText::contains) -> 13f to -15f
            listOf("plate", "थाली", "प्लेट").any(objectText::contains) -> 31f to -8f
            listOf("suitcase handle", "bag handle", "अटैची का हैंडल", "बैग का हैंडल").any(objectText::contains) -> 0f to -48f
            listOf("bucket handle", "pail handle", "बाल्टी का हैंडल").any(objectText::contains) -> 0f to -34f
            listOf("rope", "रस्सी").any(objectText::contains) -> 0f to -8f
            listOf("ball", "football", "cricket ball", "गेंद", "बॉल").any(objectText::contains) -> 24f to 8f
            listOf("book", "किताब", "पुस्तक", "notebook").any(objectText::contains) -> 34f to -24f
            listOf("phone", "mobile", "मोबाइल", "फोन").any(objectText::contains) -> 12f to -30f
            listOf("cup", "glass", "tea", "coffee", "चाय", "गिलास").any(objectText::contains) -> 24f to -20f
            listOf("plant", "seed", "sapling", "पौधा", "बीज").any(objectText::contains) -> 0f to -30f
            listOf("paintbrush", "brush", "paint", "ब्रश", "कूची", "hammer", "हथौड़ा", "nail", "कील", "broom", "झाड़ू", "mop", "पोछा").any(objectText::contains) -> 22f to -62f
            listOf("camera", "कैमरा", "photo", "तस्वीर").any(objectText::contains) -> 22f to -12f
            listOf("basket", "टोकरी", "harvest", "सब्जी", "vegetable").any(objectText::contains) -> 12f to -30f
            listOf("box", "डिब्बा", "carton", "package").any(objectText::contains) -> 0f to -16f
            listOf("laptop", "computer", "keyboard", "कंप्यूटर", "लैपटॉप").any(objectText::contains) -> 32f to -28f
            else -> 42f to -62f
        }
        // Sprite alpha bounds are measured and persisted during preparation.
        // Convert the visible silhouette bounds into the sprite's baseline-local
        // coordinate system, then keep the chosen contact point on that silhouette.
        // Prefer the prepared sprite named in this scene's interaction text.
        // The first sprite may be an unrelated background prop in multi-prop scenes.
        val contactProp = preparedPropAssets.firstOrNull { asset ->
            objectText.contains(asset.assetId.lowercase())
        }
        val measuredBounds = contactProp?.let { asset ->
            val left = asset.boundsLeft * 256f - 51f
            val top = asset.boundsTop * 256f - 199f
            val right = asset.boundsRight * 256f - 51f
            val bottom = asset.boundsBottom * 256f - 199f
            if (right > left && bottom > top) floatArrayOf(left, top, right, bottom) else null
        }
        val resolvedGrip = measuredBounds?.let { bounds ->
            grip.first.coerceIn(bounds[0], bounds[2]) to
                grip.second.coerceIn(bounds[1], bounds[3])
        } ?: grip
        return (0..20).map { index ->
            val progress = index / 20f
            val anchor = interactionHandAnchor(scene, actionId, progress, centerBetweenHands = actionId in setOf(26, 70, 71, 72), preparedMotionFrames = motionFrames)
            val smooth = { value: Float ->
                val v = value.coerceIn(0f, 1f)
                v * v * (3f - 2f * v)
            }
            val attachment = when (actionId) {
                70 -> smooth((progress - 0.30f) / 0.22f)
                71 -> 1f - smooth((progress - 0.70f) / 0.20f)
                72, 73, 74, 25 -> smooth((progress - 0.08f) / 0.22f)
                else -> 1f
            }
            // Compile push/pull travel into the saved timeline; rendering only interpolates it.
            val propDirection = NarrationActionClassifier.propTravelDirection(
                objectText, actionId
            )
            val propTravelX = if (actionId in setOf(33, 34)) {
                progress * 88f * propDirection
            } else 0f
            val pickup = smooth((progress - 0.30f) / 0.22f)
            val placement = smooth((progress - 0.70f) / 0.20f)
            val reach = smooth((progress - 0.08f) / 0.22f)
            val propRotation = when (actionId) {
                70 -> kotlin.math.sin(pickup * Math.PI).toFloat() * 7f
                71 -> kotlin.math.sin(placement * Math.PI).toFloat() * 6f
                73 -> -58f * smooth((progress - 0.28f) / 0.48f)
                else -> 0f
            } + if (actionId in setOf(70, 71, 72, 73, 74, 25))
                kotlin.math.sin((reach * Math.PI).toFloat()) * (1f - attachment) * 3f else 0f
            PreparedInteractionFrame(
                progress, anchor?.first ?: 0f, anchor?.second ?: 0f,
                resolvedGrip.first, resolvedGrip.second, attachment,
                propTravelX, 0f, propRotation
            )
        }
    }

    /** Draws scene-relevant objects with deterministic variation for each scene. */
    private fun drawSceneProps(
        c: Canvas, p: Paint, prompt: String, w: Int, h: Int, indoor: Boolean,
        sceneId: Int, t: Float, preparedPropIds: List<String> = emptyList(),
        preparedPropAssets: List<PreparedPropAsset> = emptyList(),
        preparedSpriteFrames: Map<String, List<Bitmap>> = emptyMap()
    ) {
        // Legacy hard-coded prop renderer retired. Story-specific assets will be supplied by the new pipeline.
    }

    private fun drawInteractionReachArm(
        c: Canvas, p: Paint, prompt: String, action: Int, explicitObjects: String, cx: Float, ground: Float,
        bodyTop: Float, shoulderY: Float, hip: Float, scale: Float, palette: IntArray
    ) {
        // Legacy catalog-driven reach poses retired pending story-specific asset generation.
    }

    private fun drawNarratedInteractionObject(c: Canvas, p: Paint, scene: Scene, action: Int, t: Float, preparedInteractionFrames: List<PreparedInteractionFrame> = emptyList()) {
        // Legacy narrated-object renderer retired; new prepared story assets will own this layer.
    }

    private fun drawSupportingCharacters(c: Canvas, p: Paint, prompt: String, w: Int, h: Int, seed: Int, sceneId: Int, t: Float) {
        val people = listOf("person","people","man","woman","boy","girl","child","student","teacher","farmer","worker","family","mother","father","friend","team","crowd","group","doctor","nurse","traveler","traveller","character","hero","व्यक्ति","लड़का","लड़की","महिला","आदमी","बच्चा","परिवार","दोस्त","किसान","शिक्षक","डॉक्टर","नर्स","माँ","पिता").any(prompt::contains)
        if (!people) return
        val random = Random(seed xor sceneId xor prompt.hashCode())
        val count = when {
            listOf("family","team","crowd","group","people","friends").any(prompt::contains) -> 2
            else -> 1
        }
        repeat(count) { i ->
            val x = if (i == 0) w * 0.18f else w * 0.80f
            val ground = h * 0.90f
            val scale = if (i == 0) 0.48f else 0.56f
            val palette = characterPalette(random.nextInt())
            val phase = t * (Math.PI * 2.0).toFloat() + i * 1.8f
            val bob = kotlin.math.sin(phase) * 4f
            val armSwing = kotlin.math.sin(phase) * 7f
            c.save(); c.translate(0f, bob); c.scale(1.16f, 1.16f, x, ground)
            p.color = 0x44000000
            c.drawOval(RectF(x-35f,ground-5f,x+35f,ground+8f),p)
            p.color = palette[3]
            c.drawRoundRect(RectF(x-17f,ground-72f,x-4f,ground-4f),6f,6f,p)
            c.drawRoundRect(RectF(x+4f,ground-72f,x+17f,ground-4f),6f,6f,p)
            p.color = palette[0]
            val torso=Path().apply { moveTo(x-25f,ground-150f); quadTo(x,ground-166f,x+25f,ground-150f); lineTo(x+20f,ground-68f); lineTo(x-20f,ground-68f); close() }
            c.drawPath(torso,p)
            p.color=palette[1]; p.strokeWidth=10f; p.strokeCap=Paint.Cap.ROUND
            c.drawLine(x-22f,ground-140f,x-31f-armSwing,ground-78f,p); c.drawLine(x+22f,ground-140f,x+31f+armSwing,ground-78f,p)
            p.color=palette[2]; c.drawCircle(x,ground-184f,22f,p)
            c.restore()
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


    /** Lightweight quadruped/bird rig for story beats whose lead subject is an animal. */
    private fun drawAnimalSubject(
        canvas: Canvas, scene: Scene, t: Float, action: Int, paint: Paint, prompt: String
    ) {
        val width = 720f
        val height = 1280f
        val indoor = listOf("room", "house", "home", "inside", "कमरा", "घर").any(prompt::contains)
        val ground = if (indoor) height * .88f else height * .91f
        val cx = width * .48f + (scene.id.absoluteValue % 5 - 2) * 24f
        val scale = if (indoor) .82f else .92f
        val motion = ProceduralMotionEngine.evaluate(action, t, scale)
        val phase = t * (Math.PI * 2.0).toFloat()
        val gait = kotlin.math.sin(phase)
        val tail = kotlin.math.sin(phase * 1.7f) * 18f
        val bird = listOf("bird", "parrot", "eagle", "sparrow", "पक्षी", "तोता", "चिड़िया").any(prompt::contains)
        val palette = intArrayOf(0xFFB77A4D.toInt(), 0xFF80543C.toInt(), 0xFF3D302B.toInt())
        canvas.save()
        canvas.translate(motion.rootX, motion.rootY)
        canvas.scale(scale, scale, cx, ground)
        if (bird) {
            paint.color = palette[0]
            canvas.drawOval(RectF(cx - 48f, ground - 180f, cx + 48f, ground - 105f), paint)
            paint.color = palette[1]
            val wing = abs(gait) * 42f
            val wingPath = Path().apply { moveTo(cx - 10f, ground - 160f); quadTo(cx - 100f, ground - 210f - wing, cx - 48f, ground - 120f); close() }
            canvas.drawPath(wingPath, paint)
            paint.color = 0xFFE2A348.toInt()
            val beak = Path().apply { moveTo(cx + 42f, ground - 160f); lineTo(cx + 78f, ground - 148f); lineTo(cx + 42f, ground - 138f); close() }
            canvas.drawPath(beak, paint)
            paint.color = 0xFF282321.toInt()
            canvas.drawCircle(cx + 24f, ground - 164f, 5f, paint)
        } else {
            val bodyY = ground - 150f + motion.bodyBob
            paint.color = palette[0]
            canvas.drawOval(RectF(cx - 76f, bodyY - 44f, cx + 72f, bodyY + 36f), paint)
            paint.color = palette[1]
            canvas.drawCircle(cx + 72f, bodyY - 30f, 42f, paint)
            // Ears and muzzle distinguish the animal head from a human silhouette.
            val ear = Path().apply { moveTo(cx + 48f, bodyY - 54f); lineTo(cx + 54f, bodyY - 100f); lineTo(cx + 75f, bodyY - 56f); close() }
            canvas.drawPath(ear, paint)
            canvas.drawCircle(cx + 103f, bodyY - 18f, 22f, paint)
            paint.color = 0xFF292421.toInt()
            canvas.drawCircle(cx + 83f, bodyY - 40f, 5f, paint)
            canvas.drawCircle(cx + 118f, bodyY - 18f, 4f, paint)
            paint.color = palette[1]
            val tailPath = Path().apply { moveTo(cx - 70f, bodyY - 15f); quadTo(cx - 112f, bodyY - 70f + tail, cx - 125f, bodyY - 25f + tail); }
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 13f; paint.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(tailPath, paint); paint.style = Paint.Style.FILL
            paint.color = palette[2]
            val stride = if (action in setOf(1, 2, 27, 53, 55, 58, 59, 62, 64, 68, 69)) gait * 30f else gait * 5f
            for (leg in 0..3) {
                val lx = cx - 48f + leg * 30f
                val swing = if (leg % 2 == 0) stride else -stride
                canvas.drawLine(lx, bodyY + 20f, lx + swing * .35f, ground - 12f - abs(swing) * .25f, paint)
                canvas.drawLine(lx + swing * .35f, ground - 12f - abs(swing) * .25f, lx + swing, ground - 3f, paint)
            }
        }
        canvas.restore()
    }

    /**
     * Narration-driven character acting. Each action has a distinct readable pose
     * and a small looped movement; all drawing remains procedural and offline.
     */
    private fun drawAnimatedSubject(
        canvas: Canvas, scene: Scene, t: Float, action: Int, paint: Paint, style: IllustrationStyle,
        preparedMotionFrames: List<PreparedCharacterMotionFrame> = emptyList(),
        preparedJointFrames: List<PreparedCharacterJointFrame> = emptyList(),
        preparedCharacterDesign: PreparedCharacterDesign? = null
    ) {
        val prompt = (scene.visualPrompt + " " + scene.narration + " " + scene.subjectDescription + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ") + " " + scene.environmentDescription).lowercase()
        val people = listOf("person", "people", "man", "woman", "boy", "girl", "child",
            "student", "teacher", "farmer", "worker", "family", "mother", "father",
            "friend", "traveler", "traveller", "character", "hero", "doctor", "nurse",
            "chef", "artist", "musician", "shopkeeper", "vendor", "mechanic", "driver",
            "gymnast", "gymnastics", "acrobat", "acrobatics", "जिम्नास्ट", "कलाबाज़", "कलाबाज", "व्यक्ति", "लड़का", "लड़की", "महिला", "आदमी", "बच्चा", "परिवार", "दोस्त",
            "किसान", "शिक्षक", "डॉक्टर", "रसोइया").any(prompt::contains)
        val animal = listOf("dog", "puppy", "cat", "kitten", "horse", "cow", "bull", "goat",
            "sheep", "deer", "elephant", "lion", "tiger", "rabbit", "monkey", "bird",
            "parrot", "eagle", "sparrow", "कुत्ता", "कुत्ते", "बिल्ली", "घोड़ा", "गाय",
            "बकरी", "भेड़", "हिरण", "हाथी", "शेर", "बाघ", "खरगोश", "बंदर", "पक्षी", "तोता").any(prompt::contains)
        if (!people) {
            if (animal) drawAnimalSubject(canvas, scene, t, action, paint, prompt)
            return
        }
        if (animal) drawAnimalSubject(canvas, scene, t, action, paint, prompt)

        val width = 720f
        val height = 1280f
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "कमरा", "घर", "रसोई", "दफ्तर", "कार्यालय", "कक्षा").any(prompt::contains)
        val city = listOf("city", "town", "street", "building", "urban", "road", "market", "शहर", "सड़क", "बाजार", "दुकान", "गली", "स्टेशन").any(prompt::contains)
        // Compose each shot from its actual visual content, not the repeated scene ID.
        // This changes subject placement and framing across otherwise similar stories.
        val compositionSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
        val composition = Math.floorMod(compositionSeed, 5)
        val centerRatio = floatArrayOf(0.44f, 0.50f, 0.56f, 0.41f, 0.59f)[composition]
        val cx = width * centerRatio + if (city) 12f else 0f
        val ground = if (indoor) height * 0.88f else height * 0.91f
        val scale = (if (indoor) 0.88f else 1f) * floatArrayOf(0.94f, 1.00f, 1.07f, 1.03f, 1.03f)[composition]
        // The hybrid motion engine evaluates deterministic action keyframes for each exported frame.
        val travelDirection = NarrationActionClassifier.travelDirection(prompt, action)
        val liveMotion = ProceduralMotionEngine.evaluate(action, t, scale, travelDirection = travelDirection)
        val motion = samplePreparedMotion(liveMotion, preparedMotionFrames, t, scale)
        val movementPhase = t * (Math.PI * 2.0).toFloat()
        val isClimbing = motion.family == ProceduralMotionEngine.Family.CLIMB
        val travelX = motion.rootX
        canvas.save()
        canvas.translate(travelX, motion.rootY)
        // A restrained range of wide/medium/closer character framing keeps the
        // subject readable while avoiding identical full-body framing in every shot.
        val subjectZoom = floatArrayOf(1.02f, 1.10f, 1.16f, 1.06f, 1.12f)[composition]
        val savedAppearance = preparedCharacterDesign
            ?: throw IllegalStateException("Prepared character design is missing. Prepare the character before rendering.")
        // Character proportions are compiled and stored before rendering. Apply the
        // saved age/build dimensions here; never infer a new body type in the renderer.
        canvas.scale(
            subjectZoom * savedAppearance.bodyWidthScale.coerceIn(0.82f, 1.22f),
            subjectZoom * savedAppearance.bodyHeightScale.coerceIn(0.62f, 1.05f),
            cx, ground
        )
        if (style == IllustrationStyle.STICK_FIGURE) {
            drawStickFigure(canvas, cx, ground, scale, t, action, paint)
            canvas.restore()
            return
        }
        val palette = characterPalette(scene.characterSeed)
        palette[1] = savedAppearance.skinToneColor
        palette[2] = savedAppearance.hairColor
        palette[0] = savedAppearance.outfitColor
        palette[3] = savedAppearance.trousersColor
        palette[4] = savedAppearance.accentColor
        val phase = t * (Math.PI * 2.0).toFloat()
        val turningCue = listOf("turn", "turning", "turns", "turn around", "turns around", "मुड़", "मोड़", "घूम", "घूमता", "घूमती").any(prompt::contains)
        val turnEnvelope = kotlin.math.sin(Math.PI.toFloat() * t)
        val turnDirection = if ((prompt.hashCode() and 1) == 0) 1f else -1f
        val turnAngle = if (turningCue) turnDirection * turnEnvelope * 9f else 0f
        // Use the action engine's cadence for gestures too, so hands, torso,
        // feet and props no longer drift out of sync on repeated actions.
        val wave = motion.alternating
        val fastWave = kotlin.math.sin(phase * 2f)
        val isSitting = action == 3
        val hip = ground - when (action) { 3, 30, 54 -> 170f * scale; 29 -> 142f * scale; 31 -> 180f * scale; else -> 92f * scale }
        val shoulderScale = savedAppearance.shoulderWidthScale.coerceIn(0.82f, 1.22f)
        val limbScale = savedAppearance.limbThicknessScale.coerceIn(0.82f, 1.22f)
        val legWidthScale = savedAppearance.legWidthScale.coerceIn(0.86f, 1.18f)
        val upperArmLengthScale = savedAppearance.upperArmLengthScale.coerceIn(0.90f, 1.10f)
        val forearmLengthScale = savedAppearance.forearmLengthScale.coerceIn(0.90f, 1.10f)
        val thighLengthScale = savedAppearance.thighLengthScale.coerceIn(0.82f, 1.10f)
        val shinLengthScale = savedAppearance.shinLengthScale.coerceIn(0.82f, 1.10f)
        val shoulderPivotScale = savedAppearance.shoulderPivotScale.coerceIn(0.90f, 1.10f)
        val hipPivotScale = savedAppearance.hipPivotScale.coerceIn(0.90f, 1.10f)
        val elbowBendScale = savedAppearance.elbowBendScale.coerceIn(0.85f, 1.15f)
        val kneeBendScale = savedAppearance.kneeBendScale.coerceIn(0.85f, 1.15f)
        val bodyTop = hip - 158f * scale
        val shoulder = bodyTop + 52f * scale
        val lean = motion.torsoLean
        // Subtle breathing and weight shifts keep even neutral scenes alive.
        val breathing = kotlin.math.sin(phase * 0.5f) * 2.4f * scale
        val bob = motion.bodyBob
        // Work and hand-tool actions stay planted: their motion comes from
        // bending, shifting weight and repeated contact, not an unrelated walk cycle.
        val plantedWork = action in setOf(15, 16, 19, 20, 22, 23, 24, 25, 26, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)
        val workCycle = kotlin.math.sin(phase * 2f)
        val workDip = motion.workBend
        val stride = motion.stride
        val alternatingLeg = kotlin.math.sin(phase)
        val stepLift = abs(alternatingLeg) * 24f * scale

        // Draw a subtle contact shadow and a visible sole edge so planted shoes
        // read as touching the floor instead of floating above it.
        fun drawFootContact(x: Float, y: Float, width: Float, contactStrength: Float = 1f) {
            val strength = contactStrength.coerceIn(0f, 1f)
            if (strength <= 0.01f) return
            val previousColor = paint.color
            val previousStyle = paint.style
            val previousStroke = paint.strokeWidth
            val shadowAlpha = (0x26 * strength).toInt().coerceIn(0, 0x26)
            val soleAlpha = (0xFF * strength).toInt().coerceIn(0, 0xFF)
            // A lifted foot has a smaller, tighter contact shadow before it
            // fades away; scaling only alpha made the shadow look detached.
            val contactWidth = width * (0.68f + 0.32f * strength)
            val shadowDepth = scale * (1.5f + 2f * strength)
            paint.color = shadowAlpha shl 24
            paint.style = Paint.Style.FILL
            canvas.drawOval(RectF(x - contactWidth * 0.5f, y - shadowDepth * 0.5f,
                x + contactWidth * 0.5f, y + shadowDepth), paint)
            paint.color = (soleAlpha shl 24) or 0x00403A35
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.2f * scale
            canvas.drawLine(x - contactWidth * 0.42f, y, x + contactWidth * 0.42f, y, paint)
            paint.color = previousColor
            paint.style = previousStyle
            paint.strokeWidth = previousStroke
        }

        // Shift the leg rig under the torso as weight transfers from one foot
        // to the other. Keep seated poses planted and avoid exaggerated sway.
        val balanceShift = when {
            isSitting -> 0f
            // During locomotion, translating the complete leg rig also drags
            // the stance shoe sideways. Keep travel feet in world-space while
            // retaining the small weight shift for stationary actions.
            motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT -> 0f
            else -> (motion.torsoLean * 0.18f +
                motion.alternating * (if (plantedWork) 5f else 9f) * scale)
                .coerceIn(-13f * scale, 13f * scale)
        }
        canvas.save()
        canvas.translate(balanceShift, 0f)
        // During walking/running, roll the pelvis subtly over the planted-foot
        // line. Pivoting at ground level keeps the stance shoes close to their
        // contact points while the hip line shifts naturally from side to side.
        val gaitHipRoll = if (!isSitting &&
            (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT)) {
            (motion.alternating * 1.15f).coerceIn(-1.6f, 1.6f)
        } else 0f
        canvas.rotate(gaitHipRoll, cx, ground)
        // Lower-body width is a prepared character attribute. Scale the complete
        // leg/foot rig around the pelvis-to-ground axis so knee and ankle positions
        // remain connected while the gait is evaluated.
        canvas.scale(legWidthScale, 1f, cx, ground)
        paint.color = palette[3]
        paint.strokeWidth = 25f * scale * limbScale
        paint.strokeCap = Paint.Cap.ROUND
        if (action == 30) {
            // Cycling: seated pelvis and crank-driven alternating knee/ankle arcs.
            val crank = phase * 2f
            val crankX = cx + 4f * scale
            val crankY = ground - 64f * scale
            val radius = 48f * scale
            val leftX = crankX + kotlin.math.cos(crank) * radius
            val leftY = crankY + kotlin.math.sin(crank) * radius
            val rightX = crankX + kotlin.math.cos(crank + Math.PI.toFloat()) * radius
            val rightY = crankY + kotlin.math.sin(crank + Math.PI.toFloat()) * radius
            canvas.drawLine(cx - 18f * scale, hip, cx - 42f * scale, hip + 42f * scale, paint)
            canvas.drawLine(cx - 42f * scale, hip + 42f * scale, leftX, leftY, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 42f * scale, hip + 42f * scale, paint)
            canvas.drawLine(cx + 42f * scale, hip + 42f * scale, rightX, rightY, paint)
            paint.color = palette[4]
            canvas.drawCircle(crankX, crankY, 7f * scale, paint)
            canvas.drawRoundRect(RectF(leftX - 17f * scale, leftY - 7f * scale, leftX + 17f * scale, leftY + 7f * scale), 5f, 5f, paint)
            canvas.drawRoundRect(RectF(rightX - 17f * scale, rightY - 7f * scale, rightX + 17f * scale, rightY + 7f * scale), 5f, 5f, paint)
        } else if (action == 54) {
            // Rowing: bent seated legs brace against the boat during each stroke.
            val compression = (0.5f + 0.5f * wave) * 24f * scale
            val kneeY = ground - 76f * scale + compression
            canvas.drawLine(cx - 18f * scale, hip, cx - 54f * scale, kneeY, paint)
            canvas.drawLine(cx - 54f * scale, kneeY, cx - 70f * scale, ground - 12f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 54f * scale, kneeY, paint)
            canvas.drawLine(cx + 54f * scale, kneeY, cx + 70f * scale, ground - 12f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 92f * scale, ground - 20f * scale, cx - 52f * scale, ground), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 52f * scale, ground - 20f * scale, cx + 92f * scale, ground), 8f, 8f, paint)
        } else if (action == 29) {
            // Crawling: low pelvis, alternating bent knees and palms close to floor.
            val crawl = wave * 18f * scale
            val leftKneeX = cx - 44f * scale + crawl
            val rightKneeX = cx + 44f * scale - crawl
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, ground - 48f * scale, paint)
            canvas.drawLine(leftKneeX, ground - 48f * scale, cx - 62f * scale - crawl, ground - 8f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, ground - 48f * scale, paint)
            canvas.drawLine(rightKneeX, ground - 48f * scale, cx + 62f * scale + crawl, ground - 8f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 80f * scale - crawl, ground - 15f * scale, cx - 42f * scale - crawl, ground + 2f * scale), 7f, 7f, paint)
            canvas.drawRoundRect(RectF(cx + 42f * scale + crawl, ground - 15f * scale, cx + 80f * scale + crawl, ground + 2f * scale), 7f, 7f, paint)
        } else if (action == 31) {
            // Swimming: flutter kick, alternating lower-leg extension.
            val flutter = wave * 28f * scale
            canvas.drawLine(cx - 18f * scale, hip, cx - 48f * scale, ground - 58f * scale - flutter, paint)
            canvas.drawLine(cx - 48f * scale, ground - 58f * scale - flutter, cx - 88f * scale, ground - 24f * scale + flutter, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 48f * scale, ground - 58f * scale + flutter, paint)
            canvas.drawLine(cx + 48f * scale, ground - 58f * scale + flutter, cx + 88f * scale, ground - 24f * scale - flutter, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 106f * scale, ground - 32f * scale + flutter, cx - 72f * scale, ground - 15f * scale + flutter), 7f, 7f, paint)
            canvas.drawRoundRect(RectF(cx + 72f * scale, ground - 32f * scale - flutter, cx + 106f * scale, ground - 15f * scale - flutter), 7f, 7f, paint)
        } else if (isSitting) {
            canvas.drawLine(cx - 18f * scale, hip, cx - 68f * scale, hip + 45f * scale, paint)
            canvas.drawLine(cx - 68f * scale, hip + 45f * scale, cx - 68f * scale, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 72f * scale, hip + 45f * scale, paint)
            canvas.drawLine(cx + 72f * scale, hip + 45f * scale, cx + 72f * scale, ground - 10f * scale, paint)
        } else if (isClimbing) {
            val climbStep = motion.footLift
            val leftFootY = ground - 8f * scale - climbStep
            val rightFootY = ground - 8f * scale - (34f * scale - climbStep).coerceAtLeast(0f)
            val leftKneeX = cx - 58f * scale + climbStep
            val rightKneeX = cx + 58f * scale - climbStep
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, hip + 72f * scale, paint)
            canvas.drawLine(leftKneeX, hip + 72f * scale, cx - 42f * scale - climbStep, leftFootY, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, hip + 48f * scale, paint)
            canvas.drawLine(rightKneeX, hip + 48f * scale, cx + 42f * scale + climbStep, rightFootY, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 62f * scale + climbStep, leftFootY - 10f * scale, cx - 22f * scale + climbStep, leftFootY + 8f * scale), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 22f * scale - climbStep, rightFootY - 10f * scale, cx + 62f * scale - climbStep, rightFootY + 8f * scale), 8f, 8f, paint)
        } else if (action == 60) {
            // Kneeling: both knees lower toward the floor while hips stay above them.
            val kneeY = ground - 30f * scale + abs(alternatingLeg) * 3f * scale
            canvas.drawLine(cx - 18f * scale, hip, cx - 54f * scale, kneeY, paint)
            canvas.drawLine(cx - 54f * scale, kneeY, cx - 84f * scale, ground - 8f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, cx + 54f * scale, kneeY, paint)
            canvas.drawLine(cx + 54f * scale, kneeY, cx + 84f * scale, ground - 8f * scale, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 102f * scale, ground - 17f * scale, cx - 62f * scale, ground + 2f * scale), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 62f * scale, ground - 17f * scale, cx + 102f * scale, ground + 2f * scale), 8f, 8f, paint)
        } else if (action == 37) {
            // Kicking: plant one leg and swing the other through a clear forward arc.
            val kick = abs(alternatingLeg) * 58f * scale
            val plantedKneeX = cx - 38f * scale
            val swingKneeX = cx + 48f * scale + kick * .28f
            val swingFootX = cx + 58f * scale + kick
            val swingFootY = ground - 12f * scale - kick * .55f
            canvas.drawLine(cx - 18f * scale, hip, plantedKneeX, ground - 78f * scale, paint)
            canvas.drawLine(plantedKneeX, ground - 78f * scale, cx - 24f * scale, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, swingKneeX, ground - 72f * scale - kick * .18f, paint)
            canvas.drawLine(swingKneeX, ground - 72f * scale - kick * .18f, swingFootX, swingFootY, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 44f * scale, ground - 20f * scale, cx - 4f * scale, ground), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(swingFootX - 18f * scale, swingFootY - 8f * scale, swingFootX + 26f * scale, swingFootY + 10f * scale), 8f, 8f, paint)
        } else if (action == 12) {
            // Dance steps alternate weight and lift each foot instead of sliding both feet.
            val leftLift = maxOf(0f, alternatingLeg) * 34f * scale
            val rightLift = maxOf(0f, -alternatingLeg) * 34f * scale
            val leftKneeX = cx - 38f * scale - alternatingLeg * 14f * scale
            val rightKneeX = cx + 38f * scale - alternatingLeg * 14f * scale
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, ground - 78f * scale + leftLift * .25f, paint)
            canvas.drawLine(leftKneeX, ground - 78f * scale + leftLift * .25f, cx - 24f * scale - alternatingLeg * 18f * scale, ground - 10f * scale - leftLift, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, ground - 78f * scale + rightLift * .25f, paint)
            canvas.drawLine(rightKneeX, ground - 78f * scale + rightLift * .25f, cx + 24f * scale - alternatingLeg * 18f * scale, ground - 10f * scale - rightLift, paint)
            paint.color = palette[4]
            canvas.drawRoundRect(RectF(cx - 44f * scale - alternatingLeg * 18f * scale, ground - 20f * scale - leftLift, cx - 4f * scale - alternatingLeg * 18f * scale, ground - leftLift), 8f, 8f, paint)
            canvas.drawRoundRect(RectF(cx + 4f * scale - alternatingLeg * 18f * scale, ground - 20f * scale - rightLift, cx + 44f * scale - alternatingLeg * 18f * scale, ground - rightLift), 8f, 8f, paint)
        } else if (plantedWork) {
            val shift = if (action == 22 || action == 23 || action == 24 || action == 25 || action == 48) workCycle * 3f * scale else workCycle * 7f * scale
            // Alternate knee compression to show weight transfer while the feet stay grounded.
            val leftBend = workDip + maxOf(0f, workCycle) * 5f * scale
            val rightBend = workDip + maxOf(0f, -workCycle) * 5f * scale
            val leftKneeX = cx - 42f * scale - shift
            val rightKneeX = cx + 42f * scale + shift
            val leftKneeY = ground - 76f * scale + leftBend
            val rightKneeY = ground - 76f * scale + rightBend
            canvas.drawLine(cx - 18f * scale, hip, leftKneeX, leftKneeY, paint)
            canvas.drawLine(leftKneeX, leftKneeY, cx - 28f * scale - shift, ground - 10f * scale, paint)
            canvas.drawLine(cx + 18f * scale, hip, rightKneeX, rightKneeY, paint)
            canvas.drawLine(rightKneeX, rightKneeY, cx + 28f * scale + shift, ground - 10f * scale, paint)
            paint.color = palette[4]
            drawFootContact(cx - 29f * scale - shift, ground - 1f * scale, 42f * scale)
            drawFootContact(cx + 29f * scale + shift, ground - 1f * scale, 42f * scale)
            canvas.drawRoundRect(RectF(cx - 50f * scale - shift, ground - 20f * scale, cx - 8f * scale - shift, ground), 9f, 9f, paint)
            canvas.drawRoundRect(RectF(cx + 8f * scale + shift, ground - 20f * scale, cx + 50f * scale + shift, ground), 9f, 9f, paint)
        } else {
            val leftSwing = if (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT) motion.leftFootOffset else stride
            val rightSwing = if (motion.family == ProceduralMotionEngine.Family.TRAVEL ||
                motion.family == ProceduralMotionEngine.Family.SPORT) motion.rightFootOffset else -stride
            val leftLift = motion.leftFootLift
            val rightLift = motion.rightFootLift
            val leftHipX = cx - 18f * scale * hipPivotScale
            val rightHipX = cx + 18f * scale * hipPivotScale
            val jointFrame = samplePreparedJoints(preparedJointFrames, t)
            val leftKneeX = cx + (jointFrame?.leftKneeX ?: (-28f * kneeBendScale + leftSwing * 0.42f)) * scale
            val rightKneeX = cx + (jointFrame?.rightKneeX ?: (28f * kneeBendScale + rightSwing * 0.42f)) * scale
            val leftKneeY = ground + (jointFrame?.leftKneeY ?: (-82f * thighLengthScale - leftLift * 0.35f)) * scale
            val rightKneeY = ground + (jointFrame?.rightKneeY ?: (-82f * thighLengthScale - rightLift * 0.35f)) * scale
            val leftAnkleX = cx + (jointFrame?.leftAnkleX ?: (-20f + leftSwing)) * scale
            val rightAnkleX = cx + (jointFrame?.rightAnkleX ?: (20f + rightSwing)) * scale
            val preparedLeftAnkleY = jointFrame?.leftAnkleY ?: (-12f * shinLengthScale - leftLift)
            val preparedRightAnkleY = jointFrame?.rightAnkleY ?: (-12f * shinLengthScale - rightLift)
            // Ease the ankle back to the exact sole-on-ground height as the saved
            // plant weight settles, preventing a small floating gap after landing.
            val leftPlant = jointFrame?.leftFootPlant ?: 0f
            val rightPlant = jointFrame?.rightFootPlant ?: 0f
            val leftAnkleY = ground + (preparedLeftAnkleY + (-12f - preparedLeftAnkleY) * leftPlant) * scale
            val rightAnkleY = ground + (preparedRightAnkleY + (-12f - preparedRightAnkleY) * rightPlant) * scale
            // Use the prepared ankle trajectory as the source of truth for foot contact
            // and toe-off, so shoe rotation cannot disagree with the saved leg keyframes.
            val leftFootLiftForRig = jointFrame?.let { (-12f - it.leftAnkleY).coerceAtLeast(0f) } ?: leftLift
            val rightFootLiftForRig = jointFrame?.let { (-12f - it.rightAnkleY).coerceAtLeast(0f) } ?: rightLift
            canvas.drawLine(leftHipX, hip, leftKneeX, leftKneeY, paint)
            canvas.drawLine(leftKneeX, leftKneeY, leftAnkleX, leftAnkleY, paint)
            canvas.drawLine(rightHipX, hip, rightKneeX, rightKneeY, paint)
            canvas.drawLine(rightKneeX, rightKneeY, rightAnkleX, rightAnkleY, paint)
            // Knee caps and slim calf highlights make the thigh/shin hinge
            // readable in motion instead of looking like two straight sticks.
            canvas.drawCircle(leftKneeX, leftKneeY, 11f * scale, paint)
            canvas.drawCircle(rightKneeX, rightKneeY, 11f * scale, paint)
            val legColor = paint.color
            paint.color = 0x33FFFFFF
            paint.strokeWidth = 3f * scale
            canvas.drawLine(
                leftKneeX + (leftAnkleX - leftKneeX) * .20f - 3f * scale,
                leftKneeY + (leftAnkleY - leftKneeY) * .20f,
                leftKneeX + (leftAnkleX - leftKneeX) * .72f - 3f * scale,
                leftKneeY + (leftAnkleY - leftKneeY) * .72f, paint
            )
            canvas.drawLine(
                rightKneeX + (rightAnkleX - rightKneeX) * .20f + 3f * scale,
                rightKneeY + (rightAnkleY - rightKneeY) * .20f,
                rightKneeX + (rightAnkleX - rightKneeX) * .72f + 3f * scale,
                rightKneeY + (rightAnkleY - rightKneeY) * .72f, paint
            )
            paint.color = legColor
            paint.strokeWidth = 25f * scale * limbScale
            paint.color = palette[4]
            // Fade ground contact continuously during toe-off instead of
            // popping the shadow and sole on/off at a single lift threshold.
            // Ease contact loss and toe-off rotation with a smoothstep curve.
            // This avoids a linear-looking fade and softens the heel's lift at both ends.
            val leftLiftRatio = (leftFootLiftForRig / 18f).coerceIn(0f, 1f)
            val rightLiftRatio = (rightFootLiftForRig / 18f).coerceIn(0f, 1f)
            val leftToeOff = leftLiftRatio * leftLiftRatio * (3f - 2f * leftLiftRatio)
            val rightToeOff = rightLiftRatio * rightLiftRatio * (3f - 2f * rightLiftRatio)
            val leftContact = 1f - leftToeOff
            val rightContact = 1f - rightToeOff
            drawFootContact(leftAnkleX - 2f * scale, ground - 1f * scale, 40f * scale, leftContact)
            drawFootContact(rightAnkleX + 2f * scale, ground - 1f * scale, 40f * scale, rightContact)
            // Toe-off rolls the shoe forward as the heel leaves the floor;
            // stance shoes remain level and their sole stays aligned to contact.
            val leftRoll = if (leftFootLiftForRig > 0.5f) {
                leftToeOff * (if (leftSwing >= 0f) 13f else -9f)
            } else 0f
            val rightRoll = if (rightFootLiftForRig > 0.5f) {
                rightToeOff * (if (rightSwing >= 0f) 13f else -9f)
            } else 0f
            canvas.save()
            // A descending foot briefly raises its toe around the heel before contact.
            // Once the heel-strike phase ends, retain the existing toe-pivot push-off.
            val leftHeelStrike = jointFrame?.leftHeelStrike ?: 0f
            if (leftHeelStrike > 0.01f) {
                canvas.rotate(6f * leftHeelStrike, leftAnkleX + 18f * scale, ground - 1f * scale)
            } else {
                canvas.rotate(-kotlin.math.abs(leftRoll), leftAnkleX - 22f * scale, ground - 1f * scale)
            }
            canvas.drawRoundRect(RectF(leftAnkleX - 22f * scale, leftAnkleY - 6f * scale, leftAnkleX + 18f * scale, leftAnkleY + 12f * scale), 9f, 9f, paint)
            paint.color = 0x55FFFFFF
            canvas.drawRoundRect(RectF(leftAnkleX + 5f * scale, leftAnkleY - 3f * scale, leftAnkleX + 14f * scale, leftAnkleY + 3f * scale), 3f, 3f, paint)
            canvas.restore()
            paint.color = palette[4]
            canvas.save()
            val rightHeelStrike = jointFrame?.rightHeelStrike ?: 0f
            if (rightHeelStrike > 0.01f) {
                canvas.rotate(-6f * rightHeelStrike, rightAnkleX - 18f * scale, ground - 1f * scale)
            } else {
                canvas.rotate(kotlin.math.abs(rightRoll), rightAnkleX + 22f * scale, ground - 1f * scale)
            }
            canvas.drawRoundRect(RectF(rightAnkleX - 18f * scale, rightAnkleY - 6f * scale, rightAnkleX + 22f * scale, rightAnkleY + 12f * scale), 9f, 9f, paint)
            paint.color = 0x55FFFFFF
            canvas.drawRoundRect(RectF(rightAnkleX - 14f * scale, rightAnkleY - 3f * scale, rightAnkleX - 5f * scale, rightAnkleY + 3f * scale), 3f, 3f, paint)
            canvas.restore()
        }

        canvas.restore()

        // Rotate the complete upper-body rig around the hips so torso, shoulders,
        // articulated arms, held props and head share one coherent lean.
        canvas.save()
        canvas.rotate((lean * 0.16f).coerceIn(-2.5f, 2.5f) + turnAngle, cx, hip)
        paint.color = palette[0]
        val torso = Path().apply {
            moveTo(cx - 52f * scale * shoulderScale + lean, shoulder + bob)
            quadTo(cx + lean, bodyTop + 18f * scale + bob, cx + 52f * scale * shoulderScale + lean, shoulder + bob)
            lineTo(cx + 38f * scale * shoulderScale, hip)
            lineTo(cx - 38f * scale * shoulderScale, hip)
            close()
        }
        canvas.drawPath(torso, paint)

        paint.color = palette[1]
        paint.strokeWidth = 18f * scale * limbScale
        val leftShoulderX = cx - 44f * scale * shoulderScale * shoulderPivotScale + lean
        val rightShoulderX = cx + 44f * scale * shoulderScale * shoulderPivotScale + lean
        val shoulderY = shoulder + bob
        val loadPrompt = (scene.narration + " " + scene.actionDescription + " " +
            scene.objectDescriptions.joinToString(" ")).lowercase()
        val heavyLoad = listOf("heavy", "heavy box", "heavy bag", "large crate", "भारी", "वजनदार")
            .any(loadPrompt::contains)
        val interactionHold = action in setOf(26, 70, 71, 72)
        val loadStrength = if (!interactionHold) 0f else if (heavyLoad) 1f else 0.58f
        val liftStrain = when (action) {
            70 -> ((t - 0.24f) / 0.40f).coerceIn(0f, 1f)
            71 -> 1f - ((t - 0.84f) / 0.16f).coerceIn(0f, 1f)
            else -> 1f
        }.coerceIn(0f, 1f) * loadStrength
        val preparedArmJoints = samplePreparedJoints(preparedJointFrames, t)
        fun drawArticulatedArm(sx: Float, sy: Float, ex: Float, ey: Float, preparedElbow: Pair<Float, Float>? = null) {
            val dx = ex - sx
            val dy = ey - sy
            val targetLength = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val side = if (ex < cx) -1f else 1f
            // Two-bone inverse kinematics keeps upper arm and forearm
            // connected with stable proportions while the wrist follows
            // the animated target. This avoids a sliding, stretched elbow.
            val upperLength = targetLength * 0.54f * upperArmLengthScale
            val lowerLength = targetLength * 0.46f * forearmLengthScale
            val maxReach = upperLength + lowerLength - 0.5f * scale
            val minReach = abs(upperLength - lowerLength) + 0.5f * scale
            val solvedLength = targetLength.coerceIn(minReach, maxReach.coerceAtLeast(minReach + 0.1f))
            val ux = dx / targetLength
            val uy = dy / targetLength
            val along = ((upperLength * upperLength - lowerLength * lowerLength +
                solvedLength * solvedLength) / (2f * solvedLength)).coerceIn(0f, upperLength)
            val perpendicular = kotlin.math.sqrt((upperLength * upperLength - along * along).coerceAtLeast(0f))
            val bendSide = side * elbowBendScale * (1f + liftStrain * 0.12f)
            val elbowX = preparedElbow?.first ?: (sx + ux * along - uy * perpendicular * bendSide)
            val elbowY = preparedElbow?.second ?: (sy + uy * along + ux * perpendicular * bendSide)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (18f + 1.8f * liftStrain) * scale * limbScale
            canvas.drawLine(sx, sy, elbowX, elbowY, paint)
            canvas.drawLine(elbowX, elbowY, ex, ey, paint)
            // Articulated joints get a small rounded cap and a lighter tendon
            // highlight so the elbow reads as a bend instead of a single tube.
            canvas.drawCircle(sx, sy, 10f * scale, paint)
            canvas.drawCircle(elbowX, elbowY, 8.5f * scale, paint)
            canvas.drawCircle(ex, ey, 8f * scale, paint)
            val jointColor = paint.color
            paint.color = 0x44FFFFFF
            paint.strokeWidth = 2.2f * scale
            canvas.drawLine(
                sx + (elbowX - sx) * 0.18f, sy + (elbowY - sy) * 0.18f - 3f * scale,
                sx + (elbowX - sx) * 0.72f, sy + (elbowY - sy) * 0.72f - 3f * scale, paint
            )
            canvas.drawLine(
                elbowX + (ex - elbowX) * 0.18f, elbowY + (ey - elbowY) * 0.18f - 2f * scale,
                elbowX + (ex - elbowX) * 0.72f, elbowY + (ey - elbowY) * 0.72f - 2f * scale, paint
            )
            paint.color = jointColor
            paint.strokeWidth = 18f * scale * limbScale
            if (liftStrain > 0.05f) {
                // A short wrist crease suggests the hand is bracing the load.
                val nx = -dy / targetLength
                val ny = dx / targetLength
                paint.strokeWidth = 2.8f * scale
                canvas.drawLine(ex - nx * 7f * scale, ey - ny * 7f * scale,
                    ex + nx * 7f * scale, ey + ny * 7f * scale, paint)
                paint.strokeWidth = 18f * scale * limbScale
            }
        }
        when (action) {
            4 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 66f * scale, hip - 25f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, bodyTop + 25f * scale)
            }
            5 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, bodyTop + 28f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 62f * scale, hip - 15f * scale)
            }
            6 -> {
                // Waving wrists and elbows are prepared and persisted before rendering.
                // Legacy blueprints retain the original deterministic pose as a fallback.
                val leftWaveX = preparedArmJoints?.let { cx + it.leftWristX * scale + lean }
                    ?: cx - 88f * scale
                val leftWaveY = preparedArmJoints?.let { ground + it.leftWristY * scale + bob }
                    ?: shoulderY + 55f * scale + wave * 8f
                val rightWaveX = preparedArmJoints?.let { cx + it.rightWristX * scale + lean }
                    ?: cx + 88f * scale
                val rightWaveY = preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                    ?: shoulderY + 55f * scale - wave * 8f
                drawArticulatedArm(
                    leftShoulderX, shoulderY, leftWaveX, leftWaveY,
                    preparedArmJoints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY, rightWaveX, rightWaveY,
                    preparedArmJoints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            7 -> {
                // Greeting gesture consumes the wrists and elbows saved during preparation.
                val greeting = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    greeting?.let { cx + it.leftWristX * scale + lean } ?: cx - 62f * scale,
                    greeting?.let { ground + it.leftWristY * scale + bob } ?: ground - 115f * scale,
                    greeting?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    greeting?.let { cx + it.rightWristX * scale + lean } ?: cx + 72f * scale,
                    greeting?.let { ground + it.rightWristY * scale + bob } ?: bodyTop - 28f * scale + wave * 13f,
                    greeting?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            8 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 72f * scale, hip - 4f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale, hip - 34f * scale + wave * 9f)
            }
            9 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, hip - 12f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 142f * scale, shoulderY - 44f * scale + wave * 5f)
            }
            10 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 100f * scale, bodyTop - 34f * scale + wave * 7f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 100f * scale, bodyTop - 34f * scale - wave * 7f)
            }
            11 -> {
                val gesture = if (wave >= 0f) 1f else -1f
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 94f * scale, shoulderY + 22f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + (82f + 24f * gesture) * scale, shoulderY - 24f * scale)
            }
            12 -> {
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 88f * scale, shoulderY - 34f * scale + wave * 18f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 88f * scale, shoulderY - 34f * scale - wave * 18f)
            }
            13 -> { // Reading consumes the saved two-hand book-hold pose.
                val reading = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    reading?.let { cx + it.leftWristX * scale + lean } ?: cx - 12f * scale,
                    reading?.let { ground + it.leftWristY * scale + bob } ?: shoulderY + 62f * scale,
                    reading?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    reading?.let { cx + it.rightWristX * scale + lean } ?: cx + 12f * scale,
                    reading?.let { ground + it.rightWristY * scale + bob } ?: shoulderY + 62f * scale,
                    reading?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            14 -> { // Phone call consumes the saved ear-level wrist and relaxed opposite arm.
                val phoneCall = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    phoneCall?.let { cx + it.leftWristX * scale + lean } ?: cx - 62f * scale,
                    phoneCall?.let { ground + it.leftWristY * scale + bob } ?: hip - 5f * scale,
                    phoneCall?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    phoneCall?.let { cx + it.rightWristX * scale + lean } ?: cx + 40f * scale,
                    phoneCall?.let { ground + it.rightWristY * scale + bob } ?: bodyTop + 4f * scale,
                    phoneCall?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            15 -> { // Cooking consumes the prepared stirring and supporting-hand keyframes.
                val cooking = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    cooking?.let { cx + it.leftWristX * scale + lean } ?: cx - 74f * scale,
                    cooking?.let { ground + it.leftWristY * scale + bob } ?: hip - 12f * scale,
                    cooking?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    cooking?.let { cx + it.rightWristX * scale + lean } ?: cx + 72f * scale,
                    cooking?.let { ground + it.rightWristY * scale + bob } ?: hip - 30f * scale + motion.armLift * 0.18f,
                    cooking?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            16 -> { // Gardening consumes the prepared reach toward the plant.
                val gardening = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    gardening?.let { cx + it.leftWristX * scale + lean } ?: cx - 78f * scale,
                    gardening?.let { ground + it.leftWristY * scale + bob } ?: hip + 12f * scale,
                    gardening?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    gardening?.let { cx + it.rightWristX * scale + lean } ?: cx + 68f * scale + motion.armReach * 0.12f,
                    gardening?.let { ground + it.rightWristY * scale + bob } ?: hip - 8f * scale + motion.armLift * 0.12f,
                    gardening?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            17 -> { // ball play: ready stance with arms open
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 104f * scale, shoulderY + 34f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 104f * scale, shoulderY + 34f * scale)
            }
            18 -> { // resting: relaxed arms close to the body
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale, hip - 2f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, hip - 2f * scale)
            }
            19 -> { // Painting follows the prepared reach and elbow bend along the canvas path.
                val painting = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    painting?.let { cx + it.leftWristX * scale + lean } ?: cx - 70f * scale,
                    painting?.let { ground + it.leftWristY * scale + bob } ?: hip - 5f * scale,
                    painting?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    painting?.let { cx + it.rightWristX * scale + lean } ?: cx + 112f * scale + motion.armReach * 0.12f,
                    painting?.let { ground + it.rightWristY * scale + bob } ?: bodyTop + 22f * scale + motion.armLift * 0.12f,
                    painting?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            20 -> { // Cleaning follows the prepared alternating wrist and elbow sweep.
                val cleaning = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    cleaning?.let { cx + it.leftWristX * scale + lean } ?: cx - 92f * scale,
                    cleaning?.let { ground + it.leftWristY * scale + bob } ?: hip + 28f * scale + wave * 8f,
                    cleaning?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    cleaning?.let { cx + it.rightWristX * scale + lean } ?: cx + 78f * scale,
                    cleaning?.let { ground + it.rightWristY * scale + bob } ?: hip + 18f * scale - wave * 8f,
                    cleaning?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            21 -> { // exercise: repeated raised-arm movement
                val lift = abs(wave) * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, bodyTop - 10f * scale - lift)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 78f * scale, bodyTop - 10f * scale - lift)
            }
            22 -> {
                val instrumentText = (scene.narration + " " + scene.visualPrompt + " " +
                    scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
                when {
                    listOf("piano", "keyboard", "कीबोर्ड", "पियानो").any(instrumentText::contains) -> {
                        val travel = kotlin.math.sin(phase * 1.7f) * 15f * scale
                        val leftTap = abs(kotlin.math.sin(phase * 6.2f)) * 9f * scale
                        val rightTap = abs(kotlin.math.sin(phase * 6.2f + 1.4f)) * 9f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 58f * scale + travel, hip + 3f * scale + leftTap)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale + travel, hip + 3f * scale + rightTap)
                    }
                    listOf("tabla", "drum", "ढोलक", "तबला").any(instrumentText::contains) -> {
                        val leftTap = abs(kotlin.math.sin(phase * 7f)) * 18f * scale
                        val rightTap = abs(kotlin.math.sin(phase * 7f + 1.8f)) * 18f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 50f * scale, hip + 18f * scale - leftTap)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 50f * scale, hip + 18f * scale - rightTap)
                    }
                    listOf("flute", "बांसुरी", "बाँसुरी").any(instrumentText::contains) -> {
                        val fingerRun = kotlin.math.sin(phase * 5f) * 7f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx - 76f * scale, bodyTop + 12f * scale + fingerRun)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx + 76f * scale, bodyTop + 12f * scale - fingerRun)
                    }
                    else -> {
                        val strum = kotlin.math.sin(phase * 5.5f) * 13f * scale
                        val fretChange = kotlin.math.sin(phase * 1.35f) * 5f * scale
                        drawArticulatedArm(leftShoulderX, shoulderY, cx + 62f * scale, hip - 30f * scale + fretChange)
                        drawArticulatedArm(rightShoulderX, shoulderY, cx - 18f * scale + strum, hip + 30f * scale + strum * 0.35f)
                    }
                }
            }
            23 -> { // holding a camera up to take a photo
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, bodyTop + 10f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, bodyTop + 10f * scale)
            }
            24 -> { // selecting items while shopping
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 74f * scale, hip - 10f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 82f * scale, hip - 32f * scale + wave * 5f)
            }
            25 -> { // eating or drinking
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 72f * scale, hip - 5f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 26f * scale, bodyTop + 36f * scale)
            }
            26 -> { // carrying a box: hands meet the two side edges
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, hip - 20f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, hip - 20f * scale)
            }
            27, 62 -> { // jumping: swing both arms up during take-off, then lower on landing
                val lift = motion.footLift * 0.72f
                val landing = ((t - .82f) / .18f).coerceIn(0f, 1f)
                val armHeight = bodyTop - 18f * scale - lift + landing * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 82f * scale, armHeight + wave * 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 82f * scale, armHeight - wave * 8f * scale)
            }
            28, 61 -> { // climbing: alternate overhead hand reaches with the opposite foot
                val reachPhase = wave
                val leftReach = maxOf(0f, reachPhase)
                val rightReach = maxOf(0f, -reachPhase)
                drawArticulatedArm(leftShoulderX, shoulderY,
                    cx - (78f + leftReach * 34f) * scale,
                    bodyTop - (12f + leftReach * 76f) * scale)
                drawArticulatedArm(rightShoulderX, shoulderY,
                    cx + (78f + rightReach * 34f) * scale,
                    bodyTop - (12f + rightReach * 76f) * scale)
            }
            68 -> { // dataset approach: reach toward the target object
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 68f * scale, hip - 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 118f * scale + motion.armReach * .10f, shoulderY + 12f * scale)
            }
            69 -> { // dataset retreat: withdraw hands after contact
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 62f * scale, hip - 4f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 58f * scale, hip - 4f * scale)
            }
            70 -> { // reach down, grasp, then lift with the held object
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val liftProgress = raw * raw * (3f - 2f * raw)
                val handStart = ground - 36f * scale
                val handEnd = hip - 42f * scale
                val handHeight = handStart + (handEnd - handStart) * liftProgress
                // Keep both wrists aligned with the carried prop's side grips.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, handHeight)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, handHeight)
            }
            71 -> { // lower the held object to its resting surface before releasing
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val placeProgress = raw * raw * (3f - 2f * raw)
                val handStart = hip - 42f * scale
                val handEnd = ground - 36f * scale
                val handHeight = handStart + (handEnd - handStart) * placeProgress
                // The hands converge on the object's left/right edges while lowering it.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, handHeight)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, handHeight)
            }
            72 -> { // dataset hold: keep both hands in stable contact
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 34f * scale, hip - 24f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 34f * scale, hip - 24f * scale)
            }
            73 -> { // dataset pour: tilt the held container toward its target
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 68f * scale, hip - 6f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 90f * scale, shoulderY + 42f * scale + motion.armLift * .08f)
            }
            74 -> { // dataset screw: short repeated wrist/tool movement
                val twist = kotlin.math.sin(phase * 4f) * 12f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 64f * scale, hip - 8f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 86f * scale, hip - 42f * scale + twist)
            }
            29 -> { // Crawling: alternating forearm support and forward reach.
                val reach = wave * 22f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 92f * scale - reach, ground - 28f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale + reach, ground - 28f * scale)
            }
            30 -> { // Cycling: both hands stay on the handlebar.
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, shoulderY + 32f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 78f * scale, shoulderY + 32f * scale)
            }
            31 -> { // Swimming: alternating freestyle recovery and underwater pull.
                val stroke = kotlin.math.sin(phase * 2f)
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 92f * scale, shoulderY - 68f * scale + stroke * 34f * scale)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 92f * scale, shoulderY + 42f * scale - stroke * 34f * scale)
            }
            54 -> { // Rowing: hands pull toward torso then extend forward.
                val pull = (0.5f + 0.5f * wave) * 34f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 102f * scale + pull, shoulderY + 66f * scale - pull * .45f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 102f * scale - pull, shoulderY + 66f * scale - pull * .45f)
            }
            28, 61 -> { // climbing: alternating overhead handholds and bent reaching arms
                val reach = kotlin.math.sin(phase) * 18f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 78f * scale, bodyTop - 48f * scale - reach)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 70f * scale, shoulderY - 8f * scale + reach)
            }
            in 27..69 -> {
                val reach = kotlin.math.sin(phase * 2f) * 25f * scale
                val joints = preparedArmJoints
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    joints?.let { cx + it.leftWristX * scale + lean } ?: (cx - 70f * scale - reach),
                    joints?.let { ground + it.leftWristY * scale + bob } ?: (shoulderY + 40f * scale + abs(wave) * 10f),
                    joints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) }
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    joints?.let { cx + it.rightWristX * scale + lean } ?: (cx + 70f * scale + reach),
                    joints?.let { ground + it.rightWristY * scale + bob } ?: (shoulderY + 40f * scale - abs(wave) * 10f),
                    joints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) }
                )
            }
            70, 71, 72, 73, 74 -> {
                val reach = kotlin.math.sin(phase * 2f) * 25f * scale
                drawArticulatedArm(leftShoulderX, shoulderY, cx - 70f * scale - reach, shoulderY + 40f * scale + abs(wave) * 10f)
                drawArticulatedArm(rightShoulderX, shoulderY, cx + 70f * scale + reach, shoulderY + 40f * scale - abs(wave) * 10f)
            }
            else -> {
                val armSwing = when (action) { 1 -> stride * 0.72f; 2 -> stride * 0.82f; else -> wave * 9f }
                val lift = if (action == 3) 8f else 0f
                val walkArmLift = if (action == 1 || action == 2) wave * 7f * scale else 0f
                // Arms swing opposite the legs: when the left leg advances,
                // the right arm advances, helping the gait read as balanced.
                drawArticulatedArm(
                    leftShoulderX, shoulderY,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) cx + preparedArmJoints.leftWristX * scale + lean else cx - 62f * scale + armSwing,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) ground + preparedArmJoints.leftWristY * scale + bob else ground - (118f - lift) * scale - walkArmLift,
                    if (action == 1 || action == 2) preparedArmJoints?.let { (cx + it.leftElbowX * scale + lean) to (ground + it.leftElbowY * scale + bob) } else null
                )
                drawArticulatedArm(
                    rightShoulderX, shoulderY,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) cx + preparedArmJoints.rightWristX * scale + lean else cx + 62f * scale - armSwing,
                    if ((action == 1 || action == 2) && preparedArmJoints != null) ground + preparedArmJoints.rightWristY * scale + bob else ground - (118f - lift) * scale + walkArmLift,
                    if (action == 1 || action == 2) preparedArmJoints?.let { (cx + it.rightElbowX * scale + lean) to (ground + it.rightElbowY * scale + bob) } else null
                )
            }
        }

        // The action-specific arm pose above already reaches the interaction
        // point. Drawing a second generic reach arm here created a visible
        // duplicate/third arm on many object interactions.
        val headY = bodyTop + bob * 0.45f + if (action == 4) -3f * scale else 0f
        val faceX = cx + lean * 0.35f
        // Small hand shapes make gestures readable instead of ending in blunt arm lines.
        // Hand markers use the same endpoints as the articulated arm rig.
        // Keeping left/right endpoints separate avoids floating hands on asymmetric tasks.
        val rightHandY = when (action) {
            19, 20 -> preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                ?: if (action == 19) bodyTop + 22f * scale + motion.armLift * 0.12f else hip + 18f * scale - wave * 8f * scale
            4 -> bodyTop + 25f * scale
            5 -> bodyTop + 28f * scale
            7 -> bodyTop - 28f * scale + wave * 13f * scale
            9 -> shoulderY - 44f * scale + wave * 5f * scale
            10, 12 -> bodyTop - 34f * scale
            11 -> shoulderY - 24f * scale
            13 -> shoulderY + 62f * scale
            14 -> bodyTop + 4f * scale
            15 -> hip - 30f * scale + motion.armLift * 0.18f
            16 -> hip - 8f * scale + motion.armLift * 0.12f
            17 -> shoulderY + 34f * scale
            18 -> hip - 2f * scale
            19 -> bodyTop + 22f * scale + motion.armLift * 0.12f
            20 -> hip + 18f * scale - wave * 8f * scale
            21 -> bodyTop - 10f * scale - abs(wave) * 34f * scale
            22 -> hip - 28f * scale + wave * 6f * scale
            23 -> bodyTop + 10f * scale
            24 -> hip - 32f * scale + wave * 5f * scale
            25 -> bodyTop + 36f * scale
            26 -> hip - 20f * scale
            28, 61 -> bodyTop - 48f * scale - kotlin.math.sin(phase) * 18f * scale
            70 -> {
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (ground - 36f * scale) + ((hip - 42f * scale) - (ground - 36f * scale)) * eased
            }
            71 -> {
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (hip - 42f * scale) + ((ground - 36f * scale) - (hip - 42f * scale)) * eased
            }
            72 -> hip - 24f * scale
            73 -> shoulderY + 42f * scale + motion.armLift * 0.08f
            74 -> hip - 42f * scale + kotlin.math.sin(phase * 4f) * 12f * scale
            in 27..69 -> preparedArmJoints?.let { ground + it.rightWristY * scale + bob }
                ?: (shoulderY + 40f * scale + wave * 10f * scale)
            else -> ground - 118f * scale
        }
        val leftHandY = when (action) {
            15 -> hip - 12f * scale
            16 -> hip + 12f * scale
            19 -> preparedArmJoints?.let { ground + it.leftWristY * scale + bob } ?: (hip - 5f * scale)
            20 -> preparedArmJoints?.let { ground + it.leftWristY * scale + bob } ?: (hip + 28f * scale + wave * 8f * scale)
            22 -> hip - 12f * scale
            24 -> hip - 10f * scale
            26 -> hip - 20f * scale
            70 -> rightHandY
            71 -> rightHandY
            72 -> rightHandY
            73 -> hip - 6f * scale
            74 -> hip - 8f * scale
            else -> rightHandY
        }
        val handY = rightHandY
        val leftHandX = when (action) { 6, 10, 11, 12 -> cx - 90f * scale; 13 -> cx - 12f * scale; 15 -> cx - 74f * scale; 16 -> cx - 78f * scale; 17, 21 -> cx - 104f * scale; 19, 20 -> preparedArmJoints?.let { cx + it.leftWristX * scale + lean } ?: if (action == 19) cx - 70f * scale else cx - 92f * scale; in 27..69 -> preparedArmJoints?.let { cx + it.leftWristX * scale + lean } ?: (cx - 62f * scale); 22 -> cx - 70f * scale; 23 -> cx - 34f * scale; 24 -> cx - 74f * scale; 26, 70, 71, 72 -> cx - 34f * scale; 73 -> cx - 68f * scale; 74 -> cx - 64f * scale; else -> cx - 62f * scale }
        val rightHandX = when (action) { 19, 20 -> preparedArmJoints?.let { cx + it.rightWristX * scale + lean } ?: if (action == 19) cx + 112f * scale else cx + 78f * scale; in 27..69 -> preparedArmJoints?.let { cx + it.rightWristX * scale + lean } ?: (cx + 62f * scale); 9 -> cx + 142f * scale; 10, 12 -> cx + 100f * scale; 11 -> cx + 106f * scale; 13 -> cx + 12f * scale; 14 -> cx + 40f * scale; 15 -> cx + 72f * scale; 16 -> cx + 68f * scale; 17, 21 -> cx + 104f * scale; 19 -> cx + 112f * scale; 20 -> cx + 78f * scale; 22 -> cx + 66f * scale; 23 -> cx + 34f * scale; 24 -> cx + 82f * scale; 25 -> cx + 26f * scale; 26, 70, 71, 72 -> cx + 34f * scale; 73 -> cx + 90f * scale; 74 -> cx + 86f * scale; else -> cx + 62f * scale }
        paint.color = palette[1]
        fun drawArticulatedHand(x: Float, y: Float, side: Float, isLeft: Boolean) {
            val handColor = paint.color
            val palmWidth = 12f * scale
            val palmHeight = 15f * scale
            fun gripEase(value: Float): Float {
                val v = value.coerceIn(0f, 1f)
                return v * v * (3f - 2f * v)
            }
            // Fingers close only when the wrist reaches the prop, stay curled
            // during the hold, and open again on release. This keeps the grip
            // phase synchronized with the prop's pickup/place trajectory.
            // Grip closure is read from the persisted joint-keyframe blueprint.
            val grip = if (isLeft) preparedArmJoints?.leftGrip ?: 0f else preparedArmJoints?.rightGrip ?: 0f
            val curl = when (action) {
                22 -> 0.30f + abs(kotlin.math.sin(phase * 3f)) * 0.30f
                23 -> 0.12f + grip * 0.18f
                25, 73, 74 -> 0.24f + grip * 0.52f
                15, 16, 19, 20 -> 0.18f + grip * 0.54f
                26, 70, 71, 72 -> 0.16f + grip * 0.76f
                else -> 0.20f + abs(kotlin.math.sin(phase * 1.5f + if (isLeft) 0f else 1f)) * 0.12f
            }
            canvas.drawOval(RectF(x - palmWidth, y - palmHeight, x + palmWidth, y + palmHeight), paint)
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 3.2f * scale
            // Four separate finger strokes articulate from the palm; their spread
            // and curl change with the task instead of ending in a round mitten.
            for (finger in 0..3) {
                val savedSpread = if (isLeft) preparedArmJoints?.leftFingerSpread ?: 1f
                    else preparedArmJoints?.rightFingerSpread ?: 1f
                val spread = (finger - 1.5f) * 5.2f * scale * savedSpread
                val length = (13f - abs(finger - 1.5f) * 1.8f) * scale
                val fan = (finger - 1.5f) * (1f - curl) * 3.2f * scale
                val startX = x + spread * 0.52f
                val startY = y - 7f * scale
                val savedIndexX = if (isLeft) preparedArmJoints?.leftIndexTipX else preparedArmJoints?.rightIndexTipX
                val savedIndexY = if (isLeft) preparedArmJoints?.leftIndexTipY else preparedArmJoints?.rightIndexTipY
                val endX = if (finger == 3 && savedIndexX != null && savedIndexX != 0f)
                    x + side * savedIndexX * scale
                else startX + fan + side * (if (isLeft) -1f else 1f) * curl * 2.5f * scale
                val endY = if (finger == 3 && savedIndexY != null && savedIndexY != 0f)
                    y + savedIndexY * scale
                else startY - length * (1f - curl * 0.42f)
                canvas.drawLine(startX, startY, endX, endY, paint)
                canvas.drawCircle(endX, endY, 1.8f * scale, paint)
            }
            // Opposing thumb gives the hand a readable pinch/grip silhouette.
            val thumbDirection = if (isLeft) -1f else 1f
            val savedThumbReach = if (isLeft) preparedArmJoints?.leftThumbReach ?: 1f
                else preparedArmJoints?.rightThumbReach ?: 1f
            val savedThumbTipX = if (isLeft) preparedArmJoints?.leftThumbTipX else preparedArmJoints?.rightThumbTipX
            val savedThumbTipY = if (isLeft) preparedArmJoints?.leftThumbTipY else preparedArmJoints?.rightThumbTipY
            canvas.drawLine(
                x + thumbDirection * 8f * scale, y - 1f * scale,
                x + thumbDirection * (savedThumbTipX?.takeIf { it != 0f } ?: ((17f - curl * 5f) * savedThumbReach)) * scale,
                y + (savedThumbTipY?.takeIf { it != 0f } ?: 5f) * scale, paint
            )
            paint.color = handColor
        }
        drawArticulatedHand(leftHandX, leftHandY, -1f, true)
        drawArticulatedHand(rightHandX, rightHandY, 1f, false)

        // Draw the key prop at the point of interaction so the action reads clearly,
        // rather than showing a generic pose with no visible object being used.
        val propPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (action) {
            15 -> { // cooking: pot and moving spoon
                propPaint.color = 0xFF626D76.toInt()
                canvas.drawRoundRect(RectF(cx - 76f * scale, hip + 8f * scale, cx + 76f * scale, hip + 66f * scale), 12f, 12f, propPaint)
                propPaint.color = 0xFFB7C5C9.toInt()
                canvas.drawRect(cx - 84f * scale, hip + 4f * scale, cx + 84f * scale, hip + 14f * scale, propPaint)
                propPaint.strokeWidth = 5f * scale
                canvas.drawLine(rightHandX, handY, cx + 24f * scale + wave * 10f, hip + 12f * scale, propPaint)
            }
            16, 66 -> { // gardening / sowing: visible plant and soil bed
                propPaint.color = 0xFF79553B.toInt()
                canvas.drawRoundRect(RectF(cx + 48f * scale, ground - 58f * scale, cx + 164f * scale, ground - 8f * scale), 12f, 12f, propPaint)
                propPaint.color = 0xFF4F9A58.toInt()
                canvas.drawLine(cx + 104f * scale, ground - 42f * scale, cx + 104f * scale, ground - 128f * scale, propPaint)
                canvas.drawOval(RectF(cx + 62f * scale, ground - 126f * scale, cx + 108f * scale, ground - 98f * scale), propPaint)
                canvas.drawOval(RectF(cx + 102f * scale, ground - 110f * scale, cx + 148f * scale, ground - 82f * scale), propPaint)
            }
            17, 37 -> { // ball play / kicking: ball visibly moves through the action
                propPaint.color = 0xFFF0F1E9.toInt()
                val ballX = cx + 116f * scale + wave * 42f * scale
                val ballY = ground - 42f * scale - abs(wave) * 22f * scale
                canvas.drawCircle(ballX, ballY, 27f * scale, propPaint)
                propPaint.color = 0xFF35414A.toInt()
                canvas.drawCircle(ballX, ballY, 10f * scale, propPaint)
            }
            19 -> { // painting: canvas in front of the reaching hand
                propPaint.color = 0xFF8C6649.toInt()
                canvas.drawRect(cx + 112f * scale, bodyTop - 8f * scale, cx + 124f * scale, ground, propPaint)
                canvas.drawRect(cx + 72f * scale, bodyTop + 22f * scale, cx + 164f * scale, bodyTop + 116f * scale, propPaint)
                propPaint.color = 0xFFFFE4B2.toInt()
                canvas.drawRect(cx + 80f * scale, bodyTop + 30f * scale, cx + 156f * scale, bodyTop + 108f * scale, propPaint)
                propPaint.color = 0xFF4C9B79.toInt()
                canvas.drawCircle(cx + 112f * scale + wave * 8f, bodyTop + 72f * scale, 18f * scale, propPaint)
            }
            20, 65 -> { // sweeping: broom follows the hand in a visible floor stroke
                propPaint.color = 0xFF9A7048.toInt()
                propPaint.strokeWidth = 8f * scale
                canvas.drawLine(rightHandX, handY, rightHandX + 30f * scale, ground - 24f * scale, propPaint)
                propPaint.color = 0xFFC49A5B.toInt()
                canvas.drawLine(rightHandX - 5f * scale, ground - 22f * scale, rightHandX + 68f * scale + wave * 18f, ground - 22f * scale, propPaint)
            }
            22 -> {
                val instrumentText = (scene.narration + " " + scene.visualPrompt + " " +
                    scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ")).lowercase()
                when {
                    listOf("piano", "keyboard", "कीबोर्ड", "पियानो").any(instrumentText::contains) -> {
                        propPaint.color = 0xFF49382F.toInt()
                        canvas.drawRoundRect(RectF(cx - 112f * scale, hip + 8f * scale, cx + 112f * scale, hip + 64f * scale), 7f, 7f, propPaint)
                        propPaint.color = 0xFFF4F0E7.toInt()
                        repeat(14) { key ->
                            val x = cx - 104f * scale + key * 15f * scale
                            val press = if (key % 2 == 0) abs(kotlin.math.sin(phase * 6.2f)) else abs(kotlin.math.sin(phase * 6.2f + 1.4f))
                            canvas.drawRect(x, hip + 13f * scale + press * 5f * scale, x + 13f * scale, hip + 59f * scale, propPaint)
                        }
                        propPaint.color = 0xFF25252A.toInt()
                        repeat(10) { key ->
                            if (key % 3 != 2) {
                                val x = cx - 96f * scale + key * 15f * scale
                                canvas.drawRoundRect(RectF(x, hip + 12f * scale, x + 8f * scale, hip + 40f * scale), 2f, 2f, propPaint)
                            }
                        }
                    }
                    listOf("tabla", "drum", "ढोलक", "तबला").any(instrumentText::contains) -> {
                        propPaint.color = 0xFF9B633B.toInt()
                        canvas.drawOval(RectF(cx - 100f * scale, hip + 12f * scale, cx - 8f * scale, hip + 72f * scale), propPaint)
                        canvas.drawOval(RectF(cx + 8f * scale, hip + 4f * scale, cx + 104f * scale, hip + 72f * scale), propPaint)
                        propPaint.color = 0xFFE8D9B8.toInt()
                        canvas.drawOval(RectF(cx - 91f * scale, hip + 17f * scale, cx - 17f * scale, hip + 49f * scale), propPaint)
                        canvas.drawOval(RectF(cx + 18f * scale, hip + 10f * scale, cx + 94f * scale, hip + 47f * scale), propPaint)
                        propPaint.color = 0xFF49352B.toInt()
                        canvas.drawCircle(cx - 54f * scale, hip + 33f * scale, 10f * scale, propPaint)
                        canvas.drawCircle(cx + 56f * scale, hip + 28f * scale, 10f * scale, propPaint)
                        propPaint.color = 0x88FFFFFF.toInt()
                        propPaint.strokeWidth = 3f * scale
                        canvas.drawCircle(cx - 54f * scale, hip + 33f * scale, 16f * scale + abs(kotlin.math.sin(phase * 7f)) * 5f * scale, propPaint)
                        canvas.drawCircle(cx + 56f * scale, hip + 28f * scale, 16f * scale + abs(kotlin.math.sin(phase * 7f + 1.8f)) * 5f * scale, propPaint)
                    }
                    listOf("flute", "बांसुरी", "बाँसुरी").any(instrumentText::contains) -> {
                        propPaint.color = 0xFFB88B4B.toInt()
                        propPaint.strokeWidth = 13f * scale
                        canvas.drawLine(cx - 92f * scale, bodyTop + 18f * scale, cx + 92f * scale, bodyTop + 18f * scale, propPaint)
                        propPaint.color = 0xFF342A20.toInt()
                        repeat(7) { hole ->
                            val x = cx - 66f * scale + hole * 22f * scale
                            val covered = abs(kotlin.math.sin(phase * 5f + hole * 0.7f)) > 0.48f
                            if (!covered) canvas.drawCircle(x, bodyTop + 18f * scale, 3.2f * scale, propPaint)
                        }
                    }
                    else -> {
                        propPaint.color = 0xFFB87843.toInt()
                        canvas.drawOval(RectF(cx - 58f * scale, hip - 10f * scale, cx + 28f * scale, hip + 84f * scale), propPaint)
                        propPaint.color = 0xFF70452F.toInt()
                        canvas.drawRoundRect(RectF(cx - 4f * scale, hip - 42f * scale, cx + 102f * scale, hip - 18f * scale), 8f, 8f, propPaint)
                        propPaint.color = 0xFFFFD9A2.toInt()
                        canvas.drawCircle(cx - 16f * scale, hip + 34f * scale, 12f * scale, propPaint)
                        propPaint.color = 0xFFEAD7B5.toInt()
                        propPaint.strokeWidth = 1.4f * scale
                        repeat(6) { string ->
                            val sx = cx - 18f * scale + string * 2.2f * scale
                            canvas.drawLine(sx, hip - 4f * scale, cx + 96f * scale, hip - 30f * scale + string * 1.7f * scale, propPaint)
                        }
                        val strum = kotlin.math.sin(phase * 5.5f) * 13f * scale
                        propPaint.color = 0xAAFFF0C8.toInt()
                        propPaint.strokeWidth = 3f * scale
                        canvas.drawLine(cx - 31f * scale + strum, hip + 12f * scale, cx - 5f * scale + strum, hip + 54f * scale, propPaint)
                    }
                }
            }
            23 -> { // photography: camera is held at eye level
                propPaint.color = 0xFF343A43.toInt()
                canvas.drawRoundRect(RectF(cx - 48f * scale, bodyTop - 4f * scale, cx + 48f * scale, bodyTop + 54f * scale), 10f, 10f, propPaint)
                propPaint.color = 0xFF8BC6D2.toInt()
                canvas.drawCircle(cx, bodyTop + 25f * scale, 18f * scale, propPaint)
            }
            25 -> { // eating/drinking: cup raised toward the mouth
                propPaint.color = 0xFFE7E5D9.toInt()
                canvas.drawRoundRect(RectF(rightHandX - 14f * scale, handY - 24f * scale, rightHandX + 16f * scale, handY + 18f * scale), 5f, 5f, propPaint)
                propPaint.color = 0xFFB87948.toInt()
                canvas.drawRect(rightHandX - 10f * scale, handY - 5f * scale, rightHandX + 12f * scale, handY + 12f * scale, propPaint)
            }
            26 -> { // use the storyboard prop when present; otherwise draw a box fallback
                if (scene.objectDescriptions.isEmpty()) {
                    propPaint.color = 0xFFB98755.toInt()
                    canvas.drawRect(cx - 54f * scale, hip - 20f * scale, cx + 54f * scale, hip + 76f * scale, propPaint)
                    propPaint.color = 0xFFD8B27C.toInt()
                    canvas.drawLine(cx, hip - 20f * scale, cx, hip + 76f * scale, propPaint)
                }
            }
            48 -> { // typing: keyboard beneath the hands
                propPaint.color = 0xFF343A43.toInt()
                canvas.drawRoundRect(RectF(cx - 88f * scale, hip + 28f * scale, cx + 88f * scale, hip + 62f * scale), 6f, 6f, propPaint)
                propPaint.color = 0xFFE7E9E7.toInt()
                for (key in 0..9) canvas.drawRect(cx - 78f * scale + key * 16f * scale, hip + 34f * scale, cx - 66f * scale + key * 16f * scale, hip + 43f * scale, propPaint)
            }
            49, 50, 51, 52 -> { // chopping, hammering, sawing, digging: show the tool/work surface
                propPaint.color = 0xFF8B6243.toInt()
                canvas.drawRoundRect(RectF(cx + 52f * scale, ground - 68f * scale, cx + 174f * scale, ground - 12f * scale), 8f, 8f, propPaint)
                propPaint.color = 0xFFB9C2C4.toInt()
                propPaint.strokeWidth = 9f * scale
                canvas.drawLine(rightHandX, handY, cx + 118f * scale + wave * 12f, ground - 88f * scale, propPaint)
            }
            67 -> { // fishing: rod, line and water catch point
                propPaint.color = 0xFF8A6445.toInt()
                propPaint.strokeWidth = 7f * scale
                canvas.drawLine(rightHandX, handY, cx + 176f * scale, ground - 210f * scale, propPaint)
                propPaint.strokeWidth = 2f * scale
                canvas.drawLine(cx + 176f * scale, ground - 210f * scale, cx + 188f * scale, ground - 12f * scale, propPaint)
            }
        }

        // Finger curl follows the grasp/release phases: close on pickup, stay
        // wrapped while carrying, then open only after the object is set down.
        if (action in setOf(26, 70, 71, 72)) {
            fun smoothGrip(value: Float): Float {
                val v = value.coerceIn(0f, 1f)
                return v * v * (3f - 2f * v)
            }
            val grip = when (action) {
                70 -> smoothGrip((t - 0.18f) / 0.20f)
                71 -> 1f - smoothGrip((t - 0.86f) / 0.12f)
                else -> 1f
            }
            propPaint.color = palette[1]
            propPaint.strokeWidth = 4.2f * scale
            propPaint.strokeCap = Paint.Cap.ROUND
            val curl = 7f * scale * grip
            for (finger in 0..2) {
                val offsetY = (finger - 1) * 6f * scale
                canvas.drawLine(cx - 34f * scale, leftHandY + offsetY,
                    cx - (25f - curl) * scale, leftHandY + offsetY + 2f * scale, propPaint)
                canvas.drawLine(cx + 34f * scale, rightHandY + offsetY,
                    cx + (25f - curl) * scale, rightHandY + offsetY + 2f * scale, propPaint)
            }
            // Thumbs oppose the fingers to visibly pinch the two side edges.
            canvas.drawLine(cx - 34f * scale, leftHandY - 5f * scale,
                cx - (25f - curl) * scale, leftHandY + 5f * scale, propPaint)
            canvas.drawLine(cx + 34f * scale, rightHandY - 5f * scale,
                cx + (25f - curl) * scale, rightHandY + 5f * scale, propPaint)
        }

        val headTilt = when (action) { in 27..74 -> wave * 3.5f;
            4, 5 -> -5f + wave * 2f
            6, 10, 12 -> wave * 4f
            7, 9, 11 -> 3f * wave
            else -> wave * 1.8f
        }
        canvas.save()
        canvas.rotate(headTilt, faceX, headY)
        // Apply the exact head-part dimensions prepared and saved before rendering.
        canvas.scale(
            savedAppearance.headWidthScale.coerceIn(0.88f, 1.12f),
            savedAppearance.headHeightScale.coerceIn(0.90f, 1.12f),
            faceX, headY
        )
        paint.color = palette[1]
        canvas.drawCircle(faceX, headY, 34f * scale, paint)
        paint.color = palette[2]
        canvas.drawArc(RectF(faceX - 37f * scale, headY - 39f * scale,
            faceX + 37f * scale, headY + 19f * scale), 180f, 180f, true, paint)

        // Random preset signatures: varied hair, glasses, facial hair, headwear and clothing.
        val archetypeIndex = preparedCharacterDesign?.hairStyle
            ?: ((scene.characterSeed and Int.MAX_VALUE) % characterArchetypes.size)
        paint.color = palette[2]
        when (archetypeIndex % 6) {
            0 -> canvas.drawOval(RectF(faceX - 43f * scale, headY - 48f * scale, faceX - 20f * scale, headY + 20f * scale), paint)
            1 -> canvas.drawOval(RectF(faceX + 20f * scale, headY - 48f * scale, faceX + 43f * scale, headY + 20f * scale), paint)
            2 -> { canvas.drawCircle(faceX - 25f * scale, headY - 25f * scale, 12f * scale, paint); canvas.drawCircle(faceX + 25f * scale, headY - 25f * scale, 12f * scale, paint) }
            3 -> canvas.drawRoundRect(RectF(faceX - 40f * scale, headY - 49f * scale, faceX + 40f * scale, headY - 25f * scale), 14f, 14f, paint)
            4 -> { canvas.drawOval(RectF(faceX - 42f * scale, headY - 47f * scale, faceX + 42f * scale, headY - 24f * scale), paint); canvas.drawCircle(faceX, headY - 43f * scale, 12f * scale, paint) }
            else -> canvas.drawArc(RectF(faceX - 43f * scale, headY - 52f * scale, faceX + 43f * scale, headY + 8f * scale), 180f, 180f, true, paint)
        }
        if (archetypeIndex % 5 == 1 || archetypeIndex % 5 == 3) {
            paint.color = 0xFF242A32.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2.5f * scale
            canvas.drawCircle(faceX - 12f * scale, headY + 2f * scale, 8f * scale, paint)
            canvas.drawCircle(faceX + 12f * scale, headY + 2f * scale, 8f * scale, paint)
            canvas.drawLine(faceX - 4f * scale, headY + 2f * scale, faceX + 4f * scale, headY + 2f * scale, paint)
            paint.style = Paint.Style.FILL
        }
        if (archetypeIndex % 4 == 2) {
            paint.color = palette[2]
            canvas.drawArc(RectF(faceX - 15f * scale, headY + 13f * scale, faceX + 15f * scale, headY + 34f * scale), 0f, 180f, true, paint)
        }
        paint.color = palette[1]
        if (archetypeIndex % 3 == 0) canvas.drawCircle(faceX + 30f * scale, headY + 23f * scale, 5f * scale, paint)
        paint.color = palette[4]
        if (archetypeIndex % 4 == 1) canvas.drawLine(cx - 24f * scale, bodyTop + 65f * scale, cx + 24f * scale, bodyTop + 65f * scale, paint)
        else if (archetypeIndex % 4 == 3) canvas.drawCircle(cx, bodyTop + 86f * scale, 7f * scale, paint)

        // Periodic natural blink; emotion changes the brows and mouth.
        val blinkPhase = (t * 2.35f + (scene.id % 7) * 0.13f) % 1f
        val blinking = blinkPhase in 0.91f..0.97f
        paint.color = 0xFF2A211E.toInt()
        paint.strokeWidth = 3f * scale
        paint.strokeCap = Paint.Cap.ROUND
        if (blinking) {
            canvas.drawLine(faceX - 17f * scale, headY + 3f * scale, faceX - 7f * scale, headY + 3f * scale, paint)
            canvas.drawLine(faceX + 7f * scale, headY + 3f * scale, faceX + 17f * scale, headY + 3f * scale, paint)
        } else {
            canvas.drawCircle(faceX - 12f * scale, headY + 2f * scale, 3.8f * scale, paint)
            canvas.drawCircle(faceX + 12f * scale, headY + 2f * scale, 3.8f * scale, paint)
        }
        paint.color = 0xFF4D302A.toInt()
        paint.strokeWidth = 2.7f * scale
        when (action) {
            4, 5 -> {
                canvas.drawLine(faceX - 18f * scale, headY - 9f * scale, faceX - 7f * scale, headY - 12f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 12f * scale, faceX + 18f * scale, headY - 9f * scale, paint)
            }
            6, 10 -> {
                canvas.drawLine(faceX - 18f * scale, headY - 12f * scale, faceX - 7f * scale, headY - 9f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 9f * scale, faceX + 18f * scale, headY - 12f * scale, paint)
            }
            else -> {
                canvas.drawLine(faceX - 18f * scale, headY - 10f * scale, faceX - 7f * scale, headY - 10f * scale, paint)
                canvas.drawLine(faceX + 7f * scale, headY - 10f * scale, faceX + 18f * scale, headY - 10f * scale, paint)
            }
        }
        paint.color = 0xFF704B3B.toInt()
        paint.strokeWidth = 2.5f * scale
        if (action == 5) {
            canvas.drawArc(RectF(faceX - 7f * scale, headY + 15f * scale, faceX + 7f * scale, headY + 28f * scale), 180f, 180f, false, paint)
        } else if (action == 6 || action == 10) {
            canvas.drawArc(RectF(faceX - 12f * scale, headY + 8f * scale, faceX + 12f * scale, headY + 26f * scale), 5f, 170f, false, paint)
        } else {
            canvas.drawLine(faceX - 6f * scale, headY + 20f * scale, faceX + 6f * scale, headY + 20f * scale, paint)
        }
        canvas.restore()
        if (action == 5) {
            paint.color = 0xFF75CDEB.toInt()
            canvas.drawCircle(cx + 23f * scale, headY + 12f * scale + abs(fastWave) * 7f, 4f * scale, paint)
        } else if (action == 6) {
            paint.color = 0xFF59372F.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f * scale
            canvas.drawArc(RectF(cx - 12f * scale, headY + 8f * scale, cx + 12f * scale, headY + 25f * scale), 5f, 170f, false, paint)
            paint.style = Paint.Style.FILL
        }
        canvas.restore()
        canvas.restore()
    }

    /**
     * Adds independently moving foreground detail to create a lightweight 2.5D
     * depth cue without retaining extra bitmaps or loading external assets.
     */

    private fun drawStickFigure(c: Canvas, cx: Float, ground: Float, scale: Float, t: Float, action: Int, p: Paint) {
        // A compact, connected two-bone rig: every limb is drawn joint-to-joint.
        // Keep the silhouette deliberately thin so overlapping segments cannot
        // turn into the old radial/fan-shaped black mass.
        val phase = t.coerceIn(0f, 1f) * (Math.PI * 2.0).toFloat() * 2.2f
        val wave = kotlin.math.sin(phase)
        val walking = action == 1 || action == 2 || action == 53 || action == 55 ||
            action == 58 || action == 59 || action == 64
        val climbing = action == 28 || action == 61
        val headY = ground - 246f * scale
        val neckY = ground - 211f * scale
        val shoulderY = ground - 184f * scale
        val hipY = ground - 91f * scale
        val torsoLean = if (walking) 3f * scale else if (climbing) 7f * scale else 0f
        val shoulderCenterX = cx + torsoLean
        val hipCenterX = cx
        val stride = if (walking) wave * 25f * scale else 0f
        val liftLeft = if (walking) maxOf(0f, wave) * 13f * scale else 0f
        val liftRight = if (walking) maxOf(0f, -wave) * 13f * scale else 0f
        val leftHip = (hipCenterX - 12f * scale) to hipY
        val rightHip = (hipCenterX + 12f * scale) to hipY
        val leftKnee = (cx - 30f * scale + stride * .42f) to (ground - 49f * scale - liftLeft * .30f)
        val rightKnee = (cx + 30f * scale - stride * .42f) to (ground - 49f * scale - liftRight * .30f)
        val leftAnkle = (cx - 22f * scale + stride) to (ground - 7f * scale - liftLeft)
        val rightAnkle = (cx + 22f * scale - stride) to (ground - 7f * scale - liftRight)
        val leftShoulder = (shoulderCenterX - 17f * scale) to shoulderY
        val rightShoulder = (shoulderCenterX + 17f * scale) to shoulderY
        val leftElbow: Pair<Float, Float>
        val rightElbow: Pair<Float, Float>
        val leftWrist: Pair<Float, Float>
        val rightWrist: Pair<Float, Float>
        if (climbing) {
            val reach = abs(wave) * 42f * scale
            leftElbow = (cx - 48f * scale) to (shoulderY - 34f * scale - reach * .35f)
            rightElbow = (cx + 48f * scale) to (shoulderY - 34f * scale - (42f * scale - reach * .35f))
            leftWrist = (cx - 58f * scale) to (shoulderY - 76f * scale - reach)
            rightWrist = (cx + 58f * scale) to (shoulderY - 76f * scale - (42f * scale - reach))
        } else {
            val armSwing = if (walking) -stride * .68f else wave * 5f * scale
            leftElbow = (cx - 37f * scale + armSwing * .45f) to (shoulderY + 43f * scale)
            rightElbow = (cx + 37f * scale - armSwing * .45f) to (shoulderY + 43f * scale)
            leftWrist = (cx - 48f * scale + armSwing) to (shoulderY + 91f * scale + if (action == 6) -18f * scale else 0f)
            rightWrist = (cx + 48f * scale - armSwing) to (shoulderY + 91f * scale + if (action == 6) -18f * scale else 0f)
        }
        val oldColor = p.color
        val oldStyle = p.style
        val oldWidth = p.strokeWidth
        val oldCap = p.strokeCap
        p.color = 0xFF202020.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 7f * scale
        p.strokeCap = Paint.Cap.ROUND

        // Neck and spine form one continuous central chain.
        c.drawLine(cx, headY + 25f * scale, cx, neckY, p)
        c.drawLine(cx, neckY, shoulderCenterX, shoulderY, p)
        c.drawLine(shoulderCenterX, shoulderY, hipCenterX, hipY, p)

        // Each arm is a connected shoulder -> elbow -> wrist chain.
        c.drawLine(leftShoulder.first, leftShoulder.second, leftElbow.first, leftElbow.second, p)
        c.drawLine(leftElbow.first, leftElbow.second, leftWrist.first, leftWrist.second, p)
        c.drawLine(rightShoulder.first, rightShoulder.second, rightElbow.first, rightElbow.second, p)
        c.drawLine(rightElbow.first, rightElbow.second, rightWrist.first, rightWrist.second, p)

        // Each leg is a connected hip -> knee -> ankle chain with short feet.
        c.drawLine(leftHip.first, leftHip.second, leftKnee.first, leftKnee.second, p)
        c.drawLine(leftKnee.first, leftKnee.second, leftAnkle.first, leftAnkle.second, p)
        c.drawLine(rightHip.first, rightHip.second, rightKnee.first, rightKnee.second, p)
        c.drawLine(rightKnee.first, rightKnee.second, rightAnkle.first, rightAnkle.second, p)
        c.drawLine(leftAnkle.first, leftAnkle.second, leftAnkle.first - 13f * scale, ground - 2f * scale, p)
        c.drawLine(rightAnkle.first, rightAnkle.second, rightAnkle.first + 13f * scale, ground - 2f * scale, p)

        // Round joint nodes hide tiny raster gaps without making limbs bulky.
        p.style = Paint.Style.FILL
        val jointRadius = 4.2f * scale
        listOf(leftShoulder, rightShoulder, leftElbow, rightElbow, leftHip, rightHip,
            leftKnee, rightKnee, leftAnkle, rightAnkle).forEach { c.drawCircle(it.first, it.second, jointRadius, p) }
        p.style = Paint.Style.STROKE
        p.strokeWidth = 5.5f * scale
        c.drawCircle(cx, headY, 25f * scale, p)

        p.color = oldColor
        p.style = oldStyle
        p.strokeWidth = oldWidth
        p.strokeCap = oldCap
    }

    private fun applyStyleTreatment(c: Canvas, w: Int, h: Int, style: IllustrationStyle) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            IllustrationStyle.STICK_FIGURE -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55202020
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.COMIC -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33501818
                for (y in 30..h step 34) for (x in 30..w step 34) c.drawCircle(x.toFloat(), y.toFloat(), 2.2f, p)
                p.color = 0xFF202020.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 9f
                c.drawRect(5f, 5f, w - 5f, h - 5f, p)
            }
            IllustrationStyle.PAPER_CUTOUT -> {
                p.color = 0x22F7DDAA
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x44FFFFFF
                for (y in 0..h step 90) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 3f, p)
            }
            IllustrationStyle.PIXEL_ART -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x22404040
                for (y in 0..h step 24) for (x in 0..w step 24) c.drawRect(x.toFloat(), y.toFloat(), x + 1.5f, y + 1.5f, p)
            }
            IllustrationStyle.SKETCH -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33402020
                p.strokeWidth = 2f
                for (i in -h..w step 48) c.drawLine(i.toFloat(), 0f, i + h.toFloat(), h.toFloat(), p)
                p.color = 0xFF252525.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(8f, 8f, w - 8f, h - 8f, p)
            }
            IllustrationStyle.FLAT_VECTOR -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            IllustrationStyle.STORYBOOK -> {
                p.color = 0x18FFE6B5
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33FFF8E8
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 28f, 28f, p)
            }
            IllustrationStyle.WATERCOLOR -> {
                p.color = 0x22FFF5E8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val colors = intArrayOf(0x22E7A7A0, 0x225E9EC4, 0x22E9D28A, 0x2268A98B)
                for (i in 0 until 34) {
                    p.color = colors[i % colors.size]
                    val x = ((i * 137) % w).toFloat()
                    val y = ((i * 251) % h).toFloat()
                    val radius = 28f + (i % 5) * 13f
                    c.drawCircle(x, y, radius, p)
                }
            }
            IllustrationStyle.CLAY_3D -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33805A48
                for (i in 0..9) c.drawOval(RectF(45f + i * 65f, 1080f + (i % 3) * 24f, 110f + i * 65f, 1098f + (i % 3) * 24f), p)
                p.color = 0x44FFFFFF
                c.drawRoundRect(RectF(24f, 24f, w - 24f, h - 24f), 42f, 42f, p)
            }
            IllustrationStyle.NEON -> {
                p.color = 0xDD080D25.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0xFF28E8F0.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3f
                for (x in 0..w step 60) c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), p)
                for (y in 0..h step 60) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p)
                p.color = 0x88FF4FD8.toInt()
                p.strokeWidth = 7f
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 24f, 24f, p)
            }
            IllustrationStyle.CHALKBOARD -> {
                p.color = 0xCC142D29.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55FFFFFF
                p.strokeWidth = 2f
                for (i in 0..110) {
                    val x = ((i * 71) % w).toFloat()
                    val y = ((i * 113) % h).toFloat()
                    c.drawLine(x, y, x + 18f, y + 2f, p)
                }
                p.color = 0xAAE8E3C8.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.ANIME -> {
                p.color = 0x18F8D8FF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33FFFFFF
                p.strokeWidth = 7f
                for (i in 0..13) {
                    val x = w * 0.5f + (i - 6) * 82f
                    c.drawLine(w * 0.5f, h * 0.42f, x, if (i % 2 == 0) 0f else h.toFloat(), p)
                }
                p.color = 0xFF29233A.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRect(6f, 6f, w - 6f, h - 6f, p)
            }
            IllustrationStyle.BLUEPRINT -> {
                p.color = 0xEE123B69.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x557FE8FF
                p.strokeWidth = 2f
                for (x in 0..w step 40) c.drawLine(x.toFloat(), 0f, x.toFloat(), h.toFloat(), p)
                for (y in 0..h step 40) c.drawLine(0f, y.toFloat(), w.toFloat(), y.toFloat(), p)
                p.color = 0xAAE6F8FF.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 4f
                c.drawRect(18f, 18f, w - 18f, h - 18f, p)
            }
            IllustrationStyle.STAINED_GLASS -> {
                p.color = 0x22505070
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val glass = intArrayOf(0x3355C7D9, 0x33E8A65A, 0x338D72C5, 0x336DBB83)
                for (i in 0..17) {
                    val x = (i % 3) * 240f
                    val y = (i / 3) * 214f
                    val path = Path().apply { moveTo(x, y); lineTo(x + 240f, y + 35f); lineTo(x + 155f, y + 214f); lineTo(x + 22f, y + 185f); close() }
                    p.color = glass[i % glass.size]
                    c.drawPath(path, p)
                    p.color = 0xAA18202C.toInt()
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 5f
                    c.drawPath(path, p)
                    p.style = Paint.Style.FILL
                }
            }
            IllustrationStyle.VINTAGE_POSTER -> {
                p.color = 0x44D9A86C
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x667C3F2B
                p.style = Paint.Style.STROKE
                p.strokeWidth = 12f
                c.drawRect(22f, 22f, w - 22f, h - 22f, p)
                p.color = 0x33F7E3B4
                for (y in 40..h step 18) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 1f, p)
            }
            IllustrationStyle.LOW_POLY -> {
                val shades = intArrayOf(0x2258A6A0, 0x22E2A66F, 0x225D729D, 0x22D5C58A)
                for (i in 0..25) {
                    val x = ((i * 149) % w).toFloat()
                    val y = ((i * 233) % h).toFloat()
                    val path = Path().apply { moveTo(x, y); lineTo(x + 110f, y + 35f); lineTo(x + 38f, y + 145f); close() }
                    p.color = shades[i % shades.size]
                    c.drawPath(path, p)
                }
            }
            IllustrationStyle.MOSAIC -> {
                p.color = 0x18FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val tiles = intArrayOf(0x2259B6B0, 0x22E6A36B, 0x226A78B8, 0x22E5D17C)
                for (y in 0 until h step 72) for (x in 0 until w step 72) {
                    p.color = tiles[((x / 72 + y / 72) % tiles.size)]
                    c.drawRect(x + 3f, y + 3f, x + 68f, y + 68f, p)
                }
            }
            IllustrationStyle.INK_WASH -> {
                p.color = 0x22F2F0E8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x33404448
                for (i in 0..28) {
                    val x = ((i * 97) % w).toFloat()
                    val y = ((i * 173) % h).toFloat()
                    c.drawOval(RectF(x - 35f, y - 75f, x + 35f, y + 75f), p)
                }
            }
            IllustrationStyle.POP_ART -> {
                p.color = 0x22FFF000
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55303030
                for (y in 24..h step 28) for (x in 24..w step 28) c.drawCircle(x.toFloat(), y.toFloat(), 3.2f, p)
                p.color = 0xFF202020.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 12f
                c.drawRect(8f, 8f, w - 8f, h - 8f, p)
            }
            IllustrationStyle.UKIYO_E -> {
                p.color = 0x22E5D3B2
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55734B3A
                p.strokeWidth = 5f
                for (i in 0..8) {
                    val y = 680f + i * 48f
                    c.drawArc(RectF(-90f, y - 65f, w + 90f, y + 65f), 190f, 160f, false, p)
                }
                p.color = 0x557A9AA5
                for (i in 0..5) c.drawCircle(90f + i * 110f, 240f + (i % 2) * 65f, 42f, p)
            }
            IllustrationStyle.ORIGAMI -> {
                val folds = intArrayOf(0x22E9A66A, 0x225D9CB5, 0x227EAD83, 0x22B68ABF)
                for (i in 0..15) {
                    val x = ((i * 151) % w).toFloat()
                    val y = ((i * 227) % h).toFloat()
                    val path = Path().apply { moveTo(x, y); lineTo(x + 125f, y + 18f); lineTo(x + 62f, y + 142f); close() }
                    p.color = folds[i % folds.size]
                    c.drawPath(path, p)
                    p.color = 0x44FFFFFF
                    c.drawLine(x, y, x + 62f, y + 142f, p)
                }
            }
            IllustrationStyle.LINOCUT -> {
                p.color = 0x22F5E7CC
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x44613B32
                p.strokeWidth = 3f
                for (i in -h..w step 22) c.drawLine(i.toFloat(), 0f, i + h.toFloat(), h.toFloat(), p)
                p.color = 0xFF3B302B.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 8f
                c.drawRect(12f, 12f, w - 12f, h - 12f, p)
            }
            IllustrationStyle.PASTEL -> {
                p.color = 0x22F5C7D8
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                val pastel = intArrayOf(0x22F7B8C8, 0x22B9DCE8, 0x22F6E2A6, 0x22C8B8E8)
                for (i in 0..24) {
                    p.color = pastel[i % pastel.size]
                    val x = ((i * 113) % w).toFloat()
                    val y = ((i * 197) % h).toFloat()
                    c.drawCircle(x, y, 34f + (i % 4) * 13f, p)
                }
            }
            IllustrationStyle.NEWSPAPER -> {
                p.color = 0x22E8E1D0
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55413B34
                for (y in 90..h step 34) {
                    c.drawRect(38f, y.toFloat(), w - 38f, y + 2f, p)
                    c.drawRect(38f, y + 8f, w * 0.72f, y + 10f, p)
                }
                p.color = 0xAA292929.toInt()
                p.style = Paint.Style.STROKE
                p.strokeWidth = 6f
                c.drawRect(20f, 20f, w - 20f, h - 20f, p)
            }
            IllustrationStyle.SYNTHWAVE -> {
                p.color = 0xEE17102F.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x88FF65D4.toInt()
                c.drawCircle(w * 0.5f, h * 0.34f, 150f, p)
                p.color = 0xAA1B163C.toInt()
                for (y in 780..h step 26) c.drawRect(0f, y.toFloat(), w.toFloat(), y + 5f, p)
                p.color = 0xFF42E8E0.toInt()
                p.strokeWidth = 3f
                for (x in 0..w step 48) c.drawLine(x.toFloat(), 760f, w * 0.5f, h.toFloat(), p)
            }
            IllustrationStyle.SILHOUETTE -> {
                p.color = 0x440D1628
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x66FFE3A0
                c.drawCircle(w * 0.76f, h * 0.22f, 112f, p)
                p.color = 0xAA101827.toInt()
                c.drawRect(0f, h * 0.84f, w.toFloat(), h.toFloat(), p)
            }
            IllustrationStyle.LINE_ART -> {
                p.color = 0x22FFFFFF
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x55402F2A
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2f
                for (i in 0..14) {
                    val x = 25f + i * 48f
                    c.drawArc(RectF(x, 180f + (i % 3) * 40f, x + 170f, 370f + (i % 3) * 40f), 190f, 150f, false, p)
                    c.drawLine(x, 600f, x + 110f, 900f, p)
                }
            }
            IllustrationStyle.GEOMETRIC -> {
                val shapes = intArrayOf(0x22E26C5A, 0x22569FC2, 0x22E4C65B, 0x2273A77D)
                for (i in 0..27) {
                    p.color = shapes[i % shapes.size]
                    val x = ((i * 89) % w).toFloat()
                    val y = ((i * 167) % h).toFloat()
                    when (i % 3) {
                        0 -> c.drawCircle(x, y, 38f + (i % 4) * 9f, p)
                        1 -> c.drawRect(x, y, x + 82f, y + 82f, p)
                        else -> {
                            val path = Path().apply { moveTo(x, y); lineTo(x + 80f, y + 30f); lineTo(x + 24f, y + 105f); close() }
                            c.drawPath(path, p)
                        }
                    }
                }
            }
            IllustrationStyle.EMBROIDERY -> {
                p.color = 0x22E9D9B7
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x556B473E
                p.strokeWidth = 4f
                p.strokeCap = Paint.Cap.ROUND
                for (y in 30..h step 38) for (x in 30..w step 38) {
                    c.drawLine(x.toFloat(), y.toFloat(), x + 13f, y + 13f, p)
                    c.drawLine(x + 13f, y.toFloat(), x.toFloat(), y + 13f, p)
                }
                p.color = 0x668A5A7B
                p.style = Paint.Style.STROKE
                p.strokeWidth = 5f
                c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 20f, 20f, p)
            }
            IllustrationStyle.CRAYON -> {
                p.color = 0x22FFF2D6
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = 0x446B4435
                p.strokeWidth = 2f
                for (i in 0..260) {
                    val x = ((i * 53) % w).toFloat()
                    val y = ((i * 97) % h).toFloat()
                    c.drawLine(x, y, x + 9f, y + 3f, p)
                }
            }
            else -> drawAdditionalStyleTreatment(c, w, h, style, p)
        }
        p.style = Paint.Style.FILL
    }

    /** 70 extra offline looks. Each preset gets its own palette, motif and density. */
    private fun drawAdditionalStyleTreatment(c: Canvas, w: Int, h: Int, style: IllustrationStyle, p: Paint) {
        val index = style.ordinal - 30
        if (index !in 0 until 70) return
        val palettes = arrayOf(
            intArrayOf(0x443B2A20, 0x44D6A85F, 0x447A3E2D, 0x44E8D8B8),
            intArrayOf(0x44304F65, 0x447FB6B2, 0x44E9B66B, 0x446A527A),
            intArrayOf(0x44E85D75, 0x4453C7B8, 0x44F1C75B, 0x444B4B86),
            intArrayOf(0x443C5875, 0x44A6C7D8, 0x44E7E3D5, 0x447B8EAA),
            intArrayOf(0x444B3430, 0x44B66C55, 0x44D9B58C, 0x445B6651),
            intArrayOf(0x443A294F, 0x44A45CA8, 0x44E68BC2, 0x4457B9C8),
            intArrayOf(0x444A5A38, 0x4485A65B, 0x44D6C47A, 0x443F806E)
        )
        val palette = palettes[index % palettes.size]
        val mode = index % 10
        p.style = Paint.Style.FILL
        p.color = palette[0]
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        when (mode) {
            0 -> { // layered ornamental arches
                for (i in 0..8) { p.color = palette[i % 4]; p.style = Paint.Style.STROKE; p.strokeWidth = 5f + i % 3
                    c.drawArc(RectF(-100f + i * 9f, 170f + i * 45f, w + 100f - i * 9f, 650f + i * 45f), 180f, 180f, false, p) }
            }
            1 -> { // woven diagonal hatch
                p.color = palette[1]; p.strokeWidth = 3f
                for (v in -h..w step (14 + index % 9)) c.drawLine(v.toFloat(), 0f, v + h.toFloat(), h.toFloat(), p)
                p.color = palette[2]; for (v in -h..w step (28 + index % 7)) c.drawLine(v.toFloat(), h.toFloat(), v + h.toFloat(), 0f, p)
            }
            2 -> { // radial rosette geometry
                val cx = w * (0.42f + (index % 4) * 0.05f); val cy = h * 0.42f
                for (i in 0..35) { p.color = palette[i % 4]; val a = i * Math.PI / 18.0; val radius = 90f + (i % 5) * 24f
                    c.drawCircle(cx + kotlin.math.cos(a).toFloat() * radius, cy + kotlin.math.sin(a).toFloat() * radius, 12f + index % 9, p) }
            }
            3 -> { // grain and stipple
                p.color = palette[1]
                for (i in 0..520) { val x = ((i * (37 + index)) % w).toFloat(); val y = ((i * (71 + index * 2)) % h).toFloat(); c.drawCircle(x, y, 1.5f + (i % 4), p) }
            }
            4 -> { // broad flowing contour bands
                p.color = palette[2]; p.style = Paint.Style.STROKE; p.strokeWidth = 9f
                for (i in 0..11) { val y = 420f + i * 58f; val path = Path().apply { moveTo(-40f, y); cubicTo(w * 0.25f, y - 90f, w * 0.65f, y + 95f, w + 40f, y - 10f) }; c.drawPath(path, p) }
            }
            5 -> { // mosaic diamonds
                for (y in -40..h step 82) for (x in -40..w step 82) { p.color = palette[((x / 82 + y / 82).absoluteValue) % 4]
                    val path = Path().apply { moveTo(x + 41f, y.toFloat()); lineTo(x + 82f, y + 41f); lineTo(x + 41f, y + 82f); lineTo(x.toFloat(), y + 41f); close() }; c.drawPath(path, p) }
            }
            6 -> { // nested geometric frames
                p.style = Paint.Style.STROKE
                for (i in 0..13) { p.color = palette[i % 4]; p.strokeWidth = 3f + i % 4
                    c.drawRoundRect(RectF(18f + i * 12f, 18f + i * 18f, w - 18f - i * 12f, h - 18f - i * 18f), 20f + i * 3f, 20f + i * 3f, p) }
            }
            7 -> { // halftone sunburst
                p.color = palette[1]; c.drawCircle(w * 0.5f, h * 0.34f, 145f + (index % 5) * 12f, p)
                p.color = palette[3]; for (i in 0..31) { val a = i * Math.PI / 16.0; c.drawLine(w * 0.5f, h * 0.34f, w * 0.5f + kotlin.math.cos(a).toFloat() * w, h * 0.34f + kotlin.math.sin(a).toFloat() * h, p) }
            }
            8 -> { // paper fiber / brush marks
                p.color = palette[2]; p.strokeWidth = 2f + index % 5
                for (i in 0..240) { val x = ((i * 43) % w).toFloat(); val y = ((i * 89) % h).toFloat(); c.drawLine(x, y, x + 18f + index % 15, y + 3f + i % 7, p) }
            }
            else -> { // layered translucent circles
                for (i in 0..46) { p.color = palette[i % 4]; val x = ((i * 97) % w).toFloat(); val y = ((i * 157) % h).toFloat(); c.drawCircle(x, y, 24f + (i % 6) * 12f, p) }
            }
        }
        p.style = Paint.Style.FILL
    }

    /** A restrained screen-space foreground layer; edge framing adds a true near plane. */
    private fun drawNearCameraDepth(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf("forest", "garden", "farm", "tree", "field", "jungle", "जंगल", "बगीचा", "खेत", "पेड़").any(prompt::contains)
        val indoor = listOf("room", "house", "home", "office", "classroom", "kitchen", "कमरा", "घर", "रसोई", "कक्षा").any(prompt::contains)
        val water = listOf("river", "lake", "sea", "ocean", "beach", "नदी", "झील", "समुद्र", "तालाब").any(prompt::contains)
        val sway = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        if (nature) {
            paint.color = 0x99304F35.toInt()
            val left = Path().apply {
                moveTo(0f, height.toFloat()); lineTo(0f, height * .88f)
                quadTo(width * .06f, height * .91f + sway * 8f, width * .13f, height.toFloat()); close()
            }
            canvas.drawPath(left, paint)
            val right = Path().apply {
                moveTo(width.toFloat(), height.toFloat()); lineTo(width.toFloat(), height * .90f)
                quadTo(width * .94f, height * .92f - sway * 7f, width * .86f, height.toFloat()); close()
            }
            canvas.drawPath(right, paint)
            paint.color = 0xAA54734A.toInt()
            repeat(14) { i ->
                val x = if (i % 2 == 0) 8f + i * 4f else width - 10f - i * 4f
                val baseY = height * (.96f + (i % 3) * .008f)
                canvas.drawLine(x, baseY, x + sway * 5f, baseY - 22f - (i % 4) * 7f, paint.apply { strokeWidth = 3f })
            }
        } else if (indoor) {
            paint.color = 0x333A2C22
            canvas.drawRoundRect(RectF(width * .08f, height * .965f, width * .92f, height * 1.025f), 24f, 24f, paint)
            paint.color = 0x553D3028
            canvas.drawRect(0f, height * .988f, width.toFloat(), height.toFloat(), paint)
        } else if (water) {
            paint.color = 0x5565A7B5
            repeat(9) { i ->
                val y = height * (.91f + i * .012f)
                val x = ((i * 97f + t * 42f) % (width + 120f)) - 60f
                paint.strokeWidth = 2f + (i % 3)
                canvas.drawLine(x, y, x + 48f + (i % 4) * 12f, y, paint)
            }
        }
        paint.strokeWidth = 1f
    }

    private fun drawDepthForeground(
        canvas: Canvas, width: Int, height: Int, t: Float, narration: String, paint: Paint
    ) {
        val nature = listOf("tree", "forest", "village", "garden", "farm", "nature", "पेड़", "गाँव", "खेत")
            .any(narration::contains)
        val city = listOf("city", "street", "road", "market", "शहर", "सड़क", "बाजार")
            .any(narration::contains)

        // Soft near-camera particles move faster than the background.
        repeat(18) { i ->
            val phase = i * 67f
            val x = (phase + t * (95f + (i % 4) * 38f)) % (width + 40f) - 20f
            val y = height * (0.34f + (i % 11) * 0.052f)
            paint.color = if (i % 3 == 0) 0x44FFF0C8 else 0x22FFFFFF
            canvas.drawCircle(x, y, 2f + (i % 3), paint)
        }

        // Foreground silhouettes provide a separate depth plane and subtle parallax.
        if (nature) {
            paint.color = 0xFF183B32.toInt()
            val shift = (t * 52f) % 46f
            var x = -40f - shift
            while (x < width + 40f) {
                val sway = kotlin.math.sin(t * 6.28f + x * 0.025f) * 12f
                paint.strokeWidth = 5f
                paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(x, height.toFloat(), x + sway, height - 105f - (x.toInt().absoluteValue % 65), paint)
                x += 34f
            }
        } else if (city) {
            paint.color = 0x55303A43
            val shift = (t * 24f) % 120f
            var x = -100f - shift
            while (x < width + 100f) {
                val top = height * 0.84f
                canvas.drawRoundRect(RectF(x, top, x + 58f, height.toFloat()), 8f, 8f, paint)
                x += 120f
            }
        }

        // A faint moving light sweep adds atmosphere without obscuring narration art.
        val lightX = -width.toFloat() * 0.6f + t * width.toFloat() * 2.2f
        paint.shader = LinearGradient(
            lightX, 0f, lightX + width.toFloat() * 0.35f, height.toFloat(),
            0x00FFFFFF, 0x12FFF1D0, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    /**
     * Wind-driven vegetation is drawn as articulated stems, not floating particles.
     * Each blade bends around its rooted base with a slightly different phase and height.
     */
    private fun drawWindDrivenVegetation(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "garden", "farm", "field", "grass", "meadow", "jungle",
            "tree", "village", "park", "जंगल", "बगीचा", "खेत", "घास", "पेड़", "गाँव"
        ).any(prompt::contains)
        if (!nature) return

        val wind = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 0.7).toFloat()
        repeat(34) { i ->
            // Keep the central action readable; vegetation frames the lower side planes.
            val side = if (i % 2 == 0) 1f else -1f
            val column = i / 2
            val x = if (side > 0f) width * (0.025f + column * 0.012f)
                    else width * (0.975f - column * 0.012f)
            val baseY = height * (0.79f + (i % 5) * 0.038f)
            val bladeHeight = height * (0.035f + (i % 4) * 0.009f)
            val phase = i * 0.57f
            val bend = (wind * 7f + gust * 2.2f) * (0.65f + (i % 3) * 0.18f)
            val tipX = x + bend * side
            val tipY = baseY - bladeHeight

            paint.color = if (i % 3 == 0) 0xCC547B43.toInt() else 0xCC3E7040.toInt()
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f + (i % 3) * 0.65f
            val stem = Path().apply {
                moveTo(x, baseY)
                quadTo(x + bend * side * 0.35f, baseY - bladeHeight * 0.55f,
                    tipX, tipY)
            }
            canvas.drawPath(stem, paint)

            // Small paired leaves follow the same bend, rotating around their attachment.
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xDD6F984E.toInt() else 0xDD477C48.toInt()
            val leafX = x + bend * side * 0.48f
            val leafY = baseY - bladeHeight * 0.56f
            canvas.save()
            canvas.rotate(side * (18f + wind * 10f + phase % 9f), leafX, leafY)
            canvas.drawOval(RectF(leafX - 7f, leafY - 3f, leafX + 5f, leafY + 3f), paint)
            canvas.restore()
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Draws rooted tree trunks with articulated, wind-bent branches and leaf clusters.
     * The trunk remains anchored while branch tips and foliage sway at different phases.
     */
    private fun drawSwayingTreeBranches(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "woodland", "jungle", "grove", "garden", "park", "village",
            "farm", "field", "tree", "trees", "पेड़", "जंगल", "बगीचा", "उद्यान", "गाँव", "खेत"
        ).any(prompt::contains)
        if (!nature) return

        val breeze = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 0.8).toFloat()
        val anchors = listOf(0.055f, 0.19f, 0.81f, 0.945f)
        anchors.forEachIndexed { index, nx ->
            val rootX = width * nx
            val rootY = height * (0.79f + (index % 2) * 0.035f)
            val crownY = height * (0.48f + (index % 2) * 0.045f)
            val direction = if (index < 2) 1f else -1f
            val sway = (breeze * 8f + gust * 2.5f) * (0.72f + index * 0.08f)
            val trunkTopX = rootX + direction * 5f
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = width * 0.012f
            paint.color = 0xFF594536.toInt()
            canvas.drawLine(rootX, rootY, trunkTopX, crownY + height * 0.12f, paint)

            repeat(3) { branch ->
                val startY = crownY + height * (0.12f + branch * 0.055f)
                val startX = trunkTopX + direction * branch * 2f
                val reach = width * (0.075f + branch * 0.012f)
                val branchPhase = breeze * (5.5f + branch * 1.8f) + gust * 1.8f
                val tipX = startX + direction * reach + branchPhase
                val tipY = startY - height * (0.055f + (branch % 2) * 0.018f)
                val branchPath = Path().apply {
                    moveTo(startX, startY)
                    quadTo(startX + direction * reach * 0.48f + branchPhase * 0.35f,
                        startY - height * 0.025f, tipX, tipY)
                }
                paint.strokeWidth = width * (0.0048f - branch * 0.0005f)
                paint.color = 0xFF624B38.toInt()
                canvas.drawPath(branchPath, paint)

                // Foliage clusters are attached to the moving branch tips.
                paint.style = Paint.Style.FILL
                paint.color = if ((index + branch) % 2 == 0) 0xFF315F43.toInt() else 0xFF3E7049.toInt()
                val leafRadius = width * (0.022f + (branch % 2) * 0.004f)
                canvas.save()
                canvas.rotate(direction * (breeze * 7f + branch * 5f), tipX, tipY)
                canvas.drawOval(RectF(tipX - leafRadius, tipY - leafRadius * 0.58f,
                    tipX + leafRadius, tipY + leafRadius * 0.58f), paint)
                canvas.drawOval(RectF(tipX - leafRadius * 0.45f, tipY - leafRadius * 1.05f,
                    tipX + leafRadius * 0.65f, tipY + leafRadius * 0.18f), paint)
                canvas.restore()
                paint.style = Paint.Style.STROKE
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates low shrubs, flexible flower stems, leaves and petals in outdoor scenes.
     * Stems stay rooted while foliage follows a soft, staggered breeze.
     */
    private fun drawSwayingShrubsAndFlowers(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val nature = listOf(
            "forest", "woodland", "jungle", "grove", "garden", "park", "village",
            "farm", "field", "meadow", "flower", "flowers", "shrub", "bush",
            "पेड़", "जंगल", "बगीचा", "उद्यान", "गाँव", "खेत", "फूल", "झाड़ी", "पौधा"
        ).any(prompt::contains)
        if (!nature) return

        val breeze = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
        val gust = kotlin.math.sin(t * Math.PI * 4.0 + 1.1).toFloat()
        // Side-framing shrubs keep the central narrated action unobstructed.
        repeat(10) { i ->
            val side = if (i % 2 == 0) 1f else -1f
            val column = i / 2
            val x = if (side > 0f) width * (0.035f + column * 0.035f)
                    else width * (0.965f - column * 0.035f)
            val baseY = height * (0.86f + (i % 3) * 0.025f)
            val radius = width * (0.025f + (i % 3) * 0.006f)
            val sway = breeze * (3.5f + (i % 4) * 1.2f) + gust * 1.4f
            paint.style = Paint.Style.FILL
            paint.color = if (i % 2 == 0) 0xFF356844.toInt() else 0xFF477A48.toInt()
            canvas.drawOval(RectF(x - radius + sway, baseY - radius * 1.25f,
                x + radius + sway, baseY + radius * 0.45f), paint)
            paint.color = 0xFF5A8B50.toInt()
            canvas.drawOval(RectF(x - radius * 0.7f - sway * 0.35f, baseY - radius * 0.85f,
                x + radius * 0.35f - sway * 0.35f, baseY + radius * 0.1f), paint)
        }

        val flowerTerms = listOf("flower", "flowers", "blossom", "rose", "tulip", "sunflower",
            "फूल", "गुलाब", "कमल", "खिल")
        if (flowerTerms.none(prompt::contains)) {
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 1f
            return
        }

        repeat(7) { i ->
            val x = width * (0.12f + i * 0.125f)
            val baseY = height * (0.88f - (i % 3) * 0.018f)
            val stemHeight = height * (0.075f + (i % 3) * 0.012f)
            val phase = i * 0.91f
            val sway = breeze * (4f + (i % 3) * 1.8f) + gust * 1.3f
            val tipX = x + sway
            val tipY = baseY - stemHeight

            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f
            paint.color = 0xFF3E7847.toInt()
            val stem = Path().apply {
                moveTo(x, baseY)
                quadTo(x + sway * 0.35f, baseY - stemHeight * 0.55f, tipX, tipY)
            }
            canvas.drawPath(stem, paint)

            paint.style = Paint.Style.FILL
            paint.color = 0xFF4D8B4B.toInt()
            canvas.save()
            canvas.rotate(sway * 1.8f, x + sway * 0.35f, baseY - stemHeight * 0.55f)
            canvas.drawOval(RectF(x - 10f, baseY - stemHeight * 0.63f,
                x + 1f, baseY - stemHeight * 0.43f), paint)
            canvas.drawOval(RectF(x + 1f, baseY - stemHeight * 0.78f,
                x + 12f, baseY - stemHeight * 0.58f), paint)
            canvas.restore()

            // Petals rotate gently around the moving flower head, not around the screen.
            canvas.save()
            canvas.rotate(sway * 1.35f + kotlin.math.sin(t * Math.PI * 2.0 + phase).toFloat() * 3f,
                tipX, tipY)
            paint.color = when (i % 4) {
                0 -> 0xFFFFC5D2.toInt()
                1 -> 0xFFFFD66E.toInt()
                2 -> 0xFFE9C4FF.toInt()
                else -> 0xFFFFE8B0.toInt()
            }
            repeat(5) { petal ->
                val angle = petal * 72f
                canvas.save()
                canvas.rotate(angle, tipX, tipY)
                canvas.drawOval(RectF(tipX - 3.5f, tipY - 11f, tipX + 3.5f, tipY - 2f), paint)
                canvas.restore()
            }
            paint.color = 0xFFFFD34E.toInt()
            canvas.drawCircle(tipX, tipY, 3.2f, paint)
            canvas.restore()
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates weather as scene elements: drifting cloud masses, falling rain and
     * brief storm lightning. Lightning is gated by storm/thunder/electricity wording.
     */
    private fun drawAnimatedStormAtmosphere(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val rainScene = listOf("rain", "rainy", "rainfall", "बारिश", "वर्षा", "बरसात").any(prompt::contains)
        val cloudScene = rainScene || listOf("cloud", "cloudy", "overcast", "storm", "thunder",
            "बादल", "मेघ", "तूफान", "आंधी").any(prompt::contains)
        if (!cloudScene) return

        val storm = listOf("storm", "thunder", "lightning", "thunderstorm", "तूफान", "बिजली", "गर्जना").any(prompt::contains)
        val cloudBaseY = height * 0.105f
        // Three overlapping cloud banks drift at different speeds to create depth.
        repeat(3) { bank ->
            val speed = 13f + bank * 9f
            val span = width * 0.48f
            val drift = (t * speed * (if (bank == 1) -1f else 1f) + bank * width * 0.39f) % (width + span)
            val cx = drift - span * 0.5f
            val cy = cloudBaseY + bank * height * 0.045f
            val cloudWidth = width * (0.34f + bank * 0.045f)
            val cloudHeight = height * (0.045f + bank * 0.008f)
            paint.style = Paint.Style.FILL
            paint.color = when {
                storm -> if (bank == 0) 0xB94C5664.toInt() else 0x995B6674.toInt()
                else -> if (bank == 0) 0xBFEAF0F4.toInt() else 0x99FFFFFF.toInt()
            }
            canvas.drawOval(RectF(cx, cy, cx + cloudWidth, cy + cloudHeight), paint)
            canvas.drawCircle(cx + cloudWidth * 0.27f, cy + cloudHeight * 0.18f, cloudHeight * 0.55f, paint)
            canvas.drawCircle(cx + cloudWidth * 0.52f, cy - cloudHeight * 0.08f, cloudHeight * 0.72f, paint)
            canvas.drawCircle(cx + cloudWidth * 0.76f, cy + cloudHeight * 0.16f, cloudHeight * 0.52f, paint)
        }

        if (rainScene) {
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.2f
            repeat(115) { i ->
                val speed = 390f + (i % 7) * 54f
                val x = (i * 83f + t * (125f + (i % 5) * 19f)) % (width + 90f) - 45f
                val y = (i * 137f + t * speed) % (height * 0.88f)
                paint.color = if (i % 3 == 0) 0x887CCBE8.toInt() else 0x667DB5D2
                canvas.drawLine(x, y, x - 8f, y + 24f + (i % 4) * 4f, paint)
            }
        }

        if (storm) {
            // A short, irregular flash; the bolt is visible only during the flash window.
            val cycle = (t * 2.7f) % 1f
            val flash = (cycle < 0.075f || (cycle in 0.12f..0.155f))
            if (flash) {
                val alpha = if (cycle < 0.075f) 42 else 22
                paint.style = Paint.Style.FILL
                paint.color = (alpha shl 24) or 0x00DCEBFF
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                val boltX = width * (0.28f + ((t * 1.7f).toInt() % 3) * 0.22f)
                val bolt = Path().apply {
                    moveTo(boltX, height * 0.12f)
                    lineTo(boltX - width * 0.025f, height * 0.20f)
                    lineTo(boltX + width * 0.012f, height * 0.20f)
                    lineTo(boltX - width * 0.035f, height * 0.31f)
                }
                paint.color = 0xDDF7FCFF.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width * 0.009f
                paint.strokeJoin = Paint.Join.ROUND
                canvas.drawPath(bolt, paint)
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Animates fire, rising smoke and drifting embers only in scenes that mention them.
     */
    private fun drawAnimatedFireAtmosphere(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val fireScene = listOf("fire", "flame", "burning", "bonfire", "campfire", "आग", "अग्नि", "लपट", "जलता").any(prompt::contains)
        val smokeScene = listOf("smoke", "smoky", "धुआँ", "धुंआ", "धुएँ").any(prompt::contains)
        if (!fireScene && !smokeScene) return

        val fireX = width * 0.5f
        val groundY = height * 0.79f
        if (fireScene) {
            // Layered tongues of flame stretch upward and change width/height independently.
            repeat(9) { i ->
                val phase = t * (Math.PI * 2.0 * (1.05 + (i % 4) * 0.13)) + i * 1.71
                val sway = kotlin.math.sin(phase).toFloat() * (width * 0.012f)
                val flicker = 0.78f + 0.22f * kotlin.math.sin(phase * 1.7).toFloat()
                val x = fireX + (i - 4) * width * 0.018f + sway
                val flameHeight = height * (0.075f + (i % 4) * 0.022f) * flicker
                val flameWidth = width * (0.018f + (i % 3) * 0.004f) * flicker
                val flame = Path().apply {
                    moveTo(x - flameWidth, groundY)
                    quadTo(x - flameWidth * 0.78f + sway, groundY - flameHeight * 0.55f,
                        x + sway * 0.25f, groundY - flameHeight)
                    quadTo(x + flameWidth * 1.1f + sway, groundY - flameHeight * 0.48f,
                        x + flameWidth, groundY)
                    close()
                }
                paint.style = Paint.Style.FILL
                paint.color = when (i % 3) {
                    0 -> 0xFFFF4B16.toInt()
                    1 -> 0xFFFF8A24.toInt()
                    else -> 0xFFFFC247.toInt()
                }
                canvas.drawPath(flame, paint)
            }
            // Bright inner flame gives the fire depth rather than a flat orange shape.
            val innerFlicker = 0.9f + 0.1f * kotlin.math.sin(t * Math.PI * 8.0).toFloat()
            paint.color = 0xFFFFE27A.toInt()
            canvas.drawOval(RectF(fireX - width * 0.035f, groundY - height * 0.095f * innerFlicker,
                fireX + width * 0.035f, groundY), paint)

            // Embers rise with individual drift, speed and brief brightness pulses.
            repeat(32) { i ->
                val phase = (t * (0.32f + (i % 6) * 0.055f) + i * 0.137f) % 1f
                val x = fireX + kotlin.math.sin(t * 5.1f + i * 1.9f) * (width * (0.025f + (i % 5) * 0.009f)) +
                    (i % 7 - 3).toFloat() * width * 0.012f
                val y = groundY - phase * height * (0.20f + (i % 5) * 0.045f)
                val pulse = 0.55f + 0.45f * kotlin.math.sin(t * 12f + i).toFloat().let { abs(it) }
                paint.color = ((pulse * 210f).toInt().coerceIn(0, 255) shl 24) or 0x00FFB34A
                canvas.drawCircle(x, y, 1.5f + (i % 3), paint)
            }
        }

        if (smokeScene || fireScene) {
            // Soft smoke puffs spiral upward and widen as they rise.
            repeat(if (smokeScene) 14 else 8) { i ->
                val rise = (t * (0.16f + (i % 4) * 0.025f) + i * 0.071f) % 1f
                val drift = kotlin.math.sin(t * 2.4f + i * 0.8f) * width * 0.035f
                val x = fireX + drift + (i % 5 - 2) * width * 0.012f
                val y = groundY - height * (0.10f + rise * 0.47f)
                val radius = width * (0.018f + rise * 0.045f)
                val alpha = (38f * (1f - rise * 0.48f)).toInt().coerceIn(12, 42)
                paint.color = (alpha shl 24) or 0x005C626B
                canvas.drawCircle(x, y, radius, paint)
                canvas.drawCircle(x - radius * 0.55f, y + radius * 0.12f, radius * 0.66f, paint)
            }
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
    }

    /**
     * Adds layered, continuously moving wave crests and ripples to water scenes.
     * The lower-water clip keeps the motion away from the character and key story action.
     */
    private fun drawAnimatedWaterSurface(
        canvas: Canvas, width: Int, height: Int, t: Float, prompt: String, paint: Paint
    ) {
        val water = listOf(
            "river", "lake", "sea", "ocean", "water", "stream", "pond", "beach",
            "नदी", "झील", "समुद्र", "पानी", "तालाब", "नाला", "समुद्र तट"
        ).any(prompt::contains)
        if (!water) return

        val save = canvas.save()
        val waterTop = height * 0.61f
        canvas.clipRect(0f, waterTop, width.toFloat(), height.toFloat())
        val phase = t * (Math.PI * 2.0).toFloat()

        // Broad, low-contrast wave bands travel sideways at different speeds.
        repeat(5) { band ->
            val centerY = waterTop + height * (0.055f + band * 0.073f)
            val amplitude = 5f + band * 1.7f
            val offset = (t * (42f + band * 13f)) % (width * 0.42f)
            val wave = Path().apply {
                moveTo(-width * 0.1f, centerY)
                var x = -width * 0.1f
                while (x <= width * 1.1f) {
                    val local = x + offset
                    val y = centerY +
                        kotlin.math.sin(local / (width * 0.105f) + phase * (0.72f + band * 0.08f)) * amplitude +
                        kotlin.math.sin(local / (width * 0.047f) - phase * 0.43f) * 2.2f
                    lineTo(x, y)
                    x += 18f
                }
            }
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = 2.5f + band * 0.45f
            paint.color = if (band % 2 == 0) 0x557FE4E8 else 0x4465C5D6
            canvas.drawPath(wave, paint)
        }

        // Short highlights slide and rise/fall subtly, giving each ripple its own motion.
        paint.style = Paint.Style.FILL
        repeat(  36 ) { i ->
            val lane = i % 11
            val x = (i * 73f + t * (58f + lane * 7f)) % (width + 100f) - 50f
            val baseY = waterTop + height * (0.035f + lane * 0.078f)
            val y = baseY + kotlin.math.sin(phase + i * 0.83f) * (2.5f + lane % 3)
            val length = 18f + (i % 5) * 8f
            paint.color = if (i % 3 == 0) 0x99E5FFFF.toInt() else 0x668CE0E9.toInt()
            canvas.drawRoundRect(RectF(x, y, x + length, y + 2.4f + (i % 2)), 2f, 2f, paint)
        }
        paint.style = Paint.Style.FILL
        paint.strokeWidth = 1f
        canvas.restoreToCount(save)
    }

    /**
     * Creates a low-memory sequence of illustrated frames from the spoken narration.
     * The scene meaning is inferred from the narration, then motion is layered over
     * one reusable background. Frames are written one at a time (never retained in RAM).
     */
    /** Rebuilds the scene environment from moving vector layers on every frame. */
    private fun drawAnimatedSceneWorld(
        canvas: Canvas, width: Int, height: Int, t: Float,
        environment: PreparedEnvironmentBlueprint, paint: Paint
    ) {
        val seed = environment.seed
        val night = environment.isNight
        val indoor = environment.environmentType == "indoor"
        val city = environment.environmentType == "city"
        val water = environment.environmentType == "water"
        val nature = environment.environmentType == "nature"
        val top = if (indoor) 0xFF35434D.toInt() else if (night) 0xFF111B39.toInt() else 0xFF69AFCB.toInt()
        val bottom = if (indoor) 0xFF8A7667.toInt() else if (night) 0xFF293A50.toInt() else 0xFFB9D9CE.toInt()
        paint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        if (indoor) {
            paint.color = 0xFF5C514A.toInt()
            canvas.drawRect(0f, height * 0.70f, width.toFloat(), height.toFloat(), paint)
            paint.color = 0xFFB79B78.toInt()
            canvas.drawRect(0f, height * 0.685f, width.toFloat(), height * 0.705f, paint)
            val beamX = ((t * 1.35f + (seed and 255) / 255f) % 1.4f - 0.2f) * width
            paint.shader = LinearGradient(beamX, 0f, beamX + width * 0.32f, height * 0.72f, 0x00FFF0C0, 0x22FFF0C0, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.72f, paint)
            paint.shader = null
        } else {
            if (!night) repeat(5) { n ->
                val x = ((n * width * 0.27f + t * width * (0.42f + n * 0.10f)) % (width + 240f)) - 120f
                val y = height * (0.10f + (n % 3) * 0.085f)
                paint.color = 0x55FFFFFF
                canvas.drawOval(RectF(x, y, x + width * 0.20f, y + height * 0.035f), paint)
                canvas.drawOval(RectF(x + width * 0.045f, y - height * 0.025f, x + width * 0.14f, y + height * 0.055f), paint)
            }
            if (night) repeat(40) { n ->
                val x = (n * 83f) % width
                val y = (n * 137f) % (height * 0.58f).toInt().coerceAtLeast(1)
                val alpha = (100 + 100 * (0.5f + 0.5f * kotlin.math.sin(t * 6.28f + n))).toInt()
                paint.color = (alpha shl 24) or 0x00FFFFFF
                canvas.drawCircle(x, y, 1.5f + n % 3, paint)
            }
            val horizon = height * 0.69f
            val drift = kotlin.math.sin(t * 6.28f).toFloat() * width * 0.012f
            paint.color = if (nature) 0xFF426F55.toInt() else if (city) 0xFF647783.toInt() else 0xFF6F9A88.toInt()
            val hills = Path().apply {
                moveTo(0f, horizon); lineTo(width * 0.18f + drift, height * 0.48f)
                lineTo(width * 0.42f - drift, height * 0.60f); lineTo(width * 0.68f + drift, height * 0.45f)
                lineTo(width.toFloat(), height * 0.62f); lineTo(width.toFloat(), height.toFloat()); lineTo(0f, height.toFloat()); close()
            }
            canvas.drawPath(hills, paint)
            if (city) repeat(7) { n ->
                val bw = width * (0.07f + (n % 3) * 0.025f)
                val x = n * width * 0.16f - (t * width * 0.025f % (width * 0.16f))
                val bh = height * (0.12f + (n % 4) * 0.045f)
                paint.color = 0xFF52636F.toInt()
                canvas.drawRect(x, horizon - bh, x + bw, horizon, paint)
                paint.color = if (night) 0xFFFFD88A.toInt() else 0x88D8E8D8.toInt()
                repeat(3) { row ->
                    val wy = horizon - bh + row * height * 0.035f
                    canvas.drawRect(x + bw * 0.22f, wy, x + bw * 0.34f, wy + height * 0.018f, paint)
                }
            }
            paint.color = if (water) 0xFF287F98.toInt() else if (nature) 0xFF315D45.toInt() else 0xFF526D61.toInt()
            canvas.drawRect(0f, height * 0.78f, width.toFloat(), height.toFloat(), paint)
            if (water) repeat(30) { n ->
                val x = (n * 61f + t * width * (0.16f + (n % 5) * 0.018f)) % (width + 90f) - 45f
                val y = height * (0.80f + (n % 12) * 0.017f)
                paint.color = 0x99C7F2F0.toInt()
                canvas.drawRoundRect(RectF(x, y, x + width * (0.045f + (n % 3) * 0.012f), y + 3f), 3f, 3f, paint)
            } else repeat(24) { n ->
                val x = (n * 53f - t * width * (0.10f + (n % 4) * 0.025f)) % (width + 60f)
                val y = height * (0.82f + (n % 8) * 0.022f)
                paint.color = 0x557FE0A0
                canvas.drawLine(x, y, x + width * 0.035f, y - 2f, paint)
            }
        }
    }

    /**
     * Remap scene time through the precompiled beat boundaries. Each interval
     * becomes one deliberate acting phase, while the background keeps real time.
     */
    private fun motionProgressAt(progress: Float, beats: List<AnimationMotionBeat>): Float {
        if (beats.size < 2) return progress.coerceIn(0f, 1f)
        val p = progress.coerceIn(0f, 1f)
        val segment = (0 until beats.lastIndex).firstOrNull { index ->
            p <= beats[index + 1].progress
        } ?: beats.lastIndex - 1
        val start = beats[segment].progress.coerceIn(0f, 1f)
        val end = beats[segment + 1].progress.coerceIn(start + 0.001f, 1f)
        val local = ((p - start) / (end - start)).coerceIn(0f, 1f)
        val eased = local * local * (3f - 2f * local)
        return ((segment + eased) / beats.lastIndex).coerceIn(0f, 1f)
    }

    fun renderAnimatedFrames(
        scene: Scene, outputDir: File, durationMs: Long, fps: Int = 8,
        style: IllustrationStyle = IllustrationStyle.FLAT_VECTOR,
        logoFile: File? = null, targetWidth: Int = 720, targetHeight: Int = 1280,
        preparedActionId: Int? = null,
        preparedMotionBeats: List<AnimationMotionBeat> = emptyList(),
        preparedPropIds: List<String> = emptyList(),
        preparedPropAssets: List<PreparedPropAsset> = emptyList(),
        preparedCharacterMotionFrames: List<PreparedCharacterMotionFrame> = emptyList(),
        preparedCharacterJointFrames: List<PreparedCharacterJointFrame> = emptyList(),
        preparedInteractionFrames: List<PreparedInteractionFrame> = emptyList(),
        preparedEnvironment: PreparedEnvironmentBlueprint? = null,
        preparedCharacterDesign: PreparedCharacterDesign? = null
    ): List<Pair<File, Long>> {
        require(preparedEnvironment != null) { "Prepared scene environment is missing. Prepare and save the environment before rendering." }
        require(preparedCharacterDesign != null) { "Prepared character design is missing. Prepare and save the character before rendering." }
        outputDir.mkdirs()
        // Export uses animated vector layers only; no still scene image is created or decoded.
        val base = Bitmap.createBitmap(targetWidth.coerceAtLeast(180), targetHeight.coerceAtLeast(320), Bitmap.Config.ARGB_8888)
        val safeFps = fps.coerceIn(25, 30)
        val frameCount = ((durationMs.coerceAtLeast(1L) * safeFps) / 1000L).toInt().coerceIn(1, 3_600)
        val frameDuration = durationMs / frameCount
        val remainder = durationMs % frameCount
        // The storyboard visual prompt can describe an action that the spoken line does not repeat.
        // Use both sources so the character animation follows the actual scene direction.
        val narration = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " + scene.objectDescriptions.joinToString(" ") + " " + scene.subjectDescription).lowercase()
        // Select the character's acting independently from environmental animation.
        // Match meaningful action phrases rather than short fragments: e.g. "रो" also
        // occurs in "रोशनी", and "भाग" occurs in "भाग्य", which caused false poses.
        val detectedAction = when {
            listOf("बैठ", "बैठा", "बैठकर", "sit", "sitting", "seated").any(narration::contains) -> 3
            listOf("दौड़", "दौड़ता", "दौड़ती", "भाग रहा", "भाग रही", "भागकर", "तेज़ी से दौड़", "run", "running", "sprint").any(narration::contains) -> 2
            listOf("सोच", "विचार", "चिंतन", "think", "thinking", "wonder").any(narration::contains) -> 4
            listOf("रो रहा", "रो रही", "रोने लगा", "रोने लगी", "रो पड़ा", "रो पड़ी", "आँसू", "आंसू", "दुख", "उदास", "cry", "crying", "sad").any(narration::contains) -> 5
            listOf("हँस", "हंस", "मुस्क", "खुश", "laugh", "laughing", "smile", "happy").any(narration::contains) -> 6
            listOf("नमस्ते", "सलाम", "स्वागत", "अभिवादन", "हाथ हिल", "greet", "wave", "hello").any(narration::contains) -> 7
            listOf("काम कर", "काम करते", "काम करती", "मेहनत", "लिख", "बनाता", "बनाती", "work", "working", "write", "writing").any(narration::contains) -> 8
            listOf("इशारा", "दिखा", "बताया", "उंगली", "point", "pointing", "indicate").any(narration::contains) -> 9
            listOf("जश्न", "जीत गया", "जीत गई", "तालियाँ", "ताली", "उछल", "celebrate", "celebration", "cheer", "victory").any(narration::contains) -> 10
            listOf("समझा", "समझाया", "बता रहा", "बता रही", "समझाते", "व्याख्या", "explain", "explaining", "present").any(narration::contains) -> 11
            listOf("नाच", "नृत्य", "थिरक", "dance", "dancing").any(narration::contains) -> 12
            listOf("पढ़ रहा", "पढ़ रही", "किताब पढ़", "पढ़ाई", "reading", "read a book", "studying").any(narration::contains) -> 13
            listOf("फोन पर", "मोबाइल", "कॉल कर", "बात कर रहा", "बात कर रही", "phone", "calling", "talking on").any(narration::contains) -> 14
            listOf("खाना बना", "खाना पक", "रसोई", "पका रहा", "पका रही", "चॉप", "काट रहा", "गूंथ", "तल", "परोस", "cooking", "cook", "stirring", "kneading", "baking", "frying", "chopping vegetables", "serving food").any(narration::contains) -> 15
            listOf("पौधे लगा", "पानी दे रहा", "पानी दे रही", "बागवानी", "बीज बो", "खरपतवार", "मिट्टी खोद", "gardening", "watering plants", "planting", "pruning", "harvesting", "weeding", "raking leaves", "potting plants").any(narration::contains) -> 16
            listOf("गेंद खेल", "फुटबॉल", "क्रिकेट", "kick", "kicking", "playing ball", "throwing", "bouncing a ball", "dribbling", "shooting a ball", "hitting a ball", "batting").any(narration::contains) -> 17
            listOf("सो रहा", "सो रही", "आराम कर रहा", "आराम कर रही", "sleeping", "lying down", "resting").any(narration::contains) -> 18
            listOf("पेंटिंग", "चित्र बना", "रंग भर", "ब्रश चला", "कैनवास", "painting", "paintbrush", "drawing a picture", "sketching", "coloring", "illustrating", "painting a wall").any(narration::contains) -> 19
            listOf("सफाई कर", "झाड़ू", "पोछा", "पोंछ रहा", "बर्तन धो", "कपड़े धो", "cleaning", "sweeping", "mopping", "dusting", "scrubbing", "wiping", "washing dishes", "vacuuming", "polishing").any(narration::contains) -> 20
            listOf("व्यायाम", "कसरत", "पुशअप", "दंड बैठक", "वजन उठा", "दौड़ लगा", "exercise", "workout", "push-up", "lifting weights", "squatting", "stretching", "doing yoga", "cycling on a bike").any(narration::contains) -> 21
            listOf("गिटार", "वाद्य", "संगीत बजा", "गाना गा", "तबला", "ढोल", "बांसुरी", "playing guitar", "playing music", "singing", "drumming", "playing piano", "strumming", "playing violin", "playing flute").any(narration::contains) -> 22
            listOf("फोटो खींच", "तस्वीर ले", "कैमरा", "selfie", "taking a photo", "photographing", "camera", "filming", "recording a video").any(narration::contains) -> 23
            listOf("खरीदारी", "सामान खरीद", "बाजार से", "shopping", "buying groceries", "picking items", "placing items in a basket", "paying at a counter").any(narration::contains) -> 24
            listOf("खाना खा", "पी रहा", "पी रही", "चाय पी", "पानी पी", "निवाला", "कौर", "eating", "drinking", "having tea", "taking a bite", "chewing", "serving a meal").any(narration::contains) -> 25
            listOf("बॉक्स उठा", "सामान उठा", "डिब्बा उठा", "उठाकर ले", "ढो रहा", "carrying a box", "lifting a box", "carrying luggage", "lifting a heavy object", "moving furniture", "carrying a bag").any(narration::contains) -> 26
            listOf("चल रहा", "चल रही", "चलते हुए", "चलकर", "चल पड़ा", "चल पड़ी", "यात्रा", "सफर", "आगे बढ़", "walk", "walking", "journey", "travel").any(narration::contains) -> 1
            listOf("jump", "jumping", "leap", "कूद", "छलांग") .any(narration::contains) -> 27
            listOf("climb", "climbing", "ladder", "चढ़") .any(narration::contains) -> 28
            listOf("crawl", "crawling", "रेंग") .any(narration::contains) -> 29
            listOf("cycling", "cycle", "pedal", "साइकिल") .any(narration::contains) -> 30
            listOf("swim", "swimming", "तैर") .any(narration::contains) -> 31
            listOf("drive", "driving", "steer", "गाड़ी चला") .any(narration::contains) -> 32
            listOf("push", "pushing", "धक्का") .any(narration::contains) -> 33
            listOf("pull", "pulling", "खींच") .any(narration::contains) -> 34
            listOf("throw", "throwing", "फेंक") .any(narration::contains) -> 35
            listOf("catch", "catching", "पकड़") .any(narration::contains) -> 36
            listOf("kick", "kicking", "लात") .any(narration::contains) -> 37
            listOf("bow", "bowing", "झुक") .any(narration::contains) -> 38
            listOf("pray", "praying", "प्रार्थना", "दुआ") .any(narration::contains) -> 39
            listOf("hug", "hugging", "गले लग") .any(narration::contains) -> 40
            listOf("handshake", "shaking hands", "हाथ मिल") .any(narration::contains) -> 41
            listOf("open door", "opening door", "दरवाज़ा खोल") .any(narration::contains) -> 42
            listOf("carrying a child", "holding baby", "बच्चे को गोद") .any(narration::contains) -> 43
            listOf("stretch", "stretching", "अंगड़ाई") .any(narration::contains) -> 44
            listOf("yoga", "योगासन", "योग") .any(narration::contains) -> 45
            listOf("washing", "कपड़े धो") .any(narration::contains) -> 46
            listOf("ironing", "इस्त्री") .any(narration::contains) -> 47
            listOf("typing", "टाइप", "कीबोर्ड पर", "कंप्यूटर पर लिख") .any(narration::contains) -> 48
            listOf("chopping", "सब्जी काट", "काट रहा है", "काट रही है", "slicing", "cutting vegetables") .any(narration::contains) -> 49
            listOf("hammering", "कील ठोक", "हथौड़ा मार", "ठोक रहा", "ठोक रही") .any(narration::contains) -> 50
            listOf("sawing", "लकड़ी काट", "आरी चला", "sawing wood") .any(narration::contains) -> 51
            listOf("digging", "खुदाई", "खोद", "फावड़ा चला") .any(narration::contains) -> 52
            listOf("skating", "स्केटिंग") .any(narration::contains) -> 53
            listOf("rowing", "चप्पू चल") .any(narration::contains) -> 54
            listOf("horse riding", "घुड़सवारी") .any(narration::contains) -> 55
            listOf("skipping rope", "रस्सी कूद") .any(narration::contains) -> 56
            listOf("saluting", "सलाम") .any(narration::contains) -> 57
            listOf("sneaking", "दबे पांव") .any(narration::contains) -> 58
            listOf("marching", "कदमताल") .any(narration::contains) -> 59
            listOf("kneeling", "घुटने टेक") .any(narration::contains) -> 60
            listOf("climbing a ladder", "सीढ़ी पर चढ़") .any(narration::contains) -> 61
            listOf("long jump", "hurdle", "दौड़कर कूद") .any(narration::contains) -> 62
            listOf("partner dance", "dancing together", "साथ नाच") .any(narration::contains) -> 63
            listOf("delivery", "डिलीवरी") .any(narration::contains) -> 64
            listOf("sweeping floor", "झाड़ू लगा") .any(narration::contains) -> 65
            listOf("planting seeds", "बीज बो") .any(narration::contains) -> 66
            listOf("fishing", "मछली पकड़") .any(narration::contains) -> 67
            // Unknown but clearly physical verbs should still animate an active
            // interaction instead of leaving the subject in an idle pose.
            else -> if (listOf(
                "repair", "assemble", "build", "fix", "fold", "pack", "unpack",
                "open", "close", "carry", "lift", "place", "move", "push", "pull",
                "plant", "water", "wash", "wipe", "scrub", "stir", "mix", "serve",
                "climb", "throw", "catch", "hold", "grip", "turn", "press",
                "मरम्मत", "जोड़", "बनाया", "बनाने", "मोड़", "पैक", "खोल", "बंद",
                "उठा", "रख", "हटाया", "धकेल", "खींच", "धो", "मिला", "घुमाया",
                "पकड़ा", "थामा", "दबाया", "लगाया", "सजाया"
            ).any(narration::contains)) 8 else 0
        }
        // A prepared blueprint is authoritative, including actionId 0 (an
        // explicitly prepared neutral/unknown action). Never re-classify a scene
        // during rendering: doing so silently reintroduced the legacy action
        // catalogs and could make the rendered action differ from "Animation Ready".
        // The detector remains only for legacy callers that have no saved plan.
        val action = preparedActionId ?: detectedAction
        val frames = ArrayList<Pair<File, Long>>(frameCount)
        // Load the prebuilt transparent object frames once per scene, not once per
        // video frame. Legacy blueprints without sprite paths retain procedural fallback.
        val preparedSpriteFrames = linkedMapOf<String, List<Bitmap>>()
        try {
            preparedPropAssets.filter { it.frameFiles.isNotEmpty() }.forEach { asset ->
                val decoded = asset.frameFiles.map { path ->
                    BitmapFactory.decodeFile(path)
                        ?: throw IllegalStateException("Prepared prop frame is missing or unreadable: $path")
                }
                preparedSpriteFrames[asset.assetId] = decoded
            }
            repeat(frameCount) { index ->
                val t = index.toFloat() / frameCount.coerceAtLeast(1)
                val actionT = motionProgressAt(t, preparedMotionBeats)
                val frame = android.graphics.Bitmap.createBitmap(base.width, base.height, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = Canvas(frame)
                // A deterministic cinematic camera move per scene: gentle push/pull,
                // lateral tracking and vertical drift. Easing avoids abrupt starts/stops.
                val eased = t * t * (3f - 2f * t)
                // Eight cinematic camera grammars with restrained movement for mobile rendering.
                // Camera grammar follows scene content, not its small sequential ID
                // (IDs 1–8 repeated across every story previously produced the same shots).
                val cameraSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
                val cameraShot = Math.floorMod(cameraSeed, 8)
                val wave = kotlin.math.sin(t * Math.PI).toFloat()
                val cycle = kotlin.math.sin(t * Math.PI * 2.0).toFloat()
                val zoom = when (cameraShot) {
                    0 -> 1.018f + 0.060f * eased
                    1 -> 1.078f - 0.060f * eased
                    2 -> 1.045f + 0.020f * wave
                    3 -> 1.055f + 0.012f * cycle
                    4 -> 1.025f + 0.052f * eased
                    5 -> 1.065f - 0.035f * eased
                    6 -> 1.040f + 0.025f * wave
                    else -> 1.030f + 0.045f * eased
                }
                val sw = base.width * zoom
                val sh = base.height * zoom
                val travel = kotlin.math.sin(t * Math.PI).toFloat()
                val panX = when (cameraShot) {
                    2, 6 -> -base.width * 0.025f * travel
                    3 -> base.width * 0.009f * cycle
                    4 -> base.width * 0.018f * travel
                    5 -> base.width * 0.022f * travel
                    else -> base.width * 0.012f * cycle
                }
                val panY = when (cameraShot) {
                    1, 4 -> -base.height * 0.012f * travel
                    5 -> base.height * 0.014f * travel
                    3 -> base.height * 0.006f * cycle
                    else -> 0f
                }
                val dst = RectF(
                    (base.width - sw) / 2f + panX,
                    (base.height - sh) / 2f + panY,
                    (base.width + sw) / 2f + panX,
                    (base.height + sh) / 2f + panY
                )
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                drawAnimatedSceneWorld(canvas, base.width, base.height, t, preparedEnvironment, p)
                // Prop discovery must receive the complete storyboard beat. The old prompt
                // omitted narration, actionDescription and objectDescriptions, so objects
                // mentioned only in the story (such as a cycle or box) never reached the prop renderer.
                val prompt = (scene.narration + " " + scene.visualPrompt + " " + scene.actionDescription + " " +
                    scene.objectDescriptions.joinToString(" ") + " " + scene.subjectDescription + " " +
                    scene.environmentDescription).lowercase()
                val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior").any(prompt::contains)
                // Apply the same camera transform to foreground actors and props as the
                // background. Previously only the background used this transform, making
                // the world appear to slide while the character stayed pinned to the screen.
                canvas.save()
                canvas.translate((base.width - sw) / 2f + panX, (base.height - sh) / 2f + panY)
                canvas.scale(zoom, zoom)
                drawSceneProps(canvas, p, prompt, base.width, base.height, indoor, scene.id, t, preparedPropIds, preparedPropAssets, preparedSpriteFrames)
                canvas.save(); canvas.scale(base.width / 720f, base.height / 1280f)
                drawNarratedInteractionObject(canvas, p, scene, action, actionT, preparedInteractionFrames)
                canvas.restore()
                canvas.save()
                canvas.scale(base.width / 720f, base.height / 1280f)
                drawAnimatedSubject(canvas, scene, actionT, action, p, style, preparedCharacterMotionFrames, preparedCharacterJointFrames, preparedCharacterDesign)
                canvas.restore()
                canvas.restore()
                // A separate near-camera plane creates foreground occlusion/parallax
                // after the actor and props, without covering the central action.
                val file = File(outputDir, "frame_${scene.id}_${index.toString().padStart(4, '0')}.jpg")
                FileOutputStream(file).use { check(frame.compress(Bitmap.CompressFormat.JPEG, 86, it)) { "Could not write animated scene frame." } }
                frame.recycle()
                if (logoFile != null && logoFile.exists()) SceneImageLabeler.applyLogo(file, logoFile)
                frames += file to (frameDuration + if (index == frameCount - 1) remainder else 0L)
            }
        } finally {
            preparedSpriteFrames.values.flatten().forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
            base.recycle()
        }
        return frames
    }


    private fun interactionHandAnchor(scene: Scene, action: Int, t: Float, centerBetweenHands: Boolean = false, preparedMotionFrames: List<PreparedCharacterMotionFrame> = emptyList()): Pair<Float, Float>? {
        if (action !in setOf(8, 9, 13, 14, 15, 16, 19, 20, 22, 23, 24, 25, 26, 33, 34, 35, 36, 37, 42, 48, 49, 50, 51, 52, 65, 66, 67, 70, 71, 72, 73, 74)) return null
        val prompt = (scene.visualPrompt + " " + scene.narration + " " + scene.actionDescription + " " +
            scene.objectDescriptions.joinToString(" ") + " " + scene.environmentDescription).lowercase()
        val travelDirection = NarrationActionClassifier.travelDirection(prompt, action)
        val indoor = listOf("room", "house", "home", "office", "classroom", "inside", "interior", "stage", "concert", "music venue", "studio", "कमरा", "घर", "रसोई", "मंच").any(prompt::contains)
        val city = listOf("city", "town", "street", "market", "शहर", "सड़क", "बाजार").any(prompt::contains)
        val compositionSeed = (scene.visualPrompt + scene.actionDescription + scene.environmentDescription).hashCode()
        val composition = Math.floorMod(compositionSeed, 5)
        val centerRatio = floatArrayOf(0.44f, 0.50f, 0.56f, 0.41f, 0.59f)[composition]
        val cx = 720f * centerRatio + if (city) 12f else 0f
        val ground = if (indoor) 1280f * 0.88f else 1280f * 0.91f
        val scale = (if (indoor) .88f else 1f) * floatArrayOf(0.94f, 1.00f, 1.07f, 1.03f, 1.03f)[composition]
        val liveMotion = ProceduralMotionEngine.evaluate(action, t, scale, travelDirection = travelDirection)
        val motion = samplePreparedMotion(liveMotion, preparedMotionFrames, t, scale)
        val hip = ground - 92f * scale
        val bodyTop = hip - 158f * scale
        val shoulderY = bodyTop + 52f * scale
        val wave = motion.alternating
        val handY = when (action) {
            13 -> shoulderY + 62f * scale
            14 -> bodyTop + 4f * scale
            15 -> hip - 30f * scale + motion.armLift * 0.18f
            16 -> hip - 8f * scale + motion.armLift * 0.12f
            19 -> bodyTop + 22f * scale + motion.armLift * 0.12f
            20 -> hip + 18f * scale - wave * 8f * scale
            22 -> hip - 28f * scale + wave * 6f * scale
            23 -> bodyTop + 10f * scale
            24 -> hip - 32f * scale + wave * 5f * scale
            25 -> bodyTop + 36f * scale
            26 -> hip - 20f * scale
            33, 34 -> hip - 20f * scale
            35, 36, 37 -> shoulderY + 34f * scale
            70 -> {
                val raw = ((t - .18f) / .48f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (ground - 36f * scale) + ((hip - 42f * scale) - (ground - 36f * scale)) * eased
            }
            71 -> {
                val raw = ((t - .62f) / .34f).coerceIn(0f, 1f)
                val eased = raw * raw * (3f - 2f * raw)
                (hip - 42f * scale) + ((ground - 36f * scale) - (hip - 42f * scale)) * eased
            }
            72 -> hip - 24f * scale
            73 -> shoulderY + 42f * scale + motion.armLift * 0.08f
            74 -> hip - 42f * scale + kotlin.math.sin(t * 4f) * 12f * scale
            else -> shoulderY + 40f * scale
        }
        val handX = if (centerBetweenHands) cx else cx + when (action) {
            14 -> 40f; 15 -> 72f; 16 -> 68f; 19 -> 112f; 20 -> 78f
            22 -> 66f; 23 -> 34f; 24 -> 82f; 25 -> 26f; 26 -> 48f
            70 -> 46f; 71 -> 82f; 72 -> 56f; 73 -> 90f; 74 -> 86f
            33, 34 -> 80f; 35, 36, 37 -> 104f
            else -> 62f
        } * scale
        // Mirror the actor's exact transform order: upper-body lean around
        // the hips, shot zoom around the ground anchor, then root translation.
        // This prevents props from floating away from the wrist during a bend.
        val leanAngle = (motion.torsoLean * 0.16f).coerceIn(-2.5f, 2.5f)
        val radians = Math.toRadians(leanAngle.toDouble())
        val cosA = kotlin.math.cos(radians).toFloat()
        val sinA = kotlin.math.sin(radians).toFloat()
        val dx = handX - cx
        val dy = handY - hip
        val leanedX = cx + dx * cosA - dy * sinA
        val leanedY = hip + dx * sinA + dy * cosA
        val subjectZoom = floatArrayOf(1.02f, 1.10f, 1.16f, 1.06f, 1.12f)[composition]
        val transformedX = cx + (leanedX - cx) * subjectZoom + motion.rootX
        val transformedY = ground + (leanedY - ground) * subjectZoom + motion.rootY
        return transformedX to transformedY
    }


    /** Interpolate prepared motion samples while retaining the action family's semantic type. */
    private fun samplePreparedMotion(
        live: ProceduralMotionEngine.MotionFrame,
        frames: List<PreparedCharacterMotionFrame>,
        progress: Float,
        scale: Float
    ): ProceduralMotionEngine.MotionFrame {
        if (frames.isEmpty()) return live
        val sorted = frames.sortedBy { it.progress }
        val t = progress.coerceIn(0f, 1f)
        val upperIndex = sorted.indexOfFirst { it.progress >= t }.let { if (it < 0) sorted.lastIndex else it }
        val lower = sorted[(upperIndex - 1).coerceAtLeast(0)]
        val upper = sorted[upperIndex]
        val span = (upper.progress - lower.progress).coerceAtLeast(0.0001f)
        val f = ((t - lower.progress) / span).coerceIn(0f, 1f)
        fun mix(a: Float, b: Float) = a + (b - a) * f
        return live.copy(
            rootX = mix(lower.rootX, upper.rootX),
            rootY = mix(lower.rootY, upper.rootY),
            torsoLean = mix(lower.torsoLean, upper.torsoLean),
            bodyBob = mix(lower.bodyBob, upper.bodyBob),
            stride = mix(lower.stride, upper.stride),
            workBend = mix(lower.workBend, upper.workBend),
            armReach = mix(lower.armReach, upper.armReach),
            armLift = mix(lower.armLift, upper.armLift),
            alternating = mix(lower.alternating, upper.alternating),
            footLift = mix(lower.footLift, upper.footLift),
            leftFootOffset = mix(lower.leftFootOffset, upper.leftFootOffset),
            rightFootOffset = mix(lower.rightFootOffset, upper.rightFootOffset),
            leftFootLift = mix(lower.leftFootLift, upper.leftFootLift),
            rightFootLift = mix(lower.rightFootLift, upper.rightFootLift)
        )
    }

    /** Interpolate every prepared 2D joint/contact channel at the requested scene time. */
    private fun samplePreparedJoints(
        frames: List<PreparedCharacterJointFrame>,
        progress: Float
    ): PreparedCharacterJointFrame? {
        if (frames.isEmpty()) return null
        val sorted = frames.sortedBy { it.progress }
        val t = progress.coerceIn(0f, 1f)
        val upperIndex = sorted.indexOfFirst { it.progress >= t }.let { if (it < 0) sorted.lastIndex else it }
        val a = sorted[(upperIndex - 1).coerceAtLeast(0)]
        val b = sorted[upperIndex]
        val span = (b.progress - a.progress).coerceAtLeast(0.0001f)
        val f = ((t - a.progress) / span).coerceIn(0f, 1f)
        fun mix(x: Float, y: Float) = x + (y - x) * f
        return a.copy(
            progress = t,
            leftKneeX = mix(a.leftKneeX, b.leftKneeX), leftKneeY = mix(a.leftKneeY, b.leftKneeY),
            rightKneeX = mix(a.rightKneeX, b.rightKneeX), rightKneeY = mix(a.rightKneeY, b.rightKneeY),
            leftAnkleX = mix(a.leftAnkleX, b.leftAnkleX), leftAnkleY = mix(a.leftAnkleY, b.leftAnkleY),
            rightAnkleX = mix(a.rightAnkleX, b.rightAnkleX), rightAnkleY = mix(a.rightAnkleY, b.rightAnkleY),
            leftElbowX = mix(a.leftElbowX, b.leftElbowX), leftElbowY = mix(a.leftElbowY, b.leftElbowY),
            rightElbowX = mix(a.rightElbowX, b.rightElbowX), rightElbowY = mix(a.rightElbowY, b.rightElbowY),
            leftWristX = mix(a.leftWristX, b.leftWristX), leftWristY = mix(a.leftWristY, b.leftWristY),
            rightWristX = mix(a.rightWristX, b.rightWristX), rightWristY = mix(a.rightWristY, b.rightWristY),
            leftGrip = mix(a.leftGrip, b.leftGrip), rightGrip = mix(a.rightGrip, b.rightGrip),
            leftFingerSpread = mix(a.leftFingerSpread, b.leftFingerSpread),
            rightFingerSpread = mix(a.rightFingerSpread, b.rightFingerSpread),
            leftThumbReach = mix(a.leftThumbReach, b.leftThumbReach),
            rightThumbReach = mix(a.rightThumbReach, b.rightThumbReach),
            leftIndexTipX = mix(a.leftIndexTipX, b.leftIndexTipX),
            leftIndexTipY = mix(a.leftIndexTipY, b.leftIndexTipY),
            rightIndexTipX = mix(a.rightIndexTipX, b.rightIndexTipX),
            rightIndexTipY = mix(a.rightIndexTipY, b.rightIndexTipY),
            leftThumbTipX = mix(a.leftThumbTipX, b.leftThumbTipX),
            leftThumbTipY = mix(a.leftThumbTipY, b.leftThumbTipY),
            rightThumbTipX = mix(a.rightThumbTipX, b.rightThumbTipX),
            rightThumbTipY = mix(a.rightThumbTipY, b.rightThumbTipY),
            leftHeelStrike = mix(a.leftHeelStrike, b.leftHeelStrike),
            rightHeelStrike = mix(a.rightHeelStrike, b.rightHeelStrike),
            leftFootPlant = mix(a.leftFootPlant, b.leftFootPlant),
            rightFootPlant = mix(a.rightFootPlant, b.rightFootPlant)
        )
    }

}