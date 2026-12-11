package com.mywatt.app.data

import android.content.Context
import androidx.core.content.edit
import com.mywatt.app.engine.GapReason
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.Plan
import java.util.TimeZone

/** Days since 1970-01-01 in the phone's time zone, for the wall-clock time [ms]. */
fun localEpochDay(ms: Long): Long = Math.floorDiv(ms + TimeZone.getDefault().getOffset(ms), DAY_MS)

/** [epochDay] formatted with [pattern]; epoch days are UTC midnights, so formatted in UTC. */
fun formatEpochDay(epochDay: Long, pattern: String): String =
    java.text.SimpleDateFormat(pattern, java.util.Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(java.util.Date(epochDay * DAY_MS))

private const val DAY_MS = 86_400_000L

/** Where the rider is in the plan, backed by SharedPreferences. */
class TrainingState(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val profile = RiderProfile(context)

    /** The epoch day the plan started; set to [today] the first time it is asked for. */
    fun planStartDay(today: Long): Long {
        if (!prefs.contains(KEY_START)) prefs.edit { putLong(KEY_START, today) }
        return prefs.getLong(KEY_START, today)
    }

    /**
     * The progression boost on [sessionId] at [ftpWatts]: [Plan.BOOST_PERCENT] if the rider
     * took it at this FTP, else 0. Stored with the FTP it was taken at, so a new FTP (which
     * already holds the progress) clears it.
     */
    fun boostPercent(sessionId: String, ftpWatts: Int): Int =
        if (prefs.getInt(KEY_BOOST + sessionId, -1) == ftpWatts) Plan.BOOST_PERCENT else 0

    fun takeBoost(sessionId: String, ftpWatts: Int, today: Long) = prefs.edit {
        putInt(KEY_BOOST + sessionId, ftpWatts)
        putLong(KEY_PROGRESSED_ON, today)
    }

    /** Half sets [sessionId] has gained by progression, as a size to add to the plan's. */
    fun sizeStep(sessionId: String): Double = prefs.getFloat(KEY_SIZE_STEP + sessionId, 0f).toDouble()

    fun takeSizeStep(sessionId: String, today: Long) = prefs.edit {
        putFloat(KEY_SIZE_STEP + sessionId, (sizeStep(sessionId) + Plan.SIZE_STEP).toFloat())
        putLong(KEY_PROGRESSED_ON, today)
    }

    /** The day a progression was last taken, so a week gets at most one. */
    val progressedOnDay: Long? get() = if (prefs.contains(KEY_PROGRESSED_ON)) prefs.getLong(KEY_PROGRESSED_ON, 0) else null

    /**
     * The Threshold Ladder rung to ride next, from [Ladder.startRung] for a rider who is
     * a rider who entered as trained until a ladder has been ridden.
     */
    fun ladderRung(): Int = prefs.getInt(KEY_RUNG, Ladder.startRung(profile.entryProfile == EntryProfile.TRAINED))

    /** The start time of the last ladder ride already counted, so each moves the rung once. */
    val ladderCountedAtMs: Long get() = prefs.getLong(KEY_RUNG_COUNTED, 0)

    /** The day the ladder last moved up, so it climbs at most a rung a week. */
    val ladderAdvancedOnDay: Long? get() = if (prefs.contains(KEY_RUNG_UP)) prefs.getLong(KEY_RUNG_UP, 0) else null

    /** Records the ladder ride started at [startedAtMs] (on [day]) and the rung it leads to. */
    fun countLadder(startedAtMs: Long, day: Long, from: Int, to: Int) = prefs.edit {
        putLong(KEY_RUNG_COUNTED, startedAtMs)
        putInt(KEY_RUNG, to)
        if (to > from) putLong(KEY_RUNG_UP, day)
    }

    /** The size the rider chose for [epochDay], or null to ride the plan's. */
    fun chosenSize(epochDay: Long): Double? = prefs.getString(KEY_SIZE + epochDay, null)?.toDoubleOrNull()

    /** Kept as text so a long ride's size (a fraction like 8/3) comes back exactly. */
    fun chooseSize(epochDay: Long, size: Double) = prefs.edit { putString(KEY_SIZE + epochDay, size.toString()) }

    /** The last-session day the gap question was answered for, so it is asked once per gap. */
    val gapAnsweredForDay: Long?
        get() = if (prefs.contains(KEY_GAP_FOR)) prefs.getLong(KEY_GAP_FOR, 0) else null

    /** Hard sessions from [easeFromDay] up to (not including) [easeUntilDay] ride as Z2. */
    val easeFromDay: Long get() = prefs.getLong(KEY_EASE_FROM, 0)
    val easeUntilDay: Long get() = prefs.getLong(KEY_EASE_UNTIL, 0)

    /** Stores the answer for the gap after [lastDay] and eases the next days from [today]. */
    fun answerGap(reason: GapReason, lastDay: Long, today: Long) = prefs.edit {
        putString(KEY_GAP_REASON, reason.name)
        putLong(KEY_GAP_FOR, lastDay)
        putLong(KEY_EASE_FROM, today)
        putLong(KEY_EASE_UNTIL, today + reason.easeDays)
    }

    companion object {
        private const val PREFS_NAME = "mywatt_training"
        private const val KEY_START = "plan_start_day"
        private const val KEY_BOOST = "boost_"
        private const val KEY_SIZE = "chosen_size_"
        private const val KEY_RUNG = "ladder_rung"
        private const val KEY_RUNG_COUNTED = "ladder_counted_at"
        private const val KEY_RUNG_UP = "ladder_up_on_day"
        private const val KEY_SIZE_STEP = "size_step_"
        private const val KEY_PROGRESSED_ON = "progressed_on_day"
        private const val KEY_GAP_FOR = "gap_answered_for_day"
        private const val KEY_GAP_REASON = "gap_reason"
        private const val KEY_EASE_FROM = "ease_from_day"
        private const val KEY_EASE_UNTIL = "ease_until_day"
    }
}
