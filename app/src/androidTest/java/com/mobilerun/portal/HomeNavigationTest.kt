package com.mobilerun.portal

import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mobilerun.portal.config.ConfigManager
import com.mobilerun.portal.modes.AssistantModesActivity
import com.mobilerun.portal.ui.MainActivity
import com.mobilerun.portal.ui.settings.SettingsActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeNavigationTest {
    /** Drive the actual launcher views, with no account, microphone or remote session needed. */
    @Test
    fun launcherShortcutOpensLocalModes() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val monitor = inst.addMonitor(AssistantModesActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { home ->
                home.onActivity {
                    val modes = it.findViewById<View>(R.id.home_modes)
                    assertTrue(modes.isShown)
                    modes.performClick()
                }
                val modes = inst.waitForMonitorWithTimeout(monitor, 5000) as? AssistantModesActivity
                assertNotNull("Home → Modes", modes)
                inst.runOnMainSync {
                    assertTrue(modes!!.findViewById<View>(R.id.mode_new).isShown)
                    modes.finish()
                }
            }
        } finally {
            inst.removeMonitor(monitor)
        }
    }

    @Test
    fun settingsOpensToolsWithoutDuplicatingTheLauncher() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val config = ConfigManager.getInstance(inst.targetContext)
        val production = config.productionMode
        config.productionMode = false
        val monitor = inst.addMonitor(SettingsActivity::class.java.name, null, false)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { home ->
                home.onActivity {
                    assertFalse(it.findViewById<View>(R.id.home_tools_panel).isShown)
                    it.findViewById<View>(R.id.settings_button).performClick()
                }
                val settings = inst.waitForMonitorWithTimeout(monitor, 5000) as? SettingsActivity
                assertNotNull("Home → Settings", settings)
                inst.runOnMainSync { settings!!.findViewById<View>(R.id.settings_device_tools).performClick() }
                inst.waitForIdleSync()
                home.onActivity {
                    assertTrue(it.findViewById<View>(R.id.home_tools_panel).isShown)
                    assertFalse(it.findViewById<View>(R.id.home_masthead).isShown)
                    it.findViewById<View>(R.id.home_tools_back).performClick()
                }
                val returned = inst.waitForMonitorWithTimeout(monitor, 5000) as? SettingsActivity
                assertNotNull("Device tools → Settings", returned)
                inst.runOnMainSync { returned!!.finish() }
                inst.waitForIdleSync()
                home.onActivity { assertTrue(it.findViewById<View>(R.id.home_modes).isShown) }
            }
        } finally {
            inst.removeMonitor(monitor)
            config.productionMode = production
        }
    }
}
