package org.iloni.swell.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.iloni.swell.diagnostics.Conflict
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class DismissedBannersTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class ReadOnly(
        override val data: Flow<Preferences>,
    ) : DataStore<Preferences> {
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) = error("unused")
    }

    @Test
    fun `each banner is dismissed by itself and for good`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("b.preferences_pb") }

            assertEquals(emptySet<Conflict>(), DismissedBanners(store).dismissed.first())
            DismissedBanners(store).dismiss(Conflict.SamsungEffects)
            DismissedBanners(store).dismiss(Conflict.Battery)

            assertEquals(
                setOf(Conflict.Battery, Conflict.SamsungEffects),
                DismissedBanners(store).dismissed.first(),
            )
        }

    @Test
    fun `a banner of another version is ignored`() =
        runTest {
            val stored = preferencesOf(stringSetPreferencesKey("dismissed") to setOf("Battery", "SomethingElse"))

            assertEquals(setOf(Conflict.Battery), DismissedBanners(ReadOnly(flowOf(stored))).dismissed.first())
        }

    @Test
    fun `without the file every banner is shown`() =
        runTest {
            val broken = ReadOnly(flow { throw IOException("busy") })

            assertEquals(emptySet<Conflict>(), DismissedBanners(broken).dismissed.first())
        }
}
