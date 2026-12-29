package org.iloni.audio.updates

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal const val APP_ID = "org.iloni.audio"
internal val OUR_KEY = "a1".repeat(32)
internal val OTHER_KEY = "b2".repeat(32)
internal val VERSION = ReleaseVersion(0, 2, 0)

internal fun digestOf(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

/** `audio-release.json` as `scripts/release.py` writes it (docs/releases.md). */
internal fun description(
    apk: ByteArray = "an APK".toByteArray(),
    version: String = "0.2.0",
    tag: String = "v$version",
    versionCode: Long = 1_300_000_012,
    applicationId: String = APP_ID,
    channel: String = "stable",
    key: String = OUR_KEY,
    schemaVersion: Int = 1,
    abi: String = "universal",
    name: String = "audio-$version.apk",
    sha256: String = digestOf(apk),
    size: Long = apk.size.toLong(),
) = """
    {
      "schemaVersion": $schemaVersion,
      "tag": "$tag",
      "version": "$version",
      "channel": "$channel",
      "applicationId": "$applicationId",
      "versionCode": $versionCode,
      "commit": "0123456789abcdef0123456789abcdef01234567",
      "signingCertSha256": "$key",
      "apks": [
        { "abi": "$abi", "name": "$name", "sha256": "$sha256", "size": $size }
      ]
    }
    """.trimIndent()

/** One answer of the fake GitHub. */
internal class Answer(
    val status: Int = 200,
    val body: ByteArray = ByteArray(0),
    val location: String? = null,
    /** Breaks off after the body, as a lost connection does. */
    val isCutOff: Boolean = false,
) {
    constructor(text: String) : this(body = text.toByteArray())
}

/** GitHub as [HttpUpdateClient] sees it. What has no answer is not there. */
internal class FakeGitHub {
    val answers = mutableMapOf<String, Answer>()
    val requests = mutableListOf<FakeConnection>()
    val urls get() = requests.map { it.url.toString() }

    /** Called with each part of a body that is read. */
    var onRead: () -> Unit = {}

    val client = HttpUpdateClient { url -> connect(url) }

    private fun connect(url: URL): HttpURLConnection =
        FakeConnection(url, answers[url.toString()] ?: Answer(status = 404)) { onRead() }.also { requests += it }

    /** Publishes a release the way GitHub serves it: each file is redirected to its storage. */
    fun publish(
        apk: ByteArray,
        description: String = description(apk),
        checksum: String = "${digestOf(apk)}  audio-0.2.0.apk\n",
        notes: String? = "### Features\\n\\n- something new",
    ) {
        val download = "https://github.com/iiloni/audio/releases/download/v0.2.0"
        redirect(ReleaseAddress.LATEST.url, "$download/audio-release.json")
        store("$download/audio-release.json", Answer(description))
        store("$download/audio-0.2.0.apk", Answer(body = apk))
        store("$download/audio-0.2.0.apk.sha256", Answer(checksum))
        if (notes != null) answers[ReleaseAddress.notes(VERSION).url] = Answer("""{"id": 1, "body": "$notes"}""")
    }

    /** Replaces what the APK's address leads to. */
    fun serveApk(answer: Answer) = store(ReleaseAddress.apk(VERSION).url, answer)

    private fun store(
        url: String,
        answer: Answer,
    ) {
        val stored = "https://release-assets.githubusercontent.com/${url.substringAfterLast('/')}?sig=x"
        redirect(url, stored)
        answers[stored] = answer
    }

    fun redirect(
        from: String,
        to: String?,
    ) {
        answers[from] = Answer(status = 302, location = to)
    }
}

internal class FakeConnection(
    url: URL,
    private val answer: Answer,
    private val onRead: () -> Unit,
) : HttpURLConnection(url) {
    val headers = mutableMapOf<String, String>()
    var isClosed = false
        private set

    override fun connect() = Unit

    override fun disconnect() {
        isClosed = true
    }

    override fun usingProxy() = false

    override fun getResponseCode(): Int =
        if (answer.status > 0) answer.status else throw java.net.UnknownHostException("offline")

    override fun getHeaderField(name: String): String? = answer.location.takeIf { name == "Location" }

    override fun setRequestProperty(
        key: String,
        value: String,
    ) {
        headers[key] = value
    }

    override fun getInputStream(): InputStream =
        object : ByteArrayInputStream(answer.body) {
            override fun read(
                b: ByteArray,
                off: Int,
                len: Int,
            ): Int {
                onRead()
                val count = super.read(b, off, minOf(len, 1000))
                if (count < 0 && answer.isCutOff) throw java.net.ProtocolException("unexpected end of stream")
                return count
            }
        }

    companion object {
        /** The status of an [Answer] that never comes. */
        const val OFFLINE = -1
    }
}

internal class FakePackages(
    var installed: PackageIdentity = PackageIdentity(APP_ID, "0.1.0", 1_300_000_005, setOf(OUR_KEY)),
    /** What Android reads in the APK, whichever it is. */
    var downloaded: PackageIdentity? = PackageIdentity(APP_ID, "0.2.0", 1_300_000_012, setOf(OUR_KEY)),
) : PackageInspector {
    val inspected = mutableListOf<File>()

    override fun installed() = installed

    override fun inspect(apk: File): PackageIdentity? {
        inspected += apk
        return downloaded
    }
}
