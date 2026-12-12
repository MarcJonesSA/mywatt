package com.mywatt.app.data.history

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mywatt.app.engine.RecoverySetting
import com.mywatt.app.engine.RepResult
import com.mywatt.app.engine.RideAverages
import com.mywatt.app.engine.Trace
import com.mywatt.app.engine.SessionResult

/** One finished (or ended) training session, as kept in the history. */
@Entity(tableName = "session_results")
data class SessionRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Wall-clock time the session was started, ms since the epoch. */
    val startedAtMs: Long,
    /** Wall-clock time the result was recorded. */
    val endedAtMs: Long,
    /** Library id, e.g. vo2-5x5; empty for a session not from the library. */
    val sessionId: String,
    val sessionName: String,
    /** FTP the targets were worked out from. */
    val ftpWatts: Int?,
    /** [RecoverySetting.name] the HR gates used. */
    val recoverySetting: String,
    val completed: Boolean,
    val verdict: String,
    /** FTP estimate, for a test that produced one. */
    val ftpEstimate: Int?,
    /** Ridden light on a flat day (since version 5); never offers progression. */
    @ColumnInfo(defaultValue = "0")
    val light: Boolean = false,
    /** Started off-plan (since version 6); never ticks a day. */
    @ColumnInfo(defaultValue = "0")
    val offPlan: Boolean = false,
    /** The averages (since version 7; null on older sessions); see [RideAverages]. */
    val repAvgWatts: Int? = null,
    val rideAvgWatts: Int? = null,
    val recoveryAvgWatts: Int? = null,
    val recoveryCount: Int? = null,
    val recoverySeconds: Int? = null,
    val rideDurationSec: Int? = null,
    val avgHr: Int? = null,
    val repAvgRpm: Int? = null,
    /** Power and target for the share picture (since version 8); see [Trace]. */
    val powerTrace: String? = null,
    val targetTrace: String? = null,
) {
    /** The averages, or null for a session saved before they were kept. */
    val averages: RideAverages?
        get() = rideDurationSec?.let {
            RideAverages(repAvgWatts, rideAvgWatts, recoveryAvgWatts, recoveryCount ?: 0, recoverySeconds ?: 0, it, avgHr, repAvgRpm)
        }
}

/** One rep of a [SessionRecord]; mirrors [RepResult]. */
@Entity(
    tableName = "rep_results",
    foreignKeys = [
        ForeignKey(
            entity = SessionRecord::class,
            parentColumns = ["id"],
            childColumns = ["sessionRecordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionRecordId")],
)
data class RepRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionRecordId: Long,
    val repNumber: Int,
    val targetWatts: Int,
    val seconds: Int,
    /** Null when the rep had no power data (since schema version 2). */
    val averageWatts: Int?,
    val gear: Int?,
    val preHr: Int?,
    val peakHr: Int?,
    val gateHr: Int?,
    val hrAt60: Int?,
    val hrr60: Int?,
    /** Per-minute HR drops, space separated (e.g. "32 11"). */
    val minuteDrops: String,
    val recoverySeconds: Int?,
    val gateTimedOut: Boolean,
    /** Since version 4; null for a rep scored on watts. */
    val cadenceTarget: Int? = null,
    /** Since version 4. */
    val averageCadence: Int? = null,
)

/** One point of a session's power curve: its best average [watts] over [seconds] (since version 3). */
@Entity(
    tableName = "power_bests",
    foreignKeys = [
        ForeignKey(
            entity = SessionRecord::class,
            parentColumns = ["id"],
            childColumns = ["sessionRecordId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionRecordId")],
)
data class PowerBestRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionRecordId: Long,
    val seconds: Int,
    val watts: Int,
)

/** The best watts over [seconds] across every saved session. */
data class DurationBest(val seconds: Int, val watts: Int)

/** A session with its reps, as read back for the history screen. */
data class SessionWithReps(val session: SessionRecord, val reps: List<RepRecord>) {
    val recoverySetting: RecoverySetting get() = RecoverySetting.fromName(session.recoverySetting)
    val repResults: List<RepResult> get() = reps.sortedBy { it.repNumber }.map { it.toRepResult() }
}

/** The history row for [result], started at [startedAtMs] and recorded at [endedAtMs]. */
fun SessionResult.toRecord(startedAtMs: Long, endedAtMs: Long): SessionRecord = SessionRecord(
    startedAtMs = startedAtMs,
    endedAtMs = endedAtMs,
    sessionId = sessionId,
    sessionName = sessionName,
    ftpWatts = ftpWatts,
    recoverySetting = recoverySetting.name,
    completed = completed,
    verdict = verdict,
    ftpEstimate = ftpEstimate,
    light = light,
    offPlan = offPlan,
    repAvgWatts = averages?.repAvgWatts,
    rideAvgWatts = averages?.rideAvgWatts,
    recoveryAvgWatts = averages?.recoveryAvgWatts,
    recoveryCount = averages?.recoveryCount,
    recoverySeconds = averages?.recoverySeconds,
    rideDurationSec = averages?.rideDurationSec,
    avgHr = averages?.avgHr,
    repAvgRpm = averages?.repAvgRpm,
    powerTrace = Trace.encode(powerTrace),
    targetTrace = Trace.encode(targetTrace),
)

fun RepResult.toRecord(sessionRecordId: Long): RepRecord = RepRecord(
    sessionRecordId = sessionRecordId,
    repNumber = repNumber,
    targetWatts = targetWatts,
    seconds = seconds,
    averageWatts = averageWatts,
    gear = gear,
    preHr = preHr,
    peakHr = peakHr,
    gateHr = gateHr,
    hrAt60 = hrAt60,
    hrr60 = hrr60,
    minuteDrops = minuteDrops.joinToString(" "),
    recoverySeconds = recoverySeconds,
    gateTimedOut = gateTimedOut,
    cadenceTarget = cadenceTarget,
    averageCadence = averageCadence,
)

fun RepRecord.toRepResult(): RepResult = RepResult(
    repNumber = repNumber,
    targetWatts = targetWatts,
    seconds = seconds,
    averageWatts = averageWatts,
    gear = gear,
    preHr = preHr,
    peakHr = peakHr,
    gateHr = gateHr,
    hrAt60 = hrAt60,
    hrr60 = hrr60,
    minuteDrops = minuteDrops.split(' ').mapNotNull { it.toIntOrNull() },
    recoverySeconds = recoverySeconds,
    gateTimedOut = gateTimedOut,
    cadenceTarget = cadenceTarget,
    averageCadence = averageCadence,
)
