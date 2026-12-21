package com.project.atlas

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.project.atlas.adblock.AdBlocker
import com.project.atlas.adblock.FilterSubscriptionManager
import com.project.atlas.core.DataCleaner
import com.project.atlas.core.MenuLayoutStore
import com.project.atlas.core.SettingsSearchIndex
import com.project.atlas.data.AppSettings
import com.project.atlas.data.BackupManager
import com.project.atlas.data.UserScript
import com.project.atlas.data.UserScriptStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

class SettingsActivity : AppCompatActivity() {

    private lateinit var hubBody: LinearLayout
    private lateinit var fragmentContainer: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var recycler: RecyclerView
    private lateinit var searchInput: EditText

    data class HubRow(
        val iconRes: Int,
        val title: String,
        val subtitle: String? = null,
        val badge: String? = null,
        val onClick: () -> Unit
    )

    private val exportBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        thread {
            val ok = runCatching {
                val json = BackupManager.buildBackupJson(this).toString()
                contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                true
            }.getOrDefault(false)
            runOnUiThread {
                Toast.makeText(this, if (ok) "Perfil exportado!" else "Falha ao exportar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val importBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        thread {
            val msg = runCatching {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                BackupManager.applyBackupJson(this, raw).message
            }.getOrElse { "Erro: ${it.message}" }
            runOnUiThread {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings_hub)

        hubBody = findViewById(R.id.settingsHubBody)
        fragmentContainer = findViewById(R.id.settingsFragmentContainer)
        titleView = findViewById(R.id.settingsTitle)
        recycler = findViewById(R.id.settingsRecycler)
        searchInput = findViewById(R.id.settingsSearchInput)
        recycler.layoutManager = LinearLayoutManager(this)

        findViewById<ImageButton>(R.id.btnBackSettings).setOnClickListener {
            if (fragmentContainer.visibility == View.VISIBLE) {
                showHub()
            } else {
                finish()
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty().trim()
                if (q.isEmpty()) showRootRows() else showSearchResults(q)
            }
        })

        showRootRows()
    }

    private fun showHub() {
        fragmentContainer.visibility = View.GONE
        hubBody.visibility = View.VISIBLE
        titleView.setText(R.string.settings)
        showRootRows()
    }

    private fun showPrefs(title: String, filterCategory: String? = null) {
        hubBody.visibility = View.GONE
        fragmentContainer.visibility = View.VISIBLE
        titleView.text = title
        val frag = AtlasPrefsFragment.newInstance(filterCategory)
        supportFragmentManager.beginTransaction()
            .replace(R.id.settingsFragmentContainer, frag)
            .commit()
    }

    private fun showRootRows() {
        val rows = listOf(
            HubRow(R.drawable.ic_tune, getString(R.string.general), "Busca, início, gestos, agente") {
                showPrefs(getString(R.string.general), "cat_general")
            },
            HubRow(R.drawable.ic_palette, getString(R.string.appearance), "Editor visual da Home ao vivo") {
                openLiveAppearanceEditor()
            },
            HubRow(R.drawable.ic_layers, getString(R.string.toolbar_settings_title), "Posição, estilo, barra de abas") {
                startActivity(Intent(this, ToolbarSettingsActivity::class.java))
            },
            HubRow(R.drawable.ic_menu_asym, getString(R.string.customize_menu), "Organizar itens do menu 5×2") {
                startActivity(Intent(this, MenuCustomizerActivity::class.java))
            },
            HubRow(R.drawable.ic_shield, getString(R.string.privacy), "AdBlock, WebRTC, DNT, HTTPS") {
                showPrefs(getString(R.string.privacy), "cat_privacy")
            },
            HubRow(R.drawable.ic_storage, getString(R.string.data_storage), "Limpar dados, sair, backup JSON") {
                showDataStorageChooser()
            },
            HubRow(R.drawable.ic_settings, getString(R.string.advanced), "Scripts, filtros, imagens") {
                showPrefs(getString(R.string.advanced), "cat_advanced")
            },
            HubRow(R.drawable.ic_info, getString(R.string.about), "Atlas Browser ${BuildConfig.VERSION_NAME}") {
                showAbout()
            }
        )
        recycler.adapter = RowAdapter(rows)
    }

    private fun showSearchResults(query: String) {
        val hits = SettingsSearchIndex.search(query)
        val rows = hits.map { entry ->
            val pinnedPage = MenuLayoutStore.pageOfAction(this, entry.id)
            val badge = pinnedPage?.let { "No menu · pág. $it" }
            HubRow(R.drawable.ic_search, entry.title, entry.category, badge) {
                when (entry.actionKey) {
                    "open_toolbar" -> startActivity(Intent(this, ToolbarSettingsActivity::class.java))
                    "open_gestures" -> startActivity(Intent(this, GesturesActivity::class.java))
                    "open_context_menu" -> startActivity(Intent(this, ContextMenuSettingsActivity::class.java))
                    "open_menu" -> startActivity(Intent(this, MenuCustomizerActivity::class.java))
                    "open_clear_now" -> showClearDataDialog(false)
                    "open_clear_exit" -> showClearDataDialog(true)
                    "open_about" -> showAbout()
                    else -> showPrefs(entry.category, entry.actionKey)
                }
            }
        }
        recycler.adapter = RowAdapter(rows)
    }

    private fun openLiveAppearanceEditor() {
        val i = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_APPEARANCE_EDITOR, true)
        }
        startActivity(i)
        finish()
    }

    private fun showDataStorageChooser() {
        val opts = arrayOf(
            "Limpar dados agora",
            "Limpar dados ao sair",
            "Exportar perfil JSON",
            "Importar perfil JSON"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.data_storage)
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> showClearDataDialog(false)
                    1 -> showClearDataDialog(true)
                    2 -> exportBackupLauncher.launch("atlas-backup-${BuildConfig.VERSION_NAME}.json")
                    3 -> importBackupLauncher.launch(arrayOf("application/json"))
                }
            }
            .show()
    }

    fun showClearDataDialog(forExit: Boolean) {
        val savedMask = if (forExit) DataCleaner.exitMask(this) else (DataCleaner.MASK_CACHE or DataCleaner.MASK_HISTORY)
        val checked = BooleanArray(DataCleaner.MASKS.size) { i -> (savedMask and DataCleaner.MASKS[i]) != 0 }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (forExit) R.string.clear_on_exit else R.string.clear_data)
            .setMultiChoiceItems(DataCleaner.LABELS, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ ->
                var mask = 0
                for (i in checked.indices) {
                    if (checked[i]) mask = mask or DataCleaner.MASKS[i]
                }
                if (forExit) {
                    DataCleaner.setExitMask(this, mask)
                    Toast.makeText(this, "Preferência ao sair salva", Toast.LENGTH_SHORT).show()
                } else {
                    DataCleaner.applyNow(this, mask)
                    Toast.makeText(this, "Dados selecionados limpos", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun showAbout() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Atlas Browser ${BuildConfig.VERSION_NAME}")
            .setMessage("Navegador Android leve e personalizável baseado em WebView.\n\nVersão ${BuildConfig.VERSION_NAME}\n\n• Barra inferior e barra de status limpas no estilo Via\n• Menu 5×2 flutuante e personalizável com ícones minimalistas\n• Painel flutuante de abas com menu de toque longo\n• Gestos de borda (Voltar/Avançar) e arrastar para baixo para pesquisar\n• Gerenciador de downloads, leitor de QR Code e detector de mídia\n• Bloqueador de anúncios, scripts de usuário, modo leitor e limpeza granular de dados")
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    fun launchExport() = exportBackupLauncher.launch("atlas-backup-${BuildConfig.VERSION_NAME}.json")
    fun launchImport() = importBackupLauncher.launch(arrayOf("application/json"))

    private class RowAdapter(private val rows: List<HubRow>) : RecyclerView.Adapter<RowAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val icon: ImageView = v.findViewById(R.id.rowIcon)
            val title: TextView = v.findViewById(R.id.rowTitle)
            val sub: TextView = v.findViewById(R.id.rowSubtitle)
            val badge: TextView = v.findViewById(R.id.rowBadge)
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_settings_row, parent, false))
        override fun onBindViewHolder(holder: VH, position: Int) {
            val r = rows[position]
            holder.icon.setImageResource(r.iconRes)
            holder.title.text = r.title
            if (!r.subtitle.isNullOrBlank()) {
                holder.sub.text = r.subtitle
                holder.sub.visibility = View.VISIBLE
            } else {
                holder.sub.visibility = View.GONE
            }
            if (!r.badge.isNullOrBlank()) {
                holder.badge.text = r.badge
                holder.badge.visibility = View.VISIBLE
            } else {
                holder.badge.visibility = View.GONE
            }
            holder.itemView.setOnClickListener { r.onClick() }
        }
        override fun getItemCount(): Int = rows.size
    }

    class AtlasPrefsFragment : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.preferences, rootKey)
            findPreference<Preference>("customize_context_menu")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), ContextMenuSettingsActivity::class.java))
                true
            }
            findPreference<Preference>("open_gestures_screen")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), GesturesActivity::class.java))
                true
            }
            findPreference<Preference>("open_downloads_manager")?.setOnPreferenceClickListener {
                startActivity(Intent(requireContext(), DownloadsActivity::class.java))
                true
            }
            findPreference<Preference>("home_shortcuts_offset_dp")?.let { pref ->
                fun formatOffset(dpVal: Int): String = when {
                    dpVal == 0 -> "0 dp (padrão)"
                    dpVal > 0 -> "+$dpVal dp (mais baixo)"
                    else -> "$dpVal dp (mais alto)"
                }
                pref.summary = formatOffset(AppSettings.homeShortcutsOffsetDp(requireContext()))
                pref.setOnPreferenceClickListener {
                    val ctx = requireContext()
                    val initial = AppSettings.homeShortcutsOffsetDp(ctx)
                    val density = ctx.resources.displayMetrics.density
                    val padH = (20 * density).toInt()
                    val padV = (12 * density).toInt()
                    val container = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(padH, padV, padH, 0)
                    }
                    val valueLabel = TextView(ctx).apply {
                        textSize = 14f
                        text = formatOffset(initial)
                    }
                    val slider = com.google.android.material.slider.Slider(ctx).apply {
                        valueFrom = -80f
                        valueTo = 180f
                        stepSize = 1f
                        value = initial.toFloat()
                        addOnChangeListener { _, value, _ ->
                            valueLabel.text = formatOffset(value.toInt())
                        }
                    }
                    container.addView(valueLabel)
                    container.addView(slider)
                    MaterialAlertDialogBuilder(ctx)
                        .setTitle("Posição vertical dos atalhos")
                        .setView(container)
                        .setNeutralButton("Redefinir") { _, _ ->
                            AppSettings.setHomeShortcutsOffsetDp(ctx, 0)
                            pref.summary = formatOffset(0)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.ok) { _, _ ->
                            val chosen = slider.value.toInt().coerceIn(-80, 180)
                            AppSettings.setHomeShortcutsOffsetDp(ctx, chosen)
                            pref.summary = formatOffset(chosen)
                        }
                        .show()
                    true
                }
            }
            findPreference<Preference>("download_location")?.let { pref ->
                pref.summary = AppSettings.downloadLocation(requireContext())
                pref.setOnPreferenceClickListener {
                    val ctx = requireContext()
                    val input = EditText(ctx).apply {
                        setText(AppSettings.downloadLocation(ctx))
                        hint = "/sdcard/Download"
                    }
                    MaterialAlertDialogBuilder(ctx)
                        .setTitle("Local de download")
                        .setView(input)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.ok) { _, _ ->
                            val path = input.text?.toString()?.trim().orEmpty().ifBlank { "/sdcard/Download" }
                            AppSettings.setDownloadLocation(ctx, path)
                            pref.summary = path
                        }
                        .show()
                    true
                }
            }
            val keep = arguments?.getString("filter_cat")
            if (keep != null) {
                listOf("cat_general", "cat_privacy", "cat_advanced").forEach { key ->
                    if (key != keep) findPreference<Preference>(key)?.let { preferenceScreen.removePreference(it) }
                }
            }

            findPreference<androidx.preference.SwitchPreferenceCompat>("block_ads")?.let { pref ->
                pref.summary = AdBlocker.formatStatusSummary(requireContext())
                pref.setOnPreferenceChangeListener { _, newValue ->
                    val enabled = newValue as? Boolean ?: true
                    AppSettings.setBlockAds(requireContext(), enabled)
                    AdBlocker.syncFromPrefs(requireContext())
                    pref.summary = AdBlocker.formatStatusSummary(requireContext())
                    true
                }
            }
            findPreference<androidx.preference.SwitchPreferenceCompat>("adblock_builtin_enabled")?.setOnPreferenceChangeListener { _, newValue ->
                val enabled = newValue as? Boolean ?: true
                AppSettings.setAdblockBuiltinEnabled(requireContext(), enabled)
                AdBlocker.syncFromPrefs(requireContext())
                FilterSubscriptionManager.loadCachedAsync(requireContext())
                true
            }
            findPreference<Preference>("adblock_custom_filters")?.setOnPreferenceClickListener {
                showCustomFiltersDialog(); true
            }
            findPreference<Preference>("manage_filters_privacy")?.setOnPreferenceClickListener {
                showFiltersDialog(); true
            }
            findPreference<Preference>("adblock_stats")?.setOnPreferenceClickListener {
                showAdblockStatsDialog(); true
            }
            findPreference<Preference>("adblock_stats")?.let { pref ->
                val count = AdBlocker.totalBlockedCount(requireContext())
                val mb = String.format(java.util.Locale.US, "%.1f", AdBlocker.estimatedSavedMb(requireContext()))
                pref.summary = "$count anúncios bloqueados, $mb MB economizados"
            }
            findPreference<Preference>("manage_filters")?.setOnPreferenceClickListener {
                showFiltersDialog(); true
            }
            findPreference<Preference>("manage_scripts")?.setOnPreferenceClickListener {
                showScriptsDialog(); true
            }
            findPreference<Preference>("export_backup")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.launchExport(); true
            }
            findPreference<Preference>("import_backup")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.launchImport(); true
            }
        }

        private fun showAdblockStatsDialog() {
            val ctx = requireContext()
            val count = AdBlocker.totalBlockedCount(ctx)
            val mb = String.format(java.util.Locale.US, "%.1f", AdBlocker.estimatedSavedMb(ctx))
            val rules = AdBlocker.getSnapshotStats().blockedDomains.size
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.adblock_stats_title)
                .setMessage(
                    "$count anúncios bloqueados\n" +
                    "$mb MB economizados (estimado)\n" +
                    "$rules domínios ativos no bloqueador"
                )
                .setNeutralButton("Zerar contador") { _, _ ->
                    AdBlocker.resetCounters()
                    findPreference<Preference>("adblock_stats")?.summary = "0 anúncios bloqueados, 0.0 MB economizados"
                    findPreference<androidx.preference.SwitchPreferenceCompat>("block_ads")?.summary = AdBlocker.formatStatusSummary(ctx)
                    Toast.makeText(ctx, "Estatísticas zeradas", Toast.LENGTH_SHORT).show()
                }
                .setPositiveButton(R.string.ok, null)
                .show()
        }

        private fun showCustomFiltersDialog() {
            val ctx = requireContext()
            val input = EditText(ctx).apply {
                hint = "Um filtro por linha."
                minLines = 6
                gravity = android.view.Gravity.TOP or android.view.Gravity.START
                setText(AppSettings.adblockCustomFilters(ctx))
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Filtros personalizados")
                .setView(input)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("SALVAR") { _, _ ->
                    AppSettings.setAdblockCustomFilters(ctx, input.text?.toString().orEmpty())
                    FilterSubscriptionManager.loadCachedAsync(ctx)
                    Toast.makeText(ctx, "Filtros personalizados salvos", Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        private fun showFiltersDialog() {
            val ctx = requireContext()
            val subs = FilterSubscriptionManager.listSubscriptions(ctx)
            val intervalLabel = when (AppSettings.adblockSubUpdateInterval(ctx)) {
                "daily" -> "Diariamente"
                "weekly" -> "Semanalmente"
                "monthly" -> "Mensalmente"
                else -> "Nunca"
            }
            val items = mutableListOf(
                "+ Adicionar filtro assinado",
                "ATUALIZAR",
                "Intervalo de atualização: $intervalLabel"
            )
            subs.forEach {
                val status = if (it.lastUpdatedMs == 0L) "1 filtro não foi atualizado" else "${it.ruleCount} regras"
                items.add("${if (it.enabled) "●" else "○"} ${it.name} — $status")
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Filtros assinados")
                .setItems(items.toTypedArray()) { _, which ->
                    when (which) {
                        0 -> {
                            val input = EditText(ctx).apply {
                                hint = "https://"
                                setText("https://")
                                setSelection(text.length)
                            }
                            MaterialAlertDialogBuilder(ctx)
                                .setTitle("Adicionar filtro assinado")
                                .setView(input)
                                .setNegativeButton(R.string.cancel, null)
                                .setPositiveButton(R.string.ok) { _, _ ->
                                    val url = input.text?.toString()?.trim().orEmpty()
                                    if (url.startsWith("https://") && url.length > 8) {
                                        FilterSubscriptionManager.addCustom(ctx, url.substringAfterLast('/').ifBlank { "Lista" }, url)
                                        Toast.makeText(ctx, "Filtro assinado adicionado", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .show()
                        }
                        1 -> thread {
                            FilterSubscriptionManager.updateAllEnabled(ctx) { res ->
                                AdBlocker.syncFromPrefs(ctx)
                                activity?.runOnUiThread {
                                    Toast.makeText(ctx, "Atualizado: ${res.totalRulesLoaded} regras (${res.succeeded} ok)", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        2 -> {
                            val keys = arrayOf("never", "daily", "weekly", "monthly")
                            val labels = arrayOf("Nunca", "Diariamente", "Semanalmente", "Mensalmente")
                            val currentIdx = keys.indexOf(AppSettings.adblockSubUpdateInterval(ctx)).coerceAtLeast(0)
                            MaterialAlertDialogBuilder(ctx)
                                .setTitle("Intervalo de atualização")
                                .setSingleChoiceItems(labels, currentIdx) { dlg, idx ->
                                    AppSettings.setAdblockSubUpdateInterval(ctx, keys[idx])
                                    dlg.dismiss()
                                }
                                .setNegativeButton(R.string.cancel, null)
                                .show()
                        }
                        else -> {
                            val sub = subs[which - 3]
                            FilterSubscriptionManager.setEnabled(ctx, sub.id, !sub.enabled)
                            AdBlocker.syncFromPrefs(ctx)
                        }
                    }
                }
                .show()
        }

        private fun showScriptsDialog() {
            val ctx = requireContext()
            val scripts = UserScriptStore.list(ctx)
            val items = mutableListOf("+ Novo script")
            scripts.forEach { s ->
                val state = when {
                    s.quarantined -> "[QUARENTENA]"
                    s.enabled -> "[ATIVO]"
                    else -> "[INATIVO]"
                }
                items.add("$state ${s.name} (${s.matchPattern})")
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Scripts de usuário")
                .setItems(items.toTypedArray()) { _, which ->
                    if (which == 0) {
                        showAddScriptDialog()
                    } else {
                        val s = scripts[which - 1]
                        if (s.quarantined) {
                            MaterialAlertDialogBuilder(ctx)
                                .setTitle("Aprovar script em quarentena?")
                                .setMessage("Nome: ${s.name}\nEscopo: ${s.matchPattern}\nSHA-256: ${s.sha256}\n\nApenas aprove se confiar no código.")
                                .setNegativeButton("Excluir") { _, _ -> UserScriptStore.delete(ctx, s.id) }
                                .setPositiveButton("Aprovar") { _, _ -> UserScriptStore.approve(ctx, s.id) }
                                .show()
                        } else {
                            UserScriptStore.toggle(ctx, s.id, !s.enabled)
                        }
                    }
                }
                .show()
        }

        private fun showAddScriptDialog() {
            val ctx = requireContext()
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(48, 24, 48, 12)
            }
            val nameIn = EditText(ctx).apply { hint = "Nome do script" }
            val matchIn = EditText(ctx).apply { hint = "Domínio (ex.: exemplo.com)" }
            val codeIn = EditText(ctx).apply { hint = "Código JavaScript"; minLines = 4 }
            box.addView(nameIn); box.addView(matchIn); box.addView(codeIn)
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Adicionar script de usuário")
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton("Salvar") { _, _ ->
                    val pat = matchIn.text?.toString()?.trim().orEmpty().ifBlank { "*" }
                    val code = codeIn.text?.toString().orEmpty()
                    if (code.isBlank()) return@setPositiveButton
                    val broad = UserScriptStore.isBroadPattern(pat)
                    UserScriptStore.save(
                        ctx,
                        UserScript(
                            name = nameIn.text?.toString()?.trim().orEmpty().ifBlank { "Script" },
                            matchPattern = pat,
                            code = code,
                            enabled = !broad,
                            quarantined = broad
                        )
                    )
                    Toast.makeText(
                        ctx,
                        if (broad) "Salvo em quarentena (padrão amplo)" else "Script salvo",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .show()
        }

        companion object {
            fun newInstance(filterCat: String?): AtlasPrefsFragment = AtlasPrefsFragment().apply {
                arguments = Bundle().apply { if (filterCat != null) putString("filter_cat", filterCat) }
            }
        }
    }
}
