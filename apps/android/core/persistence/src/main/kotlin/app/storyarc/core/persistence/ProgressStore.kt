package app.storyarc.core.persistence

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import app.storyarc.core.model.ElementLocator
import app.storyarc.core.model.PublicationIdentity
import app.storyarc.core.model.ReadingPosition
import app.storyarc.core.model.ReadingProgress
import app.storyarc.core.model.ReadingStatistics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * One reading position, as Room stores it.
 *
 * The identity fields are flattened into their own columns rather than stored as
 * one blob, because ADR-0006 requires looking a record up by *any* of them: a file
 * read from a folder and the same file served by Kavita have to resolve to one
 * record, and that only works if each component is queryable on its own. iOS's
 * SwiftData model has the same three columns for the same reason.
 */
@Entity(tableName = "progress")
internal data class ProgressRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The server's identifier, when the publication came from a source with one. */
    @ColumnInfo(name = "server_key", index = true) val serverKey: String?,
    /** A digest of the file's size plus its first and last bytes. */
    @ColumnInfo(name = "content_digest", index = true) val contentDigest: String?,
    /** Last resort, when neither of the above is obtainable. */
    @ColumnInfo(name = "normalized_path", index = true) val normalizedPath: String?,
    /**
     * A page index, or -1 for a reflowable position.
     *
     * Stored as columns rather than as an encoded blob so a future query can order
     * or filter by how far in someone is without decoding every row.
     */
    @ColumnInfo(name = "page_index") val pageIndex: Int,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    @ColumnInfo(name = "progression") val progression: Double,
    @ColumnInfo(name = "locator") val locator: String?,
    /**
     * The first visible element of a reflowable position, as JSON, or null. `reading-progress`
     * O27. One column rather than five: nothing queries it, and a resume reads it whole.
     */
    @ColumnInfo(name = "element_locator") val elementLocator: String? = null,
    /**
     * The part a listener is in, or -1 for a position nobody listened to.
     *
     * The discriminator for the third case, in the same shape the page index is the
     * discriminator for the first. `reading-progress` asks a listening position to be "an
     * offset in time within a named part" and the name is deliberately not among these:
     * a chapter title belongs to the file, and a stored copy would disagree with the book
     * after a re-download.
     */
    @ColumnInfo(name = "part_index", defaultValue = "-1") val partIndex: Int = -1,
    @ColumnInfo(name = "part_count", defaultValue = "0") val partCount: Int = 0,
    @ColumnInfo(name = "offset_millis", defaultValue = "0") val offsetMillis: Long = 0,
    /**
     * How long that part lasts, or null when nothing knows.
     *
     * Nullable rather than zero, and that is the load-bearing part: a publication being
     * read aloud has no true duration, and a column that turned "nobody knows" into a
     * number would state an estimate as a measurement at the one place nobody looks.
     */
    @ColumnInfo(name = "part_duration_millis") val partDurationMillis: Long? = null,
    @ColumnInfo(name = "is_finished") val isFinished: Boolean,
    /** When the finished flag was set. Null for a publication nobody has finished. */
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "synced_progression") val syncedProgression: Double?,
)

@Dao
internal interface ProgressDao {
    @Query("SELECT * FROM progress WHERE server_key = :key LIMIT 1")
    suspend fun byServerKey(key: String): ProgressRow?

    @Query("SELECT * FROM progress WHERE content_digest = :digest LIMIT 1")
    suspend fun byDigest(digest: String): ProgressRow?

    @Query("SELECT * FROM progress WHERE normalized_path = :path LIMIT 1")
    suspend fun byPath(path: String): ProgressRow?

    @Query("SELECT * FROM progress ORDER BY updated_at DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ProgressRow>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(row: ProgressRow)

    @Update
    suspend fun update(row: ProgressRow)

    @Query("DELETE FROM progress WHERE id = :id")
    suspend fun delete(id: Long)

    /**
     * Forgets every recorded position.
     *
     * `settings-and-about` requires reading history to be individually clearable, and this
     * is the whole of "clear". Deliberately not a file deletion: dropping the database from
     * under an open connection is how a later read finds a corrupt file instead of an empty
     * one.
     */
    @Query("DELETE FROM progress")
    suspend fun clear()
}

@Database(entities = [ProgressRow::class], version = 6, exportSchema = false)
internal abstract class ProgressDatabase : RoomDatabase() {
    abstract fun progress(): ProgressDao
}

/**
 * Adds the completion timestamp `reading-progress` asks for.
 *
 * A written migration rather than `fallbackToDestructiveMigration`, because the fallback
 * drops the table — and ADR-0006 puts losing a reading position at the top of the list of
 * things this app must never do. A nullable column needs no default: every row that
 * predates this reads back `null`, which is the truthful answer for a publication whose
 * completion was never recorded, including one already marked finished before the column
 * existed.
 */
internal val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE progress ADD COLUMN finished_at INTEGER")
    }
}

/**
 * Adds the four columns a listener's position needs.
 *
 * Written rather than destructive for the same reason as [MIGRATION_1_2]: the fallback
 * drops the table, and ADR-0006 puts losing a reading position at the top of what this app
 * must never do.
 *
 * **`part_index` defaults to -1 and that default is the whole migration.** It is what tells
 * the three cases apart on the way back out, so every row written before this — every comic
 * and every book in the library — has to read back as *not a listening position*. A default
 * of 0 would turn the lot of them into audiobooks at chapter zero.
 */
internal val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE progress ADD COLUMN part_index INTEGER NOT NULL DEFAULT -1")
        connection.execSQL("ALTER TABLE progress ADD COLUMN part_count INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE progress ADD COLUMN offset_millis INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE progress ADD COLUMN part_duration_millis INTEGER")
    }
}

/**
 * Reading positions, stored locally and authoritative.
 *
 * ADR-0006: "Progress is written locally first, always, for every publication —
 * including ones from sources that cannot store progress. Remote sync is a
 * projection of that store outward, never a prerequisite for it." So this has no
 * idea a server exists, and the app works fully with none configured.
 *
 * iOS's `ProgressStore` is the same store on SwiftData. The schema semantics are
 * shared and specified in the ADR; the implementations are not.
 */
/**
 * The listening offset changed meaning, so the rows that held the old one are reset.
 *
 * `offset_millis` holds `ReadingPosition.Listening.offsetMillis`, which is "into that part,
 * not into the whole publication". A chaptered single-file audiobook wrote a time into the
 * *file* there, because that is what the player reported, and every reader that divides by
 * the part's length then saturated: the stored fraction, and with it the finished rule, said
 * a listener who had just started chapter ten had finished the book.
 *
 * **Nothing in a row can tell the two apart.** The part index is stored beside the offset and
 * the part's start is not, and the layout a position came from is not stored at all. So the
 * offset goes to zero wherever a part before the first could be ahead of it, which resumes
 * the listener at the start of the part they were in. That is a loss of at most one part, once
 * — and the alternative, keeping an offset that may be a file time, resumes the listener past
 * audio they have not heard.
 *
 * `progression` is left as it was. It is a cache of `ReadingPosition.fraction` for the merge to
 * compare against, the next write recomputes it from the position, and a second copy of the
 * fraction rule written in SQL is a second place for it to drift.
 */
internal val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("UPDATE progress SET offset_millis = 0 WHERE part_index > 0")
    }
}

/**
 * Two chapter identifiers, two rows.
 *
 * `KavitaOrigin.serverIdentifier` used to record a chapter's remote id as its bare number,
 * `"42"`, while the library row, the kept card and a pull's own remote record all built one
 * that reads `"chapter:42"` -- `KavitaContributor`, `KavitaFind`. The two never matched, so
 * a pulled position could never attach to the row a reader had opened. Every `server_key`
 * still carrying the bare form is rewritten once, so no reading position is lost to the
 * rename.
 *
 * The `WHERE` clause is the whole of "still carrying the bare form": the new form is never
 * all digits (a chapter's remote id is `"chapter:<n>"`, an OPDS entry's is `"opds:<id>"`),
 * so round-tripping the remainder through `INTEGER` and back to `TEXT` and comparing it to
 * itself is SQLite's way of asking "is this whole string a number".
 */
internal val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            UPDATE progress
            SET server_key = substr(server_key, 1, instr(server_key, ':')) || 'chapter:' ||
                substr(server_key, instr(server_key, ':') + 1)
            WHERE server_key IS NOT NULL
              AND instr(server_key, ':') > 0
              AND CAST(CAST(substr(server_key, instr(server_key, ':') + 1) AS INTEGER) AS TEXT)
                  = substr(server_key, instr(server_key, ':') + 1)
            """.trimIndent(),
        )
    }
}

/**
 * Adds the first visible element of a reflowable position, `reading-progress` O27.
 *
 * A nullable column: every row written before it reads back with no element, and a resume
 * then uses the fraction, as it did before.
 */
internal val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE progress ADD COLUMN element_locator TEXT")
    }
}

/** Every migration of the progress table, in order. */
internal val PROGRESS_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)

class ProgressStore internal constructor(
    private val database: ProgressDatabase,
    /** Where the time between live saves is credited. Null in tests that do not ask for it. */
    private val readingTime: ReadingTimeStore? = null,
) : ProgressLedger {

    companion object {
        /**
         * One save at a time in the process, as the iOS store's actor gives. A save reads
         * the row and then writes it, so two interleaved saves could let a stale read undo
         * the sticky finished flag -- the EPUB reader's last-page save and its locator save
         * start in the same frame.
         */
        private val writes = Mutex()

        /** Opens the store on disk. */
        fun open(context: Context, name: String = "progress.db"): ProgressStore =
            ProgressStore(
                Room.databaseBuilder(
                    context.applicationContext,
                    ProgressDatabase::class.java,
                    name,
                ).addMigrations(*PROGRESS_MIGRATIONS).build(),
                ReadingTimeStore.open(context),
            )

        /** An in-memory store, for tests. */
        fun inMemory(context: Context, readingTime: ReadingTimeStore? = null): ProgressStore =
            ProgressStore(
                Room.inMemoryDatabaseBuilder(context, ProgressDatabase::class.java)
                    .addMigrations(*PROGRESS_MIGRATIONS)
                    .build(),
                readingTime,
            )
    }

    /**
     * The progress recorded for a publication, if any.
     *
     * Matches on *any* identity component, in ADR-0006's order of preference. A
     * file that gains a server id later still finds the record written against its
     * digest.
     */
    suspend fun progress(identity: PublicationIdentity): ReadingProgress? =
        withContext(Dispatchers.IO) { existing(identity)?.let(::toDomain) }

    /**
     * The record for a publication named only by its stable id.
     *
     * What a source-side pull has to work from: a server reports progress against its own
     * chapter id, and the only thing linking that to this device is the publication id the
     * chapter was opened as. Matching on the whole identity is impossible from a string, so
     * this matches on the one component a string *is*.
     *
     * A scan rather than a query, because `stable_id` is not a column -- it is derived from
     * whichever identity components a row happens to carry. A reader's progress table is
     * hundreds of rows, not millions, and this runs once per refresh.
     */
    suspend fun progressForStableId(id: String): ReadingProgress? =
        withContext(Dispatchers.IO) {
            database.progress().recent(Int.MAX_VALUE).map(::toDomain)
                .firstOrNull { it.identity.stableId == id }
        }

    /**
     * Records a position, replacing whatever was there.
     *
     * Last write wins *locally* — this is one device, and the interesting conflict
     * rules apply between devices, not within one.
     */
    override suspend fun save(progress: ReadingProgress): Unit =
        withContext(Dispatchers.IO) { writes.withLock { write(progress) } }

    private suspend fun write(progress: ReadingProgress) {
        val dao = database.progress()
        val existing = existing(progress.identity)
        val position = progress.position

        // The gap since the last save is the reading between the two.
        if (existing != null) {
            readingTime?.add(
                ReadingStatistics.credit(existing.updatedAt, progress.updatedAtEpochMillis, System.currentTimeMillis()),
                progress.updatedAtEpochMillis,
            )
        }

        val row = ProgressRow(
            id = existing?.id ?: 0,
            // Identity components fill in as they become known, so a record written
            // against a path can later be found by its digest.
            serverKey = existing?.serverKey ?: serverKey(progress.identity),
            contentDigest = existing?.contentDigest ?: progress.identity.contentDigest,
            normalizedPath = existing?.normalizedPath ?: progress.identity.normalizedPath,
            pageIndex = (position as? ReadingPosition.Page)?.index ?: -1,
            pageCount = (position as? ReadingPosition.Page)?.total ?: 0,
            progression = position.fraction,
            locator = (position as? ReadingPosition.Reflowable)?.locator,
            elementLocator = (position as? ReadingPosition.Reflowable)?.firstVisibleElement
                ?.let { Json.encodeToString(it) },
            partIndex = (position as? ReadingPosition.Listening)?.part ?: -1,
            partCount = (position as? ReadingPosition.Listening)?.partCount ?: 0,
            offsetMillis = (position as? ReadingPosition.Listening)?.offsetMillis ?: 0,
            partDurationMillis = (position as? ReadingPosition.Listening)?.ofMillis,
            // Finished is sticky. ADR-0006: unmarking a finished publication is a
            // deliberate act, and losing it to a routine save is not something a
            // user would ever want.
            isFinished = (existing?.isFinished ?: false) || progress.isFinished,
            // Stamped the moment the flag first turns on, and never restamped: reading a
            // finished publication again writes a new position, not a new completion.
            finishedAt = existing?.finishedAt
                ?: progress.finishedAtEpochMillis.takeIf { progress.isFinished }
                ?: progress.updatedAtEpochMillis.takeIf { progress.isFinished },
            updatedAt = progress.updatedAtEpochMillis,
            // Kept rather than overwritten when the incoming record carries none. Every
            // reader save sends null here -- only a successful exchange with the server
            // knows a synced position -- so overwriting unconditionally erased it on the
            // very next page turn, and the next pull's merge then saw a moved-on-both-
            // sides conflict where there was none.
            syncedProgression = progress.syncedPosition?.fraction ?: existing?.syncedProgression,
        )
        if (existing == null) dao.insert(row) else dao.update(row)
    }

    /**
     * Records what else is known about a publication already in the store, changing
     * nothing about the reading.
     *
     * **The migration for every position written before a content digest existed.** Those
     * records carry a path and nothing else, so the first rename loses them — which is the
     * whole defect. [save] fills the missing components in too, but only when the reader
     * opens the publication again; a reader who tidies their folder first would never get
     * that far. Handing a scan's identities through here closes the window: the digest is
     * attached the moment the library learns it, before anything has had a chance to move.
     *
     * Deliberately touches neither `updatedAt` nor the position. Learning a file's digest
     * is not reading it, and a backfill that restamped the date would reorder "Continue
     * reading" for the whole library on one launch.
     *
     * Returns whether a record was found and something was actually new about it, so a
     * caller can pass a whole library through it without writing on every launch.
     */
    suspend fun link(identity: PublicationIdentity): Boolean = withContext(Dispatchers.IO) {
        val existing = existing(identity) ?: return@withContext false
        val row = existing.copy(
            serverKey = existing.serverKey ?: serverKey(identity),
            contentDigest = existing.contentDigest ?: identity.contentDigest,
            normalizedPath = existing.normalizedPath ?: identity.normalizedPath,
        )
        if (row == existing) return@withContext false
        database.progress().update(row)
        true
    }

    /**
     * Everything recorded, most recently read first.
     *
     * What `library-browsing`'s "Continue reading" row is built from.
     */
    override suspend fun recent(limit: Int): List<ReadingProgress> =
        withContext(Dispatchers.IO) { database.progress().recent(limit).map(::toDomain) }

    /**
     * Sets the finished flag, in either direction.
     *
     * Separate from [save] because finished is sticky there: a routine save must never
     * unmark a publication. `reading-progress` calls unmarking "a deliberate act", and this
     * is the deliberate act -- a reader choosing the state, not a page turn implying it.
     */
    override suspend fun mark(
        identity: PublicationIdentity,
        isFinished: Boolean,
        at: Long,
    ): Unit = withContext(Dispatchers.IO) {
        val dao = database.progress()
        val row = existing(identity)
        if (row == null) {
            // Nothing recorded yet, and marking read is still a position: the whole of it.
            dao.insert(
                ProgressRow(
                    serverKey = serverKey(identity),
                    contentDigest = identity.contentDigest,
                    normalizedPath = identity.normalizedPath,
                    pageIndex = -1,
                    pageCount = 0,
                    progression = if (isFinished) 1.0 else 0.0,
                    locator = null,
                    isFinished = isFinished,
                    finishedAt = at.takeIf { isFinished },
                    updatedAt = at,
                    syncedProgression = null,
                ),
            )
        } else {
            dao.update(
                row.copy(
                    isFinished = isFinished,
                    // Kept while it stays on, dropped when it goes off: an unfinished
                    // publication has no completion to date.
                    finishedAt = if (isFinished) row.finishedAt ?: at else null,
                    progression = if (isFinished) 1.0 else row.progression,
                    updatedAt = at,
                ),
            )
        }
    }

    /** Forgets one publication's position. A deliberate act, per ADR-0006. */
    override suspend fun forget(identity: PublicationIdentity): Unit = withContext(Dispatchers.IO) {
        existing(identity)?.let { database.progress().delete(it.id) }
    }

    /**
     * Forgets every recorded position.
     *
     * `settings-and-about` requires reading history to be individually clearable. A reader
     * who clears this is choosing to lose their places, which is why the confirmation names
     * it rather than calling it "data".
     */
    suspend fun clear(): Unit = withContext(Dispatchers.IO) {
        database.progress().clear()
        readingTime?.clear()
    }

    private suspend fun existing(identity: PublicationIdentity): ProgressRow? {
        val dao = database.progress()
        serverKey(identity)?.let { key -> dao.byServerKey(key)?.let { return it } }
        identity.contentDigest?.let { digest -> dao.byDigest(digest)?.let { return it } }
        identity.normalizedPath?.let { path -> dao.byPath(path)?.let { return it } }
        return null
    }

    /** A server identifier flattened to one string, so it can be one column. */
    private fun serverKey(identity: PublicationIdentity): String? =
        identity.serverIdentifier?.let { "${it.sourceId}:${it.remoteId}" }

    private fun toDomain(row: ProgressRow): ReadingProgress = ReadingProgress(
        identity = PublicationIdentity(
            serverIdentifier = row.serverKey?.let { key ->
                val separator = key.indexOf(':')
                if (separator <= 0) {
                    null
                } else {
                    runCatching {
                        PublicationIdentity.ServerIdentifier(
                            UUID.fromString(key.take(separator)),
                            key.substring(separator + 1),
                        )
                    }.getOrNull()
                }
            },
            contentDigest = row.contentDigest,
            normalizedPath = row.normalizedPath,
        ),
        // Three cases, asked in the order of what each one carries that the others do
        // not. A listening row also holds a `progression` — every row does, so the library
        // can order by how far in someone is without decoding one — so the fraction cannot
        // be the discriminator and the part index is.
        position = when {
            row.partIndex >= 0 -> ReadingPosition.Listening(
                part = row.partIndex,
                partCount = row.partCount,
                offsetMillis = row.offsetMillis,
                ofMillis = row.partDurationMillis,
            )

            row.pageIndex >= 0 -> ReadingPosition.Page(row.pageIndex, row.pageCount)
            else -> ReadingPosition.Reflowable(
                row.progression,
                row.locator.orEmpty(),
                // A value this build cannot read resumes by the fraction, as no value does.
                row.elementLocator?.let { runCatching { Json.decodeFromString<ElementLocator>(it) }.getOrNull() },
            )
        },
        isFinished = row.isFinished,
        finishedAtEpochMillis = row.finishedAt,
        updatedAtEpochMillis = row.updatedAt,
        syncedPosition = row.syncedProgression?.let { ReadingPosition.Reflowable(it, "") },
    )
}
