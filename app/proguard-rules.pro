-keepattributes *Annotation*,JavascriptInterface,InnerClasses,EnclosingMethod,Signature
-keep class kotlin.Metadata { *; }

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

-keep class androidx.webkit.** { *; }
-dontwarn androidx.webkit.**
-keep class org.chromium.support_lib_boundary.** { *; }
-dontwarn org.chromium.support_lib_boundary.**

-keep class androidx.viewpager2.** { *; }

-keep public class * extends androidx.preference.Preference {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

-keep public class * extends androidx.preference.PreferenceFragmentCompat {
    public <init>();
}

-keep class com.project.atlas.ui.** {
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Explicit keep for WebView JavascriptInterface bridges
-keep class com.project.atlas.MainActivity$AtlasJsBridge { *; }
-keep class com.project.atlas.MainActivity$AtlasBlobBridge { *; }

# Keep PopupMenu reflection used for showing icons
-keepclassmembers class androidx.appcompat.widget.PopupMenu {
    androidx.appcompat.view.menu.MenuPopupHelper mPopup;
}
-keepclassmembers class androidx.appcompat.view.menu.MenuPopupHelper {
    public void setForceShowIcon(boolean);
}

# Keep ZXing QR decoder
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
