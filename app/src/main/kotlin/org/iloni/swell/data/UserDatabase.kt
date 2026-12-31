package org.iloni.swell.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import org.iloni.swell.dsp.ProcessingSettings

/*
 * The user's own data, apart from the AutoEq catalog, which is replaced as a whole. This is never dropped: each new version
 * needs a migration (docs/rules/app.md). Bypass has no row, and is null wherever a profile is named.
 */

@Entity(tableName = "profiles", indices = [Index("name", unique = true)])
internal data class ProfileRow(
    /** Never used again for another profile. */
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** The version of [StoredFormat] that [settings] are in. So a new module needs no migration. */
    val settingsVersion: Int,
    val settings: String,
)

/** Not a data class, so that printing one says nothing about the user's devices. */
@Entity(
    tableName = "bindings",
    foreignKeys = [
        ForeignKey(
            entity = ProfileRow::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("profileId")],
)
internal class BindingRow(
    /** [org.iloni.swell.routing.Connection.key] */
    @PrimaryKey val connection: String,
    val kind: ConnectionKind,
    val address: String?,
    val name: String?,
    val profileId: Long?,
)

/** The only row has what is chosen. A profile that is deleted leaves Bypass. */
@Entity(
    tableName = "selection",
    foreignKeys = [
        ForeignKey(
            entity = ProfileRow::class,
            parentColumns = ["id"],
            childColumns = ["defaultProfileId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ProfileRow::class,
            parentColumns = ["id"],
            childColumns = ["activeProfileId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("defaultProfileId"), Index("activeProfileId")],
)
internal data class SelectionRow(
    @PrimaryKey val id: Long,
    val defaultProfileId: Long?,
    val activeProfileId: Long?,
)

/** What the Shared EQ is set to, in the only row, or none until the user has changed it. */
@Entity(tableName = "shared_eq")
internal data class SharedEqRow(
    @PrimaryKey val id: Long = 0,
    /** The version of [StoredFormat] that [settings] are in. */
    val settingsVersion: Int,
    val settings: String,
)

@Dao
internal interface UserDao {
    @Query("SELECT * FROM profiles")
    suspend fun profiles(): List<ProfileRow>

    @Query("SELECT id FROM profiles WHERE id = :id")
    suspend fun existing(id: Long): Long?

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun profile(id: Long): ProfileRow?

    @Insert
    suspend fun insert(profile: ProfileRow): Long

    @Query("UPDATE profiles SET name = :name WHERE id = :id")
    suspend fun rename(
        id: Long,
        name: String,
    )

    @Query("UPDATE profiles SET settingsVersion = :version, settings = :settings WHERE id = :id")
    suspend fun update(
        id: Long,
        version: Int,
        settings: String,
    )

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM bindings ORDER BY connection")
    suspend fun bindings(): List<BindingRow>

    @Upsert
    suspend fun bind(binding: BindingRow)

    @Query("DELETE FROM bindings WHERE connection = :connection")
    suspend fun unbind(connection: String)

    @Query("SELECT * FROM selection")
    suspend fun selection(): SelectionRow

    @Query("UPDATE selection SET defaultProfileId = :id")
    suspend fun setDefault(id: Long?)

    @Query("UPDATE selection SET activeProfileId = :id")
    suspend fun setActive(id: Long?)

    @Query("SELECT * FROM shared_eq")
    suspend fun sharedEq(): SharedEqRow?

    @Upsert
    suspend fun setSharedEq(row: SharedEqRow)
}

@Database(
    entities = [ProfileRow::class, BindingRow::class, SelectionRow::class, SharedEqRow::class],
    version = UserDatabase.VERSION,
    autoMigrations = [
        // The Shared EQ, whose table begins empty.
        AutoMigration(from = 1, to = 2),
    ],
)
internal abstract class UserDatabase : RoomDatabase() {
    abstract fun dao(): UserDao

    companion object {
        const val VERSION = 2
        const val FILE = "user.db"

        /** [firstProfile] is the name of the one that a new installation starts with. */
        fun open(
            context: Context,
            firstProfile: String,
        ): UserDatabase =
            Room
                .databaseBuilder(context, UserDatabase::class.java, FILE)
                .addCallback(FirstProfile(firstProfile))
                .build()
    }

    /** One profile that changes nothing yet, active and the default, so that the first thing the user tunes is heard. */
    private class FirstProfile(
        private val name: String,
    ) : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            val format = StoredFormat()
            db.execSQL(
                "INSERT INTO profiles (id, name, settingsVersion, settings) VALUES (1, ?, ?, ?)",
                arrayOf<Any>(name, format.version, format.encode(ProcessingSettings())),
            )
            db.execSQL("INSERT INTO selection (id, defaultProfileId, activeProfileId) VALUES (0, 1, 1)")
        }
    }
}
