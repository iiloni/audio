package org.iloni.audio.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.iloni.audio.dsp.AutoEqSettings
import org.iloni.audio.dsp.BandDynamicsSettings
import org.iloni.audio.dsp.BassTunerSettings
import org.iloni.audio.dsp.ChannelBalance
import org.iloni.audio.dsp.CurveReference
import org.iloni.audio.dsp.DynamicsRange
import org.iloni.audio.dsp.EqCurve
import org.iloni.audio.dsp.EqPoint
import org.iloni.audio.dsp.GraphicEqSettings
import org.iloni.audio.dsp.HeadroomSettings
import org.iloni.audio.dsp.LimiterSettings
import org.iloni.audio.dsp.ProcessingSettings
import org.iloni.audio.dsp.RangeDynamics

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
    /** A whole backup, whose profiles have their new settings already. */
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
            step.backup(JsonObject(old + ("profiles" to JsonArray(profiles))))
        }

    private fun JsonObject.required(key: String) = requireNotNull(get(key)) { "Missing \"$key\"" }

    private fun upgradesFrom(version: Int) = upgrades.drop(version - 1)

    companion object {
        /** Android cannot read a row of 2 MB back. The longest `GraphicEQ:` file that can be imported makes half of this. */
        const val MAX_SETTINGS_BYTES = 1_000_000

        private val UPGRADES =
            listOf(
                // 2: automatic switching. Only backups have it.
                newAppSetting("autoSwitch", JsonPrimitive(true)),
                // 3: the scaling of the spectrum. Only backups have it.
                newAppSetting("spectrumNormalized", JsonPrimitive(false)),
            )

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
    /** Throws an [IllegalArgumentException] for values beyond the limits in `dsp`. */
    fun toSettings() =
        ProcessingSettings(
            headroom = HeadroomSettings(headroom.automatic, headroom.safetyMarginDb, headroom.manualGainDb),
            balance = ChannelBalance(balance.leftDb, balance.rightDb),
            autoEq = AutoEqSettings(autoEq.on, autoEq.curve?.toCurve(), autoEq.curve?.toReference()),
            bandDynamics = BandDynamicsSettings(bandDynamics.on, bandDynamics.ranges.map(RangeDto::toRange)),
            graphicEq = GraphicEqSettings(graphicEq.on, graphicEq.gainsDb),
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
                    autoEq = AutoEqDto(autoEq.isOn, autoEq.curve?.let { CurveDto.of(it, autoEq.reference) }),
                    bandDynamics = BandDynamicsDto(bandDynamics.isOn, bandDynamics.ranges.map(RangeDto::of)),
                    graphicEq = GraphicEqDto(graphicEq.isOn, graphicEq.gainsDb),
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
        )

    companion object {
        fun of(range: DynamicsRange) =
            with(range.dynamics) {
                RangeDto(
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
    val on: Boolean,
    val gainsDb: List<Float>,
)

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
