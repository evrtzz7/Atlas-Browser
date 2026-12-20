# WebView / Chromium Support Lib Boundary Interfaces & WebKit internals
-keep class org.chromium.support_lib_boundary.** { *; }
-keep class androidx.webkit.** { *; }
-dontwarn org.chromium.support_lib_boundary.**
-dontwarn androidx.webkit.**

# Entry-point Activities & PreferenceFragmentCompat
-keep public class com.exemplo.atlas.MainActivity
-keep public class com.exemplo.atlas.SettingsActivity
-keep class com.exemplo.atlas.SettingsFragment { *; }

# Preference inflation constructors (1/2/3/4 args)
-keepclassmembers class * extends androidx.preference.Preference {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Enum values() / valueOf() safety
-keepclassmembers enum com.exemplo.atlas.core.UserAgentPreset {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum com.exemplo.atlas.data.DownloadStatus {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Kotlin metadata and reflection safety
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**

# Preserve attributes needed by Android/Material/WebKit/Kotlin
-keepattributes JavascriptInterface, *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
