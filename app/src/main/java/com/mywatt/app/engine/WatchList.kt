package com.mywatt.app.engine

import java.net.URLEncoder
import kotlin.math.abs

/**
 * Something to watch on a steady ride: three picks per ride length, opened in YouTube. Only
 * Z2 and Tempo get them (re-entry and eased days ride Z2); interval sessions never do.
 *
 * The links are placeholders, YouTube searches for each title, until real ones go in.
 */
object WatchList {

    data class Video(val title: String, val url: String)

    private fun search(title: String) = Video(title, "https://www.youtube.com/results?search_query=" + URLEncoder.encode(title, "UTF-8"))

    /** By ride length in minutes. */
    private val BY_MINUTES = mapOf(
        45 to listOf(search("Pick 1 for 45 min"), search("Pick 2 for 45 min"), search("Pick 3 for 45 min")),
        60 to listOf(search("Pick 1 for 60 min"), search("Pick 2 for 60 min"), search("Pick 3 for 60 min")),
        90 to listOf(search("Pick 1 for 90 min"), search("Pick 2 for 90 min"), search("Pick 3 for 90 min")),
    )

    private val STEADY = setOf(Plan.Z2, "tempo-3x10")

    /** The three picks for [session] at about [minutes] long, or none for an interval session. */
    fun forRide(session: LibrarySession, minutes: Int): List<Video> =
        if (session.id in STEADY) BY_MINUTES.minBy { abs(it.key - minutes) }.value else emptyList()
}
