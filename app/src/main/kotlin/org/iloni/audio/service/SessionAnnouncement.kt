package org.iloni.audio.service

import android.content.Intent
import android.media.audiofx.AudioEffect
import org.iloni.audio.data.AudioSession

/** What a player says about one of its sessions. */
sealed interface SessionAnnouncement {
    data class Opened(
        val session: AudioSession,
    ) : SessionAnnouncement

    /** Has no package: session numbers are unique, and a sender can claim to be any package anyway. */
    data class Closed(
        val sessionId: Int,
    ) : SessionAnnouncement
}

/**
 * The announcement in a broadcast, or null if there is none to be had. Any app can send one with any content.
 *
 * Session 0 is refused like every other impossible number: it is the global mix, which only Legacy Mode may select.
 */
fun Intent.toSessionAnnouncement(): SessionAnnouncement? =
    try {
        val id = getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
        when {
            id <= 0 -> {
                null
            }

            action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                SessionAnnouncement.Opened(
                    AudioSession(id, getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)?.takeIf(::canBePackageName)),
                )
            }

            action == AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                SessionAnnouncement.Closed(id)
            }

            else -> {
                null
            }
        }
    } catch (_: RuntimeException) {
        // Extras are unpacked when first read. Malformed ones throw then, and would end the process and its effects.
        null
    }

internal fun canBePackageName(name: String) = name.length <= MAX_PACKAGE_NAME && PACKAGE_NAME.matches(name)

private const val MAX_PACKAGE_NAME = 255
private val PACKAGE_NAME = Regex("""[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+""")
