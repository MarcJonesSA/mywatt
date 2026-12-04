package com.mywatt.app.data

import android.content.Context
import androidx.core.content.edit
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

    companion object {
        private const val PREFS_NAME = "mywatt_training"
        private const val KEY_START = "plan_start_day"
    }
}
