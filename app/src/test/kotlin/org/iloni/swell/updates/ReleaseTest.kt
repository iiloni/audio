package org.iloni.swell.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val installed = FakePackages().installed

    private fun problemOf(action: () -> Unit) = assertThrows(UpdateException::class.java) { action() }.problem

    @Test
    fun `a version is three numbers and nothing else`() {
        assertEquals(ReleaseVersion(1, 20, 3), ReleaseVersion.parse("1.20.3"))
        assertEquals("v1.20.3", ReleaseVersion(1, 20, 3).tag)
        listOf(
            "",
            "1",
            "1.2",
            "1.2.3.4",
            "01.2.3",
            "1.2.3-beta",
            "1.2.3/..",
            "v1.2.3",
            "1.2.3\n",
            "١.2.3",
            "1.2.9999999999",
        ).forEach { assertNull(it, ReleaseVersion.parse(it)) }
    }

    @Test
    fun `the published description is read, with fields that are new`() {
        val text = description().replaceFirst("{", """{ "later": [1], """)

        val release = Release.parse(text, APP_ID)

        assertEquals(VERSION, release.version)
        assertEquals(1_300_000_012, release.versionCode)
        assertEquals("swell-0.2.0.apk", release.apkName)
        assertEquals(6, release.apkSize)
    }

    @Test
    fun `whatever is not a release of this app is refused`() {
        mapOf(
            "no JSON" to "<html>",
            "cut off" to description().dropLast(20),
            "a field is missing" to description().replace("\"tag\"", "\"gat\""),
            "a later schema" to description(schemaVersion = 2),
            "another tag" to description(tag = "v0.3.0"),
            "not a version" to description(version = "../../evil"),
            "another channel" to description(channel = "preview"),
            "another app" to description(applicationId = "org.iloni.fetch"),
            "another app's version code" to description(versionCode = 1_200_000_012),
            "not for all devices" to description(abi = "x86_64"),
            "another file" to description(name = "../evil.apk"),
            "no digest" to description(sha256 = "abc"),
            "no certificate" to description(key = ""),
            "an empty APK" to description(size = 0),
            "a huge APK" to description(size = 1L shl 40),
        ).forEach { (case, text) ->
            assertEquals(case, UpdateProblem.BadRelease, problemOf { Release.parse(text, APP_ID) })
        }
    }

    @Test
    fun `only a higher version code with the same key updates the app`() {
        assertTrue(Release.parse(description(), APP_ID).updates(installed))
        listOf(1_300_000_005L, 1_300_000_004L).forEach {
            assertFalse("$it", Release.parse(description(versionCode = it, key = OTHER_KEY), APP_ID).updates(installed))
        }
        val other = Release.parse(description(key = OTHER_KEY), APP_ID)
        assertEquals(UpdateProblem.WrongKey, problemOf { other.updates(installed) })
    }
}
