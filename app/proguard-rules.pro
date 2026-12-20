# WebView / Chromium Support Lib Boundary Interfaces & WebKit internals
-keep class org.chromium.support_lib_boundary.** { *; }
-keep class androidx.webkit.** { *; }
-dontwarn org.chromium.support_lib_boundary.**
-dontwarn androidx.webkit.**

# PreferenceFragmentCompat & Preference inflation constructors (1/2/3/4 args)
-keep class com.exemplo.atlas.SettingsFragment { *; }
-keepclassmembers class * extends androidx.preference.Preference {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Kotlin metadata and reflection safety
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**

# Preserve attributes needed by Android/Material/WebKit/Kotlin
-keepattributes JavascriptInterface, *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
