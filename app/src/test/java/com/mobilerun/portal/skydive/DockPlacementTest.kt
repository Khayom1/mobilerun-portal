package com.mobilerun.portal.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DockPlacementTest {
    // Galaxy A35-like physical screen. Insets and density depend on the actual device settings.
    private val portrait = DockTravel.fromDisplay(1080, 2340, 480, 180, 0, 92, 0, 72, 24)

    @Test fun defaultAtBottomCenter() {
        assertEquals(DockPoint(300, 2064), portrait.point(DockAnchor()))
    }

    @Test fun cornersRespectStatusNavigationAndCutout() {
        assertEquals(DockPoint(24, 116), portrait.point(DockAnchor(0f, 0f)))
        assertEquals(DockPoint(576, 2064), portrait.point(DockAnchor(1f, 1f)))
        assertEquals(DockPoint(24, 2064), portrait.clamp(DockPoint(-50, 9999)))
        assertEquals(DockPoint(576, 116), portrait.clamp(DockPoint(9999, -10)))
    }

    @Test fun keyboardTemporarilyMovesDockWithoutChangingPreferredAnchor() {
        val original = DockAnchor(0.75f, 1f)
        val visible = portrait.aboveKeyboard(1400, 2340, 180, 24)
        assertEquals(DockPoint(438, 1196), visible.clamp(portrait.point(original)))
        assertEquals(DockPoint(438, 2064), portrait.point(original))
    }

    @Test fun draggingWhileKeyboardOpenStoresActualVisiblePosition() {
        val visible = portrait.aboveKeyboard(1400, 2340, 180, 24)
        val point = visible.clamp(DockPoint(400, 1550))
        val anchor = portrait.anchor(point, DockAnchor())
        assertEquals(point, portrait.point(anchor))
        assertEquals(point, visible.clamp(portrait.point(anchor)))
    }

    @Test fun landscapeKeepsRelativePositionAndAvoidsSideBars() {
        val landscape = DockTravel.fromDisplay(2340, 1080, 480, 180, 88, 0, 80, 72, 24)
        assertEquals(DockPoint(112, 804), landscape.point(DockAnchor(0f, 1f)))
        assertEquals(DockPoint(1756, 24), landscape.point(DockAnchor(1f, 0f)))
    }

    @Test fun smallUsableAreaAndInvalidPreferenceNeverProduceInvalidRanges() {
        val tiny = DockTravel.fromDisplay(280, 240, 480, 180, 60, 100, 45, 90, 24)
        assertEquals(DockPoint(0, 60), tiny.point(DockAnchor(Float.NaN, Float.POSITIVE_INFINITY)))
        assertEquals(DockAnchor(0.5f, 1f), DockAnchor(Float.NaN, Float.POSITIVE_INFINITY).normalized())
        assertEquals(tiny.minY, tiny.aboveKeyboard(120, 240, 180, 24).maxY)
    }

    @Test fun tapsAndSmallJitterAreNotDrags() {
        assertFalse(exceedsDockTouchSlop(0f, 0f, 24))
        assertFalse(exceedsDockTouchSlop(12f, 12f, 24))
        assertFalse(exceedsDockTouchSlop(24f, 0f, 24))
        assertTrue(exceedsDockTouchSlop(25f, 0f, 24))
        assertTrue(exceedsDockTouchSlop(-18f, -18f, 24))
    }
}
