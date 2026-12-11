package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlatDayTest {

    @Test
    fun `go 85 percent lowers rep targets and nothing else`() {
        val session = Library.byId("three-by-one")!!
        val eased = session.build(200, boostPercent = Plan.EASED_PERCENT)
        // 110% x 0.85 = 93.5% of 200 W.
        assertEquals(listOf(187, 187, 187), eased.blocks.filterIsInstance<Rep>().map { it.targetWatts })
        assertEquals(session.build(200).blocks.filterNot { it is Rep }, eased.blocks.filterNot { it is Rep })
    }

    @Test
    fun `the HR gate goes one notch easier, Building staying put`() {
        assertEquals(RecoverySetting.Intermediate, Plan.easier(RecoverySetting.Trained))
        assertEquals(RecoverySetting.Building, Plan.easier(RecoverySetting.Building))
    }

    @Test
    fun `swap for easy is Tempo on threshold days, Z2 otherwise, at about the planned length`() {
        val (tempo, _) = Plan.easySwap(Library.byId("sweet-spot-3x10")!!, 1.0)!!
        assertEquals("tempo-3x10", tempo.id)
        val vo2 = Library.byId("vo2-5x5")!!
        val (z2, size) = Plan.easySwap(vo2, 2.0)!!
        assertEquals(Plan.Z2, z2.id)
        assertTrue(kotlin.math.abs(z2.minutes(size) - vo2.minutes(2.0)) <= 15)
        assertNull(Plan.easySwap(Library.byId(Plan.Z2)!!, 1.0))
    }

    @Test
    fun `a light ride is marked on its result`() {
        val controller = SessionController(Library.byId("tabata")!!.build(200).copy(light = true))
        controller.end()
        assertTrue(controller.result.value!!.light)
    }
}
