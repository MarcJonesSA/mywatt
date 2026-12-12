package com.mywatt.app.engine

import com.mywatt.app.data.WeeklyHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSizeTest {

    private fun session(id: String) = Library.byId(id)!!
    private fun reps(id: String, size: Double) = session(id).build(200, size = size).blocks.filterIsInstance<Rep>()

    @Test
    fun `each session's maximum size`() {
        val expected = mapOf(
            "test-ramp" to 1.0, "test-20" to 1.0, "lead-weight" to 1.0,
            "tabata" to 2.0, "piano-fingers" to 2.0, "stepdown" to 2.0, "cadence-drills" to 2.0,
            "ronnestad-30-15" to 2.5, "vo2-5x5" to 2.5, "vo2-3x3" to 2.5, "three-by-one" to 2.5,
            "threshold-5x8" to 3.0, "sweet-spot-3x10" to 3.0, "tempo-3x10" to 3.0, "low-cadence-force" to 3.0, "z2-45" to 3.0,
        )
        expected.forEach { (id, max) -> assertEquals(id, max, session(id).maxSize, 0.0) }
    }

    @Test
    fun `size multiplies the sets, a half is half the reps`() {
        assertEquals(3, reps("three-by-one", 1.0).size)
        assertEquals(5, reps("three-by-one", 1.5).size)
        assertEquals(6, reps("three-by-one", 2.0).size)
        assertEquals(8, reps("three-by-one", 2.5).size)
    }

    @Test
    fun `size never changes targets`() {
        assertEquals(setOf(220), reps("three-by-one", 2.5).map { it.targetWatts }.toSet())
    }

    @Test
    fun `sets have a 3 minute easy break between them and are numbered`() {
        val blocks = session("three-by-one").build(200, size = 2.0).blocks
        assertEquals(1, blocks.count { it is Easy && it.seconds == LibrarySession.SET_BREAK_SECONDS })
        assertEquals(2, blocks.filterIsInstance<Rep>().maxOf { it.set })
        assertTrue(blocks.first() is WarmUp)
        assertTrue(blocks.last() is CoolDown)
        // A session already in sets keeps counting them.
        assertEquals(6, reps("ronnestad-30-15", 2.0).maxOf { it.set })
    }

    @Test
    fun `a steady ride stretches its one block, with no sets`() {
        assertEquals(listOf(45 * 90), reps("z2-45", 1.5).map { it.seconds })
        assertEquals(0, session("z2-45").build(200, size = 3.0).blocks.count { it is Easy })
    }

    @Test
    fun `Z2 45 also rides two to three hours of steady`() {
        val z2 = session("z2-45")
        val long = z2.sizes.drop(LibrarySession.SIZES.size)
        assertEquals(listOf("2 h", "2.5 h", "3 h"), long.map { z2.sizeLabel(it) })
        assertEquals(listOf(7200, 9000, 10800), long.map { reps("z2-45", it).single().seconds })
        assertEquals("1.5 reps", z2.sizeLabel(1.5))
        assertEquals("1 rep", z2.sizeLabel(1.0))
    }

    @Test
    fun `no other session goes above 3x`() {
        Library.sessions.filter { it.id != "z2-45" }.forEach { assertTrue(it.id, it.sizes.all { s -> s <= 3.0 }) }
    }

    @Test
    fun `duration grows with size`() {
        val s = session("three-by-one")
        assertEquals(17, s.minutes(1.0))
        assertTrue(s.minutes(2.0) > s.minutes(1.5) && s.minutes(1.5) > s.minutes(1.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a size above the maximum is refused`() {
        session("lead-weight").build(200, size = 1.5)
    }

    @Test
    fun `default size follows the hours band, capped at the session maximum`() {
        assertEquals(1.0, Plan.defaultSize(null, "vo2-5x5"), 0.0)
        assertEquals(1.0, Plan.defaultSize(WeeklyHours.UNDER_3, "vo2-5x5"), 0.0)
        assertEquals(1.5, Plan.defaultSize(WeeklyHours.H3_TO_5, "vo2-5x5"), 0.0)
        assertEquals(2.0, Plan.defaultSize(WeeklyHours.H5_TO_8, "vo2-5x5"), 0.0)
        assertEquals(2.0, Plan.defaultSize(WeeklyHours.OVER_8, "vo2-5x5"), 0.0)
        assertEquals(1.0, Plan.defaultSize(WeeklyHours.OVER_8, "lead-weight"), 0.0)
        assertEquals(1.0, Plan.defaultSize(WeeklyHours.OVER_8, Plan.RAMP), 0.0)
    }

    @Test
    fun `the plan stores each day's size`() {
        val days = Plan.generate(null, WeeklyHours.H3_TO_5, 0, 2)
        assertEquals(1.0, days.first().size, 0.0) // the ramp test
        assertTrue(days.filter { it.sessionId == Plan.Z2 }.all { it.size == 1.5 })
    }
}
