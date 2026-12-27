package com.project.atlas.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.project.atlas.R

class ToolbarPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var position: String = "bottom"
        set(value) { field = value; invalidate() }

    var isTop: Boolean = false
        set(value) {
            field = value
            position = if (value) "top" else "bottom"
        }

    var isFloating: Boolean = true
        set(value) { field = value; invalidate() }

    var autoHideMode: String = "always"
        set(value) { field = value; invalidate() }

    var colorMode: Boolean = false
        set(value) { field = value; invalidate() }

    var tabStripEnabled: Boolean = false
        set(value) { field = value; invalidate() }

    var urlContentMode: String = "domain"
        set(value) { field = value; invalidate() }

    private val rect = RectF()
    private val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 22f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = w * 0.08f
        val padY = h * 0.10f

        phonePaint.color = ContextCompat.getColor(context, R.color.bg_primary)
        strokePaint.color = ContextCompat.getColor(context, R.color.divider_soft)
        linePaint.color = ContextCompat.getColor(context, R.color.divider_soft)

        rect.set(padX, padY, w - padX, h - padY)
        canvas.drawRoundRect(rect, 28f, 28f, phonePaint)
        canvas.drawRoundRect(rect, 28f, 28f, strokePaint)

        val effectivePos = position
        val isTwoRow = effectivePos == "two_row"
        val barAtTop = effectivePos == "top"
        val barH = 52f
        val stripH = 26f
        val margin = if (isFloating && !isTwoRow) 14f else 0f
        val barRadius = if (isFloating && !isTwoRow) 24f else 0f

        barPaint.color = if (colorMode) {
            Color.parseColor("#2A4B7C")
        } else {
            ContextCompat.getColor(context, R.color.surface_elevated)
        }
        pillPaint.color = if (colorMode) Color.argb(60, 255, 255, 255) else ContextCompat.getColor(context, R.color.address_bg)
        chipPaint.color = if (colorMode) Color.argb(45, 255, 255, 255) else ContextCompat.getColor(context, R.color.address_bg)
        textPaint.color = if (colorMode) Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary)

        val urlSample = when (urlContentMode) {
            "title" -> "Título da página"
            "url" -> "https://atlas.dev/..."
            else -> "atlas.dev"
        }

        // Fake page content lines adjusted for toolbar placement
        val lineTop = when {
            isTwoRow -> rect.top + barH + 34f
            barAtTop && tabStripEnabled -> rect.top + barH + stripH + margin + 28f
            barAtTop -> rect.top + barH + margin + 32f
            else -> rect.top + 36f
        }
        canvas.drawRoundRect(RectF(rect.left + 28f, lineTop, rect.right - 120f, lineTop + 14f), 7f, 7f, linePaint)
        canvas.drawRoundRect(RectF(rect.left + 28f, lineTop + 26f, rect.right - 64f, lineTop + 40f), 7f, 7f, linePaint)
        if (lineTop + 68f < rect.bottom - barH - 20f) {
            canvas.drawRoundRect(RectF(rect.left + 28f, lineTop + 52f, rect.right - 150f, lineTop + 66f), 7f, 7f, linePaint)
        }

        // Helper for drawing a small tab strip
        fun drawTabStrip(topY: Float) {
            val stripRect = RectF(rect.left + 12f, topY, rect.right - 12f, topY + stripH)
            val tab1 = RectF(stripRect.left, stripRect.top + 2f, stripRect.left + 110f, stripRect.bottom - 2f)
            val tab2 = RectF(tab1.right + 8f, stripRect.top + 2f, tab1.right + 118f, stripRect.bottom - 2f)
            canvas.drawRoundRect(tab1, 8f, 8f, barPaint)
            canvas.drawRoundRect(tab1, 8f, 8f, strokePaint)
            canvas.drawRoundRect(tab2, 8f, 8f, chipPaint)
            val oldSize = textPaint.textSize
            textPaint.textSize = 15f
            canvas.drawText("Aba 1", tab1.left + 14f, tab1.centerY() + 5f, textPaint)
            canvas.drawText("Aba 2", tab2.left + 14f, tab2.centerY() + 5f, textPaint)
            textPaint.textSize = oldSize
        }

        if (isTwoRow) {
            // Top URL bar
            val topBar = RectF(rect.left, rect.top, rect.right, rect.top + barH)
            canvas.drawRect(topBar, barPaint)
            canvas.drawLine(topBar.left, topBar.bottom, topBar.right, topBar.bottom, strokePaint)
            val pill = RectF(topBar.left + 18f, topBar.top + 9f, topBar.right - 18f, topBar.bottom - 9f)
            canvas.drawRoundRect(pill, 16f, 16f, pillPaint)
            canvas.drawText(urlSample, pill.left + 18f, pill.centerY() + 7f, textPaint)

            // Bottom 5-icon navigation bar
            val botBar = RectF(rect.left, rect.bottom - barH, rect.right, rect.bottom)
            canvas.drawRect(botBar, barPaint)
            canvas.drawLine(botBar.left, botBar.top, botBar.right, botBar.top, strokePaint)
            val step = botBar.width() / 5f
            for (i in 0 until 5) {
                val cx = botBar.left + step * i + step / 2f
                val cy = botBar.centerY()
                if (i == 3) {
                    canvas.drawRoundRect(RectF(cx - 10f, cy - 10f, cx + 10f, cy + 10f), 4f, 4f, strokePaint)
                } else {
                    canvas.drawCircle(cx, cy, 7f, textPaint)
                }
            }
        } else {
            val barTop = if (barAtTop) rect.top + margin else rect.bottom - barH - margin
            val barRect = RectF(rect.left + margin, barTop, rect.right - margin, barTop + barH)

            if (tabStripEnabled) {
                val stripY = if (barAtTop) barRect.bottom + 6f else barRect.top - stripH - 6f
                drawTabStrip(stripY)
            }

            canvas.drawRoundRect(barRect, barRadius, barRadius, barPaint)
            canvas.drawRoundRect(barRect, barRadius, barRadius, strokePaint)

            val pill = RectF(barRect.left + 14f, barRect.top + 9f, barRect.right - 108f, barRect.bottom - 9f)
            canvas.drawRoundRect(pill, 16f, 16f, pillPaint)
            canvas.drawText(urlSample, pill.left + 16f, pill.centerY() + 7f, textPaint)

            // Tabs box + menu icon
            val box = RectF(barRect.right - 90f, barRect.centerY() - 11f, barRect.right - 68f, barRect.centerY() + 11f)
            canvas.drawRoundRect(box, 5f, 5f, strokePaint)
            val menuX = barRect.right - 44f
            canvas.drawLine(menuX, barRect.centerY() - 7f, menuX + 18f, barRect.centerY() - 7f, textPaint)
            canvas.drawLine(menuX, barRect.centerY(), menuX + 18f, barRect.centerY(), textPaint)
            canvas.drawLine(menuX, barRect.centerY() + 7f, menuX + 12f, barRect.centerY() + 7f, textPaint)
        }

        // Small auto-hide indicator dot on the right edge
        if (autoHideMode != "always") {
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ContextCompat.getColor(context, R.color.accent)
            }
            canvas.drawCircle(rect.right - 18f, rect.centerY(), 5f, badgePaint)
        }
    }
}
