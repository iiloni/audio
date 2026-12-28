package org.iloni.audio.service

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import org.iloni.audio.data.AudioSession
import org.iloni.audio.visualizer.SpectrumTargets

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

/** What a spectrum can be taken of. The latest sessions are the likeliest to play. */
fun EffectTargets.toSpectrumTargets(): SpectrumTargets =
    when (this) {
        is EffectTargets.Players -> SpectrumTargets(players = sessions.map { it.id }.reversed())
        EffectTargets.GlobalMix -> SpectrumTargets(isEffectOnMix = true)
    }

/** Has no value until [legacyMode] has one, so that a start in Legacy Mode does not touch players' sessions first. */
fun effectTargets(
    playerSessions: Flow<List<AudioSession>>,
    legacyMode: Flow<Boolean>,
): Flow<EffectTargets> =
    combine(playerSessions, legacyMode) { sessions, legacy ->
        if (legacy) EffectTargets.GlobalMix else EffectTargets.Players(sessions)
    }

/**
 * Every session once, those that were found in use last, and no more than [AnnouncedSessions.MAX_SESSIONS] in all.
 *
 * The audio server's word counts for more than an announcement, which any app can make: its name for the app wins, and if
 * there are too many, the oldest announcements go first.
 */
fun allSessions(
    announced: List<AudioSession>,
    detected: List<DetectedSession>,
): List<AudioSession> {
    val names = announced.associate { it.id to it.packageName }
    val found = detected.map { (session) -> session.copy(packageName = session.packageName ?: names[session.id]) }
    val foundIds = found.mapTo(HashSet()) { it.id }
    return (announced.filterNot { it.id in foundIds } + found).takeLast(AnnouncedSessions.MAX_SESSIONS)
}

private const val GLOBAL_MIX_SESSION = 0
