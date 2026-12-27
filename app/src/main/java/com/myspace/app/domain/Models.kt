package com.myspace.app.domain

import kotlinx.serialization.Serializable

@Serializable
enum class StoryType { MOTIVATIONAL, EMOTIONAL, EDUCATIONAL }

enum class AudioLanguage(val label: String, val localeTag: String) {
    HINDI("Hindi", "hi-IN"),
    ENGLISH("English", "en-US")
}

@Serializable
data class Scene(
    val id: Int,
    val narration: String,
    val visualPrompt: String,
    val durationSec: Int,
    val imagePath: String? = null,
    val isFallbackImage: Boolean = false,
    val imageAttribution: String? = null,
    val imageAttributionUrl: String? = null,
    val characterSeed: Int = 0,
    val subjectDescription: String = "",
    val actionDescription: String = "",
    val objectDescriptions: List<String> = emptyList(),
    val environmentDescription: String = ""
)

@Serializable
data class StoryProject(
    val title: String,
    val story: String,
    val scenes: List<Scene>,
    val createdAt: Long = System.currentTimeMillis(),
    val videoPath: String? = null,
    val visualDesignPath: String? = null
)

enum class GenerationStep(val label: String) {
    IDLE("Ready"),
    WRITING("Writing story"),
    SCENES("Creating scenes"),
    IMAGES("Preparing 2D animation"),
    NARRATION("Creating narration"),
    RENDERING("Rendering video"),
    COMPLETE("Complete"),
    ERROR("Error")
}

enum class VideoFrameRate(val fps: Int, val label: String) { FPS_25(25, "25 FPS"), FPS_30(30, "30 FPS") }

enum class VideoQuality(val shortSide: Int, val label: String) { P360(360, "360p"), P480(480, "480p"), P720(720, "720p") }

enum class VideoRatio(val width: Int, val height: Int, val label: String) {
    PORTRAIT(1080, 1920, "9:16"),
    SQUARE(1080, 1080, "1:1"),
    LANDSCAPE(1920, 1080, "16:9")
}
