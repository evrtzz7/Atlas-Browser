package com.project.atlas

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.app.Dialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.util.Rational
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.widget.HorizontalScrollView
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.TextWatcher
import android.text.TextUtils
import com.project.atlas.data.SavedItem
import android.view.Gravity
import android.view.GestureDetector
import androidx.appcompat.widget.PopupMenu
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.appcompat.app.AlertDialog
import androidx.webkit.ProfileStore
import com.google.android.material.snackbar.Snackbar
import androidx.core.view.WindowInsetsControllerCompat
import android.webkit.SslErrorHandler
import android.net.http.SslError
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
import androidx.core.view.doOnLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.project.atlas.adblock.AdBlocker
import com.project.atlas.core.ErrorPage
import com.project.atlas.core.ActionRegistry
import com.project.atlas.core.AtlasDownloader
import com.project.atlas.core.BrowserTab
import com.project.atlas.core.ContextMenuStore
import com.project.atlas.core.BrowserTools
import com.project.atlas.core.DataCleaner
import com.project.atlas.core.IntentFirewall
import com.project.atlas.core.MenuActionSpec
import com.project.atlas.core.MenuLayoutStore
import com.project.atlas.core.NetworkLogStore
import com.project.atlas.core.PrivacyScripts
import com.project.atlas.core.TtsReaderController
import com.project.atlas.core.HomeSwipeHelper
import com.project.atlas.core.SearchSuggestions
import com.project.atlas.core.UrlUtils
import com.project.atlas.ui.EdgeSwipeIndicatorView
import com.project.atlas.core.UserAgentPreset
import com.project.atlas.data.AppSettings
import android.app.DownloadManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.URLUtil
import com.project.atlas.data.DownloadRecord
import com.project.atlas.data.DownloadStore
import com.project.atlas.data.ResolvedSiteSettings
import com.project.atlas.data.ShortcutItem
import com.project.atlas.data.SiteSettingsStore
import com.project.atlas.data.Store
import com.project.atlas.data.SessionStore
import com.project.atlas.core.KeepAliveService
import com.project.atlas.ui.MonogramDrawable
import com.project.atlas.ui.WallpaperManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    companion object {
        private const val BLOB_INTERCEPTOR_JS = """
            (function() {
              if (window.__atlasBlobHookInstalled) return;
              window.__atlasBlobHookInstalled = true;
              window.__atlasBlobCache = window.__atlasBlobCache || Object.create(null);

              var origCreate = URL.createObjectURL;
              if (typeof origCreate === 'function') {
                URL.createObjectURL = function(obj) {
                  var u = origCreate.call(URL, obj);
                  try {
                    if (obj && typeof Blob !== 'undefined' && obj instanceof Blob) {
                      window.__atlasBlobCache[u] = obj;
                    }
                  } catch (e) {}
                  return u;
                };
              }

              var origRevoke = URL.revokeObjectURL;
              if (typeof origRevoke === 'function') {
                URL.revokeObjectURL = function(u) {
                  setTimeout(function() {
                    try { delete window.__atlasBlobCache[u]; } catch (e) {}
                    try { origRevoke.call(URL, u); } catch (e) {}
                  }, 60000);
                };
              }

              function bytesToBase64(bytes) {
                var binary = '';
                var chunk = 0x8000;
                for (var i = 0; i < bytes.length; i += chunk) {
                  binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                }
                return btoa(binary);
              }

              function streamToBridge(blob, filename, fallbackMime) {
                var bridge = window.AtlasBlobBridge;
                if (!bridge) return false;
                var mime = (blob && blob.type) ? blob.type : (fallbackMime || 'application/octet-stream');
                if (typeof bridge.onBlobStart === 'function' &&
                    typeof bridge.onBlobChunk === 'function' &&
                    typeof bridge.onBlobEnd === 'function') {
                  var sessionId = bridge.onBlobStart(filename || '', mime, blob.size || -1);
                  if (!sessionId || Number(sessionId) <= 0) {
                    if (typeof bridge.onBlobError === 'function') bridge.onBlobError('Falha ao criar arquivo de destino');
                    return true;
                  }
                  var sliceSize = 384 * 1024;
                  var offset = 0;
                  function pump() {
                    if (offset >= blob.size) {
                      bridge.onBlobEnd(sessionId);
                      return;
                    }
                    var end = Math.min(offset + sliceSize, blob.size);
                    blob.slice(offset, end).arrayBuffer().then(function(buf) {
                      var ok = bridge.onBlobChunk(sessionId, bytesToBase64(new Uint8Array(buf)));
                      if (!ok) return;
                      offset = end;
                      setTimeout(pump, 0);
                    }).catch(function(err) {
                      if (typeof bridge.onBlobAbort === 'function') bridge.onBlobAbort(sessionId, String(err));
                      else if (typeof bridge.onBlobError === 'function') bridge.onBlobError(String(err));
                    });
                  }
                  pump();
                  return true;
                }
                return false;
              }

              function interceptAnchor(a) {
                if (!a) return false;
                var href = a.getAttribute('href') || a.href || '';
                if (!href) return false;
                var lower = href.toLowerCase();
                var isBlob = lower.indexOf('blob:') === 0;
                var isData = lower.indexOf('data:') === 0 && a.hasAttribute('download');
                if (!isBlob && !isData) return false;
                var bridge = window.AtlasBlobBridge;
                if (!bridge) return false;
                var fname = a.getAttribute('download') || '';
                if (isData) {
                  fetch(href).then(function(r) { return r.blob(); }).then(function(blob) {
                    streamToBridge(blob, fname, blob.type || '');
                  }).catch(function(err) {
                    if (typeof bridge.onBlobError === 'function') bridge.onBlobError(String(err));
                  });
                  return true;
                }
                var cached = window.__atlasBlobCache && window.__atlasBlobCache[href];
                if (cached) {
                  return streamToBridge(cached, fname, cached.type || '');
                }
                fetch(href).then(function(r) { return r.blob(); }).then(function(blob) {
                  streamToBridge(blob, fname, blob.type || '');
                }).catch(function(err) {
                  if (typeof bridge.onBlobError === 'function') bridge.onBlobError(String(err));
                });
                return true;
              }

              var origClick = HTMLAnchorElement.prototype.click;
              HTMLAnchorElement.prototype.click = function() {
                try {
                  if (interceptAnchor(this)) return;
                } catch (e) {}
                return origClick.apply(this, arguments);
              };

              document.addEventListener('click', function(e) {
                try {
                  var el = e.target;
                  while (el && el.tagName !== 'A') el = el.parentElement;
                  if (el && interceptAnchor(el)) {
                    e.preventDefault();
                    e.stopPropagation();
                  }
                } catch (err) {}
              }, true);
            })();
        """


        const val EXTRA_OPEN_APPEARANCE_EDITOR = "open_appearance_editor"
    }

    private lateinit var webContainer: FrameLayout
    private lateinit var homeView: View
    private lateinit var statusBarScrim: View
    private lateinit var homeWallpaper: ImageView
    private lateinit var homeScrim: View
    private lateinit var homeBrandTitle: TextView
    private lateinit var speedDialGrid: RecyclerView
    private lateinit var homeShortcutsContainer: LinearLayout

    private lateinit var unifiedBar: LinearLayout
    private var privateSessionActive = false
    private val privateProfileName = "atlas-private"
    private lateinit var urlPill: LinearLayout
    private lateinit var urlLeadingIcon: ImageView
    private lateinit var urlDisplay: TextView
    private lateinit var adblockCountBadge: TextView
    private lateinit var btnQrScan: ImageButton
    private lateinit var btnStopReload: ImageButton
    private lateinit var btnDetectorPill: TextView
    private lateinit var btnExitFullscreen: TextView
    private var isFullscreen = false
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var fullscreenContainer: FrameLayout? = null
    private var videoOverlayRoot: FrameLayout? = null
    private var videoLockShield: View? = null
    private var videoControlsBar: LinearLayout? = null
    private var videoLeftControlsBar: LinearLayout? = null
    private var videoHudPill: TextView? = null
    private var videoSideHud: LinearLayout? = null
    private var videoSideTitle: TextView? = null
    private var videoSideValue: TextView? = null
    private var videoSideBarFill: View? = null
    private var videoPlaybackSpeed: Float = 1.0f
    private var videoScaleMode: String = "contain"
    private var videoTopBackButton: ImageButton? = null
    private var videoSpeedPicker: LinearLayout? = null
    private var videoFitPicker: LinearLayout? = null
    private var videoLockButton: ImageButton? = null
    private var videoScreenLocked: Boolean = false
    private val videoOverlayHandler = Handler(Looper.getMainLooper())
    private val hideVideoControlsRunnable = Runnable {
        if (!videoScreenLocked) {
            videoControlsBar?.visibility = View.GONE
            videoLeftControlsBar?.visibility = View.GONE
            videoTopBackButton?.visibility = View.GONE
            videoSpeedPicker?.visibility = View.GONE
            videoFitPicker?.visibility = View.GONE
            videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.visibility = View.GONE
            videoOverlayRoot?.findViewWithTag<View>("video_speed_badge")?.visibility = View.GONE
        }
    }
    private val hideVideoHudRunnable = Runnable {
        videoHudPill?.visibility = View.GONE
        videoSideHud?.visibility = View.GONE
    }
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private var pendingWebPermissionRequest: PermissionRequest? = null
    private val webPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val req = pendingWebPermissionRequest ?: return@registerForActivityResult
        pendingWebPermissionRequest = null
        val allowedResources = mutableListOf<String>()
        for (res in req.resources) {
            when (res) {
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> {
                    val ok = results[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (ok) allowedResources.add(res)
                }
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> {
                    val ok = results[Manifest.permission.CAMERA] == true ||
                        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (ok) allowedResources.add(res)
                }
                else -> allowedResources.add(res)
            }
        }
        if (allowedResources.isNotEmpty()) {
            runCatching { req.grant(allowedResources.toTypedArray()) }
        } else {
            runCatching { req.deny() }
            showDarkSnackbar("Permissão negada para este site")
        }
    }
    private var isExitingCustomView = false
    private var previousOrientationBeforeVideo: Int? = null
    private val barRect = Rect()
    private var barSwipeTracking = false
    private var barSwipeConsumed = false
    private var barSwipeStartX = 0f
    private var barSwipeStartY = 0f
    private lateinit var btnTabs: FrameLayout
    private lateinit var tabCountText: TextView
    private lateinit var btnMenu: ImageButton
    private lateinit var edgeSwipeIndicator: EdgeSwipeIndicatorView
    private lateinit var homeSwipeHelper: HomeSwipeHelper

    private val qrScannerLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val qrText = result.data?.getStringExtra(QrScannerActivity.EXTRA_QR_RESULT)?.trim().orEmpty()
            if (qrText.isNotEmpty()) {
                val target = if (qrText.startsWith("http://") || qrText.startsWith("https://")) {
                    qrText
                } else {
                    UrlUtils.toUrl(qrText, AppSettings.searchEngine(this), AppSettings.customSearchUrl(this)) ?: qrText
                }
                loadInCurrentTab(target)
            }
        }
    }
    private lateinit var progressBar: ProgressBar

    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView

    private lateinit var omniboxOverlay: FrameLayout
    private lateinit var omniboxCard: LinearLayout
    private lateinit var omniboxInput: EditText
    private lateinit var omniboxSuggestions: LinearLayout
    private lateinit var btnOmniboxClear: ImageButton
    private lateinit var btnOmniboxGo: ImageButton
    private var lastSysTop: Int = 0
    private var lastSysBottom: Int = 0
    private var animatingSwitch = false

    private lateinit var tabStripScroll: LinearLayout
    private lateinit var tabStripContainer: LinearLayout
    private lateinit var twoRowNavBar: LinearLayout
    private lateinit var twoRowTabCountText: TextView

    private lateinit var appearanceEditorDock: LinearLayout
    private lateinit var appearanceTabsRow: LinearLayout
    private lateinit var appearanceBody: LinearLayout
    private var activeAppearanceTab = 0

    private lateinit var ttsBar: LinearLayout
    private lateinit var ttsStatus: TextView
    private lateinit var btnTtsSpeed: TextView
    private lateinit var btnTtsToggle: TextView

    private val tabs = mutableListOf<BrowserTab>()
    private var currentIndex = 0
    private var fileUploadCallback: ValueCallback<Array<Uri>>? = null
    private var barHidden = false
    private var defaultBarColor = 0
    private val uiHandler = Handler(Looper.getMainLooper())
    private val detectorPillScheduled = AtomicBoolean(false)
    @Volatile
    private var lastDetectorPillUpdateMs = 0L
    private val detectorPillRunnable = Runnable {
        detectorPillScheduled.set(false)
        lastDetectorPillUpdateMs = SystemClock.uptimeMillis()
        updateDetectorPill()
    }

    private lateinit var ttsController: TtsReaderController

    private val resourceDetectorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val playUrl = result.data?.getStringExtra(ResourceDetectorActivity.EXTRA_PLAY_URL)
        if (!playUrl.isNullOrBlank()) loadInCurrentTab(playUrl)
    }

    private var pendingDataHubUrl: Boolean = false
    private var defaultUserAgentCache: String? = null
    private var lastToolbarIsHome: Boolean? = null
    private var lastToolbarPos: String? = null
    private var activeDownloadBanner: View? = null
    private var dismissDownloadBannerRunnable: Runnable? = null
    private var omniboxSuggestRunnable: Runnable? = null

    private val dataHubLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val url = result.data?.getStringExtra(DataHubActivity.EXTRA_OPEN_URL)
        if (!url.isNullOrBlank()) {
            pendingDataHubUrl = true
            val openInNewTab = result.data?.getBooleanExtra(DataHubActivity.EXTRA_OPEN_IN_NEW_TAB, false) == true
            if (openInNewTab) {
                createTab(url, incognito = false, switchTo = true)
            } else {
                loadInCurrentTab(url)
            }
        }
    }

    private val appearanceWallpaperPicker = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val ok = WallpaperManager.saveFromUri(this, uri)
            refreshWallpaper()
            Toast.makeText(this, if (ok) "Wallpaper atualizado!" else "Falha ao carregar imagem", Toast.LENGTH_SHORT).show()
        }
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileUploadCallback ?: return@registerForActivityResult
        fileUploadCallback = null
        val uris: Array<Uri>? = try {
            if (result.resultCode == RESULT_OK) {
                extractSelectedUris(result.data)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
        runCatching { callback.onReceiveValue(uris) }
    }

    private fun extractSelectedUris(data: Intent?): Array<Uri>? {
        if (data == null) return null
        val collected = LinkedHashSet<Uri>()
        data.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { collected.add(it) }
            }
        }
        data.data?.let { collected.add(it) }
        if (collected.isEmpty()) {
            data.dataString?.takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { Uri.parse(raw) }.getOrNull()?.let { collected.add(it) }
            }
        }
        return if (collected.isEmpty()) null else collected.toTypedArray()
    }

    private fun resolveAcceptMimeTypes(acceptTypes: Array<String>?): List<String> {
        if (acceptTypes.isNullOrEmpty()) return listOf("*/*")
        val mimeMap = MimeTypeMap.getSingleton()
        val resolved = LinkedHashSet<String>()
        for (rawEntry in acceptTypes) {
            for (token in rawEntry.split(",")) {
                val cleaned = token.trim().lowercase(Locale.ROOT)
                if (cleaned.isEmpty()) continue
                when {
                    cleaned == "*/*" -> return listOf("*/*")
                    cleaned.startsWith(".") -> {
                        val ext = cleaned.removePrefix(".")
                        mimeMap.getMimeTypeFromExtension(ext)?.let { resolved.add(it) }
                    }
                    cleaned.contains("/") -> resolved.add(cleaned)
                    else -> {
                        mimeMap.getMimeTypeFromExtension(cleaned)?.let { resolved.add(it) }
                    }
                }
            }
        }
        return if (resolved.isEmpty()) listOf("*/*") else resolved.toList()
    }

    private fun buildFileChooserIntent(params: WebChromeClient.FileChooserParams?): Intent {
        val mimeTypes = resolveAcceptMimeTypes(params?.acceptTypes)
        val allowMultiple = params?.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
        val contentIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (mimeTypes.size == 1) {
                type = mimeTypes[0]
            } else {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            }
            if (allowMultiple) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
        val title = params?.title?.takeIf { !it.isNullOrBlank() } ?: "Selecionar arquivo"
        return Intent.createChooser(contentIntent, title).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pendingMask = DataCleaner.consumePendingWipe(this)
        AdBlocker.syncFromPrefs(this)
        AtlasDownloader.cleanupPendingMediaStoreOrphans(this)
        applyOrientation()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)
        bindViews()
        setupTts()
        setupHomeView()
        setupBarAndGestures()
        setupOmnibox()
        setupFindBar()
        setupBackNavigation()

        val initialUrl = intent?.dataString
        val savedSession = SessionStore.load(this)
        if (savedSession.tabs.isNotEmpty()) {
            savedSession.tabs.forEachIndexed { idx, rt ->
                createTab(rt.url, incognito = false, switchTo = idx == savedSession.activeIndex)
                if (rt.title.isNotBlank()) tabs.lastOrNull()?.title = rt.title
            }
            if (!initialUrl.isNullOrBlank()) {
                createTab(initialUrl, incognito = false, switchTo = true)
            }
        } else if (!initialUrl.isNullOrBlank()) {
            createTab(initialUrl, incognito = false, switchTo = true)
        } else {
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        }

        applyToolbarPreferences()
        if (intent?.getBooleanExtra(EXTRA_OPEN_APPEARANCE_EDITOR, false) == true) {
            openAppearanceEditor()
        }
        window.decorView.post {
            if (pendingMask != 0) {
                DataCleaner.applyNow(this, pendingMask, null)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                runCatching { notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val url = intent.dataString
        if (!url.isNullOrBlank()) createTab(url, incognito = false, switchTo = true)
        if (intent.getBooleanExtra(EXTRA_OPEN_APPEARANCE_EDITOR, false)) {
            loadInCurrentTab(UrlUtils.HOME_URL)
            openAppearanceEditor()
        }
    }

    override fun onStart() {
        super.onStart()
        // Ao voltar para o app, cancela o cronômetro/notificação de segundo plano
        KeepAliveService.stop(this)
    }

    override fun onStop() {
        super.onStop()
        SessionStore.save(this, tabs, currentIndex)
        if (!isFinishing && !isChangingConfigurations) {
            KeepAliveService.start(this)
        }
    }

    override fun onResume() {
        super.onResume()
        AtlasDownloader.onDownloadCompleted = downloadCompletedListener
        val skipHeavyRefresh = pendingDataHubUrl
        pendingDataHubUrl = false
        if (customView == null) {
            applyOrientation()
            if (!skipHeavyRefresh) {
                applyToolbarPreferences()
            }
        } else {
            hideSystemBarsForFullscreen()
        }
        if (!skipHeavyRefresh) {
            refreshWallpaper()
        }
        refreshSystemGestureExclusion()
        applyTabLifecycleState(currentTab(), pauseInactive = true)
        AtlasDownloader.consumePendingCompleted()?.let { showDownloadCompletedBanner(it) }
    }

    override fun onPause() {
        if (AtlasDownloader.onDownloadCompleted === downloadCompletedListener) {
            AtlasDownloader.onDownloadCompleted = null
        }
        super.onPause()
        resetBarSwipe()
        if (::homeSwipeHelper.isInitialized) homeSwipeHelper.cancel()
        AdBlocker.flushStats(this)
        Store.flushPending()
        SessionStore.save(this, tabs, currentIndex)
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        val keepActiveRunning = inPip || customView != null
        tabs.forEachIndexed { idx, t ->
            val isCurrent = idx == currentIndex
            if (!isCurrent || !keepActiveRunning) {
                runCatching { t.webView.onPause() }
            }
            if (!isCurrent && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    t.webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (customView != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            unifiedBar.visibility = View.GONE
            statusBarScrim.visibility = View.GONE
            tabStripScroll.visibility = View.GONE
            btnDetectorPill.visibility = View.GONE
            btnExitFullscreen.visibility = View.GONE
            progressBar.visibility = View.GONE
            findBar.visibility = View.GONE
            omniboxOverlay.visibility = View.GONE
            appearanceEditorDock.visibility = View.GONE
            ttsBar.visibility = View.GONE
            fullscreenContainer?.visibility = View.VISIBLE
            hideSystemBarsForFullscreen()
        } else {
            if (customView != null) {
                fullscreenContainer?.visibility = View.VISIBLE
                unifiedBar.visibility = View.GONE
                statusBarScrim.visibility = View.GONE
                tabStripScroll.visibility = View.GONE
                btnDetectorPill.visibility = View.GONE
                btnExitFullscreen.visibility = View.GONE
                hideSystemBarsForFullscreen()
            } else {
                showSystemBarsAfterFullscreen()
                unifiedBar.visibility = View.VISIBLE
                btnExitFullscreen.visibility = View.GONE
                applyToolbarPreferences()
                updateDetectorPill()
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            WallpaperManager.evict()
        }
        if (level >= TRIM_MEMORY_RUNNING_LOW || level >= TRIM_MEMORY_UI_HIDDEN) {
            val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
            val hasVideoFullscreen = customView != null
            val active = currentTab()
            tabs.forEach { t ->
                if (t !== active && !inPip && !hasVideoFullscreen) {
                    runCatching {
                        t.webView.onPause()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            t.webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                        }
                    }
                }
            }
            if (level >= TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_COMPLETE) {
                if (active != null && !inPip && !hasVideoFullscreen) {
                    runCatching { active.webView.clearCache(false) }
                } else {
                    tabs.firstOrNull { it !== active }?.webView?.let {
                        runCatching { it.clearCache(false) }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            resetBarSwipe()
            if (::homeSwipeHelper.isInitialized) homeSwipeHelper.cancel()
        }
    }

    private fun resetBarSwipe() {
        barSwipeTracking = false
        barSwipeConsumed = false
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val barGesturesAllowed = !isFullscreen &&
            customView == null &&
            unifiedBar.visibility == View.VISIBLE &&
            omniboxOverlay.visibility != View.VISIBLE &&
            appearanceEditorDock.visibility != View.VISIBLE
        if (!barGesturesAllowed) {
            resetBarSwipe()
        } else {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    unifiedBar.getGlobalVisibleRect(barRect)
                    barRect.top -= dp(10)
                    barRect.bottom += dp(6)
                    if (barRect.contains(ev.rawX.toInt(), ev.rawY.toInt())) {
                        barSwipeTracking = true
                        barSwipeConsumed = false
                        barSwipeStartX = ev.rawX
                        barSwipeStartY = ev.rawY
                    } else {
                        resetBarSwipe()
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    resetBarSwipe()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (barSwipeTracking && !barSwipeConsumed) {
                        val dx = ev.rawX - barSwipeStartX
                        val dy = ev.rawY - barSwipeStartY
                        val horizThresh = dp(36).toFloat()
                        val vertThresh = dp(36).toFloat()
                        if (dy > vertThresh && abs(dy) > abs(dx) * 1.3f) {
                            resetBarSwipe()
                        } else if (abs(dx) > horizThresh && abs(dx) > abs(dy) * 1.45f) {
                            barSwipeConsumed = true
                            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancel)
                            cancel.recycle()
                            unifiedBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            if (tabs.size > 1) {
                                val next = if (dx < 0) (currentIndex + 1) % tabs.size else (currentIndex - 1 + tabs.size) % tabs.size
                                switchToTabAnimated(next, if (dx < 0) -1 else 1)
                            }
                            return true
                        } else if (dy < -vertThresh && abs(dy) > abs(dx) * 1.4f) {
                            barSwipeConsumed = true
                            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancel)
                            cancel.recycle()
                            unifiedBar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            openOmnibox()
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val swallowed = barSwipeConsumed
                    resetBarSwipe()
                    if (swallowed) return true
                }
            }
        }
        if (::homeSwipeHelper.isInitialized) {
            val handled = homeSwipeHelper.onDispatchTouchEvent(ev) { cancel ->
                super.dispatchTouchEvent(cancel)
            }
            if (handled) return true
        }
        return super.dispatchTouchEvent(ev)
    }

    private val downloadCompletedListener: (AtlasDownloader.CompletedDownload) -> Unit = { done ->
        showDownloadCompletedBanner(done)
    }

    private fun showDownloadCompletedBanner(done: AtlasDownloader.CompletedDownload) {
        if (isFinishing || isDestroyed) return
        val root = findViewById<FrameLayout>(R.id.rootContainer) ?: return

        dismissDownloadBannerRunnable?.let { uiHandler.removeCallbacks(it) }
        activeDownloadBanner?.let { root.removeView(it) }

        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_snackbar_via_dark)
            elevation = dp(22).toFloat()
            setPadding(dp(16), dp(12), dp(12), dp(12))
            alpha = 0f
            translationY = dp(12).toFloat()
        }

        val label = TextView(this).apply {
            text = "Download concluído: ${done.filename}"
            setTextColor(Color.parseColor("#F5F5F7"))
            textSize = 13.5f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        banner.addView(
            label,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        )

        val actionBtn = TextView(this).apply {
            text = "VISUALIZAR"
            setTextColor(Color.parseColor("#6698FF"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dismissDownloadBanner()
                startActivity(Intent(this@MainActivity, DownloadsActivity::class.java))
            }
        }
        banner.addView(
            actionBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val isTop = AppSettings.toolbarPosition(this) == "top"
        val barOffset = if (!isTop && ::unifiedBar.isInitialized && unifiedBar.visibility == View.VISIBLE) {
            dp(68)
        } else {
            dp(14)
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply {
            marginStart = dp(12)
            marginEnd = dp(12)
            bottomMargin = lastSysBottom + barOffset
        }

        root.addView(banner, lp)
        activeDownloadBanner = banner
        banner.animate().alpha(1f).translationY(0f).setDuration(180).start()

        val dismissTask = Runnable { dismissDownloadBanner() }
        dismissDownloadBannerRunnable = dismissTask
        uiHandler.postDelayed(dismissTask, 6000L)
    }

    private fun dismissDownloadBanner() {
        dismissDownloadBannerRunnable?.let { uiHandler.removeCallbacks(it) }
        dismissDownloadBannerRunnable = null
        val banner = activeDownloadBanner ?: return
        activeDownloadBanner = null
        banner.animate().alpha(0f).translationY(dp(10).toFloat()).setDuration(150).withEndAction {
            (banner.parent as? ViewGroup)?.removeView(banner)
        }.start()
    }

    override fun onDestroy() {
        if (privateSessionActive) deletePrivateProfile()
        if (AtlasDownloader.onDownloadCompleted === downloadCompletedListener) {
            AtlasDownloader.onDownloadCompleted = null
        }
        exitVideoFullscreen()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        uiHandler.removeCallbacksAndMessages(null)
        videoOverlayHandler.removeCallbacksAndMessages(null)
        resetBarSwipe()
        if (::homeSwipeHelper.isInitialized) homeSwipeHelper.cancel()
        AdBlocker.flushStats(this)
        ttsController.shutdown()
        fileUploadCallback?.let { cb ->
            fileUploadCallback = null
            runCatching { cb.onReceiveValue(null) }
        }
        tabs.forEach { tab ->
            runCatching {
                tab.webView.stopLoading()
                (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
                tab.webView.destroy()
            }
        }
        tabs.clear()
        super.onDestroy()
    }

    private fun bindViews() {
        webContainer = findViewById(R.id.webContainer)
        homeView = findViewById(R.id.homeView)
        statusBarScrim = findViewById(R.id.statusBarScrim)
        homeWallpaper = homeView.findViewById(R.id.homeWallpaper)
        homeScrim = homeView.findViewById(R.id.homeScrim)
        homeBrandTitle = homeView.findViewById(R.id.homeBrandTitle)
        speedDialGrid = homeView.findViewById(R.id.speedDialGrid)
        homeShortcutsContainer = homeView.findViewById(R.id.homeShortcutsContainer)

        unifiedBar = findViewById(R.id.unifiedBar)
        urlPill = findViewById(R.id.urlPill)
        urlLeadingIcon = findViewById(R.id.urlLeadingIcon)
        urlDisplay = findViewById(R.id.urlDisplay)
        adblockCountBadge = findViewById(R.id.adblockCountBadge)
        btnQrScan = findViewById(R.id.btnQrScan)
        btnStopReload = findViewById(R.id.btnStopReload)
        btnStopReload.setOnLongClickListener { showTabHistory(); true }
        btnDetectorPill = findViewById(R.id.btnDetectorPill)
        btnExitFullscreen = findViewById(R.id.btnExitFullscreen)
        btnStopReload.setOnClickListener {
            val t = currentTab() ?: return@setOnClickListener
            if (t.isLoading) t.webView.stopLoading() else t.webView.reload()
        }
        btnDetectorPill.setOnClickListener { showResourcesDialog() }
        findViewById<ImageButton>(R.id.btnHomeBar).setOnClickListener { loadInCurrentTab(UrlUtils.HOME_URL) }
        btnExitFullscreen.setOnClickListener { toggleFullscreen(false) }
        btnTabs = findViewById(R.id.btnTabs)
        tabCountText = findViewById(R.id.tabCountText)
        btnMenu = findViewById(R.id.btnMenu)
        edgeSwipeIndicator = findViewById(R.id.edgeSwipeIndicator)
        homeSwipeHelper = HomeSwipeHelper(
            context = this,
            indicator = edgeSwipeIndicator,
            excludeBarView = { unifiedBar },
            isFullscreen = { isFullscreen || customView != null },
            isHomeVisible = {
                homeView.visibility == View.VISIBLE &&
                    (currentTab() == null || currentTab()?.url == UrlUtils.HOME_URL)
            },
            isOmniboxOpen = { omniboxOverlay.visibility == View.VISIBLE },
            isAppearanceEditorOpen = { appearanceEditorDock.visibility == View.VISIBLE },
            canGoBack = { currentTab()?.webView?.canGoBack() == true },
            canGoForward = { currentTab()?.webView?.canGoForward() == true },
            onOpenOmnibox = { openOmnibox() },
            onCloseOmnibox = { closeOmnibox() },
            onGoBack = { currentTab()?.webView?.goBack() },
            onGoForward = { currentTab()?.webView?.goForward() },
            canWebScrollUp = { currentTab()?.webView?.canScrollVertically(-1) == true }
        )
        progressBar = findViewById(R.id.progressBar)

        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        findCount = findViewById(R.id.findCount)

        omniboxOverlay = findViewById(R.id.omniboxOverlay)
        omniboxCard = findViewById(R.id.omniboxCard)
        omniboxInput = findViewById(R.id.omniboxInput)
        omniboxSuggestions = findViewById(R.id.omniboxSuggestions)
        btnOmniboxClear = findViewById(R.id.btnOmniboxClear)
        btnOmniboxGo = findViewById(R.id.btnOmniboxGo)

        tabStripScroll = findViewById(R.id.tabStripScroll)
        tabStripContainer = findViewById(R.id.tabStripContainer)
        findViewById<ImageButton>(R.id.btnTabStripAdd).setOnClickListener {
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
        }
        twoRowNavBar = findViewById(R.id.twoRowNavBar)
        twoRowTabCountText = findViewById(R.id.twoRowTabCountText)
        findViewById<ImageButton>(R.id.btnTwoRowBack).setOnClickListener {
            currentTab()?.webView?.let { if (it.canGoBack()) it.goBack() }
        }
        findViewById<ImageButton>(R.id.btnTwoRowForward).setOnClickListener {
            currentTab()?.webView?.let { if (it.canGoForward()) it.goForward() }
        }
        findViewById<ImageButton>(R.id.btnTwoRowHome).setOnClickListener {
            loadInCurrentTab(UrlUtils.HOME_URL)
        }
        findViewById<FrameLayout>(R.id.btnTwoRowTabs).setOnClickListener {
            showTabsSheet()
        }
        findViewById<ImageButton>(R.id.btnTwoRowMenu).setOnClickListener {
            showPaginatedMenuSheet()
        }

        appearanceEditorDock = findViewById(R.id.appearanceEditorDock)
        appearanceTabsRow = findViewById(R.id.appearanceTabsRow)
        appearanceBody = findViewById(R.id.appearanceBody)
        findViewById<TextView>(R.id.btnCloseAppearanceEditor).setOnClickListener {
            appearanceEditorDock.visibility = View.GONE
        }

        ttsBar = findViewById(R.id.ttsBar)
        ttsStatus = findViewById(R.id.ttsStatus)
        btnTtsSpeed = findViewById(R.id.btnTtsSpeed)
        btnTtsToggle = findViewById(R.id.btnTtsToggle)

        defaultBarColor = getColor(R.color.bar_surface_translucent)

        val rootContainer = findViewById<FrameLayout>(R.id.rootContainer)

        // Obrigatório (Android 10–17 / API 29+): impede que o gesto lateral do sistema
        // roube o swipe de Voltar/Avançar do Atlas nas bordas esquerda/direita.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            rootContainer.doOnLayout { refreshSystemGestureExclusion(it) }
            rootContainer.addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    refreshSystemGestureExclusion(v)
                }
            }
        }

        val findBarBaseTop = (findBar.layoutParams as FrameLayout.LayoutParams).topMargin
        val appearanceBasePadBottom = appearanceEditorDock.paddingBottom
        val exitFsBaseBottom = (btnExitFullscreen.layoutParams as FrameLayout.LayoutParams).bottomMargin

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val navBottom = maxOf(sys.bottom, ime.bottom)

            lastSysTop = sys.top
            lastSysBottom = sys.bottom

            val pos = AppSettings.toolbarPosition(this)
            val isHome = currentTab() == null || currentTab()?.url == UrlUtils.HOME_URL
            val isTwoRow = pos == "two_row"
            val isTop = pos == "top" || isTwoRow
            val isFloating = if (isHome && !isTwoRow) AppSettings.toolbarStyle(this) == "floating" else false
            val barBaseDp = when {
                isTwoRow -> 56
                isHome && isFloating -> 62
                else -> 58
            }
            val barGapDp = if (isHome && isFloating) 8 else 0
            val showStrip = AppSettings.tabStripEnabled(this) && !isTwoRow && pos != "default" && !isFullscreen && customView == null
            val stripExtra = if (showStrip) dp(40) else 0

            val scrimLp = statusBarScrim.layoutParams as FrameLayout.LayoutParams
            scrimLp.height = sys.top
            scrimLp.leftMargin = 0
            scrimLp.rightMargin = 0
            statusBarScrim.layoutParams = scrimLp
            if (isTop && !isFullscreen && customView == null) {
                statusBarScrim.visibility = View.VISIBLE
                statusBarScrim.setBackgroundColor(getColor(R.color.surface_elevated))
            }
            updateStatusBarAppearance(isHome)

            val wcLp = webContainer.layoutParams as FrameLayout.LayoutParams
            wcLp.topMargin = when {
                isFullscreen || isHome -> 0
                isTop -> sys.top + dp(barBaseDp + barGapDp) + stripExtra
                else -> sys.top
            }
            wcLp.bottomMargin = when {
                isFullscreen -> 0
                isTwoRow -> sys.bottom + dp(52)
                isTop -> 0
                else -> sys.bottom + dp(barBaseDp) + stripExtra
            }
            wcLp.leftMargin = sys.left
            wcLp.rightMargin = sys.right
            webContainer.layoutParams = wcLp

            val lp = unifiedBar.layoutParams as FrameLayout.LayoutParams
            if (isTop) {
                lp.height = dp(barBaseDp)
                lp.topMargin = sys.top + dp(barGapDp)
                lp.bottomMargin = 0
                unifiedBar.setPadding(dp(10), 0, if (isTwoRow) dp(10) else dp(6), 0)
            } else {
                lp.height = dp(barBaseDp) + if (isFloating) 0 else sys.bottom
                lp.topMargin = 0
                lp.bottomMargin = if (isFloating) sys.bottom + dp(barGapDp) else 0
                unifiedBar.setPadding(dp(10), 0, dp(6), if (isFloating) 0 else sys.bottom)
            }
            lp.leftMargin = sys.left
            lp.rightMargin = sys.right
            unifiedBar.layoutParams = lp

            if (::twoRowNavBar.isInitialized) {
                val navLp = twoRowNavBar.layoutParams as FrameLayout.LayoutParams
                navLp.height = dp(52) + sys.bottom
                navLp.bottomMargin = 0
                twoRowNavBar.setPadding(0, 0, 0, sys.bottom)
                twoRowNavBar.layoutParams = navLp
            }
            applyHomeShortcutsOffset()

            val fbLp = findBar.layoutParams as FrameLayout.LayoutParams
            fbLp.topMargin = findBarBaseTop + sys.top
            fbLp.leftMargin = sys.left
            fbLp.rightMargin = sys.right
            findBar.layoutParams = fbLp

            val omLp = omniboxCard.layoutParams as FrameLayout.LayoutParams
            val omSugLp = omniboxSuggestions.layoutParams as FrameLayout.LayoutParams
            omLp.marginStart = sys.left
            omLp.marginEnd = sys.right
            omSugLp.marginStart = sys.left
            omSugLp.marginEnd = sys.right
            if (isTop) {
                omLp.gravity = Gravity.TOP
                omLp.topMargin = sys.top
                omLp.bottomMargin = 0
                omSugLp.gravity = Gravity.TOP
                omSugLp.topMargin = sys.top + dp(52)
                omSugLp.bottomMargin = 0
            } else {
                omLp.gravity = Gravity.BOTTOM
                omLp.topMargin = 0
                omLp.bottomMargin = navBottom
                omSugLp.gravity = Gravity.BOTTOM
                omSugLp.topMargin = 0
                omSugLp.bottomMargin = navBottom + dp(52)
            }
            omniboxCard.layoutParams = omLp
            omniboxSuggestions.layoutParams = omSugLp

            val pbLp = progressBar.layoutParams as FrameLayout.LayoutParams
            if (isTop) {
                pbLp.gravity = Gravity.TOP
                pbLp.topMargin = sys.top + dp(barBaseDp + barGapDp)
                pbLp.bottomMargin = 0
            } else {
                pbLp.gravity = Gravity.BOTTOM
                pbLp.topMargin = 0
                pbLp.bottomMargin = sys.bottom + dp(barBaseDp + barGapDp)
            }
            pbLp.leftMargin = sys.left
            pbLp.rightMargin = sys.right
            progressBar.layoutParams = pbLp

            val tsLp = tabStripScroll.layoutParams as FrameLayout.LayoutParams
            val stripOffset = dp(barBaseDp + barGapDp)
            if (isTop) {
                tsLp.gravity = Gravity.TOP
                tsLp.topMargin = sys.top + stripOffset
                tsLp.bottomMargin = 0
            } else {
                tsLp.gravity = Gravity.BOTTOM
                tsLp.topMargin = 0
                tsLp.bottomMargin = sys.bottom + stripOffset
            }
            tabStripScroll.layoutParams = tsLp

            val ttsLp = ttsBar.layoutParams as FrameLayout.LayoutParams
            ttsLp.bottomMargin = sys.bottom + dp(barBaseDp + barGapDp + 10)
            ttsBar.layoutParams = ttsLp

            val detLp = btnDetectorPill.layoutParams as FrameLayout.LayoutParams
            detLp.bottomMargin = (if (isTop) 0 else sys.bottom) + dp(if (isTop) 12 else barBaseDp + barGapDp + 8)
            detLp.marginEnd = sys.right + dp(14)
            btnDetectorPill.layoutParams = detLp

            val exitLp = btnExitFullscreen.layoutParams as FrameLayout.LayoutParams
            exitLp.bottomMargin = exitFsBaseBottom + sys.bottom
            btnExitFullscreen.layoutParams = exitLp

            appearanceEditorDock.setPadding(
                appearanceEditorDock.paddingLeft,
                appearanceEditorDock.paddingTop,
                appearanceEditorDock.paddingRight,
                appearanceBasePadBottom + navBottom
            )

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
        speedDialGrid.layoutManager = GridLayoutManager(this, AppSettings.shortcutColumns(this))
        refreshWallpaper()
    }

    private fun refreshWallpaper() {
        val loaded = WallpaperManager.load(this)
        val sysNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bgTheme = AppSettings.homeBgTheme(this)
        val effectiveDark = when (bgTheme) {
            "dark" -> true
            "light" -> false
            else -> sysNight
        }
        val scrimAlpha = ((AppSettings.homeScrimOpacityPct(this) / 100f) * 255f).toInt().coerceIn(0, 220)
        if (loaded != null) {
            homeWallpaper.setImageBitmap(loaded.bitmap)
            homeWallpaper.visibility = View.VISIBLE
            homeScrim.setBackgroundColor(Color.argb(scrimAlpha, 0, 0, 0))
            homeBrandTitle.setTextColor(if (bgTheme == "light") Color.parseColor("#111318") else Color.WHITE)
        } else {
            homeWallpaper.visibility = View.GONE
            homeScrim.setBackgroundColor(Color.TRANSPARENT)
            homeBrandTitle.setTextColor(getColor(R.color.text_primary))
        }
        when (AppSettings.logoMode(this)) {
            "none" -> homeBrandTitle.visibility = View.GONE
            "text" -> {
                homeBrandTitle.visibility = View.VISIBLE
                homeBrandTitle.text = AppSettings.logoCustomText(this).ifBlank { "ATLAS" }
            }
            else -> {
                homeBrandTitle.visibility = View.VISIBLE
                homeBrandTitle.text = "ATLAS"
            }
        }
        val cols = AppSettings.shortcutColumns(this)
        (speedDialGrid.layoutManager as? GridLayoutManager)?.spanCount = cols
        speedDialGrid.adapter = SpeedDialAdapter(
            items = Store.shortcuts(this),
            dark = effectiveDark,
            overWallpaper = loaded != null,
            sizeDp = AppSettings.shortcutSizeDp(this),
            radiusPct = AppSettings.shortcutRadiusPct(this),
            textOnly = AppSettings.shortcutTextOnly(this),
            transparentBg = AppSettings.shortcutTransparent(this),
            onClick = { item -> loadInCurrentTab(item.url) },
            onLongClick = { item -> showShortcutOptions(item) }
        )
        applyHomeShortcutsOffset()
    }

    private fun refreshSpeedDial() = refreshWallpaper()

    private fun applyHomeShortcutsOffset() {
        if (!::homeShortcutsContainer.isInitialized) return
        val offsetDp = AppSettings.homeShortcutsOffsetDp(this)
        val isTop = AppSettings.toolbarPosition(this) == "top"
        val isFloating = AppSettings.toolbarStyle(this) == "floating"
        val topBarReservePx = if (isTop) dp(if (isFloating) 70 else 58) + dp(8) else dp(12)
        val bottomBarReservePx = if (isTop) dp(24) else dp(if (isFloating) 70 else 58) + dp(12)
        val minTopPx = lastSysTop + topBarReservePx
        val safeBottomPx = lastSysBottom + bottomBarReservePx
        val desiredTopPx = dp(170 + offsetDp)

        val rootHeight = homeShortcutsContainer.height
        val maxTopPx = if (rootHeight > 0) {
            val logoH = if (homeBrandTitle.visibility == View.VISIBLE) {
                homeBrandTitle.height + dp(20)
            } else 0
            val gridH = speedDialGrid.height
            (rootHeight - safeBottomPx - logoH - gridH).coerceAtLeast(minTopPx)
        } else {
            desiredTopPx.coerceAtLeast(minTopPx)
        }
        val clampedTopPx = desiredTopPx.coerceIn(minTopPx, maxTopPx)
        homeShortcutsContainer.setPadding(
            dp(10),
            clampedTopPx,
            dp(10),
            safeBottomPx
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupBarAndGestures() {
        urlPill.setOnClickListener { openOmnibox() }
        urlDisplay.setOnClickListener { openOmnibox() }
        btnQrScan.setOnClickListener {
            runCatching { qrScannerLauncher.launch(Intent(this, QrScannerActivity::class.java)) }
                .onFailure { Toast.makeText(this, "Não foi possível abrir o leitor QR", Toast.LENGTH_SHORT).show() }
        }
        btnTabs.setOnClickListener { showTabsSheet() }
        btnTabs.setOnLongClickListener {
            loadInCurrentTab(UrlUtils.HOME_URL)
            true
        }
        btnMenu.setOnClickListener { showPaginatedMenuSheet() }

        // Swipe gestures handled cleanly in dispatchTouchEvent(ev)
    }

    private fun applyToolbarPreferences() {
        val pos = AppSettings.toolbarPosition(this)
        val style = AppSettings.toolbarStyle(this)
        val isHome = currentTab() == null || currentTab()?.url == UrlUtils.HOME_URL
        val isTwoRow = pos == "two_row"
        val isTop = pos == "top" || isTwoRow
        val isFloating = if (isHome && !isTwoRow) style == "floating" else false
        lastToolbarIsHome = isHome
        lastToolbarPos = pos

        val lp = unifiedBar.layoutParams as FrameLayout.LayoutParams
        val pillLp = urlPill.layoutParams as LinearLayout.LayoutParams
        lp.gravity = if (isTop) Gravity.TOP else Gravity.BOTTOM

        // Toggle 3 right icons inside unifiedBar (hidden in two_row because they live in twoRowNavBar)
        val sideIconsVis = if (isTwoRow) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btnHomeBar)?.visibility = sideIconsVis
        btnTabs.visibility = sideIconsVis
        btnMenu.visibility = sideIconsVis

        if (isTwoRow) {
            // Barra de duas linhas: barra de URL no topo + barra de 5 ícones fixa embaixo
            lp.height = dp(56)
            lp.marginStart = 0
            lp.marginEnd = 0
            lp.topMargin = lastSysTop
            lp.bottomMargin = 0
            unifiedBar.setPadding(dp(10), 0, dp(10), 0)
            unifiedBar.setBackgroundResource(R.drawable.bg_web_bar_docked)
            unifiedBar.elevation = dp(4).toFloat()

            pillLp.height = dp(42)
            pillLp.marginEnd = 0
            urlPill.setBackgroundResource(R.drawable.bg_url_pill)
            urlPill.background?.setTintList(null)

            val navLp = twoRowNavBar.layoutParams as FrameLayout.LayoutParams
            navLp.height = dp(52) + lastSysBottom
            navLp.bottomMargin = 0
            twoRowNavBar.setPadding(0, 0, 0, lastSysBottom)
            twoRowNavBar.layoutParams = navLp
            twoRowNavBar.visibility = if (!isFullscreen && customView == null) View.VISIBLE else View.GONE
            if (::twoRowTabCountText.isInitialized) twoRowTabCountText.text = tabs.size.toString()
        } else {
            twoRowNavBar.visibility = View.GONE
            if (isHome && isFloating) {
                lp.height = dp(62)
                lp.marginStart = dp(12)
                lp.marginEnd = dp(10)
                lp.topMargin = if (isTop) lastSysTop + dp(8) else 0
                lp.bottomMargin = if (isTop) 0 else lastSysBottom + dp(8)
                unifiedBar.setPadding(0, 0, 0, 0)
                unifiedBar.background = null
                unifiedBar.elevation = 0f

                pillLp.height = dp(48)
                pillLp.marginEnd = dp(14)
                val baseBg = getColor(R.color.bar_surface_translucent)
                val alpha = ((AppSettings.searchOpacityPct(this) / 100f) * 255f).toInt().coerceIn(0, 255)
                val borderAlpha = ((AppSettings.searchBorderOpacityPct(this) / 100f) * 255f).toInt().coerceIn(0, 255)
                val strokeW = dp(AppSettings.searchBorderWidthDp(this))
                val pillDrawable = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(AppSettings.searchRadiusDp(this@MainActivity)).toFloat()
                    setColor(Color.argb(alpha, Color.red(baseBg), Color.green(baseBg), Color.blue(baseBg)))
                    if (strokeW > 0 && borderAlpha > 0) {
                        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                        setStroke(strokeW, Color.argb(borderAlpha, if (isDark) 255 else 0, if (isDark) 255 else 0, if (isDark) 255 else 0))
                    }
                }
                urlPill.background = pillDrawable
                urlPill.background?.setTintList(null)
            } else {
                lp.height = dp(58) + (if (isTop) 0 else lastSysBottom)
                lp.marginStart = 0
                lp.marginEnd = 0
                lp.topMargin = if (isTop) lastSysTop else 0
                lp.bottomMargin = 0
                unifiedBar.setPadding(dp(10), 0, dp(6), if (isTop) 0 else lastSysBottom)
                unifiedBar.setBackgroundResource(R.drawable.bg_web_bar_docked)
                unifiedBar.elevation = dp(4).toFloat()

                pillLp.height = dp(44)
                pillLp.marginEnd = dp(8)
                urlPill.setBackgroundResource(R.drawable.bg_url_pill)
                urlPill.background?.setTintList(null)
            }
        }

        urlPill.layoutParams = pillLp
        unifiedBar.layoutParams = lp

        val showStrip = AppSettings.tabStripEnabled(this) && !isTwoRow && pos != "default" && !isFullscreen && customView == null
        tabStripScroll.visibility = if (showStrip) View.VISIBLE else View.GONE
        val tsLp = tabStripScroll.layoutParams as FrameLayout.LayoutParams
        val topBarH = when {
            isTwoRow -> dp(56)
            isHome && isFloating -> dp(70)
            else -> dp(58)
        }
        val stripH = if (showStrip) dp(40) else 0
        if (isTop) {
            tsLp.gravity = Gravity.TOP
            tsLp.topMargin = lastSysTop + topBarH
            tsLp.bottomMargin = 0
        } else {
            tsLp.gravity = Gravity.BOTTOM
            tsLp.topMargin = 0
            tsLp.bottomMargin = lastSysBottom + dp(if (isHome && isFloating) 62 else 58)
        }
        tabStripScroll.layoutParams = tsLp

        val pbLp = progressBar.layoutParams as FrameLayout.LayoutParams
        if (isTop) {
            pbLp.gravity = Gravity.TOP
            pbLp.topMargin = lastSysTop + topBarH + stripH
            pbLp.bottomMargin = 0
        } else {
            pbLp.gravity = Gravity.BOTTOM
            pbLp.topMargin = 0
            pbLp.bottomMargin = lastSysBottom + dp(if (isHome && isFloating) 70 else 58) + stripH
        }
        progressBar.layoutParams = pbLp

        refreshTabStrip()
        val scrimLp = statusBarScrim.layoutParams as FrameLayout.LayoutParams
        scrimLp.height = lastSysTop
        statusBarScrim.layoutParams = scrimLp

        // Fix: reserve REAL top & bottom margins on webContainer so "Parte superior" and "Barra de duas linhas" never cover the webpage!
        val wcLp = webContainer.layoutParams as FrameLayout.LayoutParams
        wcLp.topMargin = when {
            isFullscreen || isHome -> 0
            isTop -> lastSysTop + topBarH + stripH
            else -> lastSysTop
        }
        wcLp.bottomMargin = when {
            isFullscreen -> 0
            isTwoRow -> lastSysBottom + dp(52)
            isTop -> 0
            else -> lastSysBottom + dp(if (isHome && isFloating) 62 else 58) + stripH
        }
        webContainer.layoutParams = wcLp
        updateStatusBarAppearance(isHome)
        ViewCompat.requestApplyInsets(findViewById(R.id.rootContainer))
        if (isHome && !AppSettings.homeSearchVisible(this)) {
            urlPill.visibility = View.INVISIBLE
        } else {
            urlPill.visibility = View.VISIBLE
        }
        applyHomeShortcutsOffset()
        if (!isFullscreen) showUnifiedBar()
    }

    private fun showUnifiedBar() {
        if (!barHidden) return
        barHidden = false
        unifiedBar.animate().cancel()
        unifiedBar.animate().translationY(0f).setDuration(180).withLayer().start()
    }

    private fun hideUnifiedBar() {
        if (barHidden) return
        barHidden = true
        val dir = if (AppSettings.toolbarPosition(this) == "top") -1f else 1f
        unifiedBar.animate().translationY(dir * (unifiedBar.height.takeIf { it > 0 } ?: dp(116))).setDuration(180).start()
    }

    private fun submitOmnibox() {
        val raw = omniboxInput.text?.toString().orEmpty()
        closeOmnibox()
        if (raw.isNotBlank()) {
            val target = UrlUtils.toUrl(raw, AppSettings.searchEngine(this), AppSettings.customSearchUrl(this)) ?: UrlUtils.HOME_URL
            loadInCurrentTab(target)
        }
    }

    private fun setupOmnibox() {
        omniboxInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val txt = s?.toString().orEmpty()
                btnOmniboxClear.visibility = if (txt.isEmpty()) View.GONE else View.VISIBLE
                refreshOmniboxSuggestions(txt)
            }
        })
        omniboxInput.setOnEditorActionListener { _, actionId, event ->
            val go = actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (go) {
                submitOmnibox()
                true
            } else false
        }
        btnOmniboxClear.setOnClickListener {
            omniboxInput.setText("")
        }
        findViewById<ImageButton>(R.id.btnOmniboxQr).setOnClickListener {
            closeOmnibox()
            qrScannerLauncher.launch(Intent(this, QrScannerActivity::class.java))
        }
        btnOmniboxGo.setOnClickListener {
            submitOmnibox()
        }
        omniboxOverlay.setOnClickListener { closeOmnibox() }
    }

    private fun openOmnibox() {
        runCatching {
            val cur = currentTab()?.url.orEmpty()
            val initial = if (cur == UrlUtils.HOME_URL || cur.isBlank()) "" else cur
            omniboxOverlay.visibility = View.VISIBLE
            omniboxInput.setText(initial)
            omniboxInput.setSelection(initial.length)
            btnOmniboxClear.visibility = if (initial.isEmpty()) View.GONE else View.VISIBLE
            omniboxInput.post {
                runCatching {
                    omniboxInput.requestFocus()
                    if (initial.isNotEmpty()) omniboxInput.selectAll()
                    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                    imm?.showSoftInput(omniboxInput, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
    }

    private fun closeOmnibox() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        omniboxInput.windowToken?.let { imm?.hideSoftInputFromWindow(it, 0) }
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
                    customView != null -> exitVideoFullscreen()
                    isFullscreen -> toggleFullscreen(false)
                    appearanceEditorDock.visibility == View.VISIBLE -> appearanceEditorDock.visibility = View.GONE
                    omniboxOverlay.visibility == View.VISIBLE -> closeOmnibox()
                    findBar.visibility == View.VISIBLE -> {
                        findBar.visibility = View.GONE
                        currentTab()?.webView?.clearMatches()
                    }
                    currentTab()?.webView?.canGoBack() == true -> currentTab()?.webView?.goBack()
                    currentTab()?.openerTabId != null -> closeTab(currentIndex)
                    currentTab()?.url != UrlUtils.HOME_URL -> loadInCurrentTab(UrlUtils.HOME_URL)
                    else -> finish()
                }
            }
        })
    }

    private fun currentTab(): BrowserTab? = tabs.getOrNull(currentIndex)

    private fun refreshSystemGestureExclusion(target: View? = findViewById(R.id.rootContainer)) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val v = target ?: return
        if (!ActionRegistry.isEdgeBackForwardEnabled(this)) {
            ViewCompat.setSystemGestureExclusionRects(v, emptyList())
            return
        }
        val w = v.width
        val h = v.height
        if (w > 0 && h > 0) {
            val exclWidth = dp(36).coerceAtMost(w / 2)
            val exclHeight = dp(200).coerceAtMost(h)
            val top = ((h - exclHeight) / 2).coerceAtLeast(0)
            val bottom = (top + exclHeight).coerceAtMost(h)
            val leftRect = Rect(0, top, exclWidth, bottom)
            val rightRect = Rect((w - exclWidth).coerceAtLeast(0), top, w, bottom)
            ViewCompat.setSystemGestureExclusionRects(v, listOf(leftRect, rightRect))
        }
    }

    private fun applyTabLifecycleState(activeTab: BrowserTab?, pauseInactive: Boolean) {
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        val hasVideoFullscreen = customView != null
        tabs.forEach { t ->
            val isActive = (t === activeTab)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching {
                    if (isActive) {
                        t.webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                    } else {
                        t.webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true)
                    }
                }
            }
            if (isActive) {
                if (t.url != UrlUtils.HOME_URL) {
                    runCatching { t.webView.onResume() }
                }
            } else if (pauseInactive && !inPip && !hasVideoFullscreen) {
                runCatching { t.webView.onPause() }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(tab: BrowserTab, wv: WebView) {
        wv.setLayerType(View.LAYER_TYPE_NONE, null)
        wv.addJavascriptInterface(AtlasJsBridge(this), "AtlasBridge")
        wv.addJavascriptInterface(AtlasBlobBridge(this), "AtlasBlobBridge")
        wv.addJavascriptInterface(AtlasPolicyBridge(this), "AtlasPolicy")
        val s = wv.settings
        s.javaScriptEnabled = AppSettings.jsEnabled(this)
        // armazenamento local ligado tambem na aba anonima: o perfil dela e isolado e apagado ao fechar
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        if (AppSettings.forceZoom(this)) s.setSupportZoom(true)
        WebView.setWebContentsDebuggingEnabled(AppSettings.webDebugEnabled(this))
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.cacheMode = if (tab.isPrivate) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        @Suppress("DEPRECATION")
        s.saveFormData = !tab.isPrivate
        s.setNeedInitialFocus(false)
        wv.isHorizontalScrollBarEnabled = false
        s.textZoom = AppSettings.textZoom(this)
        s.loadsImagesAutomatically = AppSettings.showImages(this)
        s.mediaPlaybackRequiresUserGesture = false
        s.allowFileAccess = false
        s.allowContentAccess = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            val memInfo = android.app.ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val sixGbBytes = 6L * 1024L * 1024L * 1024L
            val enablePreRaster = am != null && !am.isLowRamDevice && memInfo.totalMem >= sixGbBytes
            s.offscreenPreRaster = enablePreRaster
        }
        val initialSite = SiteSettingsStore.resolve(this, tab.url)
        tab.resolvedSiteSettings = initialSite
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = initialSite.popupsAllowed
        if (AppSettings.algorithmicDark(this) && WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, true)
        }
        applyUserAgent(wv, resolveEffectiveDesktopMode(tab, initialSite))

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching { WebViewCompat.addDocumentStartJavaScript(wv, PrivacyScripts.WEBRTC_BLOCK_JS, setOf("*")) }
            runCatching { WebViewCompat.addDocumentStartJavaScript(wv, BLOB_INTERCEPTOR_JS, setOf("*")) }
            if (initialSite.adBlockEnabled && AppSettings.blockAds(this)) {
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, PrivacyScripts.AD_SHIELD_JS, setOf("*")) }
                runCatching { WebViewCompat.addDocumentStartJavaScript(wv, PrivacyScripts.COSMETIC_GLOBAL_CSS_JS, setOf("*")) }
            }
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

        wv.setOnLongClickListener { view ->
            val hit = (view as? WebView)?.hitTestResult ?: return@setOnLongClickListener false
            showWebViewContextMenu(hit)
        }
        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            if (isFinishing || isDestroyed) return@setDownloadListener
            val safeUrl = url.orEmpty().trim()
            if (safeUrl.isEmpty()) return@setDownloadListener
            showDownloadConfirmDialog(
                url = safeUrl,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                contentLength = contentLength,
                referer = tab.url,
                sourceWebView = wv
            )
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                val reqUri = request?.url ?: return null
                val reqUrl = reqUri.toString()
                val reqHost = reqUri.host
                val mainUrl = tab.url
                val pageHost = tab.host.ifEmpty { UrlUtils.extractHost(mainUrl).orEmpty() }
                val resolved = if (request.isForMainFrame) {
                    SiteSettingsStore.resolve(this@MainActivity, reqUrl).also { tab.resolvedSiteSettings = it }
                } else {
                    tab.resolvedSiteSettings ?: SiteSettingsStore.resolve(this@MainActivity, mainUrl).also { tab.resolvedSiteSettings = it }
                }
                val blocked = resolved.adBlockEnabled && AdBlocker.shouldBlockUrl(this@MainActivity, reqUrl, reqHost, pageHost.ifEmpty { null }, request.isForMainFrame, tab.id)
                NetworkLogStore.record(reqUrl, blocked, tabId = tab.id, mimeHint = request.requestHeaders["Accept"])
                if (!blocked && tab.id == tabs.getOrNull(currentIndex)?.id) {
                    scheduleDetectorPillUpdate()
                }
                if (blocked) return AdBlocker.emptyResponse()
                return null
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val u = request?.url?.toString() ?: return false
                if (u.startsWith(ErrorPage.ACTION_SCHEME)) {
                    handleErrorPageAction(view, tab, u)
                    return true
                }
                val isMain = request.isForMainFrame
                val hasGesture = request.hasGesture()
                val isRedir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) request.isRedirect else false
                when (val action = IntentFirewall.inspect(this@MainActivity, u, isMain, hasGesture)) {
                    IntentFirewall.Action.AllowWebView -> {
                        val resolved = getResolvedSiteSettings(tab, tab.url)
                        if (isMain && resolved.adBlockEnabled && AdBlocker.shouldBlockNavigation(this@MainActivity, u, tab.host.ifEmpty { null }, hasGesture, isRedir, tab.id)) {
                            NetworkLogStore.record(u, true, tabId = tab.id, mimeHint = "redirect")
                            if (tab == currentTab()) updateChrome(layoutChanged = false)
                            return true
                        }
                        return false
                    }
                    IntentFirewall.Action.Block -> return true
                    is IntentFirewall.Action.LoadFallback -> {
                        view?.loadUrl(action.url)
                        return true
                    }
                    is IntentFirewall.Action.ConfirmExternal -> {
                        val resolved = getResolvedSiteSettings(tab, tab.url)
                        if (!resolved.openAppAllowed) return true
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
                tab.host = UrlUtils.extractHost(target).orEmpty()
                tab.isLoading = true
                val resolved = SiteSettingsStore.resolve(this@MainActivity, target)
                tab.resolvedSiteSettings = resolved
                view?.settings?.javaScriptCanOpenWindowsAutomatically = resolved.popupsAllowed
                if (view != null) applyUserAgent(view, resolveEffectiveDesktopMode(tab, resolved))
                AdBlocker.resetTabCounter(tab.id)
                NetworkLogStore.clearTab(tab.id)
                if (tab == currentTab()) updateChrome(layoutChanged = false)
                if (resolved.webrtcDisabled) {
                    view?.evaluateJavascript(PrivacyScripts.WEBRTC_BLOCK_JS, null)
                }
                if (resolved.adBlockEnabled && AppSettings.jsEnabled(this@MainActivity)) {
                    view?.evaluateJavascript(PrivacyScripts.AD_SHIELD_JS, null)
                    view?.evaluateJavascript(PrivacyScripts.COSMETIC_GLOBAL_CSS_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                val target = url.orEmpty()
                tab.url = target
                tab.isLoading = false
                tab.title = view?.title?.ifBlank { target } ?: target
                if (view != null && AppSettings.jsEnabled(this@MainActivity)) {
                    view.evaluateJavascript(PrivacyScripts.MEDIA_DETECTOR_JS, null)
                    view.evaluateJavascript(BLOB_INTERCEPTOR_JS, null)
                }
                if (!tab.isPrivate && target.startsWith("http")) {
                    Store.addHistory(this@MainActivity, tab.title, target)
                }
                val resolved = getResolvedSiteSettings(tab, target)
                if (resolved.adBlockEnabled && view != null && AppSettings.jsEnabled(this@MainActivity)) {
                    view.evaluateJavascript(PrivacyScripts.AD_SHIELD_JS, null)
                    view.evaluateJavascript(PrivacyScripts.COSMETIC_GLOBAL_CSS_JS, null)
                }
                if (resolved.cosmeticRules.isNotEmpty() && view != null) {
                    view.evaluateJavascript(PrivacyScripts.cosmeticCssJs(resolved.cosmeticRules), null)
                }
                if (AppSettings.colorMode(this@MainActivity) && view != null && tab == currentTab()) {
                    view.evaluateJavascript(PrivacyScripts.THEME_COLOR_JS) { raw ->
                        val hex = raw?.trim()?.trim('"').orEmpty()
                        if (hex.startsWith("#")) {
                            runCatching {
                                val parsed = Color.parseColor(hex)
                                val tinted = Color.argb(220, Color.red(parsed), Color.green(parsed), Color.blue(parsed))
                                urlPill.background?.setTint(tinted)
                            }
                        } else {
                            urlPill.background?.setTintList(null)
                        }
                    }
                }
                if (tab == currentTab()) updateChrome(layoutChanged = false)
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                if (AppSettings.ignoreSslWarnings(this@MainActivity)) {
                    handler?.proceed()
                    return
                }
                handler?.cancel()
                val blocked = tab.url
                tab.sslBlockedUrl = blocked
                tab.lastFailedUrl = blocked
                view?.let { showErrorPage(it, getString(R.string.error_ssl_title), getString(R.string.error_ssl_body), blocked) }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                val v = view ?: return
                val req = request ?: return
                if (!req.isForMainFrame) return
                val failed = req.url?.toString().orEmpty()
                if (failed.isEmpty() || failed.startsWith(ErrorPage.ACTION_SCHEME)) return
                if (failed == tab.sslBlockedUrl) {
                    tab.sslBlockedUrl = ""
                    return
                }
                val desc = error?.description?.toString().orEmpty()
                if (desc.contains("ERR_ABORTED")) return
                tab.lastFailedUrl = failed
                val detail = desc.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                showErrorPage(v, getString(R.string.error_page_title), getString(R.string.error_page_body) + detail, failed)
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                Toast.makeText(this@MainActivity, "Aba reiniciada após falta de memória", Toast.LENGTH_SHORT).show()
                if (tab == currentTab()) loadInCurrentTab(tab.url.takeIf { it.startsWith("http") } ?: UrlUtils.HOME_URL)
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
                fileUploadCallback?.let { previous ->
                    fileUploadCallback = null
                    runCatching { previous.onReceiveValue(null) }
                }
                if (callback == null) return false
                fileUploadCallback = callback
                val chooserIntent = buildFileChooserIntent(params)
                return try {
                    fileChooserLauncher.launch(chooserIntent)
                    true
                } catch (_: Throwable) {
                    fileUploadCallback = null
                    runCatching { callback.onReceiveValue(null) }
                    false
                }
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
                val labels = request.resources.mapNotNull { res ->
                    when (res) {
                        PermissionRequest.RESOURCE_AUDIO_CAPTURE -> "microfone"
                        PermissionRequest.RESOURCE_VIDEO_CAPTURE -> "câmera"
                        PermissionRequest.RESOURCE_MIDI_SYSEX -> "dispositivos MIDI"
                        PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> "conteúdo protegido"
                        else -> null
                    }
                }.distinct()
                val labelText = if (labels.isEmpty()) "recursos do dispositivo" else labels.joinToString(" e ")
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Permissão solicitada")
                    .setMessage("Permitir que ${request.origin} use $labelText?")
                    .setNegativeButton("Negar") { _, _ -> runCatching { request.deny() } }
                    .setPositiveButton("Permitir") { _, _ ->
                        val neededAndroidPerms = mutableListOf<String>()
                        if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                        ) {
                            neededAndroidPerms.add(Manifest.permission.RECORD_AUDIO)
                        }
                        if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                        ) {
                            neededAndroidPerms.add(Manifest.permission.CAMERA)
                        }
                        if (neededAndroidPerms.isNotEmpty()) {
                            pendingWebPermissionRequest = request
                            webPermissionLauncher.launch(neededAndroidPerms.toTypedArray())
                        } else {
                            runCatching { request.grant(request.resources) }
                        }
                    }
                    .setOnCancelListener { runCatching { request.deny() } }
                    .show()
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) {
                    callback?.onCustomViewHidden()
                    return
                }
                enterVideoFullscreen(view, callback)
            }

            override fun onHideCustomView() {
                exitVideoFullscreen()
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (isFinishing || isDestroyed) return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val resolved = getResolvedSiteSettings(tab, tab.url)
                if (!resolved.popupsAllowed) {
                    if (!isUserGesture) {
                        AdBlocker.recordExternalBlock(tab.id)
                        return false
                    }
                    if (resolved.adBlockEnabled) {
                        val hit = view?.hitTestResult
                        val hitExtra = hit?.extra
                        if (!hitExtra.isNullOrBlank() && AdBlocker.isAdUrl(hitExtra)) {
                            AdBlocker.recordExternalBlock(tab.id)
                            if (tab == currentTab()) updateChrome(layoutChanged = false)
                            return false
                        }
                    }
                }
                val popupTab = createPopupTab(opener = tab)
                transport.webView = popupTab.webView
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                val targetWv = window ?: return
                webContainer.post {
                    val idx = tabs.indexOfFirst { it.webView === targetWv }
                    if (idx < 0) return@post
                    val closingTab = tabs[idx]
                    if (tabs.size == 1 && closingTab.openerTabId == null) return@post
                    closeTab(idx)
                }
            }

            override fun onJsAlert(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                if (result == null) return true
                if (isFinishing || isDestroyed) {
                    result.cancel()
                    return true
                }
                var handled = false
                fun finishOnce(confirm: Boolean) {
                    if (handled) return
                    handled = true
                    if (confirm) result.confirm() else result.cancel()
                }
                val host = UrlUtils.extractHost(url.orEmpty()).orEmpty().ifBlank { "Esta página" }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(host)
                    .setMessage(message.orEmpty())
                    .setPositiveButton(android.R.string.ok) { _, _ -> finishOnce(true) }
                    .setOnCancelListener { finishOnce(false) }
                    .setOnDismissListener { finishOnce(false) }
                    .show()
                return true
            }

            override fun onJsConfirm(
                view: WebView?,
                url: String?,
                message: String?,
                result: JsResult?
            ): Boolean {
                if (result == null) return true
                if (isFinishing || isDestroyed) {
                    result.cancel()
                    return true
                }
                var handled = false
                fun finishOnce(confirm: Boolean) {
                    if (handled) return
                    handled = true
                    if (confirm) result.confirm() else result.cancel()
                }
                val host = UrlUtils.extractHost(url.orEmpty()).orEmpty().ifBlank { "Esta página" }
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle(host)
                    .setMessage(message.orEmpty())
                    .setPositiveButton(android.R.string.ok) { _, _ -> finishOnce(true) }
                    .setNegativeButton(R.string.cancel) { _, _ -> finishOnce(false) }
                    .setOnCancelListener { finishOnce(false) }
                    .setOnDismissListener { finishOnce(false) }
                    .show()
                return true
            }
        }

    }

    private fun createTab(url: String, incognito: Boolean, switchTo: Boolean) {
        if (incognito && !isolatedTabsSupported()) {
            showDarkSnackbar(getString(R.string.incognito_unsupported))
            return
        }
        val wv = WebView(this)
        if (incognito) {
            // perfil proprio: cookies, armazenamento e cache separados das abas normais
            ProfileStore.getInstance().getOrCreateProfile(privateProfileName)
            WebViewCompat.setProfile(wv, privateProfileName)
            privateSessionActive = true
        }
        val tab = BrowserTab(webView = wv, isPrivate = incognito).apply {
            this.url = url
            this.title = if (url == UrlUtils.HOME_URL) getString(R.string.home_page) else url
        }
        configureWebView(tab, wv)
        tabs.add(tab)
        if (switchTo) {
            switchToTab(tabs.lastIndex)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_WAIVED, true) }
            }
            runCatching { wv.onPause() }
            updateTabCount()
        }
        if (url != UrlUtils.HOME_URL) tab.webView.loadUrl(url)
    }

    private fun createPopupTab(opener: BrowserTab): BrowserTab {
        val wv = WebView(this)
        val popupTab = BrowserTab(
            webView = wv,
            isPrivate = opener.isPrivate,
            openerTabId = opener.id
        ).apply {
            this.url = ""
            this.title = opener.title
        }
        configureWebView(popupTab, wv)
        tabs.add(popupTab)
        switchToTab(tabs.lastIndex)
        return popupTab
    }

    /** Sugestoes da omnibox: favoritos/historico locais + sugestoes ao vivo do motor de busca. */
    private fun refreshOmniboxSuggestions(query: String) {
        omniboxSuggestRunnable?.let { uiHandler.removeCallbacks(it) }
        omniboxSuggestRunnable = null
        SearchSuggestions.cancelPending()
        omniboxSuggestions.removeAllViews()
        val trimmed = query.trim()
        val needle = trimmed.lowercase()
        if (needle.isEmpty()) {
            omniboxSuggestions.visibility = View.GONE
            return
        }
        val seen = HashSet<String>()
        val picks = mutableListOf<SavedItem>()
        val source = runCatching { Store.bookmarks(this) + Store.history(this) }.getOrDefault(emptyList())
        for (item in source) {
            if (picks.size >= 4) break
            val hit = item.url.lowercase().contains(needle) || item.title.lowercase().contains(needle)
            if (hit && seen.add(item.url)) picks.add(item)
        }
        for (item in picks) omniboxSuggestions.addView(suggestionRow(item))
        omniboxSuggestions.visibility = if (picks.isNotEmpty()) View.VISIBLE else View.GONE

        // Skip remote suggestions when typing a full URL or local host
        val looksLikeUrl = needle.startsWith("http://") || needle.startsWith("https://") ||
            (!needle.contains(' ') && needle.contains('.') && needle.length >= 4)
        if (!looksLikeUrl && trimmed.length >= 2) {
            val task = Runnable {
                val engine = AppSettings.searchEngine(this)
                SearchSuggestions.fetchAsync(trimmed, engine, maxItems = 6) { origQuery, webList ->
                    if (omniboxOverlay.visibility != View.VISIBLE) return@fetchAsync
                    if (omniboxInput.text?.toString()?.trim() != origQuery.trim()) return@fetchAsync
                    if (webList.isEmpty()) return@fetchAsync
                    omniboxSuggestions.removeAllViews()
                    for (item in picks) omniboxSuggestions.addView(suggestionRow(item))
                    for (text in webList) omniboxSuggestions.addView(webSuggestionRow(text))
                    omniboxSuggestions.visibility = View.VISIBLE
                }
            }
            omniboxSuggestRunnable = task
            uiHandler.postDelayed(task, 160L)
        }
    }

    private fun webSuggestionRow(text: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(11), dp(16), dp(11))
            setOnClickListener {
                closeOmnibox()
                val target = UrlUtils.toUrl(text, AppSettings.searchEngine(this@MainActivity), AppSettings.customSearchUrl(this@MainActivity)) ?: UrlUtils.HOME_URL
                loadInCurrentTab(target)
            }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply {
                marginEnd = dp(12)
            }
        }
        val label = TextView(this).apply {
            this.text = text
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val insertBtn = TextView(this).apply {
            this.text = "↖"
            textSize = 18f
            gravity = android.view.Gravity.CENTER
            setTextColor(getColor(R.color.text_secondary))
            contentDescription = "Inserir sugestão na barra"
            setPadding(dp(12), dp(2), dp(4), dp(2))
            setOnClickListener {
                omniboxInput.setText(text)
                omniboxInput.setSelection(text.length)
                omniboxInput.requestFocus()
            }
        }
        row.addView(icon)
        row.addView(label)
        row.addView(insertBtn)
        return row
    }

    private fun suggestionRow(item: SavedItem): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener {
                closeOmnibox()
                loadInCurrentTab(item.url)
            }
        }
        val title = TextView(this).apply {
            text = item.title.ifBlank { item.url }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 14f
            setTextColor(getColor(R.color.text_primary))
        }
        val url = TextView(this).apply {
            text = item.url
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
        }
        row.addView(title)
        row.addView(url)
        return row
    }

    /** Troca de aba com deslize: a aba atual sai para o lado do gesto e a nova entra pelo lado oposto. */
    private var switchToken = 0

    private fun switchToTabAnimated(index: Int, direction: Int) {
        val width = webContainer.width.toFloat()
        if (index !in tabs.indices || direction == 0 || width <= 0f) {
            switchToTab(index)
            return
        }
        if (animatingSwitch) {
            // invalida a animacao anterior: o fim dela nao pode trocar de aba depois
            switchToken++
            homeView.animate().cancel()
            webContainer.animate().cancel()
            homeView.translationX = 0f
            homeView.alpha = 1f
            webContainer.translationX = 0f
            webContainer.alpha = 1f
            animatingSwitch = false
            switchToTab(index)
            return
        }
        animatingSwitch = true
        val token = ++switchToken
        val outgoing: View = if (homeView.visibility == View.VISIBLE) homeView else webContainer
        outgoing.animate()
            .translationX(direction * width * 0.35f)
            .alpha(0f)
            .setDuration(140L)
            .withEndAction {
                if (token != switchToken) return@withEndAction
                homeView.translationX = 0f
                homeView.alpha = 1f
                webContainer.translationX = 0f
                webContainer.alpha = 1f
                switchToTab(index)
                val incoming: View = if (homeView.visibility == View.VISIBLE) homeView else webContainer
                incoming.translationX = -direction * width * 0.35f
                incoming.alpha = 0f
                incoming.animate()
                    .translationX(0f)
                    .alpha(1f)
                    .setDuration(160L)
                    .withEndAction { if (token == switchToken) animatingSwitch = false }
                    .start()
            }
            .start()
    }

    private fun switchToTab(index: Int) {
        currentTab()?.let { captureThumbnail(it) }
        if (index !in tabs.indices) return
        if (customView != null) exitVideoFullscreen()
        currentIndex = index
        val tab = tabs[index]
        webContainer.removeAllViews()
        if (tab.url == UrlUtils.HOME_URL) {
            homeView.visibility = View.VISIBLE
            webContainer.visibility = View.GONE
            urlPill.background?.setTintList(null)
        } else {
            homeView.visibility = View.GONE
            webContainer.visibility = View.VISIBLE
            (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
            webContainer.addView(
                tab.webView,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
        }
        applyTabLifecycleState(tab, pauseInactive = true)
        showUnifiedBar()
        updateChrome()
    }

    private fun loadInCurrentTab(url: String) {
        val tab = currentTab() ?: return
        if (customView != null) exitVideoFullscreen()
        tab.url = url
        if (url == UrlUtils.HOME_URL) {
            homeView.visibility = View.VISIBLE
            webContainer.visibility = View.GONE
            urlPill.background?.setTintList(null)
        } else {
            homeView.visibility = View.GONE
            webContainer.visibility = View.VISIBLE
            if (tab.webView.parent !== webContainer) {
                (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
                webContainer.addView(
                    tab.webView,
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                )
            }
            tab.host = UrlUtils.extractHost(url).orEmpty()
            tab.webView.loadUrl(url)
        }
        updateChrome()
    }

    private fun updateChrome(layoutChanged: Boolean = false) {
        val tab = currentTab()
        updateTabCount()
        if (tab == null || tab.url == UrlUtils.HOME_URL) {
            urlDisplay.text = getString(R.string.home_page)
            urlLeadingIcon.setImageResource(R.drawable.ic_search)
            adblockCountBadge.visibility = View.GONE
            btnStopReload.visibility = View.GONE
            btnQrScan.visibility = View.VISIBLE
        } else {
            urlDisplay.text = when (AppSettings.urlContentMode(this)) {
                "title" -> tab.title.ifBlank { UrlUtils.extractHost(tab.url) ?: tab.url }
                "url" -> tab.url
                else -> UrlUtils.extractHost(tab.url) ?: tab.url
            }
            urlLeadingIcon.setImageResource(if (tab.url.startsWith("https://")) R.drawable.ic_shield else R.drawable.ic_search)
            btnStopReload.visibility = View.VISIBLE
            btnQrScan.visibility = View.GONE
            btnStopReload.setImageResource(if (tab.isLoading) R.drawable.ic_close else R.drawable.ic_refresh)
            val bc = AdBlocker.getTabBlockedCount(tab.id)
            if (bc > 0) {
                adblockCountBadge.text = bc.toString()
                adblockCountBadge.visibility = View.VISIBLE
            } else {
                adblockCountBadge.visibility = View.GONE
            }
        }
        val isHomeNow = tab == null || tab.url == UrlUtils.HOME_URL
        val posNow = AppSettings.toolbarPosition(this)
        if (layoutChanged || lastToolbarIsHome != isHomeNow || lastToolbarPos != posNow) {
            applyToolbarPreferences()
        }
        updateDetectorPill()
    }

    private fun updateTabCount() {
        tabCountText.text = tabs.size.toString()
        if (::twoRowTabCountText.isInitialized) twoRowTabCountText.text = tabs.size.toString()
        refreshTabStrip()
        val anyPrivate = tabs.any { it.isPrivate }
        if (privateSessionActive && !anyPrivate) deletePrivateProfile()
        privateSessionActive = anyPrivate
        tabCountText.animate().cancel()
        tabCountText.animate().scaleX(1.25f).scaleY(1.25f).setDuration(110L).withEndAction {
            tabCountText.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
        }.start()
    }

    private fun refreshTabStrip() {
        val pos = AppSettings.toolbarPosition(this)
        if (!AppSettings.tabStripEnabled(this) || pos == "default" || pos == "two_row") {
            tabStripScroll.visibility = View.GONE
            return
        }
        tabStripScroll.visibility = View.VISIBLE
        tabStripContainer.removeAllViews()
        tabs.forEachIndexed { idx, t ->
            val isActive = idx == currentIndex
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(6), 0)
                setBackgroundResource(if (isActive) R.drawable.bg_tab_chip_active else R.drawable.bg_tab_chip_inactive)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(30)
                ).apply { marginEnd = dp(6) }
                setOnClickListener { switchToTab(idx) }
            }
            val titleTv = TextView(this).apply {
                this.text = (if (t.isPrivate) "● " else "") + t.title.ifBlank { "Aba" }.take(20)
                textSize = 12.5f
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.parseColor(if (isActive) "#FFFFFFFF" else "#CCFFFFFF"))
            }
            val closeBtn = TextView(this).apply {
                this.text = "×"
                textSize = 15f
                includeFontPadding = false
                gravity = Gravity.CENTER
                setPadding(dp(8), 0, dp(4), 0)
                setTextColor(Color.parseColor(if (isActive) "#CCFFFFFF" else "#88FFFFFF"))
                contentDescription = "Fechar aba"
                setOnClickListener {
                    closeTab(idx)
                }
            }
            chip.addView(titleTv)
            chip.addView(closeBtn)
            tabStripContainer.addView(chip)
        }
    }

    // Floating 5x2 Menu Card (Via Browser style)
    private fun showPaginatedMenuSheet() {
        val dialog = Dialog(this)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.32f)
            setGravity(Gravity.BOTTOM)
            attributes = attributes.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                y = 0
            }
            WindowCompat.setDecorFitsSystemWindows(this, false)
        }

        val isTop = AppSettings.toolbarPosition(this@MainActivity) == "top"
        val isHome = currentTab() == null || currentTab()?.url == UrlUtils.HOME_URL
        val isFloating = if (isHome) AppSettings.toolbarStyle(this@MainActivity) == "floating" else false
        val expectedBarDp = if (isHome && isFloating) 62 else 58
        val floatingGap = if (isFloating) dp(8) else 0
        fun currentBarContentHeight(navBottom: Int): Int {
            if (isTop) return 0
            val raw = unifiedBar.height
            val contentH = if (isFloating) raw else (raw - navBottom)
            val fallback = dp(expectedBarDp)
            return if (raw > 0) contentH.coerceAtLeast(fallback) else fallback
        }

        val content = layoutInflater.inflate(R.layout.sheet_browser_menu, null)
        val wrapper = FrameLayout(this).apply {
            val sideMargin = dp(10)
            val baseBottomMargin = lastSysBottom + currentBarContentHeight(lastSysBottom) + floatingGap + dp(10)
            setPadding(sideMargin, 0, sideMargin, baseBottomMargin)
            clipToPadding = false
            setOnClickListener { dialog.dismiss() }
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )
        }
        content.isClickable = true
        content.isFocusable = true

        ViewCompat.setOnApplyWindowInsetsListener(wrapper) { v, insets ->
            val navBottom = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            ).bottom
            val barH = currentBarContentHeight(navBottom)
            v.setPadding(dp(10), 0, dp(10), navBottom + barH + floatingGap + dp(10))
            insets
        }

        val pager = content.findViewById<ViewPager2>(R.id.menuPager)
        val dotsContainer = content.findViewById<LinearLayout>(R.id.menuDotsContainer)
        val active = MenuLayoutStore.activeSpecs(this)
        val pages = active.chunked(MenuLayoutStore.PAGE_SIZE).ifEmpty { listOf(emptyList()) }
        val isWeb = currentTab()?.url?.startsWith("http") == true

        pager.adapter = MenuPagerAdapter(pages, isWeb) { spec ->
            if (spec.webPageOnly && !isWeb) {
                Toast.makeText(this, "Disponível ao abrir um site", Toast.LENGTH_SHORT).show()
                return@MenuPagerAdapter
            }
            dialog.dismiss()
            executeMenuAction(spec.id)
        }

        fun renderDots(selected: Int) {
            dotsContainer.removeAllViews()
            if (pages.size <= 1) return
            for (i in pages.indices) {
                val dot = View(this)
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (i == selected) 0xE6FFFFFF.toInt() else 0x52FFFFFF)
                }
                val size = dp(5)
                dot.layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                dotsContainer.addView(dot)
            }
        }
        renderDots(0)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = renderDots(position)
        })

        content.findViewById<ImageButton>(R.id.btnMenuCustomize).setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, MenuCustomizerActivity::class.java))
        }
        content.findViewById<ImageButton>(R.id.btnMenuExit).setOnClickListener {
            dialog.dismiss()
            performExitWithWipe()
        }
        content.findViewById<ImageButton>(R.id.btnMenuCollapse).setOnClickListener {
            dialog.dismiss()
        }

        dialog.setContentView(wrapper)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        ViewCompat.requestApplyInsets(wrapper)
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
                val next = !resolveEffectiveDesktopMode(tab)
                tab.desktopOverride = next
                applyUserAgent(tab.webView, next)
                tab.webView.reload()
                Toast.makeText(this, if (next) "Modo desktop ativado (esta aba)" else "Modo móvel ativado (esta aba)", Toast.LENGTH_SHORT).show()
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
                AdBlocker.syncFromPrefs(this)
                tabs.forEach { it.resolvedSiteSettings = null }
                showDarkSnackbar(getString(if (next) R.string.adblock_enabled_msg else R.string.adblock_disabled_msg))
            }
            "add_favorite" -> showQuickAddFavoriteDialog(tab)
            "fullscreen" -> toggleFullscreen(!isFullscreen)
            "view_source" -> loadInCurrentTab("view-source:${tab.url}")
            "add_home" -> {
                if (tab.url.startsWith("http")) {
                    val t = tab.title.ifBlank { UrlUtils.extractHost(tab.url) ?: "Atalho" }
                    Store.addOrUpdateShortcut(this, t, tab.url)
                    refreshSpeedDial()
                    Toast.makeText(this, "Adicionado à página inicial", Toast.LENGTH_SHORT).show()
                } else {
                    showAddShortcutDialog()
                }
            }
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

    private fun getResolvedSiteSettings(tab: BrowserTab, url: String = tab.url): ResolvedSiteSettings {
        tab.resolvedSiteSettings?.let { return it }
        return SiteSettingsStore.resolve(this, url).also { tab.resolvedSiteSettings = it }
    }

    private fun invalidateSiteSettingsForHost(host: String) {
        val normalized = UrlUtils.normalizeHost(host) ?: return
        tabs.forEach { t ->
            val tabHost = UrlUtils.normalizeHost(t.url)
            if (tabHost == normalized || tabHost?.endsWith(".$normalized") == true) {
                t.resolvedSiteSettings = null
            }
        }
    }

    private fun resolveEffectiveDesktopMode(
        tab: BrowserTab,
        resolved: ResolvedSiteSettings = getResolvedSiteSettings(tab)
    ): Boolean = tab.desktopOverride ?: resolved.desktopMode

    private fun applyUserAgent(wv: WebView, desktop: Boolean) {
        val targetUa = if (desktop) AppSettings.DESKTOP_UA else {
            val baseUa = defaultUserAgentCache ?: runCatching { WebSettings.getDefaultUserAgent(this) }.getOrNull().orEmpty().also {
                if (it.isNotEmpty()) defaultUserAgentCache = it
            }
            val preset = AppSettings.uaPreset(this)
            BrowserTools.resolveUserAgent(preset, AppSettings.customUa(this), baseUa)
        }
        if (wv.settings.userAgentString != targetUa) {
            wv.settings.userAgentString = targetUa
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

    private fun scheduleDetectorPillUpdate() {
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastDetectorPillUpdateMs
        if (elapsed >= 300L) {
            if (detectorPillScheduled.compareAndSet(false, true)) {
                lastDetectorPillUpdateMs = now
                uiHandler.post(detectorPillRunnable)
            }
        } else if (detectorPillScheduled.compareAndSet(false, true)) {
            uiHandler.postDelayed(detectorPillRunnable, 300L - elapsed)
        }
    }

    private fun updateDetectorPill() {
        val tab = currentTab()
        val show = tab != null && tab.url.startsWith("http") &&
            AppSettings.autoShowDetector(this) &&
            NetworkLogStore.mediaCount(tab.id) > 0 &&
            !isFullscreen
        if (show && tab != null) {
            val count = NetworkLogStore.mediaCount(tab.id)
            btnDetectorPill.text = "Recursos ($count)"
            btnDetectorPill.visibility = View.VISIBLE
        } else {
            btnDetectorPill.visibility = View.GONE
        }
    }

    private fun isolatedTabsSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Apaga o perfil da aba anonima (cookies, armazenamento e cache dela). Nao mexe nas abas normais. */
    private fun deletePrivateProfile() {
        if (!isolatedTabsSupported()) return
        runCatching { ProfileStore.getInstance().deleteProfile(privateProfileName) }
    }

    /** Mostra as paginas desta aba e deixa escolher para onde ir. */
    private fun showTabHistory() {
        val wv = currentTab()?.webView ?: return
        val list = wv.copyBackForwardList()
        if (list.size <= 1) return
        val titles = (0 until list.size).map { i ->
            val item = list.getItemAtIndex(i)
            (item.title?.takeIf { it.isNotBlank() } ?: item.url.orEmpty()).take(80)
        }.toTypedArray()
        val current = list.currentIndex
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.tab_history_title))
            .setSingleChoiceItems(titles, current) { dialog, which ->
                wv.goBackOrForward(which - current)
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showDarkSnackbar(msg: String) {
        val root = findViewById<View>(R.id.rootContainer)
        val sb = Snackbar.make(root, msg, Snackbar.LENGTH_LONG)
        sb.view.setBackgroundColor(Color.parseColor("#E61C1E22"))
        val tv = sb.view.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)
        tv?.setTextColor(Color.WHITE)
        tv?.maxLines = 4
        sb.setAnchorView(unifiedBar)
        sb.show()
    }

    private fun hideSystemBarsForFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun showSystemBarsAfterFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())
    }

    private fun enterVideoFullscreen(view: View, callback: WebChromeClient.CustomViewCallback?) {
        if (customView != null) {
            exitVideoFullscreen()
        }

        val root = findViewById<FrameLayout>(R.id.rootContainer)
        val container = fullscreenContainer ?: FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            elevation = dp(30).toFloat()
            isClickable = true
            isFocusable = true
        }.also { fullscreenContainer = it }

        (view.parent as? ViewGroup)?.removeView(view)
        container.removeAllViews()
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        if (container.parent == null) {
            root.addView(
                container,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        videoScreenLocked = false
        attachVideoOverlay(container)
        container.visibility = View.VISIBLE

        previousOrientationBeforeVideo = requestedOrientation
        customView = view
        customViewCallback = callback
        isFullscreen = true

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBarsForFullscreen()

        unifiedBar.visibility = View.GONE
        twoRowNavBar.visibility = View.GONE
        statusBarScrim.visibility = View.GONE
        tabStripScroll.visibility = View.GONE
        btnDetectorPill.visibility = View.GONE
        btnExitFullscreen.visibility = View.GONE

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
        scheduleHideVideoControls()
    }

    private fun scheduleHideVideoControls() {
        videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
        videoOverlayHandler.postDelayed(hideVideoControlsRunnable, 3_500L)
    }

    private fun showVideoHud(label: String) {
        val pill = videoHudPill ?: return
        videoSideHud?.visibility = View.GONE
        pill.text = label
        pill.visibility = View.VISIBLE
        videoOverlayHandler.removeCallbacks(hideVideoHudRunnable)
        videoOverlayHandler.postDelayed(hideVideoHudRunnable, 1_100L)
    }

    private fun showVideoSideHud(isRightSide: Boolean, title: String, fraction: Float, valueText: String) {
        val container = videoSideHud ?: run {
            showVideoHud("$title $valueText")
            return
        }
        val lp = container.layoutParams as? FrameLayout.LayoutParams
        if (lp != null) {
            lp.gravity = android.view.Gravity.CENTER_VERTICAL or
                if (isRightSide) android.view.Gravity.END else android.view.Gravity.START
            lp.marginStart = if (isRightSide) 0 else dp(22)
            lp.marginEnd = if (isRightSide) dp(22) else 0
            container.layoutParams = lp
        }
        videoHudPill?.visibility = View.GONE
        videoSideTitle?.text = title
        videoSideValue?.text = valueText
        val clamped = fraction.coerceIn(0f, 1f)
        videoSideBarFill?.let { fill ->
            val trackH = dp(110)
            val fillLp = fill.layoutParams
            fillLp.height = (trackH * clamped).toInt().coerceAtLeast(if (clamped > 0f) dp(3) else 0)
            fill.layoutParams = fillLp
            fill.setBackgroundColor(
                if (isRightSide) Color.parseColor("#FBBF24") else Color.parseColor("#38BDF8")
            )
        }
        container.visibility = View.VISIBLE
        videoOverlayHandler.removeCallbacks(hideVideoHudRunnable)
        videoOverlayHandler.postDelayed(hideVideoHudRunnable, 950L)
    }

    private fun setActiveVideoPlaybackRate(rate: Float) {
        videoPlaybackSpeed = rate
        val js = """
            (function() {
              var list = document.querySelectorAll('video');
              for (var i = 0; i < list.length; i++) {
                try { list[i].playbackRate = $rate; } catch (e) {}
              }
              return list.length;
            })();
        """.trimIndent()
        currentTab()?.webView?.evaluateJavascript(js, null)
        val txt = if (rate == rate.toInt().toFloat()) "${rate.toInt()}.0x" else "${rate}x"
        showVideoHud("Velocidade $txt")
    }

    private fun setActiveVideoScaleMode(mode: String, label: String) {
        videoScaleMode = mode
        val js = """
            (function() {
              var list = document.querySelectorAll('video');
              for (var i = 0; i < list.length; i++) {
                try { list[i].style.objectFit = '$mode'; } catch (e) {}
              }
              return list.length;
            })();
        """.trimIndent()
        currentTab()?.webView?.evaluateJavascript(js, null)
        showVideoHud("Tela: $label")
    }

    private fun enterVideoPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (_: Throwable) {
                showVideoHud("PiP indisponível")
            }
        } else {
            showVideoHud("PiP requer Android 8+")
        }
    }

    private fun seekActiveVideo(deltaSeconds: Int) {
        if (deltaSeconds == 0) return
        val js = """
            (function() {
              var fs = document.fullscreenElement || document.webkitFullscreenElement;
              var scope = fs || document;
              var v = (fs && fs.tagName === 'VIDEO') ? fs : null;
              if (!v) {
                var list = scope.querySelectorAll('video');
                for (var i = 0; i < list.length; i++) {
                  if (!list[i].paused && !list[i].ended) { v = list[i]; break; }
                }
                if (!v && list.length > 0) v = list[0];
              }
              if (!v && fs) {
                var all = document.querySelectorAll('video');
                for (var j = 0; j < all.length; j++) {
                  if (!all[j].paused && !all[j].ended) { v = all[j]; break; }
                }
                if (!v && all.length > 0) v = all[0];
              }
              if (!v) return false;
              var target = (v.currentTime || 0) + ($deltaSeconds);
              if (target < 0) target = 0;
              if (isFinite(v.duration) && v.duration > 0 && target > v.duration) target = v.duration;
              v.currentTime = target;
              return true;
            })();
        """.trimIndent()
        currentTab()?.webView?.evaluateJavascript(js, null)
        val label = if (deltaSeconds > 0) "+${deltaSeconds}s" else "${deltaSeconds}s"
        showVideoHud(label)
    }

    private fun openActiveVideoInExternalPlayer() {
        val js = """
            (function() {
              var fs = document.fullscreenElement || document.webkitFullscreenElement;
              var scope = fs || document;
              var v = (fs && fs.tagName === 'VIDEO') ? fs : null;
              if (!v) {
                var list = scope.querySelectorAll('video');
                for (var i = 0; i < list.length; i++) {
                  if (!list[i].paused && !list[i].ended) { v = list[i]; break; }
                }
                if (!v && list.length > 0) v = list[0];
              }
              if (!v) return '';
              return v.currentSrc || v.src || '';
            })();
        """.trimIndent()
        val wv = currentTab()?.webView ?: run {
            showVideoHud("Nenhum vídeo ativo")
            return
        }
        wv.evaluateJavascript(js) { raw ->
            val cleaned = raw?.trim()?.trim('"')
                ?.replace("\\/", "/")
                ?.replace("\u003d", "=")
                ?.replace("\u0026", "&")
                ?: ""
            if (cleaned.isBlank() || cleaned == "null") {
                showVideoHud("URL do vídeo não encontrada")
                return@evaluateJavascript
            }
            if (cleaned.startsWith("blob:", ignoreCase = true) || cleaned.startsWith("data:", ignoreCase = true)) {
                showVideoHud("Stream protegido (blob/data)")
                return@evaluateJavascript
            }
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(cleaned), "video/*")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(intent, "Abrir vídeo em"))
            }.onFailure {
                showVideoHud("Nenhum player externo encontrado")
            }
        }
    }

    private fun attachVideoOverlay(container: FrameLayout) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        var downX = 0f
        var downY = 0f
        var startBrightness = 0.5f
        var startVolume = 0
        var pendingSeekSec = 0
        var activeGesture = 0 // 0=none, 1=brightness, 2=volume, 3=horizontal seek
        var holdSpeedActive = false
        var speedBeforeHold = 1.0f
        val holdSpeedRunnable = Runnable {
            if (!videoScreenLocked && activeGesture == 0) {
                holdSpeedActive = true
                speedBeforeHold = videoPlaybackSpeed
                setActiveVideoPlaybackRate(2.0f)
                showVideoHud("2.0× (segurando)")
            }
        }

        val hitRect = Rect()
        val isOnVideoButton: (Float, Float) -> Boolean = { x, y ->
            val onControls = videoControlsBar?.takeIf { it.visibility == View.VISIBLE }?.let { bar ->
                bar.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onLeft = videoLeftControlsBar?.takeIf { it.visibility == View.VISIBLE }?.let { bar ->
                bar.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onTopBack = videoTopBackButton?.takeIf { it.visibility == View.VISIBLE }?.let { btn ->
                btn.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onSpeedPicker = videoSpeedPicker?.takeIf { it.visibility == View.VISIBLE }?.let { p ->
                p.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onFitPicker = videoFitPicker?.takeIf { it.visibility == View.VISIBLE }?.let { p ->
                p.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onReveal = videoOverlayRoot?.findViewWithTag<View>("video_reveal_btn")?.let { btn ->
                btn.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onLeftMenu = videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.takeIf { it.visibility == View.VISIBLE }?.let { v ->
                v.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            val onSpeedBadge = videoOverlayRoot?.findViewWithTag<View>("video_speed_badge")?.takeIf { it.visibility == View.VISIBLE }?.let { v ->
                v.getHitRect(hitRect)
                hitRect.contains(x.toInt(), y.toInt())
            } == true
            onControls || onLeft || onTopBack || onSpeedPicker || onFitPicker || onReveal || onLeftMenu || onSpeedBadge
        }

        val doubleTapDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                    if (videoScreenLocked) return false
                    if (isOnVideoButton(e.x, e.y)) return false
                    val rootW = videoOverlayRoot?.width ?: resources.displayMetrics.widthPixels
                    val delta = if (e.x < rootW / 2f) -10 else 10
                    seekActiveVideo(delta)
                    scheduleHideVideoControls()
                    return true
                }
            }
        )

        val overlay = object : FrameLayout(this) {
            override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
                if (!videoScreenLocked) {
                    doubleTapDetector.onTouchEvent(ev)
                }
                return super.dispatchTouchEvent(ev)
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (videoScreenLocked) return false
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                        activeGesture = 0
                        pendingSeekSec = 0
                        holdSpeedActive = false
                        val lp = window.attributes
                        startBrightness = if (lp.screenBrightness in 0.01f..1.0f) lp.screenBrightness else 0.5f
                        startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                        videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                        if (!isOnVideoButton(downX, downY)) {
                            videoOverlayHandler.postDelayed(holdSpeedRunnable, 420L)
                        }
                        return false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                        }
                        if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.25f) {
                            activeGesture = if (downX < width / 2f) 2 else 1 // esquerdo = audio/volume, direito = brilho
                            return true
                        }
                        if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.25f && !isOnVideoButton(downX, downY)) {
                            activeGesture = 3
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                        if (holdSpeedActive) {
                            holdSpeedActive = false
                            setActiveVideoPlaybackRate(speedBeforeHold)
                            scheduleHideVideoControls()
                        }
                    }
                }
                return false
            }

            override fun onTouchEvent(ev: MotionEvent): Boolean {
                if (videoScreenLocked) return true
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        if (activeGesture == 1 || activeGesture == 2) {
                            val dy = downY - ev.y
                            val range = (height * 0.6f).coerceAtLeast(200f)
                            if (activeGesture == 1) {
                                val next = (startBrightness + dy / range).coerceIn(0.05f, 1.0f)
                                val lp = window.attributes
                                lp.screenBrightness = next
                                window.attributes = lp
                                showVideoSideHud(true, "Brilho", next, "${(next * 100f).roundToInt()}%")
                                return true
                            } else {
                                val delta = (dy / range) * maxVol
                                val nextVol = (startVolume + delta).roundToInt().coerceIn(0, maxVol)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                val frac = nextVol.toFloat() / maxVol.toFloat()
                                val pct = (frac * 100f).roundToInt()
                                showVideoSideHud(false, "Áudio", frac, "$pct%")
                                return true
                            }
                        } else if (activeGesture == 3) {
                            val dx = ev.x - downX
                            val span = (width.coerceAtLeast(320)).toFloat()
                            val seconds = ((dx / span) * 90f).roundToInt().coerceIn(-120, 120)
                            pendingSeekSec = seconds
                            val label = if (seconds >= 0) "+${seconds}s" else "${seconds}s"
                            showVideoHud(label)
                            return true
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                        if (holdSpeedActive) {
                            holdSpeedActive = false
                            setActiveVideoPlaybackRate(speedBeforeHold)
                        } else if (activeGesture == 3 && pendingSeekSec != 0) {
                            seekActiveVideo(pendingSeekSec)
                        }
                        pendingSeekSec = 0
                        activeGesture = 0
                        scheduleHideVideoControls()
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        videoOverlayHandler.removeCallbacks(holdSpeedRunnable)
                        if (holdSpeedActive) {
                            holdSpeedActive = false
                            setActiveVideoPlaybackRate(speedBeforeHold)
                        }
                        pendingSeekSec = 0
                        activeGesture = 0
                        scheduleHideVideoControls()
                    }
                }
                return activeGesture != 0
            }
        }

        // Shield that swallows all screen touches when the padlock is engaged
        val lockShield = View(this).apply {
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            setOnClickListener {
                videoLeftControlsBar?.visibility = View.VISIBLE
                videoControlsBar?.visibility = View.VISIBLE
                videoTopBackButton?.visibility = View.VISIBLE
                videoSpeedPicker?.visibility = View.GONE
                videoFitPicker?.visibility = View.GONE
                videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.visibility = View.GONE
                videoOverlayRoot?.findViewWithTag<View>("video_speed_badge")?.visibility = View.VISIBLE
                showVideoHud("Tela bloqueada")
                videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
                videoOverlayHandler.postDelayed({
                    if (videoScreenLocked) {
                        videoLeftControlsBar?.visibility = View.GONE
                        videoControlsBar?.visibility = View.GONE
                        videoTopBackButton?.visibility = View.GONE
                    }
                }, 2_200L)
            }
        }
        overlay.addView(
            lockShield,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Floating HUD pill for brightness / volume / lock state
        val hud = TextView(this).apply {
            visibility = View.GONE
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.NORMAL)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundResource(R.drawable.bg_popup_dark)
        }
        overlay.addView(
            hud,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER
            )
        )

        // ViblyHz-style vertical side HUD (Left = Áudio, Right = Brilho)
        val sideHud = LinearLayout(this).apply {
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(12), dp(10), dp(12))
            setBackgroundResource(R.drawable.bg_popup_dark)
        }
        val sideTitle = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            text = "Áudio"
        }
        val sideTrack = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#33FFFFFF"))
        }
        val sideFill = View(this).apply {
            setBackgroundColor(Color.parseColor("#38BDF8"))
        }
        sideTrack.addView(
            sideFill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(55),
                android.view.Gravity.BOTTOM
            )
        )
        val sideValue = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.NORMAL)
            text = "50%"
        }
        sideHud.addView(sideTitle)
        sideHud.addView(sideTrack, LinearLayout.LayoutParams(dp(6), dp(110)).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        })
        sideHud.addView(sideValue)
        overlay.addView(
            sideHud,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
            ).apply {
                marginStart = dp(22)
            }
        )

        // Helper for subtle dark translucent pill background used only for floating vertical pickers
        fun makePickerBg(): android.graphics.drawable.GradientDrawable {
            return android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#E014161A"))
                cornerRadius = dp(14).toFloat()
                setStroke(1, Color.parseColor("#26FFFFFF"))
            }
        }

        // Top-left back arrow to exit fullscreen (Via style: bare crisp white icon, no box)
        val btnTopBack = ImageButton(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            setColorFilter(Color.WHITE)
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Voltar"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                exitVideoFullscreen()
            }
        }
        overlay.addView(
            btnTopBack,
            FrameLayout.LayoutParams(dp(44), dp(44), android.view.Gravity.TOP or android.view.Gravity.START).apply {
                topMargin = dp(12)
                marginStart = dp(10)
            }
        )

        // Left vertical controls (Via style: bare floating white icons — Lock + PiP icon, no heavy pill box)
        val leftBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            background = null
        }

        // Right vertical controls (Via style: bare floating vertical column — Speed, Fit, Rotate)
        val controlsBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            background = null
        }

        // Via-style vertical floating speed picker on the right edge
        val speedPicker = LinearLayout(this).apply {
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            background = makePickerBg()
        }

        // Via-style vertical floating screen-fit picker on the right edge
        val fitPicker = LinearLayout(this).apply {
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            background = makePickerBg()
        }

        val speeds = floatArrayOf(3.0f, 2.0f, 1.5f, 1.25f, 1.0f, 0.75f, 0.5f)
        val speedButtons = mutableListOf<Pair<Float, TextView>>()

        fun formatSpeedShort(rate: Float): String {
            return if (rate == rate.toInt().toFloat()) "${rate.toInt()}.0x" else "${rate}x"
        }

        fun formatSpeedMenu(rate: Float): String {
            return if (rate == rate.toInt().toFloat()) "${rate.toInt()}.0" else "$rate"
        }

        val speedBadgePill = TextView(this).apply {
            tag = "video_speed_badge"
            text = formatSpeedShort(videoPlaybackSpeed).uppercase()
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.NORMAL)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.parseColor("#8814161A"))
                cornerRadius = dp(12).toFloat()
            }
            contentDescription = "Nível de velocidade atual"
        }

        val speedStepValue = TextView(this).apply {
            text = formatSpeedShort(videoPlaybackSpeed)
            setTextColor(Color.WHITE)
            textSize = 12f
            gravity = android.view.Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.NORMAL)
        }

        var btnSpeedRef: TextView? = null

        fun refreshSpeedHighlights() {
            val shortTxt = formatSpeedShort(videoPlaybackSpeed)
            speedBadgePill.text = shortTxt.uppercase()
            speedStepValue.text = shortTxt
            btnSpeedRef?.text = shortTxt
            speedButtons.forEach { (rate, tv) ->
                val active = abs(rate - videoPlaybackSpeed) < 0.01f
                tv.setBackgroundColor(if (active) Color.parseColor("#38FFFFFF") else Color.TRANSPARENT)
                tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#CCFFFFFF"))
                tv.setTypeface(null, android.graphics.Typeface.NORMAL)
            }
        }

        fun stepSpeedBy(delta: Float) {
            val next = (((videoPlaybackSpeed + delta) * 4f).roundToInt() / 4f).coerceIn(0.25f, 4.0f)
            setActiveVideoPlaybackRate(next)
            refreshSpeedHighlights()
            videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
        }

        val stepRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(6), dp(4), dp(6), dp(6))
        }
        val btnSpeedMinus = TextView(this).apply {
            text = "-"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { stepSpeedBy(-0.25f) }
        }
        val btnSpeedPlus = TextView(this).apply {
            text = "+"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { stepSpeedBy(0.25f) }
        }
        stepRow.addView(btnSpeedMinus)
        stepRow.addView(speedStepValue, LinearLayout.LayoutParams(dp(44), LinearLayout.LayoutParams.WRAP_CONTENT))
        stepRow.addView(btnSpeedPlus)
        speedPicker.addView(stepRow)

        val stepDivider = View(this).apply {
            setBackgroundColor(Color.parseColor("#26FFFFFF"))
        }
        speedPicker.addView(stepDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))

        val btnSpeed = TextView(this).apply {
            text = formatSpeedShort(videoPlaybackSpeed)
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.NORMAL)
            gravity = android.view.Gravity.CENTER
            setShadowLayer(4f, 0f, 1f, Color.parseColor("#CC000000"))
            contentDescription = "Velocidade de reprodução"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                fitPicker.visibility = View.GONE
                videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.visibility = View.GONE
                val show = speedPicker.visibility != View.VISIBLE
                if (show) {
                    refreshSpeedHighlights()
                    speedPicker.visibility = View.VISIBLE
                    videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
                } else {
                    speedPicker.visibility = View.GONE
                    scheduleHideVideoControls()
                }
            }
        }

        btnSpeedRef = btnSpeed
        speedBadgePill.setOnClickListener {
            btnSpeed.performClick()
        }
        overlay.addView(
            speedBadgePill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP or android.view.Gravity.START
            ).apply {
                topMargin = dp(60)
                marginStart = dp(12)
            }
        )

        speeds.forEach { r ->
            val tv = TextView(this).apply {
                text = formatSpeedMenu(r)
                textSize = 13f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(16), dp(5), dp(16), dp(5))
                setOnClickListener {
                    setActiveVideoPlaybackRate(r)
                    refreshSpeedHighlights()
                    speedPicker.visibility = View.GONE
                    scheduleHideVideoControls()
                }
            }
            speedButtons.add(r to tv)
            speedPicker.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        refreshSpeedHighlights()

        val fitModes = arrayOf("contain" to "Ajustar", "cover" to "Preencher", "fill" to "Esticar", "none" to "Original")
        val fitButtons = mutableListOf<Pair<String, TextView>>()

        fun refreshFitHighlights() {
            fitButtons.forEach { (mode, tv) ->
                val active = mode == videoScaleMode
                tv.setBackgroundColor(if (active) Color.parseColor("#38FFFFFF") else Color.TRANSPARENT)
                tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#CCFFFFFF"))
                tv.setTypeface(null, android.graphics.Typeface.NORMAL)
            }
        }

        val btnFit = ImageButton(this).apply {
            setImageResource(R.drawable.ic_aspect_ratio)
            setColorFilter(Color.WHITE)
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Ajuste de tela"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                speedPicker.visibility = View.GONE
                videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.visibility = View.GONE
                val show = fitPicker.visibility != View.VISIBLE
                if (show) {
                    refreshFitHighlights()
                    fitPicker.visibility = View.VISIBLE
                    videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
                } else {
                    fitPicker.visibility = View.GONE
                    scheduleHideVideoControls()
                }
            }
        }

        fitModes.forEach { (mode, label) ->
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                gravity = android.view.Gravity.CENTER
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener {
                    setActiveVideoScaleMode(mode, label)
                    refreshFitHighlights()
                    fitPicker.visibility = View.GONE
                    scheduleHideVideoControls()
                }
            }
            fitButtons.add(mode to tv)
            fitPicker.addView(tv, LinearLayout.LayoutParams(dp(106), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        refreshFitHighlights()

        val btnOrientation = ImageButton(this).apply {
            setImageResource(R.drawable.ic_orientation)
            setColorFilter(Color.WHITE)
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Girar tela"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                speedPicker.visibility = View.GONE
                fitPicker.visibility = View.GONE
                val currentLand = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                requestedOrientation = if (currentLand) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
                showVideoHud(if (currentLand) "Retrato" else "Paisagem")
                scheduleHideVideoControls()
            }
        }

        controlsBar.addView(btnSpeed, LinearLayout.LayoutParams(dp(44), dp(40)))
        controlsBar.addView(btnFit, LinearLayout.LayoutParams(dp(42), dp(42)).apply { topMargin = dp(10) })
        controlsBar.addView(btnOrientation, LinearLayout.LayoutParams(dp(42), dp(42)).apply { topMargin = dp(10) })

        val btnLock = ImageButton(this).apply {
            setImageResource(R.drawable.ic_lock)
            setColorFilter(Color.WHITE)
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Bloquear tela"
            setOnClickListener {
                videoScreenLocked = !videoScreenLocked
                lockShield.visibility = if (videoScreenLocked) View.VISIBLE else View.GONE
                setColorFilter(if (videoScreenLocked) Color.parseColor("#38BDF8") else Color.WHITE)
                controlsBar.alpha = if (videoScreenLocked) 0.35f else 1f
                btnTopBack.alpha = if (videoScreenLocked) 0.35f else 1f
                btnTopBack.isEnabled = !videoScreenLocked
                btnOrientation.isEnabled = !videoScreenLocked
                btnSpeed.isEnabled = !videoScreenLocked
                btnFit.isEnabled = !videoScreenLocked
                speedBadgePill.isEnabled = !videoScreenLocked
                speedBadgePill.alpha = if (videoScreenLocked) 0.35f else 1f
                speedPicker.visibility = View.GONE
                fitPicker.visibility = View.GONE
                videoOverlayRoot?.findViewWithTag<View>("video_left_menu")?.visibility = View.GONE
                showVideoHud(if (videoScreenLocked) "Tela bloqueada" else "Tela desbloqueada")
                if (!videoScreenLocked) scheduleHideVideoControls()
            }
        }

        val btnPip = ImageButton(this).apply {
            setImageResource(R.drawable.ic_pip)
            setColorFilter(Color.WHITE)
            background = null
            setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Mini janela (PiP)"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                speedPicker.visibility = View.GONE
                fitPicker.visibility = View.GONE
                enterVideoPipMode()
            }
        }

        var videoLoopOn = false
        var videoMutedOn = false

        val leftOptionsMenu = LinearLayout(this).apply {
            tag = "video_left_menu"
            visibility = View.GONE
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            background = makePickerBg()
        }

        fun addLeftMenuOption(label: String, onClick: (TextView) -> Unit): TextView {
            val tv = TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(Color.WHITE)
                setTypeface(null, android.graphics.Typeface.NORMAL)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                setOnClickListener {
                    onClick(this)
                    leftOptionsMenu.visibility = View.GONE
                    scheduleHideVideoControls()
                }
            }
            leftOptionsMenu.addView(tv, LinearLayout.LayoutParams(dp(168), LinearLayout.LayoutParams.WRAP_CONTENT))
            return tv
        }

        addLeftMenuOption("Repetir vídeo: Não") { tv ->
            videoLoopOn = !videoLoopOn
            val js = "(function(){var l=document.querySelectorAll('video');for(var i=0;i<l.length;i++){try{l[i].loop=$videoLoopOn;}catch(e){}}return l.length;})();"
            currentTab()?.webView?.evaluateJavascript(js, null)
            tv.text = if (videoLoopOn) "Repetir vídeo: Sim" else "Repetir vídeo: Não"
            showVideoHud(if (videoLoopOn) "Repetição ativada" else "Repetição desativada")
        }
        addLeftMenuOption("Silenciar áudio: Não") { tv ->
            videoMutedOn = !videoMutedOn
            val js = "(function(){var l=document.querySelectorAll('video');for(var i=0;i<l.length;i++){try{l[i].muted=$videoMutedOn;}catch(e){}}return l.length;})();"
            currentTab()?.webView?.evaluateJavascript(js, null)
            tv.text = if (videoMutedOn) "Silenciar áudio: Sim" else "Silenciar áudio: Não"
            showVideoHud(if (videoMutedOn) "Áudio silenciado" else "Áudio ativado")
        }
        addLeftMenuOption("Mini janela (PiP)") {
            enterVideoPipMode()
        }
        addLeftMenuOption("Player externo") {
            openActiveVideoInExternalPlayer()
        }

        val btnLeftMore = TextView(this).apply {
            text = "⋮"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = android.view.Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.NORMAL)
            setShadowLayer(4f, 0f, 1f, Color.parseColor("#CC000000"))
            contentDescription = "Mais opções do vídeo"
            setOnClickListener {
                if (videoScreenLocked) return@setOnClickListener
                speedPicker.visibility = View.GONE
                fitPicker.visibility = View.GONE
                val show = leftOptionsMenu.visibility != View.VISIBLE
                leftOptionsMenu.visibility = if (show) View.VISIBLE else View.GONE
                if (show) videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
                else scheduleHideVideoControls()
            }
        }

        overlay.addView(
            leftOptionsMenu,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
            ).apply {
                marginStart = dp(60)
            }
        )

        leftBar.addView(btnLock, LinearLayout.LayoutParams(dp(42), dp(42)))
        leftBar.addView(btnPip, LinearLayout.LayoutParams(dp(42), dp(42)).apply { topMargin = dp(10) })
        leftBar.addView(btnLeftMore, LinearLayout.LayoutParams(dp(42), dp(42)).apply { topMargin = dp(6) })

        overlay.addView(
            leftBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
            ).apply {
                marginStart = dp(12)
            }
        )

        overlay.addView(
            controlsBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.END
            ).apply {
                marginEnd = dp(12)
            }
        )

        overlay.addView(
            speedPicker,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.END
            ).apply {
                marginEnd = dp(58)
            }
        )

        overlay.addView(
            fitPicker,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.END
            ).apply {
                marginEnd = dp(58)
            }
        )

        // Subtle corner reveal icon so controls are always recoverable even if page swallows taps
        val revealBtn = ImageButton(this).apply {
            tag = "video_reveal_btn"
            setImageResource(R.drawable.ic_tune)
            setColorFilter(Color.parseColor("#B3FFFFFF"))
            alpha = 0.4f
            background = null
            contentDescription = "Controles do player"
            setOnClickListener {
                val visible = controlsBar.visibility == View.VISIBLE
                val nextVis = if (visible) View.GONE else View.VISIBLE
                controlsBar.visibility = nextVis
                leftBar.visibility = nextVis
                btnTopBack.visibility = nextVis
                if (visible) {
                    speedPicker.visibility = View.GONE
                    fitPicker.visibility = View.GONE
                } else if (!videoScreenLocked) {
                    scheduleHideVideoControls()
                }
            }
        }
        val revealLp = FrameLayout.LayoutParams(dp(36), dp(36), android.view.Gravity.BOTTOM or android.view.Gravity.END).apply {
            bottomMargin = dp(14)
            marginEnd = dp(14)
        }
        overlay.addView(revealBtn, revealLp)

        container.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        videoOverlayRoot = overlay
        videoLockShield = lockShield
        videoLeftControlsBar = leftBar
        videoControlsBar = controlsBar
        videoTopBackButton = btnTopBack
        videoSpeedPicker = speedPicker
        videoFitPicker = fitPicker
        videoHudPill = hud
        videoSideHud = sideHud
        videoSideTitle = sideTitle
        videoSideValue = sideValue
        videoSideBarFill = sideFill
        videoLockButton = btnLock
    }

    private fun exitVideoFullscreen() {
        if (isExitingCustomView) return
        val view = customView
        val callback = customViewCallback
        if (view == null && callback == null && fullscreenContainer == null) return

        isExitingCustomView = true
        try {
            customView = null
            customViewCallback = null
            isFullscreen = false

            fullscreenContainer?.let { container ->
                container.removeAllViews()
                container.visibility = View.GONE
                (container.parent as? ViewGroup)?.removeView(container)
            }

            videoOverlayHandler.removeCallbacks(hideVideoControlsRunnable)
            videoOverlayHandler.removeCallbacks(hideVideoHudRunnable)
            videoScreenLocked = false
            videoOverlayRoot = null
            videoLockShield = null
            videoLeftControlsBar = null
            videoControlsBar = null
            videoHudPill = null
            videoSideHud = null
            videoSideTitle = null
            videoSideValue = null
            videoSideBarFill = null
            videoPlaybackSpeed = 1.0f
            videoScaleMode = "contain"
            videoLockButton = null
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            showSystemBarsAfterFullscreen()

            val prev = previousOrientationBeforeVideo
            previousOrientationBeforeVideo = null
            if (prev != null) {
                requestedOrientation = prev
            } else {
                applyOrientation()
            }

            unifiedBar.visibility = View.VISIBLE
            btnExitFullscreen.visibility = View.GONE
            applyToolbarPreferences()
            updateDetectorPill()

            runCatching { callback?.onCustomViewHidden() }
        } finally {
            isExitingCustomView = false
        }
    }

    private fun toggleFullscreen(enable: Boolean) {
        if (!enable && customView != null) {
            exitVideoFullscreen()
            return
        }
        isFullscreen = enable
        if (enable) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            hideSystemBarsForFullscreen()
            unifiedBar.visibility = View.GONE
            statusBarScrim.visibility = View.GONE
            tabStripScroll.visibility = View.GONE
            btnDetectorPill.visibility = View.GONE
            btnExitFullscreen.visibility = View.VISIBLE
            val wcLp = webContainer.layoutParams as FrameLayout.LayoutParams
            wcLp.topMargin = 0
            wcLp.bottomMargin = 0
            webContainer.layoutParams = wcLp
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            showSystemBarsAfterFullscreen()
            unifiedBar.visibility = View.VISIBLE
            btnExitFullscreen.visibility = View.GONE
            applyToolbarPreferences()
            updateDetectorPill()
        }
    }

    private fun updateStatusBarAppearance(isHome: Boolean) {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        statusBarScrim.setBackgroundColor(
            if (isDark) Color.parseColor("#121214") else getColor(R.color.bg_primary)
        )
        statusBarScrim.visibility = if (isFullscreen || isHome) View.GONE else View.VISIBLE
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        val useLightIcons = isHome || isDark
        controller.isAppearanceLightStatusBars = !useLightIcons
        controller.isAppearanceLightNavigationBars = !useLightIcons
    }

    private fun showQuickAddFavoriteDialog(tab: BrowserTab) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val titleIn = EditText(this).apply { hint = "Título"; if (tab.url.startsWith("http")) setText(tab.title) }
        val urlIn = EditText(this).apply { hint = "https://"; if (tab.url.startsWith("http")) setText(tab.url) }
        val pinCheck = android.widget.CheckBox(this).apply { text = "Adicionar à página inicial" }
        box.addView(titleIn); box.addView(urlIn); box.addView(pinCheck)
        MaterialAlertDialogBuilder(this)
            .setTitle("Add favorite")
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                val raw = urlIn.text.toString().trim()
                val u = UrlUtils.normalizeShortcutUrl(raw)
                if (u != null) {
                    val t = titleIn.text.toString().trim().ifBlank { UrlUtils.extractHost(u) ?: u }
                    if (!Store.isBookmarked(this, u)) Store.toggleBookmark(this, t, u)
                    if (pinCheck.isChecked) {
                        Store.addOrUpdateShortcut(this, t, u)
                        refreshSpeedDial()
                    }
                    Toast.makeText(this, "Favorito salvo", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showResourcesDialog() {
        val tab = currentTab() ?: return
        val media = NetworkLogStore.snapshotMedia(tab.id, includeImages = false)
        if (media.isEmpty()) {
            showDarkSnackbar(getString(R.string.no_resources_hint))
            return
        }
        val i = Intent(this, ResourceDetectorActivity::class.java).apply {
            putExtra(ResourceDetectorActivity.EXTRA_TAB_ID, tab.id)
            putExtra(ResourceDetectorActivity.EXTRA_PAGE_URL, tab.url)
            putExtra(ResourceDetectorActivity.EXTRA_USER_AGENT, tab.webView.settings.userAgentString)
        }
        resourceDetectorLauncher.launch(i)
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
                    // apenas copia a URL: sem efeito colateral no AdBlock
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
        val onOff = { b: Boolean -> if (b) "Permitir / ON" else "Bloquear / OFF" }
        val items = arrayOf(
            "[Conteúdo] Tamanho do texto (${AppSettings.textZoom(this)}%)",
            "[Conteúdo] Agente de usuário",
            "[Conteúdo] Modo desktop: ${onOff(resolved.desktopMode)}",
            "[Conteúdo] Imagens: ${onOff(resolved.showImages)}",
            "[Básico] Bloqueio de anúncios: ${onOff(resolved.adBlockEnabled)}",
            "[Básico] Relaxar proteções só nesta aba: ${if (resolved.relaxedThisSession) "ATIVO" else "OFF"}",
            "[Permissões] Microfone: ${onOff(resolved.micAllowed)}",
            "[Permissões] Câmera: ${onOff(resolved.cameraAllowed)}",
            "[Permissões] Localização: ${onOff(resolved.locationAllowed)}",
            "[Permissões] Abrir aplicativo externo: ${onOff(resolved.openAppAllowed)}",
            "[Permissões] Redirecionamento: ${onOff(resolved.redirectAllowed)}",
            "[Avançado] JavaScript: ${onOff(resolved.jsEnabled)}",
            "[Avançado] Cookies de terceiros: ${onOff(resolved.thirdPartyCookies)}",
            "[Avançado] Pop-ups: ${onOff(resolved.popupsAllowed)}",
            "[Avançado] Limpar regras cosméticas (${resolved.cosmeticRules.size})"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Configurações — $host")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showTextSizeDialog()
                    1 -> showUserAgentDialog()
                    2 -> {
                        val nextDesktop = !resolved.desktopMode
                        SiteSettingsStore.update(this, host) { it.copy(desktopMode = nextDesktop) }
                        currentTab()?.let {
                            it.desktopOverride = null
                            applyUserAgent(it.webView, nextDesktop)
                        }
                    }
                    3 -> {
                        SiteSettingsStore.update(this, host) { it.copy(showImages = !resolved.showImages) }
                        currentTab()?.webView?.settings?.loadsImagesAutomatically = !resolved.showImages
                    }
                    4 -> SiteSettingsStore.update(this, host) { it.copy(adBlockEnabled = !resolved.adBlockEnabled) }
                    5 -> {
                        SiteSettingsStore.relaxForSession(host)
                        currentTab()?.webView?.reload()
                        Toast.makeText(this, "Proteções relaxadas só nesta sessão", Toast.LENGTH_SHORT).show()
                    }
                    6 -> SiteSettingsStore.update(this, host) { it.copy(micAllowed = !resolved.micAllowed) }
                    7 -> SiteSettingsStore.update(this, host) { it.copy(cameraAllowed = !resolved.cameraAllowed) }
                    8 -> SiteSettingsStore.update(this, host) { it.copy(locationAllowed = !resolved.locationAllowed) }
                    9 -> SiteSettingsStore.update(this, host) { it.copy(openAppAllowed = !resolved.openAppAllowed) }
                    10 -> SiteSettingsStore.update(this, host) { it.copy(redirectAllowed = !resolved.redirectAllowed) }
                    11 -> SiteSettingsStore.update(this, host) { it.copy(jsEnabled = !resolved.jsEnabled) }
                    12 -> SiteSettingsStore.update(this, host) { it.copy(thirdPartyCookies = !resolved.thirdPartyCookies) }
                    13 -> {
                        val allowPopups = !resolved.popupsAllowed
                        SiteSettingsStore.update(this, host) { it.copy(popupsAllowed = allowPopups) }
                        currentTab()?.webView?.settings?.javaScriptCanOpenWindowsAutomatically = allowPopups
                    }
                    14 -> SiteSettingsStore.update(this, host) { it.copy(cosmeticRules = emptyList()) }
                }
                if (which in 2..14) invalidateSiteSettingsForHost(host)
                if (which in listOf(2, 4, 11, 12)) currentTab()?.webView?.reload()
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
        qrScannerLauncher.launch(Intent(this, QrScannerActivity::class.java))
    }

    private fun copyText(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Atlas", text))
    }

    private fun showDownloadConfirmDialog(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long,
        referer: String?,
        sourceWebView: WebView? = null
    ) {
        if (isFinishing || isDestroyed) return
        val fileName = AtlasDownloader.parseContentDisposition(contentDisposition)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: URLUtil.guessFileName(url, contentDisposition, mimeType)
                .ifBlank { "download" }

        val sizeLine = if (contentLength > 0L) {
            formatFileSize(contentLength)
        } else {
            "Tamanho desconhecido"
        }
        val isBlob = url.lowercase(java.util.Locale.ROOT).startsWith("blob:")
        val metaLine = if (isBlob) "Arquivo gerado pela página · $sizeLine" else sizeLine

        val view = layoutInflater.inflate(R.layout.dialog_download_confirm, null)
        val fileInput = view.findViewById<EditText>(R.id.dlConfirmFilename)
        fileInput.setText(fileName)
        fileInput.setSelection(fileName.length)
        view.findViewById<TextView>(R.id.dlConfirmMeta).text = metaLine

        val dialog = MaterialAlertDialogBuilder(this)
            .setView(view)
            .create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))

        view.findViewById<TextView>(R.id.dlConfirmCopy).setOnClickListener {
            copyText(url)
            Toast.makeText(this, "Link copiado", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        view.findViewById<TextView>(R.id.dlConfirmExternal).setOnClickListener {
            dialog.dismiss()
            runCatching {
                val extIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(extIntent, "Baixar com"))
            }.onFailure {
                Toast.makeText(this, "Nenhum app externo disponível para este link", Toast.LENGTH_SHORT).show()
            }
        }
        view.findViewById<TextView>(R.id.dlConfirmCancel).setOnClickListener {
            dialog.dismiss()
        }
        view.findViewById<TextView>(R.id.dlConfirmOk).setOnClickListener {
            val chosenName = fileInput.text?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: fileName
            dialog.dismiss()
            if (isBlob) {
                val targetWv = sourceWebView ?: currentTab()?.webView
                if (targetWv != null) {
                    Toast.makeText(this, "Capturando download: $chosenName", Toast.LENGTH_SHORT).show()
                    val js = AtlasDownloader.buildBlobDownloadJs(
                        blobUrl = url,
                        suggestedFilename = chosenName,
                        mimeType = mimeType
                    )
                    targetWv.evaluateJavascript(js, null)
                } else {
                    Toast.makeText(this, "Aba inativa para baixar link blob:", Toast.LENGTH_SHORT).show()
                }
            } else {
                AtlasDownloader.start(
                    context = this,
                    rawUrl = url,
                    suggestedFilename = chosenName,
                    mimeType = mimeType,
                    userAgent = userAgent,
                    referer = referer,
                    contentDisposition = contentDisposition
                )
            }
        }
        dialog.show()
    }

    private fun formatFileSize(bytes: Long): String {
        val safe = if (bytes < 0L) 0L else bytes
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", safe / 1024.0)
            else -> "$safe B"
        }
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
                    it.desktopOverride = false
                    applyUserAgent(it.webView, false)
                    it.webView.reload()
                }
            }
            .show()
    }

    private fun showTabsSheet() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val content = layoutInflater.inflate(R.layout.sheet_tabs, null)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(0.28f)
            setGravity(Gravity.BOTTOM)
            attributes = attributes.apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                y = 0
            }
            WindowCompat.setDecorFitsSystemWindows(this, false)
        }

        val isTop = AppSettings.toolbarPosition(this@MainActivity) == "top"
        val isHome = currentTab() == null || currentTab()?.url == UrlUtils.HOME_URL
        val isFloating = if (isHome) AppSettings.toolbarStyle(this@MainActivity) == "floating" else false
        val expectedBarDp = if (isHome && isFloating) 62 else 58
        val floatingGap = if (isFloating) dp(8) else 0
        val sideMargin = dp(10)
        fun currentBarContentHeight(navBottom: Int): Int {
            if (isTop) return 0
            val raw = unifiedBar.height
            val contentH = if (isFloating) raw else (raw - navBottom)
            val fallback = dp(expectedBarDp)
            return if (raw > 0) contentH.coerceAtLeast(fallback) else fallback
        }

        val wrapper = FrameLayout(this).apply {
            val initBar = currentBarContentHeight(lastSysBottom)
            setPadding(sideMargin, 0, sideMargin, lastSysBottom + initBar + floatingGap + dp(10))
            clipToPadding = false
            setOnClickListener { dialog.dismiss() }
            addView(
                content,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                )
            )
        }
        content.isClickable = true
        content.isFocusable = true

        val list = content.findViewById<RecyclerView>(R.id.tabsList)
        list.layoutManager = LinearLayoutManager(this)
        val windowH = findViewById<View>(R.id.rootContainer).height
            .takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val maxH = (windowH - lastSysTop - lastSysBottom - dp(expectedBarDp + 84)).coerceAtLeast(dp(120))

        ViewCompat.setOnApplyWindowInsetsListener(wrapper) { v, insets ->
            val navBottom = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.displayCutout()
            ).bottom
            val barH = currentBarContentHeight(navBottom)
            v.setPadding(sideMargin, 0, sideMargin, navBottom + barH + floatingGap + dp(10))
            insets
        }

        list.post {
            if (list.height > maxH) {
                list.layoutParams = list.layoutParams.apply { height = maxH }
            }
        }
        lateinit var adapter: TabsAdapter
        adapter = TabsAdapter(
            tabs = tabs,
            current = currentIndex,
            onSelect = { idx ->
                dialog.dismiss()
                switchToTab(idx)
            },
            onClose = { idx ->
                val hadMultiple = tabs.size > 1
                closeTab(idx)
                if (hadMultiple) {
                    adapter.onRemoved(idx, currentIndex)
                    if (list.layoutParams.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                        list.layoutParams = list.layoutParams.apply {
                            height = ViewGroup.LayoutParams.WRAP_CONTENT
                        }
                        list.post {
                            if (list.height > maxH) {
                                list.layoutParams = list.layoutParams.apply { height = maxH }
                            }
                        }
                    }
                } else {
                    dialog.dismiss()
                }
            },
            onLongPress = { anchor, idx ->
                showTabRowPopup(anchor, idx, dialog)
            }
        )
        list.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean = false

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val pos = vh.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) adapter.requestClose(pos)
            }
        }).attachToRecyclerView(list)
        content.findViewById<View>(R.id.btnNewTab).apply {
            setOnClickListener {
                dialog.dismiss()
                createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
            }
            setOnLongClickListener {
                dialog.dismiss()
                createTab(UrlUtils.HOME_URL, incognito = true, switchTo = true)
                Toast.makeText(this@MainActivity, "Aba anônima aberta", Toast.LENGTH_SHORT).show()
                true
            }
        }

        dialog.setContentView(wrapper)
        dialog.show()
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.window?.decorView?.setPadding(0, 0, 0, 0)
        ViewCompat.requestApplyInsets(wrapper)
    }

    private fun showTabRowPopup(anchor: View, index: Int, parentDialog: Dialog) {
        if (index !in tabs.indices) return
        val themedCtx = ContextThemeWrapper(this, R.style.ThemeOverlay_Atlas_DarkPopupMenu)
        val popup = PopupMenu(themedCtx, anchor, Gravity.END)
        popup.menuInflater.inflate(R.menu.tab_row_popup_menu, popup.menu)
        // Force icons to render inside the dark popup (matches 00:59-01:00)
        runCatching {
            val field = PopupMenu::class.java.getDeclaredField("mPopup")
            field.isAccessible = true
            val helper = field.get(popup)
            helper?.javaClass?.getDeclaredMethod("setForceShowIcon", Boolean::class.javaPrimitiveType)
                ?.invoke(helper, true)
        }
        val iconTint = Color.parseColor("#CCFFFFFF")
        for (i in 0 until popup.menu.size()) {
            popup.menu.getItem(i).icon?.mutate()?.setTint(iconTint)
        }
        popup.setOnMenuItemClickListener { item ->
            val target = tabs.getOrNull(index) ?: return@setOnMenuItemClickListener false
            when (item.itemId) {
                R.id.action_close_all_tabs -> {
                    tabs.forEach {
                        if (!it.isPrivate && it.url != UrlUtils.HOME_URL) {
                            Store.pushClosedTab(this, it.title, it.url, it.isPrivate)
                        }
                        runCatching {
                            it.webView.stopLoading()
                            (it.webView.parent as? ViewGroup)?.removeView(it.webView)
                            it.webView.destroy()
                        }
                    }
                    tabs.clear()
                    createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
                    parentDialog.dismiss()
                    true
                }
                R.id.action_close_other_tabs -> {
                    val others = tabs.filterIndexed { i, _ -> i != index }
                    others.forEach {
                        if (!it.isPrivate && it.url != UrlUtils.HOME_URL) {
                            Store.pushClosedTab(this, it.title, it.url, it.isPrivate)
                        }
                        runCatching {
                            it.webView.stopLoading()
                            (it.webView.parent as? ViewGroup)?.removeView(it.webView)
                            it.webView.destroy()
                        }
                    }
                    tabs.clear()
                    tabs.add(target)
                    switchToTab(0)
                    parentDialog.dismiss()
                    true
                }
                R.id.action_duplicate_tab -> {
                    createTab(target.url, incognito = target.isPrivate, switchTo = true)
                    parentDialog.dismiss()
                    true
                }
                R.id.action_copy_tab_link -> {
                    copyText(target.url)
                    Toast.makeText(this, R.string.link_copied, Toast.LENGTH_SHORT).show()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showErrorPage(view: WebView, title: String, body: String, failedUrl: String) {
        val base = failedUrl.takeIf { it.startsWith("http") }
        val html = ErrorPage.render(
            this,
            title = title,
            body = body,
            failedUrl = failedUrl,
            retryLabel = getString(R.string.error_page_retry),
            backLabel = getString(R.string.error_page_back),
        )
        view.loadDataWithBaseURL(base, html, "text/html", "UTF-8", base)
    }

    private fun handleErrorPageAction(view: WebView?, tab: BrowserTab, action: String) {
        when (action) {
            ErrorPage.ACTION_RETRY -> {
                val target = tab.lastFailedUrl.takeIf { it.startsWith("http") } ?: UrlUtils.HOME_URL
                view?.loadUrl(target)
            }
            ErrorPage.ACTION_BACK -> {
                if (view?.canGoBack() == true) view.goBack() else view?.loadUrl(UrlUtils.HOME_URL)
            }
        }
    }

    private fun captureThumbnail(tab: BrowserTab) {
        if (tab.isPrivate) {
            tab.thumbnail = null
            return
        }
        val wv = tab.webView
        if (wv.width <= 0 || wv.height <= 0) return
        val scale = 0.25f
        val w = (wv.width * scale).toInt().coerceAtLeast(1)
        val h = (wv.height * scale).toInt().coerceAtLeast(1)
        runCatching {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.parseColor("#111318"))
            canvas.scale(scale, scale)
            wv.draw(canvas)
            tab.thumbnail = bmp
        }
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val closingCurrent = index == currentIndex
        if (closingCurrent && customView != null) exitVideoFullscreen()
        val removed = tabs.removeAt(index)
        if (!removed.isPrivate && removed.url.startsWith("http")) {
            Store.pushClosedTab(this, removed.title, removed.url, removed.isPrivate)
        }
        runCatching {
            removed.webView.stopLoading()
            if (removed.isPrivate) {
                removed.webView.clearCache(true)
                removed.webView.clearHistory()
                removed.webView.clearFormData()
                if (tabs.none { it.isPrivate }) {
                    CookieManager.getInstance().removeSessionCookies(null)
                    CookieManager.getInstance().flush()
                }
            }
            (removed.webView.parent as? ViewGroup)?.removeView(removed.webView)
            removed.webView.destroy()
        }
        if (tabs.isEmpty()) {
            currentIndex = -1
            createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
            return
        }
        if (closingCurrent) {
            // -1 impede que a aba que acabou de sair seja lida como atual (miniatura, cabecalho)
            currentIndex = -1
            val opener = removed.openerTabId?.let { id -> tabs.firstOrNull { it.id == id } }
            val target = opener ?: tabs.getOrNull(index) ?: tabs.last()
            switchToTab(tabs.indexOf(target).coerceAtLeast(0))
        } else if (index < currentIndex) {
            // a aba visivel continua a mesma; so a posicao dela mudou
            currentIndex -= 1
        }
        updateTabCount()
    }

    private fun showBookmarksDialog() {
        dataHubLauncher.launch(Intent(this, DataHubActivity::class.java).putExtra(DataHubActivity.EXTRA_INITIAL_TAB, DataHubActivity.TAB_BOOKMARKS))
    }

    private fun showHistoryDialog() {
        dataHubLauncher.launch(Intent(this, DataHubActivity::class.java).putExtra(DataHubActivity.EXTRA_INITIAL_TAB, DataHubActivity.TAB_HISTORY))
    }

    private fun showDownloadsDialog() {
        startActivity(Intent(this, DownloadsActivity::class.java))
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
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_shortcut_menu, null)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(dp(256), android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.42f)
        }

        view.findViewById<View>(R.id.actionOpenBackground)?.setOnClickListener {
            dialog.dismiss()
            createTab(item.url, incognito = false, switchTo = false)
            Toast.makeText(this, "Aberto em segundo plano", Toast.LENGTH_SHORT).show()
        }
        view.findViewById<View>(R.id.actionOpenNewTab)?.setOnClickListener {
            dialog.dismiss()
            createTab(item.url, incognito = false, switchTo = true)
        }
        view.findViewById<View>(R.id.actionOrganizeShortcuts)?.setOnClickListener {
            dialog.dismiss()
            showShortcutManagerDialog()
        }
        view.findViewById<View>(R.id.actionEditShortcut)?.setOnClickListener {
            dialog.dismiss()
            showEditShortcutDialog(item)
        }
        view.findViewById<View>(R.id.actionDeleteShortcut)?.setOnClickListener {
            dialog.dismiss()
            Store.removeShortcut(this, item.url)
            refreshSpeedDial()
        }
        view.findViewById<View>(R.id.actionCopyShortcutLink)?.setOnClickListener {
            dialog.dismiss()
            BrowserTools.copyUrl(this, item.url)
        }
        view.findViewById<View>(R.id.actionShareShortcut)?.setOnClickListener {
            dialog.dismiss()
            showShareLinkDialog(item.label, item.url)
        }
        view.findViewById<View>(R.id.actionCustomizeShortcutMenu)?.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, MenuCustomizerActivity::class.java))
        }
        dialog.show()
    }

    private fun showShareLinkDialog(title: String, url: String) {
        val shareDialog = Dialog(this)
        shareDialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_share_link, null)
        shareDialog.setContentView(view)
        shareDialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(260))
            setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.46f)
        }
        view.findViewById<TextView>(R.id.shareLinkItemTitle)?.text = title.ifBlank { url }
        view.findViewById<TextView>(R.id.shareLinkItemUrl)?.text = url
        view.findViewById<View>(R.id.btnShareLinkCopy)?.setOnClickListener {
            BrowserTools.copyUrl(this, url)
            shareDialog.dismiss()
        }
        view.findViewById<View>(R.id.shareLinkPreviewCard)?.setOnClickListener {
            shareDialog.dismiss()
            BrowserTools.shareUrl(this, title, url)
        }
        shareDialog.show()
    }

    private fun showEditShortcutDialog(item: ShortcutItem) {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_edit_shortcut, null)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(260))
            setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.48f)
        }

        val nameInput = view.findViewById<EditText>(R.id.editShortcutName)
        val urlInput = view.findViewById<EditText>(R.id.editShortcutUrl)
        nameInput.setText(item.label)
        urlInput.setText(item.url)
        nameInput.setSelection(nameInput.text?.length ?: 0)

        view.findViewById<View>(R.id.btnEditShortcutDelete)?.setOnClickListener {
            Store.removeShortcut(this, item.url)
            refreshSpeedDial()
            dialog.dismiss()
        }
        view.findViewById<View>(R.id.btnEditShortcutCancel)?.setOnClickListener {
            dialog.dismiss()
        }
        view.findViewById<View>(R.id.btnEditShortcutOk)?.setOnClickListener {
            val newTitle = nameInput.text?.toString()?.trim().orEmpty()
            val rawUrl = urlInput.text?.toString()?.trim().orEmpty()
            val normalizedUrl = UrlUtils.normalizeShortcutUrl(rawUrl)
            if (newTitle.isEmpty() || normalizedUrl == null) {
                Toast.makeText(this, "Informe um nome e uma URL válida", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Store.updateShortcut(this, item.url, newTitle, normalizedUrl)
            refreshSpeedDial()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showShortcutManagerDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val view = layoutInflater.inflate(R.layout.dialog_shortcut_manager, null)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(280))
            setLayout(width, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
            setDimAmount(0.50f)
        }

        val items = Store.shortcuts(this).toMutableList()
        val grid = view.findViewById<RecyclerView>(R.id.shortcutManagerGrid)
        grid.layoutManager = GridLayoutManager(this, 7)

        val radiusPct = AppSettings.shortcutRadiusPct(this)
        val transparentBg = AppSettings.shortcutTransparent(this)
        val dark = true
        val overWallpaper = true

        lateinit var mgrAdapter: RecyclerView.Adapter<*>
        mgrAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val itemView = layoutInflater.inflate(R.layout.item_shortcut_manager, parent, false)
                return object : RecyclerView.ViewHolder(itemView) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val entry = items[position]
                val icon = holder.itemView.findViewById<ImageView>(R.id.shortcutMgrIcon)
                val remove = holder.itemView.findViewById<View>(R.id.shortcutMgrRemove)
                val label = holder.itemView.findViewById<TextView>(R.id.shortcutMgrLabel)

                icon.setImageDrawable(MonogramDrawable(entry.label, entry.url, dark, overWallpaper, radiusPct, transparentBg))
                label.text = entry.label

                remove.setOnClickListener {
                    val idx = holder.bindingAdapterPosition
                    if (idx in items.indices) {
                        val removed = items.removeAt(idx)
                        Store.removeShortcut(this@MainActivity, removed.url)
                        mgrAdapter.notifyItemRemoved(idx)
                        refreshSpeedDial()
                    }
                }
            }

            override fun getItemCount(): Int = items.size
        }
        grid.adapter = mgrAdapter

        val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0
        ) {
            override fun onMove(
                rv: RecyclerView,
                vh: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from in items.indices && to in items.indices && from != to) {
                    // mover: o item vai para a nova posicao e os outros deslizam; trocar embaralhava a grade
                    items.add(to, items.removeAt(from))
                    mgrAdapter.notifyItemMoved(from, to)
                    return true
                }
                return false
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

            override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(vh, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                    vh.itemView.animate().scaleX(1.08f).scaleY(1.08f).alpha(0.92f).setDuration(120L).start()
                    vh.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                vh.itemView.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160L).start()
                // grava a ordem ao soltar, para a tela inicial refletir na hora
                Store.reorderShortcuts(this@MainActivity, items)
                refreshSpeedDial()
            }
        })
        touchHelper.attachToRecyclerView(grid)

        view.findViewById<View>(R.id.btnShortcutManagerDone)?.setOnClickListener {
            dialog.dismiss()
        }
        dialog.setOnDismissListener {
            Store.reorderShortcuts(this, items)
            refreshSpeedDial()
        }
        dialog.show()
    }

    // Live 5-Tab Appearance Editor over the real Home Page wallpaper (Via 7.6.1 Aparência)
    private fun openAppearanceEditor() {
        appearanceEditorDock.visibility = View.VISIBLE
        renderAppearanceTabs()
        renderAppearanceBody()
    }

    private fun renderAppearanceTabs() {
        val names = listOf("Logotipo", "Pesquisa", "Fundo", "Atalhos", "Avançado")
        appearanceTabsRow.removeAllViews()
        names.forEachIndexed { idx, name ->
            val tv = TextView(this).apply {
                text = name
                textSize = 12f
                setPadding(dp(12), dp(6), dp(12), dp(6))
                setTextColor(getColor(if (idx == activeAppearanceTab) R.color.accent else R.color.text_secondary))
                setBackgroundResource(if (idx == activeAppearanceTab) R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(30)
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    activeAppearanceTab = idx
                    renderAppearanceTabs()
                    renderAppearanceBody()
                }
            }
            appearanceTabsRow.addView(tv)
        }
    }

    private fun addSliderRow(label: String, max: Int, current: Int, onChange: (Int) -> Unit) {
        val tv = TextView(this).apply {
            text = "$label: $current"
            textSize = 12f
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }
        val sb = SeekBar(this).apply {
            this.max = max
            progress = current.coerceIn(0, max)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        tv.text = "$label: $p"
                        onChange(p)
                    }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        appearanceBody.addView(tv)
        appearanceBody.addView(sb)
    }

    private fun addChipButtonRow(options: List<Pair<String, () -> Unit>>) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
        }
        options.forEach { (label, action) ->
            val btn = TextView(this).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setBackgroundResource(R.drawable.bg_card_tonal)
                setTextColor(getColor(R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(6) }
                setOnClickListener { action() }
            }
            row.addView(btn)
        }
        appearanceBody.addView(row)
    }

    private fun renderAppearanceBody() {
        appearanceBody.removeAllViews()
        when (activeAppearanceTab) {
            0 -> { // Logotipo
                addChipButtonRow(listOf(
                    "Padrão" to { AppSettings.setLogoMode(this, "default"); refreshWallpaper() },
                    "Texto" to {
                        val input = EditText(this).apply { setText(AppSettings.logoCustomText(this@MainActivity)) }
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Texto do logotipo")
                            .setView(input)
                            .setPositiveButton(R.string.ok) { _, _ ->
                                AppSettings.setLogoMode(this, "text")
                                AppSettings.setLogoCustomText(this, input.text.toString().trim())
                                refreshWallpaper()
                            }
                            .show()
                    },
                    "Nenhum" to { AppSettings.setLogoMode(this, "none"); refreshWallpaper() }
                ))
            }
            1 -> { // Pesquisa / Barra
                addSliderRow("Raio do canto (dp)", 28, AppSettings.searchRadiusDp(this)) {
                    AppSettings.setSearchRadiusDp(this, it); applyToolbarPreferences()
                }
                addSliderRow("Opacidade da barra (%)", 100, AppSettings.searchOpacityPct(this)) {
                    AppSettings.setSearchOpacityPct(this, it); applyToolbarPreferences()
                }
                addSliderRow("Largura da borda (dp)", 4, AppSettings.searchBorderWidthDp(this)) {
                    AppSettings.setSearchBorderWidthDp(this, it); applyToolbarPreferences()
                }
                addSliderRow("Opacidade da borda (%)", 100, AppSettings.searchBorderOpacityPct(this)) {
                    AppSettings.setSearchBorderOpacityPct(this, it); applyToolbarPreferences()
                }
                addChipButtonRow(listOf(
                    "Estilo Pílula" to {
                        AppSettings.setHomeSearchBarStyle(this, "pill")
                        AppSettings.setSearchRadiusDp(this, 28)
                        applyToolbarPreferences()
                    },
                    "Retângulo" to {
                        AppSettings.setHomeSearchBarStyle(this, "rect")
                        AppSettings.setSearchRadiusDp(this, 0)
                        applyToolbarPreferences()
                    }
                ))
            }
            2 -> { // Fundo
                addChipButtonRow(listOf(
                    "Escolher imagem" to { appearanceWallpaperPicker.launch("image/*") },
                    "Remover" to { WallpaperManager.clear(this); refreshWallpaper() }
                ))
                addChipButtonRow(listOf(
                    "Tema Auto" to { AppSettings.setHomeBgTheme(this, "auto"); refreshWallpaper() },
                    "Claro" to { AppSettings.setHomeBgTheme(this, "light"); refreshWallpaper() },
                    "Escuro" to { AppSettings.setHomeBgTheme(this, "dark"); refreshWallpaper() }
                ))
                addSliderRow("Opacidade do fundo (%)", 80, AppSettings.homeScrimOpacityPct(this)) {
                    AppSettings.setHomeScrimOpacityPct(this, it); refreshWallpaper()
                }
            }
            3 -> { // Atalhos
                addSliderRow("Colunas (4–7)", 3, AppSettings.shortcutColumns(this) - 4) {
                    AppSettings.setShortcutColumns(this, it + 4); refreshWallpaper()
                }
                addSliderRow("Tamanho do ícone (dp)", 28, AppSettings.shortcutSizeDp(this) - 36) {
                    AppSettings.setShortcutSizeDp(this, it + 36); refreshWallpaper()
                }
                addSliderRow("Raio do ícone (%)", 100, AppSettings.shortcutRadiusPct(this)) {
                    AppSettings.setShortcutRadiusPct(this, it); refreshWallpaper()
                }
                addSliderRow(
                    "Posição vertical (+80 = padrão)",
                    260,
                    AppSettings.homeShortcutsOffsetDp(this) + 80
                ) {
                    AppSettings.setHomeShortcutsOffsetDp(this, it - 80)
                    applyHomeShortcutsOffset()
                }
                addChipButtonRow(listOf(
                    "Ícone + Texto" to { AppSettings.setShortcutTextOnly(this, false); refreshWallpaper() },
                    "Só Texto" to { AppSettings.setShortcutTextOnly(this, true); refreshWallpaper() },
                    "Transparente" to {
                        AppSettings.setShortcutTransparent(this, !AppSettings.shortcutTransparent(this))
                        refreshWallpaper()
                    }
                ))
            }
            else -> { // Avançado
                addChipButtonRow(listOf(
                    (if (AppSettings.homeSearchVisible(this)) "Ocultar busca" else "Mostrar busca") to {
                        AppSettings.setHomeSearchVisible(this, !AppSettings.homeSearchVisible(this))
                        applyToolbarPreferences()
                        renderAppearanceBody()
                    },
                    "CSS custom" to {
                        val input = EditText(this).apply {
                            setText(AppSettings.homeCustomCss(this@MainActivity))
                            hint = "CSS opcional"
                            minLines = 3
                        }
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Adicionar CSS personalizado")
                            .setView(input)
                            .setPositiveButton(R.string.ok) { _, _ ->
                                AppSettings.setHomeCustomCss(this, input.text.toString())
                                Toast.makeText(this, "CSS salvo", Toast.LENGTH_SHORT).show()
                            }
                            .show()
                    }
                ))
                addChipButtonRow(listOf(
                    "Limpar ícones" to {
                        WallpaperManager.evict()
                        refreshWallpaper()
                        Toast.makeText(this, "Cache de ícones limpo", Toast.LENGTH_SHORT).show()
                    },
                    "Redefinir visual" to {
                        AppSettings.resetAppearance(this)
                        refreshWallpaper()
                        applyToolbarPreferences()
                        Toast.makeText(this, "Aparência redefinida", Toast.LENGTH_SHORT).show()
                        renderAppearanceBody()
                    }
                ))
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private class AtlasJsBridge(private val activity: MainActivity) {
        @JavascriptInterface
        fun onCosmeticPicked(host: String, selector: String) {
            activity.runOnUiThread {
                SiteSettingsStore.addCosmeticRule(activity, host, selector)
                activity.invalidateSiteSettingsForHost(host)
                Toast.makeText(activity, "Regra salva: $selector", Toast.LENGTH_SHORT).show()
            }
        }

        @JavascriptInterface
        fun onMediaDetected(url: String, kind: String) {
            val tabId = activity.currentTab()?.id ?: return
            NetworkLogStore.recordMedia(url, tabId, kindHint = kind, source = "dom")
            activity.scheduleDetectorPillUpdate()
        }
    }

    private class AtlasPolicyBridge(private val activity: MainActivity) {
        @JavascriptInterface
        fun shouldBlockWebRtc(url: String?): Boolean {
            return runCatching {
                val target = url?.takeIf { it.isNotBlank() } ?: ""
                SiteSettingsStore.resolve(activity.applicationContext, target).webrtcDisabled
            }.getOrDefault(true)
        }
    }

    private class AtlasBlobBridge(private val activity: MainActivity) {
        @JavascriptInterface
        fun onBlobStart(suggestedFilename: String?, mimeType: String?, totalSize: Long): Long {
            return AtlasDownloader.beginBlobDownload(
                context = activity.applicationContext,
                suggestedFilename = suggestedFilename,
                mimeType = mimeType,
                totalSize = totalSize
            )
        }

        @JavascriptInterface
        fun onBlobChunk(sessionId: Long, base64Chunk: String?): Boolean {
            val chunk = base64Chunk ?: return false
            return AtlasDownloader.appendBlobChunk(activity.applicationContext, sessionId, chunk)
        }

        @JavascriptInterface
        fun onBlobEnd(sessionId: Long): Boolean {
            return AtlasDownloader.finishBlobDownload(activity.applicationContext, sessionId)
        }

        @JavascriptInterface
        fun onBlobAbort(sessionId: Long, reason: String?) {
            AtlasDownloader.abortBlobDownload(activity.applicationContext, sessionId, reason)
        }

        @JavascriptInterface
        fun onBlobData(dataUrl: String?, suggestedFilename: String?, mimeType: String?) {
            val safeData = dataUrl.orEmpty()
            if (safeData.isBlank()) {
                activity.runOnUiThread {
                    Toast.makeText(activity, "Falha ao ler arquivo blob:", Toast.LENGTH_SHORT).show()
                }
                return
            }
            activity.runOnUiThread {
                AtlasDownloader.start(
                    context = activity,
                    rawUrl = safeData,
                    suggestedFilename = suggestedFilename?.takeIf { it.isNotBlank() },
                    mimeType = mimeType?.takeIf { it.isNotBlank() }
                )
            }
        }

        @JavascriptInterface
        fun onBlobError(message: String?) {
            activity.runOnUiThread {
                val detail = message?.takeIf { it.isNotBlank() } ?: "Erro desconhecido"
                Toast.makeText(activity, "Erro no download blob: $detail", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private class SpeedDialAdapter(
        private val items: List<ShortcutItem>,
        private val dark: Boolean,
        private val overWallpaper: Boolean,
        private val sizeDp: Int,
        private val radiusPct: Int,
        private val textOnly: Boolean,
        private val transparentBg: Boolean,
        private val onClick: (ShortcutItem) -> Unit,
        private val onLongClick: (ShortcutItem) -> Unit
    ) : RecyclerView.Adapter<SpeedDialAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val badge: ImageView = v.findViewById(R.id.shortcutBadge)
            val label: TextView = v.findViewById(R.id.shortcutLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_speed_dial, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val px = (sizeDp * holder.itemView.resources.displayMetrics.density).toInt()
            val lp = holder.badge.layoutParams
            lp.width = px
            lp.height = px
            holder.badge.layoutParams = lp
            holder.badge.visibility = if (textOnly) View.GONE else View.VISIBLE


            val item = items[position]
            holder.badge.setImageDrawable(MonogramDrawable(item.label, item.url, dark, overWallpaper, radiusPct, transparentBg))
            holder.label.text = item.label
            holder.label.setTextColor(if (overWallpaper || dark) Color.WHITE else Color.parseColor("#111318"))
            holder.itemView.setOnClickListener { onClick(item) }
            holder.itemView.setOnLongClickListener { onLongClick(item); true }
        }

        override fun getItemCount(): Int = items.size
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
                    val ctx = h.itemView.context
                    h.value.visibility = View.GONE
                    when (spec.id) {
                        "text_size" -> {
                            h.icon.setImageResource(spec.iconRes)
                            h.label.text = "${AppSettings.textZoom(ctx)}%"
                        }
                        "adblock" -> {
                            val blocking = AppSettings.blockAds(ctx)
                            h.icon.setImageResource(if (blocking) R.drawable.ic_block_off else R.drawable.ic_shield)
                            h.label.setText(if (blocking) R.string.adblock_disable else R.string.adblock_enable)
                        }
                        else -> {
                            h.icon.setImageResource(spec.iconRes)
                            h.label.setText(spec.labelRes)
                        }
                    }
                    h.itemView.alpha = if (spec.webPageOnly && !isWeb) 0.35f else 1.0f
                    h.itemView.setOnClickListener { onAction(spec) }
                }
                override fun getItemCount(): Int = items.size
            }
        }

        override fun getItemCount(): Int = pages.size

        class TileVH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.menuTileIcon)
            val value: TextView = v.findViewById(R.id.menuTileValue)
            val label: TextView = v.findViewById(R.id.menuTileLabel)
        }
    }

    private fun executeBrowserAction(actionId: String) {
        val tab = currentTab()
        when (actionId) {
            ActionRegistry.NONE -> Unit
            ActionRegistry.NEW_TAB -> createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
            ActionRegistry.PREV_TAB -> if (tabs.size > 1) switchToTabAnimated((currentIndex - 1 + tabs.size) % tabs.size, 1)
            ActionRegistry.NEXT_TAB -> if (tabs.size > 1) switchToTabAnimated((currentIndex + 1) % tabs.size, -1)
            ActionRegistry.BACK -> tab?.webView?.let { if (it.canGoBack()) it.goBack() }
            ActionRegistry.FORWARD -> tab?.webView?.let { if (it.canGoForward()) it.goForward() }
            ActionRegistry.CLOSE_TAB -> closeTab(currentIndex)
            ActionRegistry.CLOSE_ALL_TABS -> {
                tabs.forEach {
                    runCatching {
                        it.webView.stopLoading()
                        (it.webView.parent as? ViewGroup)?.removeView(it.webView)
                        it.webView.destroy()
                    }
                }
                tabs.clear()
                createTab(UrlUtils.HOME_URL, incognito = false, switchTo = true)
            }
            ActionRegistry.DUPLICATE_TAB -> tab?.url?.let { createTab(it, incognito = tab.isPrivate, switchTo = true) }
            ActionRegistry.BOOKMARKS -> executeMenuAction("bookmarks")
            ActionRegistry.HISTORY -> executeMenuAction("history")
            ActionRegistry.TABS_PANEL -> showTabsSheet()
            ActionRegistry.DOWNLOADS -> executeMenuAction("downloads")
            ActionRegistry.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            ActionRegistry.FIND_IN_PAGE -> executeMenuAction("find")
            ActionRegistry.TRANSLATE -> executeMenuAction("translate")
            ActionRegistry.TTS_READ -> executeMenuAction("read_aloud")
            ActionRegistry.READER_MODE -> executeMenuAction("reader")
            ActionRegistry.FOCUS_URL -> openOmnibox()
            ActionRegistry.SAVE_PAGE -> tab?.let { saveOfflineMht(it) }
            ActionRegistry.RELOAD -> tab?.webView?.reload()
            ActionRegistry.VIEW_SOURCE -> executeMenuAction("view_source")
            ActionRegistry.ADD_BOOKMARK -> executeMenuAction("add_favorite")
            ActionRegistry.SCROLL_UP -> tab?.webView?.pageUp(false)
            ActionRegistry.SCROLL_DOWN -> tab?.webView?.pageDown(false)
            ActionRegistry.SCROLL_TOP -> tab?.webView?.pageUp(true)
            ActionRegistry.SCROLL_BOTTOM -> tab?.webView?.pageDown(true)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && ActionRegistry.isVolumeScrollEnabled(this)) {
            val wv = currentTab()?.webView
            if (wv != null && homeView.visibility != View.VISIBLE) {
                if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    wv.pageUp(false)
                    return true
                } else if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    wv.pageDown(false)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun showWebViewContextMenu(hit: WebView.HitTestResult): Boolean {
        val extra = hit.extra.orEmpty()
        val isLink = hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE ||
            hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        val isImage = hit.type == WebView.HitTestResult.IMAGE_TYPE ||
            hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

        if (!isLink && !isImage) return false

        val candidates = buildList {
            if (isLink) {
                add("open_bg")
                add("open_new_tab")
            }
            if (isImage) {
                add("view_image")
                add("save_image")
                add("download_image")
                add("copy_image")
                add("share_image")
                add("search_image")
            }
            add("image_mode")
            add("page_info")
            add("mark_ad")
            if (isLink) add("copy_link_text")
            add("select_text")
            if (isImage) add("scan_qr")
            if (isLink) add("copy_link")
            add("share")
        }

        val visible = candidates
            .filter { ContextMenuStore.isEnabled(this, it) }
            .mapNotNull { ContextMenuStore.spec(it) }

        if (visible.isEmpty()) return false

        val labels = visible.map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(extra.take(64).ifBlank { currentTab()?.title.orEmpty() })
            .setItems(labels) { _, which ->
                when (visible[which].id) {
                    "open_bg" -> if (extra.isNotBlank()) createTab(extra, incognito = false, switchTo = false)
                    "open_new_tab" -> if (extra.isNotBlank()) createTab(extra, incognito = false, switchTo = true)
                    "view_image" -> if (extra.isNotBlank()) loadInCurrentTab(extra)
                    "save_image", "download_image" -> if (extra.isNotBlank()) {
                        val tab = currentTab()
                        if (extra.lowercase(java.util.Locale.ROOT).startsWith("blob:") && tab != null) {
                            val js = AtlasDownloader.buildBlobDownloadJs(
                                blobUrl = extra,
                                suggestedFilename = "imagem_${System.currentTimeMillis()}",
                                mimeType = "image/*"
                            )
                            tab.webView.evaluateJavascript(js, null)
                        } else {
                            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(extra).lowercase()) ?: "image/*"
                            BrowserTools.enqueueMediaDownload(this, extra, mime, tab?.webView?.settings?.userAgentString, tab?.url)
                        }
                    }
                    "copy_link", "copy_image", "copy_link_text" -> if (extra.isNotBlank()) copyText(extra)
                    "share_image", "share" -> BrowserTools.shareUrl(this, currentTab()?.title, extra.ifBlank { currentTab()?.url })
                    "search_image" -> if (extra.isNotBlank()) createTab("https://lens.google.com/uploadbyurl?url=${Uri.encode(extra)}", incognito = false, switchTo = true)
                    "image_mode" -> executeMenuAction("show_images")
                    "page_info" -> currentTab()?.url?.let { showSiteSettingsDialog(it) }
                    "mark_ad" -> executeMenuAction("mark_ad")
                    "select_text" -> {
                        currentTab()?.webView?.evaluateJavascript(PrivacyScripts.FREE_SELECT_JS, null)
                        Toast.makeText(this, "Seleção livre ativada na página", Toast.LENGTH_SHORT).show()
                    }
                    "scan_qr" -> executeMenuAction("qr")
                }
            }
            .show()
        return true
    }

    private class TabsAdapter(
        private val tabs: List<BrowserTab>,
        private var current: Int,
        private val onSelect: (Int) -> Unit,
        private val onClose: (Int) -> Unit,
        private val onLongPress: (View, Int) -> Unit
    ) : RecyclerView.Adapter<TabsAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.tabItemIcon)
            val title: TextView = v.findViewById(R.id.tabItemTitle)
            val close: ImageButton = v.findViewById(R.id.btnCloseTab)
            val thumb: ImageView = v.findViewById(R.id.tabItemThumb)
        }

        fun updateCurrent(newCurrent: Int) {
            current = newCurrent
            notifyDataSetChanged()
        }

        fun onRemoved(position: Int, newCurrent: Int) {
            current = newCurrent
            notifyItemRemoved(position)
            notifyItemRangeChanged(0, tabs.size)
        }

        fun requestClose(position: Int) = onClose(position)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_tab, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val t = tabs[position]
            val ctx = holder.itemView.context
            val isActive = position == current
            holder.icon.setImageResource(if (t.isPrivate) R.drawable.ic_incognito else R.drawable.ic_globe)
            val preview = t.thumbnail
            if (preview != null && !t.isPrivate) {
                if (holder.thumb.tag !== preview) {
                    holder.thumb.tag = preview
                    holder.thumb.setImageBitmap(preview)
                    holder.thumb.alpha = 0f
                    holder.thumb.animate().alpha(1f).setDuration(200L).start()
                } else {
                    holder.thumb.setImageBitmap(preview)
                }
                holder.thumb.visibility = View.VISIBLE
                holder.icon.visibility = View.GONE
            } else {
                holder.thumb.setImageDrawable(null)
                holder.thumb.visibility = View.GONE
                holder.icon.visibility = View.VISIBLE
            }
            val displayTitle = when {
                t.url == UrlUtils.HOME_URL -> ctx.getString(R.string.home_page)
                t.title.isNotBlank() -> t.title
                else -> UrlUtils.extractHost(t.url) ?: t.url
            }
            holder.title.text = displayTitle
            val activeColor = ctx.getColor(if (t.isPrivate) R.color.private_accent else R.color.accent)
            val normalColor = Color.parseColor("#E6FFFFFF")
            holder.title.setTextColor(if (isActive) activeColor else normalColor)
            holder.icon.setColorFilter(if (isActive) activeColor else Color.parseColor("#B3FFFFFF"))
            holder.close.setColorFilter(Color.parseColor("#B3FFFFFF"))
            holder.itemView.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onSelect(pos)
            }
            holder.itemView.setOnLongClickListener { view ->
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onLongPress(view, pos)
                    true
                } else {
                    false
                }
            }
            holder.close.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onClose(pos)
            }
        }

        override fun getItemCount(): Int = tabs.size
    }
}
