package com.mywatt.app.engine

import com.mywatt.app.data.EntryProfile
import com.mywatt.app.data.WeeklyHours
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanTest {

    private val start = 20_000L

    private fun plan(entry: EntryProfile?, hours: WeeklyHours? = WeeklyHours.H3_TO_5, weeks: Int = 40) =
        Plan.generate(entry, hours, start, weeks)

    private fun week(days: List<PlannedDay>, n: Int) = days.subList((n - 1) * 7, n * 7)
    private fun hard(week: List<PlannedDay>) = week.filter { Plan.isHard(it) }.map { it.sessionId }

    @Test
    fun `every session in the plan is in the library`() {
        for (entry in EntryProfile.entries + listOf(null)) for (hours in WeeklyHours.entries) {
            plan(entry, hours).mapNotNull { it.sessionId }.forEach { id ->
                assertTrue("$entry $hours $id", Library.byId(id) != null)
            }
        }
    }

    @Test
    fun `same inputs give the same plan`() {
        assertEquals(plan(EntryProfile.PLATEAU), plan(EntryProfile.PLATEAU))
    }

    @Test
    fun `days run on from the start day with no gaps`() {
        val days = plan(EntryProfile.TRAINED, weeks = 3)
        assertEquals((start until start + 21).toList(), days.map { it.epochDay })
    }

    @Test
    fun `hours band sets rides and hard sessions a week`() {
        val expected = mapOf(
            WeeklyHours.UNDER_3 to (3 to 2),
            WeeklyHours.H3_TO_5 to (4 to 2),
            WeeklyHours.H5_TO_8 to (5 to 2),
            WeeklyHours.OVER_8 to (6 to 3),
        )
        expected.forEach { (hours, ridesHard) ->
            val days = plan(EntryProfile.TRAINED, hours)
            for (n in 1..40) {
                val w = week(days, n)
                assertEquals("$hours week $n rides", ridesHard.first, w.count { !it.isRest })
                // Z2 can fill a hard slot only in the re-entry or easy weeks, not here.
                assertEquals("$hours week $n hard", ridesHard.second, hard(w).size)
            }
        }
    }

    @Test
    fun `no hours band plans as under 3 hours`() {
        assertEquals(plan(EntryProfile.LONG_BREAK, WeeklyHours.UNDER_3), plan(EntryProfile.LONG_BREAK, null))
    }

    @Test
    fun `hard days are never back to back`() {
        for (hours in WeeklyHours.entries) {
            val days = plan(EntryProfile.TRAINED, hours)
            days.zipWithNext().forEach { (a, b) -> assertTrue("$hours ${a.epochDay}", !(Plan.isHard(a) && Plan.isHard(b))) }
        }
    }

    @Test
    fun `trained and plateau ride the ramp test first then Base`() {
        for (entry in listOf(EntryProfile.TRAINED, EntryProfile.PLATEAU, EntryProfile.OTHER_SPORT_FIT, null)) {
            val days = plan(entry)
            assertEquals("$entry", Plan.RAMP, days.first().sessionId)
            assertEquals("Base", days.first().blockName)
            assertEquals(1, days.first().weekInBlock)
            assertEquals(8, days.first().blockWeeks)
        }
    }

    @Test
    fun `blocks run Base Anaerobic VO2 Threshold then repeat`() {
        val days = plan(EntryProfile.TRAINED, weeks = 40)
        val names = (1..40 step 8).map { week(days, it).first().blockName }
        assertEquals(listOf("Base", "Anaerobic", "VO2", "Threshold", "Base"), names)
    }

    @Test
    fun `each block has its stimulus then two reset weeks ending in a ramp test`() {
        val days = plan(EntryProfile.TRAINED, weeks = 32)
        assertEquals(setOf("tempo-3x10", "low-cadence-force"), (2..6).flatMap { hard(week(days, it)) }.toSet())
        assertEquals(setOf("piano-fingers", "lead-weight", "tabata"), (9..14).flatMap { hard(week(days, it)) }.toSet())
        assertEquals(setOf("ronnestad-30-15", "vo2-5x5", "stepdown"), (17..22).flatMap { hard(week(days, it)) }.toSet())
        assertEquals(setOf(Ladder.ID, "sweet-spot-3x10", "tempo-3x10"), (25..30).flatMap { hard(week(days, it)) }.toSet())
        // The ladder is the spine: the first hard day of every stimulus week.
        (25..30).forEach { assertEquals(Ladder.ID, hard(week(days, it)).first()) }
        for (blockEnd in listOf(8, 16, 24, 32)) {
            assertEquals(listOf("ronnestad-30-15", "vo2-3x3"), hard(week(days, blockEnd - 1)))
            assertEquals(listOf("ronnestad-30-15", Plan.RAMP), hard(week(days, blockEnd)))
        }
    }

    @Test
    fun `eight plus hours gets three hard sessions`() {
        val days = plan(EntryProfile.TRAINED, WeeklyHours.OVER_8)
        assertEquals(listOf(Plan.RAMP, "low-cadence-force", "tempo-3x10"), hard(week(days, 1)))
    }

    @Test
    fun `long break re-enters for four weeks then starts Base`() {
        val days = plan(EntryProfile.LONG_BREAK)
        assertEquals(listOf("cadence-drills"), hard(week(days, 1)))
        assertEquals(listOf("three-by-one", "cadence-drills"), hard(week(days, 2)))
        assertEquals(listOf("three-by-one", "cadence-drills"), hard(week(days, 3)))
        assertEquals(listOf("ronnestad-30-15", Plan.RAMP), hard(week(days, 4)))
        (1..4).forEach { assertEquals("Re-entry", week(days, it).first().blockName) }
        assertEquals(4, days.first().blockWeeks)
        assertEquals("Base", week(days, 5).first().blockName)
        // The re-entry block ends in a ramp test, so Base does not start with another.
        assertEquals(listOf("tempo-3x10", "low-cadence-force"), hard(week(days, 5)))
    }

    @Test
    fun `beginner re-enters for six weeks`() {
        val days = plan(EntryProfile.BEGINNER)
        assertEquals(listOf("cadence-drills"), hard(week(days, 1)))
        assertEquals(listOf("ronnestad-30-15", "cadence-drills"), hard(week(days, 4)))
        assertEquals(listOf("three-by-one", "cadence-drills"), hard(week(days, 5)))
        assertEquals(listOf("three-by-one", Plan.RAMP), hard(week(days, 6)))
        assertEquals(6, days.first().blockWeeks)
        assertEquals("Base", week(days, 7).first().blockName)
    }

    @Test
    fun `short break rides one easy week then the ramp test`() {
        val days = plan(EntryProfile.SHORT_BREAK)
        val easy = week(days, 1)
        assertTrue(easy.all { it.isRest || it.sessionId == Plan.Z2 })
        assertEquals("Easy week", easy.first().blockName)
        assertEquals(4, easy.count { !it.isRest })
        assertEquals(Plan.RAMP, week(days, 2).first().sessionId)
        assertEquals("Base", week(days, 2).first().blockName)
    }

    @Test
    fun `easing back swaps hard sessions in the window for Z2`() {
        val days = plan(EntryProfile.TRAINED)
        val eased = Plan.easeBack(days, start + 3, start + 10)
        eased.forEachIndexed { i, day ->
            val inWindow = day.epochDay in (start + 3) until (start + 10)
            if (inWindow && Plan.isHard(days[i])) {
                assertEquals(Plan.Z2, day.sessionId)
                assertTrue(day.easing)
            } else {
                assertEquals(days[i], day)
            }
        }
        assertTrue(eased.count { it.easing } > 0)
    }

    @Test
    fun `asks about a gap from 14 days, once per gap`() {
        assertTrue(!Plan.asksAboutGap(lastDay = null, today = 100, answeredForDay = null))
        assertTrue(!Plan.asksAboutGap(lastDay = 87, today = 100, answeredForDay = null))
        assertTrue(Plan.asksAboutGap(lastDay = 86, today = 100, answeredForDay = null))
        assertTrue(!Plan.asksAboutGap(lastDay = 86, today = 100, answeredForDay = 86))
        // A later gap, after riding again, asks again.
        assertTrue(Plan.asksAboutGap(lastDay = 120, today = 140, answeredForDay = 86))
    }

    @Test
    fun `ill or injured eases for 10 days, every other answer for 7`() {
        GapReason.entries.forEach { reason ->
            assertEquals(reason.name, if (reason == GapReason.ILL) 10 else 7, reason.easeDays)
        }
        val days = plan(EntryProfile.TRAINED, WeeklyHours.OVER_8)
        val eased = Plan.easeBack(days, start, start + GapReason.ILL.easeDays)
        assertTrue(eased.take(10).none { Plan.isHard(it) })
        assertTrue(Plan.isHard(eased[10]) || eased.drop(10).take(7).any { Plan.isHard(it) })
    }

    @Test
    fun `the plan cuts into blocks with their sessions`() {
        val blocks = Plan.blocks(plan(EntryProfile.LONG_BREAK, weeks = 4 + 16))
        assertEquals(listOf("Re-entry", "Base", "Anaerobic"), blocks.map { it.name })
        assertEquals(listOf(4, 8, 8), blocks.map { it.weeks })
        assertEquals(listOf(4 * 7, 8 * 7, 8 * 7), blocks.map { it.days.size })
        val base = blocks[1].sessions.map { it.sessionId }
        assertEquals(base.distinct(), base)
        assertTrue(base.containsAll(listOf("tempo-3x10", "low-cadence-force", Plan.Z2, Plan.RAMP)))
    }

    @Test
    fun `a block that follows one of the same name still starts afresh`() {
        val days = plan(EntryProfile.TRAINED, weeks = 16).map { it.copy(blockName = "Same") }
        assertEquals(2, Plan.blocks(days).size)
    }
}
