package com.mobilerun.portal

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobilerun.portal.ui.AppLanguage
import com.mobilerun.portal.ui.settings.SettingsActivity
import org.hamcrest.Matchers.allOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortalLanguagePickerTest {
    @Test
    fun selectEachLanguageAndKeepItAfterReopeningSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var before = LocaleListCompat.getEmptyLocaleList()
        ActivityScenario.launch(SettingsActivity::class.java).use {
            it.onActivity { before = AppCompatDelegate.getApplicationLocales() }
        }
        try {
            for ((code, native, label) in listOf(
                Triple("tg", "Тоҷикӣ", "Ба ChatGPT навиштан"),
                Triple("ru", "Русский", "Написать ChatGPT"),
                Triple("en", "English", "Type to ChatGPT"),
            )) {
                ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                    scenario.onActivity { it.findViewById<View>(R.id.row_language).performClick() }
                    onView(allOf(withId(R.id.language_option_title), withText(native))).perform(click())
                    instrumentation.waitForIdleSync()
                    scenario.onActivity { assertEquals(code, AppLanguage.current(it).tag) }
                }
                ActivityScenario.launch(SettingsActivity::class.java).use { reopened ->
                    reopened.onActivity {
                        assertEquals(native, it.findViewById<TextView>(R.id.text_language_value).text.toString())
                        assertEquals(label, it.getString(R.string.skydive_type))
                        assertEquals(code, AppCompatDelegate.getApplicationLocales()[0]?.language)
                    }
                }
            }
        } finally {
            ActivityScenario.launch(SettingsActivity::class.java).use {
                it.onActivity { AppCompatDelegate.setApplicationLocales(before) }
            }
        }
    }
}
