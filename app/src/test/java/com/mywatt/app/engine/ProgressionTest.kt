package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressionTest {

    private fun rep(average: Int?, timedOut: Boolean = false, target: Int = 220) = RepResult(
        repNumber = 1, targetWatts = target, seconds = 60, averageWatts = average, gear = null,
        preHr = null, peakHr = null, gateHr = null, hrAt60 = null, hrr60 = null,
        minuteDrops = emptyList(), recoverySeconds = null, gateTimedOut = timedOut,
    )

    private val green = listOf(rep(220), rep(221), rep(219))

    @Test
    fun `all green and no timeout offers the boost`() {
        assertTrue(Plan.offersBoost(Region.VO2max, green, alreadyBoosted = false))
    }

    @Test
    fun `a red rep never offers`() {
        assertFalse(Plan.offersBoost(Region.VO2max, green + rep(150), alreadyBoosted = false))
    }

    @Test
    fun `an amber rep or a rep without power does not offer`() {
        assertFalse(Plan.offersBoost(Region.VO2max, green + rep(205), alreadyBoosted = false))
        assertFalse(Plan.offersBoost(Region.VO2max, green + rep(null), alreadyBoosted = false))
    }

    @Test
    fun `a timed-out gate never offers`() {
        assertFalse(Plan.offersBoost(Region.VO2max, listOf(rep(220), rep(220, timedOut = true)), alreadyBoosted = false))
    }

    @Test
    fun `never more than one step of 5 percent`() {
        assertFalse(Plan.offersBoost(Region.VO2max, green, alreadyBoosted = true))
    }

    @Test
    fun `never ridden, tests and endurance rides do not offer`() {
        assertFalse(Plan.offersBoost(Region.VO2max, null, alreadyBoosted = false))
        assertFalse(Plan.offersBoost(Region.VO2max, emptyList(), alreadyBoosted = false))
        assertFalse(Plan.offersBoost(Region.Test, green, alreadyBoosted = false))
        assertFalse(Plan.offersBoost(Region.Endurance, green, alreadyBoosted = false))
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
