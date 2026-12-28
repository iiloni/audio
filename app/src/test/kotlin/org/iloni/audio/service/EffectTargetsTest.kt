package org.iloni.audio.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.iloni.audio.data.AudioSession
import org.iloni.audio.visualizer.SpectrumTargets
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EffectTargetsTest {
    private val sessions = listOf(AudioSession(41, "com.example.player"), AudioSession(97))

    @Test
    fun `it is the players' sessions or the global mix, and never both`() =
        runTest(UnconfinedTestDispatcher()) {
            val open = MutableStateFlow(sessions)
            val legacyMode = MutableStateFlow(false)
            val seen = mutableListOf<EffectTargets>()
            backgroundScope.launch { effectTargets(open, legacyMode).toList(seen) }

            assertEquals(setOf(41, 97), seen.last().sessionIds)
            legacyMode.value = true
            assertEquals(setOf(0), seen.last().sessionIds)
            // What players announce meanwhile counts once Legacy Mode is off again.
            open.value = sessions.drop(1)
            assertEquals(setOf(0), seen.last().sessionIds)
            legacyMode.value = false
            assertEquals(setOf(97), seen.last().sessionIds)

            assertEquals(emptyList<EffectTargets>(), seen.filter { 0 in it.sessionIds && it.sessionIds.size > 1 })
        }

    @Test
    fun `nothing is chosen before the mode is known`() =
        runTest(UnconfinedTestDispatcher()) {
            val legacyMode = MutableSharedFlow<Boolean>()
            val seen = mutableListOf<EffectTargets>()
            backgroundScope.launch { effectTargets(MutableStateFlow(sessions), legacyMode).toList(seen) }

            assertEquals(emptyList<EffectTargets>(), seen)
            legacyMode.emit(true)
            assertEquals(listOf<EffectTargets>(EffectTargets.GlobalMix), seen)
        }

    @Test
    fun `the spectrum takes the latest players first, and knows when the effect is on the mix`() {
        assertEquals(SpectrumTargets(players = listOf(97, 41)), EffectTargets.Players(sessions).toSpectrumTargets())
        assertEquals(SpectrumTargets(isEffectOnMix = true), EffectTargets.GlobalMix.toSpectrumTargets())
    }

    private fun detected(
        id: Int,
        player: String? = SPOTIFY,
    ) = DetectedSession(AudioSession(id, player), active = true, AudioOutput(21, 48_000, emptySet()))

    @Test
    fun `a session both announced and found is there once, under the audio server's name`() {
        assertEquals(
            listOf(AudioSession(97), AudioSession(41, SPOTIFY), AudioSession(5, SPOTIFY)),
            allSessions(sessions, listOf(detected(41), detected(5))),
        )
        assertEquals(
            listOf(AudioSession(97), AudioSession(41, "com.example.player")),
            allSessions(sessions, listOf(detected(41, null))),
        )
    }

    @Test
    fun `either kind alone is all there is`() {
        assertEquals(sessions, allSessions(sessions, emptyList()))
        assertEquals(listOf(AudioSession(5, SPOTIFY)), allSessions(emptyList(), listOf(detected(5))))
    }

    @Test
    fun `made-up announcements push out nothing that was found`() {
        val announced = (1..AnnouncedSessions.MAX_SESSIONS).map { AudioSession(it) }

        val all = allSessions(announced, listOf(detected(101), detected(102)))

        assertEquals((3..AnnouncedSessions.MAX_SESSIONS) + listOf(101, 102), all.map { it.id })
    }
}
