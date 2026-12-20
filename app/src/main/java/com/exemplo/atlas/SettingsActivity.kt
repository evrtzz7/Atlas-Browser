package com.exemplo.atlas

import android.os.Bundle
import android.text.InputType
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import com.exemplo.atlas.adblock.AdBlocker
import com.exemplo.atlas.adblock.FilterSubscriptionManager
import com.exemplo.atlas.data.AppSettings
import com.exemplo.atlas.data.BackupManager
import com.exemplo.atlas.data.Store
import com.exemplo.atlas.data.UserScript
import com.exemplo.atlas.data.UserScriptStore
import com.exemplo.atlas.data.WebDavConfig
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(android.R.id.content, SettingsFragment())
                .commit()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}

class SettingsFragment : PreferenceFragmentCompat() {

    private val exportBackupLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val target = uri ?: return@registerForActivityResult
            BackupManager.exportToUriAsync(requireContext(), target) { res ->
                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
            }
        }

    private val importBackupLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val source = uri ?: return@registerForActivityResult
            BackupManager.importFromUriAsync(requireContext(), source) { res ->
                Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<Preference>("clear_data")?.setOnPreferenceClickListener {
            clearBrowsingData()
            true
        }
        findPreference<Preference>("manage_filter_subs")?.setOnPreferenceClickListener {
            showFilterSubscriptionsDialog()
            true
        }
        findPreference<Preference>("manage_userscripts")?.setOnPreferenceClickListener {
            showUserScriptsDialog()
            true
        }
        findPreference<Preference>("backup_export")?.setOnPreferenceClickListener {
            exportBackupLauncher.launch("atlas-backup.json")
            true
        }
        findPreference<Preference>("backup_import")?.setOnPreferenceClickListener {
            importBackupLauncher.launch(arrayOf("application/json", "*/*"))
            true
        }
        findPreference<Preference>("webdav_sync")?.setOnPreferenceClickListener {
            showWebDavDialog()
            true
        }
    }

    private fun clearBrowsingData() {
        val ctx = requireContext()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
        AppSettings.requestCacheClear(ctx)
        Store.clearHistory(ctx)
        AdBlocker.resetCounters()
        Toast.makeText(ctx, R.string.data_cleared, Toast.LENGTH_SHORT).show()
    }

    private fun showFilterSubscriptionsDialog() {
        val ctx = requireContext()
        val subs = FilterSubscriptionManager.listSubscriptions(ctx)
        val labels = subs.map {
            val status = if (it.enabled) "ON" else "OFF"
            "[$status] ${it.name} (${it.ruleCount} regras)"
        }.toTypedArray()

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.pref_filter_subs)
            .setItems(labels) { _, idx ->
                val sub = subs[idx]
                FilterSubscriptionManager.setEnabled(ctx, sub.id, !sub.enabled)
                Toast.makeText(ctx, "${sub.name}: ${if (!sub.enabled) "Ativada" else "Desativada"}", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("Atualizar listas") { _, _ ->
                Toast.makeText(ctx, "Atualizando filtros...", Toast.LENGTH_SHORT).show()
                FilterSubscriptionManager.updateAllEnabled(ctx) { res ->
                    Toast.makeText(context, "OK: ${res.succeeded}, Falhas: ${res.failed} (${res.totalRulesLoaded} regras)", Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton("Adicionar URL") { _, _ -> showAddFilterDialog() }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showAddFilterDialog() {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val nameEt = EditText(ctx).apply { hint = "Nome (ex: AdGuard)" }
        val urlEt = EditText(ctx).apply {
            hint = "https://.../lista.txt"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        box.addView(nameEt)
        box.addView(urlEt)

        MaterialAlertDialogBuilder(ctx)
            .setTitle("Adicionar assinatura")
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val sub = FilterSubscriptionManager.addCustom(ctx, nameEt.text.toString(), urlEt.text.toString())
                Toast.makeText(ctx, if (sub != null) "Lista adicionada" else "URL HTTPS invalida ou duplicada", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showUserScriptsDialog() {
        val ctx = requireContext()
        val scripts = UserScriptStore.list(ctx)
        val labels = if (scripts.isEmpty()) arrayOf(getString(R.string.no_scripts)) else scripts.map {
            "[${if (it.enabled) "ON" else "OFF"}] ${it.name} (${it.matchPattern})"
        }.toTypedArray()

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.pref_userscripts)
            .setItems(labels) { _, idx ->
                if (scripts.isEmpty()) return@setItems
                val s = scripts[idx]
                MaterialAlertDialogBuilder(ctx)
                    .setTitle(s.name)
                    .setItems(arrayOf(if (s.enabled) "Desativar" else "Ativar", "Editar", "Excluir")) { _, action ->
                        when (action) {
                            0 -> UserScriptStore.toggle(ctx, s.id, !s.enabled)
                            1 -> showEditScriptDialog(s)
                            2 -> UserScriptStore.delete(ctx, s.id)
                        }
                    }
                    .show()
            }
            .setPositiveButton("Novo script") { _, _ -> showEditScriptDialog(null) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun showEditScriptDialog(existing: UserScript?) {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val nameEt = EditText(ctx).apply { hint = "Nome"; setText(existing?.name.orEmpty()) }
        val matchEt = EditText(ctx).apply { hint = "Host (ex: *.youtube.com ou *)"; setText(existing?.matchPattern ?: "*") }
        val codeEt = EditText(ctx).apply {
            hint = "Codigo JavaScript"
            minLines = 4
            setText(existing?.code.orEmpty())
        }
        box.addView(nameEt); box.addView(matchEt); box.addView(codeEt)

        MaterialAlertDialogBuilder(ctx)
            .setTitle(if (existing == null) "Novo script" else "Editar script")
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                val code = codeEt.text.toString()
                if (code.isBlank()) return@setPositiveButton
                val s = (existing ?: UserScript(name = "", matchPattern = "*", code = "")).copy(
                    name = nameEt.text.toString(),
                    matchPattern = matchEt.text.toString(),
                    code = code
                )
                UserScriptStore.save(ctx, s)
                Toast.makeText(ctx, "Script salvo", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showWebDavDialog() {
        val ctx = requireContext()
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val urlEt = EditText(ctx).apply {
            hint = "https://servidor/atlas-backup.json"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setText(AppSettings.webdavUrl(ctx))
        }
        val userEt = EditText(ctx).apply {
            hint = "Usuario"
            setText(AppSettings.webdavUser(ctx))
        }
        val passEt = EditText(ctx).apply {
            hint = "Senha (nao salva no backup)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(urlEt); box.addView(userEt); box.addView(passEt)

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.pref_webdav)
            .setView(box)
            .setPositiveButton("Enviar (PUT)") { _, _ ->
                AppSettings.saveWebdavMeta(ctx, urlEt.text.toString(), userEt.text.toString())
                val cfg = WebDavConfig(urlEt.text.toString(), userEt.text.toString(), passEt.text.toString())
                BackupManager.webDavUploadAsync(ctx, cfg) { res ->
                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton("Baixar (GET)") { _, _ ->
                AppSettings.saveWebdavMeta(ctx, urlEt.text.toString(), userEt.text.toString())
                val cfg = WebDavConfig(urlEt.text.toString(), userEt.text.toString(), passEt.text.toString())
                BackupManager.webDavDownloadAsync(ctx, cfg) { res ->
                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
