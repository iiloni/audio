package org.iloni.swell.updates

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/** The whole way from GitHub to Android's installer, on a fake GitHub. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val apk = ByteArray(250_000) { (it % 251).toByte() }
    private val gitHub = FakeGitHub()
    private val packages = FakePackages()
    private val stored = InMemory()
    private val store = UpdateStore(stored)
    private val directory by lazy { File(folder.root, "updates") }
    private var now = 1_800_000_000_000

    private class InMemory : DataStore<Preferences> {
        val value = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = value

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
            transform(value.value).also { value.value = it }
    }

    private fun TestScope.updater(
        isSupported: Boolean = true,
        store: UpdateStore = this@AppUpdaterTest.store,
    ): AppUpdater {
        // Two, as on a device: work that goes to the other one lets a command in between.
        val dispatcher = StandardTestDispatcher(testScheduler)
        val io = StandardTestDispatcher(testScheduler)
        return AppUpdater(isSupported, directory, gitHub.client, packages, store, this, dispatcher, io) { now }
    }

    private fun TestScope.open(updater: AppUpdater): UpdateState {
        updater.checkIfDue()
        advanceUntilIdle()
        return updater.state.value
    }

    private fun TestScope.check(updater: AppUpdater): UpdateState {
        updater.check()
        advanceUntilIdle()
        return updater.state.value
    }

    private fun TestScope.download(updater: AppUpdater): UpdateState {
        updater.download()
        advanceUntilIdle()
        return updater.state.value
    }

    private fun pass(time: Duration) {
        now += time.inWholeMilliseconds
    }

    private fun looks() = gitHub.urls.count { it == ReleaseAddress.LATEST.url }

    private fun files() = directory.listFiles().orEmpty().toList()

    @Test
    fun `Audio Dev never goes online`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater(isSupported = false)

            open(updater)
            check(updater)
            download(updater)

            assertEquals(UpdateState.Unsupported, updater.state.value)
            assertTrue(gitHub.requests.isEmpty())
        }

    @Test
    fun `an update is found, downloaded, checked and given to the installer`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()

            val update = (check(updater) as UpdateState.Available).update
            assertEquals(VERSION, update.release.version)
            assertEquals(
                "Something new",
                update.notes
                    ?.sections
                    ?.single()
                    ?.changes
                    ?.single()
                    ?.text,
            )

            val seen = mutableListOf<UpdateState>()
            gitHub.onRead = { seen += updater.state.value }
            val ready = download(updater) as UpdateState.Ready
            assertArrayEquals(apk, ready.apk.readBytes())
            assertEquals(listOf(ready.apk), files())
            assertEquals(listOf(ready.apk), packages.inspected)
            val progress = seen.filterIsInstance<UpdateState.Downloading>().map { it.bytes }.distinct()
            assertTrue("${progress.size}", progress.size in 50..101)
            assertEquals(progress.sorted(), progress)

            val installed = mutableListOf<File>()
            updater.install { installed.add(it) }
            assertEquals(listOf(ready.apk), installed)
            assertEquals(ready, updater.state.value)
        }

    @Test
    fun `without any release it says so`() =
        runTest {
            val updater = updater()

            assertEquals(UpdateState.Failed(UpdateProblem.NoRelease), check(updater))
            assertEquals(listOf(ReleaseAddress.LATEST.url), gitHub.urls)
            assertEquals(now, store.memory.first().checkedAt)
        }

    @Test
    fun `the same or an older version is no update, and costs no further request`() =
        runTest {
            gitHub.publish(apk, description(apk, versionCode = 1_300_000_004))
            val updater = updater()

            assertEquals(UpdateState.UpToDate, check(updater))
            assertFalse(gitHub.urls.any { "api.github.com" in it })
        }

    @Test
    fun `a release with another key is not offered`() =
        runTest {
            gitHub.publish(apk, description(apk, key = OTHER_KEY))

            assertEquals(UpdateState.Failed(UpdateProblem.WrongKey), check(updater()))
        }

    @Test
    fun `the limit of GitHub's API only costs the release notes`() =
        runTest {
            gitHub.publish(apk)
            gitHub.answers[ReleaseAddress.notes(VERSION).url] = Answer(status = 403)

            assertNull((check(updater()) as UpdateState.Available).update.notes)
        }

    @Test
    fun `a limit on everything is said, and it does not ask again on the same day`() =
        runTest {
            gitHub.answers[ReleaseAddress.LATEST.url] = Answer(status = 429)
            val updater = updater()

            assertEquals(UpdateState.Failed(UpdateProblem.RateLimited), open(updater))
            pass(2.hours)
            open(updater)
            assertEquals(1, looks())
        }

    @Test
    fun `it looks once a day, for as long as the process lives and after`() =
        runTest {
            gitHub.publish(apk, description(apk, versionCode = 1_300_000_005))
            val updater = updater()

            open(updater)
            open(updater)
            pass(23.hours)
            open(updater)
            open(updater())
            assertEquals(1, looks())

            pass(1.hours)
            open(updater)
            assertEquals(2, looks())

            // The clock was set back.
            pass((-30).days)
            open(updater)
            assertEquals(3, looks())
        }

    @Test
    fun `without a connection it tries again after an hour`() =
        runTest {
            gitHub.answers[ReleaseAddress.LATEST.url] = Answer(FakeConnection.OFFLINE)
            val updater = updater()

            assertEquals(UpdateState.Failed(UpdateProblem.Network), open(updater))
            assertNull(store.memory.first().checkedAt)
            pass(59.minutes)
            open(updater)
            assertEquals(1, looks())
            pass(1.minutes)
            open(updater)
            assertEquals(2, looks())
        }

    @Test
    fun `turned off, or while that cannot be read, it only looks when asked`() =
        runTest {
            gitHub.publish(apk)
            val unreadable =
                object : DataStore<Preferences> {
                    override val data = flow<Preferences> { throw IOException("busy") }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        throw IOException("busy")
                }
            store.setDaily(false)
            assertEquals(UpdateState.Idle, open(updater()))
            assertEquals(UpdateState.Idle, open(updater(store = UpdateStore(unreadable))))
            assertTrue(gitHub.requests.isEmpty())

            assertTrue(check(updater()) is UpdateState.Available)
            assertTrue(check(updater(store = UpdateStore(unreadable))) is UpdateState.Available)
        }

    @Test
    fun `each version is announced once`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()

            open(updater)
            assertEquals(
                VERSION,
                updater.announcement.value
                    ?.release
                    ?.version,
            )
            updater.announced()
            advanceUntilIdle()
            assertNull(updater.announcement.value)

            pass(1.days)
            assertTrue(open(updater) is UpdateState.Available)
            assertNull(updater.announcement.value)

            gitHub.publish(apk, description(apk, versionCode = 1_300_000_013))
            pass(1.days)
            open(updater)
            assertEquals(
                1_300_000_013L,
                updater.announcement.value
                    ?.release
                    ?.versionCode,
            )
        }

    @Test
    fun `what the user has found themselves is not announced`() =
        runTest {
            gitHub.publish(apk)
            check(updater())

            pass(1.days)
            val later = updater()
            assertTrue(open(later) is UpdateState.Available)
            assertNull(later.announcement.value)
        }

    @Test
    fun `an update that was found is still there if the next look fails`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            val found = open(updater)

            gitHub.answers[ReleaseAddress.LATEST.url] = Answer(FakeConnection.OFFLINE)
            pass(1.days)
            assertEquals(found, open(updater))
            assertEquals(UpdateState.Failed(UpdateProblem.Network), check(updater))
        }

    @Test
    fun `a damaged, larger, shorter or lost download is deleted and can be tried again`() =
        runTest {
            gitHub.publish(apk)
            mapOf(
                Answer(body = apk.copyOf().also { it[7]++ }) to UpdateProblem.Damaged,
                Answer(body = apk + 1) to UpdateProblem.Damaged,
                Answer(body = apk.copyOf(1000)) to UpdateProblem.Damaged,
                Answer(body = apk.copyOf(1000), isCutOff = true) to UpdateProblem.Network,
                Answer(status = 503) to UpdateProblem.Network,
            ).forEach { (answer, problem) ->
                val updater = updater()
                val update = (check(updater) as UpdateState.Available).update
                gitHub.serveApk(answer)

                assertEquals(UpdateState.Failed(problem, update, isDownload = true), download(updater))
                assertEquals(emptyList<File>(), files())
                assertTrue("Android was given it", packages.inspected.isEmpty())

                gitHub.serveApk(Answer(body = apk))
                assertTrue(download(updater) is UpdateState.Ready)
                packages.inspected.clear()
            }
        }

    @Test
    fun `a checksum file that is about something else stops it`() =
        runTest {
            listOf(
                "${digestOf(byteArrayOf(1))}  swell-0.2.0.apk\n",
                "${digestOf(apk)}  swell-0.1.0.apk\n",
                "${digestOf(apk)}\n",
                "",
            ).forEach {
                gitHub.publish(apk, checksum = it)
                val updater = updater()
                check(updater)

                assertEquals(it, UpdateState.Failed(UpdateProblem.BadRelease, isDownload = true), download(updater))
                assertEquals(emptyList<File>(), files())
            }
        }

    @Test
    fun `an APK that is not the newer version of this app with its key is deleted`() =
        runTest {
            gitHub.publish(apk)
            val right = checkNotNull(packages.downloaded)
            mapOf(
                null to UpdateProblem.BadRelease,
                right.copy(applicationId = "org.iloni.fetch") to UpdateProblem.WrongApp,
                right.copy(versionName = "0.3.0") to UpdateProblem.WrongVersion,
                right.copy(versionCode = 1_300_000_013) to UpdateProblem.WrongVersion,
                right.copy(signers = setOf(OTHER_KEY)) to UpdateProblem.WrongKey,
                right.copy(signers = setOf(OUR_KEY, OTHER_KEY)) to UpdateProblem.WrongKey,
                right.copy(signers = emptySet()) to UpdateProblem.WrongKey,
            ).forEach { (downloaded, problem) ->
                val updater = updater()
                check(updater)
                packages.downloaded = downloaded

                assertEquals("$downloaded", UpdateState.Failed(problem, isDownload = true), download(updater))
                assertEquals(emptyList<File>(), files())
            }
        }

    @Test
    fun `it is no update if the app was updated another way meanwhile`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            check(updater)
            packages.installed = packages.installed.copy(versionCode = 1_300_000_012)

            assertEquals(UpdateState.Failed(UpdateProblem.WrongVersion, isDownload = true), download(updater))
        }

    @Test
    fun `cancelling deletes the file and offers the update again`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            val available = check(updater)

            gitHub.onRead = { updater.cancel() }
            download(updater)
            gitHub.onRead = {}
            assertEquals(available, updater.state.value)
            assertEquals(emptyList<File>(), files())

            assertTrue(download(updater) is UpdateState.Ready)
            assertEquals(1, files().size)
        }

    @Test
    fun `cancelling stops what is on its way`() =
        runBlocking {
            gitHub.publish(apk)
            val updater = AppUpdater(true, directory, gitHub.client, packages, store, this)
            updater.check().join()
            var reads = 0
            gitHub.onRead = {
                val now = updater.state.value
                if (now is UpdateState.Downloading && now.bytes > 0) {
                    runBlocking { updater.cancel().join() }
                }
                reads++
            }

            updater.download().join()

            assertTrue("$reads", reads in 1..20)
            assertTrue(updater.state.value is UpdateState.Available)
            assertEquals(emptyList<File>(), files())
        }

    @Test
    fun `a cancelled request that fails later changes nothing`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            val available = check(updater)
            gitHub.serveApk(Answer(body = apk.copyOf(1000), isCutOff = true))
            gitHub.onRead = { updater.cancel() }

            assertEquals(available, download(updater))
            assertEquals(emptyList<File>(), files())
        }

    @Test
    fun `an update that was found outlives the process, without another look`() =
        runTest {
            gitHub.publish(apk)
            val found = open(updater())

            val next = updater()
            assertEquals(found, open(next))
            // The dialog may not have had its moment.
            assertEquals(found.update, next.announcement.value)
            next.announced()
            advanceUntilIdle()
            val third = updater()
            assertEquals(found, open(third))
            assertNull(third.announcement.value)
            assertEquals(1, looks())

            packages.installed = packages.installed.copy(versionCode = 1_300_000_012)
            assertEquals(UpdateState.Idle, open(updater()))
        }

    @Test
    fun `the daily check replaces a download that waits only with a newer version`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            check(updater)
            val ready = download(updater)

            pass(1.days)
            assertEquals(ready, open(updater))
            gitHub.answers[ReleaseAddress.LATEST.url] = Answer(FakeConnection.OFFLINE)
            pass(1.days)
            assertEquals(ready, open(updater))
            assertEquals(1, files().size)

            gitHub.publish(apk, description(apk, versionCode = 1_300_000_013))
            pass(1.days)
            assertEquals(1_300_000_013L, (open(updater) as UpdateState.Available).update.release.versionCode)
            assertEquals(emptyList<File>(), files())
        }

    @Test
    fun `the daily check hides nothing, and leaves a download alone that is started meanwhile`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            val available = check(updater)
            pass(1.days)
            val seen = mutableSetOf<UpdateState>()
            gitHub.onRead = {
                seen += updater.state.value
                gitHub.onRead = {}
                updater.download()
            }

            assertTrue(open(updater) is UpdateState.Ready)
            assertEquals(setOf(available), seen)
        }

    @Test
    fun `an earlier process's downloads are removed when the app is opened`() =
        runTest {
            directory.mkdirs()
            File(directory, "1-swell-0.1.0.apk").writeText("left over")
            store.setDaily(false)

            open(updater())

            assertEquals(emptyList<File>(), files())
        }

    @Test
    fun `an installer that does not open, or a file that is gone, is said`() =
        runTest {
            gitHub.publish(apk)
            val updater = updater()
            check(updater)
            val ready = download(updater) as UpdateState.Ready

            updater.install { false }
            assertEquals(ready.copy(isRefused = true), updater.state.value)
            updater.install { true }
            assertEquals(ready, updater.state.value)

            ready.apk.delete()
            updater.install { error("There is nothing to install") }
            assertEquals(UpdateState.Failed(UpdateProblem.Storage, ready.update), updater.state.value)
            assertTrue(download(updater) is UpdateState.Ready)
        }

    @Test
    fun `an unexpected error does not end the app`() =
        runTest {
            gitHub.publish(apk)
            gitHub.onRead = { throw SecurityException("missing INTERNET permission?") }

            assertEquals(UpdateState.Failed(UpdateProblem.BadRelease), check(updater()))
        }
}
