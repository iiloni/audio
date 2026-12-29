package org.iloni.audio.updates

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_INTERNAL_ERROR
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.net.HttpURLConnection.HTTP_OK
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/**
 * The only addresses the app asks for anything. They are made here from a version, and never taken from an answer, so what
 * GitHub says about a release cannot lead anywhere else.
 */
class ReleaseAddress private constructor(
    val url: String,
    /** What it means if there is nothing there. */
    val ifMissing: UpdateProblem = UpdateProblem.BadRelease,
) {
    override fun toString() = url

    companion object {
        private const val REPOSITORY = "iiloni/audio"

        /** For the user's browser. */
        const val ALL_RELEASES = "https://github.com/$REPOSITORY/releases"

        private const val DOWNLOADS = "$ALL_RELEASES/download"
        private const val HTTPS_PORT = 443

        /** Where GitHub keeps the files of releases. Downloads are redirected there. */
        private val STORAGE = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

        /** Where the address of the latest release leads. */
        private val VERSION_PATH =
            Regex("/$REPOSITORY/releases/download/v[0-9.]+/" + Regex.escape(Release.DESCRIPTION))

        /** The description of the latest release. Unlike GitHub's API it has no limit of 60 requests an hour. */
        val LATEST =
            ReleaseAddress("$ALL_RELEASES/latest/download/${Release.DESCRIPTION}", ifMissing = UpdateProblem.NoRelease)

        fun apk(version: ReleaseVersion) = ReleaseAddress("$DOWNLOADS/${version.tag}/${Release.apkName(version)}")

        fun checksum(version: ReleaseVersion) = ReleaseAddress("${apk(version)}.sha256")

        /** GitHub's API, which is the only one to have the release notes. */
        fun notes(version: ReleaseVersion) =
            ReleaseAddress("https://api.github.com/repos/$REPOSITORY/releases/tags/${version.tag}")

        /** For the user's browser. */
        fun page(version: ReleaseVersion) = "$ALL_RELEASES/tag/${version.tag}"

        /** Only to GitHub's storage, or from the latest release to its version, and always over HTTPS. */
        fun mayRedirectTo(url: String): Boolean {
            val uri =
                try {
                    URI(url)
                } catch (_: URISyntaxException) {
                    return false
                }
            val isPlain = uri.scheme == "https" && uri.rawUserInfo == null && uri.port in setOf(-1, HTTPS_PORT)
            val isOwn = uri.host == "github.com" && uri.rawQuery == null && VERSION_PATH.matches(uri.rawPath)
            return isPlain && (uri.host in STORAGE || isOwn)
        }
    }
}

/** What the updater needs of the network. Both calls block, and throw an [UpdateException] for whatever goes wrong. */
interface UpdateClient {
    /** Refuses more than [maxBytes]. */
    fun text(
        address: ReleaseAddress,
        maxBytes: Int,
    ): String

    /** Refuses more than [maxBytes]. [onProgress] gets the bytes so far, and can throw to stop it. */
    fun download(
        address: ReleaseAddress,
        destination: File,
        maxBytes: Long,
        onProgress: (bytes: Long) -> Unit,
    )
}

/** Without cookies, an account or anything about the device. Redirects are followed by hand, to check each one. */
class HttpUpdateClient(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) : UpdateClient {
    override fun text(
        address: ReleaseAddress,
        maxBytes: Int,
    ): String =
        get(address) { input ->
            val output = ByteArrayOutputStream()
            input.copy(maxBytes.toLong(), UpdateProblem.BadRelease) { buffer, count, _ ->
                output.write(buffer, 0, count)
            }
            output.toByteArray().decodeToString()
        }

    override fun download(
        address: ReleaseAddress,
        destination: File,
        maxBytes: Long,
        onProgress: (bytes: Long) -> Unit,
    ) = get(address) { input ->
        storing { destination.outputStream() }.use { output ->
            input.copy(maxBytes, UpdateProblem.Damaged) { buffer, count, total ->
                storing { output.write(buffer, 0, count) }
                onProgress(total)
            }
        }
    }

    private fun <T> get(
        address: ReleaseAddress,
        read: (InputStream) -> T,
    ): T {
        var url = address.url
        repeat(MAX_REQUESTS) {
            var connection: HttpURLConnection? = null
            try {
                connection = open(URI(url).toURL()).apply { prepare() }
                val status = connection.responseCode
                if (status == HTTP_OK) return connection.inputStream.use(read)
                if (status !in REDIRECTS) throw UpdateException(problemOf(status, address), "$status for $url")
                url = redirect(url, connection.getHeaderField("Location"))
            } catch (e: IOException) {
                throw UpdateException(UpdateProblem.Network, "No answer from $url", e)
            } finally {
                connection?.disconnect()
            }
        }
        throw UpdateException(UpdateProblem.BadRelease, "Too many redirects from $address")
    }

    private fun HttpURLConnection.prepare() {
        connectTimeout = CONNECT_TIMEOUT_MS
        readTimeout = READ_TIMEOUT_MS
        instanceFollowRedirects = false
        useCaches = false
        // Android's own would have the device's model and version in it.
        setRequestProperty("User-Agent", "Audio-Updater")
        // The files are compressed already, and their sizes are compared.
        setRequestProperty("Accept-Encoding", "identity")
    }

    private fun redirect(
        from: String,
        location: String?,
    ): String {
        val to =
            try {
                URI(from).resolve(location.orEmpty()).toString()
            } catch (e: IllegalArgumentException) {
                throw UpdateException(UpdateProblem.BadRelease, "Malformed redirect from $from", e)
            }
        if (!ReleaseAddress.mayRedirectTo(to)) {
            throw UpdateException(UpdateProblem.BadRelease, "Refused a redirect from $from")
        }
        return to
    }

    private fun problemOf(
        status: Int,
        address: ReleaseAddress,
    ) = when (status) {
        HTTP_NOT_FOUND -> address.ifMissing
        HTTP_FORBIDDEN, HTTP_TOO_MANY_REQUESTS -> UpdateProblem.RateLimited
        else -> if (status >= HTTP_INTERNAL_ERROR) UpdateProblem.Network else UpdateProblem.BadRelease
    }

    private inline fun <T> storing(action: () -> T): T =
        try {
            action()
        } catch (e: IOException) {
            throw UpdateException(UpdateProblem.Storage, "Could not store the download", e)
        }

    private fun InputStream.copy(
        maxBytes: Long,
        ifLarger: UpdateProblem,
        write: (buffer: ByteArray, count: Int, total: Long) -> Unit,
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = read(buffer)
            if (count < 0) return
            total += count
            if (total > maxBytes) throw UpdateException(ifLarger, "More than $maxBytes bytes")
            write(buffer, count, total)
        }
    }

    private companion object {
        const val MAX_REQUESTS = 5
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
        const val HTTP_TOO_MANY_REQUESTS = 429
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
    }
}
