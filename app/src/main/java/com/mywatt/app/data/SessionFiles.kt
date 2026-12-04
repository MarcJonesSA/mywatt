package com.mywatt.app.data

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Finds the ride CSVs and Bluetooth logs written during one saved session, by name.
 *
 * Both are named by the time they were opened (`ride_20261119_101500_vo2-5x5.csv`,
 * `discovery_20261119_101458.txt`), one per connection; a CSV is tagged with the id of each
 * session ridden on it. A session's files are the one open when it started (the latest
 * opened at or before the start) and any opened during it, e.g. after a reconnect. CSVs
 * must carry the session's tag. Never "the latest file".
 */
object SessionFiles {

    /** CSV names among [names] for [sessionId], started at [startedAtMs] and ended at [endedAtMs]. */
    fun csvs(names: List<String>, sessionId: String, startedAtMs: Long, endedAtMs: Long): List<String> =
        during(
            names.filter { it.startsWith("ride_") && it.endsWith(".csv") && sessionId in it.removeSuffix(".csv").split('_') },
            startedAtMs,
            endedAtMs,
        )

    /** Bluetooth log names among [names] covering a session from [startedAtMs] to [endedAtMs]. */
    fun logs(names: List<String>, startedAtMs: Long, endedAtMs: Long): List<String> =
        during(names.filter { it.startsWith("discovery_") && it.endsWith(".txt") }, startedAtMs, endedAtMs)

    private fun during(names: List<String>, startedAtMs: Long, endedAtMs: Long): List<String> {
        val stamped = names.mapNotNull { name -> stamp(name)?.let { name to it } }
        val first = stamped.filter { it.second <= startedAtMs }.maxOfOrNull { it.second } ?: return emptyList()
        return stamped.filter { it.second in first..endedAtMs }.sortedBy { it.second }.map { it.first }
    }

    /** When a file was opened, from the yyyyMMdd_HHmmss in its name, in the phone's time zone. */
    fun stamp(name: String): Long? {
        val match = Regex("_([0-9]{8}_[0-9]{6})").find(name) ?: return null
        return runCatching { SimpleDateFormat(PATTERN, Locale.US).parse(match.groupValues[1])?.time }.getOrNull()
    }

    const val PATTERN = "yyyyMMdd_HHmmss"
}
