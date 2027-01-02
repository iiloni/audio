package org.iloni.swell.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.iloni.swell.dsp.AutoEqSettings
import org.iloni.swell.dsp.BandDynamicsSettings
import org.iloni.swell.dsp.BassTunerSettings
import org.iloni.swell.dsp.ChannelBalance
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.DynamicsRange
import org.iloni.swell.dsp.EqCurve
import org.iloni.swell.dsp.EqPoint
import org.iloni.swell.dsp.GraphicEqPreset
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.HeadroomSettings
import org.iloni.swell.dsp.LimiterSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.dsp.RangeDynamics

/*
 * How settings are written, in the database and in backups. The classes here are that format and nothing else, so that
 * renaming something in `dsp` cannot change it by accident.
 *
 * Every value is written, and reading needs all of them and accepts no others. So a profile never changes because a default
 * did, and a value that this version does not know is not lost without a word. Whatever changes in the format, a new module
 * or a limit that gets tighter included, therefore needs the next version and an upgrade (docs/rules/app.md).
 */

/** What brings a document from one version of the format to the next. */
internal class FormatUpgrade(
    /** One profile's settings. */
    val settings: (JsonObject) -> JsonObject = { it },
    /** What the Shared EQ is set to. */
    val sharedEq: (JsonObject) -> JsonObject = { it },
    /** A whole backup, whose profiles and Shared EQ are upgraded already. */
    val backup: (JsonObject) -> JsonObject = { it },
)

/**
 * The one version of the settings and of backups. [upgrades] has what leads from version 1 to 2 first, and so on: only tests
 * pass others.
 */
internal class StoredFormat(
    private val upgrades: List<FormatUpgrade> = UPGRADES,
) {
    val version = upgrades.size + 1

    fun encode(settings: ProcessingSettings): String {
        val text = json.encodeToString(SettingsDto.of(settings))
        val bytes = text.encodeToByteArray().size
        require(bytes <= MAX_SETTINGS_BYTES) { "Settings too long to store: $bytes bytes" }
        return text
    }

    /** Throws an [IllegalArgumentException] for anything but valid settings of this [version] or an older one. */
    fun decode(
        text: String,
        version: Int,
    ): ProcessingSettings {
        require(version in 1..this.version) { "Unsupported settings version: $version" }
        if (version == this.version) return json.decodeFromString<SettingsDto>(text).toSettings()
        val upgraded =
            upgradesFrom(version).fold(json.parseToJsonElement(text).jsonObject) { old, step -> step.settings(old) }
        return json.decodeFromJsonElement(SettingsDto.serializer(), upgraded).toSettings()
    }

    /** The Shared EQ is stored once, apart from the profiles. */
    fun encodeSharedEq(values: GraphicEqSettings): String = json.encodeToString(SharedEqDto.of(values))

    /** Throws like [decode]. */
    fun decodeSharedEq(
        text: String,
        version: Int,
    ): GraphicEqSettings {
        require(version in FIRST_WITH_SHARED_EQ..this.version) { "Unsupported Shared EQ version: $version" }
        val upgraded =
            upgradesFrom(version).fold(json.parseToJsonElement(text).jsonObject) { old, step -> step.sharedEq(old) }
        return json.decodeFromJsonElement(SharedEqDto.serializer(), upgraded).toValues()
    }

    /** Throws like [decode]. */
    fun upgradeBackup(
        root: JsonObject,
        version: Int,
    ): JsonObject =
        upgradesFrom(version).fold(root) { old, step ->
            val profiles =
                old.required("profiles").jsonArray.map {
                    val profile = it.jsonObject
                    JsonObject(profile + ("settings" to step.settings(profile.required("settings").jsonObject)))
                }
            val sharedEq = (old[SHARED_EQ] as? JsonObject)?.let { mapOf(SHARED_EQ to step.sharedEq(it)) }.orEmpty()
            step.backup(JsonObject(old + ("profiles" to JsonArray(profiles)) + sharedEq))
        }

    private fun JsonObject.required(key: String) = requireNotNull(get(key)) { "Missing \"$key\"" }

    private fun upgradesFrom(version: Int) = upgrades.drop(version - 1)

    companion object {
        /** Android cannot read a row of 2 MB back. The longest `GraphicEQ:` file that can be imported makes half of this. */
        const val MAX_SETTINGS_BYTES = 1_000_000

        private const val FIRST_WITH_SHARED_EQ = 6
        private const val SHARED_EQ = "sharedEq"

        private val UPGRADES =
            listOf(
                // 2: automatic switching. Only backups have it.
                newAppSetting("autoSwitch", JsonPrimitive(true)),
                // 3: the scaling of the spectrum. Only backups have it.
                newAppSetting("spectrumNormalized", JsonPrimitive(false)),
                // 4: the chosen preset of the graphic equalizer, and Custom.
                FormatUpgrade(settings = ::withCustomGains),
                // 5: the strength of the AutoEq curve.
                FormatUpgrade(settings = ::withFullStrength),
                // 6: the Shared EQ, which profiles have nothing of.
                FormatUpgrade(backup = { JsonObject(it + (SHARED_EQ to JsonNull)) }),
                // 7: a number, a name and a switch for each range.
                FormatUpgrade(settings = ::withNumberedRanges),
            )

        /** The presets of version 3, which had only gains. These stay as they are when a preset gets others. */
        private val PRESETS_OF_3 =
            mapOf(
                "flat" to List(10) { 0f },
                "bassBoost" to listOf(6f, 5f, 3.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f),
                "trebleBoost" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 1.5f, 3.5f, 5f, 6f),
                "vocalBoost" to listOf(-3f, -2f, -1f, 0f, 1.5f, 3f, 3.5f, 2.5f, 0.5f, -1f),
                "clear" to listOf(1f, 3.5f, 5f, 3f, 0.5f, -1f, 1.5f, 4f, 6f, 5f),
            )

        /** Gains that are no preset are the user's own. What is not valid stays, to be refused with its place in the file. */
        private fun withCustomGains(old: JsonObject): JsonObject {
            val equalizer = old["graphicEq"] as? JsonObject ?: return old
            val stored = equalizer["gainsDb"] as? JsonArray ?: return old
            val gainsDb = stored.map { (it as? JsonPrimitive)?.floatOrNull }
            val preset = PRESETS_OF_3.entries.find { it.value == gainsDb }?.key
            val added = mapOf("preset" to JsonPrimitive(preset), "customDb" to if (preset == null) stored else JsonNull)
            return JsonObject(old + ("graphicEq" to JsonObject(equalizer + added)))
        }

        /** Until version 5 a curve was always applied as it is. */
        private fun withFullStrength(old: JsonObject): JsonObject {
            val autoEq = old["autoEq"] as? JsonObject ?: return old
            return JsonObject(old + ("autoEq" to JsonObject(autoEq + ("strengthPercent" to JsonPrimitive(100)))))
        }

        /** Until version 6 a range was known by its place, had no name and was always on. */
        private fun withNumberedRanges(old: JsonObject): JsonObject {
            val dynamics = old["bandDynamics"] as? JsonObject ?: return old
            val stored = dynamics["ranges"] as? JsonArray ?: return old
            val ranges =
                stored.mapIndexed { index, range ->
                    val added =
                        mapOf(
                            "number" to JsonPrimitive(index + 1),
                            "name" to JsonNull,
                            "on" to JsonPrimitive(true),
                        )
                    if (range is JsonObject) JsonObject(range + added) else range
                }
            return JsonObject(old + ("bandDynamics" to JsonObject(dynamics + ("ranges" to JsonArray(ranges)))))
        }

        /** An older backup gets [value], the default, for a setting it does not know. */
        private fun newAppSetting(
            name: String,
            value: JsonPrimitive,
        ) = FormatUpgrade(backup = { old ->
            val settings = old["settings"] as? JsonObject
            if (settings == null) old else JsonObject(old + ("settings" to JsonObject(settings + (name to value))))
        })

        val json = Json
    }
}

@Serializable
internal class SettingsDto(
    private val headroom: HeadroomDto,
    private val balance: BalanceDto,
    private val autoEq: AutoEqDto,
    private val bandDynamics: BandDynamicsDto,
    private val graphicEq: GraphicEqDto,
    private val bassTuner: BassTunerDto,
    private val limiter: LimiterDto,
) {
    /** Throws an [IllegalArgumentException] for values beyond the limits in `dsp`. What the Shared EQ is set to is not in here. */
    fun toSettings() =
        ProcessingSettings(
            headroom = HeadroomSettings(headroom.automatic, headroom.safetyMarginDb, headroom.manualGainDb),
            balance = ChannelBalance(balance.leftDb, balance.rightDb),
            autoEq =
                AutoEqSettings(
                    isOn = autoEq.on,
                    curve = autoEq.curve?.toCurve(),
                    reference = autoEq.curve?.toReference(),
                    strengthPercent = autoEq.strengthPercent,
                ),
            bandDynamics = BandDynamicsSettings(bandDynamics.on, bandDynamics.ranges.map(RangeDto::toRange)),
            graphicEq = graphicEq.toSettings(),
            bassTuner = BassTunerSettings(bassTuner.on, bassTuner.cutoffHz, bassTuner.gainDb),
            limiter =
                LimiterSettings(
                    isOn = limiter.on,
                    thresholdDb = limiter.thresholdDb,
                    ratio = limiter.ratio,
                    attackMs = limiter.attackMs,
                    releaseMs = limiter.releaseMs,
                    postGainDb = limiter.postGainDb,
                ),
        )

    companion object {
        fun of(settings: ProcessingSettings) =
            with(settings) {
                SettingsDto(
                    headroom = HeadroomDto(headroom.isAutomatic, headroom.safetyMarginDb, headroom.manualGainDb),
                    balance = BalanceDto(balance.leftDb, balance.rightDb),
                    autoEq =
                        AutoEqDto(
                            on = autoEq.isOn,
                            strengthPercent = autoEq.strengthPercent,
                            curve = autoEq.curve?.let { CurveDto.of(it, autoEq.reference) },
                        ),
                    bandDynamics = BandDynamicsDto(bandDynamics.isOn, bandDynamics.ranges.map(RangeDto::of)),
                    graphicEq = GraphicEqDto.of(graphicEq),
                    bassTuner = BassTunerDto(bassTuner.isOn, bassTuner.cutoffHz, bassTuner.gainDb),
                    limiter =
                        LimiterDto(
                            on = limiter.isOn,
                            thresholdDb = limiter.thresholdDb,
                            ratio = limiter.ratio,
                            attackMs = limiter.attackMs,
                            releaseMs = limiter.releaseMs,
                            postGainDb = limiter.postGainDb,
                        ),
                )
            }
    }
}

@Serializable
internal class HeadroomDto(
    val automatic: Boolean,
    val safetyMarginDb: Float,
    val manualGainDb: Float,
)

@Serializable
internal class BalanceDto(
    val leftDb: Float,
    val rightDb: Float,
)

@Serializable
internal class AutoEqDto(
    val on: Boolean,
    val strengthPercent: Int,
    val curve: CurveDto?,
)

/** As two arrays, which take a fraction of the memory that a list of points does while a file is not checked yet. */
@Serializable
internal class CurveDto(
    private val name: String?,
    private val source: String?,
    private val frequenciesHz: FloatArray,
    private val gainsDb: FloatArray,
) {
    fun toCurve(): EqCurve {
        require(frequenciesHz.size == gainsDb.size) {
            "${gainsDb.size} gains for ${frequenciesHz.size} frequencies"
        }
        return EqCurve(frequenciesHz.zip(gainsDb, ::EqPoint))
    }

    fun toReference(): CurveReference? {
        require(name != null || source == null) { "Curve has a source but no name" }
        return name?.let { CurveReference(it, source) }
    }

    companion object {
        fun of(
            curve: EqCurve,
            reference: CurveReference?,
        ) = CurveDto(
            name = reference?.name,
            source = reference?.source,
            frequenciesHz = FloatArray(curve.points.size) { curve.points[it].frequencyHz },
            gainsDb = FloatArray(curve.points.size) { curve.points[it].gainDb },
        )
    }
}

@Serializable
internal class BandDynamicsDto(
    val on: Boolean,
    val ranges: List<RangeDto>,
)

@Serializable
internal class RangeDto(
    private val number: Int,
    private val name: String?,
    private val on: Boolean,
    private val lowHz: Float,
    private val highHz: Float,
    private val thresholdDb: Float,
    private val ratio: Float,
    private val attackMs: Float,
    private val releaseMs: Float,
    private val kneeDb: Float,
    private val preGainDb: Float,
    private val postGainDb: Float,
) {
    fun toRange() =
        DynamicsRange(
            lowHz = lowHz,
            highHz = highHz,
            dynamics =
                RangeDynamics(
                    thresholdDb = thresholdDb,
                    ratio = ratio,
                    attackMs = attackMs,
                    releaseMs = releaseMs,
                    kneeDb = kneeDb,
                    preGainDb = preGainDb,
                    postGainDb = postGainDb,
                ),
            number = number,
            name = name,
            isOn = on,
        )

    companion object {
        fun of(range: DynamicsRange) =
            with(range.dynamics) {
                RangeDto(
                    number = range.number,
                    name = range.name,
                    on = range.isOn,
                    lowHz = range.lowHz,
                    highHz = range.highHz,
                    thresholdDb = thresholdDb,
                    ratio = ratio,
                    attackMs = attackMs,
                    releaseMs = releaseMs,
                    kneeDb = kneeDb,
                    preGainDb = preGainDb,
                    postGainDb = postGainDb,
                )
            }
    }
}

@Serializable
internal class GraphicEqDto(
    private val on: Boolean,
    private val gainsDb: List<Float>,
    /** Null for Custom. */
    private val preset: PresetDto?,
    private val customDb: List<Float>?,
) {
    fun toSettings() = GraphicEqSettings(on, gainsDb, preset?.preset, customDb)

    companion object {
        fun of(settings: GraphicEqSettings) =
            with(settings) {
                GraphicEqDto(isOn, gainsDb, preset?.let(PresetDto::of), customDb)
            }
    }
}

/** What the Shared EQ is set to, for all profiles. */
@Serializable
internal class SharedEqDto(
    private val gainsDb: List<Float>,
    /** Null for Custom. */
    private val preset: PresetDto?,
    private val customDb: List<Float>?,
) {
    fun toValues() = GraphicEqSettings(gainsDb = gainsDb, preset = preset?.preset, customDb = customDb)

    companion object {
        fun of(values: GraphicEqSettings) = with(values) { SharedEqDto(gainsDb, preset?.let(PresetDto::of), customDb) }
    }
}

/** Another preset here is a value that older versions of the app do not know, so it needs the next version of the format. */
@Serializable
internal enum class PresetDto(
    val preset: GraphicEqPreset,
) {
    @SerialName("flat")
    FLAT(GraphicEqPreset.FLAT),

    @SerialName("bassBoost")
    BASS_BOOST(GraphicEqPreset.BASS_BOOST),

    @SerialName("trebleBoost")
    TREBLE_BOOST(GraphicEqPreset.TREBLE_BOOST),

    @SerialName("vocalBoost")
    VOCAL_BOOST(GraphicEqPreset.VOCAL_BOOST),

    @SerialName("clear")
    CLEAR(GraphicEqPreset.CLEAR),

    ;

    companion object {
        fun of(preset: GraphicEqPreset) = entries.first { it.preset == preset }
    }
}

@Serializable
internal class BassTunerDto(
    val on: Boolean,
    val cutoffHz: Float,
    val gainDb: Float,
)

@Serializable
internal class LimiterDto(
    val on: Boolean,
    val thresholdDb: Float,
    val ratio: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val postGainDb: Float,
)
