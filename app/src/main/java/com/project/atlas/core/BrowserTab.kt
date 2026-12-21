package com.project.atlas.core

import android.webkit.WebView
import com.project.atlas.data.ResolvedSiteSettings
import java.util.UUID

class BrowserTab(
    val webView: WebView,
    val isPrivate: Boolean,
    val usesIsolatedProfile: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
    val openerTabId: String? = null
) {
    var title: String = "Atlas"
    var url: String = UrlUtils.HOME_URL
    var readerMode: Boolean = false
    var isLoading: Boolean = false
    @Volatile
    var host: String = ""
    @Volatile
    var resolvedSiteSettings: ResolvedSiteSettings? = null
    var desktopOverride: Boolean? = null
    var desktopCompactViewport: Boolean = false
}
