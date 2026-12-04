package com.mywatt.app.engine

import kotlin.math.roundToInt

/** Best average power over set durations, from one reading a second. */
object PowerCurve {

    /** 5 s, 15 s, 30 s, then 1, 2, 3, 5, 8, 10 and 20 minutes. */
    val DURATIONS = listOf(5, 15, 30, 60, 120, 180, 300, 480, 600, 1200)

    /**
     * Seconds to best average watts for every duration the ride was long enough for.
     * A second without a reading counts as 0 W (as a power meter records a dropout), so a
     * window cannot score on the few seconds that did report. Durations with no power at
     * all are left out.
     */
    fun of(rawWatts: List<Int?>): Map<Int, Int> {
        val watts = rawWatts.map { it?.coerceAtLeast(0) ?: 0 }
        return DURATIONS.filter { it <= watts.size }
            .associateWith { best(watts, it) }
            .filterValues { it > 0 }
    }

    private fun best(watts: List<Int>, window: Int): Int {
        var sum = watts.subList(0, window).sumOf { it.toLong() }
        var best = sum
        for (i in window until watts.size) {
            sum += watts[i] - watts[i - window]
            if (sum > best) best = sum
        }
        return (best.toDouble() / window).roundToInt()
    }
}
