package org.iloni.audio.updates

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

/**
 * Finds, downloads and checks updates of the app itself (docs/decisions/0004-self-updater.md), and leaves installing them to
 * Android. Nothing reaches the installer that is not the published file, for this app, newer and signed with the same key. What
 * fails a check or is cancelled is deleted.
 *
 * It knows nothing of the processing, and must not: an update ends the process, and the service comes back by itself
 * afterwards only if the setting is still on.
 *
 * @param isSupported false on Audio Dev, where it never does anything.
 */
class AppUpdater(
    private val isSupported: Boolean,
    /** Its own, and emptied. The installer reads from it, through the file provider. */
    private val directory: File,
    private val client: UpdateClient,
    private val packages: PackageInspector,
    val store: UpdateStore,
    scope: CoroutineScope,
    /** Runs one thing at a time, so that every step finds the state as the last one left it. */
    dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val scope = scope + dispatcher
    private val mutableState = MutableStateFlow(if (isSupported) UpdateState.Idle else UpdateState.Unsupported)
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    private val mutableAnnouncement = MutableStateFlow<AvailableUpdate?>(null)

    /** A version that the user has not been told about yet. Call [announced] once they have. */
    val announcement: StateFlow<AvailableUpdate?> = mutableAnnouncement.asStateFlow()

    private var triedAt: Long? = null
    private var download: Job? = null
    private var downloads = 0
    private val cleaning = Mutex()
    private var isClean = false

    /**
     * For every time the app is opened, as its process can live for weeks. Looks if the last answer is a day old and the user has
     * not turned that off. Without a connection it tries again when the app is opened an hour later or more.
     */
    fun checkIfDue(): Job =
        scope.launch {
            if (!isSupported) return@launch
            removeLeftOvers()
            val memory = store.memory.first()
            val now = clock()
            val hasAnswer = memory.checkedAt.isWithin(1.days.inWholeMilliseconds, now)
            val hasTried = triedAt.isWithin(1.hours.inWholeMilliseconds, now)
            if (memory.isDaily && !hasAnswer && !hasTried) look(isAskedByUser = false)
        }

    /** Looks now, unless it is busy or has an update ready. */
    fun check(): Job = scope.launch { look(isAskedByUser = true) }

    /** Not if the time lies ahead, as it does after the clock was set back. */
    private fun Long?.isWithin(
        millis: Long,
        now: Long,
    ) = this != null && now - this in 0 until millis

    private suspend fun look(isAskedByUser: Boolean) {
        val before = state.value
        when (before) {
            UpdateState.Unsupported, UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Verifying,
            is UpdateState.Ready,
            -> return

            UpdateState.Idle, UpdateState.UpToDate, is UpdateState.Available, is UpdateState.Failed -> Unit
        }
        mutableState.value = UpdateState.Checking
        triedAt = clock()
        val found =
            orProblem(ifUnexpected = UpdateProblem.BadRelease) {
                withContext(io) { findUpdate() }?.let(UpdateState::Available) ?: UpdateState.UpToDate
            }
        // Whatever GitHub has answered, asking again soon would bring the same.
        if ((found as? UpdateState.Failed)?.problem != UpdateProblem.Network) remember { checked(clock()) }
        found.update?.let { update ->
            val code = update.release.versionCode
            if (isAskedByUser) {
                remember { announced(code) }
            } else if (code > store.memory.first().announcedCode) {
                mutableAnnouncement.value = update
            }
        }
        // An update that was found is still there if the daily look fails later on.
        val isKept = !isAskedByUser && found is UpdateState.Failed && before.update != null
        mutableState.value = if (isKept) before else found
    }

    private fun findUpdate(): AvailableUpdate? {
        val installed = packages.installed()
        val release = Release.parse(client.text(ReleaseAddress.LATEST, MAX_DESCRIPTION_BYTES), installed.applicationId)
        if (!release.updates(installed)) return null
        val notes =
            try {
                ReleaseNotes.ofAnswer(client.text(ReleaseAddress.notes(release.version), MAX_NOTES_BYTES))
            } catch (e: UpdateException) {
                // The API has a limit for each address. An update without notes is better than none.
                Log.w(TAG, "No release notes: ${e.message}")
                null
            }
        return AvailableUpdate(release, notes)
    }

    /** The user has seen [announcement], and is not told again. */
    fun announced(): Job =
        scope.launch {
            val update = mutableAnnouncement.value ?: return@launch
            mutableAnnouncement.value = null
            remember { announced(update.release.versionCode) }
        }

    /** Downloads and checks the update that is available, or whose download has failed. */
    fun download(): Job =
        scope.launch {
            val before = state.value
            val update = (before as? UpdateState.Available ?: before as? UpdateState.Failed)?.update ?: return@launch
            download = currentCoroutineContext().job
            mutableState.value = UpdateState.Downloading(update, bytes = 0)
            // One that was cancelled can still be writing for a moment, so each has a file of its own.
            val apk = File(directory, "${++downloads}-${update.release.apkName}")
            var result: UpdateState? = null
            try {
                result =
                    orProblem(ifUnexpected = UpdateProblem.Storage) {
                        removeLeftOvers()
                        val checksum = withContext(io) { fetch(update, apk) }
                        mutableState.value = UpdateState.Verifying(update)
                        withContext(io) { verify(update.release, apk, checksum) }
                        UpdateState.Ready(update, apk)
                    }
            } finally {
                if (result !is UpdateState.Ready) withContext(NonCancellable + io) { apk.delete() }
            }
            mutableState.value =
                if (result is UpdateState.Failed && result.problem in WORTH_ANOTHER_TRY) {
                    result.copy(update = update)
                } else {
                    result
                }
        }

    /** The content of the checksum file, once [apk] is there. */
    private suspend fun fetch(
        update: AvailableUpdate,
        apk: File,
    ): String {
        val release = update.release
        directory.mkdirs()
        val checksum = client.text(ReleaseAddress.checksum(release.version), MAX_CHECKSUM_BYTES)
        val job = currentCoroutineContext()
        var shown = 0L
        client.download(ReleaseAddress.apk(release.version), apk, release.apkSize) { bytes ->
            job.ensureActive()
            if (bytes - shown >= release.apkSize / PROGRESS_STEPS) {
                shown = bytes
                // Not once it was cancelled.
                mutableState.update {
                    if (it is UpdateState.Downloading) {
                        UpdateState.Downloading(
                            update,
                            bytes,
                        )
                    } else {
                        it
                    }
                }
            }
        }
        return checksum
    }

    private fun verify(
        release: Release,
        apk: File,
        checksum: String,
    ) {
        // First, so that Android is never given a file to read that nobody has published.
        release.verifyFile(apk, checksum)
        release.verifyPackage(packages.inspect(apk), packages.installed())
    }

    /** Stops the download, which can be started again. */
    fun cancel(): Job =
        scope.launch {
            val now = state.value
            val update = (now as? UpdateState.Downloading ?: now as? UpdateState.Verifying)?.update ?: return@launch
            download?.cancel()
            mutableState.value = UpdateState.Available(update)
        }

    /** Gives the checked APK to [open], which returns whether Android's installer has it. For the main thread. */
    fun install(open: (apk: File) -> Boolean) {
        val ready = state.value as? UpdateState.Ready ?: return
        val next =
            if (ready.apk.length() == ready.update.release.apkSize) {
                ready.copy(isRefused = !open(ready.apk))
            } else {
                // Android may empty the cache at any time.
                UpdateState.Failed(UpdateProblem.Storage, ready.update)
            }
        mutableState.compareAndSet(ready, next)
    }

    private suspend fun orProblem(
        ifUnexpected: UpdateProblem,
        action: suspend () -> UpdateState,
    ): UpdateState =
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: UpdateException) {
            Log.w(TAG, "${e.problem}: ${e.message}", e.cause)
            UpdateState.Failed(e.problem)
        } catch (
            // Whatever it is, an update must never end the app, and the sound with it.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Log.w(TAG, "$ifUnexpected, by an unexpected error", e)
            UpdateState.Failed(ifUnexpected)
        }

    /** What an earlier process has downloaded, once, and before this one downloads anything. */
    private suspend fun removeLeftOvers() =
        cleaning.withLock {
            if (!isClean) withContext(io) { directory.deleteRecursively() }
            isClean = true
        }

    private suspend fun remember(change: suspend UpdateStore.() -> Unit) =
        try {
            store.change()
        } catch (e: IOException) {
            Log.w(TAG, "Not stored, so it is forgotten when the app ends", e)
        }

    companion object {
        /** In the cache. `res/xml/update_files.xml` has the same name. */
        const val DIRECTORY = "updates"

        private const val TAG = "AppUpdater"
        private const val MAX_DESCRIPTION_BYTES = 64 * 1024
        private const val MAX_NOTES_BYTES = 1024 * 1024
        private const val MAX_CHECKSUM_BYTES = 1024
        private const val PROGRESS_STEPS = 100

        /** Any other problem is one of the release, and downloading that again would not help. */
        private val WORTH_ANOTHER_TRY =
            setOf(UpdateProblem.Network, UpdateProblem.RateLimited, UpdateProblem.Damaged, UpdateProblem.Storage)
    }
}
