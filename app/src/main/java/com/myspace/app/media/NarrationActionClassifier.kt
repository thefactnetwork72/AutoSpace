package com.myspace.app.media

/**
 * Converts a scene's narrated/action-description verb into the action grammar
 * already implemented by the 2D renderer. Keep this decision in preparation so
 * preview and final rendering cannot silently choose different actions.
 */
internal object NarrationActionClassifier {
    /**
     * Narration is authoritative. Descriptive metadata is only a fallback when
     * the spoken line contains no recognized action; visual prompts must never
     * override an action actually spoken by the narrator.
     */
    fun classifySceneAction(narration: String, actionDescription: String, visualPrompt: String): Int {
        val narratedAction = classify(narration)
        if (narratedAction != 0) return narratedAction
        val describedAction = classify(actionDescription)
        if (describedAction != 0) return describedAction
        return classify(visualPrompt)
    }

    fun classify(text: String): Int {
        val value = text.lowercase()
        fun has(vararg phrases: String) = phrases.any(value::contains)
        return when {
            has("sitting", "sit down", "seated", "बैठा", "बैठी", "बैठकर", "बैठ रहा", "बैठ रही") -> 3
            has("running", "run ", "sprint", "दौड़", "भाग रहा", "भाग रही", "भागकर") -> 2
            has("climbing a ladder", "सीढ़ी पर चढ़", "ladder climbing") -> 61
            has("climbing", "climb", "चढ़") -> 28
            has("jumping", "jump", "leap", "कूद", "छलांग") -> 27
            has("crawling", "crawl", "रेंग") -> 29
            has("cycling", "cycle", "pedal", "साइकिल") -> 30
            has("swimming", "swim", "तैर") -> 31
            has("driving", "drive", "steer", "गाड़ी चला") -> 32
            has("pushing", "push", "धक्का") -> 33
            has("pulling", "pull", "खींच") -> 34
            has("throwing", "throw", "फेंक") -> 35
            has("catching", "catch", "पकड़") -> 36
            has("kicking", "kick", "लात मार") -> 37
            has("picking up", "picks up", "pick up", "उठाकर", "उठा रहा", "उठा रही", "उठाता", "उठाती") -> 70
            has("putting down", "put down", "lowering", "नीचे रख", "नीचे उतार") -> 71
            has("carrying a box", "carrying a bag", "carrying luggage", "बक्सा लेकर", "डिब्बा लेकर", "सामान लेकर") -> 26
            has("walking", "walk ", "walks", "stroll", "टहल", "चल रहा", "चल रही", "चलते हुए", "चलकर", "चल पड़ा", "चल पड़ी", "आगे बढ़ रहा", "आगे बढ़ रही") -> 1
            has("cooking", "cook ", "stirring", "खाना बना", "खाना पक", "रसोई", "पका रहा", "पका रही", "परोस") -> 15
            has("gardening", "watering plants", "planting", "बागवानी", "पौधे लगा", "पानी दे रहा", "पानी दे रही", "बीज बो") -> 16
            has("painting", "paintbrush", "drawing a picture", "चित्र बना", "रंग भर", "ब्रश चला") -> 19
            has("cleaning", "sweeping", "mopping", "dusting", "झाड़ू", "पोछा", "बर्तन धो", "कपड़े धो") -> 20
            has("exercise", "workout", "push-up", "doing yoga", "व्यायाम", "कसरत", "पुशअप", "योगासन") -> 21
            has("playing guitar", "playing music", "singing", "drumming", "playing piano", "गिटार", "संगीत बजा", "गाना गा") -> 22
            has("reading", "read a book", "studying", "पढ़ रहा", "पढ़ रही", "किताब पढ़", "पढ़ाई") -> 13
            has("phone", "calling", "talking on", "मोबाइल पर", "फोन पर", "कॉल कर", "बात कर रहा", "बात कर रही") -> 14
            has("eating", "drinking", "having tea", "taking a bite", "खाना खा", "चाय पी", "पानी पी", "निवाला") -> 25
            has("sleeping", "lying down", "resting", "सो रहा", "सो रही", "आराम कर रहा", "आराम कर रही") -> 18
            has("dancing", "dance", "नाच", "नृत्य", "थिरक") -> 12
            has("greeting", "greet", "wave", "hello", "नमस्ते", "सलाम", "हाथ हिला") -> 7
            has("hugging", "hug", "गले लगा") -> 40
            has("handshake", "shaking hands", "हाथ मिला") -> 41
            has("bowing", "bow", "झुककर अभिवादन") -> 38
            has("reaching", "reach", "grabbing", "grab", "पकड़ने के लिए हाथ बढ़ा", "हाथ बढ़ाकर") -> 8
            else -> 0
        }
    }


    /**
     * Resolve the screen-space direction of a pushed or pulled prop.
     * Explicit left/right wording wins; otherwise preserve the action's
     * conventional direction (push right, pull left).
     */
    fun propTravelDirection(text: String, actionId: Int): Float {
        if (actionId !in setOf(33, 34)) return 0f
        val value = text.lowercase()
        return when {
            listOf(
                "to the left", "toward the left", "towards the left", "moves left",
                "moving left", "leftward", "on the left", "बाईं ओर", "बाईं तरफ",
                "बाएं तरफ", "बायीं ओर", "बायीं तरफ"
            ).any(value::contains) -> -1f
            listOf(
                "to the right", "toward the right", "towards the right", "moves right",
                "moving right", "rightward", "on the right", "दाईं ओर", "दाईं तरफ",
                "दाएं तरफ", "दायीं ओर", "दायीं तरफ"
            ).any(value::contains) -> 1f
            else -> if (actionId == 33) 1f else -1f
        }
    }

    fun travelDirection(text: String, actionId: Int): Float {
        if (actionId !in setOf(1, 2)) return 0f
        val value = text.lowercase()
        return when {
            listOf(
                "to the left", "toward the left", "towards the left", "moves left",
                "moving left", "leftward", "बाईं ओर", "बाईं तरफ", "बाएं तरफ", "बायीं ओर", "बायीं तरफ"
            ).any(value::contains) -> -1f
            listOf(
                "to the right", "toward the right", "towards the right", "moves right",
                "moving right", "rightward", "दाईं ओर", "दाईं तरफ", "दाएं तरफ", "दायीं ओर", "दायीं तरफ"
            ).any(value::contains) -> 1f
            listOf("backward", "backwards", "पीछे की ओर", "पीछे की तरफ").any(value::contains) -> -1f
            else -> 1f
        }
    }
}
