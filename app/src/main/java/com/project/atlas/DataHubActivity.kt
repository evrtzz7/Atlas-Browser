package com.project.atlas

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.project.atlas.core.UrlUtils
import com.project.atlas.data.Store
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class DataHubActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_TAB = "initial_tab"
        const val EXTRA_OPEN_URL = "open_url"
        const val EXTRA_OPEN_IN_NEW_TAB = "open_in_new_tab"
        const val TAB_BOOKMARKS = 0
        const val TAB_HISTORY = 1
        const val TAB_SAVED = 2
        private const val MENU_OPEN_NEW_TAB = 1
        private const val MENU_COPY_LINK = 2
        private const val MENU_DELETE_ITEM = 3
        private const val HISTORY_PAGE_SIZE = 150
    }

    sealed class ListRow {
        data class Header(val title: String) : ListRow()
        data class Item(val entry: HubEntry) : ListRow()
        data class LoadMore(val remaining: Int) : ListRow()
    }

    data class HubEntry(
        val id: String,
        val title: String,
        val subtitle: String,
        val openTarget: String,
        val folder: String = "",
        val timeMs: Long = 0L
    )

    private lateinit var tabBookmarks: TextView
    private lateinit var tabHistory: TextView
    private lateinit var tabSavedPages: TextView
    private lateinit var btnHubEdit: TextView
    private lateinit var btnHubAdd: TextView
    private lateinit var hubList: RecyclerView
    private lateinit var hubEmptyState: LinearLayout
    private lateinit var hubEmptyIcon: ImageView
    private lateinit var hubEmptyLabel: TextView
    private lateinit var hubBottomBarNormal: LinearLayout
    private lateinit var btnHistoryClearAll: TextView
    private lateinit var btnHistoryEdit: TextView
    private lateinit var hubEditBar: LinearLayout
    private lateinit var btnHubClearSearch: ImageButton

    private var activeTab = TAB_BOOKMARKS
    private var editMode = false
    private var query = ""
    private var historyDisplayLimit = HISTORY_PAGE_SIZE
    private var currentEntries: List<HubEntry> = emptyList()
    private val selectedIds = LinkedHashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_data_hub)

        val root = findViewById<View>(R.id.dataHubRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        tabBookmarks = findViewById(R.id.tabBookmarks)
        tabHistory = findViewById(R.id.tabHistory)
        tabSavedPages = findViewById(R.id.tabSavedPages)
        btnHubEdit = findViewById(R.id.btnHubEdit)
        btnHubAdd = findViewById(R.id.btnHubAdd)
        hubList = findViewById(R.id.hubList)
        hubEmptyState = findViewById(R.id.hubEmptyState)
        hubEmptyIcon = findViewById(R.id.hubEmptyIcon)
        hubEmptyLabel = findViewById(R.id.hubEmptyLabel)
        hubBottomBarNormal = findViewById(R.id.hubBottomBarNormal)
        btnHistoryClearAll = findViewById(R.id.btnHistoryClearAll)
        btnHistoryEdit = findViewById(R.id.btnHistoryEdit)
        hubEditBar = findViewById(R.id.hubEditBar)
        btnHubClearSearch = findViewById(R.id.btnHubClearSearch)

        hubList.layoutManager = LinearLayoutManager(this)

        findViewById<ImageButton>(R.id.btnBackHub).setOnClickListener { finish() }
        tabBookmarks.setOnClickListener { switchTab(TAB_BOOKMARKS) }
        tabHistory.setOnClickListener { switchTab(TAB_HISTORY) }
        tabSavedPages.setOnClickListener { switchTab(TAB_SAVED) }

        btnHubEdit.setOnClickListener { toggleEditMode(!editMode) }
        btnHubAdd.setOnClickListener { showAddBookmarkDialog() }

        btnHistoryClearAll.setOnClickListener { confirmClearHistory() }
        btnHistoryEdit.setOnClickListener {
            if (currentEntries.isEmpty()) {
                Toast.makeText(this, "Histórico vazio", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            toggleEditMode(true)
        }

        val searchInput = findViewById<EditText>(R.id.hubSearchInput)
        btnHubClearSearch.setOnClickListener { searchInput.setText("") }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                historyDisplayLimit = HISTORY_PAGE_SIZE
                btnHubClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                renderList()
            }
        })

        findViewById<TextView>(R.id.btnBatchSelectAll).setOnClickListener {
            if (selectedIds.size == currentEntries.size) selectedIds.clear()
            else {
                selectedIds.clear()
                currentEntries.forEach { selectedIds.add(it.id) }
            }
            updateBottomBars()
            renderList()
        }

        findViewById<TextView>(R.id.btnBatchDelete).setOnClickListener {
            if (selectedIds.isEmpty()) return@setOnClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle("Excluir ${selectedIds.size} item(ns)?")
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete) { _, _ ->
                    when (activeTab) {
                        TAB_BOOKMARKS -> selectedIds.forEach { Store.removeBookmark(this, it) }
                        TAB_HISTORY -> selectedIds.forEach { Store.removeHistoryItem(this, it) }
                        TAB_SAVED -> selectedIds.forEach { path -> runCatching { File(path).delete() } }
                    }
                    selectedIds.clear()
                    toggleEditMode(false)
                }
                .show()
        }

        findViewById<TextView>(R.id.btnBatchOpen).setOnClickListener {
            val first = currentEntries.firstOrNull { selectedIds.contains(it.id) } ?: return@setOnClickListener
            returnUrlAndFinish(first.openTarget, openInNewTab = false)
        }

        findViewById<TextView>(R.id.btnBatchDone).setOnClickListener { toggleEditMode(false) }

        switchTab(intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_BOOKMARKS))
    }

    private fun switchTab(tab: Int) {
        activeTab = tab
        historyDisplayLimit = HISTORY_PAGE_SIZE
        selectedIds.clear()
        editMode = false
        updateBottomBars()
        findViewById<TextView>(R.id.btnBatchOpen).visibility = if (tab == TAB_HISTORY) View.GONE else View.VISIBLE
        btnHubEdit.visibility = if (tab == TAB_HISTORY) View.GONE else View.VISIBLE
        btnHubEdit.text = getString(R.string.edit)
        btnHubAdd.visibility = if (tab == TAB_BOOKMARKS) View.VISIBLE else View.GONE

        val tabs = listOf(tabBookmarks, tabHistory, tabSavedPages)
        tabs.forEachIndexed { idx, tv ->
            val selected = idx == tab
            tv.setBackgroundResource(if (selected) R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            tv.setTextColor(getColor(if (selected) R.color.text_primary else R.color.text_secondary))
        }
        renderList()
    }

    private fun toggleEditMode(enabled: Boolean) {
        editMode = enabled
        selectedIds.clear()
        updateBottomBars()
        btnHubEdit.text = if (enabled) getString(R.string.done) else getString(R.string.edit)
        renderList()
    }

    private fun updateBottomBars() {
        if (activeTab == TAB_HISTORY) {
            hubBottomBarNormal.visibility = if (editMode) View.GONE else View.VISIBLE
            hubEditBar.visibility = if (editMode) View.VISIBLE else View.GONE
        } else {
            hubBottomBarNormal.visibility = View.GONE
            hubEditBar.visibility = if (editMode) View.VISIBLE else View.GONE
        }
        val count = currentEntries.count { selectedIds.contains(it.id) }
        val btnBatchDelete = findViewById<TextView>(R.id.btnBatchDelete)
        btnBatchDelete.text = if (count > 0) "${getString(R.string.delete)} ($count)" else getString(R.string.delete)
    }

    private fun confirmClearHistory() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Limpar histórico")
            .setMessage("Limpar todo o histórico de navegação?")
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete_all) { _, _ ->
                Store.clearHistory(this)
                toggleEditMode(false)
                Toast.makeText(this, "Histórico limpo", Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    private fun renderList() {
        val raw = when (activeTab) {
            TAB_BOOKMARKS -> Store.bookmarks(this).map {
                val sub = if (it.folder.isNotBlank()) "${it.folder} · ${it.url}" else it.url
                HubEntry(it.url, it.title, sub, it.url, it.folder, it.time)
            }
            TAB_HISTORY -> Store.history(this).map {
                val host = UrlUtils.normalizeHost(it.url) ?: it.url
                HubEntry(it.url, it.title.ifBlank { host }, host, it.url, "", it.time)
            }
            else -> {
                val dir = File(filesDir, "offline")
                val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
                files.map { f ->
                    val kb = (f.length() / 1024L).coerceAtLeast(1L)
                    HubEntry(f.absolutePath, f.name, "$kb KB · página offline", "file://${f.absolutePath}", "", f.lastModified())
                }
            }
        }

        currentEntries = if (query.isEmpty()) raw else raw.filter {
            it.title.lowercase(Locale.ROOT).contains(query) ||
                it.subtitle.lowercase(Locale.ROOT).contains(query) ||
                it.openTarget.lowercase(Locale.ROOT).contains(query)
        }

        val rows: List<ListRow> = if (activeTab == TAB_HISTORY) {
            val visible = if (currentEntries.size > historyDisplayLimit) {
                currentEntries.take(historyDisplayLimit)
            } else {
                currentEntries
            }
            val grouped = LinkedHashMap<String, MutableList<HubEntry>>()
            for (e in visible) {
                grouped.getOrPut(formatGroupDate(e.timeMs)) { mutableListOf() }.add(e)
            }
            buildList {
                for ((header, items) in grouped) {
                    add(ListRow.Header(header))
                    for (item in items) add(ListRow.Item(item))
                }
                if (currentEntries.size > historyDisplayLimit) {
                    add(ListRow.LoadMore(currentEntries.size - historyDisplayLimit))
                }
            }
        } else {
            currentEntries.map { ListRow.Item(it) }
        }

        if (currentEntries.isEmpty()) {
            hubList.visibility = View.GONE
            hubEmptyState.visibility = View.VISIBLE
            hubEmptyIcon.visibility = if (activeTab == TAB_HISTORY) View.VISIBLE else View.GONE
            hubEmptyLabel.text = when {
                query.isNotEmpty() -> "Nenhum resultado para \"$query\""
                activeTab == TAB_BOOKMARKS -> "Nenhum favorito salvo"
                activeTab == TAB_HISTORY -> "Histórico vazio"
                else -> "Nenhuma página salva offline"
            }
        } else {
            hubList.visibility = View.VISIBLE
            hubEmptyState.visibility = View.GONE
        }

        hubList.adapter = HubAdapter(
            rows = rows,
            showTime = activeTab == TAB_HISTORY,
            editMode = editMode,
            selectedIds = selectedIds,
            onToggleSelect = { id ->
                if (!selectedIds.add(id)) selectedIds.remove(id)
                updateBottomBars()
                renderList()
            },
            onOpen = { entry -> returnUrlAndFinish(entry.openTarget, openInNewTab = false) },
            onLongPress = { anchor, entry -> showHistoryItemMenu(anchor, entry) },
            onDelete = { entry -> deleteSingle(entry) },
            onLoadMore = {
                historyDisplayLimit += HISTORY_PAGE_SIZE
                renderList()
            }
        )
    }

    private fun deleteSingle(entry: HubEntry) {
        when (activeTab) {
            TAB_BOOKMARKS -> Store.removeBookmark(this, entry.id)
            TAB_HISTORY -> Store.removeHistoryItem(this, entry.id)
            TAB_SAVED -> runCatching { File(entry.id).delete() }
        }
        renderList()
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

    private fun showHistoryItemMenu(anchor: View, entry: HubEntry) {
        val themed = ContextThemeWrapper(this, R.style.ThemeOverlay_Atlas_DarkPopupMenu)
        val popup = PopupMenu(themed, anchor)
        popup.menu.add(0, MENU_OPEN_NEW_TAB, 0, "Abrir em nova aba").setIcon(R.drawable.ic_add)
        popup.menu.add(0, MENU_COPY_LINK, 1, getString(R.string.copy_link)).setIcon(R.drawable.ic_link)
        popup.menu.add(0, MENU_DELETE_ITEM, 2, "Remover do histórico").setIcon(R.drawable.ic_delete)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            popup.setForceShowIcon(true)
        }
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_OPEN_NEW_TAB -> {
                    returnUrlAndFinish(entry.openTarget, openInNewTab = true)
                    true
                }
                MENU_COPY_LINK -> {
                    val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cb.setPrimaryClip(ClipData.newPlainText("Atlas URL", entry.openTarget))
                    Toast.makeText(this, R.string.link_copied, Toast.LENGTH_SHORT).show()
                    true
                }
                MENU_DELETE_ITEM -> {
                    deleteSingle(entry)
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun showAddBookmarkDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val titleIn = EditText(this).apply { hint = "Título" }
        val urlIn = EditText(this).apply { hint = "https://..." }
        val folderIn = EditText(this).apply { hint = "Pasta (opcional)" }
        box.addView(titleIn); box.addView(urlIn); box.addView(folderIn)

        MaterialAlertDialogBuilder(this)
            .setTitle("Novo favorito")
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                val url = UrlUtils.normalizeShortcutUrl(urlIn.text.toString())
                if (url != null) {
                    if (!Store.isBookmarked(this, url)) {
                        Store.toggleBookmark(this, titleIn.text.toString(), url, folderIn.text.toString())
                    }
                    renderList()
                }
            }
            .show()
    }

    private fun returnUrlAndFinish(url: String, openInNewTab: Boolean = false) {
        val data = Intent().apply {
            putExtra(EXTRA_OPEN_URL, url)
            putExtra(EXTRA_OPEN_IN_NEW_TAB, openInNewTab)
        }
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    private class HubAdapter(
        private val rows: List<ListRow>,
        private val showTime: Boolean,
        private val editMode: Boolean,
        private val selectedIds: Set<String>,
        private val onToggleSelect: (String) -> Unit,
        private val onOpen: (HubEntry) -> Unit,
        private val onLongPress: (View, HubEntry) -> Unit,
        private val onDelete: (HubEntry) -> Unit,
        private val onLoadMore: () -> Unit
    ) : RecyclerView.Adapter<HubAdapter.VH>() {

        private val hourFmt = SimpleDateFormat("HH:mm", Locale("pt", "BR"))

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val header: TextView = v.findViewById(R.id.hubGroupHeader)
            val row: LinearLayout = v.findViewById(R.id.hubRowContainer)
            val title: TextView = v.findViewById(R.id.hubItemTitle)
            val sub: TextView = v.findViewById(R.id.hubItemSubtitle)
            val time: TextView = v.findViewById(R.id.hubItemTime)
            val del: ImageButton = v.findViewById(R.id.hubItemDelete)
            val selectCircle: View = v.findViewById(R.id.hubSelectCircle)
            val divider: View = v.findViewById(R.id.hubItemDivider)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_data_hub_row, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            when (val r = rows[position]) {
                is ListRow.Header -> {
                    holder.header.visibility = View.VISIBLE
                    holder.header.text = r.title
                    holder.header.gravity = Gravity.START
                    holder.header.setTextColor(holder.itemView.context.getColor(R.color.text_secondary))
                    holder.header.isClickable = false
                    holder.header.isFocusable = false
                    holder.header.setOnClickListener(null)
                    holder.row.visibility = View.GONE
                    holder.divider.visibility = View.GONE
                }
                is ListRow.LoadMore -> {
                    holder.header.visibility = View.VISIBLE
                    holder.header.text = "Mostrar mais (${r.remaining})"
                    holder.header.gravity = Gravity.CENTER
                    holder.header.setTextColor(holder.itemView.context.getColor(R.color.accent))
                    holder.header.isClickable = true
                    holder.header.isFocusable = true
                    holder.header.setOnClickListener { onLoadMore() }
                    holder.row.visibility = View.GONE
                    holder.divider.visibility = View.GONE
                }
                is ListRow.Item -> {
                    val e = r.entry
                    holder.header.visibility = View.GONE
                    holder.row.visibility = View.VISIBLE
                    holder.divider.visibility = View.VISIBLE
                    holder.title.text = e.title
                    holder.sub.text = e.subtitle
                    if (showTime && e.timeMs > 0L) {
                        holder.time.visibility = View.VISIBLE
                        holder.time.text = hourFmt.format(Date(e.timeMs))
                    } else {
                        holder.time.visibility = View.GONE
                    }
                    holder.del.visibility = if (editMode) View.GONE else View.VISIBLE
                    holder.selectCircle.visibility = if (editMode) View.VISIBLE else View.GONE
                    holder.selectCircle.isSelected = selectedIds.contains(e.id)
                    holder.row.setOnClickListener {
                        if (editMode) onToggleSelect(e.id) else onOpen(e)
                    }
                    holder.row.setOnLongClickListener {
                        if (!editMode && showTime) {
                            onLongPress(holder.row, e)
                            true
                        } else {
                            false
                        }
                    }
                    holder.del.setOnClickListener { onDelete(e) }
                }
            }
        }

        override fun getItemCount(): Int = rows.size
    }
}
