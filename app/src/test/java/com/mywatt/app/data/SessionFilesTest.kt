package com.mywatt.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SessionFilesTest {

    private val t0 = SimpleDateFormat(SessionFiles.PATTERN, Locale.US).parse("20261119_100000")!!.time
    private fun stamp(minutes: Int) = SimpleDateFormat(SessionFiles.PATTERN, Locale.US).format(Date(t0 + minutes * 60_000L))

    private val names = listOf(
        "ride_${stamp(0)}_three-by-one.csv",
        "discovery_${stamp(0)}.txt",
        "ride_${stamp(30)}_vo2-5x5.csv", // the session asked for
        "discovery_${stamp(30)}.txt",
        "ride_${stamp(50)}_vo2-5x5.csv", // a reconnect during it
        "ride_${stamp(90)}_vo2-5x5.csv", // the same session another day... later
        "discovery_${stamp(90)}.txt",
        "ride_${stamp(95)}.csv",
    )
    private val start = t0 + 32 * 60_000L
    private val end = t0 + 75 * 60_000L

    @Test
    fun `the CSVs open during the session, tagged with it`() {
        assertEquals(
            listOf("ride_${stamp(30)}_vo2-5x5.csv", "ride_${stamp(50)}_vo2-5x5.csv"),
            SessionFiles.csvs(names, "vo2-5x5", start, end),
        )
    }

    @Test
    fun `never the latest file`() {
        assertEquals(emptyList<String>(), SessionFiles.csvs(names, "tabata", start, end))
        assertEquals(listOf("ride_${stamp(0)}_three-by-one.csv"), SessionFiles.csvs(names, "three-by-one", t0 + 5 * 60_000L, t0 + 25 * 60_000L))
    }

    @Test
    fun `the Bluetooth log open when it started`() {
        assertEquals(listOf("discovery_${stamp(30)}.txt"), SessionFiles.logs(names, start, end))
    }

    @Test
    fun `a session-id that is part of another id does not match`() {
        assertEquals(emptyList<String>(), SessionFiles.csvs(listOf("ride_${stamp(30)}_vo2-5x5.csv"), "vo2", start, end))
    }
}
