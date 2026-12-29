package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class GraphSpanTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Runs [block] as one run of the app, which ends with it. */
    private suspend fun TestScope.runApp(block: suspend (GraphSpan) -> Unit) {
        val process = CoroutineScope(coroutineContext + Job(coroutineContext.job))
        val store =
            PreferenceDataStoreFactory.create(scope = process) { folder.root.resolve("tune.preferences_pb") }
        block(GraphSpan(store, process))
        process.coroutineContext.job.cancelAndJoin()
    }

    @Test
    fun `it is 18 dB at first, and the choice is there after a restart`() =
        runTest {
            runApp {
                assertEquals(18, it.db.first { read -> read != null })
                it.set(24)
            }
            runApp {
                assertEquals(24, it.db.first { read -> read != null })
                it.set(12)
            }
            runApp { assertEquals(12, it.db.first { read -> read != null }) }
        }

    @Test
    fun `without the file it is 18 dB`() =
        runTest {
            val broken =
                object : DataStore<Preferences> {
                    override val data = flow<Preferences> { throw IOException("busy") }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        error("unused")
                }

            assertEquals(18, GraphSpan(broken, backgroundScope).db.first { it != null })
        }

    @Test
    fun `it goes through all choices and begins again`() {
        assertEquals(listOf(24, 12, 18), generateSequence(24) { GraphSpan.after(it) }.take(3).toList())
    }
}
