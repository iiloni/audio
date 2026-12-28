package org.iloni.audio.service

import org.iloni.audio.data.AudioSession
import org.iloni.audio.service.Dumps.CLIENTS
import org.iloni.audio.service.Dumps.outputThread
import org.iloni.audio.service.Dumps.spotify
import org.iloni.audio.service.Dumps.track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class AudioFlingerDumpTest {
    private val speaker = AudioOutput(21, 48_000, setOf("AUDIO_DEVICE_OUT_SPEAKER"))

    private fun ids(dump: String) = parseAudioFlingerDump(dump)?.map { it.session.id }

    @Test
    fun `the phone's dump has the player with its output, and none of the system's sounds`() {
        assertEquals(
            listOf(DetectedSession(AudioSession(1201, SPOTIFY), active = true, speaker)),
            parseAudioFlingerDump(Dumps.PHONE_SPEAKER),
        )
    }

    @Test
    fun `over Bluetooth it is on that output, at its rate`() {
        assertEquals(
            listOf(
                DetectedSession(
                    AudioSession(1209, SPOTIFY),
                    active = true,
                    AudioOutput(701, 44_100, setOf("AUDIO_DEVICE_OUT_BLUETOOTH_A2DP")),
                ),
            ),
            parseAudioFlingerDump(Dumps.PHONE_BLUETOOTH),
        )
    }

    @Test
    fun `the tablet's dump is read too, playing and idle`() {
        assertEquals(
            listOf(DetectedSession(AudioSession(1217, SPOTIFY), active = true, speaker)),
            parseAudioFlingerDump(Dumps.TABLET_SPEAKER),
        )
        assertEquals(emptyList<DetectedSession>(), parseAudioFlingerDump(Dumps.TABLET_IDLE))
    }

    @Test
    fun `Android 14 names only the process`() {
        assertEquals(
            listOf(DetectedSession(AudioSession(1201, SPOTIFY), active = true, speaker)),
            parseAudioFlingerDump(Dumps.ANDROID_14),
        )
        // Whose process it is comes from the clients. Without them it could be the system's.
        assertEquals(emptyList<Int>(), ids(Dumps.ANDROID_14.substringAfter("Global session refs:")))
    }

    @Test
    fun `only media playback of apps counts`() {
        val dump =
            CLIENTS +
                outputThread(
                    track(session = 1, uid = 10_202),
                    // Voice call, alarm, notification, ringtone, touch sounds, assistant, game.
                    *listOf("2", "4", "5", "6", "d", "10", "e")
                        .mapIndexed { i, usage -> track(10 + i, 10_202, usage = usage) }
                        .toTypedArray(),
                    // No usage given: media if on the music stream.
                    track(session = 2, uid = 10_202, streamType = 3, usage = "0"),
                    track(session = 30, uid = 10_202, streamType = 5, usage = "0"),
                    // The system, an isolated process, and an app in a second user's profile.
                    track(session = 31, uid = 1000),
                    track(session = 32, uid = 99_003),
                    track(session = 3, uid = 1_510_202),
                    // The global mix is no app's session.
                    track(session = 0, uid = 10_202),
                )

        assertEquals(listOf(1, 2, 3), ids(dump))
    }

    @Test
    fun `a session with several tracks is there once, by the one that sounds`() {
        val dump =
            CLIENTS +
                outputThread(spotify(active = true)) +
                outputThread(spotify(active = false), spotify(active = false), handle = 13, device = "0x80 (OTHER)")

        assertEquals(
            listOf(DetectedSession(AudioSession(1201, SPOTIFY), active = true, speaker)),
            parseAudioFlingerDump(dump),
        )
    }

    @Test
    fun `an app without a possible name is kept without one`() {
        val dump = CLIENTS + outputThread(track(session = 7, uid = 10_202))
        val odd = Dumps.clients("  4002  10202  <b>com.example</b>") + outputThread(track(session = 7, uid = 10_202))

        for (each in listOf(dump, odd)) {
            assertEquals(listOf(AudioSession(7, null)), parseAudioFlingerDump(each)?.map { it.session })
        }
    }

    @Test
    fun `an unknown format is nothing, and not silence`() {
        assertNull(parseAudioFlingerDump(""))
        assertNull(parseAudioFlingerDump("Permission Denial: can't dump AudioFlinger from pid=4003, uid=10203\n"))
        assertNull(parseAudioFlingerDump(CLIENTS))
        // Another order of columns, and a dump that ends before the header.
        val reordered =
            "    Type     Id Active Session Client(pid/uid) Port Id S  Flags   Format Chn mask  SRate ST Usg CT  G db"
        assertNull(parseAudioFlingerDump(CLIENTS + outputThread() + outputThread(spotify(), header = reordered)))
        assertNull(parseAudioFlingerDump(CLIENTS + outputThread(spotify()).substringBefore("    Type")))
        // The columns as they were, with something else in them.
        assertNull(parseAudioFlingerDump(CLIENTS + outputThread(spotify().replace(" yes ", " true "))))
    }

    @Test
    fun `what cannot be read does not hide what can`() {
        val mmap =
            outputThread(
                "    4002/  10202    1301     503 00000001 00000003  48000 0x000 1       0.00 false",
                type = "5 (MMAP_PLAYBACK)",
                header =
                    "    Client(pid/uid) Session Port Id   Format Chn mask  SRate Flags Usg/Src PortVol dB " +
                        "PortMuted",
            )

        assertEquals(emptyList<Int>(), ids(CLIENTS + outputThread() + mmap))
        assertEquals(listOf(1201), ids(CLIENTS + mmap + outputThread("    ???", spotify(), "x".repeat(5_000))))
        assertEquals(
            emptyList<Int>(),
            ids(CLIENTS + outputThread(spotify().replace(" 1201 ", " 99999999999999999999 "))),
        )
    }

    @Test
    fun `no damage to a dump makes it fail`() {
        val random = Random(11)
        val pieces = listOf("\n", " ", "/", "0x", "-1", "99999999999", "\u0000", "Tracks", "Output thread 0x1, name x")
        repeat(3_000) {
            val dump = StringBuilder(Dumps.PHONE_SPEAKER)
            repeat(random.nextInt(1, 20)) {
                val at = random.nextInt(dump.length)
                when (random.nextInt(3)) {
                    0 -> dump.delete(at, minOf(dump.length, at + random.nextInt(1, 200)))
                    1 -> dump.insert(at, pieces.random(random))
                    else -> dump.setCharAt(at, random.nextInt(0, 0xFFFF).toChar())
                }
            }
            parseAudioFlingerDump(dump.toString())
        }
    }
}
