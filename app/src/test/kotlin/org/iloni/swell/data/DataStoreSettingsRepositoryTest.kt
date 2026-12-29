package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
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
    fun `the spectrum shows the real level until it is told otherwise`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("d.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)

            assertFalse(repository.settings.first().isSpectrumNormalized)
            repository.setSpectrumNormalized(true)
            assertTrue(DataStoreSettingsRepository(store).settings.first().isSpectrumNormalized)
        }

    @Test
    fun `the processing is off until it is turned on, and that and the last profile are stored`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("c.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)

            assertEquals(AppSettings(isProcessingOn = false, lastProfile = null), repository.settings.first())
            repository.setProcessingOn(true)
            repository.setLastProfile(ProfileId(4))
            assertEquals(
                AppSettings(isProcessingOn = true, lastProfile = ProfileId(4)),
                DataStoreSettingsRepository(store).settings.first(),
            )
        }

    @Test
    fun `the output chooses the profile until that is turned off, and the choice is stored`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("d.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)

            assertTrue(repository.settings.first().isAutoSwitchOn)
            repository.setAutoSwitchOn(false)
            assertFalse(DataStoreSettingsRepository(store).settings.first().isAutoSwitchOn)
        }

    @Test
    fun `the last output is kept for the next process`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("e.preferences_pb") }

            assertEquals(null, DataStoreLastOutputRepository(store).load())
            DataStoreLastOutputRepository(store).save("wired")
            assertEquals("wired", DataStoreLastOutputRepository(store).load())
        }

    @Test
    fun `all settings of a backup can be replaced at once, and the processing stays as it is`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("all.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)
            repository.setProcessingOn(true)
            repository.setLastProfile(ProfileId(4))
            val settings =
                AppSettings(
                    legacyMode = true,
                    appearance = Appearance(ThemeMode.Light, useDynamicColor = false),
                    isAutoSwitchOn = false,
                    isSpectrumNormalized = true,
                )

            repository.replaceAll(settings)

            assertEquals(
                settings.copy(isProcessingOn = true, lastProfile = ProfileId(4)),
                DataStoreSettingsRepository(store).settings.first(),
            )
        }

    @Test
    fun `the look follows the device and the wallpaper until it is chosen, and the choice is stored`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                ) { folder.root.resolve("b.preferences_pb") }
            val repository = DataStoreSettingsRepository(store)

            assertEquals(Appearance(ThemeMode.System, useDynamicColor = true), repository.settings.first().appearance)
            repository.setThemeMode(ThemeMode.Dark)
            repository.setUseDynamicColor(false)
            assertEquals(
                AppSettings(appearance = Appearance(ThemeMode.Dark, useDynamicColor = false)),
                DataStoreSettingsRepository(store).settings.first(),
            )
        }

    @Test
    fun `a stored theme that this version does not know is the default`() =
        runTest {
            val unknown = preferencesOf(stringPreferencesKey("theme_mode") to "Sepia")
            val settings = DataStoreSettingsRepository(storeReading({ emit(unknown) })).settings.first()

            assertEquals(ThemeMode.System, settings.appearance.themeMode)
        }

    /** A store whose reads do these one after the other, and then nothing more. */
    private fun storeReading(vararg reads: suspend FlowCollector<Preferences>.() -> Unit) =
        object : DataStore<Preferences> {
            private val next = reads.iterator()
            override val data: Flow<Preferences> = flow { if (next.hasNext()) next.next()() }

            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = error("unused")
        }

    private val on = preferencesOf(booleanPreferencesKey("legacy_mode") to true)
    private val fail: suspend FlowCollector<Preferences>.() -> Unit = { throw IOException("busy") }

    private suspend fun seen(store: DataStore<Preferences>) =
        DataStoreSettingsRepository(store).settings.toList().map { it.legacyMode }

    @Test
    fun `a read that fails for a moment does not look like Legacy Mode being off`() =
        runTest {
            assertEquals(listOf(true), seen(storeReading(fail, fail, { emit(on) })))
        }

    @Test
    fun `settings that stay unreadable are the defaults until they can be read`() =
        runTest {
            val store = storeReading(fail, fail, fail, fail, fail, { emit(on) })

            assertEquals(
                listOf(AppSettings(isRead = false), AppSettings(legacyMode = true)),
                DataStoreSettingsRepository(store).settings.toList(),
            )
        }

    @Test
    fun `known settings stay when a later read fails`() =
        runTest {
            val failLater: suspend FlowCollector<Preferences>.() -> Unit = {
                emit(on)
                throw IOException("busy")
            }

            assertEquals(listOf(true), seen(storeReading(failLater, fail, fail, fail, fail)))
        }
}
