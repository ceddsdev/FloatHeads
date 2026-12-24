package com.floatheads.app.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleSettings
import com.floatheads.app.util.UiUtils
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Manages the collapsed Messenger-style floating chat head bubble, edge-snapping physics,
 * idle dimming, and the bottom magnetic dismiss target.
 */
class BubbleWindowManager(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onBubbleTap: () -> Unit,
    private val onDismissDropped: () -> Unit,
    private val onPositionSaved: (x: Int, y: Int) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var bubbleView: FrameLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var dismissView: FrameLayout? = null
    private var dismissParams: WindowManager.LayoutParams? = null
    private var dismissCircle: View? = null

    private var badgeTextView: TextView? = null
    private var countPillView: TextView? = null
    private var headCircleView: View? = null

    private var snapAnimator: ValueAnimator? = null
    private var isOverDismiss = false
    private var settings = BubbleSettings()
    private var activeItem: BubbleItem? = null
    private var totalEnabledCount = 1

    private val dimRunnable = Runnable {
        if (settings.autoDimIdle) {
            bubbleView?.animate()
                ?.alpha(settings.idleAlphaPercent / 100f)
                ?.setDuration(300)
                ?.start()
        }
    }

    val isShowing: Boolean get() = bubbleView != null

    fun currentBounds(): Pair<Int, Int> {
        val params = bubbleParams ?: return 0 to 260
        return params.x to params.y
    }

    fun show(item: BubbleItem?, enabledCount: Int, newSettings: BubbleSettings) {
        this.settings = newSettings
        this.activeItem = item
        this.totalEnabledCount = enabledCount

        if (bubbleView == null) {
            createDismissTarget()
            createBubbleView()
        } else {
            applyVisuals()
            updateBubbleSize()
            bubbleView?.visibility = View.VISIBLE
            scheduleDim()
        }
    }

    fun hideTemporarily() {
        snapAnimator?.cancel()
        handler.removeCallbacks(dimRunnable)
        bubbleView?.visibility = View.GONE
        hideDismissTarget()
    }

    fun updateState(item: BubbleItem?, enabledCount: Int, newSettings: BubbleSettings) {
        this.settings = newSettings
        this.activeItem = item
        this.totalEnabledCount = enabledCount
        if (bubbleView != null) {
            applyVisuals()
            updateBubbleSize()
            clampInsideScreen()
            scheduleDim()
        }
    }

    fun onConfigurationChanged() {
        if (bubbleView == null) return
        val params = bubbleParams ?: return
        val (screenW, screenH) = screenSize()
        val sizePx = bubbleSizePx()
        params.y = params.y.coerceIn(safeTopMargin(), (screenH - sizePx - safeBottomMargin()).coerceAtLeast(safeTopMargin()))
        params.x = if (params.x + sizePx / 2 > screenW / 2) screenW - sizePx else 0
        runCatching { windowManager.updateViewLayout(bubbleView, params) }
        updateDismissPosition()
    }

    fun destroy() {
        snapAnimator?.cancel()
        handler.removeCallbacks(dimRunnable)
        dismissView?.let { runCatching { windowManager.removeView(it) } }
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        dismissView = null
        bubbleView = null
        bubbleParams = null
        dismissParams = null
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBubbleView() {
        val sizePx = bubbleSizePx()
        val (screenW, screenH) = screenSize()

        val root = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            alpha = 1f
        }

        val innerCircle = FrameLayout(context).apply {
            elevation = UiUtils.dpToPx(context, 10).toFloat()
        }

        val letterView = TextView(context).apply {
            textSize = 20f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        innerCircle.addView(
            letterView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val circleSize = sizePx - UiUtils.dpToPx(context, 6)
        root.addView(
            innerCircle,
            FrameLayout.LayoutParams(circleSize, circleSize, Gravity.CENTER)
        )

        // Small counter badge (like Messenger's unread / stacked bubble count)
        val countPill = TextView(context).apply {
            textSize = 10f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = UiUtils.createCircleDrawable(
                colorInt = Color.parseColor("#FF3B30"),
                strokeColor = Color.WHITE,
                strokeWidthPx = UiUtils.dpToPx(context, 2)
            )
        }
        val pillSize = UiUtils.dpToPx(context, 20)
        root.addView(
            countPill,
            FrameLayout.LayoutParams(pillSize, pillSize, Gravity.TOP or Gravity.END).apply {
                topMargin = UiUtils.dpToPx(context, 1)
                rightMargin = UiUtils.dpToPx(context, 1)
            }
        )

        this.headCircleView = innerCircle
        this.badgeTextView = letterView
        this.countPillView = countPill
        this.bubbleView = root

        applyVisuals()

        val startX = if (settings.lastBubbleX == Int.MIN_VALUE) {
            screenW - sizePx
        } else {
            settings.lastBubbleX.coerceIn(0, (screenW - sizePx).coerceAtLeast(0))
        }
        val startY = settings.lastBubbleY.coerceIn(safeTopMargin(), (screenH - sizePx - safeBottomMargin()).coerceAtLeast(safeTopMargin()))

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }
        this.bubbleParams = params

        root.setOnTouchListener(BubbleTouchListener())
        windowManager.addView(root, params)

        // Pop-in animation
        root.scaleX = 0.5f
        root.scaleY = 0.5f
        root.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(240)
            .setInterpolator(OvershootInterpolator(1.2f))
            .start()

        scheduleDim()
    }

    private fun createDismissTarget() {
        val targetSize = UiUtils.dpToPx(context, 68)
        val container = FrameLayout(context).apply {
            visibility = View.GONE
            alpha = 0f
        }

        val circle = TextView(context).apply {
            text = "×"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = UiUtils.createCircleDrawable(
                colorInt = Color.parseColor("#CC1C1E26"),
                strokeColor = Color.parseColor("#AAFFFFFF"),
                strokeWidthPx = UiUtils.dpToPx(context, 2)
            )
            elevation = UiUtils.dpToPx(context, 12).toFloat()
        }
        container.addView(
            circle,
            FrameLayout.LayoutParams(targetSize, targetSize, Gravity.CENTER)
        )

        val (screenW, screenH) = screenSize()
        val wrapperSize = UiUtils.dpToPx(context, 92)
        val params = WindowManager.LayoutParams(
            wrapperSize,
            wrapperSize,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenW - wrapperSize) / 2
            y = screenH - wrapperSize - UiUtils.dpToPx(context, 56)
        }

        this.dismissCircle = circle
        this.dismissView = container
        this.dismissParams = params
        windowManager.addView(container, params)
    }

    private fun updateDismissPosition() {
        val dView = dismissView ?: return
        val dParams = dismissParams ?: return
        val (screenW, screenH) = screenSize()
        val wrapperSize = UiUtils.dpToPx(context, 92)
        dParams.x = (screenW - wrapperSize) / 2
        dParams.y = screenH - wrapperSize - UiUtils.dpToPx(context, 56)
        runCatching { windowManager.updateViewLayout(dView, dParams) }
    }

    private fun showDismissTarget() {
        val dView = dismissView ?: return
        updateDismissPosition()
        if (dView.visibility != View.VISIBLE) {
            dView.visibility = View.VISIBLE
            dView.translationY = UiUtils.dpToPx(context, 48).toFloat()
            dView.alpha = 0f
            dView.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    private fun hideDismissTarget() {
        val dView = dismissView ?: return
        isOverDismiss = false
        setDismissHighlight(false)
        if (dView.visibility == View.VISIBLE) {
            dView.animate()
                .translationY(UiUtils.dpToPx(context, 48).toFloat())
                .alpha(0f)
                .setDuration(150)
                .withEndAction { dView.visibility = View.GONE }
                .start()
        }
    }

    private fun setDismissHighlight(active: Boolean) {
        val circle = dismissCircle ?: return
        val color = if (active) Color.parseColor("#E53935") else Color.parseColor("#CC1C1E26")
        circle.background = UiUtils.createCircleDrawable(
            colorInt = color,
            strokeColor = Color.WHITE,
            strokeWidthPx = UiUtils.dpToPx(context, if (active) 3 else 2)
        )
        circle.animate()
            .scaleX(if (active) 1.18f else 1f)
            .scaleY(if (active) 1.18f else 1f)
            .setDuration(120)
            .start()
    }

    private fun applyVisuals() {
        val color = activeItem?.let { UiUtils.parseColorSafe(it.colorHex) } ?: Color.parseColor("#0084FF")
        val darker = darken(color, 0.82f)
        val gradient = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(color, darker)
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(UiUtils.dpToPx(context, 2.5f), Color.parseColor("#EEFFFFFF"))
        }
        headCircleView?.background = gradient
        badgeTextView?.text = activeItem?.displayBadge() ?: "FH"
        countPillView?.let { pill ->
            if (totalEnabledCount > 1) {
                pill.visibility = View.VISIBLE
                pill.text = totalEnabledCount.coerceAtMost(9).let { if (totalEnabledCount > 9) "9+" else it.toString() }
            } else {
                pill.visibility = View.GONE
            }
        }
    }

    private fun updateBubbleSize() {
        val root = bubbleView ?: return
        val params = bubbleParams ?: return
        val sizePx = bubbleSizePx()
        params.width = sizePx
        params.height = sizePx

        val circleSize = sizePx - UiUtils.dpToPx(context, 6)
        headCircleView?.layoutParams = (headCircleView?.layoutParams as FrameLayout.LayoutParams).apply {
            width = circleSize
            height = circleSize
            gravity = Gravity.CENTER
        }
        badgeTextView?.textSize = (settings.bubbleSize.diameterDp * 0.34f)
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun clampInsideScreen() {
        val root = bubbleView ?: return
        val params = bubbleParams ?: return
        val (screenW, screenH) = screenSize()
        val sizePx = bubbleSizePx()
        params.x = params.x.coerceIn(0, (screenW - sizePx).coerceAtLeast(0))
        params.y = params.y.coerceIn(safeTopMargin(), (screenH - sizePx - safeBottomMargin()).coerceAtLeast(safeTopMargin()))
        runCatching { windowManager.updateViewLayout(root, params) }
    }

    private fun snapToEdge() {
        val root = bubbleView ?: return
        val params = bubbleParams ?: return
        val (screenW, screenH) = screenSize()
        val sizePx = bubbleSizePx()

        val targetX = if (params.x + sizePx / 2 < screenW / 2) 0 else (screenW - sizePx).coerceAtLeast(0)
        val targetY = params.y.coerceIn(
            safeTopMargin(),
            (screenH - sizePx - safeBottomMargin()).coerceAtLeast(safeTopMargin())
        )
        val startX = params.x
        val startY = params.y

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = OvershootInterpolator(0.85f)
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                params.x = (startX + (targetX - startX) * f).toInt()
                params.y = (startY + (targetY - startY) * f).toInt()
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            start()
        }
        onPositionSaved(targetX, targetY)
    }

    private fun scheduleDim() {
        handler.removeCallbacks(dimRunnable)
        bubbleView?.animate()?.alpha(1f)?.setDuration(120)?.start()
        if (settings.autoDimIdle) {
            handler.postDelayed(dimRunnable, 3200)
        }
    }

    private fun bubbleSizePx(): Int = UiUtils.dpToPx(context, settings.bubbleSize.diameterDp)

    private fun safeTopMargin(): Int = UiUtils.dpToPx(context, 32)
    private fun safeBottomMargin(): Int = UiUtils.dpToPx(context, 42)

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(metrics)
            metrics.widthPixels to metrics.heightPixels
        }
    }

    private fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private inner class BubbleTouchListener : View.OnTouchListener {
        private var initialX = 0
        private var initialY = 0
        private var touchStartX = 0f
        private var touchStartY = 0f
        private var dragging = false
        private val touchSlop = UiUtils.dpToPx(context, 8)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val params = bubbleParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snapAnimator?.cancel()
                    handler.removeCallbacks(dimRunnable)
                    v.alpha = 1f
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    dragging = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        showDismissTarget()
                    }
                    if (dragging) {
                        var nextX = initialX + dx.toInt()
                        var nextY = initialY + dy.toInt()

                        val dParams = dismissParams
                        if (dParams != null) {
                            val bubbleCenterX = nextX + params.width / 2f
                            val bubbleCenterY = nextY + params.height / 2f
                            val targetCenterX = dParams.x + dParams.width / 2f
                            val targetCenterY = dParams.y + dParams.height / 2f
                            val distance = hypot(
                                (bubbleCenterX - targetCenterX).toDouble(),
                                (bubbleCenterY - targetCenterY).toDouble()
                            )
                            val threshold = UiUtils.dpToPx(context, 78).toDouble()
                            val hit = distance < threshold
                            if (hit != isOverDismiss) {
                                isOverDismiss = hit
                                setDismissHighlight(hit)
                                if (hit) {
                                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                }
                            }
                            if (hit) {
                                // Magnetically snap bubble over the dismiss circle
                                nextX = (targetCenterX - params.width / 2f).toInt()
                                nextY = (targetCenterY - params.height / 2f).toInt()
                            }
                        }

                        params.x = nextX
                        params.y = nextY
                        runCatching { windowManager.updateViewLayout(v, params) }
                    }
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                    if (!dragging) {
                        onBubbleTap()
                        return true
                    }
                    val droppedOnDismiss = isOverDismiss
                    hideDismissTarget()
                    if (droppedOnDismiss) {
                        v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        onDismissDropped()
                    } else {
                        snapToEdge()
                        scheduleDim()
                    }
                    return true
                }
            }
            return false
        }
    }
}
