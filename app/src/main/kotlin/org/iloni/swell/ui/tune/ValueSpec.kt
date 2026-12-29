package org.iloni.swell.ui.tune

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import org.iloni.swell.R
import org.iloni.swell.data.SpectrumDelays
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.RangeDynamics
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToInt

enum class ValueUnit(
    @param:StringRes val text: Int,
    /** What a typed value is rounded to. */
    val decimals: Int,
) {
    /** A gain, with its sign: "+3.5 dB". */
    Gain(R.string.value_db, 1),

    /** A level below full scale, or a width: "-18.0 dB". */
    Level(R.string.value_db, 1),
    Frequency(R.string.value_hz, 0),
    Time(R.string.value_ms, 0),
    Ratio(R.string.value_ratio, 1),
    Percent(R.string.value_percent, 0),
}

/** How a slider spreads its values. */
sealed interface SliderScale {
    data object Linear : SliderScale

    /** Even steps by ear, for frequencies and ratios. */
    data object Logarithmic : SliderScale

    /** Nearly even up to [knee] and logarithmic above it, for times that begin at 0. */
    data class FromZero(
        val knee: Float,
    ) : SliderScale
}

/** What one kind of value can be, and how a slider moves through it. */
@Immutable
data class ValueSpec(
    val range: ClosedFloatingPointRange<Float>,
    val unit: ValueUnit,
    val scale: SliderScale = SliderScale.Linear,
    /** The steps of a linear slider. The others have about two significant digits. */
    val step: Float = 0.5f,
) {
    /** About how many steps there are from one end to the other for what goes by [next]. */
    val stepCount: Int
        get() =
            when {
                scale == SliderScale.Linear -> ((range.endInclusive - range.start) / step).roundToInt()
                unit == ValueUnit.Frequency -> (log2(range.endInclusive / range.start) * STEPS_PER_OCTAVE).roundToInt()
                else -> SCALED_STEPS
            }

    /** Where [value] is on the slider, from 0 to 1. */
    fun fractionOf(value: Float): Float {
        val (from, to) = range.start to range.endInclusive
        return when (scale) {
            SliderScale.Linear -> (value - from) / (to - from)
            SliderScale.Logarithmic -> ln(value / from) / ln(to / from)
            is SliderScale.FromZero -> ln(1 + value / scale.knee) / ln(1 + to / scale.knee)
        }.coerceIn(0f, 1f)
    }

    /** The round value at [fraction] of the slider. */
    fun valueAt(fraction: Float): Float {
        val (from, to) = range.start to range.endInclusive
        val part = fraction.coerceIn(0f, 1f)
        val exact =
            when (scale) {
                SliderScale.Linear -> from + part * (to - from)
                SliderScale.Logarithmic -> from * (to / from).pow(part)
                is SliderScale.FromZero -> scale.knee * (exp(part * ln(1 + to / scale.knee)) - 1)
            }
        return round(exact)
    }

    /** The value closest to [value] that is round enough for a slider, and in range. */
    fun round(value: Float): Float = rounded(value.coerceIn(range)).coerceIn(range)

    /**
     * [round], in a drag that began at [start]. Near there it is [start] itself, which can be less round, as when it was typed: a
     * drag that ends where it began changes nothing.
     */
    fun roundInDrag(
        value: Float,
        start: Float,
    ): Float = round(value).let { if (it == round(start)) start else it }

    /**
     * One step up or down from [value], which always changes it unless it is at the end. For the buttons beside a value, for
     * keys and for assistive technology.
     */
    fun next(
        value: Float,
        isUp: Boolean,
    ): Float {
        if (unit == ValueUnit.Frequency) return nextFrequency(value, isUp)
        val sign = if (isUp) 1 else -1
        val next = valueAt(fractionOf(value) + sign * 1f / stepCount)
        val isFurther = if (isUp) next > value else next < value
        // Low values are closer together than their round neighbors.
        return if (isFurther) next else (value + sign * smallest).coerceIn(range)
    }

    /**
     * The next multiple of a round step, so that a step back leads to where the last one began. It is less than a semitone, as
     * a coarser one can be heard to miss the right place: 1 Hz up to 50, 2 up to 100, 5 up to 200, 10 up to 500 and so on.
     */
    private fun nextFrequency(
        value: Float,
        isUp: Boolean,
    ): Float {
        // On the way down, the steps are those of what is below.
        val from = if (isUp) value else value * (1 - TINY)
        val digit = 10f.pow(floor(log10(from)) - 1)
        val step =
            when {
                from < 50 -> 1f
                from / digit < 20 -> digit / 2
                from / digit < 50 -> digit
                else -> digit * 2
            }
        val steps = value / step
        val next = if (isUp) floor(steps + TINY) + 1 else ceil(steps - TINY) - 1
        return (next * step).coerceIn(range)
    }

    /** What the user typed, or null if it is no number or out of range. */
    fun parse(text: String): Float? {
        val number = plainNumber(text)?.toFloatOrNull() ?: return null
        // Where only negative values are possible, nobody needs to type the sign.
        val meant = if (range.endInclusive <= 0 && number > 0) -number else number
        return BigDecimal(
            meant.toDouble(),
        ).setScale(unit.decimals, RoundingMode.HALF_UP).toFloat().takeIf { it in range }
    }

    private val smallest get() = 10f.pow(-unit.decimals)

    private fun rounded(value: Float): Float {
        val to =
            when {
                scale == SliderScale.Linear -> step
                value < 10 -> smallest
                else -> stepAt(value)
            }
        val tidy = (value / to).roundToInt() * to
        return BigDecimal(tidy.toDouble()).setScale(unit.decimals.coerceAtLeast(1), RoundingMode.HALF_UP).toFloat()
    }

    /** 1 up to 100, 5 up to 500, 10 up to 1000, 50 up to 5000 and so on: never more than 5 percent. */
    private fun stepAt(value: Float): Float {
        val digit = 10f.pow(floor(log10(value)) - 1)
        return if (value / digit < 50 && digit > 1) digit / 2 else digit
    }

    companion object {
        private const val SCALED_STEPS = 60
        private const val STEPS_PER_OCTAVE = 24

        /** Less than any step, and more than what a float is off by. */
        private const val TINY = 1e-4f

        val Strength =
            ValueSpec(
                range =
                    AutoEqSettings.STRENGTH_RANGE_PERCENT.run { first.toFloat()..last.toFloat() },
                unit = ValueUnit.Percent,
                step = 1f,
            )
        val EqBand = ValueSpec(GraphicEqSettings.GAIN_RANGE_DB, ValueUnit.Gain)
        val BassCutoff = ValueSpec(BassTunerSettings.CUTOFF_RANGE_HZ, ValueUnit.Frequency, SliderScale.Logarithmic)
        val BassGain = ValueSpec(BassTunerSettings.GAIN_RANGE_DB, ValueUnit.Gain)
        val Edge = ValueSpec(DynamicsRange.EDGE_RANGE_HZ, ValueUnit.Frequency, SliderScale.Logarithmic)
        val Threshold = ValueSpec(RangeDynamics.THRESHOLD_RANGE_DB, ValueUnit.Level)
        val Ratio = ValueSpec(RangeDynamics.RATIO_RANGE, ValueUnit.Ratio, SliderScale.Logarithmic)
        val Attack = ValueSpec(RangeDynamics.ATTACK_RANGE_MS, ValueUnit.Time, SliderScale.FromZero(5f))
        val Release = ValueSpec(RangeDynamics.RELEASE_RANGE_MS, ValueUnit.Time, SliderScale.FromZero(50f))
        val Knee = ValueSpec(RangeDynamics.KNEE_RANGE_DB, ValueUnit.Level)
        val RangeGain = ValueSpec(RangeDynamics.GAIN_RANGE_DB, ValueUnit.Gain)
        val SafetyMargin = ValueSpec(HeadroomSettings.SAFETY_MARGIN_RANGE_DB, ValueUnit.Level)
        val ManualHeadroom = ValueSpec(HeadroomSettings.MANUAL_GAIN_RANGE_DB, ValueUnit.Level)
        val SpectrumDelay =
            ValueSpec(
                range = SpectrumDelays.RANGE_MS.first.toFloat()..SpectrumDelays.RANGE_MS.last.toFloat(),
                unit = ValueUnit.Time,
                step = SpectrumDelays.STEP_MS.toFloat(),
            )
        val Balance = ValueSpec(ChannelBalance.RANGE_DB, ValueUnit.Level)
    }
}

/** [text] with the digits and signs of a program, or null if it has anything else. Many languages have their own. */
private fun plainNumber(text: String): String? =
    buildString {
        withoutMarks(text).forEach { char ->
            when (char) {
                in '0'..'9', '.', '-', '+' -> append(char)
                ',', ARABIC_DECIMAL_SEPARATOR -> append('.')
                MINUS -> append('-')
                else -> append(char.digitToIntOrNull() ?: return null)
            }
        }
    }

/** Without spaces, and without the invisible marks for the direction of text that some languages have at a sign. */
internal fun withoutMarks(text: String): String =
    text.filterNot { it.isWhitespace() || it.category == CharCategory.FORMAT }

internal const val MINUS = '\u2212'
private const val ARABIC_DECIMAL_SEPARATOR = '\u066B'

/** The number alone, as the user would type it. */
fun ValueUnit.number(
    value: Float,
    locale: Locale,
): String {
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val pattern =
        when (this) {
            ValueUnit.Gain -> "+0.0;-0.0"
            ValueUnit.Level, ValueUnit.Ratio -> "0.0"
            ValueUnit.Frequency, ValueUnit.Time, ValueUnit.Percent -> "0"
        }
    // Neither "-0.0" nor "+0.0".
    val shown = if (abs(value) < 0.05f) 0f else value
    return DecimalFormat(if (shown == 0f && this == ValueUnit.Gain) "0.0" else pattern, symbols).format(shown)
}

/** The value with its unit, for the screen and to be read aloud. */
@Composable
fun ValueUnit.format(value: Float): String {
    val locale = LocalConfiguration.current.locales[0]
    if (this == ValueUnit.Frequency && value >= 1_000) {
        val number = DecimalFormat("0.##", DecimalFormatSymbols.getInstance(locale)).format(value / 1_000)
        return stringResource(R.string.value_khz, number)
    }
    return stringResource(text, number(value, locale))
}
