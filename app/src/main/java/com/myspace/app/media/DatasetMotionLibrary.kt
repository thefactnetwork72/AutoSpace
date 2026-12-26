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
        // Core locomotion must resolve directly during preparation, including Hindi narration.
        Profile(1, "walk", listOf(
            "walk", "walking", "walk through", "walking through", "stroll", "strolling",
            "टहल", "टहल रहा", "टहल रही", "टहलते हुए", "टहलने", "चल रहा", "चल रही",
            "चलते हुए", "चलकर", "चल पड़ा", "चल पड़ी", "पैदल चल"
        ), emptyList(), .5f, .72f, 0f, 230f),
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
        Profile(20, "wipe", listOf("wipe", "wiping", "पोंछ रहा", "पोंछ रही", "साफ कर रहा", "साफ कर रही", "पोछा"), listOf("sponge", "cloth", "surface", "table", "कपड़ा", "स्पंज", "मेज"), .56f, .80f, 17f),
        // Additional action-specific profiles for the existing 2D rig grammars.
        Profile(13, "read", listOf("reading", "read a book", "studying", "पढ़ रहा", "पढ़ रही", "किताब पढ़"), listOf("book", "notebook", "किताब", "कॉपी"), .48f, .42f, 3f),
        Profile(14, "phone", listOf("talking on phone", "phone call", "calling", "मोबाइल पर बात", "फोन पर बात", "कॉल कर"), listOf("phone", "mobile", "smartphone", "मोबाइल"), .54f, .70f, 5f),
        Profile(16, "garden", listOf("gardening", "watering plants", "planting seeds", "pruning", "weeding", "बागवानी", "पौधों में पानी", "बीज बो", "पौधा लगा"), listOf("plant", "flower", "watering can", "seed", "पौधा", "फूल", "गमला"), .62f, .78f, 14f),
        Profile(17, "ball sport", listOf("dribbling", "batting", "shooting a ball", "hitting a ball", "playing cricket", "playing football", "गेंद खेल", "बल्लेबाजी"), listOf("ball", "bat", "cricket", "football", "basketball", "गेंद", "बल्ला"), .60f, .86f, 20f),
        Profile(18, "sleep", listOf("sleeping", "falling asleep", "lying down", "resting", "सो रहा", "सो रही", "नींद में"), listOf("bed", "pillow", "blanket", "बिस्तर", "तकिया"), .50f, .20f, 2f),
        Profile(19, "paint", listOf("painting", "sketching", "coloring", "drawing a picture", "चित्र बना", "रंग भर", "पेंट कर"), listOf("paintbrush", "brush", "canvas", "pencil", "रंग", "ब्रश", "कैनवास"), .58f, .76f, 13f),
        Profile(21, "exercise", listOf("workout", "push-up", "pushups", "lifting weights", "squatting", "stretching", "doing yoga", "व्यायाम", "कसरत", "पुशअप", "वजन उठा"), listOf("dumbbell", "mat", "weights", "barbell", "डम्बल", "चटाई"), .56f, .84f, 18f),
        Profile(22, "instrument", listOf("playing piano", "playing keyboard", "playing tabla", "playing flute", "playing violin", "playing guitar", "drumming", "पियानो बजा", "तबला बजा", "बांसुरी बजा", "गिटार बजा"), listOf("piano", "keyboard", "tabla", "flute", "bansuri", "guitar", "violin", "पियानो", "तबला", "बांसुरी"), .62f, .88f, 19f),
        Profile(23, "photograph", listOf("taking a photo", "photographing", "filming", "recording a video", "फोटो खींच", "तस्वीर ले", "वीडियो रिकॉर्ड"), listOf("camera", "phone", "tripod", "कैमरा", "मोबाइल"), .52f, .74f, 8f),
        Profile(24, "shopping", listOf("shopping", "buying groceries", "picking items", "paying at a counter", "खरीदारी", "सामान खरीद"), listOf("basket", "shopping bag", "cart", "counter", "टोकरी", "थैला", "ट्रॉली"), .64f, .82f, 12f),
        Profile(26, "carry", listOf("carrying a box", "carrying luggage", "carrying a bag", "lifting a heavy object", "moving furniture", "सामान उठा", "बक्सा उठा", "बैग लेकर चल"), listOf("box", "bag", "suitcase", "luggage", "furniture", "डिब्बा", "बैग"), .58f, .90f, 16f),
        Profile(27, "jump", listOf("jumping", "leaping", "long jump", "कूद रहा", "कूद रही", "छलांग लगा"), listOf("hurdle", "gap", "puddle", "रस्सी", "बाधा"), .56f, .90f, 22f),
        Profile(28, "climb", listOf("climbing", "climbing a ladder", "climbing a tree", "चढ़ रहा", "चढ़ रही", "सीढ़ी चढ़", "पहाड़ चढ़"), listOf("ladder", "tree", "rope", "mountain", "सीढ़ी", "पेड़", "पहाड़"), .64f, .96f, 24f),
        Profile(29, "crawl", listOf("crawling", "crawl under", "रेंग रहा", "रेंग रही", "घुटनों के बल चल"), listOf("floor", "tunnel", "mat", "फर्श", "सुरंग"), .50f, .72f, 12f),
        Profile(30, "cycle", listOf("cycling", "riding a bicycle", "pedaling", "साइकिल चला", "पैडल मार"), listOf("bicycle", "bike", "cycle", "साइकिल", "पैडल"), .58f, .86f, 20f),
        Profile(31, "swim", listOf("swimming", "swim across", "तैर रहा", "तैर रही", "तैरकर"), listOf("pool", "water", "lake", "river", "पूल", "पानी"), .54f, .82f, 18f),
        Profile(33, "push", listOf("pushing", "push a cart", "धक्का दे", "धकेल रहा", "धकेल रही"), listOf("cart", "trolley", "door", "box", "गाड़ी", "ट्रॉली", "डिब्बा"), .60f, .92f, 19f),
        Profile(34, "pull", listOf("pulling", "pull a rope", "खींच रहा", "खींच रही", "रस्सी खींच"), listOf("rope", "cart", "drawer", "bucket", "रस्सी", "बाल्टी"), .60f, .92f, 19f),
        Profile(35, "throw", listOf("throwing", "throw a ball", "फेंक रहा", "फेंक रही", "गेंद फेंक"), listOf("ball", "frisbee", "stone", "गेंद", "फ्रिस्बी"), .62f, .96f, 25f),
        Profile(36, "catch", listOf("catching", "catch a ball", "पकड़ रहा", "पकड़ रही", "गेंद पकड़"), listOf("ball", "frisbee", "object", "गेंद"), .66f, .92f, 20f),
        Profile(37, "kick", listOf("kicking", "kick a ball", "लात मार", "गेंद को किक"), listOf("ball", "football", "गेंद", "फुटबॉल"), .62f, .94f, 24f),
        Profile(40, "hug", listOf("hugging", "hug a friend", "गले लगा", "आलिंगन"), listOf("person", "friend", "child", "दोस्त", "बच्चा"), .60f, .82f, 8f),
        Profile(41, "handshake", listOf("handshake", "shaking hands", "हाथ मिलाया", "हाथ मिला"), listOf("person", "partner", "friend", "व्यक्ति", "दोस्त"), .62f, .76f, 7f)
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
