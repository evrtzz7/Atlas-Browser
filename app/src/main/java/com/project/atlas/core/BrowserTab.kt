package com.project.atlas.core

import android.webkit.WebView
import android.graphics.Bitmap
import com.project.atlas.data.ResolvedSiteSettings
import java.util.UUID

class BrowserTab(
    val webView: WebView,
    val isPrivate: Boolean,
    val usesIsolatedProfile: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
    val openerTabId: String? = null
) {
    @Volatile
    var title: String = "Atlas"
    @Volatile
    var url: String = UrlUtils.HOME_URL
    var readerMode: Boolean = false
    @Volatile
    var isLoading: Boolean = false
    @Volatile
    var host: String = ""
    @Volatile
    var resolvedSiteSettings: ResolvedSiteSettings? = null
    var desktopOverride: Boolean? = null
    @Volatile
    var lastFailedUrl: String = ""
    @Volatile
    var sslBlockedUrl: String = ""
    var thumbnail: Bitmap? = null
}
