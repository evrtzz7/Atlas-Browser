package com.project.atlas

import android.app.Dialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.core.AtlasDownloader
import com.project.atlas.data.DownloadRecord
import com.project.atlas.data.DownloadStatus
import com.project.atlas.data.DownloadStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Gerenciador de Downloads completo (estilo Via Browser — 00:24 a 00:39).
 * - Cabeçalho ← Downloads
 * - Barra de busca em pílula escura ("Pesquisar")
 * - Chips horizontais: Tudo | Documento | Arquivo | APK | Imagens | Vídeo | Áudio | Outros
 * - Lista agrupada por data com ícone por tipo, nome, tamanho formatado (MB/KB/B)
 * - PopupMenu por item: Abrir com, Renomear, Baixar novamente, Copiar link do download, Compartilhar, Excluir
 * - Rodapé fixo: Novo | Editar (no modo edição: Selecionar tudo/Cancelar tudo | Excluir (N) | Feito)
 * - Diálogo de exclusão com checkbox "Incluindo o arquivo baixado"
 * - Estado vazio minimalista: ¯\_(ツ)_/¯
 */
class DownloadsActivity : AppCompatActivity() {

    enum class FilterCategory(val label: String) {
        ALL("Tudo"),
        DOCUMENT("Documento"),
        ARCHIVE("Arquivo"),
        APK("APK"),
        IMAGES("Imagens"),
        VIDEO("Vídeo"),
        AUDIO("Áudio"),
        OTHER("Outros")
    }

    private sealed class ListEntry {
        data class Header(val title: String) : ListEntry()
        data class Item(val record: DownloadRecord) : ListEntry()
    }

    private lateinit var searchInput: EditText
    private lateinit var btnClearSearch: ImageButton
    private lateinit var filterChipsContainer: LinearLayout
    private lateinit var recycler: RecyclerView
    private lateinit var emptyState: TextView

    private lateinit var bottomBarNormal: LinearLayout
    private lateinit var btnNewDownload: TextView
    private lateinit var btnEditDownloads: TextView

    private lateinit var bottomBarEdit: LinearLayout
    private lateinit var btnSelectAll: TextView
    private lateinit var btnBatchDelete: TextView
    private lateinit var btnDoneEdit: TextView

    private val chipViews = mutableMapOf<FilterCategory, TextView>()
    private var activeFilter: FilterCategory = FilterCategory.ALL
    private var searchQuery: String = ""

    private var allRecords: List<DownloadRecord> = emptyList()
    private var visibleRecords: List<DownloadRecord> = emptyList()
    private var entries: List<ListEntry> = emptyList()

    private var isEditMode: Boolean = false
    private val selectedKeys = mutableSetOf<String>()

    private lateinit var adapter: DownloadsAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_downloads)

        val root = findViewById<View>(R.id.downloadsRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        findViewById<ImageButton>(R.id.btnBackDownloads).setOnClickListener {
            if (isEditMode) setEditMode(false) else finish()
        }

        searchInput = findViewById(R.id.downloadsSearchInput)
        btnClearSearch = findViewById(R.id.btnClearSearch)
        filterChipsContainer = findViewById(R.id.filterChipsContainer)
        recycler = findViewById(R.id.downloadsRecycler)
        emptyState = findViewById(R.id.downloadsEmptyState)

        bottomBarNormal = findViewById(R.id.downloadsBottomBarNormal)
        btnNewDownload = findViewById(R.id.btnNewDownload)
        btnEditDownloads = findViewById(R.id.btnEditDownloads)

        bottomBarEdit = findViewById(R.id.downloadsBottomBarEdit)
        btnSelectAll = findViewById(R.id.btnSelectAllDownloads)
        btnBatchDelete = findViewById(R.id.btnBatchDeleteDownloads)
        btnDoneEdit = findViewById(R.id.btnDoneEditDownloads)

        buildFilterChips()
        setupSearch()
        setupRecycler()
        setupBottomBars()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isEditMode) {
                    setEditMode(false)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        reloadData()
    }

    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = object : Runnable {
        override fun run() {
            reloadData()
            if (allRecords.any { it.status == DownloadStatus.PENDING || it.status == DownloadStatus.RUNNING }) {
                refreshHandler.postDelayed(this, 700L)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHandler.removeCallbacks(refreshRunnable)
        refreshHandler.post(refreshRunnable)
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(refreshRunnable)
        super.onPause()
    }

    private fun recordKey(r: DownloadRecord): String = "${r.id}_${r.timestamp}_${r.url}"

    private fun buildFilterChips() {
        filterChipsContainer.removeAllViews()
        chipViews.clear()
        val padH = dp(12)
        val padV = dp(4)
        val chipGap = dp(6)
        val chipHeight = dp(28)
        for ((index, cat) in FilterCategory.entries.withIndex()) {
            val tv = TextView(this).apply {
                text = cat.label
                textSize = 12.5f
                includeFontPadding = false
                gravity = android.view.Gravity.CENTER
                minHeight = chipHeight
                setPadding(padH, padV, padH, padV)
                setOnClickListener {
                    activeFilter = cat
                    updateChipStyles()
                    applyFilterAndGroup()
                }
            }
            chipViews[cat] = tv
            filterChipsContainer.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    chipHeight
                ).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    if (index < FilterCategory.entries.lastIndex) {
                        marginEnd = chipGap
                    }
                }
            )
        }
        updateChipStyles()
    }

    private fun updateChipStyles() {
        val activeColor = ContextCompat.getColor(this, R.color.text_primary)
        val inactiveColor = ContextCompat.getColor(this, R.color.text_secondary)
        val defaultBg = resolveSelectableBg()
        for ((cat, tv) in chipViews) {
            val isActive = cat == activeFilter
            tv.setTextColor(if (isActive) activeColor else inactiveColor)
            tv.alpha = if (isActive) 1f else 0.78f
            if (isActive) {
                tv.setBackgroundResource(R.drawable.bg_filter_chip_active)
            } else {
                tv.setBackgroundResource(defaultBg)
            }
        }
    }

    private fun setupSearch() {
        btnClearSearch.setOnClickListener {
            searchInput.setText("")
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString()?.trim().orEmpty()
                btnClearSearch.visibility = if (searchQuery.isNotEmpty()) View.VISIBLE else View.GONE
                applyFilterAndGroup()
            }
        })
    }

    private fun setupRecycler() {
        recycler.layoutManager = LinearLayoutManager(this)
        adapter = DownloadsAdapter(
            onItemClick = { record, anchor ->
                if (isEditMode) {
                    toggleSelection(record)
                } else if (record.status == DownloadStatus.COMPLETED) {
                    openDownload(record)
                } else {
                    showItemMenu(record, anchor)
                }
            },
            onItemLongClick = { record, anchor ->
                if (isEditMode) {
                    toggleSelection(record)
                } else {
                    showItemMenu(record, anchor)
                }
            },
            onIconClick = { record, anchor ->
                if (isEditMode) {
                    toggleSelection(record)
                } else {
                    showItemMenu(record, anchor)
                }
            },
            onActionClick = { record ->
                openDownload(record)
            }
        )
        recycler.adapter = adapter
    }

    private fun setupBottomBars() {
        btnNewDownload.setOnClickListener { showNewDownloadDialog() }
        btnEditDownloads.setOnClickListener {
            if (visibleRecords.isEmpty()) {
                Toast.makeText(this, "Nenhum download para editar", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            setEditMode(true)
        }

        btnDoneEdit.setOnClickListener { setEditMode(false) }

        btnSelectAll.setOnClickListener {
            val allVisibleKeys = visibleRecords.map { recordKey(it) }
            val allSelected = allVisibleKeys.isNotEmpty() && allVisibleKeys.all { it in selectedKeys }
            if (allSelected) {
                selectedKeys.removeAll(allVisibleKeys.toSet())
            } else {
                selectedKeys.addAll(allVisibleKeys)
            }
            updateEditBarState()
            adapter.notifyDataSetChanged()
        }

        btnBatchDelete.setOnClickListener {
            val targets = visibleRecords.filter { recordKey(it) in selectedKeys }
            if (targets.isEmpty()) return@setOnClickListener
            showDeleteConfirmDialog(targets)
        }
    }

    private fun setEditMode(enabled: Boolean) {
        isEditMode = enabled
        if (!enabled) {
            selectedKeys.clear()
        }
        bottomBarNormal.visibility = if (enabled) View.GONE else View.VISIBLE
        bottomBarEdit.visibility = if (enabled) View.VISIBLE else View.GONE
        updateEditBarState()
        adapter.notifyDataSetChanged()
    }

    private fun toggleSelection(record: DownloadRecord) {
        val key = recordKey(record)
        if (!selectedKeys.add(key)) {
            selectedKeys.remove(key)
        }
        updateEditBarState()
        adapter.notifyDataSetChanged()
    }

    private fun updateEditBarState() {
        val count = visibleRecords.count { recordKey(it) in selectedKeys }
        val allSelected = visibleRecords.isNotEmpty() && count == visibleRecords.size
        btnSelectAll.text = if (allSelected) "Cancelar tudo" else getString(R.string.select_all)
        btnBatchDelete.text = if (count > 0) "${getString(R.string.delete)} ($count)" else getString(R.string.delete)
        btnBatchDelete.isEnabled = count > 0
        btnBatchDelete.setTextColor(
            ContextCompat.getColor(
                this,
                if (count > 0) R.color.danger else R.color.text_muted
            )
        )
    }

    private fun reloadData() {
        allRecords = DownloadStore.list(this).sortedByDescending { it.timestamp }
        val validKeys = allRecords.map { recordKey(it) }.toSet()
        selectedKeys.retainAll(validKeys)
        applyFilterAndGroup()
    }

    private fun applyFilterAndGroup() {
        val q = searchQuery.lowercase(Locale.getDefault())
        visibleRecords = allRecords.filter { rec ->
            val matchesCat = activeFilter == FilterCategory.ALL || classify(rec) == activeFilter
            val matchesQuery = q.isEmpty() ||
                rec.filename.lowercase(Locale.getDefault()).contains(q) ||
                rec.url.lowercase(Locale.getDefault()).contains(q)
            matchesCat && matchesQuery
        }

        val grouped = LinkedHashMap<String, MutableList<DownloadRecord>>()
        for (rec in visibleRecords) {
            val label = formatGroupDate(rec.timestamp)
            grouped.getOrPut(label) { mutableListOf() }.add(rec)
        }

        val built = mutableListOf<ListEntry>()
        for ((header, items) in grouped) {
            built.add(ListEntry.Header(header))
            for (r in items) built.add(ListEntry.Item(r))
        }
        entries = built

        emptyState.visibility = if (visibleRecords.isEmpty()) View.VISIBLE else View.GONE
        recycler.visibility = if (visibleRecords.isEmpty()) View.GONE else View.VISIBLE

        if (isEditMode) {
            if (visibleRecords.isEmpty()) {
                setEditMode(false)
            } else {
                updateEditBarState()
            }
        }
        adapter.notifyDataSetChanged()
    }

    private fun classify(record: DownloadRecord): FilterCategory {
        val ext = record.filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = record.mimeType.lowercase(Locale.ROOT)
        return when {
            ext == "apk" || ext == "xapk" || ext == "apkm" || mime == "application/vnd.android.package-archive" -> FilterCategory.APK
            mime.startsWith("image/") || ext in IMAGE_EXTS -> FilterCategory.IMAGES
            mime.startsWith("video/") || ext in VIDEO_EXTS -> FilterCategory.VIDEO
            mime.startsWith("audio/") || ext in AUDIO_EXTS -> FilterCategory.AUDIO
            ext in ARCHIVE_EXTS || mime.contains("zip") || mime.contains("rar") ||
                mime.contains("7z") || mime.contains("tar") || mime.contains("gzip") -> FilterCategory.ARCHIVE
            ext in DOC_EXTS || mime.startsWith("text/") || mime.contains("pdf") ||
                mime.contains("document") || mime.contains("word") || mime.contains("sheet") ||
                mime.contains("excel") || mime.contains("presentation") || mime.contains("powerpoint") -> FilterCategory.DOCUMENT
            else -> FilterCategory.OTHER
        }
    }

    private fun iconFor(record: DownloadRecord): Int = when (classify(record)) {
        FilterCategory.APK -> R.drawable.ic_layers
        FilterCategory.ARCHIVE -> R.drawable.ic_storage
        FilterCategory.DOCUMENT -> R.drawable.ic_reader
        FilterCategory.IMAGES -> R.drawable.ic_image
        FilterCategory.VIDEO -> R.drawable.ic_fullscreen
        FilterCategory.AUDIO -> R.drawable.ic_volume
        else -> R.drawable.ic_download
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 0L) return "Desconhecido"
        val safe = bytes
        return when {
            safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", safe / (1024.0 * 1024.0 * 1024.0))
            safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
            safe >= 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.1f B", safe.toDouble())
        }
    }

    private fun formatMeta(record: DownloadRecord): String {
        val sizeStr = formatSize(record.sizeBytes)
        return when (record.status) {
            DownloadStatus.PENDING -> if (record.downloadedBytes > 0L) "${formatSize(record.downloadedBytes)} · Pendente" else "Pendente"
            DownloadStatus.RUNNING -> {
                if (record.sizeBytes > 0L) {
                    val pct = ((record.downloadedBytes * 100L) / record.sizeBytes).coerceIn(0L, 100L)
                    "${formatSize(record.downloadedBytes)} / $sizeStr · $pct%"
                } else if (record.downloadedBytes > 0L) {
                    "${formatSize(record.downloadedBytes)} · Baixando…"
                } else {
                    "Baixando…"
                }
            }
            DownloadStatus.PAUSED -> "$sizeStr · Pausado"
            DownloadStatus.FAILED -> "Falhou"
            DownloadStatus.CANCELLED -> "Cancelado"
            DownloadStatus.COMPLETED -> sizeStr
        }
    }

    private fun formatGroupDate(ts: Long): String {
        if (ts <= 0L) return "Anteriores"
        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        val sameYear = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
        val dayDiff = now.get(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "Hoje"
            sameYear && dayDiff == 1 -> "Ontem"
            sameYear -> SimpleDateFormat("dd MMM", Locale("pt", "BR")).format(Date(ts))
            else -> SimpleDateFormat("dd MMM yyyy", Locale("pt", "BR")).format(Date(ts))
        }
    }

    private fun showItemMenu(record: DownloadRecord, anchor: View) {
        val themedCtx = ContextThemeWrapper(this, R.style.ThemeOverlay_Atlas_DarkPopupMenu)
        val popup = PopupMenu(themedCtx, anchor)
        val resolvedUri = DownloadStore.resolveUri(this, record)
        val isPdfFile = resolvedUri != null && isPdf(record, resolvedUri)
        if (record.status == DownloadStatus.RUNNING) {
            popup.menu.add(0, MENU_PAUSE, 0, "Pausar").setIcon(R.drawable.ic_lock)
            popup.menu.add(0, MENU_CANCEL, 1, "Cancelar").setIcon(R.drawable.ic_close)
        } else if (record.status == DownloadStatus.PAUSED || record.status == DownloadStatus.FAILED) {
            popup.menu.add(0, MENU_RESUME, 0, "Retomar").setIcon(R.drawable.ic_refresh)
            popup.menu.add(0, MENU_CANCEL, 1, "Cancelar").setIcon(R.drawable.ic_close)
        }
        if (isPdfFile) {
            popup.menu.add(0, MENU_OPEN, 2, "Abrir no Leitor PDF").setIcon(R.drawable.ic_reader)
            popup.menu.add(0, MENU_OPEN_EXTERNAL, 3, "Abrir em app externo").setIcon(R.drawable.ic_open_external)
        } else {
            popup.menu.add(0, MENU_OPEN, 2, "Abrir com").setIcon(R.drawable.ic_open_external)
        }
        popup.menu.add(0, MENU_RENAME, 4, "Renomear").setIcon(R.drawable.ic_edit)
        popup.menu.add(0, MENU_REDOWNLOAD, 5, "Baixar novamente").setIcon(R.drawable.ic_refresh)
        popup.menu.add(0, MENU_COPY_LINK, 6, "Copiar link do download").setIcon(R.drawable.ic_info)
        popup.menu.add(0, MENU_SHARE, 7, "Compartilhar").setIcon(R.drawable.ic_share)
        popup.menu.add(0, MENU_DELETE, 8, "Excluir").setIcon(R.drawable.ic_delete)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true)
        } else {
            runCatching {
                val f = popup.javaClass.getDeclaredField("mPopup")
                f.isAccessible = true
                val helper = f.get(popup)
                helper.javaClass.getDeclaredMethod("setForceShowIcon", Boolean::class.javaPrimitiveType)
                    .invoke(helper, true)
            }
        }

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_PAUSE -> {
                    AtlasDownloader.pause(this, record.id)
                    reloadData()
                    true
                }
                MENU_RESUME -> {
                    AtlasDownloader.resume(this, record.id)
                    reloadData()
                    refreshHandler.removeCallbacks(refreshRunnable)
                    refreshHandler.postDelayed(refreshRunnable, 400L)
                    true
                }
                MENU_CANCEL -> {
                    AtlasDownloader.cancel(this, record.id)
                    reloadData()
                    true
                }
                MENU_OPEN -> {
                    openDownload(record)
                    true
                }
                MENU_OPEN_EXTERNAL -> {
                    openDownloadExternal(record)
                    true
                }
                MENU_RENAME -> {
                    showRenameDialog(record)
                    true
                }
                MENU_REDOWNLOAD -> {
                    enqueueDownload(record.url, record.filename, record.mimeType)
                    true
                }
                MENU_COPY_LINK -> {
                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Download URL", record.url))
                    Toast.makeText(this, "Link copiado", Toast.LENGTH_SHORT).show()
                    true
                }
                MENU_SHARE -> {
                    shareDownload(record)
                    true
                }
                MENU_DELETE -> {
                    showDeleteConfirmDialog(listOf(record))
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun isPdf(record: DownloadRecord, uri: Uri): Boolean {
        val ext = record.filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = record.mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (ext == "pdf" || mime == "application/pdf") return true
        val resolved = runCatching { contentResolver.getType(uri) }.getOrNull()
        return resolved.equals("application/pdf", ignoreCase = true)
    }

    private fun openDownload(record: DownloadRecord) {
        val uri = DownloadStore.resolveUri(this, record)?.let { toShareableUri(it) }
        if (uri == null) {
            Toast.makeText(this, "Arquivo indisponível para abrir", Toast.LENGTH_SHORT).show()
            return
        }
        if (isPdf(record, uri)) {
            val openedLocal = runCatching {
                val pdfIntent = Intent(this, PdfViewerActivity::class.java).apply {
                    setDataAndType(uri, "application/pdf")
                    putExtra(PdfViewerActivity.EXTRA_URI, uri.toString())
                    putExtra(PdfViewerActivity.EXTRA_TITLE, record.filename)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(pdfIntent)
            }.isSuccess
            if (openedLocal) return
        }
        openDownloadExternal(record, uri)
    }

    private fun openDownloadExternal(record: DownloadRecord, resolved: Uri? = null) {
        val uri = resolved ?: DownloadStore.resolveUri(this, record)?.let { toShareableUri(it) }
        if (uri == null) {
            Toast.makeText(this, "Arquivo indisponível para abrir", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = resolveOpenMimeType(record, uri)
        if (mime == "application/vnd.android.package-archive" &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(
                this,
                "Permita instalar apps desconhecidos para o Atlas e tente novamente",
                Toast.LENGTH_LONG
            ).show()
            runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent.createChooser(intent, "Abrir com"))
            } catch (_: Exception) {
                Toast.makeText(this, "Nenhum app encontrado para abrir este arquivo", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Arquivo indisponível para abrir", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resolveOpenMimeType(record: DownloadRecord, uri: Uri): String {
        val ext = record.filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "zip" -> "application/zip"
            else -> record.mimeType
                .substringBefore(';')
                .trim()
                .takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: ext.takeIf { it.isNotBlank() }?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }
                ?: runCatching { contentResolver.getType(uri) }.getOrNull()
                ?: "*/*"
        }
    }

    private fun toShareableUri(uri: Uri): Uri? {
        if (uri.scheme != "file") return uri
        val path = uri.path ?: return null
        val file = File(path)
        if (!file.exists()) return null
        return runCatching {
            FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        }.getOrNull()
    }

    private fun shareDownload(record: DownloadRecord) {
        val fileUri = DownloadStore.resolveUri(this, record)?.let { toShareableUri(it) }
        val intent = if (fileUri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = record.mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, fileUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, record.url)
            }
        }
        runCatching {
            startActivity(Intent.createChooser(intent, "Compartilhar"))
        }.onFailure {
            Toast.makeText(this, "Não foi possível compartilhar", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showNewDownloadDialog() {
        val dialog = createViaDialog(R.layout.dialog_download_input)
        val title = dialog.findViewById<TextView>(R.id.downloadInputTitle)
        val input = dialog.findViewById<EditText>(R.id.downloadInputField)
        val btnCancel = dialog.findViewById<TextView>(R.id.btnDownloadInputCancel)
        val btnOk = dialog.findViewById<TextView>(R.id.btnDownloadInputOk)

        title.text = "Novo download"
        input.hint = "https://exemplo.com/arquivo.zip"
        input.inputType = android.text.InputType.TYPE_TEXT_VARIATION_URI
        btnOk.text = "Baixar"

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnOk.setOnClickListener {
            val raw = input.text?.toString()?.trim().orEmpty()
            if (raw.isBlank()) {
                Toast.makeText(this, "Cole um link válido", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
            val guessedName = URLUtil.guessFileName(url, null, null).ifBlank { "download" }
            val ext = MimeTypeMap.getFileExtensionFromUrl(url)
            val mime = if (!ext.isNullOrBlank()) {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.lowercase(Locale.ROOT))
                    ?: "application/octet-stream"
            } else {
                "application/octet-stream"
            }
            enqueueDownload(url, guessedName, mime)
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun enqueueDownload(url: String, filename: String, mimeType: String) {
        val started = AtlasDownloader.start(
            context = this,
            rawUrl = url,
            suggestedFilename = filename,
            mimeType = mimeType
        )
        if (started) {
            reloadData()
            refreshHandler.removeCallbacks(refreshRunnable)
            refreshHandler.postDelayed(refreshRunnable, 400L)
        }
    }

    private fun showRenameDialog(record: DownloadRecord) {
        val dialog = createViaDialog(R.layout.dialog_download_input)
        val title = dialog.findViewById<TextView>(R.id.downloadInputTitle)
        val input = dialog.findViewById<EditText>(R.id.downloadInputField)
        val btnCancel = dialog.findViewById<TextView>(R.id.btnDownloadInputCancel)
        val btnOk = dialog.findViewById<TextView>(R.id.btnDownloadInputOk)

        title.text = "Renomear"
        input.setText(record.filename)
        input.setSelection(record.filename.length)

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnOk.setOnClickListener {
            val newName = input.text?.toString()?.trim().orEmpty()
            if (newName.isBlank()) {
                Toast.makeText(this, "Nome inválido", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val updated = record.copy(filename = newName)
            if (record.id > 0L) {
                DownloadStore.record(this, updated)
            } else {
                removeRecordEntryOnly(record)
                DownloadStore.record(this, updated)
            }
            runCatching {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val src = File(dir, record.filename)
                val dst = File(dir, newName)
                if (src.exists() && !dst.exists()) src.renameTo(dst)
            }
            reloadData()
            Toast.makeText(this, "Renomeado", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showDeleteConfirmDialog(targets: List<DownloadRecord>) {
        val dialog = createViaDialog(R.layout.dialog_download_delete)
        val message = dialog.findViewById<TextView>(R.id.downloadDeleteMessage)
        val deleteFileCheck = dialog.findViewById<CheckBox>(R.id.downloadDeleteIncludeFile)
        val btnCancel = dialog.findViewById<TextView>(R.id.btnDownloadDeleteCancel)
        val btnConfirm = dialog.findViewById<TextView>(R.id.btnDownloadDeleteConfirm)

        message.text = if (targets.size == 1) {
            "Excluir este download?\n${targets.first().filename}"
        } else {
            "Excluir ${targets.size} downloads selecionados?"
        }
        deleteFileCheck.isChecked = false

        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            val includeFile = deleteFileCheck.isChecked
            for (rec in targets) {
                if (includeFile) {
                    DownloadStore.delete(this, rec, deleteFile = true)
                    runCatching {
                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        val f = File(dir, rec.filename)
                        if (f.exists()) f.delete()
                    }
                } else {
                    DownloadStore.delete(this, rec, deleteFile = false)
                }
            }
            setEditMode(false)
            reloadData()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun createViaDialog(layoutRes: Int): Dialog {
        return Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(layoutInflater.inflate(layoutRes, null))
            window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                val width = (resources.displayMetrics.widthPixels - dp(48)).coerceAtLeast(dp(260))
                setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
                setDimAmount(0.48f)
            }
        }
    }

    /**
     * Remove apenas o registro da lista salva em SharedPreferences ("atlas_downloads" / "records"),
     * sem chamar DownloadManager.remove(id), preservando o arquivo físico no aparelho.
     * Compatível com o DownloadStore.kt existente sem precisar alterá-lo.
     * (Ver eng1_report.md para o patch opcional em DownloadStore.kt com cache sync.)
     */
    private fun removeRecordEntryOnly(record: DownloadRecord) {
        val prefs = applicationContext.getSharedPreferences("atlas_downloads", Context.MODE_PRIVATE)
        val raw = prefs.getString("records", "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            val ts = o.optLong("timestamp", 0L)
            if (id == record.id && ts == record.timestamp) continue
            kept.put(o)
        }
        prefs.edit().putString("records", kept.toString()).apply()
        // Força recarga do cache em memória do DownloadStore? Vide nota em eng1_report.md.
        runCatching {
            DownloadStore.invalidateCache()
        }
    }

    private fun resolveSelectableBg(): Int {
        val out = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
        return out.resourceId
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class DownloadsAdapter(
        private val onItemClick: (DownloadRecord, View) -> Unit,
        private val onItemLongClick: (DownloadRecord, View) -> Unit,
        private val onIconClick: (DownloadRecord, View) -> Unit,
        private val onActionClick: (DownloadRecord) -> Unit
    ) : RecyclerView.Adapter<DownloadsAdapter.VH>() {

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val header: TextView = v.findViewById(R.id.downloadGroupHeader)
            val row: LinearLayout = v.findViewById(R.id.downloadRowContainer)
            val icon: ImageView = v.findViewById(R.id.downloadIcon)
            val filename: TextView = v.findViewById(R.id.downloadFilename)
            val meta: TextView = v.findViewById(R.id.downloadMeta)
            val actionBtn: TextView = v.findViewById(R.id.btnDownloadRowAction)
            val selectCircle: View = v.findViewById(R.id.downloadSelectCircle)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_download_row, parent, false)
            return VH(view)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            when (val entry = entries[position]) {
                is ListEntry.Header -> {
                    holder.header.visibility = View.VISIBLE
                    holder.header.text = entry.title
                    holder.row.visibility = View.GONE
                }
                is ListEntry.Item -> {
                    val rec = entry.record
                    holder.header.visibility = View.GONE
                    holder.row.visibility = View.VISIBLE

                    holder.icon.setImageResource(iconFor(rec))
                    holder.filename.text = rec.filename
                    holder.meta.text = formatMeta(rec)

                    if (isEditMode) {
                        holder.selectCircle.visibility = View.VISIBLE
                        holder.selectCircle.isSelected = recordKey(rec) in selectedKeys
                        holder.actionBtn.visibility = View.GONE
                    } else {
                        holder.selectCircle.visibility = View.GONE
                        if (rec.status == DownloadStatus.COMPLETED) {
                            val isApk = AtlasDownloader.isInstallablePackage(rec.filename, rec.mimeType)
                            holder.actionBtn.text = if (isApk) "Instalar" else "Abrir"
                            holder.actionBtn.visibility = View.VISIBLE
                            holder.actionBtn.setOnClickListener { onActionClick(rec) }
                        } else {
                            holder.actionBtn.visibility = View.GONE
                        }
                    }

                    holder.icon.setOnClickListener { onIconClick(rec, holder.icon) }
                    holder.row.setOnClickListener { onItemClick(rec, holder.row) }
                    holder.row.setOnLongClickListener {
                        onItemLongClick(rec, holder.row)
                        true
                    }
                }
            }
        }

        override fun getItemCount(): Int = entries.size
    }

    companion object {
        private const val MENU_OPEN = 1
        private const val MENU_RENAME = 2
        private const val MENU_REDOWNLOAD = 3
        private const val MENU_COPY_LINK = 4
        private const val MENU_SHARE = 5
        private const val MENU_DELETE = 6
        private const val MENU_OPEN_EXTERNAL = 7
        private const val MENU_PAUSE = 8
        private const val MENU_RESUME = 9
        private const val MENU_CANCEL = 10

        private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic")
        private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "mov", "avi", "flv", "3gp")
        private val AUDIO_EXTS = setOf("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus")
        private val ARCHIVE_EXTS = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")
        private val DOC_EXTS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "json", "xml", "html")
    }
}
