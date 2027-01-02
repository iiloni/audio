package org.iloni.swell.ui.tune

import androidx.compose.ui.geometry.Offset
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.autoEqCurve
import org.iloni.swell.dsp.dynamicsOf
import org.iloni.swell.dsp.range
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphDragTest {
    // Ten octaves of 30, and 1 dB of level for each 5.
    private val scale = GraphScale(width = 300f, height = 360f, gainSpanDb = 24f)
    private val layout = GraphLayout(Offset(10f, 10f), scale)
    private val settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(1_000, 8_000)))

    private fun handleAt(
        hz: Double,
        isVertical: Boolean,
        mode: GraphMode = GraphMode.Dynamics,
        y: Float = 180f,
        settings: ProcessingSettings = this.settings,
        canGrabAnywhere: Boolean = true,
    ) = layout.handleAt(Offset(scale.x(hz), y), isVertical, settings, mode, REACH, canGrabAnywhere)

    @Test
    fun `the scale has the ends of the spectrum at its ends, and levels and gains on the same lines`() {
        assertEquals(0f, scale.x(20.0), 1e-3f)
        assertEquals(300f, scale.x(20_000.0), 1e-3f)
        assertEquals(1_234.0, scale.frequencyHz(scale.x(1_234.0)), 0.1)
        assertEquals(scale.levelY(-18f), scale.gainY(12f), 1e-3f)
        assertEquals(scale.levelY(-36f), scale.gainY(0f), 1e-3f)
    }

    @Test
    fun `the same way of a finger is less on a narrower scale`() {
        val change = dragged(settings, GraphHandle.EqBand(3), Offset(0f, -60f), scale.copy(gainSpanDb = 12f))
        assertEquals(4f, change(settings).graphicEq.gainsDb[3])
    }

    @Test
    fun `a point beyond the scale can be held at the edge, where it is drawn`() {
        val far = ProcessingSettings(autoEq = AutoEqSettings(curve = autoEqCurve { -40f }))
        val held = handleAt(70.0, true, GraphMode.Equalizer, y = 355f, settings = far, canGrabAnywhere = false)
        assertEquals(GraphHandle.EqBand(1), held)
    }

    @Test
    fun `in the equalizer a finger holds the nearest band, and only to move it up or down`() {
        assertEquals(GraphHandle.EqBand(1), handleAt(70.0, isVertical = true, GraphMode.Equalizer))
        assertEquals(GraphHandle.EqBand(9), handleAt(20_000.0, isVertical = true, GraphMode.Equalizer))
        assertNull(handleAt(70.0, isVertical = false, GraphMode.Equalizer))
    }

    @Test
    fun `in a graph that scrolls with the page only what is near the point holds it`() {
        assertNull(handleAt(70.0, true, GraphMode.Equalizer, y = 20f, canGrabAnywhere = false))
        assertEquals(
            GraphHandle.EqBand(1),
            handleAt(70.0, true, GraphMode.Equalizer, y = 190f, canGrabAnywhere = false),
        )
        assertNull(handleAt(100.0, true, y = 300f, canGrabAnywhere = false))
    }

    @Test
    fun `a range is held by an edge, as a whole, or by its threshold`() {
        assertEquals(GraphHandle.LowEdge(2), handleAt(950.0, isVertical = false))
        assertEquals(GraphHandle.LowEdge(2), handleAt(1_100.0, isVertical = false))
        assertEquals(GraphHandle.WholeRange(2), handleAt(2_800.0, isVertical = false))
        assertEquals(GraphHandle.HighEdge(2), handleAt(9_000.0, isVertical = false))
        assertEquals(GraphHandle.Threshold(2), handleAt(950.0, isVertical = true))
        assertNull(handleAt(330.0, isVertical = true))
    }

    @Test
    fun `a narrow range can still be moved as a whole`() {
        assertEquals(GraphHandle.WholeRange(1), handleAt(95.0, isVertical = false))
    }

    @Test
    fun `a module that is off cannot be dragged`() {
        val off =
            settings.copy(
                graphicEq = GraphicEqSettings(isOn = false),
                bandDynamics = settings.bandDynamics.copy(isOn = false),
            )
        assertNull(handleAt(100.0, isVertical = true, GraphMode.Equalizer, settings = off))
        assertNull(handleAt(100.0, isVertical = true, settings = off))
    }

    @Test
    fun `a band moves as far as the finger, whatever else is in the curve`() {
        val start = settings.copy(bassTuner = BassTunerSettings(gainDb = 6f))
        val change = dragged(start, GraphHandle.EqBand(3), Offset(40f, -60f), scale)

        assertEquals(8f, change(start).graphicEq.gainsDb[3])
        assertEquals(1, change(start).graphicEq.gainsDb.count { it != 0f })
        // Past the end of what it can be.
        val far = dragged(start, GraphHandle.EqBand(3), Offset(0f, 900f), scale)
        assertEquals(-12f, far(start).graphicEq.gainsDb[3])
    }

    @Test
    fun `a drag that ends where it began is no edit`() {
        fun after(
            start: ProcessingSettings,
            vararg steps: Float,
        ) = steps.fold(start) { now, y -> dragged(start, GraphHandle.EqBand(3), Offset(0f, y), scale)(now) }

        val untouched = settings.copy(graphicEq = GraphicEqSettings().withPreset(GraphicEqPreset.BASS_BOOST))
        assertNull(after(untouched, -60f).graphicEq.preset)
        assertEquals(untouched, after(untouched, -60f, 30f, 0f))
        // A typed gain is not as round as those of a drag.
        val typed = settings.copy(graphicEq = GraphicEqSettings(gainsDb = List(10) { 3.3f }))
        assertEquals(typed, after(typed, -60f, 0f))

        // The graph moved half way, and the drag goes on from there.
        val half = after(untouched, -60f)
        val back = dragged(half, GraphHandle.EqBand(3), Offset(0f, 60f), scale, began = untouched)
        assertEquals(untouched, back(half))
    }

    @Test
    fun `a drag changes nothing that something else has changed meanwhile`() {
        val meanwhile = settings.copy(bassTuner = BassTunerSettings(gainDb = 6f))
        val band = dragged(settings, GraphHandle.EqBand(3), Offset(0f, -60f), scale)
        val threshold = dragged(settings, GraphHandle.Threshold(1), Offset(0f, 50f), scale)

        assertEquals(6f, band(meanwhile).bassTuner.gainDb)
        assertEquals(meanwhile.graphicEq, threshold(meanwhile).graphicEq)
        assertEquals(6f, threshold(meanwhile).bassTuner.gainDb)
    }

    @Test
    fun `a range follows the finger`() {
        fun after(
            handle: GraphHandle,
            by: Offset,
        ) = dragged(settings, handle, by, scale)(settings).bandDynamics.ranges[1]

        // An octave is a tenth of the width, to a hair.
        val octave = Offset(300f * 0.30103f / 3, 0f)
        assertEquals(500f, after(GraphHandle.LowEdge(2), -octave).lowHz)
        assertEquals(16_000f, after(GraphHandle.HighEdge(2), octave).highHz)
        val moved = after(GraphHandle.WholeRange(2), octave)
        assertTrue("$moved", moved.lowHz == 2_000f && moved.highHz == 16_000f)
        assertEquals(-28f, after(GraphHandle.Threshold(2), Offset(0f, 50f)).dynamics.thresholdDb)
    }

    @Test
    fun `a drag stays with its range when that goes past another`() {
        val named = settings.copy(bandDynamics = settings.bandDynamics.withName(1, "Kick"))
        val handle = GraphHandle.WholeRange(1)
        val past = Offset(scale.x(8_000.0) - scale.x(60.0), 0f)
        val moved = dragged(named, handle, past, scale)(named)

        assertEquals(listOf(2, 1), moved.bandDynamics.ranges.map { it.number })
        assertEquals("Kick", moved.bandDynamics.ranges[1].name)
        assertEquals(8_000f, moved.bandDynamics.ranges[1].lowHz)
        // The graph has moved meanwhile, and the drag goes on from where the range is now.
        val down = dragged(moved, handle, Offset(-3f, 0f), scale, began = named)(moved)
        assertEquals(listOf(2, 1), down.bandDynamics.ranges.map { it.number })
        assertEquals(named, dragged(named, handle, Offset.Zero, scale)(moved))
    }

    @Test
    fun `a range that is off cannot be dragged, and leaves the finger to the one beside it`() {
        val off = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150), range(150, 400)).withRangeOn(1, false))

        assertNull(handleAt(70.0, isVertical = true, settings = off))
        assertEquals(GraphHandle.LowEdge(2), handleAt(140.0, isVertical = false, settings = off))
    }

    private companion object {
        const val REACH = 24f
    }
}
