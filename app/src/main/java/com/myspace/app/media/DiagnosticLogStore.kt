package com.myspace.app.media

import android.content.Context
import android.util.Log
import java.io.File

/**
 * Persistent issue-only diagnostics shared by generation and rendering.
 */
object DiagnosticLogStore {
    private const val TAG = "AutoSpaceDiagnostics"
    private const val MAX_BYTES = 2L * 1024L * 1024L

    private fun isIssue(message: String): Boolean {
        val value = message.lowercase()
        val markers = listOf("[missing]", "[invalid]", "[unsupported]", "[error]", "[failed]", "[skipped]", "[warning]")
        val phrases = listOf("generation error", "render error", "render blocked", "exception:", " failed", "failure:", "missing ", "invalid ", "unsupported ", "skipped ")
        return markers.any(value::contains) || phrases.any(value::contains)
    }

    fun read(context: Context, limit: Int = 250): List<String> = runCatching {
        val directory = File(context.filesDir, "diagnostics")
        val files = listOf(File(directory, "autospace-diagnostics.previous.log"), File(directory, "autospace-diagnostics.log"))
        files.flatMap { file ->
            if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
        }.filter(::isIssue).takeLast(limit)
    }.getOrDefault(emptyList())

    fun append(context: Context, message: String) {
        if (!isIssue(message)) return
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
                message.contains("[ERROR]", true) || message.contains("[INVALID]", true) || message.contains(" failed", true) -> Log.e(TAG, message)
                else -> Log.w(TAG, message)
            }
        }
    }
}
