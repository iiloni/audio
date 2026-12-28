package org.iloni.audio.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.iloni.audio.data.AudioSession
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
}
