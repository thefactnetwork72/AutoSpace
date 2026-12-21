# Keep Kotlin serialization metadata used by Gemini response DTOs.
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# WorkManager persists worker class names in its database.
-keep class com.myspace.app.media.RenderWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }
