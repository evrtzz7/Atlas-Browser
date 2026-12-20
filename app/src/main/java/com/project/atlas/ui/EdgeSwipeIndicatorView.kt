package com.project.atlas.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.project.atlas.R
import kotlin.math.max
import kotlin.math.min

/**
 * Indicador flutuante circular translúcido com seta `<` ou `>` nas bordas esquerda/direita
 * da tela para feedback de gesto Edge Back/Forward (referência 01:48–01:55 do vídeo).
 *
 * Não intercepta nem consome eventos de toque; deve ficar em camada superior do
 * `rootContainer` em `activity_main.xml` com `elevation="24dp"`.
 */
class EdgeSwipeIndicatorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class Direction { BACK, FORWARD }

    private val density = resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density

    private val circleRadius = dp(22f)
    private val maxSlideInset = dp(46f)
    private val arrowHalfHeight = dp(6.5f)
    private val arrowHalfWidth = dp(4.5f)
    private val verticalMargin = dp(76f)

    private var direction: Direction = Direction.BACK
    private var progress: Float = 0f
    private var touchY: Float = -1f
    private var canNavigate: Boolean = true
    private var extraScale: Float = 1f
    private var fadeAlpha: Float = 1f

    private var activeAnimator: ValueAnimator? = null

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.1f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val arrowPath = Path()

    private val accentColor: Int by lazy {
        ContextCompat.getColor(context, R.color.accent)
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    /**
     * Atualiza posição, direção e progresso (`0f..1f`) durante o arrasto horizontal na borda.
     *
     * @param direction [Direction.BACK] para borda esquerda (`<`) ou [Direction.FORWARD] para direita (`>`).
     * @param progress progresso normalizado `0f..1f` (atinge `1f` no limiar de disparo).
     * @param touchY coordenada Y em pixels na tela/view (se `<= 0f`, usa o centro vertical).
     * @param canNavigate quando `false`, renderiza o indicador esmaecido para indicar fim do histórico.
     */
    fun updateDrag(
        direction: Direction,
        progress: Float,
        touchY: Float,
        canNavigate: Boolean = true
    ) {
        cancelAnimator()
        this.direction = direction
        this.progress = progress.coerceIn(0f, 1f)
        this.touchY = touchY
        this.canNavigate = canNavigate
        this.extraScale = 1f
        this.fadeAlpha = 1f
        if (visibility != VISIBLE) {
            visibility = VISIBLE
        }
        invalidate()
    }

    /**
     * Finaliza o arrasto animando o desaparecimento do indicador.
     *
     * @param triggered `true` executa um leve pop+fade (disparo de `goBack`/`goForward`);
     * `false` recolhe o círculo suavemente de volta à borda.
     */
    fun finishDrag(triggered: Boolean, onEnd: (() -> Unit)? = null) {
        if (visibility != VISIBLE) {
            onEnd?.invoke()
            return
        }
        cancelAnimator()
        val startProgress = progress

        activeAnimator = if (triggered) {
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 160L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val t = anim.animatedValue as Float
                    extraScale = 1f + 0.14f * t
                    fadeAlpha = 1f - t
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        activeAnimator = null
                        if (!cancelled) {
                            resetAndHide()
                            onEnd?.invoke()
                        }
                    }
                })
                start()
            }
        } else {
            ValueAnimator.ofFloat(startProgress, 0f).apply {
                duration = 180L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val p = anim.animatedValue as Float
                    progress = p
                    fadeAlpha = if (startProgress > 0f) (p / startProgress).coerceIn(0f, 1f) else 0f
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    private var cancelled = false
                    override fun onAnimationCancel(animation: Animator) {
                        cancelled = true
                    }
                    override fun onAnimationEnd(animation: Animator) {
                        activeAnimator = null
                        if (!cancelled) {
                            resetAndHide()
                            onEnd?.invoke()
                        }
                    }
                })
                start()
            }
        }
    }

    /** Esconde imediatamente sem animação (útil em `onPause` / `onDestroy` / `ACTION_CANCEL`). */
    fun hideImmediate() {
        cancelAnimator()
        resetAndHide()
    }

    private fun resetAndHide() {
        progress = 0f
        extraScale = 1f
        fadeAlpha = 1f
        visibility = GONE
    }

    private fun cancelAnimator() {
        activeAnimator?.cancel()
        activeAnimator = null
    }

    override fun onDetachedFromWindow() {
        cancelAnimator()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0 || fadeAlpha <= 0f) return

        // Curva ease-out para resposta tátil rápida no início do arrasto
        val eased = 1f - (1f - progress) * (1f - progress)
        val ready = canNavigate && progress >= 0.99f

        val cx = if (direction == Direction.BACK) {
            -circleRadius + (circleRadius + maxSlideInset) * eased
        } else {
            width + circleRadius - (circleRadius + maxSlideInset) * eased
        }

        val rawY = if (touchY > 0f) touchY else height * 0.5f
        val minY = min(verticalMargin, height * 0.45f)
        val maxY = max(height - verticalMargin, height * 0.55f)
        val cy = rawY.coerceIn(minY, maxY)

        val scale = (0.84f + 0.16f * eased + if (ready) 0.06f else 0f) * extraScale
        val r = circleRadius * scale

        val alphaFactor = fadeAlpha * (0.35f + 0.65f * eased)
        val navFactor = if (canNavigate) 1f else 0.42f

        // Sombra suave concêntrica (100% acelerada por hardware)
        val shadowAlpha = (56 * alphaFactor * navFactor).toInt().coerceIn(0, 255)
        shadowPaint.color = Color.argb(shadowAlpha, 0, 0, 0)
        canvas.drawCircle(cx, cy + dp(2f), r + dp(2.5f), shadowPaint)

        // Círculo translúcido escuro (estilo minimalista do vídeo 01:48–01:55)
        val bgBaseAlpha = if (ready) 232 else 204
        val bgAlpha = (bgBaseAlpha * alphaFactor * navFactor).toInt().coerceIn(0, 255)
        val bgRgb = if (ready) intArrayOf(36, 40, 50) else intArrayOf(24, 26, 32)
        bgPaint.color = Color.argb(bgAlpha, bgRgb[0], bgRgb[1], bgRgb[2])
        canvas.drawCircle(cx, cy, r, bgPaint)

        // Borda sutil (destaca suavemente com accent quando pronto para disparar)
        val strokeAlpha = ((if (ready) 190 else 58) * alphaFactor * navFactor).toInt().coerceIn(0, 255)
        strokePaint.color = if (ready) {
            Color.argb(strokeAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        } else {
            Color.argb(strokeAlpha, 255, 255, 255)
        }
        canvas.drawCircle(cx, cy, r, strokePaint)

        // Seta chevron `<` (voltar) ou `>` (avançar)
        val arrowAlpha = ((if (ready) 255 else 235) * alphaFactor * navFactor).toInt().coerceIn(0, 255)
        arrowPaint.color = Color.argb(arrowAlpha, 244, 246, 250)

        val aw = arrowHalfWidth * scale
        val ah = arrowHalfHeight * scale
        arrowPath.reset()
        if (direction == Direction.BACK) {
            arrowPath.moveTo(cx + aw * 0.45f, cy - ah)
            arrowPath.lineTo(cx - aw * 0.65f, cy)
            arrowPath.lineTo(cx + aw * 0.45f, cy + ah)
        } else {
            arrowPath.moveTo(cx - aw * 0.45f, cy - ah)
            arrowPath.lineTo(cx + aw * 0.65f, cy)
            arrowPath.lineTo(cx - aw * 0.45f, cy + ah)
        }
        canvas.drawPath(arrowPath, arrowPaint)
    }
}
