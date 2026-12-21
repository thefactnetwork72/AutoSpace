package com.myspace.app.media

/**
 * Text-front-end compatibility layer for Kitten TTS 2 Nano phonemizer v1.
 *
 * The native eSpeak-NG G2P bridge supplies IPA. This class applies Kitten's
 * documented v1 post-processing and maps Unicode code points (not UTF-16
 * chars) to the exact downloaded model vocabulary. It never silently drops
 * unknown phonemes.
 */
internal object KittenHindiPhonemizer {
    private val replacements = listOf(
        "a^ɪ" to "I",
        "a^ʊ" to "W",
        "d^z" to "ʣ",
        "d^ʒ" to "ʤ",
        "e^ɪ" to "A",
        "o^ʊ" to "O",
        "ə^ʊ" to "Q",
        "s^s" to "S",
        "t^s" to "ʦ",
        "t^ʃ" to "ʧ",
        "ɔ^ɪ" to "Y"
    )

    private val folds = mapOf(
        "\u032a" to "",
        "\u0329" to "",
        "\u030d" to "",
        "\u032f" to "",
        "\u026d" to "l",
        "\u026b" to "l",
        "\u0275" to "ø",
        "\u03b5" to "ɛ",
        "\u0005" to "",
        "\u0006" to "",
        "\u0007" to "",
        "\u0008" to "",
        "{" to "",
        "}" to "",
        "[" to "",
        "]" to "",
        "¿" to "",
        "¡" to "",
        "\u202f" to " "
    )

    /** Apply KittenML's espeak G2P v1 IPA cleanup rules. */
    fun normalizeEspeakOutput(raw: String): String {
        var value = raw
            .replace('«', '“')
            .replace('»', '”')
            .replace('(', '«')
            .replace(')', '»')
        replacements.forEach { (source, target) -> value = value.replace(source, target) }
        value = value.replace("^", "").replace("-", "")
        folds.forEach { (source, target) -> value = value.replace(source, target) }
        return value.replace('«', '(').replace('»', ')').trim()
    }

    /**
     * Convert IPA to model token IDs using Unicode code points.
     * Unknown symbols are errors; silently dropping one changes pronunciation.
     */
    fun toTokenIds(phonemes: String, vocabulary: Map<String, Int>): List<Int> {
        val ids = ArrayList<Int>()
        var offset = 0
        while (offset < phonemes.length) {
            val codePoint = phonemes.codePointAt(offset)
            val symbol = String(Character.toChars(codePoint))
            val id = vocabulary[symbol]
                ?: error("Hindi phoneme '$symbol' is not present in the Kitten model vocabulary.")
            ids += id
            offset += Character.charCount(codePoint)
        }
        return ids
    }
}
