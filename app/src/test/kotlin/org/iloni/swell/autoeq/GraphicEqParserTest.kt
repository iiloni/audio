package org.iloni.swell.autoeq

import org.iloni.swell.autoeq.GraphicEqError.FrequencyOutOfRange
import org.iloni.swell.autoeq.GraphicEqError.GainOutOfRange
import org.iloni.swell.autoeq.GraphicEqError.NoGraphicEq
import org.iloni.swell.autoeq.GraphicEqError.NotAPoint
import org.iloni.swell.autoeq.GraphicEqError.NotAscending
import org.iloni.swell.autoeq.GraphicEqError.NotText
import org.iloni.swell.autoeq.GraphicEqError.SeveralGraphicEqs
import org.iloni.swell.autoeq.GraphicEqError.TooFewPoints
import org.iloni.swell.autoeq.GraphicEqError.UnsupportedLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphicEqParserTest {
    private val curve = AutoEqCurve(listOf(AutoEqPoint(20f, -7.4f), AutoEqPoint(1000.5f, 0f), AutoEqPoint(19871f, 3f)))

    private fun assertCurve(text: String) = assertEquals(GraphicEqResult.Success(curve), GraphicEqParser.parse(text))

    private fun assertError(
        error: GraphicEqError,
        text: String,
    ) = assertEquals(text.take(80), GraphicEqResult.Failure(error), GraphicEqParser.parse(text))

    @Test
    fun `reads AutoEq's format`() = assertCurve("GraphicEQ: 20 -7.4; 1000.5 0.0; 19871 3.0")

    @Test
    fun `is lenient about spacing, case, line ends and a closing semicolon`() {
        assertCurve("\uFEFFgraphiceq:20 -7.4;1000.5\t0 ;  19871   +3;\r\n\r\n")
        assertCurve("# made by hand\nPreamp: -6.2 dB\nGraphicEQ : 20 -7.4; 1000.5 0; 19871 3\n")
    }

    @Test
    fun `reads the first point of AutoEq's older files`() {
        val result = GraphicEqParser.parse("GraphicEQ: 10 -84; 20 5.9") as GraphicEqResult.Success

        assertEquals(AutoEqPoint(10f, -84f), result.curve.points.first())
    }

    @Test
    fun `other files are told apart`() {
        assertError(NoGraphicEq, "")
        assertError(NoGraphicEq, "Preamp: -6.0 dB\nFilter 1: ON PK Fc 105 Hz Gain 3 dB Q 0.7")
        assertError(NoGraphicEq, "20 -7.4; 21 -7.3")
        assertError(NotText, "GraphicEQ: 20 -7.4; 21\u0000 -7.3")
        assertError(SeveralGraphicEqs, "GraphicEQ: 20 1; 30 1\nGraphicEQ: 20 1; 30 1")
        assertError(
            UnsupportedLine(3, "Filter 1: ON PK Fc 105 Hz"),
            "GraphicEQ: 20 1; 30 1\n\nFilter 1: ON PK Fc 105 Hz",
        )
    }

    @Test
    fun `a damaged file says which point is wrong`() {
        assertError(TooFewPoints, "GraphicEQ:")
        assertError(TooFewPoints, "GraphicEQ: ;")
        assertError(TooFewPoints, "GraphicEQ: 20 -7.4")
        assertError(NotAPoint(3, "22"), "GraphicEQ: 20 -7.4; 21 -7.3; 22")
        assertError(NotAPoint(2, ""), "GraphicEQ: 20 -7.4;; 22 -7.2")
        assertError(NotAPoint(2, "21 -7,3"), "GraphicEQ: 20 -7.4; 21 -7,3")
        for (value in listOf("NaN", "Infinity", "1e3", "0x10", "1f", "--1", ".5", "1.", "\u0663", "\uFF11")) {
            assertError(NotAPoint(2, "21 $value"), "GraphicEQ: 20 -7.4; 21 $value")
        }
        assertError(NotAscending(3, "21 -7.3"), "GraphicEQ: 20 -7.4; 21 -7.3; 21 -7.3")
        assertError(NotAscending(2, "10 -7.3"), "GraphicEQ: 20 -7.4; 10 -7.3")
    }

    @Test
    fun `numbers outside of what a curve can have are refused`() {
        assertError(FrequencyOutOfRange(1, "0 1"), "GraphicEQ: 0 1; 20 1")
        assertError(FrequencyOutOfRange(1, "-20 1"), "GraphicEQ: -20 1; 20 1")
        assertError(FrequencyOutOfRange(2, "100001 1"), "GraphicEQ: 20 1; 100001 1")
        assertError(GainOutOfRange(2, "30 40.1"), "GraphicEQ: 20 1; 30 40.1")
        assertError(GainOutOfRange(2, "30 -121"), "GraphicEQ: 20 1; 30 -121")
        // More digits than a float has room for.
        val huge = "9".repeat(400)
        assertError(GainOutOfRange(2, "30 " + "9".repeat(29) + "…"), "GraphicEQ: 20 1; 30 $huge")
    }

    @Test
    fun `an error quotes only the start of a long stretch of nonsense`() {
        val result = GraphicEqParser.parse("GraphicEQ: 20 1; " + "nonsense ".repeat(20_000)) as GraphicEqResult.Failure

        assertEquals(NotAPoint(2, "nonsense nonsense nonsense nonse…"), result.error)
    }

    @Test
    fun `a file as large as the importer allows is read quickly`() {
        val text = (1..25_000).joinToString("; ", "GraphicEQ: ") { "$it -1" }
        assertTrue(text.length < GraphicEqImporter.MAX_BYTES)

        val begun = System.nanoTime()
        val result = GraphicEqParser.parse(text) as GraphicEqResult.Success

        assertEquals(25_000, result.curve.points.size)
        assertTrue(System.nanoTime() - begun < 5_000_000_000)
    }
}
