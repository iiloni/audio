package org.iloni.audio.autoeq

import org.iloni.audio.dsp.BandSpread
import org.iloni.audio.dsp.EqPoint
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.TenBands
import org.iloni.audio.dsp.toTenBands

/** What a text with band values has. */
sealed interface BandList {
    /** Gains in dB from the lowest band to the highest, two or more. Their frequencies are not known. */
    data class Gains(
        val gainsDb: List<Float>,
    ) : BandList

    /** Pairs of a frequency and a gain. */
    data class Points(
        val curve: AutoEqCurve,
    ) : BandList
}

/** For the graphic equalizer. Ten gains are its bands as they are, and any other number is converted with [spread]. */
fun BandList.toTenBands(spread: BandSpread): TenBands =
    when (this) {
        is BandList.Gains -> if (isTen) TenBands(gainsDb) else spread.curve(gainsDb).toTenBands()
        is BandList.Points -> curve.toEqCurve().toTenBands()
    }

val BandList.Gains.isTen: Boolean get() = gainsDb.size == GraphicEqSettings.CENTERS_HZ.size

sealed interface BandListResult {
    data class Success(
        val list: BandList,
        /** A number with a comma, such as "3,5", if the text also makes sense with that comma read the other way. */
        val unclearComma: String? = null,
    ) : BandListResult

    data class Failure(
        val error: BandListError,
    ) : BandListResult
}

/** Why a text is not taken. A value is given by its number, counted from 1. */
sealed interface BandListError {
    data object TooFew : BandListError

    data class NotANumber(
        val number: Int,
        val text: String,
    ) : BandListError

    /** Nothing between two separators. Without it, all that follow would move to a lower band. */
    data class Missing(
        val number: Int,
    ) : BandListError

    data class OutOfRange(
        val number: Int,
        val text: String,
    ) : BandListError

    /** The text has pairs, and one of them is wrong. */
    data class InPoints(
        val error: GraphicEqError,
    ) : BandListError
}

/**
 * Reads band values that the user pasted or typed: gains, separated by commas, semicolons or white space, or pairs of a
 * frequency and a gain, as [GraphicEqParser] has them or each on a line.
 *
 * A comma between two digits can be a decimal one. It is taken for that where the whole text allows it, and the result says so
 * if it can be a separator too.
 */
object BandListParser {
    /** More than ten times what AutoEq's curves need, and still quick to show and to read while typing. */
    const val MAX_LENGTH = 20_000

    /** Far more than any equalizer has: outside of it, a number is a mistake, such as a frequency. */
    val GAINS_DB = EqPoint.GAIN_RANGE_DB

    // Not \d and \s, which on Android, unlike in unit tests, are also any other script's.
    private val number = Regex("[+-]?([0-9]+\\.?[0-9]*|\\.[0-9]+)")
    private val decibels = Regex("(?<=[0-9.]) *dB(?![a-z])", RegexOption.IGNORE_CASE)
    private val commaInNumber = Regex("(?<=[0-9]),(?=[0-9])")
    private val commaNumber = Regex("[+-]?[0-9]+,[0-9]+")
    private val separatorsForSure = Regex("\\.|,[+-]|,[0-9]+,[0-9]")
    private val space = Regex("[ \n]+")
    private val inPair = Regex("[ ,]+")
    private val betweenPairs = listOf(Regex("[;\n]"), Regex("[;,\n]"))

    /** @param areCommasSeparators the user's word on a comma that is not clear */
    fun parse(
        text: String,
        areCommasSeparators: Boolean = false,
    ): BandListResult {
        val plain = plain(text)
        val separated = read(plain)
        val example = commaNumber.find(plain)?.value
        if (example == null || separatorsForSure.containsMatchIn(plain)) return separated
        val decimal = read(plain.replace(commaInNumber, "."))
        val chosen = if (areCommasSeparators) separated else decimal
        val other = if (areCommasSeparators) decimal else separated
        return when {
            other !is BandListResult.Success -> chosen
            chosen !is BandListResult.Success -> other
            else -> chosen.copy(unclearComma = example)
        }
    }

    private fun read(text: String): BandListResult {
        val points = if (GraphicEqParser.hasLabel(text)) text else pairs(text)
        if (points == null) return readGains(text)
        return when (val result = GraphicEqParser.parse(points)) {
            is GraphicEqResult.Success -> BandListResult.Success(BandList.Points(result.curve))
            is GraphicEqResult.Failure -> BandListResult.Failure(BandListError.InPoints(result.error))
        }
    }

    /** What [GraphicEqParser] reads, if [text] is two numbers at a time and the first ones are too high to be gains. */
    private fun pairs(text: String): String? =
        betweenPairs.firstNotNullOfOrNull { between ->
            val pairs =
                text.split(between).filter(String::isNotBlank).map { it.split(inPair).filter(String::isNotEmpty) }
            val arePairs =
                pairs.size >= 2 && pairs.all { it.size == 2 } &&
                    pairs.any { (first) -> (first.toFloatOrNull() ?: 0f) > GAINS_DB.endInclusive }
            if (arePairs) pairs.joinToString("; ", "GraphicEQ: ") { it.joinToString(" ") } else null
        }

    private fun readGains(text: String): BandListResult {
        val gains = mutableListOf<Float>()
        val parts = text.split(',', ';')
        parts.forEachIndexed { index, part ->
            val values = part.split(space).filter(String::isNotEmpty)
            val at = gains.size + 1
            // The last one may be followed by a separator too.
            if (values.isEmpty() && index < parts.lastIndex) return BandListResult.Failure(BandListError.Missing(at))
            for (value in values) {
                val gainDb = if (number.matches(value)) value.toFloat() else null
                if (gainDb == null || gainDb !in GAINS_DB) {
                    val quoted = GraphicEqParser.excerpt(value)
                    val next = gains.size + 1
                    return BandListResult.Failure(
                        if (gainDb ==
                            null
                        ) {
                            BandListError.NotANumber(next, quoted)
                        } else {
                            BandListError.OutOfRange(next, quoted)
                        },
                    )
                }
                // Turns -0 into 0, which are not equal in a list.
                gains += gainDb + 0f
            }
        }
        if (gains.size < 2) return BandListResult.Failure(BandListError.TooFew)
        return BandListResult.Success(BandList.Gains(gains))
    }

    /** With the digits, signs and separators of a program. Other apps and languages have their own. */
    private fun plain(text: String): String =
        buildString {
            text.replace("\r\n", "\n").forEach { char ->
                when {
                    char == '\n' || char == '\r' -> append('\n')

                    char.isWhitespace() -> append(' ')

                    // Marks for the direction of text, and the one that some files begin with.
                    char.category == CharCategory.FORMAT -> Unit

                    char == '\u2212' || char == '\u2013' -> append('-')

                    char == '\u066B' -> append('.')

                    char == '\u060C' -> append(',')

                    char == '\u061B' -> append(';')

                    else -> append(char.digitToIntOrNull()?.digitToChar() ?: char)
                }
            }
        }.replace(decibels, " ")
}
