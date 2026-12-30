package com.mobilerun.portal.skydive

import org.junit.Assert.*
import org.junit.Test

class DockAppearanceTest {
    @Test fun defaultFootprintIncludesRecordingButton() {
        val style = DockAppearance.decode(null, 100)
        assertEquals(DockAppearance(), style)
        assertEquals(220, style.size.widthDp)
        assertEquals(58, style.size.heightDp)
    }

    @Test fun recorderCannotStartOrStopWhileUnavailableOrBusy() {
        for (active in listOf(false, true)) for (busy in listOf(false, true)) {
            assertEquals(DockRecordingState.UNAVAILABLE, DockRecordingState.of(false, active, busy))
        }
        assertEquals(DockRecordingState.IDLE, DockRecordingState.of(true, false, false))
        assertEquals(DockRecordingState.STARTING, DockRecordingState.of(true, false, true))
        assertEquals(DockRecordingState.ACTIVE, DockRecordingState.of(true, true, false))
        assertEquals(DockRecordingState.STOPPING, DockRecordingState.of(true, true, true))
        assertEquals(setOf(DockRecordingState.IDLE, DockRecordingState.ACTIVE),
            DockRecordingState.entries.filter { it.actionable }.toSet())
    }

    @Test fun preferenceValuesAreBoundedAndStable() {
        assertEquals(DockSize.STANDARD, DockSize.decode("older-or-future-size"))
        for (s in DockSize.entries) for (a in 40..100) {
            assertEquals(DockAppearance(s, a), DockAppearance.decode(s.name, a))
        }
        assertEquals(40, DockAppearance.decode(null, -500).opacity)
        assertEquals(100, DockAppearance.decode(null, 900).opacity)
    }

    @Test fun compactKeepsEveryTargetReachableAndVisualSizesActuallyDiffer() {
        DockSize.entries.forEach {
            assertTrue(it.targetDp >= 48)
            assertTrue(it.visibleDp <= it.targetDp)
        }
        DockSize.entries.zipWithNext().forEach { (a, b) ->
            assertTrue(a.widthDp < b.widthDp && a.heightDp < b.heightDp && a.visibleDp < b.visibleDp)
        }
    }

    @Test fun resizedBarStaysInsideRotatedDisplayAndAboveImeWithoutOverwritingAnchor() {
        for ((w,h) in listOf(320 to 700, 700 to 320)) for (size in DockSize.entries) {
            val full = DockTravel.fromDisplay(w, h, size.widthDp, size.heightDp, 6, 24, 12, 22, 8)
            val ime = full.aboveKeyboard(h / 2, h, size.heightDp, 8)
            for (x in listOf(0f, 0.5f, 1f)) for (y in listOf(0f, 0.5f, 1f)) {
                val saved = DockAnchor(x,y)
                val usual = full.point(saved)
                val adjusted = ime.clamp(usual)
                assertTrue(adjusted.x >= 14 && adjusted.x + size.widthDp <= w - 20)
                assertTrue(adjusted.y >= 32 && adjusted.y + size.heightDp <= h / 2 - 8)
                assertEquals(usual, full.clamp(full.point(saved)))
            }
        }
    }
}
