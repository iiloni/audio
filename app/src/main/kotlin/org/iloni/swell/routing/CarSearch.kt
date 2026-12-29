package org.iloni.swell.routing

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import org.iloni.swell.diagnostics.EventLog
import org.iloni.swell.diagnostics.LogEvent
import kotlin.time.TimeSource

/** Finds out which car Android Auto runs in, by the rules of CarRecognition.kt. */
internal class CarSearch(
    private val readings: Flow<BluetoothReading>,
    /** The cars that have a profile. */
    private val boundCars: Flow<Set<BluetoothAddress>>,
    private val log: EventLog,
    private val time: TimeSource = TimeSource.Monotonic,
) {
    /**
     * To be collected from when projection starts until it ends. It is null while a car may still turn up. After that it
     * changes only for a device with more evidence, so a car whose Bluetooth drops out for a while stays the car.
     */
    fun results(): Flow<DetectedOutput?> =
        flow {
            val start = time.markNow()
            var lastReading: BluetoothReading? = null
            var guess: CarGuess? = null
            var decided: DetectedOutput? = null
            combine(
                readings.onStart { emit(BluetoothReading.NoAnswer) },
                // The database must not hold up the search.
                boundCars.onStart { emit(emptySet()) }.distinctUntilChanged(),
                phases(),
                ::Triple,
            ).collect { (reading, bound, phase) ->
                if (reading != lastReading) {
                    lastReading = reading
                    val evidence = reading.devices.map { evidenceFor(it, bound) }
                    log.add(LogEvent.CarCandidatesSeen(reading, evidence, start.elapsedNow()))
                }
                guess = better(guess, reading.devices, bound)
                val isBound = guess?.evidence == CarEvidence.BOUND_AS_CAR
                // Without the permission, there is nothing to wait for.
                val isOver = phase == Phase.OVER || reading == BluetoothReading.NoPermission
                if (phase != Phase.UNCERTAIN && (decided != null || isBound || isOver)) {
                    val car = guess?.toOutput() ?: DetectedOutput.UnknownCar(reading.whyNoCar)
                    if (car != decided) {
                        decided = car
                        log.add(LogEvent.CarDecided(car, guess?.evidence, start.elapsedNow()))
                    }
                }
                emit(decided)
            }
        }.distinctUntilChanged()

    private enum class Phase { UNCERTAIN, SEARCHING, OVER }

    private fun phases() =
        flow {
            emit(Phase.UNCERTAIN)
            delay(CAR_APPEARED)
            emit(Phase.SEARCHING)
            delay(CAR_SEARCH - CAR_APPEARED)
            emit(Phase.OVER)
        }

    /** What was found before stays, unless another device now has more evidence, or it turns out not to be a car. */
    private fun better(
        before: CarGuess?,
        devices: List<ConnectedDevice>,
        bound: Set<BluetoothAddress>,
    ): CarGuess? {
        val now = guessCar(devices, bound)
        val device = before?.let { old -> devices.find { it.address == old.device.address } ?: old.device }
        val kept = device?.let { guessCar(listOf(it), bound) } ?: return now
        return if (now != null && now.evidence > kept.evidence) now else kept
    }

    private fun CarGuess.toOutput() = DetectedOutput.Known(Connection.AndroidAuto(device.address, device.name))
}

private val BluetoothReading.devices get() = (this as? BluetoothReading.Devices)?.devices.orEmpty()

private val BluetoothReading.whyNoCar: DetectedOutput.UnknownCar.Reason
    get() =
        when (this) {
            BluetoothReading.NoPermission -> {
                DetectedOutput.UnknownCar.Reason.NO_PERMISSION
            }

            BluetoothReading.Off -> {
                DetectedOutput.UnknownCar.Reason.BLUETOOTH_OFF
            }

            BluetoothReading.NoAnswer -> {
                DetectedOutput.UnknownCar.Reason.NO_ANSWER
            }

            is BluetoothReading.Devices -> {
                if (devices.isEmpty()) {
                    DetectedOutput.UnknownCar.Reason.NOTHING_CONNECTED
                } else {
                    DetectedOutput.UnknownCar.Reason.NO_CAR_AMONG_DEVICES
                }
            }
        }
