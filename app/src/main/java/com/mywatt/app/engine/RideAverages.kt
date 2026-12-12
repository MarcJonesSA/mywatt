package com.mywatt.app.engine

import kotlin.math.roundToInt

/** One second of a session: raw [watts], [hr], the [targetWatts] asked for, and whether it was recovery. */
data class RideSecond(val watts: Int?, val hr: Int?, val targetWatts: Int?, val recovery: Boolean)

/** One line of the averages: a big [value] ("212 W") and what it is ("interval average · target 220"). */
data class AverageLine(val value: String, val label: String)

/**
 * A session's three averages and the rest of its summary: watts over all rep seconds, the
 * whole ride (warm-up and cool-down included) and all recovery seconds; the number of
 * recoveries and their total length; the ride's length, average HR, and for a session
 * scored on cadence the reps' average rpm. Seconds without a reading are left out.
 */
data class RideAverages(
    val repAvgWatts: Int?,
    val rideAvgWatts: Int?,
    val recoveryAvgWatts: Int?,
    val recoveryCount: Int,
    val recoverySeconds: Int,
    val rideDurationSec: Int,
    val avgHr: Int?,
    val repAvgRpm: Int?,
) {
    /**
     * The lines to show, headline first: the rep average against target, or for a cadence
     * session rpm against target with watts as "kept under N W ✓/✗"; then the whole ride
     * and the recoveries.
     */
    fun lines(reps: List<RepResult>): List<AverageLine> {
        val out = ArrayList<AverageLine>()
        val cap = weighted(reps) { it.targetWatts }
        if (reps.any { it.cadenceTarget != null }) {
            repAvgRpm?.let { out += AverageLine("$it rpm", "interval average · target ${weighted(reps) { r -> r.cadenceTarget }}") }
            if (repAvgWatts != null && cap != null) {
                out += AverageLine("$repAvgWatts W", "kept under $cap W " + if (repAvgWatts <= cap) "✓" else "✗")
            }
        } else if (repAvgWatts != null) {
            out += AverageLine("$repAvgWatts W", "interval average · target $cap")
        }
        rideAvgWatts?.let { out += AverageLine("$it W", "whole ride · ${(rideDurationSec / 60.0).roundToInt()} min") }
        if (recoveryCount > 0 && recoveryAvgWatts != null) {
            out += AverageLine("$recoveryAvgWatts W", "recoveries · $recoveryCount × ${clock(recoverySeconds / recoveryCount)}")
        }
        return out
    }

    companion object {
        fun of(seconds: List<RideSecond>, reps: List<RepResult>): RideAverages {
            val recovery = seconds.filter { it.recovery }
            // A recovery is a run of recovery seconds.
            val count = seconds.indices.count { i -> seconds[i].recovery && (i == 0 || !seconds[i - 1].recovery) }
            return RideAverages(
                repAvgWatts = weighted(reps) { it.averageWatts },
                rideAvgWatts = seconds.mapNotNull { it.watts }.mean(),
                recoveryAvgWatts = recovery.mapNotNull { it.watts }.mean(),
                recoveryCount = count,
                recoverySeconds = recovery.size,
                rideDurationSec = seconds.size,
                avgHr = seconds.mapNotNull { it.hr }.mean(),
                repAvgRpm = weighted(reps.filter { it.cadenceTarget != null }) { it.averageCadence },
            )
        }

        private fun List<Int>.mean(): Int? = if (isEmpty()) null else (sumOf { it.coerceAtLeast(0).toLong() }.toDouble() / size).roundToInt()

        /** [value] averaged over [reps] weighted by their length, reps without one left out. */
        private fun weighted(reps: List<RepResult>, value: (RepResult) -> Int?): Int? {
            val known = reps.mapNotNull { r -> value(r)?.let { it to r.seconds } }
            val seconds = known.sumOf { it.second }
            if (seconds == 0) return null
            return (known.sumOf { (v, s) -> v.toLong() * s }.toDouble() / seconds).roundToInt()
        }
    }
}

/**
 * A session's power and target as means over [BUCKET_SECONDS], for the share picture;
 * stored as text, "-" for a stretch without a reading.
 */
object Trace {
    const val BUCKET_SECONDS = 5

    fun of(values: List<Int?>): List<Int?> = values.chunked(BUCKET_SECONDS).map { chunk ->
        chunk.filterNotNull().takeIf { it.isNotEmpty() }?.let { known -> (known.sum().toDouble() / known.size).roundToInt() }
    }

    /** Null for an empty trace. */
    fun encode(trace: List<Int?>): String? = trace.takeIf { it.isNotEmpty() }?.joinToString(" ") { it?.toString() ?: "-" }

    fun decode(text: String?): List<Int?> = text?.takeIf { it.isNotBlank() }?.split(" ")?.map { it.toIntOrNull() }.orEmpty()
}
