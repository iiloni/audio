package org.iloni.swell.dsp

/**
 * Everything the user has set for one profile, as they set it. Nothing here depends on a device: [plan] fits it to one,
 * and never changes these values.
 *
 * A module that is off keeps its settings.
 */
data class ProcessingSettings(
    val headroom: HeadroomSettings = HeadroomSettings(),
    val balance: ChannelBalance = ChannelBalance(),
    val autoEq: AutoEqSettings = AutoEqSettings(),
    /**
     * The Shared EQ, which is a part of AutoEq: that turns it on and off and scales it, for whichever headphone. It is the same in
     * every profile, and what holds them all sees to that.
     */
    val sharedEq: GraphicEqSettings = GraphicEqSettings(),
    val bandDynamics: BandDynamicsSettings = BandDynamicsSettings(),
    val graphicEq: GraphicEqSettings = GraphicEqSettings(),
    val bassTuner: BassTunerSettings = BassTunerSettings(),
    val limiter: LimiterSettings = LimiterSettings(),
) {
    init {
        require(sharedEq.isOn) { "Shared EQ is turned off by AutoEq only" }
    }

    /** What is this profile's alone: all but the Shared EQ. */
    val own: ProcessingSettings
        get() = copy(sharedEq = GraphicEqSettings())
}

/** How much the input is turned down so that the equalizers cannot clip. */
data class HeadroomSettings(
    val isAutomatic: Boolean = true,
    /** What automatic headroom leaves on top of the highest gain. */
    val safetyMarginDb: Float = 1f,
    /** The input gain while [isAutomatic] is off. */
    val manualGainDb: Float = 0f,
) {
    init {
        require(safetyMarginDb in SAFETY_MARGIN_RANGE_DB) { "Safety margin out of range: $safetyMarginDb dB" }
        require(manualGainDb in MANUAL_GAIN_RANGE_DB) { "Manual gain out of range: $manualGainDb dB" }
    }

    companion object {
        val SAFETY_MARGIN_RANGE_DB = 0f..12f
        val MANUAL_GAIN_RANGE_DB = -40f..0f
    }
}

/** What each channel is turned down by, on top of the headroom. */
data class ChannelBalance(
    val leftDb: Float = 0f,
    val rightDb: Float = 0f,
) {
    init {
        require(leftDb in RANGE_DB && rightDb in RANGE_DB) { "Balance out of range: $leftDb and $rightDb dB" }
    }

    companion object {
        val RANGE_DB = -12f..0f
    }
}

/** The headphone correction, before all dynamics. */
data class AutoEqSettings(
    val isOn: Boolean = true,
    val curve: EqCurve? = null,
    /** What [curve] is a copy of, or null if that is unknown. It changes nothing about the sound. */
    val reference: CurveReference? = null,
    /** How much of each of the [curve]'s gains in dB is applied. */
    val strengthPercent: Int = FULL_STRENGTH_PERCENT,
) {
    init {
        require(curve != null || reference == null) { "Curve reference is missing its curve" }
        require(strengthPercent in STRENGTH_RANGE_PERCENT) { "Strength out of range: $strengthPercent%" }
    }

    /** Without a curve there is nothing to correct, and so no Shared EQ either: the profile can be for a speaker or a car. */
    val isInUse: Boolean
        get() = isOn && curve != null

    /**
     * What the module does to the sound at one frequency, [sharedEq] included, and 0 while it is not [in use][isInUse]. Whatever
     * needs the correction takes it from here and never from the two curves, which do not have the strength in them.
     */
    fun gainAtDb(
        frequencyHz: Double,
        sharedEq: GraphicEqSettings,
    ): Double =
        if (isOn && curve != null) {
            (curve.gainAtDb(frequencyHz) + sharedEq.gainAtDb(frequencyHz)) * (strengthPercent / 100.0)
        } else {
            0.0
        }

    companion object {
        const val FULL_STRENGTH_PERCENT = 100

        /** Not more than the whole curve, which would overdo the correction and take more headroom. */
        val STRENGTH_RANGE_PERCENT = 0..FULL_STRENGTH_PERCENT
    }
}

/** Where a curve comes from, in words: the catalog's ids change whenever it is updated. */
data class CurveReference(
    /** The headphone, or what the imported file was called. */
    val name: String,
    /** Who measured it and on what, or null for an imported file. */
    val source: String? = null,
)

/** Limiting or compression of chosen [ranges], in order of frequency and without overlap. They may touch. */
data class BandDynamicsSettings(
    val isOn: Boolean = true,
    val ranges: List<DynamicsRange> = emptyList(),
) {
    init {
        require(ranges.zipWithNext().all { (a, b) -> a.highHz <= b.lowHz }) {
            "Ranges must be in ascending order without overlapping"
        }
        require(ranges.distinctBy { it.number }.size == ranges.size) { "Two ranges have the same number" }
    }
}

/** Dynamics between two frequencies. The effect works in steps of about 23 Hz, so [plan] moves the edges a little. */
data class DynamicsRange(
    val lowHz: Float,
    val highHz: Float,
    val dynamics: RangeDynamics = DynamicsPreset.SOFT_LIMITER.dynamics,
    /** Tells it apart from the others, and stays when it is moved past them: the order says nothing about it. */
    val number: Int = 1,
    /** What the user calls it. Without a name it goes by its [number]. */
    val name: String? = null,
    /** While it is off, its sound passes unchanged. */
    val isOn: Boolean = true,
) {
    init {
        require(number >= 1) { "Invalid range number: $number" }
        require(name == null || isPlainName(name, MAX_NAME_LENGTH)) { "Invalid range name" }
        require(lowHz in EDGE_RANGE_HZ && highHz in EDGE_RANGE_HZ) { "Edges out of range: $lowHz to $highHz Hz" }
        require(lowHz < highHz) { "Invalid range: $lowHz to $highHz Hz" }
    }

    companion object {
        val EDGE_RANGE_HZ = 20f..20_000f

        /** Enough for a few words, and short enough for a line on a phone. */
        const val MAX_NAME_LENGTH = 24
    }
}

/**
 * How a range is compressed. Levels are the RMS of the range's sound in dB below full scale, measured about every 21 ms,
 * so an [attackMs] of a few milliseconds is as good as none.
 */
data class RangeDynamics(
    val thresholdDb: Float,
    val ratio: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val kneeDb: Float = 0f,
    /** Raises only the level that is compared with the threshold, never the sound itself. */
    val preGainDb: Float = 0f,
    val postGainDb: Float = 0f,
) {
    init {
        require(thresholdDb in THRESHOLD_RANGE_DB) { "Threshold out of range: $thresholdDb dB" }
        require(ratio in RATIO_RANGE) { "Ratio out of range: $ratio" }
        require(attackMs in ATTACK_RANGE_MS) { "Attack out of range: $attackMs ms" }
        require(releaseMs in RELEASE_RANGE_MS) { "Release out of range: $releaseMs ms" }
        require(kneeDb in KNEE_RANGE_DB) { "Knee out of range: $kneeDb dB" }
        require(preGainDb in GAIN_RANGE_DB && postGainDb in GAIN_RANGE_DB) {
            "Gain out of range: $preGainDb and $postGainDb dB"
        }
    }

    /** The preset these values belong to, at any threshold, as that is set for the music and not for the preset. */
    val preset: DynamicsPreset?
        get() = DynamicsPreset.entries.find { it.dynamics.copy(thresholdDb = thresholdDb) == this }

    companion object {
        val THRESHOLD_RANGE_DB = -60f..0f

        /** The upper end is AOSP's own limit. */
        val RATIO_RANGE = 1f..50f
        val ATTACK_RANGE_MS = 0f..500f
        val RELEASE_RANGE_MS = 0f..5_000f
        val KNEE_RANGE_DB = 0f..24f
        val GAIN_RANGE_DB = -24f..24f
    }
}

/**
 * Starting points for a range. None of them makes a tone at full scale louder, as automatic headroom does not count what a
 * range adds.
 */
enum class DynamicsPreset(
    val dynamics: RangeDynamics,
) {
    HARD_LIMITER(RangeDynamics(thresholdDb = -18f, ratio = 20f, attackMs = 1f, releaseMs = 80f)),
    SOFT_LIMITER(RangeDynamics(thresholdDb = -18f, ratio = 4f, attackMs = 10f, releaseMs = 200f, kneeDb = 6f)),

    /** Lets the start of a beat through and turns down what follows, then recovers before the next one. */
    BASS_PUNCH(RangeDynamics(thresholdDb = -24f, ratio = 3f, attackMs = 80f, releaseMs = 120f, kneeDb = 6f)),

    /** Turns the beat itself down, and raises what rings on between beats. */
    BASS_RUMBLE(
        RangeDynamics(
            thresholdDb = -30f,
            ratio = 3f,
            attackMs = 5f,
            releaseMs = 600f,
            kneeDb = 6f,
            postGainDb = 6f,
        ),
    ),
}

/**
 * Ten bands an octave apart, joined into one smooth curve. Either a preset is chosen or Custom, the user's own gains, which are
 * kept while a preset is. Gains without a word about that are the preset that has them, or else Custom.
 */
data class GraphicEqSettings(
    val isOn: Boolean = true,
    /** What is heard: one gain for each of [CENTERS_HZ]. */
    val gainsDb: List<Float> = GraphicEqPreset.FLAT.gainsDb,
    /** The preset chosen last, also once its gains [were edited][isEdited]. Null while Custom is chosen. */
    val preset: GraphicEqPreset? = GraphicEqPreset.entries.find { it.gainsDb == gainsDb },
    /** The user's own gains, or null until there are any. */
    val customDb: List<Float>? = if (preset == null) gainsDb else null,
) {
    init {
        for (gains in listOfNotNull(gainsDb, customDb)) {
            require(gains.size == CENTERS_HZ.size) { "${gains.size} gains for ${CENTERS_HZ.size} bands" }
            require(gains.all { it in GAIN_RANGE_DB }) { "Gain out of range: $gains dB" }
        }
        require(preset != null || gainsDb == customDb) { "Custom is chosen but has other gains" }
    }

    /** Whether the gains are no longer the [preset]'s: edited, or from a version of the app that had others for it. */
    val isEdited: Boolean
        get() = preset != null && preset.gainsDb != gainsDb

    /** Whether nothing changes the sound, also while it is on. */
    val isFlat: Boolean
        get() = gainsDb.all { it == 0f }

    /** Whether there are edited gains that are not saved, and a Custom that they would replace. */
    val canReplaceCustom: Boolean
        get() = isEdited && customDb != null

    /** Drops edits that were not saved as Custom. */
    fun withPreset(preset: GraphicEqPreset): GraphicEqSettings = copy(gainsDb = preset.gainsDb, preset = preset)

    /** Brings the user's own gains back. Without any, they begin as what is heard now. */
    fun withCustom(): GraphicEqSettings {
        val own = customDb ?: gainsDb
        return copy(gainsDb = own, preset = null, customDb = own)
    }

    /** Makes [gainsDb] the user's own gains, by default what is heard now, and chooses them. */
    fun replacingCustom(gainsDb: List<Float> = this.gainsDb): GraphicEqSettings =
        copy(gainsDb = gainsDb, preset = null, customDb = gainsDb)

    /**
     * One band edited. That changes Custom while it is chosen, and creates it if there is none, but never touches one while a
     * preset is chosen.
     *
     * [began] is what a drag began with: when it is back there, nothing was edited.
     */
    fun withBand(
        band: Int,
        gainDb: Float,
        began: GraphicEqSettings = this,
    ): GraphicEqSettings {
        val gains = gainsDb.mapIndexed { i, old -> if (i == band) gainDb.coerceIn(GAIN_RANGE_DB) else old }
        return when {
            gains == began.gainsDb -> copy(gainsDb = gains, preset = began.preset, customDb = began.customDb)
            preset != null && customDb != null -> copy(gainsDb = gains)
            else -> copy(gainsDb = gains, preset = null, customDb = gains)
        }
    }

    /** Meets every band's gain at its center. */
    val curve = EqCurve(CENTERS_HZ.zip(gainsDb, ::EqPoint))

    /** What the module does to the sound at one frequency, and 0 while it is off. */
    fun gainAtDb(frequencyHz: Double): Double = if (isOn) curve.gainAtDb(frequencyHz) else 0.0

    companion object {
        val CENTERS_HZ = listOf(31f, 62f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)
        val GAIN_RANGE_DB = -12f..12f
    }
}

/**
 * Profiles keep the gains they have. So one with a preset that gets other values here sounds as before, and shows it as edited
 * until it is chosen again. How presets are stored is in `SettingsJson.kt`.
 */
enum class GraphicEqPreset(
    val gainsDb: List<Float>,
) {
    FLAT(List(GraphicEqSettings.CENTERS_HZ.size) { 0f }),
    BASS_BOOST(listOf(6f, 5f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f)),
    TREBLE_BOOST(listOf(0f, 0f, 0f, 0f, 0f, 0f, 1.5f, 3.5f, 5f, 6f)),
    VOCAL_BOOST(listOf(-3f, -2f, -1f, 0f, 1.5f, 3f, 3.5f, 2.5f, 0.5f, -1f)),

    /** A strong V: warm upper bass, mids held back around 1 kHz, and bright treble. */
    CLEAR(listOf(1f, 3.5f, 5f, 3f, 0.5f, -1f, 1.5f, 4f, 6f, 5f)),
}

/** A static low shelf, "Natural": the whole gain well below the cutoff, half of it at the cutoff, and none well above. */
data class BassTunerSettings(
    val isOn: Boolean = true,
    val cutoffHz: Float = 90f,
    val gainDb: Float = 0f,
) {
    init {
        require(cutoffHz in CUTOFF_RANGE_HZ) { "Cutoff out of range: $cutoffHz Hz" }
        require(gainDb in GAIN_RANGE_DB) { "Gain out of range: $gainDb dB" }
    }

    fun gainAtDb(frequencyHz: Double): Double {
        val ratio = frequencyHz / cutoffHz
        return gainDb / (1 + ratio * ratio)
    }

    companion object {
        val CUTOFF_RANGE_HZ = 30f..300f
        val GAIN_RANGE_DB = -12f..12f
    }
}

/** Over the whole spectrum and last in the chain. It goes by RMS like the ranges, so it lets short peaks through. */
data class LimiterSettings(
    val isOn: Boolean = false,
    val thresholdDb: Float = -6f,
    val ratio: Float = 10f,
    val attackMs: Float = 1f,
    val releaseMs: Float = 60f,
    val postGainDb: Float = 0f,
) {
    init {
        require(thresholdDb in RangeDynamics.THRESHOLD_RANGE_DB) { "Threshold out of range: $thresholdDb dB" }
        require(ratio in RangeDynamics.RATIO_RANGE) { "Ratio out of range: $ratio" }
        require(attackMs in RangeDynamics.ATTACK_RANGE_MS) { "Attack out of range: $attackMs ms" }
        require(releaseMs in RangeDynamics.RELEASE_RANGE_MS) { "Release out of range: $releaseMs ms" }
        require(postGainDb in RangeDynamics.GAIN_RANGE_DB) { "Gain out of range: $postGainDb dB" }
    }
}
