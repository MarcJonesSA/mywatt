package com.mywatt.app.data

import android.content.Context
import androidx.core.content.edit
import com.mywatt.app.engine.Plan
import java.util.TimeZone

/** Days since 1970-01-01 in the phone's time zone, for the wall-clock time [ms]. */
fun localEpochDay(ms: Long): Long = Math.floorDiv(ms + TimeZone.getDefault().getOffset(ms), DAY_MS)

private const val DAY_MS = 86_400_000L

/** Where the rider is in the plan, backed by SharedPreferences. */
class TrainingState(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

    fun takeBoost(sessionId: String, ftpWatts: Int) = prefs.edit { putInt(KEY_BOOST + sessionId, ftpWatts) }

    companion object {
        private const val PREFS_NAME = "mywatt_training"
        private const val KEY_START = "plan_start_day"
        private const val KEY_BOOST = "boost_"
    }
}
