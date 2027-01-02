package org.iloni.swell.data

import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.LimiterSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.RangeDynamics
import org.iloni.swell.dsp.autoEqCurve
import org.iloni.swell.routing.BluetoothAddress
import org.iloni.swell.routing.Connection

/** Settings in which no value is a default, or the same as another next to it. */
val tuned =
    ProcessingSettings(
        headroom = HeadroomSettings(isAutomatic = false, safetyMarginDb = 2.5f, manualGainDb = -7.3f),
        balance = ChannelBalance(leftDb = -1.5f, rightDb = -0.1f),
        autoEq =
            AutoEqSettings(
                isOn = false,
                curve = autoEqCurve { (it % 13) / 3f - 2 },
                reference = CurveReference("Sony WF-1000XM4", "oratory1990, GRAS 43AG-7"),
                strengthPercent = 65,
            ),
        bandDynamics =
            BandDynamicsSettings(
                isOn = false,
                ranges =
                    listOf(
                        DynamicsRange(
                            60f,
                            150f,
                            RangeDynamics(-20.5f, 3.3f, 11f, 210f, 5f, 1.5f, -2.5f),
                            3,
                            "Kick 🥁",
                            false,
                        ),
                        DynamicsRange(
                            150f,
                            4_000.7f,
                            RangeDynamics(-30f, 1.1f, 0f, 5_000f, 24f, -24f, 24f),
                            2,
                            null,
                            true,
                        ),
                    ),
            ),
        graphicEq =
            GraphicEqSettings(
                isOn = false,
                gainsDb = List(10) { it - 4.7f },
                preset = GraphicEqPreset.VOCAL_BOOST,
                customDb = List(10) { 5.3f - it },
            ),
        bassTuner = BassTunerSettings(isOn = false, cutoffHz = 111.1f, gainDb = 4.4f),
        limiter =
            LimiterSettings(
                true,
                thresholdDb = -3.3f,
                ratio = 12f,
                attackMs = 2f,
                releaseMs = 70f,
                postGainDb = 1.2f,
            ),
    )

/** [tuned] as a version before the names of ranges knew it, which then get their numbers by their order. */
val tunedWithPlainRanges =
    tuned.copy(
        bandDynamics =
            tuned.bandDynamics.copy(
                ranges =
                    tuned.bandDynamics.ranges.mapIndexed { index, range ->
                        range.copy(number = index + 1, name = null, isOn = true)
                    },
            ),
    )

/** [tuned] as a version before the strength of AutoEq knew it. */
val tunedAtFullStrength = tunedWithPlainRanges.copy(autoEq = tuned.autoEq.copy(strengthPercent = 100))

// All addresses in tests are invented.
val buds = Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:00:01"), "Buds")
val carAudio = Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:00:02"), "Family car")
val carScreen = Connection.AndroidAuto(BluetoothAddress.parse("AA:BB:CC:00:00:02")!!, "Family car")
val nameless = Connection.Bluetooth(null, "Kitchen radio")
