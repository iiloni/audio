package org.iloni.swell.data

import android.app.Application
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import org.iloni.swell.dsp.CurveReference
import org.iloni.swell.dsp.ProcessingSettings
import org.iloni.swell.routing.Connection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class BackupFilesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files = BackupFiles(ApplicationProvider.getApplicationContext<Application>().contentResolver)
    private val backup = Backup(listOf(BackupProfile("Car", tuned)), listOf(BackupBinding(carScreen, "Car")))
    private val file: File by lazy { folder.root.resolve("backup.json") }
    private val uri: Uri get() = file.toUri()

    @Test
    fun `a backup comes back from its file, also from one that was longer`() =
        runTest {
            file.writeText("x".repeat(100_000))

            assertNull(files.write(uri, backup))
            assertEquals(BackupResult.Success(backup), files.read(uri))
        }

    /** Written by Audio Dev, as Swell Dev was called, before the rename: this is how profiles moved from one to the other. */
    @Test
    fun `a backup of the app under its first name can be imported`() =
        runTest {
            file.writeBytes(javaClass.getResource("/backups/audio-dev.json")!!.readBytes())

            val expected =
                Backup(
                    profiles =
                        listOf(
                            BackupProfile("Car", tunedAtFullStrength),
                            BackupProfile("Flat", ProcessingSettings()),
                        ),
                    bindings =
                        listOf(
                            BackupBinding(carScreen, "Car"),
                            BackupBinding(carAudio, "Car"),
                            BackupBinding(nameless, "Flat"),
                            BackupBinding(Connection.Wired, null),
                            BackupBinding(Connection.Speaker, "Car"),
                        ),
                    settings =
                        BackupSettings(
                            "Car",
                            AppSettings(true, Appearance(ThemeMode.Dark, false), false, isSpectrumNormalized = true),
                        ),
                )
            assertEquals(BackupResult.Success(expected), files.read(uri))
        }

    @Test
    fun `a file that cannot be opened is an error and no crash`() =
        runTest {
            assertEquals(BackupResult.Failure(BackupError.Unavailable), files.read(uri))
            assertEquals(BackupError.Unavailable, files.write(folder.root.resolve("none/backup.json").toUri(), backup))
            val gone = "content://org.example.gone/1".toUri()
            assertEquals(BackupResult.Failure(BackupError.Unavailable), files.read(gone))
            assertEquals(BackupError.Unavailable, files.write(gone, backup))
        }

    @Test
    fun `very large and binary files are refused`() =
        runTest {
            file.writeBytes(ByteArray(BackupFiles.MAX_BYTES + 1) { ' '.code.toByte() })
            assertEquals(BackupResult.Failure(BackupError.TooLarge(BackupFiles.MAX_BYTES)), files.read(uri))
            file.writeBytes(byteArrayOf(0x50, 0x4B, 3, 4, -1, -2))
            assertEquals(BackupResult.Failure(BackupError.NotABackup), files.read(uri))
        }

    @Test
    fun `a backup that could not be read again is not written`() =
        runTest {
            val long = tuned.copy(autoEq = tuned.autoEq.copy(reference = CurveReference("a".repeat(900_000))))
            val error = files.write(uri, Backup(List(10) { BackupProfile("$it", long) }))

            assertEquals(BackupError.TooLarge(BackupFiles.MAX_BYTES), error)
            assertTrue(!file.exists())
        }
}
