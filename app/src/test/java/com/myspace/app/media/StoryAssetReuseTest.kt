package com.myspace.app.media

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryAssetReuseTest {
    @Test
    fun identicalAssetsAcrossScenesResolveToOneSharedFile() {
        val root = Files.createTempDirectory("story-assets").toFile()
        val store = StoryAssetStore(root)
        val first = store.store("boy-head", "<svg><circle/></svg>")
        val second = store.store("boy-head", "<svg><circle/></svg>")
        val sameArtworkDifferentLayerId = store.store("other-head", "<svg><circle/></svg>")

        assertEquals(first.file.canonicalFile, second.file.canonicalFile)
        assertEquals(first.file.canonicalFile, sameArtworkDifferentLayerId.file.canonicalFile)
        assertTrue(first.file.isFile)
    }

    @Test
    fun sameAssetIdentityCannotSilentlyChangeItsVisualDesign() {
        val store = StoryAssetStore(Files.createTempDirectory("story-assets").toFile())
        store.store("recurring-character", "<svg><circle/></svg>")
        val error = runCatching { store.store("recurring-character", "<svg><rect/></svg>") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("changed between scenes"))
    }

    @Test
    fun characterIdentityIgnoresSceneActionWording() {
        val a = com.myspace.app.domain.Scene(1, "Boy walks", "", 6, characterSeed = 1, subjectDescription = "A boy in a red shirt")
        val b = com.myspace.app.domain.Scene(2, "Boy runs", "", 6, characterSeed = 99, subjectDescription = " A BOY   IN A RED SHIRT ")
        assertEquals(StoryAssetIdentity.characterSeed(a), StoryAssetIdentity.characterSeed(b))
    }

    @Test
    fun environmentIdentityIsStableAcrossEquivalentDescriptions() {
        assertEquals(
            StoryAssetIdentity.environmentSeed("Dense green jungle", "nature", false),
            StoryAssetIdentity.environmentSeed(" dense   green JUNGLE ", "nature", false)
        )
        assertNotEquals(
            StoryAssetIdentity.environmentSeed("Dense green jungle", "nature", false),
            StoryAssetIdentity.environmentSeed("Snowy mountain", "nature", false)
        )
    }
}
