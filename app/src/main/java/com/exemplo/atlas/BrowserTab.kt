package com.exemplo.atlas

import android.webkit.WebView

class BrowserTab(
    val webView: WebView,
    val isPrivate: Boolean,
    val usesIsolatedProfile: Boolean = false
) {
    var title: String = "Atlas"
    var url: String = UrlUtils.HOME_URL
    @Volatile
    var host: String = ""
}
