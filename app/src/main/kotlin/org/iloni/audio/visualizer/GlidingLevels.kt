package org.iloni.audio.visualizer

import kotlin.math.abs
import kotlin.math.exp

/**
 * Levels that move towards their latest goal with every picture of the screen, as there are fewer captures than pictures.
 *
 * They move towards the goal rather than play the last two captures back, which would show everything a whole capture late.
 * What is shown is always between levels that were captured, so nothing seems to pass a threshold that the sound did not. All
 * levels move by the same rule, and one whose goals are never below another's is never shown below it either.
 */
class GlidingLevels {
    var shownDb = FloatArray(0)
        private set
    private var goalsDb = shownDb

    /** Shows [nextDb] at once. */
    fun jumpTo(nextDb: FloatArray) {
        if (shownDb.size == nextDb.size) nextDb.copyInto(shownDb) else shownDb = nextDb.copyOf()
        goalsDb = nextDb
    }

    /** Moves on towards [nextDb], which must not change afterwards. */
    fun aimAt(nextDb: FloatArray) {
        if (nextDb.size != shownDb.size) return jumpTo(nextDb)
        // A rise is finished first, or a peak as short as one capture would be lower than it was.
        for (i in shownDb.indices) shownDb[i] = maxOf(shownDb[i], goalsDb[i])
        goalsDb = nextDb
    }

    /** The goals became [nextDb] by a change of gain and not of the sound, so what is shown changes as much at once. */
    fun shiftTo(nextDb: FloatArray) {
        if (nextDb.size != shownDb.size) return jumpTo(nextDb)
        for (i in shownDb.indices) {
            shownDb[i] = if (shownDb[i] == goalsDb[i]) nextDb[i] else shownDb[i] + nextDb[i] - goalsDb[i]
        }
        goalsDb = nextDb
    }

    /** Whether any is still on its way after [elapsedMs] more. */
    fun advance(elapsedMs: Double): Boolean {
        val rise = (1 - exp(-elapsedMs / RISE_MS)).toFloat()
        val fall = (1 - exp(-elapsedMs / FALL_MS)).toFloat()
        var isMoving = false
        for (i in shownDb.indices) {
            val goal = goalsDb[i]
            // The way up from silence starts where it can soon be seen.
            val from = maxOf(shownDb[i], minOf(goal, REST_DB))
            val next = from + (goal - from) * if (goal > from) rise else fall
            val isThere = abs(goal - next) < SETTLED_DB || maxOf(goal, next) <= REST_DB
            shownDb[i] = if (isThere) goal else next
            if (!isThere) isMoving = true
        }
        return isMoving
    }

    private companion object {
        /** So short that 98 % of the way up is done when the next capture comes. */
        const val RISE_MS = 8.0

        /** About as long as a capture lasts: shorter falls in steps, and longer trails behind. */
        const val FALL_MS = 30.0

        /** A fraction of a pixel. */
        const val SETTLED_DB = 0.05f
    }
}
