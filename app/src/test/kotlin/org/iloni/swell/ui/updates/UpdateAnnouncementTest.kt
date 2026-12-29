package org.iloni.swell.ui.updates

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.iloni.swell.ui.theme.SwellTheme
import org.iloni.swell.updates.AppUpdater
import org.iloni.swell.updates.FakeGitHub
import org.iloni.swell.updates.FakePackages
import org.iloni.swell.updates.UpdateStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateAnnouncementTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(Job() + Dispatchers.Default)
    private val gitHub = FakeGitHub().apply { publish(ByteArray(10)) }
    private val updater by lazy {
        val store =
            UpdateStore(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("u.preferences_pb") })
        AppUpdater(true, folder.root.resolve("updates"), gitHub.client, FakePackages(), store, scope)
    }
    private var canInterrupt by mutableStateOf(false)
    private var views = 0

    @After
    fun end() = scope.cancel()

    private fun showFound() {
        runBlocking { updater.checkIfDue().join() }
        compose.setContent { SwellTheme { UpdateAnnouncement(updater, canInterrupt) { views++ } } }
    }

    private fun assertShown(isShown: Boolean) {
        compose.waitForIdle()
        val found = compose.onAllNodesWithText("Version 0.2.0 is available").fetchSemanticsNodes()
        assertEquals(isShown, found.isNotEmpty())
    }

    private fun assertRemembered() {
        compose.waitUntil(timeoutMillis = 10_000) {
            runBlocking { updater.store.memory.first() }.announcedCode == 1_300_000_012L
        }
        assertShown(false)
    }

    @Test
    fun `it waits for a moment, and then stays until it is answered`() {
        showFound()
        assertShown(false)

        canInterrupt = true
        assertShown(true)
        // The dialog takes the focus from the window.
        canInterrupt = false
        assertShown(true)

        compose.onNodeWithText("Later").performClick()
        assertRemembered()
        assertEquals(0, views)
    }

    @Test
    fun `it leads to the update`() {
        canInterrupt = true
        showFound()

        compose.onNodeWithText("View update").performClick()

        assertRemembered()
        assertEquals(1, views)
    }
}
