package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerCurveTest {

    @Test
    fun `best average for each duration the ride covers`() {
        // 10 min at 200 W with one 30 s effort at 500 W in the middle.
        val ride = List(285) { 200 } + List(30) { 500 } + List(285) { 200 }
        val curve = PowerCurve.of(ride)
        assertEquals(listOf(5, 15, 30, 60, 120, 180, 300, 480, 600), curve.keys.toList())
        assertEquals(500, curve[5])
        assertEquals(500, curve[30])
        assertEquals(350, curve[60]) // 30 s at 500 + 30 s at 200
        assertEquals(200 + 300 * 30 / 600, curve[600])
    }

    @Test
    fun `dropouts are skipped rather than counted as zero`() {
        val ride = listOf(300, null, 320, null, 300, 300, 300)
        assertEquals(304, PowerCurve.of(ride)[5])
        // Only the seconds with readings count towards a duration.
        assertTrue(PowerCurve.of(listOf(400, null, null, null, null)).isEmpty())
    }

    @Test
    fun `no power at all gives no curve`() {
        assertTrue(PowerCurve.of(List(1300) { null }).isEmpty())
        assertTrue(PowerCurve.of(emptyList()).isEmpty())
    }

    @Test
    fun `the session result carries the curve from the controller`() {
        val controller = SessionController(Library.byId("tabata")!!.build(200))
        while (controller.result.value == null) {
            val target = controller.state.value.targetWatts ?: 100
            controller.tick(target, null, null, target)
        }
        val curve = controller.result.value!!.powerCurve
        assertEquals(340, curve[5]) // the 20 s reps at 170%
        assertTrue(curve.containsKey(600))
    }
}
