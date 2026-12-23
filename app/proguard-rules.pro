# Keep Room Entities & DAOs
-keep class com.videoshell.app.core.data.** { *; }

# Keep Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.videoshell.app.**$$serializer { *; }
-keepclassmembers class com.videoshell.app.** { *** Companion; }
-keepclasseswithmembers class com.videoshell.app.** { kotlinx.serialization.KSerializer serializer(...); }

# Keep WebView @JavascriptInterface bridges
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.videoshell.app.core.ai.HiddenWebViewBridge$** { *; }

# Keep Media3 / ExoPlayer & OkHttp / Jsoup
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn com.google.zxing.**
