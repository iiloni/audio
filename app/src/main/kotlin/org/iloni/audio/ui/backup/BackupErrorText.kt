package org.iloni.audio.ui.backup

import android.content.res.Resources
import org.iloni.audio.R
import org.iloni.audio.data.BackupError

/** What is wrong with a backup, for the person who picked it. */
fun BackupError.message(resources: Resources): String =
    when (this) {
        BackupError.Unavailable -> {
            resources.getString(R.string.backup_unavailable)
        }

        is BackupError.TooLarge -> {
            resources.getString(R.string.backup_too_large, limitBytes / BYTES_PER_MB)
        }

        BackupError.NotABackup -> {
            resources.getString(R.string.backup_not_one)
        }

        is BackupError.NewerVersion -> {
            resources.getString(R.string.backup_newer)
        }

        is BackupError.Invalid -> {
            val where = profile
            listOfNotNull(
                if (where == null) {
                    resources.getString(R.string.backup_invalid)
                } else {
                    resources.getString(R.string.backup_invalid_profile, where)
                },
                detail,
            ).joinToString("\n\n")
        }
    }

private const val BYTES_PER_MB = 1024 * 1024
