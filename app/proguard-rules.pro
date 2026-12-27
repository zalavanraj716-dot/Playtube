
-keep class com.yausername.** { *; }
-dontwarn com.yausername.**

# Keep FileProvider & WebView JavascriptInterface in release builds
-keep class androidx.core.content.FileProvider { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
