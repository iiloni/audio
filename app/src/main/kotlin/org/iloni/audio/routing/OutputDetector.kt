package org.iloni.audio.routing

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.transformLatest
import org.iloni.audio.diagnostics.EventLog
import org.iloni.audio.diagnostics.LogEvent
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The output that decides the profile, and whether another one is about to take its place. */
data class Detection(
    /** Null until the first one is known. */
    val output: DetectedOutput?,
    /** Something else was seen, and it is not yet certain that it lasts. */
    val isChanging: Boolean,
)

/**
 * Turns what Android says into one output at a time: a car with Android Auto, whatever else is connected, or else what media
 * plays on.
 *
 * Another one counts only once it has lasted, so that a loose contact or a quick change back and forth moves nothing. These
 * waits run while the processor is awake. If the device sleeps, they go on when it wakes, as it does when sound plays.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class OutputDetector(
    outputs: Flow<MediaOutput?>,
    carLink: Flow<CarLink>,
    carSearch: CarSearch,
    private val log: EventLog,
) {
    val detections: Flow<Detection> =
        combine(
            carLink
                .onEach { log.add(LogEvent.CarLinkSeen(it)) }
                .map { it == CarLink.PROJECTION }
                .distinctUntilChanged()
                .flatMapLatest { if (it) carSearch.results().map(::Car) else flowOf(null) },
            outputs.distinctUntilChanged().onEach { log.add(LogEvent.OutputSeen(it)) },
        ) { car, output -> if (car != null) Candidate(car.output) else Candidate(output?.toDetectedOutput()) }
            .distinctUntilChanged()
            .settled()

    /** With null while it is being searched for. */
    private class Car(
        val output: DetectedOutput?,
    )

    /** Null for a car that is being searched for, and for a moment without any output. Neither is a reason to change. */
    private data class Candidate(
        val output: DetectedOutput?,
    )

    private fun Flow<Candidate>.settled(): Flow<Detection> =
        flow {
            var current: DetectedOutput? = null
            emitAll(
                transformLatest { (output) ->
                    val before = current
                    when {
                        output == null -> {
                            emit(Detection(before, isChanging = true))
                        }

                        before != null && output.isSameAs(before) -> {
                            // Android Auto that came back at once is still in the car it was in.
                            if (output.connection != null || before.connection == null) current = output
                            emit(Detection(current, isChanging = false))
                        }

                        else -> {
                            emit(Detection(before, isChanging = true))
                            if (before != null) delay(lastsAfter(before, output))
                            current = output
                            log.add(LogEvent.ConnectionChanged(before, output))
                            emit(Detection(output, isChanging = false))
                        }
                    }
                },
            )
        }.distinctUntilChanged()
}

/** How long [to] has to last before it takes the place of [from]. */
internal fun lastsAfter(
    from: DetectedOutput,
    to: DetectedOutput,
): Duration =
    when {
        // The search for the car has waited already.
        to.isCar -> Duration.ZERO

        from.isCar -> CAR_LOST

        // Always there, so this is what losing the other one looks like.
        to.connection == Connection.Speaker -> MAY_BE_BRIEF

        // Android Auto can take the sound before `CarConnection` says that it is there.
        to == DetectedOutput.Other -> MAY_BE_BRIEF

        else -> APPEARED
    }

/** As long as the effects wait before they are created again for the new output, so that both happen together. */
private val APPEARED = 1.seconds

/** Headphones that lost their connection are often back within this time. */
private val MAY_BE_BRIEF = 3.seconds

/** Android Auto takes longer to come back, and hardly anyone listens on the phone right after it has ended. */
private val CAR_LOST = 5.seconds
