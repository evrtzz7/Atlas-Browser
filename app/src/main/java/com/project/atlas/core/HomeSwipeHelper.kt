package com.project.atlas.core

import android.content.Context
import android.graphics.Rect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.project.atlas.ui.EdgeSwipeIndicatorView
import kotlin.math.abs

/**
 * Helper central de gestos de navegação e Home (00:03–00:08, 00:40–00:44 e 01:46–01:55):
 * 1. **Swipe para cima** na área da Home -> `onOpenOmnibox()`
 * 2. **Swipe para baixo** na `omniboxOverlay` -> `onCloseOmnibox()`
 * 3. **Edge swipe** na borda esquerda/direita (`<= 28dp`) -> `onGoBack()` / `onGoForward()`,
 *    respeitando `ActionRegistry.isEdgeBackForwardEnabled(context)` e com feedback visual
 *    em [EdgeSwipeIndicatorView].
 *
 * Projetado para coexistir sem conflito com:
 * - Scroll vertical da WebView (aborta tracking horizontal se `|dy| > |dx| * 1.15f`).
 * - Swipe horizontal/vertical na `unifiedBar` (ignora toques iniciados dentro de `barView`).
 * - Multi-touch / pinch-to-zoom (cancela ao detectar segundo dedo `ACTION_POINTER_DOWN`).
 */
class HomeSwipeHelper(
    private val context: Context,
    private val indicator: EdgeSwipeIndicatorView,
    private val excludeBarView: () -> View?,
    private val isFullscreen: () -> Boolean,
    private val isHomeVisible: () -> Boolean,
    private val isOmniboxOpen: () -> Boolean,
    private val isAppearanceEditorOpen: () -> Boolean,
    private val canGoBack: () -> Boolean,
    private val canGoForward: () -> Boolean,
    private val onOpenOmnibox: () -> Unit,
    private val onCloseOmnibox: () -> Unit,
    private val onGoBack: () -> Unit,
    private val onGoForward: () -> Unit
) {

    private enum class Mode {
        NONE,
        EDGE_BACK,
        EDGE_FORWARD,
        HOME_SWIPE_UP,
        OMNIBOX_SWIPE_DOWN
    }

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val edgeZonePx = dp(28f)
    private val edgeTriggerDistancePx = dp(72f)
    private val edgeFlingVelocityPx = dp(650f)
    private val homeSwipeUpThresholdPx = dp(56f)
    private val omniboxDismissThresholdPx = dp(48f)
    private val verticalFlingVelocityPx = dp(700f)

    private val barRect = Rect()
    private var velocityTracker: VelocityTracker? = null

    private var mode: Mode = Mode.NONE
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var startX: Float = 0f
    private var startY: Float = 0f
    private var locked: Boolean = false
    private var consumed: Boolean = false
    private var readyHapticFired: Boolean = false
    private var lastEdgeProgress: Float = 0f

    private fun dp(value: Float): Float = value * density

    /**
     * Deve ser chamado em `MainActivity.dispatchTouchEvent(ev)` APÓS o bloco de swipe da
     * `unifiedBar` (quando a barra não consumiu o evento).
     *
     * @param dispatchCancel callback para enviar um `MotionEvent.ACTION_CANCEL` aos filhos
     * (`super.dispatchTouchEvent(cancel)`) quando este helper assume o gesto.
     * @return `true` se o evento foi consumido por este helper.
     */
    fun onDispatchTouchEvent(
        ev: MotionEvent,
        dispatchCancel: (MotionEvent) -> Unit
    ): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetTracking(hideIndicator = false)
                activePointerId = ev.getPointerId(0)
                startX = ev.rawX
                startY = ev.rawY

                // 1) Omnibox aberta: permite swipe para baixo para fechar teclado + omnibox
                if (isOmniboxOpen()) {
                    mode = Mode.OMNIBOX_SWIPE_DOWN
                    obtainVelocityTracker(ev)
                    return false
                }

                // Não interfere em fullscreen, editor de aparência ou gestos iniciados na barra
                if (isFullscreen() || isAppearanceEditorOpen() || isTouchInsideBar(ev.rawX, ev.rawY)) {
                    return false
                }

                val screenWidth = context.resources.displayMetrics.widthPixels.toFloat()
                val edgeEnabled = ActionRegistry.isEdgeBackForwardEnabled(context)

                // 2) Edge swipe na borda esquerda/direita (<= 28dp)
                if (edgeEnabled && startX <= edgeZonePx) {
                    mode = Mode.EDGE_BACK
                    obtainVelocityTracker(ev)
                    return false
                }
                if (edgeEnabled && startX >= screenWidth - edgeZonePx) {
                    mode = Mode.EDGE_FORWARD
                    obtainVelocityTracker(ev)
                    return false
                }

                // 3) Home visível: swipe para cima abre Omnibox
                if (isHomeVisible()) {
                    mode = Mode.HOME_SWIPE_UP
                    obtainVelocityTracker(ev)
                    return false
                }

                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Multi-touch (ex.: pinch-to-zoom na WebView): libera imediatamente
                if (mode != Mode.NONE) {
                    val wasLockedEdge = locked && isEdgeMode(mode)
                    resetTracking(hideIndicator = wasLockedEdge)
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) return false
                val idx = ev.findPointerIndex(activePointerId)
                if (idx < 0) return false

                velocityTracker?.addMovement(ev)
                val dx = ev.rawX - startX
                val dy = ev.rawY - startY

                when (mode) {
                    Mode.EDGE_BACK, Mode.EDGE_FORWARD -> return handleEdgeMove(ev, dx, dy, dispatchCancel)
                    Mode.HOME_SWIPE_UP -> return handleHomeMove(ev, dx, dy, dispatchCancel)
                    Mode.OMNIBOX_SWIPE_DOWN -> return handleOmniboxMove(ev, dx, dy, dispatchCancel)
                    Mode.NONE -> return false
                }
            }

            MotionEvent.ACTION_UP -> {
                if (mode == Mode.NONE) return false
                velocityTracker?.addMovement(ev)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.getXVelocity(activePointerId) ?: 0f
                val vy = velocityTracker?.getYVelocity(activePointerId) ?: 0f

                val currentMode = mode
                val wasLocked = locked
                val wasConsumed = consumed
                val progress = lastEdgeProgress

                if (wasLocked && isEdgeMode(currentMode)) {
                    val dir = if (currentMode == Mode.EDGE_BACK) {
                        EdgeSwipeIndicatorView.Direction.BACK
                    } else {
                        EdgeSwipeIndicatorView.Direction.FORWARD
                    }
                    val canNav = if (dir == EdgeSwipeIndicatorView.Direction.BACK) canGoBack() else canGoForward()
                    val inwardVelocity = if (dir == EdgeSwipeIndicatorView.Direction.BACK) vx else -vx
                    val triggered = canNav && (progress >= 1f || inwardVelocity >= edgeFlingVelocityPx)

                    indicator.finishDrag(triggered)
                    resetTracking(hideIndicator = false)
                    if (triggered) {
                        if (dir == EdgeSwipeIndicatorView.Direction.BACK) onGoBack() else onGoForward()
                    }
                    return true
                }

                // Caso o usuário tenha feito um fling vertical rápido antes de atingir o limiar de distância
                if (!wasConsumed && currentMode == Mode.HOME_SWIPE_UP) {
                    val dy = ev.rawY - startY
                    val dx = ev.rawX - startX
                    if (dy < -touchSlop * 2f && abs(dy) > abs(dx) * 1.4f && vy < -verticalFlingVelocityPx) {
                        resetTracking(hideIndicator = false)
                        sendCancel(ev, dispatchCancel)
                        indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onOpenOmnibox()
                        return true
                    }
                } else if (!wasConsumed && currentMode == Mode.OMNIBOX_SWIPE_DOWN) {
                    val dy = ev.rawY - startY
                    val dx = ev.rawX - startX
                    if (dy > touchSlop * 2f && abs(dy) > abs(dx) * 1.4f && vy > verticalFlingVelocityPx) {
                        resetTracking(hideIndicator = false)
                        sendCancel(ev, dispatchCancel)
                        onCloseOmnibox()
                        return true
                    }
                }

                resetTracking(hideIndicator = false)
                return wasConsumed
            }

            MotionEvent.ACTION_CANCEL -> {
                val wasLockedEdge = locked && isEdgeMode(mode)
                val wasConsumed = consumed
                if (wasLockedEdge) {
                    indicator.finishDrag(triggered = false)
                }
                resetTracking(hideIndicator = false)
                return wasConsumed
            }
        }
        return false
    }

    /** Limpa rastreamento ativo e oculta o indicador imediatamente (ex.: `onPause`/`onDestroy`). */
    fun cancel() {
        resetTracking(hideIndicator = true)
    }

    private fun handleEdgeMove(
        ev: MotionEvent,
        dx: Float,
        dy: Float,
        dispatchCancel: (MotionEvent) -> Unit
    ): Boolean {
        val dir = if (mode == Mode.EDGE_BACK) {
            EdgeSwipeIndicatorView.Direction.BACK
        } else {
            EdgeSwipeIndicatorView.Direction.FORWARD
        }
        val inward = if (dir == EdgeSwipeIndicatorView.Direction.BACK) dx else -dx

        if (!locked) {
            val movedEnough = abs(dx) > touchSlop || abs(dy) > touchSlop
            if (!movedEnough) return false

            // Prioridade total ao scroll vertical da WebView: se |dy| dominar ou arrastar para fora, aborta.
            if (abs(dy) > abs(dx) * 1.15f || inward < -touchSlop) {
                resetTracking(hideIndicator = false)
                return false
            }

            // Só assume o gesto quando há intenção horizontal clara para dentro da tela
            if (inward > touchSlop && abs(dx) > abs(dy) * 1.25f) {
                locked = true
                consumed = true
                readyHapticFired = false
                sendCancel(ev, dispatchCancel)
            } else {
                return false
            }
        }

        val canNav = if (dir == EdgeSwipeIndicatorView.Direction.BACK) canGoBack() else canGoForward()
        val progress = ((inward - touchSlop) / edgeTriggerDistancePx).coerceIn(0f, 1f)
        lastEdgeProgress = progress

        if (canNav && progress >= 1f && !readyHapticFired) {
            readyHapticFired = true
            indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        } else if (progress < 0.88f) {
            readyHapticFired = false
        }

        indicator.updateDrag(
            direction = dir,
            progress = progress,
            touchY = ev.rawY,
            canNavigate = canNav
        )
        return true
    }

    private fun handleHomeMove(
        ev: MotionEvent,
        dx: Float,
        dy: Float,
        dispatchCancel: (MotionEvent) -> Unit
    ): Boolean {
        if (consumed) return true
        val movedEnough = abs(dx) > touchSlop || abs(dy) > touchSlop
        if (!movedEnough) return false

        // Se o gesto for para baixo ou horizontal, libera para a Home/RecyclerView
        if (dy > touchSlop || abs(dx) > abs(dy) * 1.2f) {
            resetTracking(hideIndicator = false)
            return false
        }

        if (dy < -homeSwipeUpThresholdPx && abs(dy) > abs(dx) * 1.3f) {
            consumed = true
            sendCancel(ev, dispatchCancel)
            indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenOmnibox()
            return true
        }
        return false
    }

    private fun handleOmniboxMove(
        ev: MotionEvent,
        dx: Float,
        dy: Float,
        dispatchCancel: (MotionEvent) -> Unit
    ): Boolean {
        if (consumed) return true
        val movedEnough = abs(dx) > touchSlop || abs(dy) > touchSlop
        if (!movedEnough) return false

        // Se arrastar para cima ou horizontalmente, ignora (mantém scroll/seleção normal)
        if (dy < -touchSlop || abs(dx) > abs(dy) * 1.2f) {
            resetTracking(hideIndicator = false)
            return false
        }

        if (dy > omniboxDismissThresholdPx && abs(dy) > abs(dx) * 1.3f) {
            consumed = true
            sendCancel(ev, dispatchCancel)
            onCloseOmnibox()
            return true
        }
        return false
    }

    private fun isEdgeMode(m: Mode): Boolean = m == Mode.EDGE_BACK || m == Mode.EDGE_FORWARD

    private fun isTouchInsideBar(rawX: Float, rawY: Float): Boolean {
        val bar = excludeBarView() ?: return false
        if (bar.visibility != View.VISIBLE) return false
        bar.getGlobalVisibleRect(barRect)
        barRect.top -= dp(12f).toInt()
        barRect.bottom += dp(8f).toInt()
        return barRect.contains(rawX.toInt(), rawY.toInt())
    }

    private fun sendCancel(source: MotionEvent, dispatchCancel: (MotionEvent) -> Unit) {
        val cancel = MotionEvent.obtain(source).apply { action = MotionEvent.ACTION_CANCEL }
        dispatchCancel(cancel)
        cancel.recycle()
    }

    private fun obtainVelocityTracker(ev: MotionEvent) {
        velocityTracker?.recycle()
        velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
    }

    private fun resetTracking(hideIndicator: Boolean) {
        mode = Mode.NONE
        activePointerId = MotionEvent.INVALID_POINTER_ID
        locked = false
        consumed = false
        readyHapticFired = false
        lastEdgeProgress = 0f
        velocityTracker?.recycle()
        velocityTracker = null
        if (hideIndicator) {
            indicator.hideImmediate()
        }
    }
}
