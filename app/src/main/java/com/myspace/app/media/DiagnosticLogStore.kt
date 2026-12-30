package com.myspace.app.media

import android.content.Context
import android.util.Log

/**
 * In-memory, issue-only diagnostics for the current app process.
 *
 * Historical diagnostic files are intentionally neither read nor written.
 * The list starts empty on every fresh app process.
 */
object DiagnosticLogStore {
    private const val TAG = "AutoSpaceDiagnostics"
    private const val MAX_ENTRIES = 250
    private val sessionEntries = mutableListOf<String>()

    private fun isIssue(message: String): Boolean {
        val value = message.lowercase()
        val markers = listOf("[missing]", "[invalid]", "[unsupported]", "[error]", "[failed]", "[skipped]", "[warning]")
        val phrases = listOf("generation error", "render error", "render blocked", "exception:", " failed", "failure:", "missing ", "invalid ", "unsupported ", "skipped ")
        return markers.any(value::contains) || phrases.any(value::contains)
    }

    @Synchronized
    fun read(context: Context, limit: Int = MAX_ENTRIES): List<String> =
        sessionEntries.takeLast(limit.coerceAtLeast(0)).toList()

    @Synchronized
    fun append(context: Context, message: String) {
        if (!isIssue(message)) return
        val line = "[${System.currentTimeMillis()}] ${message.take(1600)}"
        sessionEntries.add(line)
        if (sessionEntries.size > MAX_ENTRIES) {
            sessionEntries.subList(0, sessionEntries.size - MAX_ENTRIES).clear()
        }
        when {
            message.contains("[ERROR]", true) || message.contains("[INVALID]", true) || message.contains(" failed", true) ->
                Log.e(TAG, message)
            else -> Log.w(TAG, message)
        }
    }
}
