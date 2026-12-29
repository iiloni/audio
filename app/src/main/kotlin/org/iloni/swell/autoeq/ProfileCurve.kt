package org.iloni.swell.autoeq

import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.EqCurve
import org.iloni.swell.dsp.EqPoint

/** A copy for a profile, with where it is from in words, as the entry's id is good only for this catalog. */
fun AutoEqCurve.forProfile(entry: AutoEqEntry): AutoEqSettings =
    AutoEqSettings(
        curve = toEqCurve(),
        reference = CurveReference(entry.name, listOfNotNull(entry.source, entry.rig).joinToString()),
    )

/** The same for an imported file, by the name it has, if any. */
fun AutoEqCurve.forProfile(fileName: String?): AutoEqSettings =
    AutoEqSettings(curve = toEqCurve(), reference = fileName?.let { CurveReference(it) })

/** Files may go lower than the effect: older ones of AutoEq's begin with -84 dB at 10 Hz. */
internal fun AutoEqCurve.toEqCurve() =
    EqCurve(points.map { EqPoint(it.frequencyHz, it.gainDb.coerceIn(EqPoint.GAIN_RANGE_DB)) })
