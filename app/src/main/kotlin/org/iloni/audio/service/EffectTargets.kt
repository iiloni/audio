package org.iloni.audio.service

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.iloni.audio.data.AudioSession

/**
 * Which sessions should have an effect now: players' own, or the global mix. Never both, as a player's sound would then
 * be processed twice.
 */
sealed interface EffectTargets {
    val sessionIds: Set<Int>

    data class Players(
        val sessions: List<AudioSession>,
    ) : EffectTargets {
        override val sessionIds = sessions.mapTo(LinkedHashSet()) { it.id }
    }

    /** Legacy Mode: session 0, whatever players announce. */
    data object GlobalMix : EffectTargets {
        override val sessionIds = setOf(GLOBAL_MIX_SESSION)
    }

    companion object {
        val NONE: EffectTargets = Players(emptyList())
    }
}

/** Has no value until [legacyMode] has one, so that a start in Legacy Mode does not touch players' sessions first. */
fun effectTargets(
    playerSessions: Flow<List<AudioSession>>,
    legacyMode: Flow<Boolean>,
): Flow<EffectTargets> =
    combine(playerSessions, legacyMode) { sessions, legacy ->
        if (legacy) EffectTargets.GlobalMix else EffectTargets.Players(sessions)
    }

private const val GLOBAL_MIX_SESSION = 0
