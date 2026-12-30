package com.mobilerun.portal.skydive

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobilerun.portal.R
import com.mobilerun.portal.ui.settings.SettingsActivity
import org.hamcrest.Matcher
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the real Settings row. Does not sign in, launch a session or require microphone access. */
@RunWith(AndroidJUnit4::class)
class DockAppearanceSettingsTest {
    private fun openAppearance() = onView(withResourceName("settings_dock_appearance")).perform(click())
    private fun progress(value: Int) = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(SeekBar::class.java)
        override fun getDescription() = "set slider to $value"
        override fun perform(ui: UiController, v: View) {
            (v as SeekBar).progress = value
            ui.loopMainThreadUntilIdle()
        }
    }
    private fun assertPreview(opacity: Int, size: DockSize) {
        onView(withId(R.id.dockPreview)).check { v, missing ->
            if (missing != null) throw missing
            val bar = (v as ViewGroup).getChildAt(0) as ViewGroup
            assertEquals(opacity / 100f, bar.alpha, 0.001f)
            assertEquals(3, bar.childCount)
            val density = bar.resources.displayMetrics.density
            for (i in 0 until bar.childCount) {
                val button = bar.getChildAt(i)
                assertEquals(size.targetDp * density, button.width.toFloat(), 1f)
                assertEquals(size.targetDp * density, button.height.toFloat(), 1f)
            }
        }
    }

    @Test fun adjustPreviewCancelApplyReopenAndRestore() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = DockAppearancePrefs(ctx)
        val before = prefs.read()
        // Appearance must never reset the saved drag anchor or require creating a live session.
        val anchor = ctx.getSharedPreferences("skydive_dock_position", Context.MODE_PRIVATE)
        val positionBefore = anchor.all.toMap()
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use {
                openAppearance()
                onView(withId(R.id.dockSize)).perform(progress(DockSize.LARGE.ordinal))
                onView(withId(R.id.dockOpacity)).perform(progress(45))
                assertPreview(45, DockSize.LARGE)
                onView(withText(R.string.cancel)).perform(click())
                assertEquals(before, prefs.read())
                openAppearance()
                onView(withId(R.id.dockSize)).perform(progress(DockSize.COMPACT.ordinal))
                onView(withId(R.id.dockOpacity)).perform(progress(55))
                onView(withText(R.string.trigger_editor_apply)).perform(click())
            }
            ActivityScenario.launch(SettingsActivity::class.java).use {
                openAppearance()
                assertPreview(55, DockSize.COMPACT)
                onView(withId(R.id.dockDefaults)).perform(click())
                assertPreview(100, DockSize.STANDARD)
                onView(withText(R.string.trigger_editor_apply)).perform(click())
                assertEquals(DockAppearance(), prefs.read())
                assertEquals(positionBefore, anchor.all)
            }
        } finally {
            prefs.save(before)
        }
    }
}
