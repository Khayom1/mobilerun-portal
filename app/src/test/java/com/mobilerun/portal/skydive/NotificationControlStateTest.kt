package com.mobilerun.portal.skydive

import org.junit.Assert.*
import org.junit.Test

class NotificationControlStateTest {
    @Test fun connectingOnlyAllowsStop() {
        val s = NotificationControlState(false, false, NotificationRecording.IDLE)
        assertNull(s.microphone); assertNull(s.keyboard); assertNull(s.record)
        assertEquals(NotificationControl.END, s.stop)
    }
    @Test fun liveUnmutedShowsFourIndependentActions() {
        val s = NotificationControlState(true, false, NotificationRecording.IDLE)
        assertEquals(NotificationControl.MUTE, s.microphone)
        assertEquals(NotificationControl.KEYBOARD, s.keyboard)
        assertEquals(NotificationControl.RECORD_START, s.record)
        assertEquals(NotificationControl.END, s.stop)
    }
    @Test fun microphoneLabelRepresentsDesiredState() {
        assertEquals(NotificationControl.UNMUTE, NotificationControlState(true, true, NotificationRecording.IDLE).microphone)
    }
    @Test fun bothStartingAndActiveCanStopWithoutEndingAssistant() {
        for (phase in listOf(NotificationRecording.STARTING, NotificationRecording.ACTIVE)) {
            val state = NotificationControlState(true, false, phase)
            assertEquals(NotificationControl.RECORD_STOP, state.record)
            assertNotEquals(state.record, state.stop)
        }
        assertNull(NotificationControlState(true, false, NotificationRecording.STOPPING).record)
    }
    @Test fun staleOrMissingNotificationCannotControlNewSession() {
        assertTrue(NotificationControlState.accepts("current", "current", true, false))
        assertFalse(NotificationControlState.accepts(null, "current", true, false))
        assertFalse(NotificationControlState.accepts("old", "current", true, false))
        assertFalse(NotificationControlState.accepts("current", "current", false, false))
        assertFalse(NotificationControlState.accepts("current", "current", true, true))
    }
}
