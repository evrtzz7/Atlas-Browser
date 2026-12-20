package com.exemplo.atlas

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.webkit.ProfileStore
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.exemplo.atlas.adblock.AdBlocker
import com.exemplo.atlas.adblock.FilterSubscriptionManager
import com.exemplo.atlas.core.BrowserTab
import com.exemplo.atlas.core.BrowserTools
import com.exemplo.atlas.core.PrivacyScripts
import com.exemplo.atlas.core.UrlUtils
import com.exemplo.atlas.data.AppSettings
import com.exemplo.atlas.data.DownloadRecord
import com.exemplo.atlas.data.DownloadStatus
import com.exemplo.atlas.data.DownloadStore
import com.exemplo.atlas.data.SavedItem
import com.exemplo.atlas.data.ShortcutItem
import com.exemplo.atlas.data.SiteSettingsStore
import com.exemplo.atlas.data.Store
import com.exemplo.atlas.data.UserScriptStore
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var mainContent: LinearLayout
    private lateinit var addressBar: EditText
    private lateinit var iconLock: ImageView
    private lateinit var btnAdBlockBadge: LinearLayout
    private lateinit var adBlockCountBadge: TextView
    private lateinit var btnClearUrl: ImageButton
    private lateinit var btnReload: ImageButton
    private lateinit var progress: ProgressBar
    private lateinit var webContainer: FrameLayout
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView
    private lateinit var bottomBar: LinearLayout
    private lateinit var bottomDivider: View
    private lateinit var btnBack: ImageButton
    private lateinit var btnForward: ImageButton
    private lateinit var btnHome: ImageButton
    private lateinit var btnTabs: View
    private lateinit var tabCount: TextView
    private lateinit var btnMenu: ImageButton

    private lateinit var homeView: View
    private lateinit var speedDialRv: RecyclerView
    private lateinit var backCallback: OnBackPressedCallback

    private val tabs = mutableListOf<BrowserTab>()
    private var current: BrowserTab? = null
    private var defaultUserAgent: String = ""
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val cb = filePathCallback ?: return@registerForActivityResult
            filePathCallback = null
            if (result.resultCode != RESULT_OK || result.data == null) {
                cb.onReceiveValue(null)
                return@registerForActivityResult
            }
            val parsed = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            if (!parsed.isNullOrEmpty()) {
                cb.onReceiveValue(parsed)
                return@registerForActivityResult
            }
            val clip = result.data?.clipData
            if (clip != null && clip.itemCount > 0) {
                cb.onReceiveValue(Array(clip.itemCount) { i -> clip.getItemAt(i).uri })
            } else {
                cb.onReceiveValue(null)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        mainContent = findViewById(R.id.mainContent)
        addressBar = findViewById(R.id.addressBar)
        iconLock = findViewById(R.id.iconLock)
        btnAdBlockBadge = findViewById(R.id.btnAdBlockBadge)
        adBlockCountBadge = findViewById(R.id.adBlockCountBadge)
        btnClearUrl = findViewById(R.id.btnClearUrl)
        btnReload = findViewById(R.id.btnReload)
        progress = findViewById(R.id.progress)
        webContainer = findViewById(R.id.webContainer)
        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        findCount = findViewById(R.id.findCount)
        bottomBar = findViewById(R.id.bottomBar)
        bottomDivider = findViewById(R.id.bottomDivider)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnHome = findViewById(R.id.btnHome)
        btnTabs = findViewById(R.id.btnTabs)
        tabCount = findViewById(R.id.tabCount)
        btnMenu = findViewById(R.id.btnMenu)

        defaultUserAgent = runCatching { WebSettings.getDefaultUserAgent(this) }.getOrDefault("")
        AdBlocker.syncFromPrefs(this)
        FilterSubscriptionManager.loadCachedAsync(this)
        setupHomeView()
        setupInsets()
        setupListeners()
        setupBottomBarSwipeGesture()
        setupFindBar()

        backCallback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    customView != null -> exitFullscreen()
                    findBar.visibility == View.VISIBLE -> hideFindBar()
                    current?.let { !UrlUtils.isHomeUrl(it.url) && it.webView.canGoBack() } == true -> current?.webView?.goBack()
                    tabs.size > 1 -> current?.let { closeTab(it) }
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, backCallback)

        if (savedInstanceState == null) {
            val initial = if (intent?.action == Intent.ACTION_VIEW && !intent.dataString.isNullOrBlank()) {
                intent.dataString!!
            } else {
                AppSettings.homeUrl(this)
            }
            openTab(initial, false)
        } else {
            restoreTabs(savedInstanceState)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) {
            val raw = intent.dataString ?: return
            if (UrlUtils.isBlockedScheme(raw)) {
                toast(R.string.blocked_unsafe_url)
                return
            }
            openTab(raw, false)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val normalTabs = tabs.filter { !it.isPrivate }
        val idx = current?.takeIf { !it.isPrivate }?.let { normalTabs.indexOf(it) } ?: 0
        outState.putStringArrayList(STATE_URLS, ArrayList(normalTabs.map { it.url }))
        outState.putStringArrayList(STATE_TITLES, ArrayList(normalTabs.map { it.title }))
        outState.putInt(STATE_CURRENT_IDX, idx.coerceAtLeast(0))
    }

    private fun restoreTabs(state: Bundle) {
        val urls = state.getStringArrayList(STATE_URLS).orEmpty()
        val titles = state.getStringArrayList(STATE_TITLES).orEmpty()
        val idx = state.getInt(STATE_CURRENT_IDX, 0)
        if (urls.isEmpty()) {
            openTab(AppSettings.homeUrl(this), false)
            return
        }
        urls.forEachIndexed { i, url ->
            val t = openTab(url.ifBlank { UrlUtils.HOME_URL }, false, select = false)
            if (t != null && i < titles.size && titles[i].isNotBlank()) t.title = titles[i]
        }
        if (tabs.isNotEmpty()) selectTab(tabs[idx.coerceIn(0, tabs.lastIndex)])
    }

    override fun onResume() {
        super.onResume()
        AdBlocker.syncFromPrefs(this)
        if (AppSettings.consumePendingCacheClear(this)) {
            tabs.forEach { it.webView.clearCache(true) }
        }
        tabs.forEach { applySettings(it.webView, it.isPrivate, it.host) }
        refreshSpeedDial()
        updateUi()
    }

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        customView = null
        val hadIsolated = tabs.any { it.isPrivate && it.usesIsolatedProfile }
        tabs.forEach { destroyWebView(it.webView) }
        tabs.clear()
        current = null
        if (isFinishing && hadIsolated && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            runCatching { ProfileStore.getInstance().deleteProfile(PRIVATE_PROFILE_NAME) }
        }
        super.onDestroy()
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(mainContent) { view, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            view.setPadding(sys.left, sys.top, sys.right, if (imeVisible) imeBottom else sys.bottom)
            bottomBar.visibility = if (imeVisible) View.GONE else View.VISIBLE
            bottomDivider.visibility = if (imeVisible) View.GONE else View.VISIBLE
            insets
        }
    }

    private fun setupHomeView() {
        homeView = LayoutInflater.from(this).inflate(R.layout.view_home_page, webContainer, false)
        homeView.findViewById<View>(R.id.homeSearchBar).setOnClickListener {
            addressBar.requestFocus()
            addressBar.setText("")
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(addressBar, InputMethodManager.SHOW_IMPLICIT)
        }
        homeView.findViewById<View>(R.id.btnHomeFavorites).setOnClickListener {
            showBookmarksDialog()
        }
        speedDialRv = homeView.findViewById(R.id.homeSpeedDialList)
        speedDialRv.layoutManager = GridLayoutManager(this, 4)
        refreshSpeedDial()
    }

    private fun refreshSpeedDial() {
        if (!::speedDialRv.isInitialized) return
        val items = Store.shortcuts(this)
        speedDialRv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount(): Int = items.size + 1 // +1 for Add slot

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v = LayoutInflater.from(parent.context).inflate(R.layout.item_speed_dial, parent, false)
                return object : RecyclerView.ViewHolder(v) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val v = holder.itemView
                val box = v.findViewById<FrameLayout>(R.id.speedDialIconBox)
                val mono = v.findViewById<TextView>(R.id.speedDialMonogram)
                val img = v.findViewById<ImageView>(R.id.speedDialIconImage)
                val label = v.findViewById<TextView>(R.id.speedDialLabel)

                if (position < items.size) {
                    val sc = items[position]
                    box.setBackgroundResource(R.drawable.bg_shortcut_icon)
                    mono.visibility = View.VISIBLE
                    mono.text = sc.iconText
                    img.visibility = View.GONE
                    label.text = sc.label
                    v.setOnClickListener { navigate(sc.url) }
                    v.setOnLongClickListener {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showShortcutDialog(sc)
                        true
                    }
                } else {
                    box.setBackgroundResource(R.drawable.bg_shortcut_add)
                    mono.visibility = View.GONE
                    img.visibility = View.VISIBLE
                    img.setImageResource(R.drawable.ic_add)
                    label.text = getString(R.string.add_shortcut)
                    v.setOnClickListener { showShortcutDialog(null) }
                    v.setOnLongClickListener(null)
                }
            }
        }
    }

    private fun showShortcutDialog(existing: ShortcutItem?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val titleEt = EditText(this).apply { hint = "Nome"; setText(existing?.label.orEmpty()) }
        val urlEt = EditText(this).apply {
            hint = "https://exemplo.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(existing?.url.orEmpty())
        }
        box.addView(titleEt)
        box.addView(urlEt)

        val b = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) R.string.add_shortcut else R.string.edit_shortcut)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val ok = Store.addOrUpdateShortcut(this, titleEt.text.toString(), urlEt.text.toString(), existing?.url)
                if (ok) refreshSpeedDial() else toast(R.string.blocked_unsafe_url)
            }
            .setNegativeButton(R.string.cancel, null)
        if (existing != null) {
            b.setNeutralButton(R.string.remove_shortcut) { _, _ ->
                Store.removeShortcut(this, existing.url)
                refreshSpeedDial()
            }
        }
        b.show()
    }

    private fun setupListeners() {
        addressBar.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                navigate(addressBar.text.toString())
                hideKeyboard()
                addressBar.clearFocus()
                true
            } else false
        }
        addressBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val showClear = addressBar.hasFocus() && !s.isNullOrEmpty()
                btnClearUrl.visibility = if (showClear) View.VISIBLE else View.GONE
            }
        })
        addressBar.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                val u = current?.url.orEmpty()
                addressBar.setText(if (UrlUtils.isHomeUrl(u)) "" else u)
                addressBar.selectAll()
                btnAdBlockBadge.visibility = View.GONE
                btnReload.visibility = View.GONE
                btnClearUrl.visibility = if (addressBar.text.isNotEmpty()) View.VISIBLE else View.GONE
            } else {
                btnClearUrl.visibility = View.GONE
                btnReload.visibility = View.VISIBLE
                updateUi()
            }
        }
        btnClearUrl.setOnClickListener { addressBar.setText("") }
        btnAdBlockBadge.setOnClickListener { showSiteSettingsDialog() }
        btnReload.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (!UrlUtils.isHomeUrl(t.url)) {
                if (t.webView.progress in 1..99) t.webView.stopLoading() else t.webView.reload()
            }
        }
        btnBack.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (!UrlUtils.isHomeUrl(t.url) && t.webView.canGoBack()) t.webView.goBack()
            else navigate(UrlUtils.HOME_URL)
        }
        btnBack.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showHistoryDialog()
            true
        }
        btnForward.setOnClickListener {
            val t = current ?: return@setOnClickListener
            if (t.webView.canGoForward()) t.webView.goForward()
        }
        btnHome.setOnClickListener { navigate(AppSettings.homeUrl(this)) }
        btnHome.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            showBookmarksDialog()
            true
        }
        btnTabs.setOnClickListener { showTabsSheet() }
        btnTabs.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            openTab(AppSettings.homeUrl(this), current?.isPrivate == true)
            true
        }
        btnMenu.setOnClickListener { showMenuSheet() }
        btnMenu.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBottomBarSwipeGesture() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val threshold = (56 * resources.displayMetrics.density).toInt()
        var startX = 0f
        var startY = 0f
        var dragging = false

        val listener = View.OnTouchListener { v, ev ->
            if (!AppSettings.gestureNav(this) || tabs.size < 2) return@OnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.rawX
                    startY = ev.rawY
                    dragging = false
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - startX
                    val dy = ev.rawY - startY
                    if (!dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                        dragging = true
                    }
                    dragging
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        val dx = ev.rawX - startX
                        if (abs(dx) >= threshold) {
                            val curIdx = current?.let { tabs.indexOf(it) } ?: 0
                            val nextIdx = if (dx < 0) (curIdx + 1) % tabs.size else (curIdx - 1 + tabs.size) % tabs.size
                            selectTab(tabs[nextIdx])
                            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        dragging = false
                        true
                    } else false
                }
                MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    false
                }
                else -> false
            }
        }
        bottomBar.setOnTouchListener(listener)
    }

    private fun setupFindBar() {
        findInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                current?.webView?.findAllAsync(s?.toString().orEmpty())
            }
        })
        findViewById<ImageButton>(R.id.btnFindPrev).setOnClickListener { current?.webView?.findNext(false) }
        findViewById<ImageButton>(R.id.btnFindNext).setOnClickListener { current?.webView?.findNext(true) }
        findViewById<ImageButton>(R.id.btnFindClose).setOnClickListener { hideFindBar() }
    }

    private fun showFindBar() {
        findBar.visibility = View.VISIBLE
        findInput.requestFocus()
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideFindBar() {
        findBar.visibility = View.GONE
        findInput.setText("")
        current?.webView?.clearMatches()
        hideKeyboard()
    }

    private fun navigate(rawInput: String) {
        var target = UrlUtils.toUrl(rawInput, AppSettings.searchEngine(this), AppSettings.customSearchUrl(this))
        if (target == null) {
            toast(R.string.blocked_unsafe_url)
            return
        }
        if (AppSettings.preferHttps(this) && target.startsWith("http://") && !target.startsWith("http://localhost") && !target.startsWith("http://127.")) {
            target = "https://" + target.removePrefix("http://")
        }
        val tab = current ?: openTab(target, false) ?: return
        tab.url = target
        tab.host = UrlUtils.extractHost(target).orEmpty()
        tab.readerMode = false
        AdBlocker.resetTabCounter(tab.id)
        if (UrlUtils.isHomeUrl(target)) {
            tab.title = getString(R.string.app_name)
            tab.webView.stopLoading()
            showHomeOrWeb(tab)
        } else {
            showHomeOrWeb(tab)
            val headers = if (AppSettings.dntEnabled(this)) mapOf("DNT" to "1") else emptyMap()
            if (headers.isNotEmpty()) tab.webView.loadUrl(target, headers) else tab.webView.loadUrl(target)
        }
        updateUi()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openTab(url: String, privateMode: Boolean, select: Boolean = true): BrowserTab? {
        val wv = try {
            WebView(this)
        } catch (_: Exception) {
            toast(R.string.webview_unavailable)
            return null
        }
        val usesIsolated = if (privateMode && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                WebViewCompat.setProfile(wv, PRIVATE_PROFILE_NAME)
                true
            } catch (_: Exception) {
                false
            }
        } else false

        val tab = BrowserTab(wv, privateMode, usesIsolated)
        tab.url = url.ifBlank { UrlUtils.HOME_URL }
        tab.host = UrlUtils.extractHost(tab.url).orEmpty()
        applySettings(wv, privateMode, tab.host)

        wv.setFindListener { activeOrdinal, numberOfMatches, _ ->
            findCount.text = if (numberOfMatches > 0) "${activeOrdinal + 1}/$numberOfMatches" else "0/0"
        }
        wv.setDownloadListener { dlUrl, ua, cd, mime, _ ->
            startDownload(dlUrl, ua, cd, mime)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob" || scheme == "data") {
                    return false
                }
                if (scheme == "javascript" || scheme == "file" || scheme == "vbscript") return true
                confirmOpenExternalUri(uri)
                return true
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val req = request ?: return null
                if (AdBlocker.shouldBlock(this@MainActivity, req.url?.host, tab.host, req.isForMainFrame, tab.id)) {
                    return AdBlocker.emptyResponse()
                }
                return null
            }

            override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: android.graphics.Bitmap?) {
                if (!pageUrl.isNullOrBlank()) {
                    tab.url = pageUrl
                    tab.host = UrlUtils.extractHost(pageUrl).orEmpty()
                }
                val resolved = SiteSettingsStore.resolve(this@MainActivity, tab.host)
                if (resolved.webrtcDisabled && resolved.jsEnabled) {
                    view?.evaluateJavascript(PrivacyScripts.WEBRTC_BLOCK_JS, null)
                }
                if (tab === current) updateUi()
            }

            override fun onPageFinished(view: WebView?, pageUrl: String?) {
                if (!pageUrl.isNullOrBlank()) {
                    tab.url = pageUrl
                    tab.host = UrlUtils.extractHost(pageUrl).orEmpty()
                    if (!tab.isPrivate && !UrlUtils.isHomeUrl(pageUrl)) {
                        Store.addHistory(this@MainActivity, tab.title, pageUrl)
                    }
                    val resolved = SiteSettingsStore.resolve(this@MainActivity, tab.host)
                    if (view != null) {
                        if (resolved.webrtcDisabled && resolved.jsEnabled) {
                            view.evaluateJavascript(PrivacyScripts.WEBRTC_BLOCK_JS, null)
                        }
                        if (tab.readerMode && resolved.jsEnabled) {
                            view.evaluateJavascript(PrivacyScripts.toggleReaderCssJs(true), null)
                        }
                        UserScriptStore.injectMatching(this@MainActivity, view, pageUrl, resolved.jsEnabled)
                    }
                }
                if (tab === current) updateUi()
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                handler?.cancel()
                if (isFinishing || isDestroyed) return
                val reason = when (error?.primaryError) {
                    SslError.SSL_EXPIRED -> getString(R.string.ssl_expired)
                    SslError.SSL_IDMISMATCH -> getString(R.string.ssl_id_mismatch)
                    SslError.SSL_NOTYETVALID -> getString(R.string.ssl_not_yet_valid)
                    SslError.SSL_UNTRUSTED -> getString(R.string.ssl_untrusted)
                    SslError.SSL_DATE_INVALID -> getString(R.string.ssl_date_invalid)
                    else -> getString(R.string.ssl_invalid)
                }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.ssl_error_title)
                    .setMessage(getString(R.string.ssl_error_message, reason, error?.url ?: view?.url.orEmpty()))
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                val targetUrl = tab.url.ifBlank { UrlUtils.HOME_URL }
                val wasCur = tab === current
                tabs.remove(tab)
                AdBlocker.resetTabCounter(tab.id)
                destroyWebView(tab.webView)
                if (!isFinishing && !isDestroyed) {
                    toast(if (detail?.didCrash() == true) R.string.renderer_crashed else R.string.renderer_killed)
                    val next = openTab(targetUrl, tab.isPrivate, select = wasCur)
                    if (!wasCur || next == null) updateUi()
                }
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (tab !== current) return
                progress.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                progress.progress = newProgress
                btnReload.setImageResource(if (newProgress in 1..99) R.drawable.ic_close else R.drawable.ic_refresh)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) tab.title = title
                if (tab === current) updateUi()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                val req = request ?: return
                val resolved = SiteSettingsStore.resolve(this@MainActivity, tab.host)
                val needsMedia = req.resources.any {
                    it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                }
                if (resolved.webrtcDisabled && needsMedia) {
                    req.deny()
                    return
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) {
                        req.deny(); return@runOnUiThread
                    }
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle(R.string.permission_prompt_title)
                        .setMessage("${req.origin?.host ?: tab.host} pediu: ${req.resources.joinToString()}")
                        .setPositiveButton(R.string.allow) { _, _ -> req.grant(req.resources) }
                        .setNegativeButton(R.string.deny) { _, _ -> req.deny() }
                        .setOnCancelListener { req.deny() }
                        .show()
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                val cb = callback ?: return
                if (isFinishing || isDestroyed) {
                    cb.invoke(origin, false, false); return
                }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(R.string.permission_prompt_title)
                    .setMessage("$origin pediu sua localizacao.")
                    .setPositiveButton(R.string.allow) { _, _ -> cb.invoke(origin, true, false) }
                    .setNegativeButton(R.string.deny) { _, _ -> cb.invoke(origin, false, false) }
                    .setOnCancelListener { cb.invoke(origin, false, false) }
                    .show()
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                filePathCallback?.onReceiveValue(null)
                filePathCallback = null
                val intent = runCatching { params?.createIntent() }.getOrNull()
                if (intent == null) {
                    callback?.onReceiveValue(null)
                    return false
                }
                filePathCallback = callback
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = null
                    false
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) return
                if (customView != null) {
                    callback?.onCustomViewHidden(); return
                }
                customView = view
                customViewCallback = callback
                (window.decorView as? FrameLayout)?.addView(
                    view,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
                val ctrl = WindowCompat.getInsetsController(window, window.decorView)
                ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                ctrl.hide(WindowInsetsCompat.Type.systemBars())
            }

            override fun onHideCustomView() {
                exitFullscreen()
            }
        }

        tabs.add(tab)
        if (select) selectTab(tab) else updateUi()
        if (!UrlUtils.isHomeUrl(tab.url)) {
            val headers = if (AppSettings.dntEnabled(this)) mapOf("DNT" to "1") else emptyMap()
            if (headers.isNotEmpty()) wv.loadUrl(tab.url, headers) else wv.loadUrl(tab.url)
        }
        return tab
    }

    private fun selectTab(tab: BrowserTab) {
        current = tab
        showHomeOrWeb(tab)
        updateUi()
    }

    private fun showHomeOrWeb(tab: BrowserTab) {
        webContainer.removeAllViews()
        if (UrlUtils.isHomeUrl(tab.url)) {
            (homeView.parent as? ViewGroup)?.removeView(homeView)
            webContainer.addView(homeView)
            refreshSpeedDial()
        } else {
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            webContainer.addView(tab.webView)
        }
    }

    private fun closeTab(tab: BrowserTab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        Store.pushClosedTab(this, tab.title, tab.url, tab.isPrivate)
        tabs.removeAt(idx)
        AdBlocker.resetTabCounter(tab.id)
        val wasIsolated = tab.isPrivate && tab.usesIsolatedProfile
        destroyWebView(tab.webView)

        if (wasIsolated && tabs.none { it.isPrivate && it.usesIsolatedProfile } &&
            WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        ) {
            runCatching { ProfileStore.getInstance().deleteProfile(PRIVATE_PROFILE_NAME) }
        }

        if (tabs.isEmpty()) {
            openTab(AppSettings.homeUrl(this), false)
        } else if (tab === current) {
            selectTab(tabs[(idx - 1).coerceAtLeast(0)])
        } else {
            updateUi()
        }
    }

    private fun closeAllTabs() {
        val copy = tabs.toList()
        copy.forEach { Store.pushClosedTab(this, it.title, it.url, it.isPrivate); AdBlocker.resetTabCounter(it.id); destroyWebView(it.webView) }
        tabs.clear()
        current = null
        openTab(AppSettings.homeUrl(this), false)
    }

    private fun destroyWebView(wv: WebView) {
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.setFindListener(null)
        wv.setDownloadListener(null)
        wv.webChromeClient = null
        wv.webViewClient = WebViewClient()
        wv.clearHistory()
        wv.removeAllViews()
        wv.destroy()
    }

    @Suppress("SetJavaScriptEnabled", "DEPRECATION")
    private fun applySettings(wv: WebView, isPrivate: Boolean, host: String?) {
        val resolved = SiteSettingsStore.resolve(this, host)
        val s = wv.settings
        s.javaScriptEnabled = resolved.jsEnabled
        s.domStorageEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.allowFileAccess = false
        s.allowFileAccessFromFileURLs = false
        s.allowUniversalAccessFromFileURLs = false
        s.allowContentAccess = false
        s.setSupportMultipleWindows(false)
        s.userAgentString = if (resolved.desktopMode) {
            AppSettings.DESKTOP_UA
        } else {
            BrowserTools.resolveUserAgent(AppSettings.uaPreset(this), AppSettings.customUa(this), defaultUserAgent)
        }
        if (isPrivate) s.cacheMode = WebSettings.LOAD_NO_CACHE
        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, resolved.thirdPartyCookies) }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, resolved.darkMode) }
        }
    }

    private fun updateUi() {
        val t = current
        tabCount.text = if (tabs.size > 99) "99+" else tabs.size.toString()
        btnBack.alpha = if (t != null && !UrlUtils.isHomeUrl(t.url) && t.webView.canGoBack()) 1f else 0.35f
        btnForward.alpha = if (t != null && t.webView.canGoForward()) 1f else 0.35f
        if (!addressBar.hasFocus()) updateAddressBar()

        val url = t?.url.orEmpty()
        val blocked = AdBlocker.getTabBlockedCount(t?.id)
        if (!addressBar.hasFocus() && !UrlUtils.isHomeUrl(url) && blocked > 0) {
            btnAdBlockBadge.visibility = View.VISIBLE
            adBlockCountBadge.text = blocked.toString()
        } else {
            btnAdBlockBadge.visibility = View.GONE
        }

        when {
            t?.isPrivate == true && UrlUtils.isHomeUrl(url) -> {
                iconLock.setImageResource(R.drawable.ic_incognito)
                iconLock.setColorFilter(getColor(R.color.private_accent))
            }
            UrlUtils.isHomeUrl(url) -> {
                iconLock.setImageResource(R.drawable.ic_search)
                iconLock.setColorFilter(getColor(R.color.icon_tint_muted))
            }
            url.startsWith("https://") -> {
                iconLock.setImageResource(R.drawable.ic_lock)
                iconLock.setColorFilter(getColor(R.color.ssl_secure))
            }
            else -> {
                iconLock.setImageResource(R.drawable.ic_lock)
                iconLock.setColorFilter(getColor(R.color.ssl_insecure))
            }
        }
    }

    private fun updateAddressBar() {
        val t = current ?: return
        val u = t.url
        addressBar.setText(if (UrlUtils.isHomeUrl(u)) "" else u)
    }

    private fun showMenuSheet() {
        val dialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_browser_menu, null)
        dialog.setContentView(view)

        val tab = current
        val onPage = tab != null && !UrlUtils.isHomeUrl(tab.url)
        view.findViewById<TextView>(R.id.menuCurrentUrl).text =
            if (onPage) tab!!.url else getString(R.string.app_name)

        val bookmarked = onPage && Store.isBookmarked(this, tab!!.url)
        view.findViewById<TextView>(R.id.menuBookmarkLabel).text =
            getString(if (bookmarked) R.string.remove_favorite else R.string.favorite_short)
        view.findViewById<ImageView>(R.id.menuBookmarkIcon)
            .setColorFilter(getColor(if (bookmarked) R.color.accent else R.color.icon_tint))

        val resolved = SiteSettingsStore.resolve(this, tab?.host)
        view.findViewById<ImageView>(R.id.menuDesktopIcon)
            .setColorFilter(getColor(if (resolved.desktopMode) R.color.accent else R.color.icon_tint))
        view.findViewById<ImageView>(R.id.menuAdBlockIcon)
            .setColorFilter(getColor(if (resolved.adBlockEnabled) R.color.accent else R.color.icon_tint))
        view.findViewById<TextView>(R.id.menuAdBlockCount).text =
            AdBlocker.getTabBlockedCount(tab?.id).toString()
        view.findViewById<ImageView>(R.id.menuReaderModeIcon)
            .setColorFilter(getColor(if (tab?.readerMode == true) R.color.accent else R.color.icon_tint))

        view.findViewById<View>(R.id.menuBookmark).setOnClickListener {
            dialog.dismiss()
            if (onPage) {
                val added = Store.toggleBookmark(this, tab!!.title, tab.url)
                toast(if (added) R.string.bookmark_added else R.string.bookmark_removed)
            }
        }
        view.findViewById<View>(R.id.menuNewTab).setOnClickListener {
            dialog.dismiss(); openTab(AppSettings.homeUrl(this), false)
        }
        view.findViewById<View>(R.id.menuPrivateTab).setOnClickListener {
            dialog.dismiss()
            val priv = openTab(AppSettings.homeUrl(this), true)
            if (priv != null && !priv.usesIsolatedProfile) toast(R.string.incognito_note)
        }
        view.findViewById<View>(R.id.menuBookmarks).setOnClickListener {
            dialog.dismiss(); showBookmarksDialog()
        }
        view.findViewById<View>(R.id.menuHistory).setOnClickListener {
            dialog.dismiss(); showHistoryDialog()
        }
        view.findViewById<View>(R.id.menuDownloads).setOnClickListener {
            dialog.dismiss(); showDownloadsDialog()
        }
        view.findViewById<View>(R.id.menuFindInPage).setOnClickListener {
            dialog.dismiss(); showFindBar()
        }
        view.findViewById<View>(R.id.menuDarkMode).setOnClickListener {
            dialog.dismiss()
            val curNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            AppCompatDelegate.setDefaultNightMode(if (curNight) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
        }
        view.findViewById<View>(R.id.menuDesktop).setOnClickListener {
            dialog.dismiss()
            val next = !AppSettings.desktopMode(this)
            AppSettings.setDesktopMode(this, next)
            tabs.forEach { applySettings(it.webView, it.isPrivate, it.host) }
            if (onPage) tab!!.webView.reload()
        }
        view.findViewById<View>(R.id.menuAdBlock).setOnClickListener {
            dialog.dismiss()
            val next = !AppSettings.blockAds(this)
            AppSettings.setBlockAds(this, next)
            AdBlocker.syncFromPrefs(this)
            if (onPage) tab!!.webView.reload()
        }
        view.findViewById<View>(R.id.menuScripts).setOnClickListener {
            dialog.dismiss(); showToolsDialog()
        }
        view.findViewById<View>(R.id.menuSavePdf).setOnClickListener {
            dialog.dismiss()
            if (onPage) BrowserTools.printOrSavePdf(this, tab!!.webView, tab.title)
        }
        view.findViewById<View>(R.id.menuShare).setOnClickListener {
            dialog.dismiss()
            if (tab != null) BrowserTools.shareUrl(this, tab.title, tab.url)
        }
        view.findViewById<View>(R.id.menuOpenExternal).setOnClickListener {
            dialog.dismiss()
            val u = tab?.url ?: return@setOnClickListener
            if (UrlUtils.isHttpUrl(u)) confirmOpenExternalUri(Uri.parse(u))
        }
        view.findViewById<View>(R.id.menuReaderMode).setOnClickListener {
            dialog.dismiss()
            if (onPage) {
                tab!!.readerMode = !tab.readerMode
                tab.webView.evaluateJavascript(PrivacyScripts.toggleReaderCssJs(tab.readerMode), null)
            }
        }
        view.findViewById<View>(R.id.menuSiteSettings).setOnClickListener {
            dialog.dismiss(); showSiteSettingsDialog()
        }
        view.findViewById<View>(R.id.menuSettings).setOnClickListener {
            dialog.dismiss(); startActivity(Intent(this, SettingsActivity::class.java))
        }

        dialog.show()
    }

    private fun showToolsDialog() {
        val tab = current
        val onPage = tab != null && !UrlUtils.isHomeUrl(tab.url)
        val options = arrayOf(
            getString(R.string.translate_page),
            getString(R.string.view_source),
            getString(R.string.copy_url),
            getString(R.string.pref_userscripts),
            getString(R.string.pref_filter_subs)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.scripts_tools)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> if (onPage) BrowserTools.buildTranslateUrl(tab!!.url)?.let { navigate(it) }
                    1 -> if (onPage) BrowserTools.viewPageSource(this, tab!!.webView)
                    2 -> BrowserTools.copyUrl(this, tab?.url)
                    3 -> startActivity(Intent(this, SettingsActivity::class.java))
                    4 -> startActivity(Intent(this, SettingsActivity::class.java))
                }
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showSiteSettingsDialog() {
        val tab = current ?: return
        val host = tab.host.ifBlank { return }
        val r = SiteSettingsStore.resolve(this, host)
        val items = arrayOf(
            "AdBlock: ${if (r.adBlockEnabled) "ON" else "OFF"}",
            "JavaScript: ${if (r.jsEnabled) "ON" else "OFF"}",
            "Desktop: ${if (r.desktopMode) "ON" else "OFF"}",
            "Modo escuro: ${if (r.darkMode) "ON" else "OFF"}",
            "Bloquear WebRTC: ${if (r.webrtcDisabled) "ON" else "OFF"}",
            "Cookies 3o: ${if (r.thirdPartyCookies) "ON" else "OFF"}",
            "Restaurar padroes deste site"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(host)
            .setItems(items) { _, idx ->
                when (idx) {
                    0 -> SiteSettingsStore.update(this, host) { it.copy(adBlockEnabled = !r.adBlockEnabled) }
                    1 -> SiteSettingsStore.update(this, host) { it.copy(jsEnabled = !r.jsEnabled) }
                    2 -> SiteSettingsStore.update(this, host) { it.copy(desktopMode = !r.desktopMode) }
                    3 -> SiteSettingsStore.update(this, host) { it.copy(darkMode = !r.darkMode) }
                    4 -> SiteSettingsStore.update(this, host) { it.copy(webrtcDisabled = !r.webrtcDisabled) }
                    5 -> SiteSettingsStore.update(this, host) { it.copy(thirdPartyCookies = !r.thirdPartyCookies) }
                    6 -> SiteSettingsStore.remove(this, host)
                }
                applySettings(tab.webView, tab.isPrivate, tab.host)
                if (!UrlUtils.isHomeUrl(tab.url)) tab.webView.reload()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showTabsSheet() {
        val dialog = BottomSheetDialog(this)
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_tabs, null)
        dialog.setContentView(view)

        view.findViewById<TextView>(R.id.tabsHeaderTitle).text = "${getString(R.string.tabs_title)} (${tabs.size})"
        val rv = view.findViewById<RecyclerView>(R.id.tabsList)
        rv.layoutManager = LinearLayoutManager(this)
        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                object : RecyclerView.ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false)) {}

            override fun getItemCount(): Int = tabs.size

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val t = tabs[position]
                val v = holder.itemView
                val isCur = t === current
                v.findViewById<View>(R.id.tabItemActiveIndicator).visibility = if (isCur) View.VISIBLE else View.INVISIBLE
                v.findViewById<TextView>(R.id.tabItemTitle).text = t.title.ifBlank { t.url }
                v.findViewById<TextView>(R.id.tabItemUrl).text = t.url
                v.findViewById<TextView>(R.id.tabItemPrivateBadge).visibility = if (t.isPrivate) View.VISIBLE else View.GONE
                v.setOnClickListener { selectTab(t); dialog.dismiss() }
                v.findViewById<ImageButton>(R.id.btnCloseTab).setOnClickListener {
                    closeTab(t); notifyDataSetChanged()
                }
            }
        }
        rv.adapter = adapter

        view.findViewById<View>(R.id.btnNewTab).setOnClickListener {
            dialog.dismiss(); openTab(AppSettings.homeUrl(this), false)
        }
        view.findViewById<View>(R.id.btnNewPrivateTab).setOnClickListener {
            dialog.dismiss()
            val priv = openTab(AppSettings.homeUrl(this), true)
            if (priv != null && !priv.usesIsolatedProfile) toast(R.string.incognito_note)
        }
        val undoBtn = view.findViewById<View>(R.id.btnUndoCloseTab)
        undoBtn.visibility = if (Store.hasClosedTabs(this)) View.VISIBLE else View.GONE
        undoBtn.setOnClickListener {
            val last = Store.popLastClosedTab(this)
            dialog.dismiss()
            if (last != null) openTab(last.url, last.isPrivate)
        }
        view.findViewById<View>(R.id.btnCloseAllTabs).setOnClickListener {
            dialog.dismiss(); closeAllTabs()
        }
        dialog.show()
    }

    private fun showBookmarksDialog() =
        showSavedListDialog(getString(R.string.bookmarks), Store.bookmarks(this), getString(R.string.no_bookmarks), false)

    private fun showHistoryDialog() =
        showSavedListDialog(getString(R.string.history), Store.history(this), getString(R.string.no_history), true)

    private fun showSavedListDialog(title: String, items: List<SavedItem>, emptyMsg: String, showClear: Boolean) {
        if (items.isEmpty()) {
            toast(emptyMsg); return
        }
        val labels = items.map { "${it.title}\n${it.url}" }.toTypedArray()
        val b = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(labels) { _, idx -> navigate(items[idx].url) }
            .setNegativeButton(R.string.close, null)
        if (showClear) {
            b.setNeutralButton(R.string.clear_history) { _, _ ->
                Store.clearHistory(this); toast(R.string.history_cleared)
            }
        }
        b.show()
    }

    private fun showDownloadsDialog() {
        val list = DownloadStore.list(this)
        if (list.isEmpty()) {
            toast(R.string.no_downloads); return
        }
        val labels = list.map { "${it.filename} [${it.status.name}]\n${it.url}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.downloads)
            .setItems(labels) { _, idx ->
                val rec = list[idx]
                if (!DownloadStore.open(this, rec)) {
                    toast("Arquivo indisponivel para abrir")
                }
            }
            .setNeutralButton(R.string.clear_all) { _, _ -> DownloadStore.clearAll(this) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun confirmOpenExternalUri(uri: Uri) {
        if (isFinishing || isDestroyed) return
        val label = uri.host ?: uri.schemeSpecificPart.orEmpty().take(80)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.external_link_title)
            .setMessage(getString(R.string.external_link_msg, label))
            .setNegativeButton(R.string.close, null)
            .setPositiveButton(R.string.open_anyway) { _, _ ->
                try {
                    val intent = if (uri.scheme.equals("intent", ignoreCase = true)) {
                        Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).apply {
                            component = null; selector = null; addCategory(Intent.CATEGORY_BROWSABLE)
                        }
                    } else {
                        Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                    }
                    startActivity(intent)
                } catch (_: Exception) {
                    toast(R.string.no_app_for_link)
                }
            }
            .show()
    }

    private fun startDownload(url: String, ua: String?, cd: String?, mime: String?) {
        if (!UrlUtils.isHttpUrl(url)) {
            toast(R.string.download_unsupported_scheme); return
        }
        try {
            val rawName = URLUtil.guessFileName(url, cd, mime)
            val fileName = rawName.substringAfterLast('/').substringAfterLast('\\')
                .replace("..", "_")
                .replace(Regex("""[\\/:*?"<>|]+"""), "_")
                .trim(' ', '.')
                .ifBlank { "download" }
                .take(120)
            val req = DownloadManager.Request(Uri.parse(url))
                .setMimeType(mime)
                .addRequestHeader("User-Agent", ua ?: defaultUserAgent)
                .setTitle(fileName)
                .setDescription(getString(R.string.downloading))
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                req.addRequestHeader("Cookie", it)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            } else {
                req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dmId = (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
            DownloadStore.record(this, DownloadRecord(dmId, fileName, url, mime ?: "application/octet-stream", -1L, DownloadStatus.PENDING))
            toast(R.string.download_started)
        } catch (_: Exception) {
            toast(R.string.download_failed)
        }
    }

    private fun exitFullscreen() {
        val v = customView ?: return
        (window.decorView as? FrameLayout)?.removeView(v)
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(addressBar.windowToken, 0)
    }

    private fun toast(resId: Int) = Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    companion object {
        private const val STATE_URLS = "state_urls"
        private const val STATE_TITLES = "state_titles"
        private const val STATE_CURRENT_IDX = "state_current_idx"
        private const val PRIVATE_PROFILE_NAME = "atlas_private"
    }
}
