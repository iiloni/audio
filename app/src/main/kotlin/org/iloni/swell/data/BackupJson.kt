package org.iloni.swell.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecodingException
import kotlinx.serialization.json.jsonObject
import org.iloni.swell.routing.BluetoothAddress
import org.iloni.swell.routing.Connection

/** What came of reading a backup. */
sealed interface BackupResult {
    data class Success(
        val backup: Backup,
    ) : BackupResult

    data class Failure(
        val error: BackupError,
    ) : BackupResult
}

/** Why a backup is not read or written. Nothing here quotes the file, which can have Bluetooth addresses. */
sealed interface BackupError {
    /** The file could not be opened, read or written. */
    data object Unavailable : BackupError

    data class TooLarge(
        val limitBytes: Int,
    ) : BackupError

    /** Something else, or cut off. */
    data object NotABackup : BackupError

    /** Written by a later version of Swell. */
    data class NewerVersion(
        val version: Int,
    ) : BackupError

    /** A backup with something in it that is missing, unknown or beyond its limits, as after editing it by hand. */
    data class Invalid(
        /** The name of the profile it is in, if that is known. */
        val profile: String?,
        /** Technical and in English: the place in the JSON, or which value is wrong. */
        val detail: String?,
    ) : BackupError
}

/** Reads and writes the text of a backup. What it writes, it can read again. */
internal class BackupJson(
    private val format: StoredFormat = StoredFormat(),
) {
    /** Throws an [IllegalArgumentException] for settings that are too long, which are never stored. */
    fun encode(backup: Backup): String {
        backup.profiles.forEach { format.encode(it.settings) }
        return StoredFormat.json.encodeToString(
            BackupDto(
                schemaVersion = format.version,
                profiles = backup.profiles.map { ProfileDto(it.name, SettingsDto.of(it.settings)) },
                sharedEq = backup.sharedEq?.let(SharedEqDto::of),
                bindings = backup.bindings.map(BindingDto::of),
                settings = backup.settings?.let(AppSettingsDto::of),
            ),
        )
    }

    fun decode(text: String): BackupResult {
        val json = text.removePrefix("\uFEFF")
        val version =
            try {
                anyVersion.decodeFromString<VersionDto>(json).schemaVersion
            } catch (_: SerializationException) {
                return BackupResult.Failure(BackupError.NotABackup)
            }
        return when {
            version < 1 -> BackupResult.Failure(BackupError.NotABackup)
            version > format.version -> BackupResult.Failure(BackupError.NewerVersion(version))
            else -> decode(json, version)
        }
    }

    private fun decode(
        json: String,
        version: Int,
    ): BackupResult {
        var profile: String? = null
        return try {
            val dto =
                if (version == format.version) {
                    StoredFormat.json.decodeFromString<BackupDto>(json)
                } else {
                    val root = format.upgradeBackup(StoredFormat.json.parseToJsonElement(json).jsonObject, version)
                    StoredFormat.json.decodeFromJsonElement(BackupDto.serializer(), root)
                }
            val profiles =
                dto.profiles.map {
                    profile = it.name
                    // Also finds settings that are too long to store.
                    BackupProfile(it.name, it.settings.toSettings().also(format::encode))
                }
            profile = null
            BackupResult.Success(
                Backup(
                    profiles = profiles,
                    bindings = dto.bindings.map(BindingDto::toBinding),
                    settings = dto.settings?.toSettings(),
                    sharedEq = dto.sharedEq?.toValues(),
                ),
            )
        } catch (e: IllegalArgumentException) {
            BackupResult.Failure(BackupError.Invalid(profile, detailOf(e)))
        }
    }

    /** The messages of the JSON library quote the file, unlike those of this app's own checks. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun detailOf(e: IllegalArgumentException): String? =
        when (e) {
            is JsonDecodingException -> e.path
            is MissingFieldException -> "Missing: ${e.missingFields.joinToString()}"
            is SerializationException -> null
            else -> e.message
        }

    private companion object {
        val anyVersion = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private class VersionDto(
    val schemaVersion: Int,
)

// Like SettingsDto, these are the format: every value is written, and reading needs exactly those.

@Serializable
private class BackupDto(
    val schemaVersion: Int,
    val profiles: List<ProfileDto>,
    val sharedEq: SharedEqDto?,
    val bindings: List<BindingDto>,
    val settings: AppSettingsDto?,
)

@Serializable
private class ProfileDto(
    val name: String,
    val settings: SettingsDto,
)

@Serializable
private class BindingDto(
    val kind: ConnectionKind,
    val address: String?,
    val name: String?,
    val profile: String?,
) {
    fun toBinding(): BackupBinding {
        val bluetooth = address?.let { requireNotNull(BluetoothAddress.parse(it)) { "Invalid Bluetooth address" } }
        return BackupBinding(connectionOf(kind, bluetooth, name), profile)
    }

    companion object {
        fun of(binding: BackupBinding) =
            with(binding) { BindingDto(connection.kind, connection.address?.value, connection.name, profile) }
    }
}

@Serializable
private class AppSettingsDto(
    val defaultProfile: String?,
    val legacyMode: Boolean,
    val theme: ThemeMode,
    val dynamicColor: Boolean,
    val autoSwitch: Boolean,
    val spectrumNormalized: Boolean,
) {
    fun toSettings() =
        BackupSettings(
            defaultProfile = defaultProfile,
            app =
                AppSettings(
                    legacyMode = legacyMode,
                    appearance = Appearance(theme, dynamicColor),
                    isAutoSwitchOn = autoSwitch,
                    isSpectrumNormalized = spectrumNormalized,
                ),
        )

    companion object {
        fun of(settings: BackupSettings) =
            with(settings.app) {
                AppSettingsDto(
                    defaultProfile = settings.defaultProfile,
                    legacyMode = legacyMode,
                    theme = appearance.themeMode,
                    dynamicColor = appearance.useDynamicColor,
                    autoSwitch = isAutoSwitchOn,
                    spectrumNormalized = isSpectrumNormalized,
                )
            }
    }
}

/** The database has the names, and backups the serial names. */
@Serializable
internal enum class ConnectionKind {
    @SerialName("androidAuto")
    ANDROID_AUTO,

    @SerialName("bluetooth")
    BLUETOOTH,

    @SerialName("wired")
    WIRED,

    @SerialName("speaker")
    SPEAKER,
}

internal val Connection.kind: ConnectionKind
    get() =
        when (this) {
            is Connection.AndroidAuto -> ConnectionKind.ANDROID_AUTO
            is Connection.Bluetooth -> ConnectionKind.BLUETOOTH
            Connection.Wired -> ConnectionKind.WIRED
            Connection.Speaker -> ConnectionKind.SPEAKER
        }

internal val Connection.address: BluetoothAddress?
    get() =
        when (this) {
            is Connection.AndroidAuto -> car
            is Connection.Bluetooth -> address
            Connection.Wired, Connection.Speaker -> null
        }

internal val Connection.name: String?
    get() =
        when (this) {
            is Connection.AndroidAuto -> name
            is Connection.Bluetooth -> name
            Connection.Wired, Connection.Speaker -> null
        }

/** The reverse of these three. Throws an [IllegalArgumentException] if they do not make a connection. */
internal fun connectionOf(
    kind: ConnectionKind,
    address: BluetoothAddress?,
    name: String?,
): Connection =
    when (kind) {
        ConnectionKind.ANDROID_AUTO -> {
            Connection.AndroidAuto(
                requireNotNull(address) { "Android Auto connection is missing a Bluetooth address" },
                name,
            )
        }

        ConnectionKind.BLUETOOTH -> {
            Connection.Bluetooth(address, name)
        }

        ConnectionKind.WIRED, ConnectionKind.SPEAKER -> {
            require(address == null && name == null) {
                "Only Bluetooth and Android Auto connections can have an address or name"
            }
            if (kind == ConnectionKind.WIRED) Connection.Wired else Connection.Speaker
        }
    }
