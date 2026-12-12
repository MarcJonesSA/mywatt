package com.mywatt.app.data.history

import android.content.Context
import android.util.Log
import com.mywatt.app.data.SessionCheckpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mywatt.app.engine.SessionResult

/**
 * Saves [result], started at [startedAtMs], to the history and clears the crash checkpoint;
 * false (logged) if it could not be saved, in which case the checkpoint stays.
 */
suspend fun saveSession(context: Context, result: SessionResult, startedAtMs: Long): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            HistoryDatabase.get(context).dao().insert(result, startedAtMs, System.currentTimeMillis())
            SessionCheckpoint.clear(context)
        }.onFailure { Log.e("History", "Could not save session result", it) }.isSuccess
    }

@Dao
abstract class HistoryDao {
    @Insert
    abstract suspend fun insertSession(session: SessionRecord): Long

    @Insert
    abstract suspend fun insertReps(reps: List<RepRecord>)

    @Insert
    abstract suspend fun insertPowerBests(bests: List<PowerBestRecord>)

    /** Saves a session, its reps and its power curve together; returns the session's row id. */
    @Transaction
    open suspend fun insert(result: SessionResult, startedAtMs: Long, endedAtMs: Long): Long {
        val id = insertSession(result.toRecord(startedAtMs, endedAtMs))
        insertReps(result.reps.map { it.toRecord(id) })
        insertPowerBests(result.powerCurve.map { (seconds, watts) -> PowerBestRecord(sessionRecordId = id, seconds = seconds, watts = watts) })
        return id
    }

    @Query("SELECT * FROM power_bests WHERE sessionRecordId = :sessionRecordId ORDER BY seconds")
    abstract suspend fun powerBests(sessionRecordId: Long): List<PowerBestRecord>

    /** The all-time best watts for each duration any session has reached. */
    @Query("SELECT seconds, MAX(watts) AS watts FROM power_bests GROUP BY seconds ORDER BY seconds")
    abstract suspend fun allTimeBests(): List<DurationBest>

    /** Every session, newest first. */
    @Query("SELECT * FROM session_results ORDER BY startedAtMs DESC, id DESC")
    abstract suspend fun sessions(): List<SessionRecord>

    /** Start times of every planned session ridden to the end, for ticking off days. */
    @Query("SELECT startedAtMs FROM session_results WHERE completed = 1 AND offPlan = 0")
    abstract suspend fun completedStartTimes(): List<Long>

    /** The latest time [sessionId] was ridden to the end at full weight (not light), or null if never. */
    @Query("SELECT * FROM session_results WHERE sessionId = :sessionId AND completed = 1 AND light = 0 ORDER BY startedAtMs DESC, id DESC LIMIT 1")
    abstract suspend fun lastCompleted(sessionId: String): SessionRecord?

    /** The highest HR recorded in any saved session (a rep's peak); null if none has HR. */
    @Query("SELECT MAX(peakHr) FROM rep_results")
    abstract suspend fun highestHr(): Int?

    @Query("SELECT * FROM session_results WHERE id = :id")
    abstract suspend fun session(id: Long): SessionRecord?

    @Query("SELECT * FROM rep_results WHERE sessionRecordId = :sessionRecordId ORDER BY repNumber")
    abstract suspend fun reps(sessionRecordId: Long): List<RepRecord>

    /** A session and its reps, or null if there is no such session. */
    @Transaction
    open suspend fun sessionWithReps(id: Long): SessionWithReps? {
        val session = session(id) ?: return null
        return SessionWithReps(session, reps(id))
    }
}

/** The training history: one row per session, one per rep. */
@Database(entities = [SessionRecord::class, RepRecord::class, PowerBestRecord::class], version = 9, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun dao(): HistoryDao

    companion object {
        const val FILE_NAME = "mywatt.db"

        @Volatile private var instance: HistoryDatabase? = null

        fun get(context: Context): HistoryDatabase = instance ?: synchronized(this) {
            instance ?: open(context, FILE_NAME).also { instance = it }
        }

        /** Opens the database in [fileName]; [get] for the app's own history. */
        fun open(context: Context, fileName: String): HistoryDatabase =
            Room.databaseBuilder(context.applicationContext, HistoryDatabase::class.java, fileName)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .build()

        /** Version 5 marks sessions ridden light on a flat day. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `session_results` ADD COLUMN `light` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Version 6 marks sessions started off-plan. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `session_results` ADD COLUMN `offPlan` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Version 7 keeps each session's averages. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "repAvgWatts", "rideAvgWatts", "recoveryAvgWatts", "recoveryCount",
                    "recoverySeconds", "rideDurationSec", "avgHr", "repAvgRpm",
                ).forEach { db.execSQL("ALTER TABLE `session_results` ADD COLUMN `$it` INTEGER") }
            }
        }

        /** Version 8 keeps each session's power and target trace for the share picture. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `session_results` ADD COLUMN `powerTrace` TEXT")
                db.execSQL("ALTER TABLE `session_results` ADD COLUMN `targetTrace` TEXT")
            }
        }

        /** Version 9 rewords saved verdicts: a single effort is an interval, not a rep. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    " reps on target" to " intervals held",
                    "timed out on rep " to "timed out on interval ",
                    "first rep" to "first interval",
                    "No reps" to "No intervals",
                ).forEach { (from, to) ->
                    db.execSQL("UPDATE `session_results` SET `verdict` = REPLACE(`verdict`, ?, ?)", arrayOf(from, to))
                }
            }
        }

        /** Version 4 adds a rep's cadence target and average cadence, both nullable. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `rep_results` ADD COLUMN `cadenceTarget` INTEGER")
                db.execSQL("ALTER TABLE `rep_results` ADD COLUMN `averageCadence` INTEGER")
            }
        }

        /** Version 3 adds each session's power curve, in its own table; nothing existing changes. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `power_bests` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionRecordId` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, `watts` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`sessionRecordId`) REFERENCES `session_results`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_power_bests_sessionRecordId` ON `power_bests` (`sessionRecordId`)"
                )
            }
        }

        /**
         * Version 2 lets a rep's averageWatts be null (a rep with no power data). SQLite
         * cannot drop NOT NULL in place, so the table is rebuilt and every row copied.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE `rep_results_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sessionRecordId` INTEGER NOT NULL, `repNumber` INTEGER NOT NULL, " +
                        "`targetWatts` INTEGER NOT NULL, `seconds` INTEGER NOT NULL, `averageWatts` INTEGER, " +
                        "`gear` INTEGER, `preHr` INTEGER, `peakHr` INTEGER, `gateHr` INTEGER, `hrAt60` INTEGER, " +
                        "`hrr60` INTEGER, `minuteDrops` TEXT NOT NULL, `recoverySeconds` INTEGER, " +
                        "`gateTimedOut` INTEGER NOT NULL, FOREIGN KEY(`sessionRecordId`) " +
                        "REFERENCES `session_results`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "INSERT INTO `rep_results_new` (`id`, `sessionRecordId`, `repNumber`, `targetWatts`, " +
                        "`seconds`, `averageWatts`, `gear`, `preHr`, `peakHr`, `gateHr`, `hrAt60`, `hrr60`, " +
                        "`minuteDrops`, `recoverySeconds`, `gateTimedOut`) SELECT `id`, `sessionRecordId`, " +
                        "`repNumber`, `targetWatts`, `seconds`, `averageWatts`, `gear`, `preHr`, `peakHr`, " +
                        "`gateHr`, `hrAt60`, `hrr60`, `minuteDrops`, `recoverySeconds`, `gateTimedOut` " +
                        "FROM `rep_results`"
                )
                db.execSQL("DROP TABLE `rep_results`")
                db.execSQL("ALTER TABLE `rep_results_new` RENAME TO `rep_results`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rep_results_sessionRecordId` ON `rep_results` (`sessionRecordId`)"
                )
            }
        }
    }
}
