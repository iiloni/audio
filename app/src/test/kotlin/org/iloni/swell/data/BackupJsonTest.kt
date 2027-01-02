package org.iloni.swell.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.GraphicEqSettings
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupJsonTest {
    private val json = BackupJson()
    private val everything =
        Backup(
            profiles = listOf(BackupProfile("Car", tuned), BackupProfile("Flat \"1\" 🎧", ProcessingSettings())),
            bindings =
                listOf(
                    BackupBinding(carScreen, "Car"),
                    BackupBinding(carAudio, "Car"),
                    BackupBinding(nameless, "Flat \"1\" 🎧"),
                    BackupBinding(Connection.Wired, null),
                    BackupBinding(Connection.Speaker, "Car"),
                ),
            settings =
                BackupSettings(
                    "Car",
                    AppSettings(true, Appearance(ThemeMode.Dark, false), false, isSpectrumNormalized = true),
                ),
        )
    private val text = json.encode(everything)

    private fun errorIn(text: String) = (json.decode(text) as BackupResult.Failure).error

    private fun invalid(
        old: String,
        new: String,
    ): BackupError.Invalid {
        assertTrue("$old is not in $text", old in text)
        return errorIn(text.replaceFirst(old, new)) as BackupError.Invalid
    }

    @Test
    fun `everything comes back`() {
        assertEquals(BackupResult.Success(everything), json.decode(text))
        assertEquals(BackupResult.Success(everything), json.decode("\uFEFF$text\n"))
        assertTrue(text, text.startsWith("{\"schemaVersion\":7,"))
    }

    @Test
    fun `a profile shared alone has nothing about the user's devices`() {
        val library =
            ProfileLibrary(
                profiles = listOf(Profile(ProfileId(1), "Car", tuned)),
                bindings = listOf(Binding(carScreen, ProfileId(1)), Binding(nameless, ProfileId(1))),
                defaultId = ProfileId(1),
                activeId = ProfileId(1),
            )
        val shared = json.encode(Backup.of(library.profiles.single()))

        listOf("AA:BB", "Family", "Kitchen").forEach { assertFalse(shared, it in shared) }
        assertTrue("AA:BB" in json.encode(Backup.of(library, AppSettings())))
        val expected = Backup(listOf(BackupProfile("Car", tuned)), sharedEq = GraphicEqSettings())
        assertEquals(BackupResult.Success(expected), json.decode(shared))
    }

    @Test
    fun `what cannot be read is left out of a backup, and so is what is bound to it`() {
        val library =
            ProfileLibrary(
                profiles = listOf(Profile(ProfileId(1), "Car", tuned)),
                bindings = listOf(Binding(buds, ProfileId(2)), Binding(Connection.Wired, ProfileId.BYPASS)),
                defaultId = ProfileId(2),
                activeId = ProfileId(2),
                unreadable = listOf("Broken"),
            )
        val backup = Backup.of(library, AppSettings())

        assertEquals(listOf(BackupBinding(Connection.Wired, null)), backup.bindings)
        assertEquals(null, backup.settings!!.defaultProfile)
    }

    @Test
    fun `other files are not taken for a backup`() {
        val others =
            listOf("", " ", "null", "[]", "{}", "GraphicEQ: 20 1; 30 2", "\u0000\u0001", "{\"schemaVersion\":\"x\"}") +
                listOf("{\"schemaVersion\":0}", "{\"schemaVersion\":-1}", "{\"schemaVersion\":1.5}", text.dropLast(20))
        others.forEach { assertEquals(it, BackupError.NotABackup, errorIn(it)) }
    }

    @Test
    fun `a newer backup says so, whatever else is in it`() {
        assertEquals(BackupError.NewerVersion(8), errorIn("{\"schemaVersion\":8,\"new\":[{\"a\":null}]}"))
        assertEquals(
            BackupError.NewerVersion(9),
            errorIn(text.replaceFirst("\"schemaVersion\":7", "\"schemaVersion\":9")),
        )
    }

    @Test
    fun `endless nesting is an error and no crash`() {
        val deep = "[".repeat(1_000_000)
        assertEquals(BackupError.NotABackup, errorIn("{\"schemaVersion\":1,\"profiles\":$deep"))
        val closed = "[".repeat(200_000) + "]".repeat(200_000)
        assertTrue(errorIn("{\"schemaVersion\":1,\"profiles\":$closed}") is BackupError.Invalid)
    }

    @Test
    fun `a value beyond its limits is refused with its profile`() {
        val error = invalid("\"cutoffHz\":111.1", "\"cutoffHz\":5000")

        assertEquals("Car", error.profile)
        assertTrue(error.detail!!, "5000" in error.detail)
        invalid("\"ratio\":12.0", "\"ratio\":0.5")
        invalid("\"thresholdDb\":-3.3", "\"thresholdDb\":3.3")
        // Ranges that overlap.
        invalid("\"highHz\":150.0", "\"highHz\":151.0")
    }

    @Test
    fun `a mistake made by hand is found by its place`() {
        assertTrue(invalid("\"ratio\":12.0", "\"ratio\":\"loud\"").detail!!.endsWith("limiter.ratio"))
        assertTrue("safetyMarginDb" in invalid("\"safetyMarginDb\":2.5,", "").detail!!)
        invalid("\"legacyMode\":true", "\"legacyMode\":true,\"extra\":1")
        invalid("\"theme\":\"dark\"", "\"theme\":\"pink\"")
        invalid("\"kind\":\"speaker\"", "\"kind\":\"toaster\"")
    }

    @Test
    fun `an error never quotes an address`() {
        listOf(
            invalid("AA:BB:CC:00:00:02", "AA:BB:CC:00:00:0"),
            invalid("\"AA:BB:CC:00:00:02\"", "\"AA:BB:CC:00:00:02"),
            invalid("\"address\":\"AA:BB:CC:00:00:02\"", "\"address\":{\"AA:BB:CC:00:00:02\":1}"),
        ).forEach { assertFalse("$it", "AA:BB" in "$it") }
    }

    @Test
    fun `names and bindings have to fit together`() {
        invalid("\"name\":\"Car\"", "\"name\":\"Van\"")
        invalid("\"name\":\"Car\"", "\"name\":\"Flat \\\"1\\\" 🎧\"")
        invalid("\"name\":\"Car\"", "\"name\":\"\"")
        invalid("\"name\":\"Car\"", "\"name\":\"${"a".repeat(61)}\"")
        invalid("\"name\":\"Car\"", "\"name\":\"a\\u0000\"")
        invalid("\"name\":\"Car\"", "\"name\":\"\\ud800\"")
        invalid("\"defaultProfile\":\"Car\"", "\"defaultProfile\":\"Van\"")
        invalid("\"kind\":\"speaker\"", "\"kind\":\"wired\"")
        invalid("\"kind\":\"wired\",\"address\":null", "\"kind\":\"wired\",\"address\":\"AA:BB:CC:00:00:02\"")
        invalid("\"address\":\"AA:BB:CC:00:00:02\"", "\"address\":null")
    }

    @Test
    fun `settings too long to store are refused before anything is imported`() {
        val error = invalid("Sony WF-1000XM4", "a".repeat(1_000_000))
        assertEquals("Car", error.profile)
    }

    @Test
    fun `settings too long to read again are not written`() {
        val long = tuned.copy(autoEq = tuned.autoEq.copy(reference = CurveReference("a".repeat(1_000_000))))
        assertThrows(IllegalArgumentException::class.java) { json.encode(Backup(listOf(BackupProfile("Car", long)))) }
    }

    @Test
    fun `a backup from before a setting gets its default`() {
        val second = withoutCustom(withoutStrength(text)).replaceFirst("\"schemaVersion\":7", "\"schemaVersion\":2")
        val first = second.replaceFirst("\"schemaVersion\":2", "\"schemaVersion\":1")
        val withoutSpectrum = second.replaceFirst(",\"spectrumNormalized\":true", "")
        val withoutBoth =
            first.replaceFirst(",\"spectrumNormalized\":true", "").replaceFirst(",\"autoSwitch\":false", "")

        val settings = everything.settings!!

        // What they had were gains alone, and so the user's own.
        val car =
            BackupProfile(
                "Car",
                tunedAtFullStrength.copy(graphicEq = GraphicEqSettings(false, tuned.graphicEq.gainsDb)),
            )

        fun expect(app: AppSettings) =
            BackupResult.Success(
                everything.copy(profiles = listOf(car, everything.profiles[1]), settings = settings.copy(app = app)),
            )
        assertEquals(expect(settings.app.copy(isSpectrumNormalized = false)), json.decode(withoutSpectrum))
        assertEquals(
            expect(settings.app.copy(isSpectrumNormalized = false, isAutoSwitchOn = true)),
            json.decode(withoutBoth),
        )
        val shared = json.encode(Backup(listOf(BackupProfile("Car", tuned))))
        listOf(1, 2, 3).forEach {
            val old =
                withoutCustom(
                    withoutStrength(shared),
                ).replaceFirst("\"schemaVersion\":7", "\"schemaVersion\":$it")
            assertEquals(BackupResult.Success(Backup(listOf(car))), json.decode(old))
        }
    }

    /** As before version 7, in which a range had no number, name or switch. */
    private fun withoutNames(text: String): String =
        text.replace(Regex("\"number\":[0-9]+,\"name\":[^,]*,\"on\":(true|false),"), "").also {
            assertFalse(it, "\"number\"" in it)
        }

    @Test
    fun `a backup from before the names of ranges has them on and without one`() {
        val sixth = withoutNames(text).replaceFirst("\"schemaVersion\":7", "\"schemaVersion\":6")
        val car = BackupProfile("Car", tunedWithPlainRanges)

        assertEquals(
            BackupResult.Success(everything.copy(profiles = listOf(car, everything.profiles[1]))),
            json.decode(sixth),
        )
    }

    /** As before version 6, which has the Shared EQ. */
    private fun withoutSharedEq(text: String): String =
        withoutNames(text).replace("\"sharedEq\":null,", "").also {
            assertFalse(it, "sharedEq" in it)
        }

    /** As before version 5, in which a curve had no strength. */
    private fun withoutStrength(text: String): String =
        withoutSharedEq(text).replace(Regex("\"strengthPercent\":[0-9]+,"), "").also {
            assertFalse(
                it,
                "strengthPercent" in it,
            )
        }

    @Test
    fun `a backup from before the strength applies its curves in full`() {
        val fourth = withoutStrength(text).replaceFirst("\"schemaVersion\":7", "\"schemaVersion\":4")
        val car = BackupProfile("Car", tunedAtFullStrength)

        assertEquals(
            BackupResult.Success(everything.copy(profiles = listOf(car, everything.profiles[1]))),
            json.decode(fourth),
        )
    }

    /** As before version 4, in which a graphic equalizer had only gains. */
    private fun withoutCustom(text: String): String =
        text.replace(Regex(",\"preset\":[^,]*,\"customDb\":(null|\\[[^]]*])"), "").also {
            assertFalse(it, "customDb" in it || "preset" in it)
        }

    @Test
    fun `an older backup is upgraded, its profiles first`() {
        val upgrade =
            FormatUpgrade(
                settings = { old ->
                    val bass = old.getValue("bassTuner").jsonObject
                    JsonObject(old + ("bassTuner" to JsonObject(bass + ("cutoffHz" to JsonPrimitive(200)))))
                },
                backup = { old ->
                    val settings = old.getValue("settings").jsonObject
                    JsonObject(old + ("settings" to JsonObject(settings + ("legacyMode" to JsonPrimitive(false)))))
                },
            )
        val later = BackupJson(StoredFormat(List(6) { FormatUpgrade() } + upgrade))
        val backup = (later.decode(text) as BackupResult.Success).backup

        assertEquals(listOf(200f, 200f), backup.profiles.map { it.settings.bassTuner.cutoffHz })
        assertFalse(backup.settings!!.app.legacyMode)
        assertEquals(everything.bindings, backup.bindings)
        listOf(
            "{\"schemaVersion\":1}",
            "{\"schemaVersion\":1,\"profiles\":[{}]}",
            "{\"schemaVersion\":1,\"profiles\":3}",
        ).forEach { assertTrue((later.decode(it) as BackupResult.Failure).error is BackupError.Invalid) }
    }

    private val shared = GraphicEqSettings(gainsDb = List(10) { it / 2f })
    private val corrected = tuned.copy(autoEq = tuned.autoEq.copy(isOn = true))
    private val library =
        ProfileLibrary(
            profiles =
                listOf(
                    Profile(ProfileId(1), "Car", ProcessingSettings()),
                    Profile(ProfileId(2), "Headphones", corrected),
                ),
            bindings = emptyList(),
            defaultId = ProfileId(1),
            activeId = ProfileId(1),
        ).withSharedEq(shared)

    @Test
    fun `the Shared EQ is in a backup once, and in none of its profiles`() {
        val written = json.encode(Backup.of(library, AppSettings()))

        assertEquals(written, 1, written.split("\"sharedEq\"").size - 1)
        val read = (json.decode(written) as BackupResult.Success).backup
        assertEquals(shared, read.sharedEq)
        assertEquals(listOf(ProcessingSettings(), corrected), read.profiles.map { it.settings })
        // Flat is a setting like any other, which a restore brings back.
        val flat = library.withSharedEq(GraphicEqSettings())
        assertEquals(GraphicEqSettings(), Backup.of(flat, AppSettings()).sharedEq)
        assertEquals(GraphicEqSettings(), Backup.of(flat.profiles[1]).sharedEq)
    }

    @Test
    fun `a profile shared alone brings the Shared EQ only if it has a curve to go with it`() {
        val (car, headphones) =
            library.profiles.map { (json.decode(json.encode(Backup.of(it))) as BackupResult.Success).backup }

        assertEquals(Backup(listOf(BackupProfile("Car", ProcessingSettings()))), car)
        assertEquals(Backup(listOf(BackupProfile("Headphones", corrected)), sharedEq = shared), headphones)
    }

    @Test
    fun `a Shared EQ that is not valid is refused`() {
        val text = json.encode(Backup(emptyList(), sharedEq = shared))
        listOf(
            text.replace("4.5]", "14.5]"),
            text.replace("\"sharedEq\":{", "\"sharedEq\":{\"on\":true,"),
            text.replace(Regex("\"sharedEq\":\\{[^}]*\\},"), ""),
        ).forEach {
            assertTrue(it, it != text)
            assertTrue(it, errorIn(it) is BackupError.Invalid)
        }
    }
}
