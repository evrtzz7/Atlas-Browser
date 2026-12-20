# AndroidX WebKit boundary interfaces
-keep class org.chromium.support_lib_boundary.** { *; }
-keep interface org.chromium.support_lib_boundary.** { *; }
-dontwarn org.chromium.support_lib_boundary.**
-dontwarn org.chromium.**

# Preference fragments inflated by reflection
-keep public class com.exemplo.atlas.SettingsFragment { public <init>(); }
-keep class * extends androidx.preference.Preference { public <init>(android.content.Context, android.util.AttributeSet); }

# Data models
-keep class com.exemplo.atlas.SavedItem { *; }

# Keep JS interfaces if added later
-keepattributes JavascriptInterface, *Annotation*, Signature, SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
