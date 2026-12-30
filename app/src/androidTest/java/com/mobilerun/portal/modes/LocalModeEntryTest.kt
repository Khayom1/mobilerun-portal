package com.mobilerun.portal.modes

import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobilerun.portal.R
import com.mobilerun.portal.skydive.SkydiveSayActivity
import com.mobilerun.portal.skydive.SkydiveState
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalModeEntryTest {
    @Test fun saveDuringLiveEditThenReopenAndFindFromTheKeyboard() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "Санҷиш " + System.nanoTime().toString().takeLast(8)
        val original = SkydiveState.phase
        try {
            SkydiveState.set(SkydiveState.Phase.Connecting) // no real screen capture, microphone or server
            ActivityScenario.launch<AssistantModesActivity>(AssistantModesActivity.newModeIntent(ctx)).use { modes ->
                onView(withId(R.id.mode_edit_name)).perform(replaceText(name), closeSoftKeyboard())
                onView(withId(R.id.mode_edit_instructions)).perform(replaceText("Танҳо санҷиш"), closeSoftKeyboard())
                modes.recreate() // Unsaved private draft survives rotation without going to disk.
                onView(withId(android.R.id.button1)).perform(click())
                assertEquals(name, ModeStore.read(ctx).entries.single { it.name == name }.name)
                modes.recreate()
                modes.onActivity { activity ->
                    val list = activity.findViewById<android.widget.LinearLayout>(R.id.mode_list)
                    assertTrue((0 until list.childCount).any {
                        list.getChildAt(it).findViewById<TextView>(R.id.mode_item_name).text.toString() == name
                    })
                }
            }
            ActivityScenario.launch(SkydiveSayActivity::class.java).use {
                onView(withId(R.id.skydive_say_text)).perform(replaceText("режими " + name + "ро фаъол кун"), closeSoftKeyboard())
                onView(withId(R.id.skydive_say_send)).perform(click())
                onView(withId(R.id.mode_launch_details)).check { view, e ->
                    if (e != null) throw e
                    assertTrue((view as TextView).text.toString().contains(name))
                }
                // This confirms only the stop; no permission grant/session was transferred.
                onView(withId(R.id.assistant_continue)).perform(click())
                onView(withId(R.id.mode_launch_status)).check { view, e ->
                    if (e != null) throw e
                    assertEquals(view.context.getString(R.string.mode_switch_ready), (view as TextView).text.toString())
                }
                onView(withId(R.id.assistant_cancel)).perform(click())
            }
            assertNull(ModeStore.read(ctx).active)
            assertTrue(ModeStore.read(ctx).entries.any { it.name == name })
        } finally {
            ModeStore.update(ctx) { b -> b.entries.firstOrNull { it.name == name }?.let { b.delete(it.id) } ?: b }
            SkydiveState.set(original)
        }
    }
}
