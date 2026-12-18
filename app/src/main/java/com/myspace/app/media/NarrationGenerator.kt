package com.myspace.app.media

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Singleton
class NarrationGenerator @Inject constructor() {
    suspend fun create(context: Context, text: String, output: File, languageTag: String): File =
        withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            var engine: TextToSpeech? = null
            val utteranceId = UUID.randomUUID().toString()
            engine = TextToSpeech(context) { status ->
                if (status != TextToSpeech.SUCCESS) {
                    engine?.shutdown()
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Text-to-speech initialization failed."))
                    return@TextToSpeech
                }
                val tts = engine ?: return@TextToSpeech
                val narrationLocale = Locale.forLanguageTag(languageTag)
                val languageStatus = tts.setLanguage(narrationLocale)
                if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                    languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts.shutdown()
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("The selected $languageTag voice is not installed. Install its voice data in Android Text-to-Speech settings."))
                    return@TextToSpeech
                }
                tts.setSpeechRate(1.0f)
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) = Unit
                    override fun onDone(id: String?) {
                        tts.shutdown()
                        if (continuation.isActive) continuation.resume(output)
                    }
                    @Deprecated("Deprecated in Android")
                    override fun onError(id: String?) {
                        tts.shutdown()
                        if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Narration generation failed."))
                    }
                    override fun onError(id: String?, errorCode: Int) {
                        tts.shutdown()
                        if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Narration generation failed ($errorCode)."))
                    }
                })
                output.parentFile?.mkdirs()
                val result = tts.synthesizeToFile(text, Bundle(), output, utteranceId)
                if (result == TextToSpeech.ERROR) {
                    tts.shutdown()
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Could not synthesize narration audio."))
                }
            }
            continuation.invokeOnCancellation { engine?.shutdown() }
        }
        }
}
