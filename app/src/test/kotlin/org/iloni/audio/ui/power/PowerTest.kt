package org.iloni.audio.ui.power

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.iloni.audio.data.AppSettings
import org.iloni.audio.data.FakeProfiles
import org.iloni.audio.data.ProfileId
import org.iloni.audio.dsp.ControllerState
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.service.ActiveProcessing
import org.iloni.audio.service.FakeSettings
import org.iloni.audio.service.Processing
import org.iloni.audio.service.ProcessingStatus
import org.iloni.audio.service.SelectedProfile
import org.iloni.audio.service.ServiceFailure
import org.iloni.audio.service.ServiceHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PowerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private object NoHost : ServiceHost {
        override fun start() = Unit

        override fun showFailure(failure: ServiceFailure) = Unit

        override fun hideFailure() = Unit
    }

    private val scope = CoroutineScope(Dispatchers.Main)
    private val settings = FakeSettings(AppSettings(isProcessingOn = true))
    private val profiles = FakeProfiles("Commute", "Car")
    private var power: Power? = null

    private val status get() = compose.runOnIdle { checkNotNull(power).state.status }

    @Before
    fun allowNotifications() =
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @After
    fun stop() = scope.cancel()

    private fun show() {
        val active = SelectedProfile(profiles, settings)
        val processing =
            Processing(settings, active, MutableStateFlow(null), MutableStateFlow(ControllerState()), NoHost, scope)
        val sources = PowerSources(settings, active, processing)
        compose.setContent { power = rememberPower(sources) }
        compose.waitForIdle()
    }

    private fun tap(isOn: Boolean) = compose.runOnUiThread { checkNotNull(power).onChange(isOn) }

    @Test
    fun `off selects Bypass, and on the last profile`() {
        runBlocking { profiles.select("Car") }
        show()
        assertEquals(PowerStatus.On, status)

        tap(false)
        assertEquals(PowerStatus.Bypassed, status)
        assertEquals(FakeProfiles.BYPASS, profiles.active)

        tap(true)
        assertEquals(PowerStatus.On, status)
        assertEquals("Car", profiles.active)
    }

    @Test
    fun `quick taps end where the last one says`() {
        show()

        repeat(5) { tap(it % 2 == 1) }

        assertEquals(PowerStatus.Bypassed, status)
        assertEquals(FakeProfiles.BYPASS, profiles.active)
        assertTrue(settings.settings.value.isProcessingOn)
    }

    @Test
    fun `a tap that is not stored is taken back`() {
        profiles.isFull = true
        show()

        tap(false)

        assertEquals(PowerStatus.On, status)
        assertEquals("Commute", profiles.active)
    }

    @Test
    fun `while the processing is off, a tap turns it on and leaves Bypass`() {
        settings.settings.value = AppSettings(isProcessingOn = false, lastProfile = profiles.id("Car"))
        runBlocking { profiles.select(ProfileId.BYPASS) }
        show()
        assertEquals(PowerStatus.Off, status)

        tap(true)

        assertEquals(PowerStatus.On, status)
        assertTrue(settings.settings.value.isProcessingOn)
        assertEquals("Car", profiles.active)
    }

    @Test
    fun `it waits for the answer about notifications`() {
        shadowOf(compose.activity.application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        settings.settings.value = AppSettings(isProcessingOn = false)
        show()

        tap(true)

        assertEquals(PowerStatus.Off, status)
        assertFalse(settings.settings.value.isProcessingOn)
    }

    @Test
    fun `nothing to resume stays Bypass`() {
        runBlocking {
            profiles.select(ProfileId.BYPASS)
            profiles.setDefault(ProfileId.BYPASS)
        }
        show()

        tap(true)

        assertEquals(PowerState(PowerStatus.Bypassed, hasProfile = false), compose.runOnIdle { power?.state })
    }

    @Test
    fun `a failure shows as off, whatever is selected`() {
        val failed = ProcessingStatus.Failed(ServiceFailure.ERROR, null)
        val active = ActiveProcessing("Car", ProcessingSettings())
        val on = AppSettings(isProcessingOn = true)

        assertEquals(PowerStatus.Off, powerOf(on, failed, active).status)
        assertEquals(PowerStatus.On, powerOf(on, ProcessingStatus.Running, active).status)
        assertEquals(PowerStatus.On, powerOf(AppSettings(isRead = false), ProcessingStatus.Running, active).status)
    }
}
