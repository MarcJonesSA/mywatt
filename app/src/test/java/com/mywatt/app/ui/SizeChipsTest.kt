package com.mywatt.app.ui

import com.mywatt.app.engine.Library
import com.mywatt.app.engine.LibrarySession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SizeChipsTest {

    // Regression: the chips asked every size for its minutes, and a session with a maximum
    // under 3 sets (Cadence Drills, max 2) threw on 2.5, crashing the Plan tab on launch.
    @Test
    fun `every session's chips build, greyed sizes without minutes`() {
        Library.sessions.forEach { session ->
            val chips = sizeChipRows(session, 250).flatten()
            chips.forEach { chip ->
                if (chip.size in session.sizes) {
                    assertTrue(session.id, chip.minutes!! > 0)
                } else {
                    assertNull(session.id, chip.minutes)
                }
            }
            assertEquals(session.id, LibrarySession.SIZES, sizeChipRows(session, 250).first().map { it.size })
        }
    }

    @Test
    fun `cadence drills grey out 2,5 and 3 sets`() {
        val chips = sizeChipRows(Library.byId("cadence-drills")!!, 250).single()
        assertEquals(listOf(true, true, true, false, false), chips.map { it.minutes != null })
        assertEquals("2.5 reps", chips[3].label)
    }

    @Test
    fun `Z2 adds a row of long rides`() {
        val rows = sizeChipRows(Library.byId("z2-45")!!, 250)
        assertEquals(listOf("2 h", "2.5 h", "3 h"), rows[1].map { it.label })
        assertEquals(listOf(120, 150, 180), rows[1].map { it.minutes!! - rows[0][0].minutes!! + 45 })
    }
}
