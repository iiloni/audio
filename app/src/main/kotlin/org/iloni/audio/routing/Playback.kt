package org.iloni.audio.routing

import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration.Companion.seconds

/** What the effects have to know about the sound that players make. */
data class Playback(
    val output: MediaOutput?,
    /** How many players of media make sound now, of any app. */
    val activePlayers: Int,
    /**
     * Rises when an effect may be set up for another output than its sound has, and has to be created again:
     * - Media has moved to another output. It rises once the move is over, so a little after [output] changes.
     * - A player has started for the first time. An effect that was on its session before it had a track is set up for no
     *   real output (docs/dsp-reference.md). Which session the player has is not known.
     */
    val revision: Int,
)

/** Follows the devices and players of this device. It needs no permission. */
fun AudioManager.playback(): Flow<Playback> {
    val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    return playback(
        changes = changes(),
        output = { getAudioDevicesForAttributes(media).toMediaOutput() },
        // For an app without privileges the system lists only those that are playing, without saying whose they are.
        // Two such entries are equal if they are the same player (AOSP: AudioPlaybackConfiguration.java).
        players = { activePlaybackConfigurations.filterTo(HashSet()) { it.audioAttributes.usage in MEDIA_USAGES } },
    ).flowOn(Dispatchers.Default)
}

/** @param changes says that [output] or [players] may have changed, at least once at the start. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun playback(
    changes: Flow<Unit>,
    output: () -> MediaOutput?,
    players: () -> Set<Any>,
): Flow<Playback> =
    flow {
        val known = HashSet<Any>()
        var settled: MediaOutput? = null
        var last: Playback? = null
        changes
            .transformLatest {
                emit(false)
                // A device is announced before media has moved to it, and nothing announces the move itself.
                for (wait in CHECK_AGAIN_AFTER) {
                    delay(wait)
                    emit(true)
                }
            }.collect { isSettled ->
                val now = output()
                val playing = players()
                val hasNewPlayer = known.addAll(playing)
                val before = last
                val revision =
                    when {
                        before == null -> 0
                        hasNewPlayer || (isSettled && now != settled) -> before.revision + 1
                        else -> before.revision
                    }
                if (before == null || isSettled) settled = now
                val next = Playback(now, playing.size, revision)
                last = next
                emit(next)
            }
    }.distinctUntilChanged()

private fun AudioManager.changes(): Flow<Unit> =
    callbackFlow {
        val devices =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) {
                    trySend(Unit)
                }

                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) {
                    trySend(Unit)
                }
            }
        // Called when a player starts or stops, and also when one moves to another device.
        val players =
            object : AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                    trySend(Unit)
                }
            }
        val handler = Handler(Looper.getMainLooper())
        registerAudioDeviceCallback(devices, handler)
        registerAudioPlaybackCallback(players, handler)
        send(Unit)
        awaitClose {
            unregisterAudioDeviceCallback(devices)
            unregisterAudioPlaybackCallback(players)
        }
    }.conflate()

/** Those that play on the output of media. A player that does not say what it is for counts as media. */
private val MEDIA_USAGES = setOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)

private val CHECK_AGAIN_AFTER = listOf(1.seconds, 2.seconds)
