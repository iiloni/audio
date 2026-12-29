package org.iloni.swell.autoeq

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

/*
 * The catalog's own database, apart from the user's data: it is read-only and replaced as a whole.
 * tools/autoeq-sync fills it from the exported schema, so what the columns hold is described here for both.
 */

@Entity(tableName = "sources")
internal data class SourceRow(
    @PrimaryKey val id: Long,
    val name: String,
    val rig: String?,
)

/** The ids are in the order in which entries are listed: recommended ones first, then by name and source. */
@Entity(tableName = "entries")
internal data class EntryRow(
    @PrimaryKey val id: Long,
    val name: String,
    val sourceId: Long,
    val type: HeadphoneType,
    val recommended: Boolean,
)

/** Apart from the entries, so that listing those does not read all curves. */
@Entity(tableName = "curves")
internal class CurveRow(
    @PrimaryKey val entryId: Long,
    /** At each of the snapshot's frequencies, as little-endian 16-bit integers. */
    val gainsTenthsDb: ByteArray,
)

/** The words by which an entry is found (see [SearchTerms]). The row id is the entry's. */
@Fts4(matchInfo = FtsOptions.MatchInfo.FTS3)
@Entity(tableName = "search")
internal data class SearchRow(
    @PrimaryKey @ColumnInfo(name = "rowid") val id: Long,
    val name: String,
    /** Its source, rig and type. */
    val details: String,
)

/** The only row says what the catalog was made from. */
@Entity(tableName = "snapshot")
internal class SnapshotRow(
    @PrimaryKey val id: Long,
    val upstreamCommit: String,
    /** The day of that commit, as in 2025-07-20. */
    val upstreamDate: String,
    /** Those that all curves share, as little-endian 16-bit integers. */
    val frequenciesHz: ByteArray,
)

internal class CurveBlobs(
    val frequenciesHz: ByteArray,
    val gainsTenthsDb: ByteArray,
)

@Dao
internal interface AutoEqDao {
    @Query(
        """
        SELECT entries.id, entries.name, sources.name AS source, sources.rig, entries.type, entries.recommended
        FROM entries JOIN sources ON sources.id = entries.sourceId
        WHERE (:type IS NULL OR entries.type = :type)
            AND (:source IS NULL OR sources.name = :source)
            AND (:anyRig OR sources.rig IS :rig)
        ORDER BY entries.id LIMIT :limit
        """,
    )
    suspend fun all(
        type: HeadphoneType?,
        source: String?,
        anyRig: Boolean,
        rig: String?,
        limit: Int,
    ): List<AutoEqEntry>

    @Query(
        """
        SELECT entries.id, entries.name, sources.name AS source, sources.rig, entries.type, entries.recommended
        FROM entries JOIN sources ON sources.id = entries.sourceId
        WHERE entries.id IN (SELECT rowid FROM search WHERE search MATCH :match)
            AND (:type IS NULL OR entries.type = :type)
            AND (:source IS NULL OR sources.name = :source)
            AND (:anyRig OR sources.rig IS :rig)
        ORDER BY entries.id IN (SELECT rowid FROM search WHERE search.name MATCH :match) DESC, entries.id
        LIMIT :limit
        """,
    )
    suspend fun matching(
        match: String,
        type: HeadphoneType?,
        source: String?,
        anyRig: Boolean,
        rig: String?,
        limit: Int,
    ): List<AutoEqEntry>

    @Query(
        """
        SELECT sources.name, sources.rig, COUNT(*) AS curves
        FROM sources JOIN entries ON entries.sourceId = sources.id
        GROUP BY sources.id ORDER BY sources.id
        """,
    )
    suspend fun sources(): List<AutoEqSource>

    @Query("SELECT snapshot.frequenciesHz, curves.gainsTenthsDb FROM curves, snapshot WHERE curves.entryId = :id")
    suspend fun curve(id: Long): CurveBlobs?

    @Query("SELECT * FROM snapshot")
    suspend fun snapshot(): SnapshotRow
}

/**
 * Each new catalog needs a higher [VERSION], also when only its data changes: that is what makes an update of the app
 * replace the copy it made of the last one.
 */
@Database(
    entities = [SourceRow::class, EntryRow::class, CurveRow::class, SearchRow::class, SnapshotRow::class],
    version = AutoEqDatabase.VERSION,
)
internal abstract class AutoEqDatabase : RoomDatabase() {
    abstract fun dao(): AutoEqDao

    companion object {
        const val VERSION = 1
        const val ASSET = "autoeq/catalog.db"
        const val FILE = "autoeq.db"

        fun open(context: Context): AutoEqDatabase =
            Room
                .databaseBuilder(context, AutoEqDatabase::class.java, FILE)
                .createFromAsset(ASSET)
                // Nothing in it is the user's, so the new asset takes the place of the old copy.
                .fallbackToDestructiveMigration(dropAllTables = true)
                // Nobody writes, so a write-ahead log would only be two more files.
                .setJournalMode(JournalMode.TRUNCATE)
                .addCallback(NeverEmpty)
                .build()
    }

    /**
     * Room goes on with an empty database when it cannot replace the copy, as on a full disk, and Android does when it
     * finds the copy damaged. Failing here undoes that and leaves the file with the version it had, or none, so the next
     * start tries again to copy the asset.
     */
    internal object NeverEmpty : Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) = fail()

        override fun onDestructiveMigration(db: SupportSQLiteDatabase) = fail()

        private fun fail(): Nothing = error("The AutoEq catalog was not copied from its asset")
    }
}
