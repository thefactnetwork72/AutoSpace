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
    val characterSeed: Int = 0
)

@Serializable
data class StoryProject(
    val title: String,
    val story: String,
    val scenes: List<Scene>,
    val createdAt: Long = System.currentTimeMillis(),
    val videoPath: String? = null
)

enum class GenerationStep(val label: String) {
    IDLE("Ready"),
    WRITING("Writing story"),
    SCENES("Creating scenes"),
    IMAGES("Generating images"),
    NARRATION("Creating narration"),
    RENDERING("Rendering video"),
    COMPLETE("Complete")
}

enum class VideoRatio(val width: Int, val height: Int, val label: String) {
    PORTRAIT(1080, 1920, "9:16"),
    SQUARE(1080, 1080, "1:1"),
    LANDSCAPE(1920, 1080, "16:9")
}
