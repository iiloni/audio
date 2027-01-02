package org.iloni.swell.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.EqCurve
import org.iloni.swell.dsp.EqPoint
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        assertEquals(100, settings.autoEq.strengthPercent)
        assertEquals(
            150f,
            settings.bandDynamics.ranges
                .single()
                .highHz,
        )
        if (format.version == 1) assertEquals(text, format.encode(settings))
    }

    /** Devices have it in this format. If this fails, raise the version instead of changing the text. */
    @Test
    fun `version 6 writes the Shared EQ apart from the profiles, which have nothing of it`() {
        val values = GraphicEqSettings(gainsDb = List(10) { 1f }, preset = GraphicEqPreset.CLEAR, customDb = null)
        val ones = "[1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0]"

        assertEquals("""{"gainsDb":$ones,"preset":"clear","customDb":null}""", format.encodeSharedEq(values))
        assertEquals(values, format.decodeSharedEq(format.encodeSharedEq(values), 6))
        val own = GraphicEqSettings(gainsDb = List(10) { it / 3f })
        assertEquals(own, format.decodeSharedEq(format.encodeSharedEq(own), 6))
        assertEquals(format.encode(tuned), format.encode(tuned.copy(sharedEq = values)))
    }

    @Test
    fun `a Shared EQ that is not valid is refused`() {
        val text = format.encodeSharedEq(GraphicEqSettings())
        listOf("", "{}", "[]", text.replace("0.0]", "13.0]"), text.replace("\"flat\"", "\"loud\"")).forEach {
            assertThrows(it, IllegalArgumentException::class.java) { format.decodeSharedEq(it, 6) }
        }
        listOf(5, 8).forEach {
            assertThrows(IllegalArgumentException::class.java) { format.decodeSharedEq(text, it) }
        }
    }

    /** The settings of version 6, whose ranges had no number, name or switch. */
    private fun version6(): String {
        val now = format.encode(tuned)
        return now.replace(Regex("\"number\":[0-9]+,\"name\":[^,]*,\"on\":(true|false),"), "").also {
            assertTrue(it != now && "Kick" !in it)
        }
    }

    @Test
    fun `ranges from before their names are numbered in order, without a name and on`() {
        assertEquals(tunedWithPlainRanges, format.decode(version6(), 6))
        assertRefused(version6())
        val now = Json.parseToJsonElement(version6()).jsonObject
        listOf("null", "3", "{\"on\":true}", "{\"on\":true,\"ranges\":[3]}", "{\"on\":true,\"ranges\":{}}").forEach {
            assertRefused(JsonObject(now + ("bandDynamics" to Json.parseToJsonElement(it))).toString(), version = 6)
        }
    }

    /** Profiles on devices are in this format. If this fails, raise the version instead of changing the text. */
    @Test
    fun `version 7 writes the number, name and switch of a range`() {
        val range = DynamicsRange(60f, 150f, number = 2, name = "Kick", isOn = false)
        val settings = ProcessingSettings(bandDynamics = BandDynamicsSettings(ranges = listOf(range)))
        val written =
            Json
                .parseToJsonElement(format.encode(settings))
                .jsonObject
                .getValue("bandDynamics")
                .toString()

        assertEquals(
            """{"on":true,"ranges":[{"number":2,"name":"Kick","on":false,"lowHz":60.0,"highHz":150.0,""" +
                """"thresholdDb":-18.0,"ratio":4.0,"attackMs":10.0,"releaseMs":200.0,"kneeDb":6.0,"preGainDb":0.0,"postGainDb":0.0}]}""",
            written,
        )
    }

    @Test
    fun `a range with a number that is taken or a name that is not valid is refused`() {
        val text = format.encode(tuned)
        listOf("\"number\":2", "\"number\":0").forEach { assertRefused(text.replace("\"number\":3", it)) }
        listOf("", " ", " Kick", "a\\u0000", "\\ud800", "a".repeat(25)).forEach {
            assertRefused(text.replace("Kick 🥁", it))
        }
    }

    /** The settings of version 4, whose AutoEq had no strength. */
    private fun version4(): String {
        val now = version6()
        return now.replace("\"strengthPercent\":65,", "").also { assertTrue(it != now) }
    }

    @Test
    fun `a curve from before the strength is applied in full`() =
        assertEquals(tunedAtFullStrength, format.decode(version4(), 4))

    @Test
    fun `an AutoEq from before the strength that is not valid is still refused`() {
        val now = Json.parseToJsonElement(version4()).jsonObject
        listOf("null", "[]", "3", "{}").forEach {
            val text = JsonObject(now + ("autoEq" to Json.parseToJsonElement(it))).toString()
            assertRefused(text, version = 4)
        }
    }

    /** Profiles on devices are in this format. If this fails, raise the version instead of changing the text. */
    @Test
    fun `version 5 writes the strength beside a curve that is not scaled`() {
        val curve = EqCurve(listOf(EqPoint(20f, 4f)))
        val settings = AutoEqSettings(curve = curve, reference = CurveReference("My file"), strengthPercent = 50)
        val written = Json.parseToJsonElement(format.encode(ProcessingSettings(autoEq = settings))).jsonObject

        assertEquals(
            """{"on":true,"strengthPercent":50,"curve":{"name":"My file","source":null,"frequenciesHz":[20.0],"gainsDb":[4.0]}}""",
            written.getValue("autoEq").toString(),
        )
    }

    @Test
    fun `a strength that is missing, no whole percent or out of range is refused`() {
        val text = format.encode(tuned)
        listOf("", "\"strengthPercent\":-1,", "\"strengthPercent\":101,", "\"strengthPercent\":50.5,").forEach {
            assertRefused(text.replace("\"strengthPercent\":65,", it))
        }
    }

    /** The settings of version 3, whose graphic equalizer had only gains. */
    private fun version3(gainsDb: String): String {
        val now = Json.parseToJsonElement(version4()).jsonObject
        val equalizer = Json.parseToJsonElement("""{"on":true,"gainsDb":$gainsDb}""")
        return JsonObject(now + ("graphicEq" to equalizer)).toString()
    }

    @Test
    fun `gains from before Custom are the preset that has them, or else Custom`() {
        val presets =
            mapOf(
                "[0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0]" to GraphicEqPreset.FLAT,
                "[6.0,5.0,3.5,1.5,0.0,0.0,0.0,0.0,0.0,0.0]" to GraphicEqPreset.BASS_BOOST,
                "[0.0,0.0,0.0,0.0,0.0,0.0,1.5,3.5,5.0,6.0]" to GraphicEqPreset.TREBLE_BOOST,
                "[-3.0,-2.0,-1.0,0.0,1.5,3.0,3.5,2.5,0.5,-1.0]" to GraphicEqPreset.VOCAL_BOOST,
                "[1.0,3.5,5.0,3.0,0.5,-1.0,1.5,4.0,6.0,5.0]" to GraphicEqPreset.CLEAR,
            )
        presets.forEach { (gainsDb, preset) ->
            val settings = format.decode(version3(gainsDb), 3)
            assertEquals(preset, settings.graphicEq.preset)
            assertNull(settings.graphicEq.customDb)
            assertEquals(tuned.bassTuner, settings.bassTuner)
        }

        val own = format.decode(version3("[1.0,2.0,3.0,4.0,5.0,6.0,7.0,8.0,9.0,10.0]"), 3).graphicEq
        assertNull(own.preset)
        assertEquals(List(10) { it + 1f }, own.gainsDb)
        assertEquals(own.gainsDb, own.customDb)
    }

    @Test
    fun `gains from before Custom that are not valid are still refused`() {
        listOf("[1.0]", "[]", "null", "{}", "[0,0,0,0,0,0,0,0,0,13]", "[0,0,0,0,0,0,0,0,0,\"loud\"]").forEach {
            assertRefused(version3(it), version = 3)
        }
    }

    /** Profiles on devices are in this format. If this fails, raise the version instead of changing the text. */
    @Test
    fun `version 4 writes the preset, the gains and Custom`() {
        fun written(settings: GraphicEqSettings) =
            Json
                .parseToJsonElement(StoredFormat().encode(ProcessingSettings(graphicEq = settings)))
                .jsonObject
                .getValue("graphicEq")
                .toString()
        val ones = List(10) { 1f }
        val onesText = "[1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0,1.0]"

        assertEquals(
            """{"on":true,"gainsDb":$onesText,"preset":null,"customDb":$onesText}""",
            written(GraphicEqSettings(gainsDb = ones)),
        )
        val names =
            GraphicEqPreset.entries.map {
                Json
                    .parseToJsonElement(written(GraphicEqSettings(gainsDb = ones, preset = it, customDb = null)))
                    .jsonObject
                    .getValue("preset")
                    .toString()
            }
        assertEquals(listOf("flat", "bassBoost", "trebleBoost", "vocalBoost", "clear").map { "\"$it\"" }, names)
    }

    @Test
    fun `an unknown preset and a Custom with other gains than are heard are refused`() {
        val text = format.encode(tuned)
        listOf(
            text.replace("\"vocalBoost\"", "\"loudness\""),
            text.replace("\"vocalBoost\"", "null"),
        ).forEach {
            assertTrue(it != text)
            assertRefused(it)
        }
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
