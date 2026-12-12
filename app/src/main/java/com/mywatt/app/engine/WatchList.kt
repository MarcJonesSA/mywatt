package com.mywatt.app.engine

import kotlin.math.abs

/**
 * Something to watch on a steady ride: three picks per ride length, opened in YouTube. Only
 * Z2 and Tempo get them (re-entry and eased days ride Z2); interval sessions never do.
 */
object WatchList {

    data class Video(val title: String, val url: String)

    // TODO: replace each placeholder with a real title and its YouTube link
    // (https://www.youtube.com/watch?v=...). Keep three per length.
    private val BY_MINUTES = mapOf(
        45 to listOf(
            Video(title = "Pick 1 for 45 min", url = "https://www.youtube.com/results?search_query=45+minute+documentary"),
            Video(title = "Pick 2 for 45 min", url = "https://www.youtube.com/results?search_query=45+minute+documentary"),
            Video(title = "Pick 3 for 45 min", url = "https://www.youtube.com/results?search_query=45+minute+documentary"),
        ),
        60 to listOf(
            Video(title = "Pick 1 for 60 min", url = "https://www.youtube.com/results?search_query=1+hour+documentary"),
            Video(title = "Pick 2 for 60 min", url = "https://www.youtube.com/results?search_query=1+hour+documentary"),
            Video(title = "Pick 3 for 60 min", url = "https://www.youtube.com/results?search_query=1+hour+documentary"),
        ),
        90 to listOf(
            Video(title = "Pick 1 for 90 min", url = "https://www.youtube.com/results?search_query=90+minute+documentary"),
            Video(title = "Pick 2 for 90 min", url = "https://www.youtube.com/results?search_query=90+minute+documentary"),
            Video(title = "Pick 3 for 90 min", url = "https://www.youtube.com/results?search_query=90+minute+documentary"),
        ),
    )

    private val STEADY = setOf(Plan.Z2, "tempo-3x10")

    /** The three picks for [session] at about [minutes] long, or none for an interval session. */
    fun forRide(session: LibrarySession, minutes: Int): List<Video> =
        if (session.id in STEADY) BY_MINUTES.minBy { abs(it.key - minutes) }.value else emptyList()
}
