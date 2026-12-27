package com.project.atlas.core

import android.content.Context
import android.graphics.Rect
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.project.atlas.data.AppSettings
import com.project.atlas.ui.EdgeSwipeIndicatorView
import kotlin.math.abs

/**
 * Helper central de gestos (funciona em QUALQUER lugar da tela, sem depender só da borda):
 * 1. **Voltar / Avançar horizontal** em qualquer ponto da página web (quando habilitado em Gestos):
 *    - Arrastar para a direita (`dx > 0`) -> Voltar (`<`)
 *    - Arrastar para a esquerda (`dx < 0`) -> Avançar (`>`)
 *    - Não briga com o gesto lateral do sistema Android porque funciona no meio da tela.
 * 2. **Arrastar para BAIXO na Home (`about:home`)** (`dy > 44dp` ou fling `> 650dp/s`) -> abre Omnibox.
 * 3. **Arrastar para CIMA na Home (`about:home`)** (`dy < -56dp` ou fling `< -700dp/s`) -> abre Omnibox.
 * 4. **Arrastar para BAIXO na `omniboxOverlay`** (`dy > 48dp` ou fling `> 700dp/s`) -> fecha teclado + overlay.
 * (Pull-down para pesquisar funciona SOMENTE na Home; em sites fica desativado.)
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
    private val onGoForward: () -> Unit,
    private val canWebScrollUp: () -> Boolean = { false }
) {

    private enum class Mode {
        NONE,
        WEB_ANYWHERE,
        EDGE_BACK,
        EDGE_FORWARD,
        HOME_VERTICAL,
        OMNIBOX_SWIPE_DOWN
    }

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val maxFlingVelocityPx = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()

    // Disparo horizontal (qualquer lugar da tela)
    private val horizLockRatio = 1.45f
    private val vertYieldRatio = 1.3f
    private val vertLockRatio = 1.4f
    private val navTriggerDistancePx = dp(64f)
    private val navFlingVelocityPx = dp(600f)

    // Gestos verticais da Home e Pull-down-to-search da WebView
    private val homeSwipeDownThresholdPx = dp(44f)
    private val homeSwipeUpThresholdPx = dp(56f)
    private val homeFlingDownVelocityPx = dp(650f)
    private val webPullDownThresholdPx = dp(64f)
    private val webPullDownFlingVelocityPx = dp(700f)

    // Fechamento da Omnibox e fling vertical padrão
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

                // 1) Omnibox aberta: swipe para baixo fecha teclado + overlay
                if (isOmniboxOpen() && AppSettings.gestureNav(context)) {
                    mode = Mode.OMNIBOX_SWIPE_DOWN
                    obtainVelocityTracker(ev)
                    return false
                }

                // Não interfere em fullscreen, editor de aparência ou toques iniciados na barra inferior
                if (isFullscreen() || isAppearanceEditorOpen() || isTouchInsideBar(ev.rawX, ev.rawY)) {
                    return false
                }

                // 2) Home visível: arrastar para baixo/cima abre Omnibox
                if (isHomeVisible() && AppSettings.gestureNav(context)) {
                    mode = Mode.HOME_VERTICAL
                    obtainVelocityTracker(ev)
                    return false
                }

                // 3) Página web: somente Voltar/Avançar horizontal em QUALQUER lugar (sem pull-down em sites)
                val edgeEnabled = ActionRegistry.isEdgeBackForwardEnabled(context)
                if (edgeEnabled) {
                    mode = Mode.WEB_ANYWHERE
                    obtainVelocityTracker(ev)
                }
                return false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (mode != Mode.NONE) {
                    val wasLockedEdge = locked && isEdgeMode(mode)
                    if (wasLockedEdge) {
                        indicator.finishDrag(triggered = false)
                    }
                    resetTracking(hideIndicator = false)
                }
                return false
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode != Mode.NONE && ev.getPointerId(ev.actionIndex) == activePointerId) {
                    val wasLockedEdge = locked && isEdgeMode(mode)
                    if (wasLockedEdge) {
                        indicator.finishDrag(triggered = false)
                    }
                    resetTracking(hideIndicator = false)
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == Mode.NONE) return false
                val idx = ev.findPointerIndex(activePointerId)
                if (idx < 0) {
                    val wasLockedEdge = locked && isEdgeMode(mode)
                    if (wasLockedEdge) indicator.finishDrag(triggered = false)
                    resetTracking(hideIndicator = false)
                    return false
                }

                velocityTracker?.addMovement(ev)
                val dx = ev.rawX - startX
                val dy = ev.rawY - startY

                when (mode) {
                    Mode.WEB_ANYWHERE -> return handleWebAnywhereMove(ev, dx, dy, dispatchCancel)
                    Mode.EDGE_BACK, Mode.EDGE_FORWARD -> return handleEdgeMove(ev, dx, dy, dispatchCancel)
                    Mode.HOME_VERTICAL -> return handleHomeMove(ev, dx, dy, dispatchCancel)
                    Mode.OMNIBOX_SWIPE_DOWN -> return handleOmniboxMove(ev, dx, dy, dispatchCancel)
                    Mode.NONE -> return false
                }
            }

            MotionEvent.ACTION_UP -> {
                if (mode == Mode.NONE) return false
                velocityTracker?.addMovement(ev)
                velocityTracker?.computeCurrentVelocity(1000, maxFlingVelocityPx)
                val validPointer = activePointerId != MotionEvent.INVALID_POINTER_ID
                val vx = if (validPointer) velocityTracker?.getXVelocity(activePointerId) ?: 0f else 0f
                val vy = if (validPointer) velocityTracker?.getYVelocity(activePointerId) ?: 0f else 0f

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
                    val triggered = canNav && (progress >= 1f || inwardVelocity >= navFlingVelocityPx)

                    indicator.finishDrag(triggered)
                    resetTracking(hideIndicator = false)
                    if (triggered) {
                        if (dir == EdgeSwipeIndicatorView.Direction.BACK) onGoBack() else onGoForward()
                    }
                    return true
                }

                if (!wasConsumed) {
                    val dy = ev.rawY - startY
                    val dx = ev.rawX - startX
                    when (currentMode) {
                        Mode.HOME_VERTICAL -> {
                            val isDownFling = dy > touchSlop * 2f &&
                                abs(dy) > abs(dx) * 1.4f &&
                                vy > homeFlingDownVelocityPx
                            val isUpFling = dy < -touchSlop * 2f &&
                                abs(dy) > abs(dx) * 1.4f &&
                                vy < -verticalFlingVelocityPx
                            if (isDownFling || isUpFling) {
                                resetTracking(hideIndicator = false)
                                sendCancel(ev, dispatchCancel)
                                indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onOpenOmnibox()
                                return true
                            }
                        }

                        Mode.OMNIBOX_SWIPE_DOWN -> {
                            if (dy > touchSlop * 2f &&
                                abs(dy) > abs(dx) * 1.4f &&
                                vy > verticalFlingVelocityPx
                            ) {
                                resetTracking(hideIndicator = false)
                                sendCancel(ev, dispatchCancel)
                                onCloseOmnibox()
                                return true
                            }
                        }

                        else -> Unit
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

    fun cancel() {
        resetTracking(hideIndicator = true)
    }

    private fun handleWebAnywhereMove(
        ev: MotionEvent,
        dx: Float,
        dy: Float,
        dispatchCancel: (MotionEvent) -> Unit
    ): Boolean {
        if (consumed) return true
        val movedEnough = abs(dx) > touchSlop * 1.3f || abs(dy) > touchSlop * 1.3f
        if (!movedEnough) return false

        val edgeEnabled = ActionRegistry.isEdgeBackForwardEnabled(context)

        // Prioridade 1: movimento horizontal claro -> Voltar (direita) / Avançar (esquerda) de QUALQUER lugar
        if (edgeEnabled && abs(dx) > abs(dy) * horizLockRatio) {
            mode = if (dx > 0f) Mode.EDGE_BACK else Mode.EDGE_FORWARD
            return handleEdgeMove(ev, dx, dy, dispatchCancel)
        }

        // Rolar para baixo no topo da página abre a barra de pesquisa (Omnibox)
        if (AppSettings.gestureNav(context) &&
            !canWebScrollUp() &&
            dy > webPullDownThresholdPx &&
            abs(dy) > abs(dx) * vertLockRatio
        ) {
            consumed = true
            sendCancel(ev, dispatchCancel)
            indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenOmnibox()
            return true
        }

        // Movimento vertical quando a página já está rolada pertence à WebView
        if (abs(dy) > touchSlop * 1.3f && abs(dy) > abs(dx) * vertYieldRatio) {
            if (dy < 0f || canWebScrollUp()) {
                resetTracking(hideIndicator = false)
            }
        }
        return false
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
            if (abs(dy) > abs(dx) * vertYieldRatio || inward < -touchSlop) {
                resetTracking(hideIndicator = false)
                return false
            }
            if (inward > touchSlop && abs(dx) > abs(dy) * horizLockRatio) {
                locked = true
                consumed = true
                readyHapticFired = false
                sendCancel(ev, dispatchCancel)
            } else {
                return false
            }
        }

        val canNav = if (dir == EdgeSwipeIndicatorView.Direction.BACK) canGoBack() else canGoForward()
        val progress = ((inward - touchSlop) / navTriggerDistancePx).coerceIn(0f, 1f)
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

        if (abs(dx) > abs(dy) * horizLockRatio) {
            resetTracking(hideIndicator = false)
            return false
        }

        if (dy > homeSwipeDownThresholdPx && abs(dy) > abs(dx) * vertLockRatio) {
            consumed = true
            sendCancel(ev, dispatchCancel)
            indicator.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onOpenOmnibox()
            return true
        }

        if (dy < -homeSwipeUpThresholdPx && abs(dy) > abs(dx) * vertLockRatio) {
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

        if (dy < -touchSlop || abs(dx) > abs(dy) * horizLockRatio) {
            resetTracking(hideIndicator = false)
            return false
        }

        if (dy > omniboxDismissThresholdPx && abs(dy) > abs(dx) * vertLockRatio) {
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
