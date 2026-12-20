package com.exemplo.atlas

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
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
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.exemplo.atlas.adblock.AdBlocker
import com.exemplo.atlas.core.BrowserTab
import com.exemplo.atlas.core.BrowserTools
import com.exemplo.atlas.core.DataCleaner
import com.exemplo.atlas.core.IntentFirewall
import com.exemplo.atlas.core.MenuActionSpec
import com.exemplo.atlas.core.MenuLayoutStore
import com.exemplo.atlas.core.NetworkLogStore
import com.exemplo.atlas.core.PrivacyScripts
import com.exemplo.atlas.core.TtsReaderController
import com.exemplo.atlas.core.UrlUtils
import com.exemplo.atlas.core.UserAgentPreset
import com.exemplo.atlas.data.AppSettings
import android.app.DownloadManager
import android.os.Environment
import android.webkit.URLUtil
import com.exemplo.atlas.data.DownloadRecord
import com.exemplo.atlas.data.DownloadStore
import com.exemplo.atlas.data.ShortcutItem
import com.exemplo.atlas.data.SiteSettingsStore
import com.exemplo.atlas.data.Store
import com.exemplo.atlas.data.UserScriptStore
import com.exemplo.atlas.ui.MonogramDrawable
import com.exemplo.atlas.ui.WallpaperManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var webContainer: FrameLayout
    private lateinit var homeView: View
    private lateinit var homeWallpaper: ImageView
    private lateinit var homeScrim: View
    private lateinit var homeBrandTitle: TextView
    private lateinit var speedDialGrid: RecyclerView

    private lateinit var unifiedBar: LinearLayout
    private lateinit var urlPill: LinearLayout
    private lateinit var urlLeadingIcon: ImageView
    private lateinit var urlDisplay: TextView
    private lateinit var adblockCountBadge: TextView
    private lateinit var btnTabs: FrameLayout
    private lateinit var tabCountText: TextView
    private lateinit var btnMenu: ImageButton
    private lateinit var progressBar: ProgressBar

    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView

    private lateinit var omniboxOverlay: LinearLayout
    private lateinit var omniboxInput: EditText

    private lateinit var ttsBar: LinearLayout
    private lateinit var ttsStatus: TextView
    private lateinit var btnTtsSpeed: TextView
    private lateinit var btnTtsToggle: TextView

    private val tabs = mutableListOf<BrowserTab>()
    private var currentIndex = 0
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var barHidden = false
    private var defaultBarColor = 0

    private lateinit var ttsController: TtsReaderController

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileUploadCallback?.onReceiveValue(uris)
        fileUploadCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Atomic pending wipe check BEFORE creating any WebView
        val pendingMask = DataCleaner.consumePendingWipe(this)
        if (pendingMask != 0) DataCleaner.applyNow(this, pendingMask, null)

        AdBlocker.syncFromPrefs(this)
        applyOrientation()

        setContentView(R.layout.activity_main)
        bindViews()
        setupTts()
        setupHomeView()
        setupBarAndGestures()
        setupOmnibox()
        setupFindBar()
        setupBackNavigation()

        val initialUrl = intent?.dataString
        if (!initialUrl.isNullOrBlank()) {
            createTab(initialUrl, incognito = false, switchTo = true)
        } else {
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        }

        applyToolbarPreferences()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.dataString
        if (!url.isNullOrBlank()) createTab(url, incognito = false, switchTo = true)
    }

    override fun onResume() {
        super.onResume()
        applyOrientation()
        applyToolbarPreferences()
        refreshWallpaper()
        currentTab()?.webView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        currentTab()?.webView?.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            WallpaperManager.evict()
        }
    }

    override fun onDestroy() {
        ttsController.shutdown()
        tabs.forEach { tab ->
            runCatching {
                tab.webView.stopLoading()
                tab.webView.destroy()
            }
        }
        tabs.clear()
        super.onDestroy()
    }

    private fun bindViews() {
        webContainer = findViewById(R.id.webContainer)
        homeView = findViewById(R.id.homeView)
        homeWallpaper = homeView.findViewById(R.id.homeWallpaper)
        homeScrim = homeView.findViewById(R.id.homeScrim)
        homeBrandTitle = homeView.findViewById(R.id.homeBrandTitle)
        speedDialGrid = homeView.findViewById(R.id.speedDialGrid)

        unifiedBar = findViewById(R.id.unifiedBar)
        urlPill = findViewById(R.id.urlPill)
        urlLeadingIcon = findViewById(R.id.urlLeadingIcon)
        urlDisplay = findViewById(R.id.urlDisplay)
        adblockCountBadge = findViewById(R.id.adblockCountBadge)
        btnTabs = findViewById(R.id.btnTabs)
        tabCountText = findViewById(R.id.tabCountText)
        btnMenu = findViewById(R.id.btnMenu)
        progressBar = findViewById(R.id.progressBar)

        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        findCount = findViewById(R.id.findCount)

        omniboxOverlay = findViewById(R.id.omniboxOverlay)
        omniboxInput = findViewById(R.id.omniboxInput)

        ttsBar = findViewById(R.id.ttsBar)
        ttsStatus = findViewById(R.id.ttsStatus)
        btnTtsSpeed = findViewById(R.id.btnTtsSpeed)
        btnTtsToggle = findViewById(R.id.btnTtsToggle)

        defaultBarColor = getColor(R.color.bar_surface_translucent)

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.rootContainer)) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val lp = unifiedBar.layoutParams as FrameLayout.LayoutParams
            val floating = AppSettings.toolbarStyle(this) == "floating"
            val isTop = AppSettings.toolbarPosition(this) == "top"
            if (isTop) {
                lp.topMargin = sys.top + (if (floating) dp(8) else 0)
                lp.bottomMargin = 0
            } else {
                lp.topMargin = 0
                lp.bottomMargin = sys.bottom + (if (floating) dp(8) else 0)
            }
            unifiedBar.layoutParams = lp
            insets
        }
    }

    private fun setupTts() {
        ttsController = TtsReaderController(this) { speaking, speed, label ->
            ttsStatus.text = label
            btnTtsSpeed.text = "${speed}x"
            btnTtsToggle.text = if (speaking) "Pausar" else "Ler"
        }
        btnTtsSpeed.setOnClickListener { ttsController.cycleSpeed() }
        btnTtsToggle.setOnClickListener { ttsController.togglePause() }
        findViewById<ImageButton>(R.id.btnTtsClose).setOnClickListener {
            ttsController.stopAndClose()
            ttsBar.visibility = View.GONE
        }
    }

    private fun setupHomeView() {
        speedDialGrid.layoutManager = GridLayoutManager(this, 5)
        refreshWallpaper()
        refreshSpeedDial()
    }

    private fun refreshWallpaper() {
        val loaded = WallpaperManager.load(this)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (loaded != null) {
            homeWallpaper.setImageBitmap(loaded.bitmap)
            homeWallpaper.visibility = View.VISIBLE
            homeScrim.setBackgroundColor(Color.argb(loaded.scrimAlpha, 0, 0, 0))
            homeBrandTitle.setTextColor(Color.WHITE)
        } else {
            homeWallpaper.visibility = View.GONE
            homeScrim.setBackgroundColor(Color.TRANSPARENT)
            homeBrandTitle.setTextColor(getColor(R.color.text_primary))
        }
        speedDialGrid.adapter = SpeedDialAdapter(
            items = Store.shortcuts(this),
            dark = night,
            overWallpaper = loaded != null,
            onClick = { item -> loadInCurrentTab(item.url) },
            onLongClick = { item -> showShortcutOptions(item) },
            onAdd = { showAddShortcutDialog() }
        )
    }

    private fun refreshSpeedDial() {
        val loaded = WallpaperManager.hasWallpaper(this)
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        speedDialGrid.adapter = SpeedDialAdapter(
            items = Store.shortcuts(this),
            dark = night,
            overWallpaper = loaded,
            onClick = { item -> loadInCurrentTab(item.url) },
            onLongClick = { item -> showShortcutOptions(item) },
            onAdd = { showAddShortcutDialog() }
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBarAndGestures() {
        urlPill.setOnClickListener { openOmnibox() }
        btnTabs.setOnClickListener { showTabsSheet() }
        btnTabs.setOnLongClickListener {
            loadInCurrentTab(UrlUtils.HOME_URL)
            true
        }
        btnMenu.setOnClickListener { showPaginatedMenuSheet() }

        var downX = 0f
        var downY = 0f
        val swipeThreshold = dp(48).toFloat()
        unifiedBar.setOnTouchListener { _, ev ->
            if (!AppSettings.gestureNav(this)) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; false }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    when {
                        abs(dx) > swipeThreshold && abs(dx) > abs(dy) * 1.4f -> {
                            if (tabs.size > 1) {
                                val next = if (dx < 0) (currentIndex + 1) % tabs.size else (currentIndex - 1 + tabs.size) % tabs.size
                                switchToTab(next)
                            }
                            true
                        }
                        dy < -swipeThreshold && abs(dy) > abs(dx) * 1.4f -> {
                            showTabsSheet()
                            true
                        }
                        else -> false
                    }
                }
                else -> false
            }
        }
    }

    private fun applyToolbarPreferences() {
        val pos = AppSettings.toolbarPosition(this)
        val style = AppSettings.toolbarStyle(this)
        val lp = unifiedBar.layoutParams as FrameLayout.LayoutParams
        val isTop = pos == "top"
        val isFloating = style == "floating"

        lp.gravity = if (isTop) Gravity.TOP else Gravity.BOTTOM
        val side = if (isFloating) dp(12) else 0
        lp.marginStart = side
        lp.marginEnd = side
        unifiedBar.setBackgroundResource(if (isFloating) R.drawable.bg_floating_bar else R.drawable.bg_docked_bar)
        unifiedBar.layoutParams = lp
        ViewCompat.requestApplyInsets(unifiedBar)
        showUnifiedBar()
    }

    private fun showUnifiedBar() {
        if (!barHidden) return
        barHidden = false
        unifiedBar.animate().translationY(0f).setDuration(180).start()
    }

    private fun hideUnifiedBar() {
        if (barHidden) return
        barHidden = true
        val dir = if (AppSettings.toolbarPosition(this) == "top") -1f else 1f
        unifiedBar.animate().translationY(dir * dp(84)).setDuration(180).start()
    }

    private fun setupOmnibox() {
        omniboxInput.setOnEditorActionListener { _, actionId, event ->
            val go = actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (go) {
                val raw = omniboxInput.text?.toString().orEmpty()
                closeOmnibox()
                if (raw.isNotBlank()) {
                    val target = UrlUtils.toUrl(raw, AppSettings.searchEngine(this), AppSettings.customSearchUrl(this)) ?: UrlUtils.HOME_URL
                    loadInCurrentTab(target)
                }
                true
            } else false
        }
        findViewById<ImageButton>(R.id.btnOmniboxClear).setOnClickListener {
            if (omniboxInput.text.isNullOrEmpty()) closeOmnibox() else omniboxInput.setText("")
        }
        findViewById<ImageButton>(R.id.btnOmniboxQr).setOnClickListener {
            closeOmnibox()
            launchQrFallback()
        }
        omniboxOverlay.setOnClickListener { closeOmnibox() }
    }

    private fun openOmnibox() {
        val cur = currentTab()?.url.orEmpty()
        omniboxInput.setText(if (cur == UrlUtils.HOME_URL) "" else cur)
        omniboxOverlay.visibility = View.VISIBLE
        omniboxInput.requestFocus()
        omniboxInput.selectAll()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(omniboxInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeOmnibox() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(omniboxInput.windowToken, 0)
        omniboxOverlay.visibility = View.GONE
    }

    private fun setupFindBar() {
        findInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                currentTab()?.webView?.findAllAsync(q)
            }
        })
        findViewById<ImageButton>(R.id.btnFindPrev).setOnClickListener { currentTab()?.webView?.findNext(false) }
        findViewById<ImageButton>(R.id.btnFindNext).setOnClickListener { currentTab()?.webView?.findNext(true) }
        findViewById<ImageButton>(R.id.btnFindClose).setOnClickListener {
            findBar.visibility = View.GONE
            currentTab()?.webView?.clearMatches()
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    omniboxOverlay.visibility == View.VISIBLE -> closeOmnibox()
                    findBar.visibility == View.VISIBLE -> {
                        findBar.visibility = View.GONE
                        currentTab()?.webView?.clearMatches()
                    }
                    currentTab()?.webView?.canGoBack() == true -> currentTab()?.webView?.goBack()
                    currentTab()?.url != UrlUtils.HOME_URL -> loadInCurrentTab(UrlUtils.HOME_URL)
                    else -> finish()
                }
            }
        })
    }

    private fun currentTab(): BrowserTab? = tabs.getOrNull(currentIndex)

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(tab: BrowserTab, wv: WebView) {
        wv.addJavascriptInterface(AtlasJsBridge(this), "AtlasBridge")
        val s = wv.settings
        s.javaScriptEnabled = AppSettings.jsEnabled(this)
        s.domStorageEnabled = !tab.isPrivate
        s.databaseEnabled = !tab.isPrivate
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.textZoom = AppSettings.textZoom(this)
        s.loadsImagesAutomatically = AppSettings.showImages(this)
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (AppSettings.algorithmicDark(this) && WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, true)
        }
        applyUserAgent(wv, AppSettings.desktopMode(this))

        if (AppSettings.webrtcBlock(this) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(wv, PrivacyScripts.WEBRTC_BLOCK_JS, setOf("*")) }
        }

        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, AppSettings.thirdPartyCookies(this) && !tab.isPrivate)

        wv.setFindListener { active, total, _ ->
            findCount.text = if (total == 0) "0/0" else "${active + 1}/$total"
        }

        wv.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            if (AppSettings.toolbarAutoHide(this) == "scroll") {
                val dy = scrollY - oldScrollY
                if (dy > dp(12)) hideUnifiedBar()
                else if (dy < -dp(8) || scrollY == 0) showUnifiedBar()
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, size ->
            runCatching {
                val fname = URLUtil.guessFileName(url, contentDisposition, mimeType)
                val req = DownloadManager.Request(Uri.parse(url))
                    .setMimeType(mimeType)
                    .addRequestHeader("User-Agent", userAgent)
                    .setTitle(fname)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fname)
                val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                val id = dm.enqueue(req)
                DownloadStore.record(this, DownloadRecord(id, fname, url, mimeType ?: "application/octet-stream", size))
            }
            Toast.makeText(this, "Download iniciado", Toast.LENGTH_SHORT).show()
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val reqUrl = request?.url?.toString() ?: return null
                val mainUrl = tab.url
                val reqHost = UrlUtils.extractHost(reqUrl)
                val pageHost = UrlUtils.extractHost(mainUrl)
                val resolved = SiteSettingsStore.resolve(this@MainActivity, mainUrl)
                val blocked = resolved.adBlockEnabled && AdBlocker.shouldBlock(this@MainActivity, reqHost, pageHost, request.isForMainFrame, tab.id)
                NetworkLogStore.record(reqUrl, blocked)
                if (blocked) return AdBlocker.emptyResponse()
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                when (val action = IntentFirewall.inspect(this@MainActivity, u, request.isForMainFrame, request.hasGesture())) {
                    IntentFirewall.Action.AllowWebView -> return false
                    IntentFirewall.Action.Block -> return true
                    is IntentFirewall.Action.LoadFallback -> {
                        view?.loadUrl(action.url)
                        return true
                    }
                    is IntentFirewall.Action.ConfirmExternal -> {
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setTitle("Abrir aplicativo externo?")
                            .setMessage("Destino: ${action.displayLabel}")
                            .setNegativeButton(R.string.cancel, null)
                            .setPositiveButton("Abrir") { _, _ ->
                                runCatching { startActivity(action.intent) }
                            }
                            .show()
                        return true
                    }
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                val target = url.orEmpty()
                tab.url = target
                AdBlocker.resetTabCounter(tab.id)
                if (tab == currentTab()) updateChrome()
                if (AppSettings.webrtcBlock(this@MainActivity)) {
                    view?.evaluateJavascript(PrivacyScripts.WEBRTC_BLOCK_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val target = url.orEmpty()
                tab.url = target
                tab.title = view?.title?.ifBlank { target } ?: target
                if (!tab.isPrivate && target.startsWith("http")) {
                    Store.addHistory(this@MainActivity, tab.title, target)
                }
                val resolved = SiteSettingsStore.resolve(this@MainActivity, target)
                if (resolved.cosmeticRules.isNotEmpty() && view != null) {
                    view.evaluateJavascript(PrivacyScripts.cosmeticCssJs(resolved.cosmeticRules), null)
                }
                if (view != null) {
                    UserScriptStore.injectMatching(this@MainActivity, view, target, resolved.jsEnabled)
                }
                if (AppSettings.colorMode(this@MainActivity) && view != null && tab == currentTab()) {
                    view.evaluateJavascript(PrivacyScripts.THEME_COLOR_JS) { raw ->
                        val hex = raw?.trim()?.trim('"').orEmpty()
                        if (hex.startsWith("#")) {
                            runCatching {
                                val parsed = Color.parseColor(hex)
                                val tinted = Color.argb(220, Color.red(parsed), Color.green(parsed), Color.blue(parsed))
                                unifiedBar.background?.setTint(tinted)
                            }
                        } else {
                            unifiedBar.background?.setTintList(null)
                        }
                    }
                }
                if (tab == currentTab()) updateChrome()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                Toast.makeText(this@MainActivity, "Aba reiniciada após falta de memória", Toast.LENGTH_SHORT).show()
                loadInCurrentTab(UrlUtils.HOME_URL)
                return true
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (tab != currentTab()) return
                progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                progressBar.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                tab.title = title?.ifBlank { tab.url } ?: tab.url
            }

            override fun onShowFileChooser(
                webView: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                fileUploadCallback?.onReceiveValue(null)
                fileUploadCallback = callback
                val intent = runCatching { params?.createIntent() }.getOrNull() ?: return false
                return runCatching {
                    fileChooserLauncher.launch(intent)
                    true
                }.getOrDefault(false)
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Localização")
                    .setMessage("Permitir que $origin acesse sua localização?")
                    .setNegativeButton("Bloquear") { _, _ -> callback?.invoke(origin, false, false) }
                    .setPositiveButton("Permitir") { _, _ -> callback?.invoke(origin, true, false) }
                    .show()
            }

            override fun onPermissionRequest(request: PermissionRequest?) {
                if (request == null) return
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Permissão solicitada")
                    .setMessage("Permitir acesso solicitado por ${request.origin}?")
                    .setNegativeButton("Negar") { _, _ -> request.deny() }
                    .setPositiveButton("Permitir") { _, _ -> request.grant(request.resources) }
                    .show()
            }
        }

    }

    private fun createTab(url: String, incognito: Boolean, switchTo: Boolean) {
        val wv = WebView(this)
        val tab = BrowserTab(webView = wv, isPrivate = incognito).apply {
            this.url = url
            this.title = if (url == UrlUtils.HOME_URL) getString(R.string.home_page) else url
        }
        configureWebView(tab, wv)
        tabs.add(tab)
        if (switchTo) switchToTab(tabs.lastIndex) else updateTabCount()
        if (url != UrlUtils.HOME_URL) tab.webView.loadUrl(url)
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        currentIndex = index
        val tab = tabs[index]
        webContainer.removeAllViews()
        if (tab.url == UrlUtils.HOME_URL) {
            homeView.visibility = View.VISIBLE
            webContainer.visibility = View.GONE
            unifiedBar.background?.setTintList(null)
        } else {
            homeView.visibility = View.GONE
            webContainer.visibility = View.VISIBLE
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            webContainer.addView(
                tab.webView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
        }
        showUnifiedBar()
        updateChrome()
    }

    private fun loadInCurrentTab(url: String) {
        val tab = currentTab() ?: return
        tab.url = url
        if (url == UrlUtils.HOME_URL) {
            homeView.visibility = View.VISIBLE
            webContainer.visibility = View.GONE
            unifiedBar.background?.setTintList(null)
        } else {
            homeView.visibility = View.GONE
            webContainer.visibility = View.VISIBLE
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            webContainer.addView(
                tab.webView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
            tab.webView.loadUrl(url)
        }
        updateChrome()
    }

    private fun updateChrome() {
        val tab = currentTab()
        updateTabCount()
        if (tab == null || tab.url == UrlUtils.HOME_URL) {
            urlDisplay.text = getString(R.string.home_page)
            urlLeadingIcon.setImageResource(R.drawable.ic_search)
            adblockCountBadge.visibility = View.GONE
        } else {
            urlDisplay.text = UrlUtils.extractHost(tab.url) ?: tab.url
            urlLeadingIcon.setImageResource(if (tab.url.startsWith("https://")) R.drawable.ic_lock else R.drawable.ic_search)
            val bc = AdBlocker.getTabBlockedCount(tab.id)
            if (bc > 0) {
                adblockCountBadge.text = bc.toString()
                adblockCountBadge.visibility = View.VISIBLE
            } else {
                adblockCountBadge.visibility = View.GONE
            }
        }
    }

    private fun updateTabCount() {
        tabCountText.text = tabs.size.toString()
    }

    // Paginated 5x2 Menu BottomSheet (65522.jpg / 65523.jpg)
    private fun showPaginatedMenuSheet() {
        val sheet = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_browser_menu, null)
        sheet.setContentView(view)

        val pager = view.findViewById<ViewPager2>(R.id.menuPager)
        val dotsContainer = view.findViewById<LinearLayout>(R.id.menuDotsContainer)
        val active = MenuLayoutStore.activeSpecs(this)
        val pages = active.chunked(MenuLayoutStore.PAGE_SIZE).ifEmpty { listOf(emptyList()) }
        val isWeb = currentTab()?.url?.startsWith("http") == true

        pager.adapter = MenuPagerAdapter(pages, isWeb) { spec ->
            if (spec.webPageOnly && !isWeb) {
                Toast.makeText(this, "Disponível ao abrir um site", Toast.LENGTH_SHORT).show()
                return@MenuPagerAdapter
            }
            sheet.dismiss()
            executeMenuAction(spec.id)
        }

        fun renderDots(selected: Int) {
            dotsContainer.removeAllViews()
            if (pages.size <= 1) return
            for (i in pages.indices) {
                val dot = View(this)
                dot.setBackgroundResource(if (i == selected) R.drawable.bg_dot_active else R.drawable.bg_dot_inactive)
                val lp = LinearLayout.LayoutParams(
                    if (i == selected) dp(14) else dp(5),
                    dp(5)
                ).apply { marginStart = dp(3); marginEnd = dp(3) }
                dot.layoutParams = lp
                dotsContainer.addView(dot)
            }
        }
        renderDots(0)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = renderDots(position)
        })

        view.findViewById<ImageButton>(R.id.btnMenuCustomize).setOnClickListener {
            sheet.dismiss()
            startActivity(Intent(this, MenuCustomizerActivity::class.java))
        }
        view.findViewById<ImageButton>(R.id.btnMenuExit).setOnClickListener {
            sheet.dismiss()
            performExitWithWipe()
        }
        view.findViewById<ImageButton>(R.id.btnMenuCollapse).setOnClickListener {
            sheet.dismiss()
        }

        sheet.show()
    }

    private fun performExitWithWipe() {
        val mask = DataCleaner.exitMask(this)
        if (mask != 0) {
            DataCleaner.schedulePendingWipe(this, mask)
            DataCleaner.applyNow(this, mask, currentTab()?.webView)
        }
        finishAffinity()
    }

    private fun executeMenuAction(id: String) {
        val tab = currentTab() ?: return
        when (id) {
            "settings" -> startActivity(Intent(this, SettingsActivity::class.java))
            "bookmarks" -> showBookmarksDialog()
            "add_bookmark" -> {
                Store.toggleBookmark(this, tab.title, tab.url)
                Toast.makeText(this, "Favorito adicionado", Toast.LENGTH_SHORT).show()
            }
            "downloads" -> showDownloadsDialog()
            "history" -> showHistoryDialog()
            "user_agent" -> showUserAgentDialog()
            "desktop" -> {
                val next = !AppSettings.desktopMode(this)
                AppSettings.setDesktopMode(this, next)
                applyUserAgent(tab.webView, next)
                tab.webView.reload()
                Toast.makeText(this, if (next) "Modo desktop ativado" else "Modo móvel ativado", Toast.LENGTH_SHORT).show()
            }
            "orientation" -> cycleOrientation()
            "text_size" -> showTextSizeDialog()
            "resources" -> showResourcesDialog()
            "site_settings" -> showSiteSettingsDialog(tab.url)
            "translate" -> loadInCurrentTab(BrowserTools.buildTranslateUrl(tab.url) ?: UrlUtils.HOME_URL)
            "qr" -> launchQrFallback()
            "adblock" -> {
                val next = !AppSettings.blockAds(this)
                AppSettings.setBlockAds(this, next)
                Toast.makeText(this, if (next) "Bloqueador ativado" else "Bloqueador pausado", Toast.LENGTH_SHORT).show()
            }
            "view_source" -> loadInCurrentTab("view-source:${tab.url}")
            "add_home" -> pinCurrentShortcut(tab)
            "incognito" -> createTab(UrlUtils.HOME_URL, incognito = true, switchTo = true)
            "dark_mode" -> {
                val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                AppCompatDelegate.setDefaultNightMode(
                    if (night) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES
                )
            }
            "reader" -> tab.webView.evaluateJavascript(PrivacyScripts.READER_MODE_JS, null)
            "read_aloud" -> {
                ttsBar.visibility = View.VISIBLE
                tab.webView.evaluateJavascript(PrivacyScripts.EXTRACT_TEXT_JS) { raw ->
                    val text = raw?.trim()?.trim('"')?.replace("\\n", " ")?.replace("\\\"", "\"").orEmpty()
                    ttsController.start(text)
                }
            }
            "find" -> {
                findBar.visibility = View.VISIBLE
                findInput.requestFocus()
            }
            "network_log" -> showNetworkLogDialog()
            "mark_ad" -> {
                tab.webView.evaluateJavascript(PrivacyScripts.ELEMENT_PICKER_JS, null)
                Toast.makeText(this, "Toque no anúncio para ocultar neste site", Toast.LENGTH_LONG).show()
            }
            "show_images" -> {
                val next = !AppSettings.showImages(this)
                AppSettings.setShowImages(this, next)
                tab.webView.settings.loadsImagesAutomatically = next
                Toast.makeText(this, if (next) "Imagens ativadas" else "Imagens bloqueadas", Toast.LENGTH_SHORT).show()
            }
            "save_offline" -> saveOfflineMht(tab)
            "print_pdf" -> printCurrentPage(tab)
            "share" -> BrowserTools.shareUrl(this, tab.title, tab.url)
            "open_external" -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(tab.url))) }
            "clear_data" -> {
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    private fun applyUserAgent(wv: WebView, desktop: Boolean) {
        wv.settings.userAgentString = if (desktop) AppSettings.DESKTOP_UA else {
            val preset = AppSettings.uaPreset(this)
            BrowserTools.resolveUserAgent(preset, AppSettings.customUa(this), WebSettings.getDefaultUserAgent(this))
        }
    }

    private fun cycleOrientation() {
        val next = when (AppSettings.orientationMode(this)) {
            "auto" -> "portrait"
            "portrait" -> "landscape"
            else -> "auto"
        }
        AppSettings.setOrientationMode(this, next)
        applyOrientation()
        Toast.makeText(this, "Orientação: $next", Toast.LENGTH_SHORT).show()
    }

    private fun applyOrientation() {
        requestedOrientation = when (AppSettings.orientationMode(this)) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun showTextSizeDialog() {
        val slider = SeekBar(this).apply {
            max = 150
            progress = (AppSettings.textZoom(this@MainActivity) - 50).coerceIn(0, 150)
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Tamanho do texto (${AppSettings.textZoom(this)}%)")
            .setView(slider)
            .setPositiveButton(R.string.ok) { _, _ ->
                val zoom = 50 + slider.progress
                AppSettings.setTextZoom(this, zoom)
                currentTab()?.webView?.settings?.textZoom = zoom
            }
            .show()
    }

    private fun showResourcesDialog() {
        val media = NetworkLogStore.snapshotMedia()
        if (media.isEmpty()) {
            Toast.makeText(this, "Nenhuma mídia detectada ainda", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = media.map { "[${it.kind}] ${it.host} — ${it.url.takeLast(36)}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Detector de recursos (${media.size})")
            .setItems(labels) { _, which ->
                copyText(media[which].url)
                Toast.makeText(this, "URL copiada!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showNetworkLogDialog() {
        val logs = NetworkLogStore.snapshotLogs()
        if (logs.isEmpty()) {
            Toast.makeText(this, "Sem requisições no buffer", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = logs.take(40).map { "${if (it.blocked) "[BLQ]" else "[OK]"} [${it.type}] ${it.host}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Log de rede (${logs.size}/300)")
            .setItems(labels) { _, which ->
                val entry = logs[which]
                if (entry.host.isNotBlank()) {
                    AppSettings.setAdblockWhitelist(this, AppSettings.adblockWhitelist(this) + entry.host); AdBlocker.syncFromPrefs(this) // Quick info or copy
                    copyText(entry.url)
                    Toast.makeText(this, "URL copiada: ${entry.host}", Toast.LENGTH_SHORT).show()
                }
            }
            .setNeutralButton("Limpar") { _, _ -> NetworkLogStore.clear() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showSiteSettingsDialog(url: String) {
        val host = UrlUtils.normalizeHost(url) ?: return
        val resolved = SiteSettingsStore.resolve(this, host)
        val items = arrayOf(
            "Relaxar proteções só nesta aba (${if (resolved.relaxedThisSession) "ATIVO" else "OFF"})",
            "Bloqueador neste site: ${if (resolved.adBlockEnabled) "ON" else "OFF"}",
            "JavaScript neste site: ${if (resolved.jsEnabled) "ON" else "OFF"}",
            "Desktop neste site: ${if (resolved.desktopMode) "ON" else "OFF"}",
            "Regras cosméticas salvas: ${resolved.cosmeticRules.size}"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(host)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        SiteSettingsStore.relaxForSession(host)
                        currentTab()?.webView?.reload()
                        Toast.makeText(this, "Proteções relaxadas só nesta sessão", Toast.LENGTH_SHORT).show()
                    }
                    1 -> SiteSettingsStore.update(this, host) { it.copy(adBlockEnabled = !resolved.adBlockEnabled) }
                    2 -> SiteSettingsStore.update(this, host) { it.copy(jsEnabled = !resolved.jsEnabled) }
                    3 -> SiteSettingsStore.update(this, host) { it.copy(desktopMode = !resolved.desktopMode) }
                    4 -> SiteSettingsStore.update(this, host) { it.copy(cosmeticRules = emptyList()) }
                }
            }
            .show()
    }

    private fun saveOfflineMht(tab: BrowserTab) {
        val dir = File(filesDir, "offline").apply { mkdirs() }
        val file = File(dir, "atlas_${System.currentTimeMillis()}.mht")
        tab.webView.saveWebArchive(file.absolutePath, false) { saved ->
            if (!saved.isNullOrBlank()) {
                Toast.makeText(this, "Página salva offline (.mht)", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Falha .mht — usando Imprimir/PDF", Toast.LENGTH_SHORT).show()
                printCurrentPage(tab)
            }
        }
    }

    private fun printCurrentPage(tab: BrowserTab) {
        val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
        val adapter = tab.webView.createPrintDocumentAdapter(tab.title.ifBlank { "Atlas" })
        pm.print(tab.title.ifBlank { "Atlas" }, adapter, PrintAttributes.Builder().build())
    }

    private fun pinCurrentShortcut(tab: BrowserTab) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            Toast.makeText(this, "Launcher não suporta atalho fixado", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(tab.url)
        }
        val info = ShortcutInfoCompat.Builder(this, "atlas_${tab.url.hashCode()}")
            .setShortLabel(tab.title.take(18).ifBlank { "Atalho" })
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.requestPinShortcut(this, info, null)
    }

    private fun launchQrFallback() {
        val intent = Intent("com.google.zxing.client.android.SCAN")
        if (intent.resolveActivity(packageManager) != null) {
            runCatching { startActivity(intent) }
        } else {
            Toast.makeText(this, "Instale um leitor QR compatível ou cole a URL", Toast.LENGTH_SHORT).show()
        }
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Atlas", text))
    }

    private fun showUserAgentDialog() {
        val presets = UserAgentPreset.values()
        val names = presets.map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.user_agent)
            .setItems(names) { _, which ->
                val p = presets[which]
                AppSettings.setUaPreset(this, p)
                currentTab()?.let {
                    applyUserAgent(it.webView, false)
                    it.webView.reload()
                }
            }
            .show()
    }

    private fun showTabsSheet() {
        val sheet = BottomSheetDialog(this)
        val view = layoutInflater.inflate(R.layout.sheet_tabs, null)
        sheet.setContentView(view)

        val list = view.findViewById<RecyclerView>(R.id.tabsList)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = TabsAdapter(
            tabs = tabs,
            current = currentIndex,
            onSelect = { idx ->
                sheet.dismiss()
                switchToTab(idx)
            },
            onClose = { idx ->
                closeTab(idx)
                sheet.dismiss()
            }
        )
        view.findViewById<View>(R.id.btnNewTab).setOnClickListener {
            sheet.dismiss()
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        }
        view.findViewById<View>(R.id.btnNewPrivateTab).setOnClickListener {
            sheet.dismiss()
            createTab(UrlUtils.HOME_URL, incognito = true, switchTo = true)
        }
        view.findViewById<View>(R.id.btnUndoCloseTab)?.setOnClickListener {
            val last = Store.popLastClosedTab(this)
            if (last != null) {
                sheet.dismiss()
                createTab(last.url, incognito = false, switchTo = true)
            } else {
                Toast.makeText(this, "Nenhuma aba fechada recentemente", Toast.LENGTH_SHORT).show()
            }
        }
        view.findViewById<View>(R.id.btnCloseAllTabs)?.setOnClickListener {
            sheet.dismiss()
            tabs.forEach { runCatching { it.webView.destroy() } }
            tabs.clear()
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        }
        sheet.show()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val removed = tabs.removeAt(index)
        if (!removed.isPrivate && removed.url != UrlUtils.HOME_URL) {
            Store.pushClosedTab(this, removed.title, removed.url, removed.isPrivate)
        }
        runCatching { removed.webView.destroy() }
        if (tabs.isEmpty()) {
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        } else {
            switchToTab(index.coerceAtMost(tabs.lastIndex))
        }
    }

    private fun showBookmarksDialog() {
        val items = Store.bookmarks(this)
        if (items.isEmpty()) {
            Toast.makeText(this, "Nenhum favorito salvo", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.bookmarks)
            .setItems(items.map { it.title }.toTypedArray()) { _, which -> loadInCurrentTab(items[which].url) }
            .show()
    }

    private fun showHistoryDialog() {
        val items = Store.history(this)
        if (items.isEmpty()) {
            Toast.makeText(this, "Histórico vazio", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history)
            .setItems(items.map { "${it.title}\n${it.url}" }.toTypedArray()) { _, which -> loadInCurrentTab(items[which].url) }
            .setNeutralButton("Limpar") { _, _ -> Store.clearHistory(this) }
            .show()
    }

    private fun showDownloadsDialog() {
        val items = DownloadStore.list(this)
        if (items.isEmpty()) {
            Toast.makeText(this, "Nenhum download registrado", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.downloads)
            .setItems(items.map { it.filename }.toTypedArray()) { _, _ -> }
            .show()
    }

    private fun showAddShortcutDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val titleIn = EditText(this).apply { hint = "Nome" }
        val urlIn = EditText(this).apply { hint = "https://..." }
        box.addView(titleIn); box.addView(urlIn)
        MaterialAlertDialogBuilder(this)
            .setTitle("Novo atalho")
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton("Adicionar") { _, _ ->
                val t = titleIn.text.toString().trim()
                val u = UrlUtils.toUrl(urlIn.text.toString().trim(), "duckduckgo", "") ?: ""
                if (t.isNotEmpty() && u.startsWith("http")) {
                    Store.addOrUpdateShortcut(this, t, u)
                    refreshSpeedDial()
                }
            }
            .show()
    }

    private fun showShortcutOptions(item: ShortcutItem) {
        MaterialAlertDialogBuilder(this)
            .setTitle(item.label)
            .setItems(arrayOf("Abrir", "Remover")) { _, which ->
                if (which == 0) loadInCurrentTab(item.url)
                else {
                    Store.removeShortcut(this, item.url)
                    refreshSpeedDial()
                }
            }
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private class AtlasJsBridge(private val activity: MainActivity) {
        @JavascriptInterface
        fun onCosmeticPicked(host: String, selector: String) {
            activity.runOnUiThread {
                SiteSettingsStore.addCosmeticRule(activity, host, selector)
                Toast.makeText(activity, "Regra salva: $selector", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private class SpeedDialAdapter(
        private val items: List<ShortcutItem>,
        private val dark: Boolean,
        private val overWallpaper: Boolean,
        private val onClick: (ShortcutItem) -> Unit,
        private val onLongClick: (ShortcutItem) -> Unit,
        private val onAdd: () -> Unit
    ) : RecyclerView.Adapter<SpeedDialAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val badge: ImageView = v.findViewById(R.id.shortcutBadge)
            val label: TextView = v.findViewById(R.id.shortcutLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_speed_dial, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            if (position == items.size) {
                holder.badge.setImageDrawable(MonogramDrawable("+", "add", dark, overWallpaper))
                holder.label.text = "Adicionar"
                holder.label.setTextColor(if (overWallpaper || dark) Color.WHITE else Color.parseColor("#111318"))
                holder.itemView.setOnClickListener { onAdd() }
                holder.itemView.setOnLongClickListener(null)
                return
            }
            val item = items[position]
            holder.badge.setImageDrawable(MonogramDrawable(item.label, item.url, dark, overWallpaper))
            holder.label.text = item.label
            holder.label.setTextColor(if (overWallpaper || dark) Color.WHITE else Color.parseColor("#111318"))
            holder.itemView.setOnClickListener { onClick(item) }
            holder.itemView.setOnLongClickListener { onLongClick(item); true }
        }

        override fun getItemCount(): Int = items.size + 1
    }

    private class MenuPagerAdapter(
        private val pages: List<List<MenuActionSpec>>,
        private val isWeb: Boolean,
        private val onAction: (MenuActionSpec) -> Unit
    ) : RecyclerView.Adapter<MenuPagerAdapter.PageVH>() {

        class PageVH(v: View) : RecyclerView.ViewHolder(v) {
            val grid: RecyclerView = v.findViewById(R.id.menuPageGrid)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageVH =
            PageVH(LayoutInflater.from(parent.context).inflate(R.layout.item_menu_page, parent, false))

        override fun onBindViewHolder(holder: PageVH, position: Int) {
            val items = pages[position]
            holder.grid.layoutManager = GridLayoutManager(holder.itemView.context, 5)
            holder.grid.adapter = object : RecyclerView.Adapter<TileVH>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TileVH =
                    TileVH(LayoutInflater.from(parent.context).inflate(R.layout.item_menu_tile, parent, false))
                override fun onBindViewHolder(h: TileVH, pos: Int) {
                    val spec = items[pos]
                    h.icon.setImageResource(spec.iconRes)
                    h.label.setText(spec.labelRes)
                    h.itemView.alpha = if (spec.webPageOnly && !isWeb) 0.35f else 1.0f
                    h.itemView.setOnClickListener { onAction(spec) }
                }
                override fun getItemCount(): Int = items.size
            }
        }

        override fun getItemCount(): Int = pages.size

        class TileVH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.menuTileIcon)
            val label: TextView = v.findViewById(R.id.menuTileLabel)
        }
    }

    private class TabsAdapter(
        private val tabs: List<BrowserTab>,
        private val current: Int,
        private val onSelect: (Int) -> Unit,
        private val onClose: (Int) -> Unit
    ) : RecyclerView.Adapter<TabsAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val title: TextView = v.findViewById(R.id.tabItemTitle)
            val url: TextView = v.findViewById(R.id.tabItemUrl)
            val close: ImageButton = v.findViewById(R.id.btnCloseTab)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val t = tabs[position]
            holder.title.text = (if (t.isPrivate) "[Anônima] " else "") + t.title
            holder.url.text = UrlUtils.extractHost(t.url) ?: t.url
            holder.itemView.alpha = if (position == current) 1.0f else 0.72f
            holder.itemView.setOnClickListener { onSelect(position) }
            holder.close.setOnClickListener { onClose(position) }
        }

        override fun getItemCount(): Int = tabs.size
    }
}
