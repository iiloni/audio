package org.iloni.swell.ui.autoeq

import android.content.res.Resources
import org.iloni.swell.R
import org.iloni.swell.autoeq.GraphicEqError
import org.iloni.swell.autoeq.GraphicEqParser

/** What is wrong with a file, and where, for the person who picked it. */
fun GraphicEqError.message(resources: Resources): String =
    when (this) {
        GraphicEqError.Unreadable -> {
            resources.getString(R.string.graphic_eq_unreadable)
        }

        is GraphicEqError.TooLarge -> {
            resources.getString(R.string.graphic_eq_too_large, limitBytes / 1024)
        }

        GraphicEqError.NotText -> {
            resources.getString(R.string.graphic_eq_not_text)
        }

        GraphicEqError.NoGraphicEq -> {
            resources.getString(R.string.graphic_eq_none)
        }

        GraphicEqError.SeveralGraphicEqs -> {
            resources.getString(R.string.graphic_eq_several)
        }

        is GraphicEqError.UnsupportedLine -> {
            resources.getString(R.string.graphic_eq_unsupported_line, lineNumber, text)
        }

        GraphicEqError.TooFewPoints -> {
            resources.getString(R.string.graphic_eq_too_few_points)
        }

        is GraphicEqError.NotAPoint -> {
            resources.getString(R.string.graphic_eq_not_a_point, number, text)
        }

        is GraphicEqError.FrequencyOutOfRange -> {
            resources.getString(
                R.string.graphic_eq_frequency_out_of_range,
                number,
                text,
                GraphicEqParser.FREQUENCIES_HZ.start.toInt(),
                GraphicEqParser.FREQUENCIES_HZ.endInclusive.toInt(),
            )
        }

        is GraphicEqError.GainOutOfRange -> {
            resources.getString(
                R.string.graphic_eq_gain_out_of_range,
                number,
                text,
                GraphicEqParser.GAINS_DB.start.toInt(),
                GraphicEqParser.GAINS_DB.endInclusive.toInt(),
            )
        }

        is GraphicEqError.NotAscending -> {
            resources.getString(R.string.graphic_eq_not_ascending, number, text)
        }
    }
