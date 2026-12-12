package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CadenceScoringTest {

    private val session = Session(
        "Cadence",
        listOf(Rep(10, targetWatts = 130, cadenceRpm = 100), CoolDown(5)),
    )

    private fun ride(watts: Int, cadence: Int?): SessionRunner {
        val runner = SessionRunner(session)
        for (s in 0 until 10) runner.onSecond(s.toLong(), watts, null, null, watts, cadence)
        return runner
    }

    @Test
    fun `a cadence rep is banded on cadence, not on watts`() {
        val runner = ride(watts = 60, cadence = 98)
        assertEquals(Band.GREEN, runner.state.value.band)
        runner.onSecond(10, 60, null, null, 60, 98)
        val rep = runner.state.value.reps.single()
        assertEquals(98, rep.averageCadence)
        assertEquals(100, rep.cadenceTarget)
        assertEquals(Band.GREEN, rep.band)
        assertEquals("1 of 1 intervals held", SessionResult.verdict(listOf(rep), completed = true))
    }

    @Test
    fun `off cadence is red whatever the watts`() {
        val runner = ride(watts = 130, cadence = 80)
        assertEquals(Band.RED, runner.state.value.band)
        runner.onSecond(10, 130, null, null, 130, 80)
        assertEquals(Band.RED, runner.state.value.reps.single().band)
    }

    @Test
    fun `no cadence reading gives no band`() {
        val runner = ride(watts = 130, cadence = null)
        assertNull(runner.state.value.band)
        runner.onSecond(10, 130, null, null, 130, null)
        assertNull(runner.state.value.reps.single().band)
    }
}
