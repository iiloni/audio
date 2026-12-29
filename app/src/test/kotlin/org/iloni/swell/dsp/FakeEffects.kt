package org.iloni.swell.dsp

/**
 * A device that keeps what effects are told, refuses what it does not take, and writes down in [log] what is done to a
 * player's session.
 */
class FakeEffects : SessionEffects {
    val log = mutableListOf<String>()
    val created = mutableListOf<FakeEffect>()
    val silentSessions = mutableListOf<Int>()

    /** What the device takes. It refuses more in the constructor, or keeps fewer bands without a word. */
    var limits = EffectLimits(128, 128, 128)
    var dropsBandsSilently = false
    var mostBandsTogether = Int.MAX_VALUE

    /** Sessions on which nothing can be created. */
    val refused = mutableSetOf<Int>()

    /** Sessions with an effect of another app. */
    val held = mutableSetOf<Int>()
    override var canLook = true
    var failsToLook = false

    /** Sessions on which another app sets its effect up just after ours has looked. */
    val raced = mutableSetOf<Int>()

    /** Another app replaces its effect during the next look. */
    var isReplacedDuringLook = false
    var refusesSilentSessions = false
    var refusesEnable = false
    var reported: Int? = 48_000

    /** Changes a value on its way in, as an AIDL effect does with one out of range. */
    var clamp: (EffectParameter) -> EffectParameter = { it }

    /** Effects on players' sessions that nobody has released. */
    val alive get() = created.filter { !it.isReleased && it.sessionId !in silentSessions }

    val EffectSpec.bands get() = EffectLimits(preEq.size, mbc.size, postEq.size)

    override fun create(
        sessionId: Int,
        spec: EffectSpec,
        onControlLost: () -> Unit,
    ): SessionEffect {
        val isSilent = sessionId in silentSessions
        if (!isSilent) log += "create $sessionId"
        if (sessionId in refused || (isSilent && refusesSilentSessions)) throw EffectException("refused")
        if (raced.remove(sessionId)) {
            held += sessionId
            onControlLost()
        }
        if (sessionId in held) throw NoControlException("no control")
        check(alive.none { it.sessionId == sessionId }) { "Two effects on session $sessionId" }
        val bands = spec.bands
        val fits =
            bands.preEqBands <= limits.preEqBands &&
                bands.mbcBands <= limits.mbcBands &&
                bands.postEqBands <= limits.postEqBands &&
                bands.run { preEqBands + mbcBands + postEqBands } <= mostBandsTogether
        if (!fits && !dropsBandsSilently) throw EffectException("too many bands")
        return FakeEffect(sessionId, spec.parameters.filter(::isKept), onControlLost).also { created += it }
    }

    override fun isHeldByOther(
        sessionId: Int,
        onReplaced: () -> Unit,
    ): Boolean? {
        if (failsToLook) throw EffectException("cannot look")
        if (isReplacedDuringLook) onReplaced()
        isReplacedDuringLook = false
        return (sessionId in held).takeIf { canLook }
    }

    override fun restoreVolume(sessionIds: Set<Int>) {
        log += "restore ${sessionIds.joinToString()}"
    }

    override fun newSilentSession(): Int = (1_000 + silentSessions.size).also { silentSessions += it }

    override fun reportedRateHz(): Int? = reported

    private fun isKept(parameter: EffectParameter) =
        when (parameter) {
            is EffectParameter.PreEqBand -> parameter.index < limits.preEqBands
            is EffectParameter.MbcBand -> parameter.index < limits.mbcBands
            is EffectParameter.PostEqBand -> parameter.index < limits.postEqBands
            else -> true
        }

    inner class FakeEffect(
        val sessionId: Int,
        parameters: List<EffectParameter>,
        private val onControlLost: () -> Unit,
    ) : SessionEffect {
        private val kept = parameters.associate { it.place to clamp(it) }.toMutableMap()
        val writes = mutableListOf<EffectParameter>()
        val parameters get() = kept.values.toList()
        var isEnabled = false
        var isReleased = false
        var isUnreadable = false

        /** Set to false for an effect that another app has had, even if it takes values again. */
        override var hasControl = true
        var refusesWrites = false

        /** Another app creates one on the same session, which has a higher priority. */
        fun takeOver() {
            held += sessionId
            hasControl = false
            onControlLost()
        }

        override fun enable() {
            if (refusesEnable) throw EffectException("not enabled")
            isEnabled = true
            log += "enable $sessionId"
        }

        override fun write(parameter: EffectParameter) {
            check(!isReleased) { "Written after release" }
            if (refusesWrites) throw EffectException("dead")
            writes += parameter
            kept[parameter.place] = clamp(parameter)
        }

        override fun read(parameter: EffectParameter): EffectParameter {
            check(!isReleased) { "Read after release" }
            if (isUnreadable) throw EffectException("unreadable")
            return kept[parameter.place] ?: throw EffectException("no such band")
        }

        override fun release() {
            check(!isReleased) { "Released twice" }
            isReleased = true
            if (sessionId !in silentSessions) log += "release $sessionId"
        }
    }

    private val EffectParameter.place: Pair<Any, Int>
        get() =
            when (this) {
                is EffectParameter.PreEqBand -> this::class to index
                is EffectParameter.MbcBand -> this::class to index
                is EffectParameter.PostEqBand -> this::class to index
                else -> this::class to 0
            }
}
