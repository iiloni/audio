package org.iloni.swell.dsp

import kotlin.math.abs

/** The two ways in which Android runs a maker's effects. They take the same calls and differ in what they do with odd values. */
enum class EffectSystem {
    /** The newer one, which holds every value to a declared range. */
    AIDL,

    /** The older one, over HIDL, which keeps what it is told. */
    LEGACY,
}

/** What was found out about the effects of this device. Null is what it did not tell. */
data class DeviceEffects(
    val limits: EffectLimits? = null,
    val system: EffectSystem? = null,
)

/**
 * Which system runs the effects, or null if this does not tell it. Android has no call for that, and both use the same
 * identifiers. But AIDL declares a lowest gain of -200 dB, and turns a lower one into that, while the older system keeps it. Seen on a
 * Galaxy Z Fold 7 (Android 17, AIDL) and a Galaxy Tab S8+ (Android 16, legacy), see docs/hardware-probes.md.
 *
 * It is tried on a silent session of its own and never enabled.
 */
internal fun findEffectSystem(effects: SessionEffects): EffectSystem? =
    try {
        val spec = trialSpec(EffectLimits(preEqBands = 1, mbcBands = 0, postEqBands = 0))
        val effect = effects.create(effects.newSilentSession(), spec)
        try {
            val asked = EffectParameter.PreEqBand(0, spec.preEq.single().copy(gainDb = BELOW_AIDL_RANGE_DB))
            effect.write(asked)
            when ((effect.read(asked) as? EffectParameter.PreEqBand)?.band?.gainDb) {
                in around(AIDL_LOWEST_DB) -> EffectSystem.AIDL
                in around(BELOW_AIDL_RANGE_DB) -> EffectSystem.LEGACY
                else -> null
            }
        } finally {
            effect.release()
        }
    } catch (_: EffectException) {
        null
    }

private const val AIDL_LOWEST_DB = -200f
private const val BELOW_AIDL_RANGE_DB = -250f

private fun around(db: Float) = GainAround(db)

private class GainAround(
    private val db: Float,
) {
    operator fun contains(other: Float?) = other != null && abs(other - db) < 1f
}
