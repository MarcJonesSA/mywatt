package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class LadderTest {

    /** Reps at 200 W target: green at 200 W, yellow well under. */
    private fun reps(vararg bands: Band) = bands.mapIndexed { i, b ->
        RepResult(
            repNumber = i + 1, targetWatts = 200, seconds = 240, averageWatts = if (b == Band.GREEN) 200 else 194, gear = null,
            preHr = null, peakHr = null, gateHr = null, hrAt60 = null, hrr60 = null,
            minuteDrops = emptyList(), recoverySeconds = null, gateTimedOut = false,
        ).also { assertEquals(b, it.band) }
    }

    @Test
    fun `the rungs run 6x4 to 1x20 at 97 percent with 3 then 5 minute recoveries`() {
        assertEquals(listOf("6×4", "5×5", "4×6", "4×8", "3×10", "2×15", "1×20"), Ladder.RUNGS.map { it.label })
        val rung4 = Ladder.session(4).build(200).blocks
        assertEquals(List(4) { 480 }, rung4.filterIsInstance<Rep>().map { it.seconds })
        assertEquals(setOf(194), rung4.filterIsInstance<Rep>().map { it.targetWatts }.toSet())
        assertEquals(List(3) { 180 }, rung4.filterIsInstance<Easy>().map { it.seconds })
        assertEquals(0, rung4.count { it is Recovery })
        assertEquals(List(2) { 300 }, Ladder.session(5).build(200).blocks.filterIsInstance<Easy>().map { it.seconds })
        assertEquals("Threshold Ladder 1×20", Ladder.session(7).name)
    }

    @Test
    fun `starts on rung 1, or rung 3 when already training`() {
        assertEquals(1, Ladder.startRung(trained = false))
        assertEquals(3, Ladder.startRung(trained = true))
    }

    @Test
    fun `climbs a rung when every rep is green`() {
        assertEquals(2, Ladder.next(1, reps(Band.GREEN, Band.GREEN, Band.GREEN), advancedThisWeek = false))
    }

    @Test
    fun `repeats the rung when any rep is not green`() {
        assertEquals(3, Ladder.next(3, reps(Band.GREEN, Band.YELLOW, Band.GREEN), advancedThisWeek = false))
        assertEquals(3, Ladder.next(3, emptyList(), advancedThisWeek = false))
    }

    @Test
    fun `climbs at most one rung a week and stops at the top`() {
        assertEquals(4, Ladder.next(4, reps(Band.GREEN, Band.GREEN), advancedThisWeek = true))
        assertEquals(7, Ladder.next(7, reps(Band.GREEN), advancedThisWeek = false))
    }
}
