package com.myspace.app.media

import com.myspace.app.domain.Scene

/** Stable identity seeds only; vector assets are generated and stored per scene. */
internal object StoryVisualIdentity {
    fun characterKey(scene: Scene): String {
        val description = scene.subjectDescription.trim().lowercase().replace(Regex("\\s+"), " ")
        return if (description.isNotBlank()) description else "seed:${scene.characterSeed}"
    }

    fun characterSeed(scene: Scene): Int = characterKey(scene).hashCode()

    fun environmentSeed(description: String, environmentType: String, isNight: Boolean): Int {
        val key = description.trim().lowercase().replace(Regex("\\s+"), " ")
            .ifBlank { "$environmentType|night:$isNight" }
        return key.hashCode()
    }
}
