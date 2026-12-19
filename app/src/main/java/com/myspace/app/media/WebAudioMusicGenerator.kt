package com.myspace.app.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.util.Base64
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Generates original, royalty-free ambient music with the Web Audio API.
 * The page is static and local; no remote scripts, endpoints, or API keys are used.
 */
class WebAudioMusicGenerator {
    suspend fun generate(context: Context): File = suspendCancellableCoroutine { continuation ->
        val main = Handler(Looper.getMainLooper())
        val output = File(context.cacheDir, "autospace_web_audio_${System.currentTimeMillis()}.wav")
        var webView: WebView? = null
        var finished = false

        fun cleanup() {
            webView?.let { view ->
                view.stopLoading()
                view.removeJavascriptInterface("AutoSpaceMusic")
                view.destroy()
            }
            webView = null
        }
        fun fail(error: Throwable) {
            if (finished) return
            finished = true
            cleanup()
            if (continuation.isActive) continuation.resumeWithException(error)
        }
        fun succeed(base64: String) {
            if (finished) return
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                require(bytes.size >= 44 && String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
                    "Web Audio returned an invalid WAV file."
                }
                output.writeBytes(bytes)
                finished = true
                cleanup()
                if (continuation.isActive) continuation.resume(output)
            } catch (error: Exception) {
                fail(error)
            }
        }

        val timeout = Runnable { fail(IllegalStateException("Web Audio music generation timed out. Please retry.")) }
        main.postDelayed(timeout, 45_000L)
        continuation.invokeOnCancellation {
            main.removeCallbacks(timeout)
            main.post { cleanup(); output.delete() }
        }

        main.post {
            if (!continuation.isActive || finished) return@post
            try {
                val view = WebView(context.applicationContext)
                webView = view
                view.settings.javaScriptEnabled = true
                view.settings.domStorageEnabled = false
                view.settings.allowFileAccess = false
                view.settings.allowContentAccess = false
                view.settings.allowFileAccessFromFileURLs = false
                view.settings.allowUniversalAccessFromFileURLs = false
                view.webChromeClient = WebChromeClient()
                view.addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onSuccess(data: String) {
                        main.post { main.removeCallbacks(timeout); succeed(data) }
                    }
                    @JavascriptInterface
                    fun onError(message: String) {
                        main.post { main.removeCallbacks(timeout); fail(IllegalStateException("Web Audio: $message")) }
                    }
                }, "AutoSpaceMusic")
                view.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String) {
                        view.evaluateJavascript("generateMusic()", null)
                    }
                }
                view.loadDataWithBaseURL(
                    "https://autospace.local/",
                    HTML,
                    "text/html",
                    "UTF-8",
                    null
                )
            } catch (error: Exception) {
                main.removeCallbacks(timeout)
                fail(error)
            }
        }
    }

    private companion object {
        val HTML = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline';">
            </head><body><script>
            async function generateMusic() {
              try {
                const rate = 22050, seconds = 30;
                const ctx = new OfflineAudioContext(1, rate * seconds, rate);
                const master = ctx.createGain(); master.gain.value = 0.20; master.connect(ctx.destination);
                const filter = ctx.createBiquadFilter(); filter.type = 'lowpass'; filter.frequency.value = 1400; filter.connect(master);
                const notes = [130.81,164.81,196.00,164.81,146.83,174.61,220.00,174.61];
                for (let i=0;i<notes.length;i++) {
                  const osc = ctx.createOscillator(), gain = ctx.createGain();
                  osc.type = 'sine'; osc.frequency.value = notes[i];
                  const start = i * 3.75;
                  gain.gain.setValueAtTime(0.0001,start);
                  gain.gain.linearRampToValueAtTime(0.10,start+0.8);
                  gain.gain.setValueAtTime(0.10,start+2.7);
                  gain.gain.linearRampToValueAtTime(0.0001,start+3.7);
                  osc.connect(gain); gain.connect(filter);
                  osc.start(start); osc.stop(Math.min(seconds,start+3.74));
                }
                const rendered = await ctx.startRendering();
                const samples = rendered.getChannelData(0);
                const buffer = new ArrayBuffer(44 + samples.length * 2), view = new DataView(buffer);
                const put = (o,s) => { for(let i=0;i<s.length;i++) view.setUint8(o+i,s.charCodeAt(i)); };
                put(0,'RIFF'); view.setUint32(4,36+samples.length*2,true); put(8,'WAVE');
                put(12,'fmt '); view.setUint32(16,16,true); view.setUint16(20,1,true);
                view.setUint16(22,1,true); view.setUint32(24,rate,true);
                view.setUint32(28,rate*2,true); view.setUint16(32,2,true); view.setUint16(34,16,true);
                put(36,'data'); view.setUint32(40,samples.length*2,true);
                const fade = Math.floor(rate*0.03);
                for(let i=0;i<samples.length;i++) {
                  const edge = Math.min(1,i/fade,(samples.length-1-i)/fade);
                  const value = Math.max(-1,Math.min(1,samples[i]*edge));
                  view.setInt16(44+i*2, value<0?value*32768:value*32767, true);
                }
                const bytes = new Uint8Array(buffer); let binary = '';
                const chunk = 0x8000;
                for(let i=0;i<bytes.length;i+=chunk) binary += String.fromCharCode(...bytes.subarray(i,i+chunk));
                AutoSpaceMusic.onSuccess(btoa(binary));
              } catch (e) { AutoSpaceMusic.onError(String(e)); }
            }
            </script></body></html>
        """.trimIndent()
    }
}
