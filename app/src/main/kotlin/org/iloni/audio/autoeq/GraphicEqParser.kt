package org.iloni.audio.autoeq

/** What came of reading a `GraphicEQ:` file. */
sealed interface GraphicEqResult {
    data class Success(
        val curve: AutoEqCurve,
    ) : GraphicEqResult

    data class Failure(
        val error: GraphicEqError,
    ) : GraphicEqResult
}

/** Why a file is not imported. A point is given by its number, counted from 1, and what the file has there. */
sealed interface GraphicEqError {
    /** The file could not be opened or read. */
    data object Unreadable : GraphicEqError

    data class TooLarge(
        val limitBytes: Int,
    ) : GraphicEqError

    data object NotText : GraphicEqError

    /** There is no `GraphicEQ:` line, as in AutoEq's files for parametric equalizers. */
    data object NoGraphicEq : GraphicEqError

    data object SeveralGraphicEqs : GraphicEqError

    /** The file also has a setting that would be lost, such as a filter. */
    data class UnsupportedLine(
        val lineNumber: Int,
        val text: String,
    ) : GraphicEqError

    data object TooFewPoints : GraphicEqError

    data class NotAPoint(
        val number: Int,
        val text: String,
    ) : GraphicEqError

    data class FrequencyOutOfRange(
        val number: Int,
        val text: String,
    ) : GraphicEqError

    data class GainOutOfRange(
        val number: Int,
        val text: String,
    ) : GraphicEqError

    data class NotAscending(
        val number: Int,
        val text: String,
    ) : GraphicEqError
}

/**
 * Reads the text that AutoEq writes, and Wavelet and Equalizer APO read: `GraphicEQ: 20 -7.4; 21 -7.3; …`, pairs of a
 * frequency in Hz and a gain in dB. Any number of points will do.
 */
object GraphicEqParser {
    /** Far above and below what can be heard: outside of it, a number is a mistake. */
    val FREQUENCIES_HZ = 1f..100_000f

    /** AutoEq's older files begin with -84 dB at 10 Hz. */
    val GAINS_DB = -120f..40f

    private const val EXCERPT_LENGTH = 32
    private val label = Regex("^GraphicEQ\\s*:", RegexOption.IGNORE_CASE)

    // Headroom is worked out from the curve, so a preamp says nothing new.
    private val ignored = Regex("^(#|Preamp\\s*:)", RegexOption.IGNORE_CASE)

    // Not \d, which on Android, unlike in unit tests, is also any other script's digit, and toFloat() takes only these.
    private val number = Regex("[+-]?[0-9]+(\\.[0-9]+)?")
    private val whitespace = Regex("\\s+")

    /** Whether a line of [text] begins like the one that [parse] reads. */
    internal fun hasLabel(text: String): Boolean = text.lineSequence().any { label.containsMatchIn(it.trim()) }

    fun parse(text: String): GraphicEqResult {
        if ('\u0000' in text) return GraphicEqResult.Failure(GraphicEqError.NotText)
        val lines = text.removePrefix("\uFEFF").lines().map(String::trim)
        val curves = lines.filter(label::containsMatchIn)
        val other = lines.indexOfFirst { it.isNotEmpty() && !label.containsMatchIn(it) && !ignored.containsMatchIn(it) }
        return when {
            curves.isEmpty() -> GraphicEqResult.Failure(GraphicEqError.NoGraphicEq)
            curves.size > 1 -> GraphicEqResult.Failure(GraphicEqError.SeveralGraphicEqs)
            other >= 0 -> GraphicEqResult.Failure(GraphicEqError.UnsupportedLine(other + 1, excerpt(lines[other])))
            else -> parsePoints(curves.single().replaceFirst(label, ""))
        }
    }

    private fun parsePoints(text: String): GraphicEqResult {
        val points = mutableListOf<AutoEqPoint>()
        // The last one may end in a semicolon too.
        val pairs = text.trim().removeSuffix(";")
        if (pairs.isBlank()) return GraphicEqResult.Failure(GraphicEqError.TooFewPoints)
        pairs.splitToSequence(';').forEachIndexed { index, pair ->
            val at = index + 1
            val values = pair.trim().split(whitespace)
            val error =
                if (values.size != 2 || !values.all(number::matches)) {
                    GraphicEqError.NotAPoint(at, excerpt(pair))
                } else {
                    val point = AutoEqPoint(values[0].toFloat(), values[1].toFloat())
                    val last = points.lastOrNull()
                    points += point
                    when {
                        point.frequencyHz !in FREQUENCIES_HZ -> {
                            GraphicEqError.FrequencyOutOfRange(at, excerpt(pair))
                        }

                        point.gainDb !in GAINS_DB -> {
                            GraphicEqError.GainOutOfRange(at, excerpt(pair))
                        }

                        last != null && point.frequencyHz <= last.frequencyHz -> {
                            GraphicEqError.NotAscending(at, excerpt(pair))
                        }

                        else -> {
                            null
                        }
                    }
                }
            if (error != null) return GraphicEqResult.Failure(error)
        }
        if (points.size < 2) return GraphicEqResult.Failure(GraphicEqError.TooFewPoints)
        return GraphicEqResult.Success(AutoEqCurve(points))
    }

    /** Short enough to show: in a damaged file, a "point" can be all the rest of it. */
    internal fun excerpt(text: String): String {
        val clean = text.trim().replace(whitespace, " ")
        return if (clean.length <= EXCERPT_LENGTH) clean else clean.take(EXCERPT_LENGTH).trimEnd() + "…"
    }
}
