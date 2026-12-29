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

class GraphWidthTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Runs [block] as one run of the app, which ends with it. */
    private suspend fun TestScope.runApp(block: suspend (GraphWidth) -> Unit) {
        val process = CoroutineScope(coroutineContext + Job(coroutineContext.job))
        val store =
            PreferenceDataStoreFactory.create(scope = process) { folder.root.resolve("tune.preferences_pb") }
        block(GraphWidth(store, process))
        process.coroutineContext.job.cancelAndJoin()
    }

    @Test
    fun `it is side by side at first, and the choice is there after a restart`() =
        runTest {
            runApp {
                assertEquals(false, it.isWide.first { read -> read != null })
                it.setWide(true)
            }
            runApp {
                assertEquals(true, it.isWide.first { read -> read != null })
                it.setWide(false)
            }
            runApp { assertEquals(false, it.isWide.first { read -> read != null }) }
        }

    @Test
    fun `without the file it is side by side`() =
        runTest {
            val broken =
                object : DataStore<Preferences> {
                    override val data = flow<Preferences> { throw IOException("busy") }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        error("unused")
                }

            assertEquals(false, GraphWidth(broken, backgroundScope).isWide.first { it != null })
        }
}
