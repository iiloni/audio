package org.iloni.swell.ui.backup

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.iloni.swell.R
import org.iloni.swell.data.Backup
import org.iloni.swell.data.BackupError
import org.iloni.swell.data.BackupFiles
import org.iloni.swell.data.BackupResult
import org.iloni.swell.data.ImportPreview
import org.iloni.swell.data.Profile
import org.iloni.swell.data.ProfileId
import org.iloni.swell.data.ProfileRepository
import org.iloni.swell.data.SettingsRepository
import org.iloni.swell.routing.PairedDevices
import org.iloni.swell.ui.rememberStoring
import java.io.IOException
import java.time.LocalDate

/** What backups are made of, and where they go. */
@Immutable
class BackupSources(
    val profiles: ProfileRepository,
    val settings: SettingsRepository,
    val pairedDevices: PairedDevices,
    val files: BackupFiles,
)

/** Each starts with Android's file picker. */
@Immutable
class BackupActions(
    val saveAll: () -> Unit,
    val share: (Profile) -> Unit,
    /** Shows what is in the file before anything is added. */
    val import: () -> Unit,
)

/** What a picked file turned out to be. */
private sealed interface Picked {
    data class Readable(
        val preview: ImportPreview,
    ) : Picked

    data class Unreadable(
        val error: BackupError,
    ) : Picked
}

/** Has its own dialogs. The user can come back from the picker to an activity that was created again meanwhile. */
@Composable
fun rememberBackupActions(sources: BackupSources): BackupActions {
    val storing = rememberStoring()
    val resources = LocalResources.current
    val notSaved = stringResource(R.string.backup_not_saved)
    // The profile that is saved alone, by its id, or null for everything.
    var sharing by rememberSaveable { mutableStateOf<Long?>(null) }
    var importing by rememberSaveable { mutableStateOf<Uri?>(null) }

    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFiles.MIME_TYPE)) { uri ->
            val id = sharing?.let(::ProfileId)
            if (uri != null) {
                storing {
                    // A file that is cut off would look like a backup until it is needed.
                    withContext(NonCancellable) {
                        val backup = sources.backupOf(id)
                        val error = if (backup == null) BackupError.Unavailable else sources.files.write(uri, backup)
                        // Not in a dialog: a slow file can fail when the user is on another screen already.
                        if (error == null) {
                            storing.say(R.string.backup_saved)
                        } else {
                            storing.say("$notSaved\n${error.message(resources)}")
                        }
                    }
                }
            }
        }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { importing = it }

    importing?.let { uri ->
        ImportOf(uri, sources, onDone = { importing = null })
    }

    val fileName = stringResource(R.string.backup_file_name, LocalDate.now().toString())
    return remember(sources, storing, saver, opener, fileName) {
        fun <T> ManagedActivityResultLauncher<T, Uri?>.open(input: T) =
            try {
                launch(input)
            } catch (_: ActivityNotFoundException) {
                storing.say(R.string.no_such_screen)
            }
        BackupActions(
            saveAll = {
                sharing = null
                saver.open(fileName)
            },
            share = { profile ->
                sharing = profile.id.value
                saver.open(fileNameOf(profile.name))
            },
            import = { opener.open(BackupFiles.OPEN_TYPES) },
        )
    }
}

/** Null if the profile is gone. Throws an [IOException] rather than save defaults in place of settings it cannot read. */
private suspend fun BackupSources.backupOf(id: ProfileId?): Backup? {
    val library = profiles.library.first()
    if (id != null) return library.profile(id)?.let(Backup::of)
    val now = settings.settings.first()
    if (!now.isRead) throw IOException("The settings cannot be read")
    return Backup.of(library, now)
}

/** A profile's name can have characters that a file's cannot. */
internal fun fileNameOf(profile: String) =
    profile.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim('.', ' ').ifEmpty { "_" } + ".json"

@Composable
private fun ImportOf(
    uri: Uri,
    sources: BackupSources,
    onDone: () -> Unit,
) {
    val storing = rememberStoring()
    var picked by remember(uri) { mutableStateOf<Picked?>(null) }
    LaunchedEffect(uri, sources) {
        picked =
            when (val result = sources.files.read(uri)) {
                is BackupResult.Failure -> {
                    Picked.Unreadable(result.error)
                }

                is BackupResult.Success -> {
                    val library = sources.profiles.library.first()
                    Picked.Readable(ImportPreview.of(result.backup, library, sources.pairedDevices.current()))
                }
            }
    }
    when (val now = picked) {
        null -> {}

        is Picked.Unreadable -> {
            ErrorDialog(now.error, onDone)
        }

        is Picked.Readable -> {
            ImportDialog(
                preview = now.preview,
                onDismiss = onDone,
                onImport = { choices ->
                    onDone()
                    storing {
                        sources.profiles.import(now.preview.backup, choices)
                        storing.say(R.string.import_done)
                    }
                },
            )
        }
    }
}

@Composable
private fun ErrorDialog(
    error: BackupError,
    onDismiss: () -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.import_failed)) },
    text = { Text(error.message(LocalResources.current)) },
    confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
)
