package com.project.atlas

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.core.UrlUtils
import com.project.atlas.data.Store
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale

class DataHubActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_INITIAL_TAB = "initial_tab"
        const val EXTRA_OPEN_URL = "open_url"
        const val TAB_BOOKMARKS = 0
        const val TAB_HISTORY = 1
        const val TAB_SAVED = 2
    }

    data class HubEntry(
        val id: String,
        val title: String,
        val subtitle: String,
        val openTarget: String,
        val folder: String = ""
    )

    private var activeTab = TAB_BOOKMARKS
    private var editMode = false
    private val selectedIds = mutableSetOf<String>()
    private var currentEntries: List<HubEntry> = emptyList()
    private var query = ""

    private lateinit var tabBookmarks: TextView
    private lateinit var tabHistory: TextView
    private lateinit var tabSavedPages: TextView
    private lateinit var btnHubAdd: TextView
    private lateinit var btnHubEdit: TextView
    private lateinit var hubList: RecyclerView
    private lateinit var hubEmptyState: LinearLayout
    private lateinit var hubEmptyLabel: TextView
    private lateinit var hubEditBar: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_data_hub)

        tabBookmarks = findViewById(R.id.tabBookmarks)
        tabHistory = findViewById(R.id.tabHistory)
        tabSavedPages = findViewById(R.id.tabSavedPages)
        btnHubAdd = findViewById(R.id.btnHubAdd)
        btnHubEdit = findViewById(R.id.btnHubEdit)
        hubList = findViewById(R.id.hubList)
        hubEmptyState = findViewById(R.id.hubEmptyState)
        hubEmptyLabel = findViewById(R.id.hubEmptyLabel)
        hubEditBar = findViewById(R.id.hubEditBar)

        hubList.layoutManager = LinearLayoutManager(this)
        activeTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_BOOKMARKS).coerceIn(0, 2)

        findViewById<ImageButton>(R.id.btnBackHub).setOnClickListener { finish() }

        tabBookmarks.setOnClickListener { switchTab(TAB_BOOKMARKS) }
        tabHistory.setOnClickListener { switchTab(TAB_HISTORY) }
        tabSavedPages.setOnClickListener { switchTab(TAB_SAVED) }

        btnHubAdd.setOnClickListener { showAddBookmarkDialog() }
        btnHubEdit.setOnClickListener { toggleEditMode(!editMode) }

        findViewById<EditText>(R.id.hubSearchInput).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                renderList()
            }
        })

        findViewById<TextView>(R.id.btnBatchSelectAll).setOnClickListener {
            if (selectedIds.size == currentEntries.size) selectedIds.clear()
            else selectedIds.addAll(currentEntries.map { it.id })
            renderList()
        }
        findViewById<TextView>(R.id.btnBatchOpen).setOnClickListener {
            val first = currentEntries.firstOrNull { selectedIds.contains(it.id) }
            if (first != null) {
                returnUrlAndFinish(first.openTarget)
            }
        }
        findViewById<TextView>(R.id.btnBatchDelete).setOnClickListener {
            if (activeTab == TAB_HISTORY && selectedIds.isEmpty()) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.delete_all)
                    .setMessage("Limpar todo o histórico de navegação?")
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.delete_all) { _, _ ->
                        Store.clearHistory(this)
                        toggleEditMode(false)
                        Toast.makeText(this, "Histórico limpo", Toast.LENGTH_SHORT).show()
                    }
                    .show()
            } else {
                deleteSelected()
            }
        }
        findViewById<TextView>(R.id.btnBatchDone).setOnClickListener {
            toggleEditMode(false)
        }

        switchTab(activeTab)
    }

    private fun switchTab(tab: Int) {
        activeTab = tab
        selectedIds.clear()
        editMode = false
        hubEditBar.visibility = if (tab == TAB_HISTORY) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.btnBatchOpen).visibility = if (tab == TAB_HISTORY) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.btnBatchDelete).text = if (tab == TAB_HISTORY) getString(R.string.delete_all) else getString(R.string.delete)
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
        hubEditBar.visibility = if (enabled || activeTab == TAB_HISTORY) View.VISIBLE else View.GONE
        btnHubEdit.text = if (enabled) getString(R.string.done) else getString(R.string.edit)
        renderList()
    }

    override fun onResume() {
        super.onResume()
        if (::hubList.isInitialized) renderList()
    }

    private fun renderList() {
        val raw = when (activeTab) {
            TAB_BOOKMARKS -> Store.bookmarks(this).map {
                val sub = if (it.folder.isNotBlank()) "${it.folder} · ${it.url}" else it.url
                HubEntry(it.url, it.title, sub, it.url, it.folder)
            }
            TAB_HISTORY -> Store.history(this).map {
                HubEntry(it.url, it.title, it.url, it.url)
            }
            else -> {
                val dir = File(filesDir, "offline")
                val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
                files.map { f ->
                    val kb = (f.length() / 1024L).coerceAtLeast(1L)
                    HubEntry(f.absolutePath, f.name, "$kb KB · página offline", "file://${f.absolutePath}")
                }
            }
        }

        currentEntries = if (query.isEmpty()) raw else raw.filter {
            it.title.lowercase(Locale.ROOT).contains(query) || it.subtitle.lowercase(Locale.ROOT).contains(query)
        }

        if (currentEntries.isEmpty()) {
            hubList.visibility = View.GONE
            hubEmptyState.visibility = View.VISIBLE
            hubEmptyLabel.text = when (activeTab) {
                TAB_BOOKMARKS -> "Nenhum favorito salvo"
                TAB_HISTORY -> "Histórico vazio"
                else -> "Nenhuma página salva offline"
            }
        } else {
            hubList.visibility = View.VISIBLE
            hubEmptyState.visibility = View.GONE
        }

        hubList.adapter = HubAdapter(
            entries = currentEntries,
            editMode = editMode,
            selectedIds = selectedIds,
            onToggleSelect = { id ->
                if (!selectedIds.add(id)) selectedIds.remove(id)
                renderList()
            },
            onOpen = { entry -> returnUrlAndFinish(entry.openTarget) },
            onDelete = { entry -> deleteSingle(entry) }
        )
    }

    private fun deleteSingle(entry: HubEntry) {
        when (activeTab) {
            TAB_BOOKMARKS -> Store.removeBookmarkAndOptionalShortcut(this, entry.id, alsoRemoveShortcut = true)
            TAB_HISTORY -> Store.removeHistoryItem(this, entry.id)
            else -> runCatching { File(entry.id).delete() }
        }
        selectedIds.remove(entry.id)
        renderList()
    }

    private fun deleteSelected() {
        val toDelete = currentEntries.filter { selectedIds.contains(it.id) }
        if (toDelete.isEmpty()) return
        toDelete.forEach { entry ->
            when (activeTab) {
                TAB_BOOKMARKS -> Store.removeBookmarkAndOptionalShortcut(this, entry.id, alsoRemoveShortcut = true)
                TAB_HISTORY -> Store.removeHistoryItem(this, entry.id)
                else -> runCatching { File(entry.id).delete() }
            }
        }
        selectedIds.clear()
        Toast.makeText(this, "${toDelete.size} item(ns) removido(s)", Toast.LENGTH_SHORT).show()
        toggleEditMode(false)
    }

    private fun showAddBookmarkDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val titleIn = EditText(this).apply { hint = "Título" }
        val urlIn = EditText(this).apply { hint = "https://..." }
        val folderIn = EditText(this).apply { hint = "Pasta raiz" }
        val pinCheck = CheckBox(this).apply { text = "Adicionar à página inicial" }
        box.addView(titleIn)
        box.addView(urlIn)
        box.addView(folderIn)
        box.addView(pinCheck)

        MaterialAlertDialogBuilder(this)
            .setTitle("Adicionar favorito")
            .setView(box)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton("Salvar") { _, _ ->
                val rawUrl = urlIn.text.toString().trim()
                val cleanUrl = UrlUtils.normalizeShortcutUrl(rawUrl)
                if (cleanUrl == null) {
                    Toast.makeText(this, "URL inválida", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val title = titleIn.text.toString().trim().ifBlank { UrlUtils.extractHost(cleanUrl) ?: cleanUrl }
                val folder = folderIn.text.toString().trim()
                if (!Store.isBookmarked(this, cleanUrl)) {
                    Store.toggleBookmark(this, title, cleanUrl, folder)
                }
                if (pinCheck.isChecked) {
                    Store.addOrUpdateShortcut(this, title, cleanUrl)
                }
                Toast.makeText(this, "Favorito salvo", Toast.LENGTH_SHORT).show()
                renderList()
            }
            .show()
    }

    private fun returnUrlAndFinish(url: String) {
        val data = Intent().apply { putExtra(EXTRA_OPEN_URL, url) }
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    private class HubAdapter(
        private val entries: List<HubEntry>,
        private val editMode: Boolean,
        private val selectedIds: Set<String>,
        private val onToggleSelect: (String) -> Unit,
        private val onOpen: (HubEntry) -> Unit,
        private val onDelete: (HubEntry) -> Unit
    ) : RecyclerView.Adapter<HubAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val check: CheckBox = v.findViewById(R.id.hubItemCheck)
            val title: TextView = v.findViewById(R.id.hubItemTitle)
            val sub: TextView = v.findViewById(R.id.hubItemSubtitle)
            val del: ImageButton = v.findViewById(R.id.hubItemDelete)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_data_hub_row, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val e = entries[position]
            holder.title.text = e.title
            holder.sub.text = e.subtitle
            holder.check.visibility = if (editMode) View.VISIBLE else View.GONE
            holder.del.visibility = if (editMode) View.GONE else View.VISIBLE
            holder.check.setOnCheckedChangeListener(null)
            holder.check.isChecked = selectedIds.contains(e.id)
            holder.check.setOnCheckedChangeListener { _, _ -> onToggleSelect(e.id) }
            holder.itemView.setOnClickListener {
                if (editMode) onToggleSelect(e.id) else onOpen(e)
            }
            holder.del.setOnClickListener { onDelete(e) }
        }

        override fun getItemCount(): Int = entries.size
    }
}
