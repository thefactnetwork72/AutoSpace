# Keep Kotlin serialization metadata used by Gemini response DTOs.
-keepattributes *Annotation*,InnerClasses,EnclosingMethod
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**
