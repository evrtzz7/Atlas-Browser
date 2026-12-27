package com.project.atlas

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.project.atlas.core.ActionGroup
import com.project.atlas.core.ActionRegistry
import kotlin.math.abs
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Tela de Gestos (baseada em Via 7.6.1: 65602.jpg, 65604.jpg, 65606.jpg, 65608.jpg).
 * Usa fonte padrão Android e zero negrito forçado.
 */
class GesturesActivity : AppCompatActivity() {

    private lateinit var switchEdgeBackForward: SwitchCompat
    private lateinit var switchVolumeScroll: SwitchCompat
    private lateinit var videoGesturesSummary: TextView

    private lateinit var swipeLeftValue: TextView
    private lateinit var swipeRightValue: TextView
    private lateinit var swipeUpValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gestures)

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

        findViewById<ImageButton>(R.id.btnBackGestures).setOnClickListener { finish() }

        switchEdgeBackForward = findViewById(R.id.switchEdgeBackForward)
        switchVolumeScroll = findViewById(R.id.switchVolumeScroll)
        videoGesturesSummary = findViewById(R.id.videoGesturesSummary)

        swipeLeftValue = findViewById(R.id.swipeLeftValue)
        swipeRightValue = findViewById(R.id.swipeRightValue)
        swipeUpValue = findViewById(R.id.swipeUpValue)

        switchEdgeBackForward.isChecked = ActionRegistry.isEdgeBackForwardEnabled(this)
        switchEdgeBackForward.setOnCheckedChangeListener { _, checked ->
            ActionRegistry.setBool(this, ActionRegistry.KEY_EDGE_BACK_FORWARD, checked)
        }

        switchVolumeScroll.isChecked = ActionRegistry.isVolumeScrollEnabled(this)
        switchVolumeScroll.setOnCheckedChangeListener { _, checked ->
            ActionRegistry.setBool(this, ActionRegistry.KEY_VOLUME_SCROLL, checked)
        }

        findViewById<LinearLayout>(R.id.rowVideoPlayerGestures).setOnClickListener {
            showVideoPlayerGesturesDialog()
        }

        bindToolbarButton(
            findViewById(R.id.toolbarPreviewBack),
            "Botão <",
            ActionRegistry.KEY_TOOLBAR_BTN_BACK
        )
        bindToolbarButton(
            findViewById(R.id.toolbarPreviewForward),
            "Botão >",
            ActionRegistry.KEY_TOOLBAR_BTN_FORWARD
        )
        bindToolbarButton(
            findViewById(R.id.toolbarPreviewHome),
            "Botão Home",
            ActionRegistry.KEY_TOOLBAR_BTN_HOME
        )
        bindToolbarButton(
            findViewById(R.id.toolbarPreviewTabs),
            "Botão [1]",
            ActionRegistry.KEY_TOOLBAR_BTN_TABS
        )
        bindToolbarButton(
            findViewById(R.id.toolbarPreviewMenu),
            "Botão ≡",
            ActionRegistry.KEY_TOOLBAR_BTN_MENU
        )

        attachToolbarSwipePreview(findViewById(R.id.toolbarGesturePreviewBar))

        findViewById<LinearLayout>(R.id.rowSwipeLeft).setOnClickListener {
            showActionPicker("Deslizar para esquerda", ActionRegistry.KEY_SWIPE_LEFT_ACTION) {
                syncSummaries()
            }
        }
        findViewById<LinearLayout>(R.id.rowSwipeRight).setOnClickListener {
            showActionPicker("Deslizar para direita", ActionRegistry.KEY_SWIPE_RIGHT_ACTION) {
                syncSummaries()
            }
        }
        findViewById<LinearLayout>(R.id.rowSwipeUp).setOnClickListener {
            showActionPicker("Deslizar para cima", ActionRegistry.KEY_SWIPE_UP_ACTION) {
                syncSummaries()
            }
        }

        syncSummaries()
    }

    private fun bindToolbarButton(view: android.view.View, buttonTitle: String, prefKey: String) {
        view.setOnClickListener {
            showActionPicker("Selecionar ação — $buttonTitle", prefKey) { actionId ->
                Toast.makeText(
                    this,
                    "$buttonTitle: ${ActionRegistry.labelOf(actionId)}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        view.setOnLongClickListener {
            val current = ActionRegistry.getAction(this, prefKey)
            Toast.makeText(
                this,
                "$buttonTitle: ${ActionRegistry.labelOf(current)}",
                Toast.LENGTH_SHORT
            ).show()
            true
        }
    }

    private fun attachToolbarSwipePreview(bar: LinearLayout) {
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = false
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                val threshold = dp(40)
                return when {
                    abs(dx) > abs(dy) && dx < -threshold -> {
                        showActionPicker("Deslizar para esquerda", ActionRegistry.KEY_SWIPE_LEFT_ACTION) {
                            syncSummaries()
                        }
                        true
                    }
                    abs(dx) > abs(dy) && dx > threshold -> {
                        showActionPicker("Deslizar para direita", ActionRegistry.KEY_SWIPE_RIGHT_ACTION) {
                            syncSummaries()
                        }
                        true
                    }
                    abs(dy) > abs(dx) && dy < -threshold -> {
                        showActionPicker("Deslizar para cima", ActionRegistry.KEY_SWIPE_UP_ACTION) {
                            syncSummaries()
                        }
                        true
                    }
                    else -> false
                }
            }
        })
        bar.setOnTouchListener { _, event ->
            detector.onTouchEvent(event)
            false
        }
    }

    private fun syncSummaries() {
        val master = ActionRegistry.isVideoGesturesEnabled(this)
        val activeCount = listOf(
            ActionRegistry.isVideoSwipeSeekEnabled(this),
            ActionRegistry.isVideoHoldSpeedEnabled(this),
            ActionRegistry.isVideoAdjustVolumeEnabled(this),
            ActionRegistry.isVideoAdjustBrightnessEnabled(this)
        ).count { it }
        videoGesturesSummary.text = if (master) {
            "Ativado ($activeCount de 4 gestos ativos)"
        } else {
            "Desativado"
        }

        swipeLeftValue.text = ActionRegistry.labelOf(
            ActionRegistry.getAction(this, ActionRegistry.KEY_SWIPE_LEFT_ACTION)
        )
        swipeRightValue.text = ActionRegistry.labelOf(
            ActionRegistry.getAction(this, ActionRegistry.KEY_SWIPE_RIGHT_ACTION)
        )
        swipeUpValue.text = ActionRegistry.labelOf(
            ActionRegistry.getAction(this, ActionRegistry.KEY_SWIPE_UP_ACTION)
        )
    }

    /**
     * Diálogo baseado no print 65604.jpg ("Video player gestures").
     */
    private fun showVideoPlayerGesturesDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val masterSwitch = createSwitchRow(
            container = container,
            title = "Ativar gestos do player de vídeo",
            subtitle = "Permitir deslizar para ajustar o progresso do vídeo, brilho da tela e o volume do dispositivo ao reproduzir o vídeo em tela cheia, se possível",
            checked = ActionRegistry.isVideoGesturesEnabled(this)
        ) { checked ->
            ActionRegistry.setBool(this, ActionRegistry.KEY_VIDEO_GESTURES_ENABLED, checked)
        }

        val header = TextView(this).apply {
            text = "Gestos"
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, R.color.accent))
            setPadding(0, dp(16), 0, dp(6))
        }
        container.addView(header)

        val subRows = mutableListOf<LinearLayout>()
        val subSwitches = mutableListOf<SwitchCompat>()

        fun addSubToggle(title: String, key: String, defaultValue: Boolean) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            val label = TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val sw = SwitchCompat(this).apply {
                isChecked = ActionRegistry.getBool(this@GesturesActivity, key, defaultValue)
                setOnCheckedChangeListener { _, checked ->
                    ActionRegistry.setBool(this@GesturesActivity, key, checked)
                }
            }
            row.setOnClickListener {
                if (sw.isEnabled) sw.isChecked = !sw.isChecked
            }
            row.addView(label)
            row.addView(sw)
            container.addView(row)
            subRows.add(row)
            subSwitches.add(sw)
        }

        addSubToggle("Deslizar para avançar/voltar", ActionRegistry.KEY_VIDEO_SWIPE_SEEK, false)
        addSubToggle("Segurar para acelerar", ActionRegistry.KEY_VIDEO_HOLD_SPEED, false)
        addSubToggle("Ajustar volume", ActionRegistry.KEY_VIDEO_ADJUST_VOLUME, false)
        addSubToggle("Ajustar brilho", ActionRegistry.KEY_VIDEO_ADJUST_BRIGHTNESS, false)

        fun applyMasterState(enabled: Boolean) {
            header.alpha = if (enabled) 1f else 0.45f
            subRows.forEach { it.alpha = if (enabled) 1f else 0.45f }
            subSwitches.forEach { it.isEnabled = enabled }
        }

        applyMasterState(masterSwitch.isChecked)
        masterSwitch.setOnCheckedChangeListener { _, checked ->
            ActionRegistry.setBool(this, ActionRegistry.KEY_VIDEO_GESTURES_ENABLED, checked)
            applyMasterState(checked)
        }

        val scroll = ScrollView(this).apply { addView(container) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Gestos do reprodutor de vídeo")
            .setView(scroll)
            .setPositiveButton("Fechar") { _, _ -> syncSummaries() }
            .setOnDismissListener { syncSummaries() }
            .show()
    }

    private fun createSwitchRow(
        container: LinearLayout,
        title: String,
        subtitle: String?,
        checked: Boolean,
        onChanged: (Boolean) -> Unit
    ): SwitchCompat {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
        })
        if (!subtitle.isNullOrBlank()) {
            textCol.addView(TextView(this).apply {
                text = subtitle
                textSize = 13f
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                setPadding(0, dp(2), 0, 0)
            })
        }
        val sw = SwitchCompat(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }
        row.setOnClickListener { sw.isChecked = !sw.isChecked }
        row.addView(textCol)
        row.addView(sw)
        container.addView(row)
        return sw
    }

    /**
     * Seletor "Selecionar ação" agrupado exatamente como 65606.jpg e 65608.jpg.
     */
    private fun showActionPicker(
        dialogTitle: String,
        prefKey: String,
        onSelected: (String) -> Unit
    ) {
        val currentId = ActionRegistry.getAction(this, prefKey)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        val scroll = ScrollView(this).apply { addView(container) }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(dialogTitle)
            .setView(scroll)
            .setNegativeButton("Cancelar", null)
            .create()

        val textPrimary = ContextCompat.getColor(this, R.color.text_primary)
        val accent = ContextCompat.getColor(this, R.color.accent)
        val iconTint = ContextCompat.getColor(this, R.color.icon_tint)

        ActionRegistry.grouped().forEach { (group, actions) ->
            if (group != ActionGroup.NONE && group.label.isNotEmpty()) {
                val header = TextView(this).apply {
                    text = group.label
                    textSize = 13f
                    setTextColor(accent)
                    setPadding(dp(16), dp(16), dp(16), dp(6))
                }
                container.addView(header)
            }

            actions.forEach { action ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(48)
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    isClickable = true
                    isFocusable = true
                    val tv = android.util.TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                    setBackgroundResource(tv.resourceId)
                }

                if (action.iconRes != 0) {
                    val icon = ImageView(this).apply {
                        setImageResource(action.iconRes)
                        imageTintList = ColorStateList.valueOf(iconTint)
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                            marginEnd = dp(16)
                        }
                    }
                    row.addView(icon)
                } else {
                    row.addView(FrameLayout(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                            marginEnd = dp(16)
                        }
                    })
                }

                val label = TextView(this).apply {
                    text = action.label
                    textSize = 15f
                    setTextColor(textPrimary)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                row.addView(label)

                val radio = RadioButton(this).apply {
                    isChecked = action.id == currentId
                    isClickable = false
                    isFocusable = false
                }
                row.addView(radio)

                row.setOnClickListener {
                    ActionRegistry.setAction(this, prefKey, action.id)
                    onSelected(action.id)
                    dialog.dismiss()
                }
                container.addView(row)
            }
        }

        dialog.show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
