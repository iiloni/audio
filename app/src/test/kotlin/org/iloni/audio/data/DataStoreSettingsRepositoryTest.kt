package org.iloni.audio.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreSettingsRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `Legacy Mode is off until it is turned on, and can be turned off again`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("a.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)

            assertFalse(repository.settings.first().legacyMode)
            repository.setLegacyMode(true)
            assertTrue(repository.settings.first().legacyMode)
            assertTrue(DataStoreSettingsRepository(store).settings.first().legacyMode)
            repository.setLegacyMode(false)
            assertFalse(repository.settings.first().legacyMode)
        }

    @Test
    fun `settings that cannot be read are the defaults until they can`() =
        runTest {
            var reads = 0
            val store =
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> =
                        flow {
                            if (reads++ == 0) throw IOException("busy")
                            emit(preferencesOf(booleanPreferencesKey("legacy_mode") to true))
                        }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        error("unused")
                }

            val seen = DataStoreSettingsRepository(store).settings.take(2).toList()

            assertEquals(listOf(false, true), seen.map { it.legacyMode })
        }
}
