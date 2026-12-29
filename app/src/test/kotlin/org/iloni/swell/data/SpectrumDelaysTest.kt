package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SpectrumDelaysTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Runs [block] as one run of the app, which ends with it. The file is the one that the graph's width is in. */
    private suspend fun TestScope.runApp(block: suspend (SpectrumDelays, GraphWidth) -> Unit) {
        val process = CoroutineScope(coroutineContext + Job(coroutineContext.job))
        val store =
            PreferenceDataStoreFactory.create(scope = process) { folder.root.resolve("tune.preferences_pb") }
        block(SpectrumDelays(store, process), GraphWidth(store, process))
        process.coroutineContext.job.cancelAndJoin()
    }

    @Test
    fun `each output has its own after a restart, beside the graph's width`() =
        runTest {
            runApp { delays, width ->
                width.setWide(true)
                delays.change(HEADPHONES, 180)
                delays.change("speaker", 20)
                delays.save()
                delays.change("speaker", 0)
                delays.save()
            }
            runApp { delays, width ->
                val stored = delays.byOutput.first { it.isNotEmpty() }
                assertEquals(mapOf(HEADPHONES to 180, "speaker" to 0), stored)
                assertEquals(true, width.isWide.first { it != null })
            }
        }

    @Test
    fun `a change counts before it is stored, and only within the range`() =
        runTest {
            val store = FakePreferences()
            val delays = SpectrumDelays(store, backgroundScope)
            delays.change(HEADPHONES, 9_000)
            runCurrent()

            assertEquals(mapOf(HEADPHONES to 500), delays.byOutput.value)
            assertTrue(
                store.data.value
                    .asMap()
                    .isEmpty(),
            )
        }

    @Test
    fun `what storage refuses does not stay`() =
        runTest {
            val full =
                object : DataStore<Preferences> {
                    override val data = flowOf(emptyPreferences())

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        throw IOException("full")
                }
            val delays = SpectrumDelays(full, backgroundScope)
            delays.change(HEADPHONES, 100)
            val refusal = runCatching { delays.save() }.exceptionOrNull()
            runCurrent()

            assertTrue("$refusal", refusal is IOException)
            assertEquals(emptyMap<String, Int>(), delays.byOutput.value)
        }

    private companion object {
        const val HEADPHONES = "bluetooth:AA:BB:CC:00:11:22"
    }
}
