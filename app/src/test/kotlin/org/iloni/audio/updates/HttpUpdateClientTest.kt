package org.iloni.audio.updates

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HttpUpdateClientTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val gitHub = FakeGitHub()
    private val client = gitHub.client
    private val address = ReleaseAddress.apk(VERSION)
    private val storage = "https://release-assets.githubusercontent.com/audio-0.2.0.apk?sig=x"

    private fun problemOf(action: () -> Unit) = assertThrows(UpdateException::class.java) { action() }.problem

    @Test
    fun `addresses are made of the version alone`() {
        assertEquals("https://github.com/iiloni/audio/releases/download/v0.2.0/audio-0.2.0.apk", address.url)
        assertEquals("$address.sha256", ReleaseAddress.checksum(VERSION).url)
        assertEquals(
            "https://github.com/iiloni/audio/releases/latest/download/audio-release.json",
            ReleaseAddress.LATEST.url,
        )
    }

    @Test
    fun `a download follows GitHub to its storage`() {
        val apk = ByteArray(5000) { it.toByte() }
        gitHub.publish(apk)
        val file = folder.newFile()
        val progress = mutableListOf<Long>()

        client.download(address, file, apk.size.toLong()) { progress += it }

        assertArrayEquals(apk, file.readBytes())
        assertEquals(listOf(address.url, storage), gitHub.urls)
        assertEquals(listOf(1000L, 2000L, 3000L, 4000L, 5000L), progress)
        assertTrue(gitHub.requests.all { it.isClosed && !it.instanceFollowRedirects })
    }

    @Test
    fun `a request says nothing about the user or the device`() {
        gitHub.publish(ByteArray(1))

        client.text(ReleaseAddress.LATEST, 10_000)

        val expected = mapOf("User-Agent" to "Audio-Updater", "Accept-Encoding" to "identity")
        assertEquals(3, gitHub.requests.size)
        gitHub.requests.forEach { assertEquals(expected, it.headers) }
    }

    @Test
    fun `it goes nowhere but to GitHub's storage, and only over HTTPS`() {
        listOf(
            "https://evil.example/audio-0.2.0.apk",
            "http://release-assets.githubusercontent.com/a",
            "https://release-assets.githubusercontent.com.evil.example/a",
            "https://release-assets.githubusercontent.com:8443/a",
            "https://user@release-assets.githubusercontent.com/a",
            "https://github.com/someone/else/releases/download/v1.0.0/audio-release.json",
            "https://github.com/iiloni/audio/releases/download/v0.1.0/audio-0.1.0.apk",
            "https://github.com/iiloni/audio/releases/download/v1/../../../../x/audio-release.json",
            "file:///data/data/org.iloni.audio/files/settings",
            "//evil.example/a",
            "not a url",
            "",
            null,
        ).forEach {
            gitHub.requests.clear()
            gitHub.redirect(address.url, it)
            assertEquals(it, UpdateProblem.BadRelease, problemOf { client.text(address, 10) })
            assertEquals(it, 1, gitHub.requests.size)
        }
        assertFalse(ReleaseAddress.mayRedirectTo("https://github.com/iiloni/audio/releases"))
    }

    @Test
    fun `redirects in a circle end`() {
        val own = "https://github.com/iiloni/audio/releases/download/v0.2.0/audio-release.json"
        gitHub.redirect(ReleaseAddress.LATEST.url, own)
        gitHub.redirect(own, own)

        assertEquals(UpdateProblem.BadRelease, problemOf { client.text(ReleaseAddress.LATEST, 10) })
        assertEquals(5, gitHub.requests.size)
    }

    @Test
    fun `what GitHub refuses has a reason`() {
        mapOf(
            403 to UpdateProblem.RateLimited,
            429 to UpdateProblem.RateLimited,
            500 to UpdateProblem.Network,
            503 to UpdateProblem.Network,
            400 to UpdateProblem.BadRelease,
            FakeConnection.OFFLINE to UpdateProblem.Network,
        ).forEach { (status, problem) ->
            gitHub.answers[address.url] = Answer(status)
            assertEquals("$status", problem, problemOf { client.text(address, 10) })
        }
        gitHub.answers.clear()
        assertEquals(UpdateProblem.BadRelease, problemOf { client.text(address, 10) })
        assertEquals(UpdateProblem.NoRelease, problemOf { client.text(ReleaseAddress.LATEST, 10) })
        assertTrue(gitHub.requests.all { it.isClosed })
    }

    @Test
    fun `more than was announced is not read`() {
        gitHub.publish(ByteArray(1))
        gitHub.serveApk(Answer(body = ByteArray(100_000)))
        val file = folder.newFile()

        assertEquals(UpdateProblem.Damaged, problemOf { client.download(address, file, 3000) {} })

        assertEquals(3000, file.length())
        assertEquals(UpdateProblem.BadRelease, problemOf { client.text(ReleaseAddress.LATEST, 10) })
    }

    @Test
    fun `a connection that is lost on the way is a problem of the network`() {
        gitHub.publish(ByteArray(1))
        gitHub.serveApk(Answer(body = ByteArray(2000), isCutOff = true))

        assertEquals(UpdateProblem.Network, problemOf { client.download(address, folder.newFile(), 3000) {} })
    }

    @Test
    fun `a file that cannot be written is a problem of the storage`() {
        gitHub.publish(ByteArray(1))

        assertEquals(UpdateProblem.Storage, problemOf { client.download(address, folder.root, 3000) {} })
    }
}
