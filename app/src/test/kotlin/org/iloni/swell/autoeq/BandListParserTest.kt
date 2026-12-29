package org.iloni.swell.autoeq

import org.iloni.swell.autoeq.BandListError.InPoints
import org.iloni.swell.autoeq.BandListError.Missing
import org.iloni.swell.autoeq.BandListError.NotANumber
import org.iloni.swell.autoeq.BandListError.OutOfRange
import org.iloni.swell.autoeq.BandListError.TooFew
import org.iloni.swell.dsp.BandSpread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BandListParserTest {
    private fun assertGains(
        text: String,
        vararg gainsDb: Number,
        unclearComma: String? = null,
        areCommasSeparators: Boolean = false,
    ) = assertEquals(
        text,
        BandListResult.Success(BandList.Gains(gainsDb.map(Number::toFloat)), unclearComma),
        BandListParser.parse(text, areCommasSeparators),
    )

    private fun assertPoints(
        text: String,
        vararg points: Pair<Number, Number>,
    ) = assertEquals(
        text,
        BandListResult.Success(
            BandList.Points(AutoEqCurve(points.map { (hz, db) -> AutoEqPoint(hz.toFloat(), db.toFloat()) })),
        ),
        BandListParser.parse(text),
    )

    private fun assertError(
        error: BandListError,
        text: String,
    ) = assertEquals(text.take(80), BandListResult.Failure(error), BandListParser.parse(text))

    @Test
    fun `takes every usual separator, also mixed`() {
        for (text in listOf("3,-1.5,0", "3;-1.5;0", "3 -1.5 0", "3\t-1.5\t0", "3\n-1.5\n0", "3\r\n-1.5\r\n0\r\n")) {
            assertGains(text, 3, -1.5, 0)
        }
        assertGains(" 3, -1.5;\n0 ,2,\n", 3, -1.5, 0, 2)
    }

    @Test
    fun `takes signs, units and the characters of other apps and languages`() {
        assertGains("+3 dB, \u22121.5dB, \u20132 DB; .5; 4.", 3, -1.5, -2, 0.5, 4)
        assertGains("\uFEFF3\u00A0dB\u20282\u200E", 3, 2)
        assertGains("\u0663\u066B\u0665\u060C \u0661", 3.5, 1)
        assertGains("-0, 0", 0, 0)
    }

    @Test
    fun `a comma is a separator where it can be nothing else`() {
        assertGains("3,5,2,0", 3, 5, 2, 0)
        assertGains("3, 5, 2", 3, 5, 2)
        assertGains("3.5,2", 3.5, 2)
        assertGains("3,-5 2", 3, -5, 2)
        assertGains("3 dB,5 dB 2 dB", 3, 5, 2)
        // As a decimal comma it would leave a single value.
        assertGains("3,5", 3, 5)
    }

    @Test
    fun `a comma that can be a decimal one is read as that, and the result says so`() {
        assertGains("3,5; -2,0; 1", 3.5, -2, 1, unclearComma = "3,5")
        assertGains("-3,5 2,25", -3.5, 2.25, unclearComma = "-3,5")
        assertGains("3,5, 2,0", 3.5, 2, unclearComma = "3,5")
        assertGains("1,2\n3,4", 1.2, 3.4, unclearComma = "1,2")
        assertGains("1,2\n3,4", 1, 2, 3, 4, unclearComma = "1,2", areCommasSeparators = true)
    }

    @Test
    fun `takes pairs of a frequency and a gain`() {
        val points = arrayOf(31 to 3, 1_000 to -1.5, 16_000 to 2)
        assertPoints("GraphicEQ: 31 3; 1000 -1.5; 16000 2", *points)
        assertPoints("31 3; 1000 -1.5; 16000 2", *points)
        assertPoints("31 3\n1000 -1.5\n16000 2\n", *points)
        assertPoints("31, 3\n1000, -1.5\n16000, 2", *points)
        assertPoints("31 3 dB, 1000 \u22121.5 dB, 16000 2 dB", *points)
    }

    @Test
    fun `a comma in pairs is read in the one way that gives any`() {
        assertPoints("31,3\n62,2\n125,1", 31 to 3, 62 to 2, 125 to 1)
        assertPoints("31 3,5\n62 2,5\n125 1", 31 to 3.5, 62 to 2.5, 125 to 1)
        assertPoints("GraphicEQ: 20 -7,3; 21 -7,2", 20 to -7.3, 21 to -7.2)
    }

    @Test
    fun `gains two on a line are no pairs`() = assertGains("1 2\n3 4\n5 6", 1, 2, 3, 4, 5, 6)

    @Test
    fun `an error says which value is wrong`() {
        assertError(TooFew, "")
        assertError(TooFew, " \n")
        assertError(TooFew, "3")
        assertError(TooFew, "3,")
        assertError(NotANumber(3, "x"), "3, 2, x, 1")
        assertError(NotANumber(2, "-"), "3 - 5")
        for (value in listOf("NaN", "Infinity", "1e3", "0x10", "1f", "--1", "1.2.3", ".", "3dBu")) {
            assertError(NotANumber(2, value), "0.0, $value")
        }
        assertError(Missing(2), "3,,1")
        assertError(Missing(3), "3; 2;\n; 1")
        assertError(Missing(1), ", 3, 2")
        assertError(OutOfRange(2, "61"), "3, 61, 2")
        assertError(OutOfRange(1, "-60.5"), "-60.5 1")
        assertError(OutOfRange(2, "9".repeat(32) + "…"), "3 " + "9".repeat(400))
        assertError(NotANumber(1, "nonsense"), "nonsense ".repeat(2_000))
    }

    @Test
    fun `an error in pairs says which pair is wrong`() {
        assertError(InPoints(GraphicEqError.NotAPoint(2, "62 x")), "31 3\n62 x\n125 1")
        assertError(InPoints(GraphicEqError.NotAscending(2, "31 2")), "62 3\n31 2\n125 1")
        assertError(InPoints(GraphicEqError.TooFewPoints), "GraphicEQ: 20 1")
    }

    @Test
    fun `the longest text is read and converted quickly`() {
        val gains = "1 ".repeat(BandListParser.MAX_LENGTH / 2)
        val spaces = "1" + " ".repeat(BandListParser.MAX_LENGTH - 2) + "2"
        val commas = "1,".repeat(BandListParser.MAX_LENGTH / 2)
        val begun = System.nanoTime()

        val list = (BandListParser.parse(gains) as BandListResult.Success).list as BandList.Gains
        assertEquals(BandListParser.MAX_LENGTH / 2, list.gainsDb.size)
        assertEquals(List(10) { 1f }, list.toTenBands(BandSpread.assumedFor(list.gainsDb.size)).gainsDb)
        for (text in listOf(spaces, commas)) assertTrue(BandListParser.parse(text) is BandListResult.Success)
        assertTrue(System.nanoTime() - begun < 2_000_000_000)
    }

    @Test
    fun `ten gains are used as they are, and pairs are converted`() {
        val ten = List(10) { it * 1.25f }
        assertEquals(ten, BandList.Gains(ten).toTenBands(BandSpread(20f, 100f)).wantedDb)

        val octaves = listOf(31.5f, 63f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)
        val points = octaves.mapIndexed { i, hz -> AutoEqPoint(hz, i - 4f) }
        val converted = BandList.Points(AutoEqCurve(points)).toTenBands(BandSpread(20f, 100f)).gainsDb
        converted.forEachIndexed { i, gainDb -> assertEquals(i - 4f, gainDb, 0.1f) }
        // AutoEq's older files begin lower than a curve here can.
        val low = AutoEqCurve(listOf(AutoEqPoint(10f, -84f), AutoEqPoint(20f, 0f)))
        assertEquals(List(10) { 0f }, BandList.Points(low).toTenBands(BandSpread(20f, 100f)).gainsDb)
    }
}
