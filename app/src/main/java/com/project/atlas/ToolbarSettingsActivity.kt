package com.project.atlas

import android.os.Bundle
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
    private lateinit var btnPosDefault: TextView
    private lateinit var btnPosTop: TextView
    private lateinit var btnPosBottom: TextView
    private lateinit var btnPosTwoRow: TextView
    private lateinit var btnStyleFloating: TextView
    private lateinit var btnStyleDocked: TextView
    private lateinit var btnUrlModeTitle: TextView
    private lateinit var btnUrlModeUrl: TextView
    private lateinit var btnUrlModeDomain: TextView
    private lateinit var cardHideAlways: LinearLayout
    private lateinit var cardHideScroll: LinearLayout
    private lateinit var cardHideTap: LinearLayout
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
        btnPosDefault = findViewById(R.id.btnPosDefault)
        btnPosTop = findViewById(R.id.btnPosTop)
        btnPosBottom = findViewById(R.id.btnPosBottom)
        btnPosTwoRow = findViewById(R.id.btnPosTwoRow)
        btnStyleFloating = findViewById(R.id.btnStyleFloating)
        btnStyleDocked = findViewById(R.id.btnStyleDocked)
        btnUrlModeTitle = findViewById(R.id.btnUrlModeTitle)
        btnUrlModeUrl = findViewById(R.id.btnUrlModeUrl)
        btnUrlModeDomain = findViewById(R.id.btnUrlModeDomain)
        cardHideAlways = findViewById(R.id.cardHideAlways)
        cardHideScroll = findViewById(R.id.cardHideScroll)
        cardHideTap = findViewById(R.id.cardHideTap)
        switchTabStrip = findViewById(R.id.switchTabStrip)
        switchColorMode = findViewById(R.id.switchColorMode)

        findViewById<ImageButton>(R.id.btnBackToolbar).setOnClickListener { finish() }

        btnPosDefault.setOnClickListener {
            AppSettings.setToolbarPosition(this, "default")
            if (AppSettings.tabStripEnabled(this)) AppSettings.setTabStripEnabled(this, false)
            syncUi()
        }
        btnPosTop.setOnClickListener { AppSettings.setToolbarPosition(this, "top"); syncUi() }
        btnPosBottom.setOnClickListener { AppSettings.setToolbarPosition(this, "bottom"); syncUi() }
        btnPosTwoRow.setOnClickListener {
            AppSettings.setToolbarPosition(this, "two_row")
            if (AppSettings.tabStripEnabled(this)) AppSettings.setTabStripEnabled(this, false)
            syncUi()
        }
        btnStyleFloating.setOnClickListener { AppSettings.setToolbarStyle(this, "floating"); syncUi() }
        btnStyleDocked.setOnClickListener { AppSettings.setToolbarStyle(this, "docked"); syncUi() }

        btnUrlModeTitle.setOnClickListener { AppSettings.setUrlContentMode(this, "title"); syncUi() }
        btnUrlModeUrl.setOnClickListener { AppSettings.setUrlContentMode(this, "url"); syncUi() }
        btnUrlModeDomain.setOnClickListener { AppSettings.setUrlContentMode(this, "domain"); syncUi() }

        cardHideAlways.setOnClickListener { AppSettings.setToolbarAutoHide(this, "always"); syncUi() }
        cardHideScroll.setOnClickListener { AppSettings.setToolbarAutoHide(this, "scroll"); syncUi() }
        cardHideTap.setOnClickListener { AppSettings.setToolbarAutoHide(this, "tap"); syncUi() }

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

        findViewById<TextView>(R.id.btnPickWallpaper).setOnClickListener {
            pickWallpaper.launch("image/*")
        }
        findViewById<TextView>(R.id.btnClearWallpaper).setOnClickListener {
            WallpaperManager.clear(this)
            Toast.makeText(this, "Papel de parede removido", Toast.LENGTH_SHORT).show()
        }

        syncUi()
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

            btnPosDefault.setBackgroundResource(if (pos == "default") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnPosTop.setBackgroundResource(if (pos == "top") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnPosBottom.setBackgroundResource(if (pos == "bottom") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnPosTwoRow.setBackgroundResource(if (pos == "two_row") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)

            btnStyleFloating.setBackgroundResource(if (style == "floating") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnStyleDocked.setBackgroundResource(if (style == "docked") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)

            btnUrlModeTitle.setBackgroundResource(if (urlMode == "title") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnUrlModeUrl.setBackgroundResource(if (urlMode == "url") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            btnUrlModeDomain.setBackgroundResource(if (urlMode == "domain") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)

            cardHideAlways.setBackgroundResource(if (hide == "always") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            cardHideScroll.setBackgroundResource(if (hide == "scroll") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
            cardHideTap.setBackgroundResource(if (hide == "tap") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)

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
}
