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

    var isTop: Boolean = false
        set(value) { field = value; invalidate() }

    var isFloating: Boolean = true
        set(value) { field = value; invalidate() }

    var autoHideMode: String = "always"
        set(value) { field = value; invalidate() }

    var colorMode: Boolean = false
        set(value) { field = value; invalidate() }

    private val rect = RectF()
    private val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 24f
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val padX = w * 0.08f
        val padY = h * 0.12f

        phonePaint.color = ContextCompat.getColor(context, R.color.bg_primary)
        strokePaint.color = ContextCompat.getColor(context, R.color.divider_soft)
        rect.set(padX, padY, w - padX, h - padY)
        canvas.drawRoundRect(rect, 28f, 28f, phonePaint)
        canvas.drawRoundRect(rect, 28f, 28f, strokePaint)

        // Fake page lines
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.divider_soft)
        }
        val lineTop = if (isTop) rect.top + 110f else rect.top + 38f
        canvas.drawRoundRect(RectF(rect.left + 32f, lineTop, rect.right - 120f, lineTop + 14f), 7f, 7f, linePaint)
        canvas.drawRoundRect(RectF(rect.left + 32f, lineTop + 28f, rect.right - 64f, lineTop + 42f), 7f, 7f, linePaint)

        // Toolbar preview
        val barH = 56f
        val margin = if (isFloating) 18f else 0f
        val barTop = if (isTop) rect.top + margin else rect.bottom - barH - margin
        val barRect = RectF(rect.left + margin, barTop, rect.right - margin, barTop + barH)

        barPaint.color = if (colorMode) {
            Color.parseColor("#2A4B7C")
        } else {
            ContextCompat.getColor(context, R.color.surface_elevated)
        }
        val barRadius = if (isFloating) 28f else 0f
        canvas.drawRoundRect(barRect, barRadius, barRadius, barPaint)
        canvas.drawRoundRect(barRect, barRadius, barRadius, strokePaint)

        pillPaint.color = if (colorMode) Color.argb(60, 255, 255, 255) else ContextCompat.getColor(context, R.color.address_bg)
        val pill = RectF(barRect.left + 16f, barRect.top + 10f, barRect.right - 110f, barRect.bottom - 10f)
        canvas.drawRoundRect(pill, 18f, 18f, pillPaint)

        textPaint.color = if (colorMode) Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary)
        canvas.drawText("Página da web", pill.left + 20f, pill.centerY() + 8f, textPaint)

        // Small tabs box + menu icon
        val box = RectF(barRect.right - 92f, barRect.centerY() - 12f, barRect.right - 68f, barRect.centerY() + 12f)
        canvas.drawRoundRect(box, 5f, 5f, strokePaint)
        val menuX = barRect.right - 46f
        canvas.drawLine(menuX, barRect.centerY() - 8f, menuX + 20f, barRect.centerY() - 8f, textPaint)
        canvas.drawLine(menuX, barRect.centerY(), menuX + 20f, barRect.centerY(), textPaint)
        canvas.drawLine(menuX, barRect.centerY() + 8f, menuX + 12f, barRect.centerY() + 8f, textPaint)
    }
}
