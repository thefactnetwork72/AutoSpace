package com.myspace.app.media

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Persistent diagnostic log shared by generation and rendering.
 * The UI keeps a recent in-memory view; this file preserves the full run history.
 */
object DiagnosticLogStore {
    private const val TAG = "AutoSpaceDiagnostics"
    private const val MAX_BYTES = 2L * 1024L * 1024L

    fun append(context: Context, message: String) {
        runCatching {
            val directory = File(context.filesDir, "diagnostics")
            if (!directory.exists()) directory.mkdirs()
            val file = File(directory, "autospace-diagnostics.log")
            if (file.exists() && file.length() > MAX_BYTES) {
                val previous = File(directory, "autospace-diagnostics.previous.log")
                if (previous.exists()) previous.delete()
                file.renameTo(previous)
            }
            val line = "[${System.currentTimeMillis()}] ${message.take(1600)}"
            file.appendText(line + "\\n", Charsets.UTF_8)
            when {
                message.contains("[ERROR]", true) || message.contains("[INVALID]", true) -> Log.e(TAG, message)
                message.contains("[WARNING]", true) || message.contains("[MISSING]", true) ||
                    message.contains("[UNSUPPORTED]", true) || message.contains("[SKIPPED]", true) -> Log.w(TAG, message)
                else -> Log.i(TAG, message)
            }
        }
    }

    fun file(context: Context): File = File(context.filesDir, "diagnostics/autospace-diagnostics.log")
}
