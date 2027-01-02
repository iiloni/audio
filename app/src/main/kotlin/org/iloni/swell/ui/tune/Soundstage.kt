package org.iloni.swell.ui.tune

import androidx.compose.runtime.Immutable
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.visualizer.GlidingLevels
import org.iloni.swell.visualizer.SpectrumFrame
import org.iloni.swell.visualizer.StageLevels
import org.iloni.swell.visualizer.StageRange
import kotlin.math.abs
import kotlin.math.exp

/** What the settings make of the soundstage, each from 0 to 1. */
@Immutable
internal data class StageImage(
    /** How far the two sides are apart. */
    val width: Float = 0f,
    /** How much of the most that is possible each side is turned down by. */
    val leftCut: Float = 0f,
    val rightCut: Float = 0f,
) {
    constructor(width: Float, balance: ChannelBalance) : this(width, cutOf(balance.leftDb), cutOf(balance.rightDb))

    private companion object {
        fun cutOf(gainDb: Float) = abs(gainDb / ChannelBalance.RANGE_DB.start)
    }
}

/** All that the soundstage is drawn from. [frame] is null without sound. */
internal data class StageScene(
    val image: StageImage,
    val frame: SpectrumFrame?,
)

/** The soundstage as it is shown now. The music moves it, and a change of the settings makes it glide. */
internal class Soundstage : MovingPicture<StageScene>() {
    private val sound = StageLevels()
    private val levels = GlidingLevels().apply { jumpTo(StageLevels.SILENCE) }
    private var heard: SpectrumFrame? = null
    private var goal: StageImage? = null

    override var isMoving = false
        private set

    var width = 0f
        private set
    private var leftCut = 0f
    private var rightCut = 0f

    /** Where the sound is heard: -1 is left, and 1 right. */
    val balance get() = leftCut - rightCut
    val leftGain get() = 1 - leftCut * MOST_FADED
    val rightGain get() = 1 - rightCut * MOST_FADED

    /** How loud the sound is in [range], from 0 to 1. */
    fun energy(range: StageRange): Float = range.part(levels.shownDb[range.ordinal])

    /** Without animations the music does not move it at all, and the settings do so at once. */
    override fun show(
        next: StageScene,
        isAnimated: Boolean,
    ) {
        val image = next.image
        if (!isAnimated || goal == null) {
            width = image.width
            leftCut = image.leftCut
            rightCut = image.rightCut
        }
        goal = image
        val frame = next.frame.takeIf { isAnimated }
        // Only once for each, as a goal that is set again is reached at once.
        if (frame == null || frame !== heard) levels.aimAt(frame?.let(sound::of) ?: StageLevels.SILENCE)
        heard = frame
        if (!isAnimated) levels.jumpTo(StageLevels.SILENCE)
        isMoving = isAnimated
    }

    override fun advance(elapsedMs: Double) {
        val image = goal ?: return
        val step = (1 - exp(-elapsedMs / GLIDE_MS)).toFloat()
        width = width.towards(image.width, step)
        leftCut = leftCut.towards(image.leftCut, step)
        rightCut = rightCut.towards(image.rightCut, step)
        val isGliding = width != image.width || leftCut != image.leftCut || rightCut != image.rightCut
        val isPulsing = levels.advance(elapsedMs)
        isMoving = isGliding || isPulsing
    }

    private fun Float.towards(
        goal: Float,
        step: Float,
    ): Float {
        val next = this + (goal - this) * step
        return if (abs(goal - next) < SETTLED) goal else next
    }

    private companion object {
        /** A side that is turned down as far as possible still is a shadow of 18%. */
        const val MOST_FADED = 0.82f
        const val GLIDE_MS = 80.0
        const val SETTLED = 0.001f
    }
}
