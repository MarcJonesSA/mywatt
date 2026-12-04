package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProgressionTest {

    private fun rep(average: Int?, timedOut: Boolean = false, target: Int = 220) = RepResult(
        repNumber = 1, targetWatts = target, seconds = 60, averageWatts = average, gear = null,
        preHr = null, peakHr = null, gateHr = null, hrAt60 = null, hrr60 = null,
        minuteDrops = emptyList(), recoverySeconds = null, gateTimedOut = timedOut,
    )

    private val green = listOf(rep(220), rep(221), rep(219))

    private fun offer(
        lastReps: List<RepResult>?,
        region: Region = Region.VO2max,
        size: Double = 1.0,
        maxSize: Double = 2.5,
        boosted: Boolean = false,
        progressedThisWeek: Boolean = false,
    ) = Plan.progression(region, lastReps, size, maxSize, boosted, progressedThisWeek)

    @Test
    fun `all green under 2x offers half a set more`() {
        assertEquals(Progression.SIZE, offer(green, size = 1.0))
        assertEquals(Progression.SIZE, offer(green, size = 1.5))
    }

    @Test
    fun `from 2x, or at the session maximum, it offers the target instead`() {
        assertEquals(Progression.TARGET, offer(green, size = 2.0))
        assertEquals(Progression.TARGET, offer(green, size = 1.0, maxSize = 1.0))
        assertNull(offer(green, size = 2.0, boosted = true))
    }

    @Test
    fun `never twice in a week`() {
        assertNull(offer(green, progressedThisWeek = true))
    }

    @Test
    fun `a red, amber or powerless rep never offers`() {
        assertNull(offer(green + rep(150)))
        assertNull(offer(green + rep(205)))
        assertNull(offer(green + rep(null)))
    }

    @Test
    fun `a timed-out gate never offers`() {
        assertNull(offer(listOf(rep(220), rep(220, timedOut = true))))
    }

    @Test
    fun `never ridden, tests and endurance rides do not offer`() {
        assertNull(offer(null))
        assertNull(offer(emptyList()))
        assertNull(offer(green, region = Region.Test))
        assertNull(offer(green, region = Region.Endurance))
    }

    @Test
    fun `the boost raises rep targets by 5 percent and nothing else`() {
        val session = Library.byId("three-by-one")!!
        val plain = session.build(200)
        val boosted = session.build(200, boostPercent = Plan.BOOST_PERCENT)
        assertEquals(listOf(220, 220, 220), plain.blocks.filterIsInstance<Rep>().map { it.targetWatts })
        // 110% x 1.05 = 115.5% of 200 W = 231 W.
        assertEquals(listOf(231, 231, 231), boosted.blocks.filterIsInstance<Rep>().map { it.targetWatts })
        assertEquals(plain.blocks.filterNot { it is Rep }, boosted.blocks.filterNot { it is Rep })
        assertEquals(200, boosted.ftpWatts)
    }
}
