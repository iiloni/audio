package org.iloni.swell.dsp

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EffectControllerTest {
    private val effects = FakeEffects()
    private val controller = EffectController(effects)
    private val settings = ProcessingSettings(bandDynamics = dynamicsOf(range(60, 150)))
    private val louderBass = settings.copy(bassTuner = BassTunerSettings(gainDb = 6f))

    private val state get() = controller.state.value

    private fun sessionState(id: Int) = state.sessions.getValue(id)

    private fun attach(id: Int) = controller.setSessions(state.sessions.keys + id)

    private fun detach(id: Int) = controller.setSessions(state.sessions.keys - id)

    /** Forgets what happened so far, so that a test sees only its own step. */
    private fun startLog() = effects.log.clear()

    /** Whatever a test does, every session has at most one effect, and none outlives its session. */
    @After
    fun `nothing leaks`() {
        controller.setSessions(emptySet())
        assertEquals(emptyList<Any>(), effects.alive)
        assertTrue(effects.created.all { it.isReleased })
    }

    @Test
    fun `nothing is processed until there are settings`() {
        attach(7)

        assertEquals(emptyList<String>(), effects.log)
        assertEquals(SessionState.Bypassed, sessionState(7))
        assertNull(state.plan)
    }

    @Test
    fun `a session gets an effect with all values, which is then enabled`() {
        controller.apply(settings)
        attach(7)

        assertEquals(listOf("create 7", "enable 7"), effects.log)
        assertEquals(state.plan!!.spec.parameters, effects.alive.single().parameters)
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `settings reach every session, whichever came first`() {
        attach(7)
        controller.apply(settings)
        attach(8)

        assertEquals(listOf(7, 8), effects.alive.map { it.sessionId })
    }

    @Test
    fun `attaching again does nothing`() {
        controller.apply(settings)
        attach(7)
        startLog()
        repeat(3) { attach(7) }

        assertEquals(emptyList<String>(), effects.log)
        assertEquals(emptyList<EffectParameter>(), effects.alive.single().writes)
    }

    @Test
    fun `detaching releases the effect once, and is harmless for others`() {
        controller.apply(settings)
        attach(7)
        attach(8)
        startLog()
        repeat(2) { detach(7) }
        detach(99)

        assertEquals(listOf("release 7"), effects.log)
        assertEquals(setOf(8), state.sessions.keys)
    }

    @Test
    fun `sessions that go are released before others come`() {
        controller.apply(settings)
        controller.setSessions(setOf(7, 8, 9))
        startLog()
        controller.setSessions(setOf(0, 8))

        assertEquals(listOf("release 7", "release 9", "create 0", "enable 0"), effects.log)
        assertEquals(setOf(8, 0), state.sessions.keys)
    }

    @Test
    fun `a session that closes and opens again gets a new effect`() {
        controller.apply(settings)
        repeat(3) {
            attach(7)
            detach(7)
        }

        assertEquals(List(3) { listOf("create 7", "enable 7", "release 7") }.flatten(), effects.log)
    }

    @Test
    fun `changed values go to the running effect, and only those`() {
        controller.apply(settings)
        attach(7)
        val before = state.plan!!.spec
        startLog()
        controller.apply(louderBass)

        assertEquals(emptyList<String>(), effects.log)
        assertEquals(before.changesTo(state.plan!!.spec), effects.alive.single().writes)
        assertEquals(SessionState.Processing(), sessionState(7))
        assertEquals(
            state.plan!!
                .spec.parameters
                .toSet(),
            effects.alive
                .single()
                .parameters
                .toSet(),
        )
    }

    @Test
    fun `the same settings again write nothing`() {
        controller.apply(settings)
        attach(7)
        controller.apply(settings.copy())

        assertEquals(emptyList<EffectParameter>(), effects.alive.single().writes)
    }

    @Test
    fun `another number of ranges makes a new effect, after the old one is released`() {
        controller.apply(settings)
        attach(7)
        startLog()
        controller.apply(settings.copy(bandDynamics = dynamicsOf(range(60, 150), range(400, 900))))

        assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
    }

    @Test
    fun `bypass releases every effect and keeps the sessions`() {
        controller.apply(settings)
        attach(7)
        attach(8)
        startLog()
        controller.apply(null)

        assertEquals(listOf("release 7", "release 8"), effects.log)
        assertEquals(mapOf(7 to SessionState.Bypassed, 8 to SessionState.Bypassed), state.sessions)

        controller.apply(settings)
        assertEquals(listOf(7, 8), effects.alive.map { it.sessionId })
    }

    @Test
    fun `an output change makes every effect new, even if the rate stays the same or unknown`() {
        controller.apply(settings)
        attach(7)
        for (rate in listOf(null, null, 48_000, 48_000)) {
            startLog()
            controller.outputChanged(rate)
            assertEquals("$rate", listOf("release 7", "create 7", "enable 7"), effects.log)
        }
    }

    @Test
    fun `the rate is a guess until it is measured`() {
        controller.apply(settings)
        effects.reported = 44_100
        attach(7)
        assertEquals(OutputRate(44_100, isCertain = false), state.rate)

        controller.outputChanged(48_000)
        assertEquals(OutputRate(48_000, isCertain = true), state.rate)
        assertEquals(
            24_000f,
            state.plan!!
                .spec.preEq
                .last()
                .cutoffHz,
        )

        controller.outputChanged()
        assertEquals("a new output is uncertain again", OutputRate(44_100, isCertain = false), state.rate)
    }

    @Test
    fun `a report that is missing or makes no sense is not used`() {
        controller.apply(settings)
        for (report in listOf(null, 0, -1, 48_000_000)) {
            effects.reported = report
            controller.outputChanged()
            assertEquals("$report", OutputRate.ASSUMED, state.rate)
        }
    }

    @Test
    fun `a measured rate that is impossible is no measurement`() {
        controller.apply(settings)
        controller.confirmRate(48_000)
        // What the Visualizer says is in mHz.
        for (rate in listOf(0, 44_100_000)) {
            controller.confirmRate(rate)
            assertEquals("$rate", OutputRate(48_000, isCertain = true), state.rate)
        }
        controller.outputChanged(44_100_000)
        assertEquals(OutputRate(48_000, isCertain = false), state.rate)
    }

    @Test
    fun `confirming the guess only moves edges, another rate makes new effects`() {
        controller.apply(settings)
        attach(7)
        startLog()
        controller.confirmRate(48_000)

        assertEquals(emptyList<String>(), effects.log)
        assertEquals(
            24_000f,
            state.plan!!
                .spec.mbc
                .last()
                .cutoffHz,
        )
        assertEquals(
            state.plan!!
                .spec.parameters
                .toSet(),
            effects.alive
                .single()
                .parameters
                .toSet(),
        )

        controller.confirmRate(44_100)
        assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
    }

    @Test
    fun `a new report when a player comes back makes the other effects new too`() {
        controller.apply(settings)
        attach(7)
        startLog()
        effects.reported = 44_100
        attach(8)

        assertEquals(listOf("release 7", "create 7", "enable 7", "create 8", "enable 8"), effects.log)
    }

    @Test
    fun `an effect that another app has had is replaced with the next change, not corrected`() {
        controller.apply(settings)
        attach(7)
        val taken = effects.alive.single()
        taken.hasControl = false
        startLog()
        controller.apply(louderBass)

        assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
        assertEquals(emptyList<EffectParameter>(), taken.writes)
        assertEquals(state.plan!!.spec.parameters, effects.alive.single().parameters)
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `an effect that refuses a change is replaced by one that has it`() {
        controller.apply(settings)
        attach(7)
        effects.alive.single().refusesWrites = true
        startLog()
        controller.apply(louderBass)

        assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
        assertEquals(state.plan!!.spec.parameters, effects.alive.single().parameters)
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `an input gain that was only there in between is not reported`() {
        controller.apply(settings.copy(balance = ChannelBalance(leftDb = -12f)))
        attach(7)
        controller.apply(settings.copy(balance = ChannelBalance(rightDb = -12f)))

        assertEquals(
            2,
            effects.alive
                .single()
                .writes.size,
        )
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `an effect that was lost is replaced when its session is attached again`() {
        controller.apply(settings)
        attach(7)
        effects.alive.single().hasControl = false
        startLog()
        attach(7)

        assertEquals(listOf("release 7", "create 7", "enable 7"), effects.log)
    }

    @Test
    fun `a session that refuses the effect fails alone and says why`() {
        effects.refused += 7
        controller.apply(settings)
        attach(7)
        attach(8)

        assertEquals(SessionState.Failed("refused"), sessionState(7))
        assertEquals(SessionState.Processing(), sessionState(8))
    }

    @Test
    fun `a session that failed is not tried for every small change, but when attached again`() {
        effects.refused += 7
        controller.apply(settings)
        attach(7)
        startLog()
        controller.apply(louderBass)
        controller.apply(settings)
        assertEquals(emptyList<String>(), effects.log)
        assertEquals(SessionState.Failed("refused"), sessionState(7))

        effects.refused.clear()
        attach(7)
        assertEquals(listOf("create 7", "enable 7"), effects.log)
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `an effect that cannot be enabled is released`() {
        effects.refusesEnable = true
        controller.apply(settings)
        attach(7)

        assertEquals(SessionState.Failed("not enabled"), sessionState(7))
        assertEquals(emptyList<Any>(), effects.alive)
    }

    @Test
    fun `values that the device changed are reported until they are met`() {
        effects.clamp = { if (it is EffectParameter.InputGain) EffectParameter.InputGain(-2f, -2f) else it }
        controller.apply(settings)
        attach(7)
        assertEquals(SessionState.Processing(), sessionState(7).withoutGain())
        assertEquals(1, (sessionState(7) as SessionState.Processing).adjustments.size)

        // A change elsewhere does not hide it.
        controller.apply(settings.copy(limiter = LimiterSettings(isOn = true)))
        val asked = EffectParameter.InputGain(-1f, -1f)
        val got = EffectParameter.InputGain(-2f, -2f)
        assertEquals(SessionState.Processing(listOf(Adjustment(asked, got))), sessionState(7))

        controller.apply(settings.copy(headroom = HeadroomSettings(safetyMarginDb = 2f)))
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `values that cannot be read back are reported, and the effect stays`() {
        controller.apply(settings)
        attach(7)
        effects.alive.single().isUnreadable = true
        startLog()
        controller.apply(settings.copy(limiter = LimiterSettings(isOn = true)))

        val limiter = EffectParameter.Limiter(state.plan!!.spec.limiter)
        assertEquals(SessionState.Processing(listOf(Adjustment(limiter, got = null))), sessionState(7))
        assertEquals(emptyList<String>(), effects.log)
    }

    @Test
    fun `every strength of a curve goes to the running effect`() {
        val autoEq = AutoEqSettings(curve = autoEqCurve { (it % 13) - 6f })
        controller.apply(settings.copy(autoEq = autoEq))
        attach(7)
        startLog()
        for (percent in listOf(99, 50, 0, 100)) {
            controller.apply(settings.copy(autoEq = autoEq.copy(strengthPercent = percent)))
            assertEquals(
                state.plan!!
                    .spec.parameters
                    .toSet(),
                effects.alive
                    .single()
                    .parameters
                    .toSet(),
            )
        }

        assertEquals("nothing is released or created", emptyList<String>(), effects.log)
    }

    @Test
    fun `limits are found once, before a player's session is touched`() {
        effects.limits = EffectLimits(preEqBands = 32, mbcBands = 2, postEqBands = 40)
        controller.apply(settings.copy(autoEq = AutoEqSettings(curve = autoEqCurve())))
        assertNull("not before they are needed", state.limits)
        assertEquals(emptyList<Int>(), effects.silentSessions)

        attach(7)
        val tries = effects.silentSessions.size
        attach(8)
        controller.outputChanged()

        assertEquals(effects.limits, state.limits)
        assertEquals(tries, effects.silentSessions.size)
        assertEquals(SessionState.Processing(), sessionState(7))
        assertEquals(AutoEqPlan(bands = 32, isCapped = true), state.plan!!.autoEq)
        assertEquals("a range in the middle needs three bands", 1, state.plan!!.omittedRanges)
        assertEquals(
            0,
            state.plan!!
                .spec.mbc.size,
        )
    }

    @Test
    fun `without an answer about limits, the measured ones are tried`() {
        effects.refusesSilentSessions = true
        controller.apply(settings)
        attach(7)

        assertNull(state.limits)
        assertEquals(SessionState.Processing(), sessionState(7))
        assertEquals(
            PRE_EQ_BANDS,
            state.plan!!
                .spec.preEq.size,
        )
    }

    private val held = SessionState.HeldByOther("no control")

    @Test
    fun `a session that another app holds is left alone and says so, and the others go on`() {
        effects.held += 7
        controller.apply(settings)
        controller.setSessions(setOf(7, 8))
        startLog()
        repeat(5) { controller.lookAgain() }

        assertEquals(mapOf(7 to held, 8 to SessionState.Processing()), state.sessions)
        assertEquals("Only looked", emptyList<String>(), effects.log)
    }

    @Test
    fun `it goes on once the other app has let go, and not in the moment that one replaces its effect`() {
        effects.held += 7
        controller.apply(settings)
        attach(7)
        startLog()

        effects.held -= 7
        controller.lookAgain()
        effects.held += 7
        controller.lookAgain()
        effects.held -= 7
        controller.lookAgain()
        assertEquals(held, sessionState(7))
        assertEquals(emptyList<String>(), effects.log)

        controller.lookAgain()
        assertEquals(SessionState.Processing(), sessionState(7))
        assertEquals(listOf("create 7", "enable 7"), effects.log)
    }

    @Test
    fun `it does not go on by itself where nobody can tell whether the session is free`() {
        effects.held += 7
        controller.apply(settings)
        attach(7)
        effects.held.clear()

        effects.failsToLook = true
        repeat(3) { controller.lookAgain() }

        assertEquals(held, sessionState(7))
    }

    @Test
    fun `where nobody can look, it says so and tries again with the next call`() {
        effects.canLook = false
        effects.held += 7
        controller.apply(settings)
        attach(7)
        effects.held.clear()
        repeat(3) { controller.lookAgain() }
        assertEquals(held.copy(goesOnByItself = false), sessionState(7))

        attach(7)
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `nothing but the looks tries a held session again, and a new series of them starts over`() {
        effects.held += 7
        controller.apply(settings)
        attach(7)
        startLog()

        effects.held.clear()
        controller.lookAgain(isFirst = true)
        attach(7)
        controller.apply(settings.copy(graphicEq = GraphicEqSettings(isOn = false)))
        controller.outputChanged(44_100)
        controller.lookAgain(isFirst = true)
        assertEquals(held, sessionState(7))
        assertEquals(emptyList<String>(), effects.log)

        controller.lookAgain()
        assertEquals(SessionState.Processing(), sessionState(7))
    }

    @Test
    fun `a player gets its volume back when another app came in between the look and the setup, or during a look`() {
        effects.raced += 7
        controller.apply(settings)
        attach(7)
        assertEquals(held, sessionState(7))
        startLog()
        assertTrue(controller.needsRestore)
        controller.restoreVolumes(isLast = true)
        assertFalse(controller.needsRestore)

        effects.isReplacedDuringLook = true
        controller.lookAgain()
        assertTrue(controller.needsRestore)
        controller.restoreVolumes(isLast = true)
        assertEquals(listOf("restore 7", "restore 7"), effects.log)
    }

    @Test
    fun `a session that is dropped right after a takeover still gets its volume back, and is then forgotten`() {
        controller.apply(settings)
        attach(7)
        effects.alive.single().takeOver()
        controller.setSessions(emptySet())
        startLog()

        assertTrue(controller.needsRestore)
        controller.restoreVolumes()
        controller.restoreVolumes(isLast = true)
        controller.restoreVolumes()
        assertFalse(controller.needsRestore)
        assertEquals(listOf("restore 7", "restore 7"), effects.log)
    }

    @Test
    fun `an effect that is taken over is given up, and its player gets its volume back until ours is there again`() {
        controller.apply(settings)
        attach(7)
        attach(8)
        controller.restoreVolumes()
        startLog()

        effects.alive.first { it.sessionId == 7 }.takeOver()
        controller.restoreVolumes()
        controller.giveUpLost()
        controller.restoreVolumes()
        assertEquals(held, sessionState(7))
        assertEquals(listOf("restore 7", "release 7", "create 7", "restore 7"), effects.log)

        effects.held.clear()
        repeat(2) { controller.lookAgain() }
        startLog()
        controller.restoreVolumes()
        assertEquals(SessionState.Processing(), sessionState(7))
        assertEquals("Nothing to bring back", emptyList<String>(), effects.log)
    }

    @Test
    fun `a loss that is noticed another way first still brings the volume back`() {
        controller.apply(settings)
        attach(7)
        effects.alive.single().takeOver()
        attach(7)
        startLog()
        controller.restoreVolumes()

        assertEquals(listOf("restore 7"), effects.log)
    }

    private fun SessionState.withoutGain() =
        (this as SessionState.Processing).copy(
            adjustments = adjustments.filterNot { it.asked is EffectParameter.InputGain },
        )

    private fun withRange(change: (DynamicsRange) -> DynamicsRange) =
        settings.copy(bandDynamics = settings.bandDynamics.copy(ranges = settings.bandDynamics.ranges.map(change)))

    @Test
    fun `a name does not touch the running effect, and a range is switched without a new one`() {
        controller.apply(settings)
        attach(7)
        startLog()
        controller.apply(withRange { it.copy(name = "Kick") })
        assertEquals(emptyList<EffectParameter>(), effects.alive.single().writes)

        controller.apply(withRange { it.copy(isOn = false) })
        assertEquals(
            1,
            effects.alive
                .single()
                .writes.size,
        )
        assertEquals(emptyList<String>(), effects.log)
    }
}
