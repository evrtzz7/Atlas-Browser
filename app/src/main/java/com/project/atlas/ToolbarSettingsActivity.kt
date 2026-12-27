package com.project.atlas

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.project.atlas.data.AppSettings
import com.project.atlas.ui.ToolbarPreviewView
import com.project.atlas.ui.WallpaperManager

class ToolbarSettingsActivity : AppCompatActivity() {

    private lateinit var preview: ToolbarPreviewView
    private lateinit var valToolbarPosition: TextView
    private lateinit var valToolbarAutoHide: TextView
    private lateinit var valUrlContentMode: TextView
    private lateinit var switchTabStrip: SwitchCompat
    private lateinit var switchColorMode: SwitchCompat
    private var syncingUi = false

    private val pickWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val ok = WallpaperManager.saveFromUri(this, uri)
            Toast.makeText(
                this,
                if (ok) "Papel de parede atualizado!" else "Falha ao carregar imagem",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_toolbar_settings)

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

        preview = findViewById(R.id.toolbarPreview)
        valToolbarPosition = findViewById(R.id.valToolbarPosition)
        valToolbarAutoHide = findViewById(R.id.valToolbarAutoHide)
        valUrlContentMode = findViewById(R.id.valUrlContentMode)
        switchTabStrip = findViewById(R.id.switchTabStrip)
        switchColorMode = findViewById(R.id.switchColorMode)

        findViewById<ImageButton>(R.id.btnBackToolbar).setOnClickListener { finish() }

        findViewById<LinearLayout>(R.id.rowToolbarPosition).setOnClickListener {
            showPositionDialog()
        }
        findViewById<LinearLayout>(R.id.rowToolbarAutoHide).setOnClickListener {
            showAutoHideDialog()
        }
        findViewById<LinearLayout>(R.id.rowTabStrip).setOnClickListener {
            switchTabStrip.isChecked = !switchTabStrip.isChecked
        }
        findViewById<LinearLayout>(R.id.rowUrlContentMode).setOnClickListener {
            showUrlContentDialog()
        }
        findViewById<LinearLayout>(R.id.rowColorMode).setOnClickListener {
            switchColorMode.isChecked = !switchColorMode.isChecked
        }
        findViewById<LinearLayout>(R.id.rowWallpaper).setOnClickListener {
            showWallpaperDialog()
        }

        switchTabStrip.setOnCheckedChangeListener { _, checked ->
            if (syncingUi) return@setOnCheckedChangeListener
            val pos = AppSettings.toolbarPosition(this)
            if (checked && (pos == "default" || pos == "two_row")) {
                syncUi()
                promptPositionForTabStrip()
                return@setOnCheckedChangeListener
            }
            AppSettings.setTabStripEnabled(this, checked)
            syncUi()
        }

        switchColorMode.setOnCheckedChangeListener { _, checked ->
            if (syncingUi) return@setOnCheckedChangeListener
            AppSettings.setColorMode(this, checked)
            syncUi()
        }

        syncUi()
    }

    private fun showPositionDialog() {
        val values = arrayOf("default", "top", "bottom", "two_row")
        val labels = arrayOf(
            getString(R.string.pos_default),
            getString(R.string.pos_top),
            getString(R.string.pos_bottom),
            getString(R.string.pos_two_row)
        )
        val currentIdx = values.indexOf(AppSettings.toolbarPosition(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.toolbar_position)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = values[which]
                AppSettings.setToolbarPosition(this, chosen)
                if ((chosen == "default" || chosen == "two_row") && AppSettings.tabStripEnabled(this)) {
                    AppSettings.setTabStripEnabled(this, false)
                }
                syncUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showAutoHideDialog() {
        val current = AppSettings.toolbarAutoHide(this)
        val options = listOf(
            Triple("always", getString(R.string.always_show), R.drawable.bg_card_selected),
            Triple("scroll", getString(R.string.scroll_hide), R.drawable.bg_card_tonal),
            Triple("tap", getString(R.string.tap_hide), R.drawable.bg_card_tonal)
        )
        val pad = (16 * resources.displayMetrics.density).toInt()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad, pad, pad, pad)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.toolbar_autohide)
            .setView(row)
            .setNegativeButton(R.string.cancel, null)
            .create()

        options.forEach { (value, label, _) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(12), dp(6), dp(12))
                setBackgroundResource(if (current == value) R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
                layoutParams = LinearLayout.LayoutParams(0, dp(104), 1f).apply {
                    marginStart = dp(4)
                    marginEnd = dp(4)
                }
                setOnClickListener {
                    AppSettings.setToolbarAutoHide(this@ToolbarSettingsActivity, value)
                    syncUi()
                    dialog.dismiss()
                }
            }
            card.addView(View(this).apply {
                setBackgroundResource(R.drawable.bg_tab_box)
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(42))
            })
            card.addView(TextView(this).apply {
                text = label
                textSize = 10.5f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.text_primary))
                setPadding(0, dp(6), 0, 0)
                maxLines = 2
            })
            row.addView(card)
        }
        dialog.show()
    }

    private fun showUrlContentDialog() {
        val values = arrayOf("title", "url", "domain")
        val labels = arrayOf(
            getString(R.string.url_mode_title),
            getString(R.string.url_mode_url),
            getString(R.string.url_mode_domain)
        )
        val currentIdx = values.indexOf(AppSettings.urlContentMode(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.url_bar_content)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                AppSettings.setUrlContentMode(this, values[which])
                syncUi()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showWallpaperDialog() {
        val items = arrayOf("Escolher imagem", "Remover papel de parede")
        MaterialAlertDialogBuilder(this)
            .setTitle("Papel de parede da página inicial")
            .setItems(items) { _, which ->
                if (which == 0) {
                    pickWallpaper.launch("image/*")
                } else {
                    WallpaperManager.clear(this)
                    Toast.makeText(this, "Papel de parede removido", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun promptPositionForTabStrip() {
        val options = arrayOf(getString(R.string.pos_top), getString(R.string.pos_bottom))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.enable_tab_strip)
            .setMessage("Para usar a barra de abas, escolha a posição da barra de ferramentas.")
            .setItems(options) { _, which ->
                AppSettings.setToolbarPosition(this, if (which == 0) "top" else "bottom")
                AppSettings.setTabStripEnabled(this, true)
                syncUi()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> syncUi() }
            .setOnCancelListener { syncUi() }
            .show()
    }

    private fun syncUi() {
        syncingUi = true
        try {
            val pos = AppSettings.toolbarPosition(this)
            val style = AppSettings.toolbarStyle(this)
            val urlMode = AppSettings.urlContentMode(this)
            val hide = AppSettings.toolbarAutoHide(this)
            val strip = AppSettings.tabStripEnabled(this)
            val color = AppSettings.colorMode(this)

            valToolbarPosition.text = when (pos) {
                "default" -> getString(R.string.pos_default)
                "top" -> getString(R.string.pos_top)
                "two_row" -> getString(R.string.pos_two_row)
                else -> getString(R.string.pos_bottom)
            }
            valToolbarAutoHide.text = when (hide) {
                "scroll" -> getString(R.string.scroll_hide)
                "tap" -> getString(R.string.tap_hide)
                else -> getString(R.string.always_show)
            }
            valUrlContentMode.text = when (urlMode) {
                "title" -> getString(R.string.url_mode_title)
                "url" -> getString(R.string.url_mode_url)
                else -> getString(R.string.url_mode_domain)
            }

            if (switchTabStrip.isChecked != strip) switchTabStrip.isChecked = strip
            if (switchColorMode.isChecked != color) switchColorMode.isChecked = color

            preview.position = pos
            preview.isFloating = style == "floating"
            preview.autoHideMode = hide
            preview.colorMode = color
            preview.tabStripEnabled = strip
            preview.urlContentMode = urlMode
        } finally {
            syncingUi = false
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
