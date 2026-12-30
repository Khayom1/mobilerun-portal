package com.mobilerun.portal.skydive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import com.mobilerun.portal.R
import com.mobilerun.portal.ui.portalText
import kotlin.math.roundToInt

/** Used for both the live accessibility overlay and its inert settings preview. */
internal class ControlBar(
    context: Context,
    onToggleMic: () -> Unit = {}, onType: () -> Unit = {}, onStop: () -> Unit = {},
    onToggleRecording: () -> Unit = {},
) : LinearLayout(context) {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
    private val mic = Glyph(context, Glyph.MIC) { onToggleMic() }
    private val keys = Glyph(context, Glyph.KEYBOARD) { onType() }
    private val record = Glyph(context, Glyph.RECORD_IDLE) { onToggleRecording() }
    private val stop = Glyph(context, Glyph.STOP) { onStop() }

    private val buttons = listOf(mic, keys, record, stop)
    private var recordState: DockRecordingState? = null
    private var lastStyle: DockAppearance? = null

    init {
        orientation = HORIZONTAL
        elevation = dp(8).toFloat()
        for (g in buttons) addView(g)
        applyAppearance(DockAppearance())
        mic.contentDescription = context.portalText(R.string.skydive_mute)
        keys.contentDescription = context.portalText(R.string.skydive_type)
        stop.contentDescription = context.portalText(R.string.skydive_stop)
        // Preview has inert listeners and shows the idle appearance. Live overlays start disabled.
        setRecording(available = true, active = false, busy = false)
    }

    fun applyAppearance(style: DockAppearance) {
        if (lastStyle == style) return
        alpha = style.opacity / 100f
        val size = style.size
        if (lastStyle?.size != size) {
            setPadding(dp(size.padXDp), dp(size.padYDp), dp(size.padXDp), dp(size.padYDp))
            background = GradientDrawable().apply {
                cornerRadius = dp(size.heightDp).toFloat() / 2
                setColor(0xF2121216.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            for (g in buttons) {
                g.diameterDp = size.visibleDp
                g.layoutParams = LayoutParams(dp(size.targetDp), dp(size.targetDp)).apply {
                    setMargins(dp(size.sideGapDp), 0, dp(size.sideGapDp), 0)
                }
                g.invalidate()
            }
        }
        lastStyle = style
    }

    fun setRecording(available: Boolean, active: Boolean, busy: Boolean) {
        val next = DockRecordingState.of(available, active, busy)
        if (next == recordState) return
        recordState = next
        val (shape, label) = when (next) {
            DockRecordingState.UNAVAILABLE -> Glyph.RECORD_IDLE to R.string.skydive_record_no_session
            DockRecordingState.IDLE -> Glyph.RECORD_IDLE to R.string.skydive_record_start
            DockRecordingState.STARTING -> Glyph.RECORD_STARTING to R.string.skydive_record_starting
            DockRecordingState.ACTIVE -> Glyph.RECORD_ACTIVE to R.string.skydive_record_stop
            DockRecordingState.STOPPING -> Glyph.RECORD_STOPPING to R.string.skydive_record_stopping
        }
        record.shape = shape
        record.isEnabled = next.actionable
        record.alpha = if (next == DockRecordingState.UNAVAILABLE) 0.5f else 1f
        record.contentDescription = context.portalText(label)
        record.tooltipText = record.contentDescription
        record.invalidate()
    }

    fun setMic(available: Boolean, muted: Boolean) {
        mic.visibility = if (available) View.VISIBLE else View.GONE
        mic.shape = if (muted) Glyph.MIC_OFF else Glyph.MIC
        mic.contentDescription = context.portalText(if (muted) R.string.skydive_unmute else R.string.skydive_mute)
        mic.invalidate()
    }
}

/** A round button that paints its own symbol. */
private class Glyph(context: Context, var shape: Int, click: () -> Unit) : View(context) {
    companion object {
        const val MIC = 0
        const val MIC_OFF = 1
        const val KEYBOARD = 2
        const val STOP = 3
        const val RECORD_IDLE = 4
        const val RECORD_ACTIVE = 5
        const val RECORD_STARTING = 6
        const val RECORD_STOPPING = 7
    }

    var diameterDp = 46
    private val d = context.resources.displayMetrics.density
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.2f * d
    }
    private val r = RectF()

    init {
        isClickable = true
        isFocusable = true
        setOnClickListener { click() }
    }

    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        disc.color = if (shape == STOP) 0xFFE5484D.toInt() else 0x26FFFFFF
        // Scale only the symbol; layout and hit testing use the full touch target.
        canvas.drawCircle(cx, cy, minOf(cx, cy, diameterDp * d / 2f), disc)
        val save = canvas.save()
        val scale = diameterDp / 46f
        canvas.scale(scale, scale, cx, cy)
        when (shape) {
            MIC, MIC_OFF -> {
                ink.style = Paint.Style.FILL
                r.set(cx - 4 * d, cy - 10 * d, cx + 4 * d, cy + 3 * d)
                canvas.drawRoundRect(r, 4 * d, 4 * d, ink)
                ink.style = Paint.Style.STROKE
                r.set(cx - 7.5f * d, cy - 6 * d, cx + 7.5f * d, cy + 6.5f * d)
                canvas.drawArc(r, 0f, 180f, false, ink)
                canvas.drawLine(cx, cy + 6.5f * d, cx, cy + 10 * d, ink)
                if (shape == MIC_OFF) canvas.drawLine(cx - 9 * d, cy - 10 * d, cx + 9 * d, cy + 10 * d, ink)
            }
            KEYBOARD -> {
                ink.style = Paint.Style.STROKE
                r.set(cx - 11 * d, cy - 7 * d, cx + 11 * d, cy + 7 * d)
                canvas.drawRoundRect(r, 3 * d, 3 * d, ink)
                ink.style = Paint.Style.FILL
                for (row in 0..1) for (col in 0..3) {
                    canvas.drawCircle(cx - 6.3f * d + col * 4.2f * d, cy - 2.5f * d + row * 4 * d, 1.1f * d, ink)
                }
                canvas.drawLine(cx - 5 * d, cy + 4.3f * d, cx + 5 * d, cy + 4.3f * d, ink.apply { style = Paint.Style.STROKE })
            }
            RECORD_IDLE, RECORD_ACTIVE, RECORD_STARTING, RECORD_STOPPING -> {
                // A small screen silhouette distinguishes Stop recording from End session.
                val recording = shape == RECORD_ACTIVE || shape == RECORD_STOPPING
                ink.color = if (recording) 0xFFFF767B.toInt() else Color.WHITE
                ink.style = Paint.Style.STROKE
                r.set(cx - 11 * d, cy - 8.5f * d, cx + 11 * d, cy + 8.5f * d)
                canvas.drawRoundRect(r, 3 * d, 3 * d, ink)
                ink.color = 0xFFFF767B.toInt()
                if (shape == RECORD_STARTING || shape == RECORD_STOPPING) {
                    // Static progress arc: no timer, animation or periodic redraw in the live overlay.
                    r.set(cx - 4 * d, cy - 4 * d, cx + 4 * d, cy + 4 * d)
                    canvas.drawArc(r, -85f, 245f, false, ink)
                } else {
                    ink.style = Paint.Style.FILL
                    if (recording) {
                        r.set(cx - 3.7f * d, cy - 3.7f * d, cx + 3.7f * d, cy + 3.7f * d)
                        canvas.drawRoundRect(r, 1.1f * d, 1.1f * d, ink)
                    } else canvas.drawCircle(cx, cy, 3.7f * d, ink)
                }
                ink.color = Color.WHITE
            }
            STOP -> {
                ink.style = Paint.Style.FILL
                r.set(cx - 6 * d, cy - 6 * d, cx + 6 * d, cy + 6 * d)
                canvas.drawRoundRect(r, 2 * d, 2 * d, ink)
            }
        }
        canvas.restoreToCount(save)
    }
}
