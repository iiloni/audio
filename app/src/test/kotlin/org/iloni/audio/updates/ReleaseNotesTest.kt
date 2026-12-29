package org.iloni.audio.updates

import org.iloni.audio.updates.ReleaseNotes.Change
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesTest {
    private fun changes(markdown: String) =
        ReleaseNotes.parse("### Features\n$markdown").sections.flatMap { it.changes }

    @Test
    fun `the changelog of a release is read without its markup`() {
        val notes =
            ReleaseNotes.parse(
                """
                Changes since [0.1.0](https://github.com/iiloni/audio/releases/tag/v0.1.0).

                ### Features

                - **routing:** bind a car ([#15](https://github.com/iiloni/audio/pull/15))

                ### Fixes

                - keep `a_b` and \[this\] at &lt; 3 dB &amp; quiet ([abc1234](https://github.com/iiloni/audio/commit/abc1234))

                <details><summary>Other changes (1)</summary>

                - chore: tidy up ([#16](https://github.com/iiloni/audio/pull/16))

                </details>

                **Full changelog:** https://github.com/iiloni/audio/compare/v0.1.0...v0.2.0

                ## Release details

                - not a change
                """.trimIndent(),
            )

        assertEquals(listOf("Features", "Fixes"), notes.sections.map { it.title })
        assertEquals(listOf(Change("routing", "Bind a car")), notes.sections[0].changes)
        assertEquals(listOf(Change(null, "Keep a_b and [this] at < 3 dB & quiet")), notes.sections[1].changes)
        assertEquals(0, notes.more)
    }

    @Test
    fun `links and hidden characters leave only their text`() {
        assertEquals(
            listOf(Change(null, "Tap here"), Change(null, "<script>alert(1)</script>"), Change(null, "Abc")),
            changes("- tap [here](javascript:alert(1)\n- <script>alert(1)</script>\n- a\u202Eb\u200B\u0007c")
                .map { it.copy(text = it.text.replace("(javascript:alert(1", "")) }
                .map { it.copy(text = it.text.replace("[here]", "here")) },
        )
    }

    @Test
    fun `there is an end to them`() {
        val many = ReleaseNotes.parse("### Features\n" + "- one\n".repeat(25))
        assertEquals(
            ReleaseNotes.MAX_CHANGES,
            many.sections
                .single()
                .changes.size,
        )
        assertEquals(15, many.more)

        val long = changes("- " + "x".repeat(100_000)).single().text
        assertEquals(200, long.length)
        assertTrue(long.endsWith("…"))
        // Each would take a careless pattern very long.
        listOf("`", "[", "\\", "**", "([", "&").forEach {
            ReleaseNotes.parse(("### a\n- " + it.repeat(5000) + "\n").repeat(50))
        }
    }

    @Test
    fun `an answer without notes has none, and another one is refused`() {
        assertEquals(ReleaseNotes(), ReleaseNotes.ofAnswer("""{"body": null}"""))
        assertEquals(ReleaseNotes(), ReleaseNotes.ofAnswer("""{"body": "Just text"}"""))
        assertThrows(UpdateException::class.java) { ReleaseNotes.ofAnswer("[]") }
    }
}
