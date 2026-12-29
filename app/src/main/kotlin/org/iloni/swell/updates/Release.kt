package org.iloni.swell.updates

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Why checking for, downloading or installing an update stopped. */
enum class UpdateProblem {
    /** No connection, a timeout, or GitHub failing on its side. */
    Network,

    /** GitHub refuses requests from this address for now. */
    RateLimited,

    /** Nothing has been published yet. */
    NoRelease,

    /** The release, its description or its checksum file is not as docs/releases.md has it. */
    BadRelease,

    /** The download does not have the published size or SHA-256. */
    Damaged,

    /** The download is another app. */
    WrongApp,

    /** The download is another version than the release, or none that is newer than the installed one. */
    WrongVersion,

    /** The release is not signed with the key of the installed app. */
    WrongKey,

    /** The download could not be stored, or is gone. */
    Storage,
}

class UpdateException(
    val problem: UpdateProblem,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** A version as releases have it: three numbers and nothing else, so it is safe in an address and a file name. */
@Serializable
data class ReleaseVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
) {
    val tag get() = "v$this"

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private const val PART = "(0|[1-9][0-9]{0,8})"
        private val PATTERN = Regex("$PART\\.$PART\\.$PART")

        fun parse(text: String): ReleaseVersion? =
            PATTERN.matchEntire(text)?.destructured?.let { (major, minor, patch) ->
                ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt())
            }
    }
}

/** A published version and its APK, from `swell-release.json`. */
@Serializable
data class Release(
    val version: ReleaseVersion,
    val applicationId: String,
    val versionCode: Long,
    /** Digests are 64 lowercase hex digits. */
    val signingCertSha256: String,
    val apkSha256: String,
    val apkSize: Long,
) {
    val apkName get() = apkName(version)

    companion object {
        const val DESCRIPTION = "swell-release.json"
        private const val SCHEMA_VERSION = 1

        /** The range that is reserved for Audio. */
        private val VERSION_CODES = 1_300_000_001L..1_399_999_999L

        /** Audio has about 5 MB. Whatever is larger than this is something else. */
        private const val MAX_APK_BYTES = 200L * 1024 * 1024

        private val SHA256 = Regex("[0-9a-f]{64}")
        private val json = Json { ignoreUnknownKeys = true }

        fun apkName(version: ReleaseVersion) = "swell-$version.apk"

        /**
         * Reads the description, and refuses all that is not a release of [applicationId] in a form that is known here
         * (docs/releases.md). Fields that are new are ignored, as they come without a new schema version.
         */
        fun parse(
            text: String,
            applicationId: String,
        ): Release =
            try {
                val schema = json.decodeFromString<SchemaDto>(text).schemaVersion
                expect(schema == SCHEMA_VERSION) { "Schema $schema is not known" }
                json.decodeFromString<DescriptionDto>(text).toRelease(applicationId)
            } catch (e: SerializationException) {
                throw UpdateException(UpdateProblem.BadRelease, "Malformed $DESCRIPTION", e)
            }

        private fun DescriptionDto.toRelease(installedId: String): Release {
            val parsed = ReleaseVersion.parse(version)
            expect(parsed != null) { "Not a version: $version" }
            expect(tag == parsed.tag) { "Tag $tag is not that of version $version" }
            expect(channel == "stable") { "Channel $channel is not known" }
            expect(applicationId == installedId) { "The release is of $applicationId" }
            expect(versionCode in VERSION_CODES) { "Version code $versionCode is not one of Audio's" }
            expect(SHA256.matches(signingCertSha256)) { "Malformed certificate digest" }
            val apk = apks.singleOrNull { it.abi == "universal" }
            expect(apk != null) { "The release does not have one universal APK" }
            expect(apk.name == apkName(parsed)) { "The APK of $version is called ${apk.name}" }
            expect(SHA256.matches(apk.sha256)) { "Malformed APK digest" }
            expect(apk.size in 1..MAX_APK_BYTES) { "The APK has ${apk.size} bytes" }
            return Release(parsed, applicationId, versionCode, signingCertSha256, apk.sha256, apk.size)
        }
    }
}

@OptIn(kotlin.contracts.ExperimentalContracts::class)
private inline fun expect(
    isMet: Boolean,
    message: () -> String,
) {
    kotlin.contracts.contract { returns() implies isMet }
    if (!isMet) throw UpdateException(UpdateProblem.BadRelease, message())
}

@Serializable
private data class SchemaDto(
    val schemaVersion: Int,
)

@Serializable
private data class DescriptionDto(
    val tag: String,
    val version: String,
    val channel: String,
    val applicationId: String,
    val versionCode: Long,
    val signingCertSha256: String,
    val apks: List<ApkDto>,
)

@Serializable
private data class ApkDto(
    val abi: String,
    val name: String,
    val sha256: String,
    val size: Long,
)
