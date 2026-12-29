package org.iloni.swell.service

const val SPOTIFY = "com.spotify.music"

/**
 * Dumps in the format of the target devices, cut down to what matters. All processes, users, sessions, addresses and
 * times in them are invented.
 */
object Dumps {
    private const val COLUMNS =
        "Type     Id Active Client(pid/uid) Session Port Id S  Flags   Format Chn mask  SRate ST Usg CT  G db  " +
            "L dB  R dB  VS dB  PortVol dB  PortMuted   Server FrmCnt  FrmRdy F Underruns  Flushed BitPerfect " +
            "InternalMute    L Vol    R Vol Drain State CType   Latency"
    private const val HEADER = "    $COLUMNS"
    private const val LOG_HEADER = "                                                         $COLUMNS"
    private const val REST =
        "     0     0     0     0         -inf      false 00001000   5304    5304 A         0        0      false" +
            "        false 1.000000 1.000000     N     6     0  200.00 t "

    fun spotify(
        session: Int = 1201,
        active: Boolean = true,
    ) = "            301    ${if (active) "yes" else " no"}    4001/  10201 ${"%7d".format(
        session,
    )}     501 A  0x000 " +
        "00000005 00000003  44100  3   1  2$REST"

    /** A track of any app, for what differs between them. */
    fun track(
        session: Int,
        uid: Int,
        streamType: Int = 3,
        usage: String = "1",
        type: String = "    ",
    ) = "    $type    302     no ${"%7d/%7d %7d".format(
        4002,
        uid,
        session,
    )}     502 S  0x600 00000001 00000003  48000 " +
        "${"%2d %3s".format(streamType, usage)}  2$REST"

    fun outputThread(
        vararg rows: String,
        handle: Int = 21,
        rate: Int = 48_000,
        device: String = "0x2 (AUDIO_DEVICE_OUT_SPEAKER)",
        type: String = "0 (MIXER)",
        header: String = HEADER,
    ) = buildString {
        appendLine()
        appendLine("Output thread 0xb400000000001000, name AudioOut_${"%X".format(handle)}, tid 2001, type $type:")
        appendLine("  I/O handle: $handle")
        appendLine("  Standby: no")
        appendLine("  Sample rate: $rate Hz")
        appendLine("  HAL frame count: 960")
        appendLine("  Output devices: $device")
        appendLine("  Input device: 0 (AUDIO_DEVICE_NONE)")
        appendLine("  Hal stream dump:")
        appendLine("  Normal mixer raw underrun counters: partial=0 empty=0")
        if (rows.isEmpty()) {
            appendLine("  0 Tracks")
        } else {
            appendLine("  ${rows.size} Tracks of which 1 are active")
            appendLine(header)
            rows.forEach(::appendLine)
        }
        appendLine("  0 Effect Chains")
        appendLine("  Local log:")
        appendLine(LOG_HEADER)
        // Looks like a track, and is one that is gone.
        appendLine("   01-02 03:04:05.006 AT::remove    (0xb400000000002000)" + track(session = 999, uid = 10_299))
        appendLine("   01-02 03:04:05.007 threadLoop_standby")
    }

    fun clients(vararg rows: String) =
        buildString {
            appendLine("Notification Clients:")
            appendLine("   pid    uid  name")
            rows.forEach(::appendLine)
            appendLine("Global session refs:")
            appendLine("  session  cnt     pid    uid  name")
            appendLine("     1201    1    4001  10201  com.example.refs")
            appendLine("Hardware status: 0")
        }

    val CLIENTS =
        clients(
            "  1001   1041  audioserver",
            "  1002   1000  android.uid.system",
            "  4001  10201  $SPOTIFY",
            "  1003  10011  android.uid.systemui",
        )

    private val INPUT_THREAD =
        """

        - Input thread 0xb400000000003000, name AudioIn_5E, tid 2002, type 3 (RECORD):
        -   I/O handle: 94
        -   Sample rate: 16000 Hz
        -   0 Tracks
        """.trimIndent() + "\n"

    /** Galaxy Z Fold 7, Android 17: Spotify on the speaker, with idle sounds of the system on other outputs. */
    val PHONE_SPEAKER =
        CLIENTS +
            outputThread(
                track(session = 1101, uid = 1000, streamType = 2, usage = "6", type = "   S"),
                handle = 13,
                device = " (Empty device types)",
            ) +
            outputThread(spotify()) +
            outputThread(
                track(session = 1102, uid = 1000, streamType = 8, usage = "3", type = "F3  "),
                track(session = 1103, uid = 10_011, streamType = 1, usage = "d", type = "F1 S"),
                handle = 29,
            ) +
            INPUT_THREAD

    /** The same phone with Bluetooth headphones. The mix it duplicates has the audio server's own track, on session 0. */
    val PHONE_BLUETOOTH =
        CLIENTS +
            outputThread() +
            outputThread(
                track(session = 0, uid = 1041, streamType = 13, usage = "f"),
                spotify(session = 1209),
                handle = 701,
                rate = 44_100,
                device = "0x80 (AUDIO_DEVICE_OUT_BLUETOOTH_A2DP)",
            ) +
            outputThread(handle = 709, rate = 44_100, device = " (Empty device types)", type = "2 (DUPLICATING)")

    /** Galaxy Tab S8+, Android 16. */
    val TABLET_SPEAKER = CLIENTS + outputThread(handle = 13) + outputThread(spotify(session = 1217))
    val TABLET_IDLE = clients("  1001   1041  audioserver") + outputThread(handle = 13) + outputThread()

    /** By AOSP's source: no user in a track's row, and fewer columns after those that are read. */
    val ANDROID_14 =
        CLIENTS +
            outputThread(
                "            301    yes   4001    1201     501 A  0x000 00000005 00000003  44100  3   1  2     0" +
                    "     0     0     0  00001000   5304    5304 A         0        0      false  200.00 t ",
                header =
                    "    Type     Id Active Client Session Port Id S  Flags   Format Chn mask  SRate ST Usg CT  G db" +
                        "  L dB  R dB  VS dB   Server FrmCnt  FrmRdy F Underruns  Flushed BitPerfect   Latency",
            )
}
