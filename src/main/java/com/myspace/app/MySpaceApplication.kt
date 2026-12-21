package com.myspace.app

import android.app.Application
import java.io.File
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MySpaceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Remove the previously downloaded offline TTS model and phonemizer data after upgrade.
        deleteRecursively(File(filesDir, "tts/kitten-hi"))
        deleteRecursively(File(filesDir, "espeak-ng-data"))
    }

    private fun deleteRecursively(directory: File) {
        if (directory.exists()) directory.deleteRecursively()
    }
}
