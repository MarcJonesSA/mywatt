package com.mywatt.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchListTest {

    @Test
    fun `steady rides get three picks for the nearest length`() {
        val z2 = Library.byId(Plan.Z2)!!
        assertEquals(3, WatchList.forRide(z2, 52).size)
        assertTrue(WatchList.forRide(z2, 52).all { "45" in it.title })
        assertTrue(WatchList.forRide(z2, 180).all { "90" in it.title })
        assertEquals(3, WatchList.forRide(Library.byId("tempo-3x10")!!, 60).size)
    }

    @Test
    fun `interval sessions get no row`() {
        listOf("vo2-5x5", "tabata", Ladder.ID, "three-by-one").forEach {
            assertTrue(it, WatchList.forRide(Library.byId(it)!!, 60).isEmpty())
        }
    }
}
