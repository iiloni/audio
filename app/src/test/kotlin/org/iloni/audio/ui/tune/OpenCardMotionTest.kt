package org.iloni.audio.ui.tune

import androidx.compose.animation.core.spring
import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

@OptIn(ExperimentalCoroutinesApi::class)
class OpenCardMotionTest {
    @Test
    fun `a slow frame holds the card, and does not make it jump`() {
        val steady = biggestSteps(slowFrame = null)
        // The controls are composed in the first frames.
        (0..20).forEach { slow ->
            biggestSteps(slow).zip(steady).forEach { (step, usual) ->
                assertTrue("$step after a slow frame $slow, and $usual without", step <= usual + 0.01f)
            }
        }
    }

    /** How far the card moves at most between two frames, on its way there and on its way back. */
    private fun biggestSteps(slowFrame: Int?): List<Float> {
        val card = OpenCard(null)
        return listOf(Module.GraphicEq, null).map { target ->
            var biggest = 0f
            runTest(UnconfinedTestDispatcher()) {
                val clock = BroadcastFrameClock()
                val way = launch(clock) { card.moveTo(target, spring(dampingRatio = 0.8f, stiffness = 200f)) }
                var now = 0L
                repeat(200) { frame ->
                    val before = card.progress
                    clock.sendFrame(now)
                    biggest = maxOf(biggest, abs(card.progress - before))
                    now += if (frame == slowFrame) 300_000_000 else 16_666_667
                }
                assertTrue(way.isCompleted)
                assertEquals(target, card.module)
            }
            biggest
        }
    }
}
