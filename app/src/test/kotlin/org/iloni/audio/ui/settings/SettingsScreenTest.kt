package org.iloni.audio.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.audio.data.Appearance
import org.iloni.audio.data.ThemeMode
import org.iloni.audio.diagnostics.AppInfo
import org.iloni.audio.diagnostics.BatteryUse
import org.iloni.audio.diagnostics.Conflict
import org.iloni.audio.service.DumpPermission
import org.iloni.audio.service.EnhancedAccess
import org.iloni.audio.service.EnhancedDetection
import org.iloni.audio.service.ServiceFailure
import org.iloni.audio.service.ShizukuState
import org.iloni.audio.ui.SystemScreens
import org.iloni.audio.ui.banners.MainSwitch
import org.iloni.audio.ui.theme.AudioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private const val COVER = "w360dp-h840dp"
private const val TABLET = "w1280dp-h800dp-land"

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = COVER)
class SettingsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(SettingsState(MainSwitch(isOn = false)))
    private var setup by mutableStateOf(
        DetectionSetup(
            detection = EnhancedDetection.Unavailable(EnhancedAccess.entries.toSet()),
            missing = EnhancedAccess.entries.toSet(),
            shizuku = ShizukuState.NOT_RUNNING,
            adbCommand = "adb shell pm grant app DUMP",
        ),
    )
    private val log = mutableListOf<String>()

    private fun row(text: String): SemanticsNodeInteraction =
        compose.onNode(hasText(text) and hasClickAction()).performScrollTo()

    private fun showSettings(fontScale: Float = 1f) =
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                AudioTheme {
                    SettingsScreen(
                        state = state,
                        actions =
                            SettingsActions(
                                onMain = { log += "main $it" },
                                onDismiss = { log += "dismiss $it" },
                                onThemeMode = { log += "theme $it" },
                                onDynamicColor = { log += "dynamic $it" },
                                onLegacyMode = { log += "legacy $it" },
                                onSpectrumNormalized = { log += "spectrum $it" },
                                onAllowBluetooth = { log += "bluetooth" },
                                onSaveBackup = { log += "save" },
                                onImport = { log += "import" },
                                onOpenDetection = { log += "detection" },
                                onOpenUpdates = { log += "updates" },
                                onOpenDiagnostics = { log += "diagnostics" },
                            ),
                        screens = SystemScreens(compose.activity),
                        appInfo = AppInfo("Audio", "org.iloni.audio", "1.2.3", 1_300_000_007, true),
                    )
                }
            }
        }

    private fun showDetection() =
        compose.setContent {
            AudioTheme {
                DetectionScreen(
                    setup = setup,
                    onGrantThroughShizuku = { log += "grant" },
                    onCopyCommand = { log += "copy" },
                    screens = SystemScreens(compose.activity),
                    onBack = { log += "back" },
                )
            }
        }

    @Test
    fun `the main switch comes first and says what it does`() {
        showSettings()
        compose.onNodeWithText("Profiles don't affect audio until processing is on.").assertIsDisplayed()
        row("Sound processing").assertIsOff().performClick()

        state = state.copy(main = MainSwitch(isOn = true))
        compose.onNodeWithText("Active profile is applied to playing apps.").assertIsDisplayed()
        row("Sound processing").assertIsOn().performClick()

        state = state.copy(isBypassed = true)
        compose.onNodeWithText("Active profile is Bypass", substring = true).assertIsDisplayed()
        assertEquals(listOf("main true", "main false"), log)
    }

    @Test
    fun `processing that failed can be tried again`() {
        state = state.copy(main = MainSwitch(isOn = true, ServiceFailure.START_REFUSED))
        showSettings()

        compose.onNodeWithText("Android blocked background startup.").assertIsDisplayed()
        row("Try again").performClick()
        assertEquals(listOf("main true"), log)
    }

    @Test
    fun `missing notifications only matter while it is on`() {
        state = state.copy(showsNotifications = false)
        showSettings()
        compose.onNodeWithText("Notifications are off").assertDoesNotExist()

        state = state.copy(main = MainSwitch(isOn = true))
        compose.onNodeWithText("Notifications are off").assertExists()
    }

    @Test
    fun `every conflict has a banner that can be dismissed for good`() {
        state = state.copy(conflicts = listOf(Conflict.SamsungEffects), battery = BatteryUse.Unrestricted)
        showSettings()

        compose.onNodeWithText("Audio can't tell if they're on", substring = true).assertExists()
        row("Don't show again").performClick()
        assertEquals(listOf("dismiss SamsungEffects"), log)

        state = state.copy(conflicts = Conflict.entries, battery = BatteryUse.Restricted)
        compose.onNodeWithText("Battery limits may stop processing").assertExists()
        compose.onNodeWithText("Sound Assistant is installed").assertExists()
        compose.onNodeWithText("Restricted. Android stops processing in the background.").assertExists()
    }

    @Test
    fun `each setting says what it is and can be changed`() {
        state = state.copy(appearance = Appearance(ThemeMode.Dark, useDynamicColor = true))
        showSettings()

        row("Dark").assertIsSelected()
        row("Light").performClick()
        row("Wallpaper colors").assertIsOn().performClick()
        row("Legacy Mode").assertIsOff().performClick()
        row("Fill graph height").assertIsOff().performClick()
        row("Save backup").performClick()
        row("Restore backup").performClick()
        row("Enhanced detection").performClick()
        row("Updates").performClick()
        row("Diagnostics").performClick()

        val expected =
            "theme Light, dynamic false, legacy true, spectrum true, save, import, detection, updates, diagnostics"
        assertEquals(expected.split(", "), log)
        compose.onNodeWithText("Version 1.2.3 (1300000007)").assertExists()
    }

    @Test
    fun `the permission for nearby devices is only asked for while it is missing`() {
        showSettings()
        compose.onNodeWithText("Allow Nearby devices").assertDoesNotExist()

        state = state.copy(canReadBluetooth = false)
        compose.onNodeWithText("Tells Bluetooth devices with the same name apart", substring = true).assertExists()
        row("Allow Nearby devices").performClick()
        assertEquals(listOf("bluetooth"), log)
    }

    @Test
    fun `enhanced detection says how it is doing`() {
        showSettings()

        fun says(
            text: String,
            detection: EnhancedDetection,
        ) {
            state = state.copy(detection = detection)
            compose.onNodeWithText(text, substring = true).assertExists()
        }
        says("Not set up.", EnhancedDetection.Unavailable(EnhancedAccess.entries.toSet()))
        says("1 step remaining", EnhancedDetection.Unavailable(setOf(EnhancedAccess.DUMP_PERMISSION)))
        says("Active. Nothing playing.", EnhancedDetection.Working(emptyList()))
        says(
            "Couldn't read what's playing",
            EnhancedDetection.Failing(EnhancedDetection.Problem.NOT_READ, emptyList()),
        )

        state = state.copy(legacyMode = true)
        compose.onNodeWithText("Not used while Legacy Mode is on.").assertExists()
    }

    @Test
    fun `everything can be reached and tapped with the largest text`() {
        state = state.copy(main = MainSwitch(isOn = true), conflicts = Conflict.entries, canReadBluetooth = false)
        showSettings(fontScale = 2f)

        listOf(
            "Sound processing",
            "Battery use",
            "Enhanced detection",
            "Legacy Mode",
            "Dark",
            "Save backup",
            "Diagnostics",
        ).forEach { row(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp) }
        listOf(
            "Change battery use",
            "Open Sound Assistant",
            "Open sound settings",
        ).forEach { row(it).assertIsDisplayed() }
    }

    @Test
    fun `a row above that is brought into view is not covered by the title`() {
        showSettings()
        row("Diagnostics")

        val row = row("Legacy Mode").getBoundsInRoot()
        val title = compose.onNode(hasText("Settings") and isHeading()).getBoundsInRoot()
        assertTrue("$row, $title", row.top >= title.bottom)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `rows on a tablet stay no wider than is good to read`() {
        showSettings()

        val bounds = row("Sound processing").getBoundsInRoot()
        assertTrue("$bounds", bounds.width <= 640.dp && bounds.left > 200.dp)
    }

    @Test
    fun `setting up enhanced detection explains both steps`() {
        showDetection()

        compose.onNodeWithText("Shizuku isn't running", substring = true).assertExists()
        row("Allow with Shizuku").assertIsNotEnabled()
        compose.onNodeWithText("adb shell pm grant app DUMP").assertExists()
        compose.onNodeWithText("never receives your notifications", substring = true).assertExists()
        compose.onNodeWithText("Allow restricted settings", substring = true).assertExists()
        row("Open notification access").assertIsEnabled()
        row("Copy command").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("copy", "back"), log)
    }

    @Test
    fun `Shizuku can be used once it runs, but not twice at a time`() {
        setup = setup.copy(shizuku = ShizukuState.NOT_ALLOWED)
        showDetection()
        row("Allow with Shizuku").performClick()
        assertEquals(listOf("grant"), log)

        setup = setup.copy(isGranting = true)
        row("Allow with Shizuku").assertIsNotEnabled()
        setup = setup.copy(isGranting = false, lastResult = DumpPermission.Result.FAILED)
        compose.onNodeWithText("Try the ADB command below", substring = true).assertExists()
        setup = setup.copy(shizuku = ShizukuState.REFUSED, lastResult = DumpPermission.Result.REFUSED)
        row("Allow with Shizuku").assertIsNotEnabled()
        compose.onNodeWithText("Shizuku permission was denied.").assertExists()
        setup = setup.copy(shizuku = ShizukuState.READY)
        compose.onNodeWithText("Shizuku permission was denied.").assertDoesNotExist()
    }

    @Test
    fun `a step that is done only says so`() {
        setup = setup.copy(missing = setOf(EnhancedAccess.NOTIFICATION_ACCESS))
        showDetection()

        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithText("Allow with Shizuku").assertDoesNotExist()
        row("Open notification access").assertIsEnabled()
    }

    @Test
    fun `Diagnostics shows all lines and copies the bundle`() {
        val lines = List(40) { DiagnosticsLine("Label $it", "Value $it") }
        compose.setContent {
            AudioTheme {
                DiagnosticsScreen(
                    listOf(DiagnosticsSection("Now", lines)),
                    onCopy = { log += "copy" },
                    onBack = {},
                )
            }
        }

        compose.onNodeWithText("Copy debug bundle").assertIsDisplayed().performClick()
        compose.onNodeWithText("Value 39").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("copy"), log)
    }
}
