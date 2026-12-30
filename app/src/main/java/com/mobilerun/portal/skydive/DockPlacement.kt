package com.mobilerun.portal.skydive

import kotlin.math.roundToInt

/**
 * The user's preferred position is relative to the whole usable display, not the temporary
 * keyboard area. This also keeps a sensible position after rotation and display-size changes.
 */
internal data class DockAnchor(val x: Float = 0.5f, val y: Float = 1f) {
    fun normalized() = DockAnchor(
        if (x.isFinite()) x.coerceIn(0f, 1f) else 0.5f,
        if (y.isFinite()) y.coerceIn(0f, 1f) else 1f,
    )
}

internal data class DockPoint(val x: Int, val y: Int)

internal data class DockTravel(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int) {
    fun clamp(point: DockPoint) = DockPoint(
        point.x.coerceIn(minX, maxX), point.y.coerceIn(minY, maxY),
    )

    fun point(anchor: DockAnchor): DockPoint {
        val a = anchor.normalized()
        return DockPoint(
            minX + ((maxX - minX) * a.x).roundToInt(),
            minY + ((maxY - minY) * a.y).roundToInt(),
        )
    }

    fun anchor(point: DockPoint, fallback: DockAnchor): DockAnchor {
        val p = clamp(point)
        return DockAnchor(
            if (maxX > minX) (p.x - minX).toFloat() / (maxX - minX) else fallback.x,
            if (maxY > minY) (p.y - minY).toFloat() / (maxY - minY) else fallback.y,
        ).normalized()
    }

    fun aboveKeyboard(top: Int?, screenHeight: Int, dockHeight: Int, margin: Int): DockTravel =
        if (top != null && top in 1 until screenHeight) {
            copy(maxY = (top - dockHeight - margin).coerceIn(minY, maxY))
        } else this

    companion object {
        fun fromDisplay(
            width: Int, height: Int, dockWidth: Int, dockHeight: Int,
            insetLeft: Int, insetTop: Int, insetRight: Int, insetBottom: Int, margin: Int,
        ): DockTravel {
            val left = (insetLeft + margin).coerceAtMost((width - dockWidth).coerceAtLeast(0))
            val top = (insetTop + margin).coerceAtMost((height - dockHeight).coerceAtLeast(0))
            return DockTravel(
                left, (width - insetRight - margin - dockWidth).coerceAtLeast(left),
                top, (height - insetBottom - margin - dockHeight).coerceAtLeast(top),
            )
        }
    }
}

internal fun exceedsDockTouchSlop(dx: Float, dy: Float, slop: Int): Boolean =
    dx * dx + dy * dy > slop.toFloat() * slop
