package org.iloni.swell.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSessionRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val sessions = listOf(AudioSession(97, "com.example.player"), AudioSession(41))

    private fun TestScope.store() =
        PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("a.preferences_pb") }

    @Test
    fun `sessions come back in their order`() =
        runTest {
            val store = store()

            DataStoreSessionRepository(store) { 7 }.save(sessions)

            assertEquals(sessions, DataStoreSessionRepository(store) { 7 }.load())
        }

    @Test
    fun `there are none at first`() =
        runTest {
            assertEquals(emptyList<AudioSession>(), DataStoreSessionRepository(store()) { 7 }.load())
        }

    @Test
    fun `sessions do not outlive a restart of the device`() =
        runTest {
            val store = store()

            DataStoreSessionRepository(store) { 7 }.save(sessions)

            assertEquals(emptyList<AudioSession>(), DataStoreSessionRepository(store) { 8 }.load())
        }

    @Test
    fun `without a boot count nothing is trusted`() =
        runTest {
            val store = store()

            DataStoreSessionRepository(store) { null }.save(sessions)

            assertEquals(emptyList<AudioSession>(), DataStoreSessionRepository(store) { null }.load())
        }

    @Test
    fun `what cannot be read counts as nothing`() =
        runTest {
            val store = store()
            val repository = DataStoreSessionRepository(store) { 7 }
            repository.save(sessions)

            for (broken in listOf("[{", """[{"id":0}]""", """{"id":5}""")) {
                store.edit { it[stringPreferencesKey("sessions")] = broken }
                assertEquals(broken, emptyList<AudioSession>(), repository.load())
            }
        }
}
