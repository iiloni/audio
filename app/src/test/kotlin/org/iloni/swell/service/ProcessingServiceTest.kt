package org.iloni.swell.service

import android.Manifest
import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.iloni.swell.MainActivity
import org.iloni.swell.R
import org.iloni.swell.SwellApplication
import org.iloni.swell.data.AudioSession
import org.iloni.swell.data.ProfileId
import org.iloni.swell.diagnostics.LogEvent
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.SessionState
import org.iloni.swell.dsp.ShadowDynamicsControl
import org.iloni.swell.dsp.ShadowEffectControl
import org.iloni.swell.routing.Connection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder

/** The entry points with the real container: the service, its notification, the tile and the receivers. */
@RunWith(AndroidJUnit4::class)
@Config(shadows = [ShadowEffectControl::class, ShadowDynamicsControl::class])
class ProcessingServiceTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val container = (app as SwellApplication).container
    private val processing = container.processing
    private val status get() = processing.state.value.status
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private var service: ServiceController<ProcessingService>? = null

    @After
    fun end() {
        service?.destroy()
        await("The effects are released") {
            container.effectController.state.value.sessions
                .isEmpty()
        }
    }

    /** The container works on other threads, and what it does ends up on this one. */
    private fun await(
        what: String,
        condition: () -> Boolean,
    ) {
        val end = System.nanoTime() + 10_000_000_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            assertTrue("Never happened: $what", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun setOn(on: Boolean) = runBlocking { container.settings.setProcessingOn(on) }

    private fun isOn() =
        runBlocking {
            container.settings.settings
                .first()
                .isProcessingOn
        }

    private fun activeProfile() =
        runBlocking {
            container.profiles.library
                .first()
                .activeId
        }

    private fun startedService() = shadowOf(app).nextStartedService?.component

    private fun startService(): ServiceController<ProcessingService> {
        setOn(true)
        val controller = Robolectric.buildService(ProcessingService::class.java).create().startCommand(0, 1)
        service = controller
        await("It runs") { status == ProcessingStatus.Running && container.processor.input.value != null }
        return controller
    }

    private fun shown(id: Int = ProcessingNotifications.RUNNING_ID): Notification? =
        notifications.activeNotifications.find { it.id == id }?.notification

    private val Notification.title get() = extras.getString(Notification.EXTRA_TITLE)
    private val Notification.text get() = extras.getString(Notification.EXTRA_TEXT)

    @Test
    fun `it runs in the foreground with the profile, the output and one action`() {
        val shadow = shadowOf(startService().get())
        val notification = shadow.lastForegroundNotification

        await("It has the profile") { shown()?.title == "My profile" }
        assertEquals("No output", shown()?.text)
        assertEquals(R.drawable.ic_notification, shown()?.smallIcon?.resId)
        assertEquals("Bypass", notification.actions.single().title)
        assertEquals(
            ComponentName(app, MainActivity::class.java),
            shadowOf(notification.contentIntent).savedIntent.component,
        )
    }

    @Test
    fun `the notification's action bypasses, and then resumes`() {
        val controller = startService()
        val bypass = shadowOf(shown()!!.actions.single().actionIntent)
        assertTrue(bypass.isForegroundService)

        controller.get().onStartCommand(bypass.savedIntent, 0, 2)
        await("It offers Resume") { shown()?.actions?.single()?.title == "Resume" }
        assertEquals(ProcessingStatus.Bypassed, status)
        assertEquals("Bypass / Off", shown()?.title)
        assertEquals("The app shows the same", ProfileId.BYPASS, activeProfile())
        assertFalse("Bypass keeps the service", shadowOf(controller.get()).isStoppedBySelf)

        controller.get().onStartCommand(shadowOf(shown()!!.actions.single().actionIntent).savedIntent, 0, 3)
        await("It offers Bypass") { shown()?.actions?.single()?.title == "Bypass" }
        assertEquals("My profile", shown()?.title)
        assertEquals(ProcessingStatus.Running, status)
    }

    @Test
    fun `a profile that is selected and changed in the app is applied`() {
        startService()
        container.announcedSessions.announce(SessionAnnouncement.Opened(AudioSession(41)))
        val profiles = container.profiles
        val car = runBlocking { profiles.create("Car", quieterBy(7f)) }

        runBlocking { profiles.select(car) }
        await("It is applied") { shown()?.title == "Car" && inputGainDb() == -7f }

        runBlocking { profiles.update(car, quieterBy(4f)) }
        await("The change is applied") { inputGainDb() == -4f }
    }

    private fun quieterBy(db: Float) = ProcessingSettings(HeadroomSettings(isAutomatic = false, manualGainDb = -db))

    private fun inputGainDb() =
        container.effectController.state.value.plan
            ?.spec
            ?.inputGain
            ?.leftDb

    @Test
    fun `a session gets an effect, and turning the processing off releases it and stops the service`() {
        val controller = startService()
        container.announcedSessions.announce(SessionAnnouncement.Opened(AudioSession(41)))
        await("It has an effect") {
            processing.state.value.sessions
                .singleOrNull()
                ?.effect is SessionState.Processing
        }

        processing.turnOff()
        await("It stops itself") { shadowOf(controller.get()).isStoppedBySelf }
        controller.destroy()
        service = null
        assertNull(shown())

        await("The effect is released") {
            container.effectController.state.value.sessions
                .isEmpty()
        }
        await("It is off") { status == ProcessingStatus.Off }
    }

    @Test
    fun `with the app closed, another output gets its profile, and the notification has both`() {
        runBlocking {
            val profiles = container.profiles
            profiles.bind(Connection.Wired, profiles.create("Cable"))
        }
        startService()
        val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        val cable = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES).build()

        audio.setAudioDevicesForAttributes(media, ImmutableList.of(cable))
        audio.addOutputDevice(cable, true)

        await("Its profile is active") { shown()?.title == "Cable" && shown()?.text == "Wired audio" }
        val events =
            container.eventLog.entries.value
                .map { it.event }
        assertTrue("$events", LogEvent.ServiceChanged(ProcessingStatus.Running) in events)
        assertTrue("$events", LogEvent.ProfileChosen("Cable", isBound = true) in events)
    }

    @Test
    fun `it works without the permission for notifications`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        startService()

        assertEquals(ProcessingStatus.Running, status)
    }

    @Test
    fun `a start that Android refuses to the running service is shown, and it gives up`() {
        setOn(true)
        val controller = Robolectric.buildService(ProcessingService::class.java).create()
        shadowOf(controller.get()).setThrowInStartForeground(ForegroundServiceStartNotAllowedException("background"))
        controller.startCommand(0, 1)
        controller.destroy()

        await("It says so") { status == ProcessingStatus.Failed(ServiceFailure.START_REFUSED, "background") }
        assertEquals("Sound processing isn't running", shown(ProcessingNotifications.FAILURE_ID)?.title)
        assertEquals(R.drawable.ic_notification, shown(ProcessingNotifications.FAILURE_ID)?.smallIcon?.resId)
    }

    @Test
    fun `the manifest declares the type that a start after a restart needs`() {
        val component = ComponentName(app, ProcessingService::class.java)
        val info = app.packageManager.getServiceInfo(component, 0)

        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, info.foregroundServiceType)
        assertFalse(info.exported)
    }

    @Test
    fun `it starts after a restart and an update, if it is on`() {
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) {
            setOn(false)
            receive(action)
            // Gets in line behind what the receiver asked for.
            runBlocking { processing.startIfOn().join() }
            assertNull(action, startedService())

            setOn(true)
            receive(action)
            await("$action starts it") { startedService() == ComponentName(app, ProcessingService::class.java) }
        }
    }

    /** Through the manifest, so that the receiver has a broadcast to finish. */
    private fun receive(action: String) {
        app.sendBroadcast(Intent(action).setClass(app, StartReceiver::class.java))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `a player that opens a session starts it, if it is on`() {
        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 3)
        setOn(true)

        app.sendBroadcast(
            Intent(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 41),
        )

        await("It starts") { startedService() == ComponentName(app, ProcessingService::class.java) }
    }

    @Test
    fun `the tile shows and switches the processing`() {
        val tile = Robolectric.buildService(ProcessingTile::class.java).create().get()
        tile.onStartListening()
        await("It is off") { tile.qsTile.state == Tile.STATE_INACTIVE }

        tile.onClick()
        await("It starts") { startedService() == ComponentName(app, ProcessingService::class.java) }
        assertTrue(isOn())
        startService()
        await("It is on") { tile.qsTile.state == Tile.STATE_ACTIVE }

        processing.setBypassed(true)
        await("It says that it is bypassed") { tile.qsTile.subtitle == "Bypassed" }
        assertEquals(Tile.STATE_ACTIVE, tile.qsTile.state)

        tile.onClick()
        await("It is turned off") { !isOn() }
        tile.onStopListening()
    }

    @Test
    fun `the end of a test ends the container's work`() {
        app.onTerminate()

        assertTrue("Nothing starts any more", processing.turnOn().isCancelled)
    }

    @Test
    fun `the tile has Swell's mark`() {
        val tile = app.packageManager.getServiceInfo(ComponentName(app, ProcessingTile::class.java), 0)

        assertEquals(R.drawable.ic_notification, tile.icon)
    }

    @Test
    fun `a long press on the tile opens the app`() {
        val intent = Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(app.packageName)
        val target = app.packageManager.resolveActivity(intent, 0)

        assertNotNull(target)
        assertEquals(MainActivity::class.java.name, target!!.activityInfo.name)
    }
}
