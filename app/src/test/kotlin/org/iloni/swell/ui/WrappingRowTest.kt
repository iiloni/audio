package org.iloni.swell.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.iloni.swell.ui.theme.SwellTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WrappingRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tapped = mutableListOf<String>()

    /** In lines of two. */
    private fun show(
        fontScale: Float = 1f,
        control: @Composable (name: String) -> Unit,
    ) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            SwellTheme {
                Box(Modifier.testTag("around").padding(24.dp)) {
                    WrappingRow(Modifier.width(248.dp)) { listOf("a", "b", "c", "d").forEach { control(it) } }
                }
            }
        }
    }

    @Composable
    private fun Chip(name: String) =
        FilterChip(
            selected = false,
            onClick = { tapped += name },
            // Robolectric's own fonts are higher than a phone's, and would make the chip higher too.
            label = { Spacer(Modifier.size(20.dp)) },
            modifier = Modifier.testTag(name).width(120.dp),
        )

    private fun bounds(name: String) = compose.onNodeWithTag(name).getBoundsInRoot()

    private fun assertEven() {
        assertEquals(8f, (bounds("b").left - bounds("a").right).value, 0.6f)
        assertEquals(8f, (bounds("c").top - bounds("a").bottom).value, 0.6f)
        assertEquals(bounds("a").left, bounds("c").left)
    }

    @Test
    fun `chips are as far apart in both directions, and can be touched in 48 dp`() {
        show { Chip(it) }

        assertEven()
        compose.onNodeWithTag("a").assertHeightIsEqualTo(32.dp).assertTouchHeightIsEqualTo(48.dp)
    }

    @Test
    fun `buttons are too, also with large text`() {
        show(fontScale = 2f) { name ->
            Button(onClick = {}, modifier = Modifier.testTag(name).width(120.dp)) { Text(name) }
        }

        assertEven()
    }

    @Test
    fun `a tap between two lines reaches the nearer chip`() {
        show { Chip(it) }
        val upper = bounds("a")
        val lower = bounds("c")

        listOf(upper.top - 7.dp, upper.bottom + 3.dp, lower.top - 3.dp, lower.bottom + 7.dp).forEach { y ->
            compose.onNodeWithTag("around").performTouchInput { click(Offset(60.dp.toPx(), y.toPx())) }
        }
        compose.waitForIdle()

        assertEquals(listOf("a", "a", "c", "c"), tapped)
    }
}
