package org.iloni.audio.ui.tune

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class CurveLineTest {
    private val line = CurveLine()
    private val actions = line.listeningTo(TuneActions(onChange = {}, onDone = {}))
    private val clock = BroadcastFrameClock()
    private var nanos = 0L

    private fun TestScope.follow(context: CoroutineContext = EmptyCoroutineContext) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler) + clock + context) {
            line.follow(tween(durationMillis = 200, easing = LinearEasing))
        }
    }

    private fun aimAt(
        height: Float,
        profile: Int = 1,
    ) {
        line.aimAt(floatArrayOf(height), profile)
        Snapshot.sendApplyNotifications()
    }

    /** The first picture only starts the clock of an animation. */
    private fun pictureAfter(ms: Int): Float {
        nanos += ms * 1_000_000L
        clock.sendFrame(nanos)
        return line.height(0)
    }

    @Test
    fun `it is there at first, and glides after a tap without a jump`() =
        runTest {
            follow()
            aimAt(0.5f)
            assertEquals(0.5f, line.height(0), 0f)
            assertFalse(clock.hasAwaiters)

            actions.set { it }
            aimAt(0f)
            assertEquals(0.5f, line.height(0), 0f)
            pictureAfter(0)
            assertEquals(0.25f, pictureAfter(100), 0.01f)
            assertEquals(0f, pictureAfter(100), 0f)
            pictureAfter(10)
            assertFalse(clock.hasAwaiters)
        }

    @Test
    fun `another tap on the way goes on from where the line is`() =
        runTest {
            follow()
            aimAt(0.5f)
            aimAt(0f)
            pictureAfter(0)
            pictureAfter(100)
            aimAt(0.5f)

            assertEquals(0.25f, line.height(0), 0.01f)
            pictureAfter(0)
            assertEquals(0.375f, pictureAfter(100), 0.01f)
        }

    @Test
    fun `the same curve again does not disturb it`() =
        runTest {
            follow()
            aimAt(0.5f)
            aimAt(0f)
            pictureAfter(0)
            pictureAfter(100)
            aimAt(0f)

            assertEquals(0.125f, pictureAfter(50), 0.01f)
        }

    @Test
    fun `it stays under a finger, also one that takes hold on the way`() =
        runTest {
            follow()
            aimAt(0.5f)
            aimAt(0f)
            pictureAfter(0)
            pictureAfter(100)
            listOf(0.1f, 0.2f).forEach {
                actions.onChange { settings -> settings }
                aimAt(it)
                assertEquals(it, line.height(0), 0f)
            }
            assertEquals(0.2f, pictureAfter(50), 0f)

            actions.onDone()
            aimAt(0f)
            assertEquals(0.2f, line.height(0), 0f)
        }

    @Test
    fun `it glides to another profile, also if that ends a drag`() =
        runTest {
            follow()
            aimAt(0.5f)
            actions.onChange { it }
            aimAt(0f, profile = 2)

            assertEquals(0.5f, line.height(0), 0f)
            assertTrue(clock.hasAwaiters)
        }

    @Test
    fun `with animations removed the next picture has it`() =
        runTest {
            val removed =
                object : MotionDurationScale {
                    override val scaleFactor = 0f
                }
            follow(removed)
            aimAt(0.5f)
            aimAt(0f)

            assertEquals(0f, pictureAfter(8), 0f)
        }
}
