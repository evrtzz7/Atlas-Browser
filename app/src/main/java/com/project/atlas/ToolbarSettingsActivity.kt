package com.project.atlas

import android.os.Bundle
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.project.atlas.data.AppSettings
import com.project.atlas.ui.ToolbarPreviewView
import com.project.atlas.ui.WallpaperManager

class ToolbarSettingsActivity : AppCompatActivity() {

    private lateinit var preview: ToolbarPreviewView
    private lateinit var btnPosBottom: TextView
    private lateinit var btnPosTop: TextView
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

    private val pickWallpaper = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val ok = WallpaperManager.saveFromUri(this, uri)
            Toast.makeText(
                this,
                if (ok) "Wallpaper atualizado!" else "Falha ao carregar imagem",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_toolbar_settings)

        preview = findViewById(R.id.toolbarPreview)
        btnPosBottom = findViewById(R.id.btnPosBottom)
        btnPosTop = findViewById(R.id.btnPosTop)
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

        btnPosBottom.setOnClickListener { AppSettings.setToolbarPosition(this, "bottom"); syncUi() }
        btnPosTop.setOnClickListener { AppSettings.setToolbarPosition(this, "top"); syncUi() }
        btnStyleFloating.setOnClickListener { AppSettings.setToolbarStyle(this, "floating"); syncUi() }
        btnStyleDocked.setOnClickListener { AppSettings.setToolbarStyle(this, "docked"); syncUi() }

        btnUrlModeTitle.setOnClickListener { AppSettings.setUrlContentMode(this, "title"); syncUi() }
        btnUrlModeUrl.setOnClickListener { AppSettings.setUrlContentMode(this, "url"); syncUi() }
        btnUrlModeDomain.setOnClickListener { AppSettings.setUrlContentMode(this, "domain"); syncUi() }

        cardHideAlways.setOnClickListener { AppSettings.setToolbarAutoHide(this, "always"); syncUi() }
        cardHideScroll.setOnClickListener { AppSettings.setToolbarAutoHide(this, "scroll"); syncUi() }
        cardHideTap.setOnClickListener { AppSettings.setToolbarAutoHide(this, "tap"); syncUi() }

        switchTabStrip.setOnCheckedChangeListener { _, checked ->
            AppSettings.setTabStripEnabled(this, checked)
        }
        switchColorMode.setOnCheckedChangeListener { _, checked ->
            AppSettings.setColorMode(this, checked)
            syncUi()
        }

        findViewById<TextView>(R.id.btnPickWallpaper).setOnClickListener {
            pickWallpaper.launch("image/*")
        }
        findViewById<TextView>(R.id.btnClearWallpaper).setOnClickListener {
            WallpaperManager.clear(this)
            Toast.makeText(this, "Wallpaper removido", Toast.LENGTH_SHORT).show()
        }

        syncUi()
    }

    private fun syncUi() {
        val pos = AppSettings.toolbarPosition(this)
        val style = AppSettings.toolbarStyle(this)
        val urlMode = AppSettings.urlContentMode(this)
        val hide = AppSettings.toolbarAutoHide(this)
        val strip = AppSettings.tabStripEnabled(this)
        val color = AppSettings.colorMode(this)

        btnPosBottom.setBackgroundResource(if (pos == "bottom") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)
        btnPosTop.setBackgroundResource(if (pos == "top") R.drawable.bg_card_selected else R.drawable.bg_card_tonal)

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

        preview.isTop = pos == "top"
        preview.isFloating = style == "floating"
        preview.autoHideMode = hide
        preview.colorMode = color
    }
}
