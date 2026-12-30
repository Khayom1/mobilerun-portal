package com.mobilerun.portal.skydive

import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Pointer, annotations and temporary captions/safety banners in one non-touchable window.
 * Session controls and standing status live only in the foreground-service notification.
 * Main thread only.
 */
@androidx.annotation.RequiresApi(android.os.Build.VERSION_CODES.R)
internal class SkydiveOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)!!
    private val density = service.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())

    val annotations = Annotations(service)
    private val pointer = Pointer(service)
    private val status = TextView(service).apply {
        setTextColor(Color.WHITE)
        textSize = 13f
        maxLines = 5
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            setColor(0xE6121216.toInt())
        }
        visibility = View.GONE
    }
    // Flipping one nearly transparent pixel makes the system compose a new frame on a still screen.
    private val pixel = View(service).apply { setBackgroundColor(0x01000000) }
    private var pixelOdd = false
    private val layer = FrameLayout(service).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(annotations, MATCH_PARENT, MATCH_PARENT)
        addView(pointer, MATCH_PARENT, MATCH_PARENT)
        addView(pixel, FrameLayout.LayoutParams(1, 1))
        addView(status, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) updateBannerBounds()
        }
    }

    private val caption = ReplyCaption()
    private var replyBanner: String? = null
    private var safetyBanner: String? = null
    private val captionDone = Runnable { dismissCaption() }
    private val bannerDone = Runnable {
        safetyBanner = null
        renderBanner()
    }

    private fun dp(v: Int) = (v * density).roundToInt()

    private fun updateBannerBounds() {
        val metrics = wm.maximumWindowMetrics
        val safe = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
        )
        annotations.reservedTop = safe.top.toFloat()
        val maxWidth = minOf(
            (metrics.bounds.width() * 0.86f).roundToInt(),
            metrics.bounds.width() - safe.left - safe.right - dp(16),
        ).coerceAtLeast(1)
        if (status.maxWidth != maxWidth) status.maxWidth = maxWidth
        val p = status.layoutParams as? FrameLayout.LayoutParams ?: return
        val top = safe.top + dp(8)
        // Center in the safe horizontal interval even with a landscape camera notch.
        status.translationX = (safe.left - safe.right) / 2f
        if (p.topMargin != top) {
            p.topMargin = top
            status.layoutParams = p
        }
    }

    fun nudge() {
        if (closed || layer.parent == null) return
        pixelOdd = !pixelOdd
        pixel.setBackgroundColor(if (pixelOdd) 0x02000000 else 0x01000000)
    }

    fun show() {
        if (closed || layer.parent != null) return
        updateBannerBounds()
        val params = WindowManager.LayoutParams(
            MATCH_PARENT, MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "Skydive visual feedback"
        }
        wm.addView(layer, params)
    }

    /** Closed overlays never let a new gesture through; the session has ended. Main thread only. */
    var closed = false
        private set

    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(bannerDone)
        dismissCaption()
        safetyBanner = null
        renderBanner()
        pointer.stop()
        if (layer.parent != null) wm.removeViewImmediate(layer)
    }

    /** Temporary reply caption or safety banner, independent of standing notification status. */
    fun banner(text: String, replyId: Long? = null) {
        if (closed) return
        dismissCaption()
        if (replyId != null) {
            replyBanner = text
            caption.show(replyId)
            main.postDelayed(captionDone, ReplyCaption.readingTimeout(text.length))
        } else {
            safetyBanner = text
            main.removeCallbacks(bannerDone)
            main.postDelayed(bannerDone, ReplyCaption.readingTimeout(text.length))
        }
        renderBanner()
    }

    /** A single text caption, regardless of where the model places consecutive notes. */
    fun note(text: String, x: Float, y: Float, color: Int, size: Float, replyId: Long) {
        if (closed) return
        dismissCaption()
        caption.show(replyId)
        annotations.note(text, x, y, color, size)
        main.postDelayed(captionDone, ReplyCaption.readingTimeout(text.length))
    }

    /** Speech was queued. Its individual completion callback normally dismisses the caption. */
    fun captionQueued(replyId: Long) {
        if (closed || !caption.isCurrent(replyId)) return
        main.removeCallbacks(captionDone)
        main.postDelayed(captionDone, ReplyCaption.VOICE_TIMEOUT_MS)
    }

    fun dismissCaption(replyId: Long? = null) {
        if (!caption.dismiss(replyId)) return
        main.removeCallbacks(captionDone)
        annotations.clearNotes()
        if (replyBanner != null) {
            replyBanner = null
            renderBanner()
        }
    }

    private fun renderBanner() {
        val text = if (closed) null else safetyBanner ?: replyBanner
        status.text = text
        status.visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        if (status.visibility == View.VISIBLE) updateBannerBounds()
    }

    fun movePointer(x: Float, y: Float, press: Boolean = false) {
        if (!closed) pointer.moveTo(x, y, press)
    }

    fun hidePointer() = pointer.hide()

    /** No control bar obscures the keyboard or an injected gesture any longer. */
    @Suppress("UNUSED_PARAMETER")
    fun keyboardTop(top: Int?) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun clearWay(x: Float, y: Float, x2: Float = x, y2: Float = y, then: (open: Boolean) -> Unit) =
        then(!closed)

    fun gestureDone() = Unit

    /** An arrow pointer that glides to each target and rings on press. */
    private class Pointer(context: Context) : View(context) {
        private val d = context.resources.displayMetrics.density
        private var x = -1f
        private var y = -1f
        private var ring = 0f
        private var visible = false
        private var glide: ValueAnimator? = null
        private var pulse: ValueAnimator? = null
        private val arrow = Path().apply {
            moveTo(0f, 0f)
            lineTo(0f, 22f)
            lineTo(6f, 17f)
            lineTo(10.5f, 26f)
            lineTo(14f, 24.3f)
            lineTo(9.6f, 15.5f)
            lineTo(17f, 15.5f)
            close()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 1.6f
            color = 0xFF111111.toInt()
        }
        private val ripple = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3 * d
            color = 0xFF3D7BFF.toInt()
        }

        fun moveTo(tx: Float, ty: Float, press: Boolean) {
            glide?.cancel()
            if (!visible || x < 0) {
                x = tx
                y = ty
                visible = true
                if (press) ring() else invalidate()
                return
            }
            val sx = x
            val sy = y
            glide = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 140
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    val f = it.animatedValue as Float
                    x = sx + (tx - sx) * f
                    y = sy + (ty - sy) * f
                    invalidate()
                }
                if (press) addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = ring()
                })
                start()
            }
        }

        private fun ring() {
            pulse?.cancel()
            pulse = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 380
                addUpdateListener {
                    ring = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun hide() {
            visible = false
            invalidate()
        }

        fun stop() {
            glide?.cancel()
            pulse?.cancel()
        }

        override fun onDraw(canvas: Canvas) {
            if (!visible) return
            if (ring in 0.001f..0.999f) {
                ripple.alpha = ((1f - ring) * 255).toInt()
                canvas.drawCircle(x, y, (6 + 22 * ring) * d, ripple)
            }
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(d * 1.15f, d * 1.15f)
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, outline)
            canvas.restore()
        }
    }
}
