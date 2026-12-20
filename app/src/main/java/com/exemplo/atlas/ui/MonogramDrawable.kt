package com.exemplo.atlas.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.abs

class MonogramDrawable(
    private val letter: String,
    private val seed: String,
    private val darkMode: Boolean,
    private val overWallpaper: Boolean = false,
    private val radiusPct: Int = 28,
    private val transparentBg: Boolean = false
) : Drawable() {

    private val rect = RectF()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    init {
        val base = PALETTE[abs(seed.hashCode()) % PALETTE.size]
        fillPaint.color = when {
            transparentBg -> Color.TRANSPARENT
            overWallpaper -> Color.argb(if (darkMode) 76 else 185, Color.red(base), Color.green(base), Color.blue(base))
            else -> Color.argb(if (darkMode) 52 else 36, Color.red(base), Color.green(base), Color.blue(base))
        }
        strokePaint.color = when {
            transparentBg -> Color.TRANSPARENT
            darkMode || overWallpaper -> Color.argb(42, 255, 255, 255)
            else -> Color.argb(24, 0, 0, 0)
        }
        textPaint.color = if (overWallpaper || darkMode) Color.WHITE else base
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val pad = 1f
        rect.set(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad)
        val radius = rect.width() * (radiusPct.coerceIn(0, 100) / 200f)
        if (!transparentBg) {
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rect, radius, radius, strokePaint)
        }

        textPaint.textSize = rect.height() * (if (transparentBg) 0.50f else 0.44f)
        val fm = textPaint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        val label = letter.trim().take(1).uppercase().ifEmpty { "•" }
        canvas.drawText(label, rect.centerX(), baseline, textPaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private val PALETTE = intArrayOf(
            Color.parseColor("#4F7CFF"),
            Color.parseColor("#7C6CF6"),
            Color.parseColor("#2E9E8F"),
            Color.parseColor("#D97A3E"),
            Color.parseColor("#C95D7E"),
            Color.parseColor("#5486A8"),
            Color.parseColor("#6E8B4B")
        )
    }
}
