package org.iloni.audio.updates

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import java.io.File
import java.security.DigestInputStream
import java.security.MessageDigest

/** What makes an installed app or an APK the one it is. */
data class PackageIdentity(
    val applicationId: String,
    val versionName: String?,
    val versionCode: Long,
    /** Digests of the certificates it is signed with. */
    val signers: Set<String>,
)

interface PackageInspector {
    fun installed(): PackageIdentity

    /** Null if Android cannot read [apk], or finds no signature that holds. */
    fun inspect(apk: File): PackageIdentity?
}

class AndroidPackageInspector(
    context: Context,
) : PackageInspector {
    private val packageManager = context.packageManager
    private val packageName = context.packageName

    override fun installed(): PackageIdentity =
        packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).identity()

    override fun inspect(apk: File): PackageIdentity? =
        packageManager
            .getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?.identity()
            ?.takeIf { it.signers.isNotEmpty() }

    private fun PackageInfo.identity() =
        PackageIdentity(
            applicationId = packageName,
            versionName = versionName,
            versionCode = longVersionCode,
            signers =
                signingInfo
                    ?.apkContentsSigners
                    .orEmpty()
                    .mapTo(mutableSetOf()) { newSha256().digest(it.toByteArray()).toHexString() },
        )
}

/**
 * Whether the release would update the [installed] app, before anything is downloaded. One that is newer and signed with
 * another key, as it is for whoever built the app themselves, is a problem of its own.
 */
internal fun Release.updates(installed: PackageIdentity): Boolean {
    if (versionCode <= installed.versionCode) return false
    if (signingCertSha256 !in installed.signers) {
        throw UpdateException(UpdateProblem.WrongKey, "Version $version is signed with another key")
    }
    return true
}

private val CHECKSUM_LINE = Regex("([0-9a-f]{64}) [ *]([^ \\n]+)\\n?")

/** Whether [apk] is the file that both the description and the [checksumFile] of the release are about. */
internal fun Release.verifyFile(
    apk: File,
    checksumFile: String,
) {
    val (published, name) =
        CHECKSUM_LINE.matchEntire(checksumFile)?.destructured
            ?: throw UpdateException(UpdateProblem.BadRelease, "Malformed checksum file")
    if (name != apkName || published != apkSha256) {
        throw UpdateException(UpdateProblem.BadRelease, "The checksum file and $apkName do not belong together")
    }
    if (apk.length() != apkSize || apk.sha256() != apkSha256) {
        throw UpdateException(UpdateProblem.Damaged, "The download is not the published $apkName")
    }
}

/** Whether the [downloaded] package is this release, and one that updates the [installed] app. */
internal fun Release.verifyPackage(
    downloaded: PackageIdentity?,
    installed: PackageIdentity,
) {
    val problem =
        when {
            downloaded == null -> UpdateProblem.BadRelease
            downloaded.applicationId != installed.applicationId -> UpdateProblem.WrongApp
            downloaded.versionName != version.toString() -> UpdateProblem.WrongVersion
            downloaded.versionCode != versionCode -> UpdateProblem.WrongVersion
            downloaded.versionCode <= installed.versionCode -> UpdateProblem.WrongVersion
            downloaded.signers != installed.signers -> UpdateProblem.WrongKey
            signingCertSha256 !in downloaded.signers -> UpdateProblem.WrongKey
            else -> return
        }
    throw UpdateException(problem, "$apkName is $downloaded")
}

private fun File.sha256(): String {
    val digest = newSha256()
    DigestInputStream(inputStream(), digest).use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        do {
            val count = input.read(buffer)
        } while (count >= 0)
    }
    return digest.digest().toHexString()
}

private fun newSha256() = MessageDigest.getInstance("SHA-256")
