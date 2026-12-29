package org.iloni.swell.autoeq

import org.iloni.swell.dsp.CurveReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileCurveTest {
    private val curve = AutoEqCurve(listOf(AutoEqPoint(10f, -84f), AutoEqPoint(20f, 1.5f)))
    private val entry = AutoEqEntry(7, "HD 600", "crinacle", "GRAS 43AG-7", HeadphoneType.OVER_EAR, recommended = true)

    @Test
    fun `a profile gets the points, within what the effect takes`() {
        assertEquals(
            listOf(-60f, 1.5f),
            curve
                .forProfile(entry)
                .curve!!
                .points
                .map { it.gainDb },
        )
        assertEquals(
            listOf(10f, 20f),
            curve
                .forProfile(entry)
                .curve!!
                .points
                .map { it.frequencyHz },
        )
    }

    @Test
    fun `it says where they are from`() {
        assertEquals(CurveReference("HD 600", "crinacle, GRAS 43AG-7"), curve.forProfile(entry).reference)
        assertEquals(CurveReference("HD 600", "crinacle"), curve.forProfile(entry.copy(rig = null)).reference)
        assertEquals(CurveReference("Mine"), curve.forProfile("Mine").reference)
        assertNull(curve.forProfile(fileName = null).reference)
    }
}
