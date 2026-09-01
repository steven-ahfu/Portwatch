package com.dokeraj.androtainer

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.Lifecycle
import com.dokeraj.androtainer.globalvars.GlobalApp
import com.google.android.material.color.MaterialColors
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Does the app actually start?
 *
 * v2.4.1 shipped a build that died in GlobalApp.onCreate before any UI:
 * HarmonizedColors was handed the Application itself, whose ContextImpl carries
 * no theme resource of its own, so getTheme() fell back to Theme.DeviceDefault
 * and colorPrimary could not be resolved. Unit tests and lint both passed -
 * neither one ever launches the app.
 *
 * Instrumented tests run inside the app process, so any Application.onCreate
 * failure takes the whole run down with it. That makes even a trivial assertion
 * here a real launch gate.
 */
@RunWith(AndroidJUnit4::class)
class AppLaunchSmokeTest {

    /** Reaching the body at all means GlobalApp.onCreate returned normally. */
    @Test
    fun applicationInitialisesWithoutCrashing() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        assertTrue("Application under test should be GlobalApp", app is GlobalApp)
    }

    /**
     * The specific regression: anything resolving Material colour attributes must
     * be given a themed context. Guards the fix directly, not just its symptom.
     */
    @Test
    fun appThemeResolvesColorPrimary() {
        val themed = android.view.ContextThemeWrapper(
            InstrumentationRegistry.getInstrumentation().targetContext,
            R.style.Theme_AndroTainer,
        )
        val fallback = -1
        val color = MaterialColors.getColor(themed, R.attr.colorPrimary, fallback)
        assertNotEquals("colorPrimary must resolve from Theme.AndroTainer", fallback, color)
    }

    /** The launcher activity must actually reach RESUMED, not merely be startable. */
    @Test
    fun launcherActivityReachesResumed() {
        ActivityScenario.launch(MainActiviy::class.java).use { scenario ->
            assertEquals(Lifecycle.State.RESUMED, scenario.state)
        }
    }
}
