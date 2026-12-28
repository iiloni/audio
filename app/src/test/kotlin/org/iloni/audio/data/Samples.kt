package org.iloni.audio.data

import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.BandDynamicsSettings
import org.iloni.audio.dsp.BassTunerSettings
import org.iloni.audio.dsp.ChannelBalance
import org.iloni.audio.dsp.CurveReference
import org.iloni.audio.dsp.DynamicsRange
import org.iloni.audio.dsp.GraphicEqPreset
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.LimiterSettings
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.RangeDynamics
import org.iloni.audio.dsp.autoEqCurve
import org.iloni.audio.routing.BluetoothAddress
import org.iloni.audio.routing.Connection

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
            ),
        bandDynamics =
            BandDynamicsSettings(
                isOn = false,
                ranges =
                    listOf(
                        DynamicsRange(60f, 150f, RangeDynamics(-20.5f, 3.3f, 11f, 210f, 5f, 1.5f, -2.5f)),
                        DynamicsRange(150f, 4_000.7f, RangeDynamics(-30f, 1.1f, 0f, 5_000f, 24f, -24f, 24f)),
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

// All addresses in tests are invented.
val buds = Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:00:01"), "Buds")
val carAudio = Connection.Bluetooth(BluetoothAddress.parse("AA:BB:CC:00:00:02"), "Family car")
val carScreen = Connection.AndroidAuto(BluetoothAddress.parse("AA:BB:CC:00:00:02")!!, "Family car")
val nameless = Connection.Bluetooth(null, "Kitchen radio")
