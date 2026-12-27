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
import com.project.atlas.core.DataCleaner
import com.project.atlas.core.MenuLayoutStore
import com.project.atlas.core.SettingsSearchIndex
import com.project.atlas.data.AppSettings
import com.project.atlas.data.BackupManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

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

        val rootView = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        if (rootView != null) {
            val initL = rootView.paddingLeft
            val initT = rootView.paddingTop
            val initR = rootView.paddingRight
            val initB = rootView.paddingBottom
            ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                v.setPadding(initL + bars.left, initT + bars.top, initR + bars.right, initB + bars.bottom)
                insets
            }
        }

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
            HubRow(R.drawable.ic_settings, getString(R.string.advanced), "Imagens, zoom, backup") {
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
            .setMessage("Navegador Android leve e personalizável baseado em WebView.\n\nVersão ${BuildConfig.VERSION_NAME}\n\n• Barra inferior e barra de status limpas no estilo Via\n• Menu 5×2 flutuante e personalizável com ícones minimalistas\n• Painel flutuante de abas com menu de toque longo\n• Gestos de borda (Voltar/Avançar) e arrastar para baixo para pesquisar\n• Gerenciador de downloads, leitor de QR Code e detector de mídia\n• Bloqueador de anúncios, modo leitor e limpeza granular de dados")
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
                true
            }
            findPreference<Preference>("adblock_stats")?.setOnPreferenceClickListener {
                showAdblockStatsDialog(); true
            }
            findPreference<Preference>("adblock_stats")?.let { pref ->
                val count = AdBlocker.totalBlockedCount(requireContext())
                val mb = String.format(java.util.Locale.US, "%.1f", AdBlocker.estimatedSavedMb(requireContext()))
                pref.summary = "$count anúncios bloqueados, $mb MB economizados"
            }
            findPreference<Preference>("export_backup")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.launchExport(); true
            }
            findPreference<Preference>("import_backup")?.setOnPreferenceClickListener {
                (activity as? SettingsActivity)?.launchImport(); true
            }
            findPreference<androidx.preference.SwitchPreferenceCompat>("web_debug_enabled")?.setOnPreferenceChangeListener { _, newValue ->
                val enabled = newValue as? Boolean ?: false
                if (enabled) {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Depuração de página da web")
                        .setMessage("Ativada. Conecte o aparelho via USB e abra chrome://inspect no navegador do computador para inspecionar as abas do Atlas Browser.")
                        .setPositiveButton(R.string.ok, null)
                        .show()
                }
                true
            }
            findPreference<androidx.preference.SwitchPreferenceCompat>("ignore_ssl_warnings")?.let { pref ->
                pref.setOnPreferenceChangeListener { _, newValue ->
                    val wantEnable = newValue as? Boolean ?: false
                    if (!wantEnable) return@setOnPreferenceChangeListener true
                    val ctx = requireContext()
                    val pad = (20 * ctx.resources.displayMetrics.density).toInt()
                    val box = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(pad, pad / 2, pad, 0)
                    }
                    val warning = TextView(ctx).apply {
                        text = "Ignorar avisos de certificado SSL permite abrir páginas com certificados inválidos ou expirados. Isso expõe sua conexão a interceptação."
                        textSize = 14f
                    }
                    val confirmCheck = android.widget.CheckBox(ctx).apply {
                        text = "Eu sei que isso pode tornar a conexão insegura"
                        setPadding(0, pad / 2, 0, 0)
                    }
                    box.addView(warning)
                    box.addView(confirmCheck)
                    val dialog = MaterialAlertDialogBuilder(ctx)
                        .setTitle("Aviso de segurança")
                        .setView(box)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.ok) { _, _ ->
                            pref.isChecked = true
                        }
                        .create()
                    dialog.setOnShowListener {
                        val posBtn = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                        posBtn.isEnabled = false
                        confirmCheck.setOnCheckedChangeListener { _, checked ->
                            posBtn.isEnabled = checked
                        }
                    }
                    dialog.show()
                    false
                }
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

        companion object {
            fun newInstance(filterCat: String?): AtlasPrefsFragment = AtlasPrefsFragment().apply {
                arguments = Bundle().apply { if (filterCat != null) putString("filter_cat", filterCat) }
            }
        }
    }
}
