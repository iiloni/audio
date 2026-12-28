package org.iloni.audio.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.CurveReference
import org.iloni.audio.dsp.EqCurve
import org.iloni.audio.dsp.EqPoint
import org.iloni.audio.dsp.ProcessingSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsJsonTest {
    private val format = StoredFormat()

    private fun assertRefused(
        text: String,
        version: Int = format.version,
    ) {
        assertThrows(text, IllegalArgumentException::class.java) { format.decode(text, version) }
    }

    @Test
    fun `every value comes back as it was`() {
        assertEquals(tuned, format.decode(format.encode(tuned), format.version))
        val flat = ProcessingSettings()
        assertEquals(flat, format.decode(format.encode(flat), format.version))
    }

    @Test
    fun `a curve keeps what is known about where it is from`() {
        val curve = EqCurve(listOf(EqPoint(20f, 1f)))
        listOf(null, CurveReference("My file"), CurveReference("HD 600", "crinacle")).forEach {
            val settings = ProcessingSettings(autoEq = AutoEqSettings(curve = curve, reference = it))
            assertEquals(settings, format.decode(format.encode(settings), format.version))
        }
    }

    /** Profiles on devices are in this format. If this fails, raise the version instead of changing the text. */
    @Test
    fun `version 1 reads as ever`() {
        val text =
            """
            {"headroom":{"automatic":true,"safetyMarginDb":1.0,"manualGainDb":-3.0},
            "balance":{"leftDb":0.0,"rightDb":-2.0},
            "autoEq":{"on":true,"curve":{"name":"HD 600","source":"crinacle","frequenciesHz":[20.0,40.0],"gainsDb":[1.0,-1.0]}},
            "bandDynamics":{"on":true,"ranges":[{"lowHz":60.0,"highHz":150.0,"thresholdDb":-18.0,"ratio":4.0,"attackMs":10.0,
            "releaseMs":200.0,"kneeDb":6.0,"preGainDb":1.0,"postGainDb":2.0}]},
            "graphicEq":{"on":true,"gainsDb":[1.0,2.0,3.0,4.0,5.0,6.0,7.0,8.0,9.0,10.0]},
            "bassTuner":{"on":true,"cutoffHz":90.0,"gainDb":3.0},
            "limiter":{"on":false,"thresholdDb":-6.0,"ratio":10.0,"attackMs":1.0,"releaseMs":60.0,"postGainDb":0.5}}
            """.trimIndent().replace("\n", "")

        val settings = format.decode(text, 1)

        assertEquals(CurveReference("HD 600", "crinacle"), settings.autoEq.reference)
        assertEquals(1.0, settings.autoEq.curve!!.gainAtDb(20.0), 0.0)
        assertEquals(
            150f,
            settings.bandDynamics.ranges
                .single()
                .highHz,
        )
        if (format.version == 1) assertEquals(text, format.encode(settings))
    }

    @Test
    fun `a value that is missing, unknown or out of range is refused`() {
        val text = format.encode(tuned)
        listOf(
            text.replace("\"cutoffHz\":111.1,", ""),
            text.replace("\"cutoffHz\"", "\"cutof\""),
            text.replace("{\"headroom\"", "{\"reverb\":{},\"headroom\""),
            text.replace("111.1", "20000"),
            text.replace("111.1", "\"NaN\""),
            text.replace("111.1", "1e999"),
            text.replace("111.1", "null"),
            text.dropLast(1),
            "[]",
            "",
        ).forEach {
            assertTrue(it != text)
            assertRefused(it)
        }
        assertRefused(text, version = 0)
        assertRefused(text, version = format.version + 1)
    }

    @Test
    fun `settings that Android could not read back are not stored`() {
        val curve = EqCurve(List(100_000) { EqPoint(it + 1f, 1.2345f) })
        assertThrows(IllegalArgumentException::class.java) {
            format.encode(ProcessingSettings(autoEq = AutoEqSettings(curve = curve)))
        }
        val name = "\u4e2d".repeat(400_000)
        assertThrows(IllegalArgumentException::class.java) {
            format.encode(tuned.copy(autoEq = tuned.autoEq.copy(reference = CurveReference(name))))
        }
    }

    @Test
    fun `settings of an older version take every upgrade since, in order`() {
        val steps = mutableListOf<Int>()

        fun upgrade(number: Int) =
            FormatUpgrade(settings = { old ->
                steps += number
                val bass = old.getValue("bassTuner").jsonObject
                JsonObject(old + ("bassTuner" to JsonObject(bass + ("cutoffHz" to JsonPrimitive(100 + number)))))
            })
        val later = StoredFormat(listOf(upgrade(1), upgrade(2)))
        val text = format.encode(tuned)

        assertEquals(3, later.version)
        assertEquals(102f, later.decode(text, 1).bassTuner.cutoffHz)
        assertEquals(listOf(1, 2), steps)
        assertEquals(102f, later.decode(text, 2).bassTuner.cutoffHz)
        assertEquals(tuned, later.decode(text, 3))
        assertEquals(listOf(1, 2, 2), steps)
    }
}
