package com.myspace.app.media

/**
 * Compact 2D action/contact profiles adapted from the CC0 annotations of the
 * KIT Bimanual Actions Dataset. This is a runtime taxonomy, not redistributed
 * source footage or raw pose recordings. Curves are rendered by our 2D Canvas rig.
 */
internal object DatasetMotionLibrary {
    data class Profile(
        val actionId: Int,
        val name: String,
        val aliases: List<String>,
        val objectHints: List<String>,
        val contactPhase: Float,
        val reach: Float,
        val toolAmplitude: Float,
        val rootTravel: Float = 0f
    )

    // KIT CC0 action labels: approach, retreat, lift, place, hold, pour,
    // cut, hammer, saw, stir, screw, drink and wipe (idle intentionally omitted).
    private val profiles = listOf(
        Profile(68, "approach", listOf("approach", "approaching", "पास जाना", "करीब जाना"), listOf("object", "वस्तु"), .62f, .82f, 5f, 105f),
        Profile(69, "retreat", listOf("retreat", "retreating", "पीछे हट", "दूर हट"), listOf("object", "वस्तु"), .38f, .34f, 3f, 85f),
        Profile(70, "lift", listOf("lift", "lifting", "उठा रहा", "उठा रही", "उठाया", "उठाना"), listOf("box", "cup", "bottle", "basket", "bag", "डिब्बा", "गिलास", "बोतल"), .58f, .92f, 16f),
        Profile(71, "place", listOf("place", "placing", "put down", "रख रहा", "रख रही", "रख दिया", "नीचे रखा"), listOf("box", "cup", "bottle", "basket", "bag", "डिब्बा", "गिलास", "बोतल"), .72f, .78f, 9f),
        Profile(72, "hold", listOf("hold", "holding", "पकड़े हुए", "थामे", "थामकर", "पकड़कर"), listOf("cup", "bottle", "tool", "book", "phone", "गिलास", "बोतल", "किताब", "फोन"), .52f, .68f, 2f),
        Profile(73, "pour", listOf("pour", "pouring", "डाल रहा", "डाल रही", "उंडेल", "पानी डाल"), listOf("bottle", "cup", "glass", "jug", "water", "बोतल", "गिलास", "पानी"), .66f, .88f, 18f),
        Profile(49, "cut", listOf("cut", "cutting", "chop", "chopping", "काट रहा", "काट रही", "सब्जी काट"), listOf("knife", "cutting board", "vegetable", "knife", "चाकू", "सब्जी"), .62f, .82f, 22f),
        Profile(50, "hammer", listOf("hammer", "hammering", "कील ठोक", "हथौड़ा मार"), listOf("hammer", "nail", "wood", "हथौड़ा", "कील", "लकड़ी"), .58f, .78f, 25f),
        Profile(51, "saw", listOf("saw", "sawing", "आरी चला", "लकड़ी काट"), listOf("saw", "wood", "आरी", "लकड़ी"), .55f, .84f, 20f),
        Profile(15, "stir", listOf("stir", "stirring", "mix", "mixing", "चलाता", "चलाती", "घोल", "हिलाता"), listOf("spoon", "whisk", "bowl", "pot", "चम्मच", "कटोरा", "बर्तन"), .52f, .62f, 12f),
        Profile(74, "screw", listOf("screw", "screwing", "tighten screw", "पेचकस", "स्क्रू कस"), listOf("screwdriver", "screw", "पेचकस", "स्क्रू"), .60f, .74f, 13f),
        Profile(25, "drink", listOf("drink", "drinking", "sip", "sipping", "पी रहा", "पी रही", "चाय पी", "पानी पी"), listOf("cup", "bottle", "glass", "गिलास", "बोतल", "कप"), .70f, .90f, 8f),
        Profile(20, "wipe", listOf("wipe", "wiping", "पोंछ रहा", "पोंछ रही", "साफ कर रहा", "साफ कर रही", "पोछा"), listOf("sponge", "cloth", "surface", "table", "कपड़ा", "स्पंज", "मेज"), .56f, .80f, 17f)
    )

    fun resolve(text: String): Profile? {
        val value = text.lowercase()
        // Prefer the most specific action phrase. English aliases use token
        // boundaries so words such as "household" cannot accidentally match
        // the action "hold"; Hindi aliases retain phrase matching.
        return profiles.mapNotNull { profile ->
            val matchedAlias = profile.aliases
                .filter { alias ->
                    if (alias.any { it in 'a'..'z' }) {
                        Regex("(?<![a-z])${Regex.escape(alias)}(?:ing|ed|s)?(?![a-z])")
                            .containsMatchIn(value)
                    } else {
                        value.contains(alias)
                    }
                }
                .maxByOrNull { it.length }
            matchedAlias?.let { profile to it.length }
        }.maxByOrNull { it.second }?.first
    }

    fun profileFor(actionId: Int): Profile? = profiles.firstOrNull { it.actionId == actionId }

    fun allProfiles(): List<Profile> = profiles
}
