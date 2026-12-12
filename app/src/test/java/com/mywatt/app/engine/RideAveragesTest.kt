package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RideAveragesTest {

    private fun rep(target: Int, average: Int?, seconds: Int, cadenceTarget: Int? = null, cadence: Int? = null) = RepResult(
        repNumber = 1, targetWatts = target, seconds = seconds, averageWatts = average, gear = null,
        preHr = null, peakHr = null, gateHr = null, hrAt60 = null, hrr60 = null,
        minuteDrops = emptyList(), recoverySeconds = null, gateTimedOut = false,
        cadenceTarget = cadenceTarget, averageCadence = cadence,
    )

    private fun secs(n: Int, watts: Int?, hr: Int? = null, recovery: Boolean = false) = List(n) { RideSecond(watts, hr, null, recovery) }

    @Test
    fun `three averages from the reps and the seconds`() {
        val reps = listOf(rep(220, 210, 60), rep(220, 216, 120))
        // Warm-up 60 s at 100 W, then two recoveries of 30 and 60 s at 80 W around rep seconds at 214 W.
        val seconds = secs(60, 100, hr = 110) + secs(60, 214, hr = 150) + secs(30, 80, recovery = true) +
            secs(120, 214, hr = 160) + secs(60, 80, recovery = true)
        val a = RideAverages.of(seconds, reps)
        assertEquals(214, a.repAvgWatts)
        assertEquals(157, a.rideAvgWatts) // 51720 / 330 = 156.7
        assertEquals(80, a.recoveryAvgWatts)
        assertEquals(2, a.recoveryCount)
        assertEquals(90, a.recoverySeconds)
        assertEquals(330, a.rideDurationSec)
        assertEquals((60 * 110 + 60 * 150 + 120 * 160) / 240, a.avgHr)
        assertNull(a.repAvgRpm)
        assertEquals(
            listOf(
                AverageLine("214 W", "interval average · target 220"),
                AverageLine("${a.rideAvgWatts} W", "whole ride · 6 min"),
                AverageLine("80 W", "recoveries · 2 × 0:45"),
            ),
            a.lines(reps),
        )
    }

    @Test
    fun `seconds without power are left out, not counted as zero`() {
        val a = RideAverages.of(secs(10, 200) + secs(10, null), emptyList())
        assertEquals(200, a.rideAvgWatts)
        assertEquals(20, a.rideDurationSec)
        assertNull(a.repAvgWatts)
    }

    @Test
    fun `a cadence session headlines rpm and keeps watts under the cap`() {
        val reps = listOf(rep(130, 125, 60, cadenceTarget = 100, cadence = 97), rep(130, 129, 60, cadenceTarget = 100, cadence = 99))
        val lines = RideAverages.of(secs(120, 127), reps).lines(reps)
        assertEquals(AverageLine("98 rpm", "interval average · target 100"), lines[0])
        assertEquals(AverageLine("127 W", "kept under 130 W ✓"), lines[1])
        val over = listOf(rep(130, 140, 60, cadenceTarget = 100, cadence = 100))
        assertEquals("kept under 130 W ✗", RideAverages.of(secs(60, 140), over).lines(over)[1].label)
    }

    @Test
    fun `the share trace is 5 s means, kept as text with gaps`() {
        val trace = Trace.of(List(5) { 100 } + List(5) { null } + listOf(200, 210))
        assertEquals(listOf(100, null, 205), trace)
        assertEquals("100 - 205", Trace.encode(trace))
        assertEquals(trace, Trace.decode("100 - 205"))
        assertEquals(emptyList<Int?>(), Trace.decode(Trace.encode(emptyList())))
    }
}
