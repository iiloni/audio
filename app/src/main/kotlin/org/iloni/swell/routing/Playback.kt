package org.iloni.swell.routing

import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformLatest
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What the effects have to know about the sound that players make. */
data class Playback(
    val output: MediaOutput?,
    /** How many players of media make sound now, of any app. */
    val activePlayers: Int,
    /** How often media has moved to another output. It rises once the move is over, so a little after [output] changes. */
    val outputChanges: Int,
    /** How many players have started for the first time since this is followed. Which session one has is not known. */
    val newPlayers: Int,
)

/**
 * Follows the devices and players of this device. It needs no permission, and without one for Bluetooth there are no addresses.
 *
 * @param alsoAfter anything else that can change what Android tells, such as that permission.
 */
fun AudioManager.playback(alsoAfter: Flow<*> = emptyFlow<Unit>()): Flow<Playback> {
    val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    return playback(
        changes = merge(changes(), alsoAfter.map {}),
        output = { mediaOutput(media) },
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
    time: TimeSource = TimeSource.Monotonic,
): Flow<Playback> =
    flow {
        val known = LinkedHashSet<Any>()
        var settled: MediaOutput? = null
        var since = time.markNow()
        var last: Playback? = null
        changes
            .transformLatest {
                emit(Unit)
                // A device is announced before media has moved to it, and nothing announces the move itself.
                for (wait in CHECK_AGAIN_AFTER) {
                    delay(wait)
                    emit(Unit)
                }
            }.collect {
                val now = output()
                val playing = players()
                val new = playing - known
                known.addAll(new)
                known.keepLatest(MAX_KNOWN_PLAYERS)
                val before = last
                val next =
                    if (before == null) {
                        settled = now
                        Playback(now, playing.size, outputChanges = 0, newPlayers = 0)
                    } else {
                        if (now != before.output) since = time.markNow()
                        // By the clock, and not by the checks above, which start over whenever a player starts or stops.
                        val hasMoved = now != settled && since.elapsedNow() >= SETTLED_AFTER
                        if (hasMoved) settled = now
                        Playback(
                            output = now,
                            activePlayers = playing.size,
                            outputChanges = before.outputChanges + if (hasMoved) 1 else 0,
                            newPlayers = before.newPlayers + new.size,
                        )
                    }
                last = next
                emit(next)
            }
    }.distinctUntilChanged()

/**
 * One that all who follow it share. It starts anew when nobody has: an old output must not count as the present one.
 *
 * A failure reaches everyone who follows it. In [scope] it would end the app.
 */
internal fun Flow<Playback>.sharedIn(scope: CoroutineScope): Flow<Playback> =
    map { Result.success(it) }
        .catch { emit(Result.failure(it)) }
        .shareIn(scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
        .map { it.getOrThrow() }

/** One that is forgotten only counts as new once more. */
private fun MutableSet<Any>.keepLatest(count: Int) {
    val oldest = iterator()
    while (size > count) {
        oldest.next()
        oldest.remove()
    }
}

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

private val SETTLED_AFTER = 1.seconds
private val CHECK_AGAIN_AFTER = listOf(SETTLED_AFTER, 2.seconds)
private const val MAX_KNOWN_PLAYERS = 1_000
