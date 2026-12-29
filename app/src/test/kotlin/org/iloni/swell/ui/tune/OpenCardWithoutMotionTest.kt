package org.iloni.swell.ui.tune

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.ComposeUiTestConfig
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.ui.theme.SwellTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** With Android's setting that removes animations. */
@RunWith(AndroidJUnit4::class)
class OpenCardWithoutMotionTest {
    @get:Rule
    val compose =
        createAndroidComposeRule<ComponentActivity>(
            ComposeUiTestConfig(
                effectContext =
                    object : MotionDurationScale {
                        override val scaleFactor = 0f
                    },
            ),
        )

    private var open by mutableStateOf<Module?>(null)
    private lateinit var card: OpenCard

    @Test
    fun `a card opens and closes at once`() {
        compose.setContent { SwellTheme { card = rememberOpenCard(open, onClose = { open = null }) } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        listOf(Module.Limiter to 1f, null to 0f).forEach { (next, progress) ->
            compose.runOnUiThread { open = next }
            compose.waitForIdle()
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            assertEquals(progress, card.progress)
            assertEquals(next, card.module)
        }
    }
}
