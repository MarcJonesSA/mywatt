package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionResumeTest {

    private val session = Library.byId("three-by-one")!!.build(200)

    private fun rep(n: Int) = RepResult(
        repNumber = n, targetWatts = 220, seconds = 60, averageWatts = 221, gear = 12,
        preHr = 120, peakHr = 170, gateHr = 145, hrAt60 = 150, hrr60 = 20,
        minuteDrops = listOf(20), recoverySeconds = 75, gateTimedOut = false,
    )

    private fun rideToEnd(controller: SessionController) {
        var s = 0
        while (!controller.ended && s < 10_000) controller.tick(220, null, 12, 220, 90).also { s++ }
    }

    @Test
    fun `resuming at a rep keeps the reps done and carries on from that block`() {
        val repTwo = session.blocks.indexOfFirst { it is Rep }.let { first ->
            session.blocks.withIndex().first { (i, b) -> i > first && b is Rep }.index
        }
        val controller = SessionController(session, repTwo, listOf(rep(1)), List(400) { RideSecond(200, null, null, false) })
        assertEquals(repTwo, controller.state.value.let { controller.tick(220, null, 12); controller.state.value.blockIndex })
        rideToEnd(controller)
        val result = controller.result.value!!
        assertEquals(listOf(1, 2, 3), result.reps.map { it.repNumber })
        assertEquals(rep(1), result.reps.first())
        assertTrue(result.completed)
        // The power curve covers the seconds before the crash too.
        assertTrue(result.powerCurve.containsKey(300))
        // So do the averages.
        assertTrue(result.averages!!.rideDurationSec > 400)
    }

    @Test
    fun `resuming in a recovery runs it again, so its rep's recovery readings start over`() {
        val recovery = session.blocks.indexOfFirst { it is Recovery }
        val controller = SessionController(session, recovery, listOf(rep(1)))
        controller.tick(100, null, 12)
        val first = controller.state.value.reps.single()
        assertEquals(emptyList<Int>(), first.minuteDrops)
        assertEquals(null, first.recoverySeconds)
        assertEquals(170, first.peakHr)
    }
}
