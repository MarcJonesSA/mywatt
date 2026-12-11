package com.mywatt.app.engine

import com.mywatt.app.data.EntryProfile
import com.mywatt.app.data.WeeklyHours

/**
 * One day of the plan. Days are counted as epoch days (days since 1970-01-01), so the
 * plan needs no calendar. [sessionId] is a [Library] id, or null for a rest day.
 * [easing] marks a hard session swapped for Z2 after a gap (see [Plan.easeBack]). [size]
 * is how many base sets it is ridden at (see [LibrarySession.steps]).
 */
data class PlannedDay(
    val epochDay: Long,
    val sessionId: String?,
    val blockName: String,
    val weekInBlock: Int,
    val blockWeeks: Int,
    val easing: Boolean = false,
    val size: Double = 1.0,
) {
    val isRest: Boolean get() = sessionId == null
}

/**
 * One block of the plan for the Plan tab: its [days] in order, and each session it rides
 * once, as the first day it is planned (so with its planned size).
 */
data class PlanBlock(val name: String, val days: List<PlannedDay>) {
    val firstDay: Long get() = days.first().epochDay
    val weeks: Int get() = days.first().blockWeeks
    val sessions: List<PlannedDay> get() = days.filter { it.sessionId != null }.distinctBy { it.sessionId }
}

/** A flat day's choice: the planned session eased, or swapped for an easy one. Both are light. */
enum class Light { NONE, EASED, SWAPPED }

/** The two progression dials: one more half set, or targets up 5%. */
enum class Progression { SIZE, TARGET }

/** What the rider says they were doing during a gap, and how many days of Z2 it earns. */
enum class GapReason(val label: String, val easeDays: Int) {
    HOLIDAY("Holiday, no riding", 7),
    OUTSIDE("Riding outside", 7),
    OTHER_SPORT("Other sport or gym", 7),
    ILL("Ill or injured", 10),
    BUSY("Just busy", 7),
}

/**
 * The training plan, worked out from where the rider is starting and how much they ride.
 * Deterministic: the same inputs and start day always give the same days.
 *
 * Main blocks are 8 weeks: 6 of one stimulus, then 2 VO2 reset weeks, with a ramp test as
 * the last hard session. Year one runs Base, Anaerobic, VO2, Threshold, then repeats.
 * LONG_BREAK and BEGINNER start with a re-entry block ending in a ramp test; SHORT_BREAK
 * with one easy week; everyone else rides the ramp test first. Targets are not stored:
 * each session is built from the FTP of the day it is ridden, so a new FTP re-scales
 * every planned session with nothing to rewrite.
 */
object Plan {

    const val Z2 = "z2-45"
    private const val TEMPO = "tempo-3x10"
    const val RAMP = "test-ramp"
    private const val CADENCE = "cadence-drills"
    private const val THREE_BY_ONE = "three-by-one"
    private const val THIRTY_FIFTEEN = "ronnestad-30-15"

    const val BLOCK_WEEKS = 8
    private const val STIMULUS_WEEKS = 6
    private val RESET = listOf(THIRTY_FIFTEEN, "vo2-3x3")

    /**
     * A main block: hard sessions for the first and second half of its 6 stimulus weeks. A
     * [spine] is the first hard session of every stimulus week, the pool filling the rest.
     */
    private class Block(val name: String, val early: List<String>, val late: List<String> = early, val spine: String? = null)

    private val YEAR = listOf(
        Block("Base", listOf("tempo-3x10", "low-cadence-force")),
        Block("Anaerobic", listOf("piano-fingers", "lead-weight", "tabata")),
        Block("VO2", listOf(THIRTY_FIFTEEN, "vo2-5x5", "stepdown")),
        Block("Threshold", listOf("sweet-spot-3x10", TEMPO), spine = Ladder.ID),
    )

    /** One planned week: its hard sessions in order, the rest of its rides are Z2. */
    private class Week(val blockName: String, val weekInBlock: Int, val blockWeeks: Int, val hard: List<String>)

    /** Rides a week for each hours band (hard sessions included). */
    fun ridesPerWeek(hours: WeeklyHours): Int = when (hours) {
        WeeklyHours.UNDER_3 -> 3
        WeeklyHours.H3_TO_5 -> 4
        WeeklyHours.H5_TO_8 -> 5
        WeeklyHours.OVER_8 -> 6
    }

    fun hardPerWeek(hours: WeeklyHours): Int = if (hours == WeeklyHours.OVER_8) 3 else 2

    /**
     * The size [sessionId] is planned at for the hours band: under 3 h (or no band) 1×,
     * 3-5 h 1.5×, more 2×, never above the session's own maximum.
     */
    fun defaultSize(hours: WeeklyHours?, sessionId: String?): Double {
        val wanted = when (hours) {
            null, WeeklyHours.UNDER_3 -> 1.0
            WeeklyHours.H3_TO_5 -> 1.5
            WeeklyHours.H5_TO_8, WeeklyHours.OVER_8 -> 2.0
        }
        return minOf(wanted, sessionId?.let { Library.byId(it) }?.maxSize ?: 1.0)
    }

    /**
     * [weeks] weeks of plan from [startDay]. A rider not riding now has no hours band and
     * plans as under 3 hours; one who skipped the questions plans as already training.
     */
    fun generate(entry: EntryProfile?, hours: WeeklyHours?, startDay: Long, weeks: Int): List<PlannedDay> {
        val band = hours ?: WeeklyHours.UNDER_3
        val hardCount = hardPerWeek(band)
        val plan = weeks(entry, hardCount, weeks)
        val hardDays = if (hardCount == 3) listOf(0, 2, 4) else listOf(0, 3)
        val z2Days = listOf(5, 1, 6, 2, 4, 3).filter { it !in hardDays }.take(ridesPerWeek(band) - hardCount)
        return plan.flatMapIndexed { w, week ->
            (0 until 7).map { d ->
                val id = when (d) {
                    in hardDays -> week.hard[hardDays.indexOf(d)]
                    in z2Days -> Z2
                    else -> null
                }
                PlannedDay(startDay + w * 7L + d, id, week.blockName, week.weekInBlock, week.blockWeeks, size = defaultSize(hours, id))
            }
        }
    }

    private fun weeks(entry: EntryProfile?, hardCount: Int, count: Int): List<Week> {
        val out = ArrayList<Week>()
        when (entry) {
            EntryProfile.LONG_BREAK -> out += reEntry(4, hardCount)
            EntryProfile.BEGINNER -> out += reEntry(6, hardCount)
            EntryProfile.SHORT_BREAK -> out += Week("Easy week", 1, 1, List(hardCount) { Z2 })
            else -> Unit
        }
        val rampFirst = entry != EntryProfile.LONG_BREAK && entry != EntryProfile.BEGINNER
        var blockIndex = 0
        while (out.size < count) {
            val block = YEAR[blockIndex % YEAR.size]
            for (w in 1..BLOCK_WEEKS) {
                val pool = when {
                    w > STIMULUS_WEEKS -> RESET
                    w > STIMULUS_WEEKS / 2 -> block.late
                    else -> block.early
                }
                // The spine takes the first slot; the pool rotates through the others.
                val spine = block.spine?.takeIf { w <= STIMULUS_WEEKS }
                val fromPool = if (spine != null) hardCount - 1 else hardCount
                val hard = MutableList(hardCount) { slot ->
                    val poolSlot = slot - (hardCount - fromPool)
                    if (poolSlot < 0) spine!! else pool[((w - 1) * fromPool + poolSlot) % pool.size]
                }
                if (w == 1 && blockIndex == 0 && rampFirst) hard[0] = RAMP
                if (w == BLOCK_WEEKS) hard[hardCount - 1] = RAMP
                out += Week(block.name, w, BLOCK_WEEKS, hard)
            }
            blockIndex++
        }
        return out.take(count)
    }

    /**
     * Z2 and cadence work; Three by One from week 2, 30/15 in week 4, and a ramp test as
     * the last hard session of the block.
     */
    private fun reEntry(weeks: Int, hardCount: Int): List<Week> = (1..weeks).map { w ->
        val hard = MutableList(hardCount) { Z2 }
        hard[0] = when {
            w == 1 -> CADENCE
            w == 4 -> THIRTY_FIFTEEN
            else -> THREE_BY_ONE
        }
        if (w > 1) hard[1] = CADENCE
        if (w == weeks) hard[hardCount - 1] = RAMP
        Week("Re-entry", w, weeks, hard)
    }

    /** The target dial: rep targets up by this share, once per FTP. */
    const val BOOST_PERCENT = 5

    /** The size dial: one step up. */
    const val SIZE_STEP = 0.5

    /** Size is offered before targets until a session is ridden at this size. */
    const val SIZE_BEFORE_TARGET_UNTIL = 2.0

    /**
     * The one progression to offer on a session in [region] planned at [size], or null.
     * Only after its last ride to the end ([lastReps]) was all green with no HR gate timed
     * out, and not in a week that has already had one ([progressedThisWeek]). Size first
     * while under [SIZE_BEFORE_TARGET_UNTIL] and the session's [maxSize] allows, then
     * target, once ([boosted]). Tests and endurance rides never progress.
     */
    fun progression(
        region: Region,
        lastReps: List<RepResult>?,
        size: Double,
        maxSize: Double,
        boosted: Boolean,
        progressedThisWeek: Boolean,
    ): Progression? {
        if (region == Region.Test || region == Region.Endurance || progressedThisWeek) return null
        if (lastReps.isNullOrEmpty() || !lastReps.all { it.band == Band.GREEN && !it.gateTimedOut }) return null
        return when {
            size < SIZE_BEFORE_TARGET_UNTIL && size + SIZE_STEP <= maxSize -> Progression.SIZE
            !boosted -> Progression.TARGET
            else -> null
        }
    }

    /** [days] cut into blocks: a new one starts wherever the block name changes or its weeks restart. */
    fun blocks(days: List<PlannedDay>): List<PlanBlock> {
        val out = ArrayList<PlanBlock>()
        var current = ArrayList<PlannedDay>()
        days.forEach { day ->
            val prev = current.lastOrNull()
            if (prev != null && (day.blockName != prev.blockName || day.weekInBlock < prev.weekInBlock)) {
                out += PlanBlock(prev.blockName, current)
                current = ArrayList()
            }
            current += day
        }
        if (current.isNotEmpty()) out += PlanBlock(current.first().blockName, current)
        return out
    }

    /** What a block does for the rider, in one line. */
    fun adaptation(blockName: String): String = when (blockName) {
        "Base" -> "Aerobic engine and pedalling force: more watts for the same effort."
        "Anaerobic" -> "Short, very hard efforts: a bigger punch that recovers faster."
        "VO2" -> "Time near your ceiling: a higher VO2max lifts everything under it."
        "Threshold" -> "Longer at threshold: hold more watts for longer, a rung a week."
        "Re-entry" -> "Back to riding regularly: easy aerobic work and cadence first."
        else -> "An easy week to get the legs turning again."
    }

    /** "Go 85%": rep targets down by this share. */
    const val EASED_PERCENT = -15

    /** "Go 85%" also makes the HR gate one notch easier, Building staying Building. */
    fun easier(setting: RecoverySetting): RecoverySetting = RecoverySetting.entries[maxOf(0, setting.ordinal - 1)]

    /**
     * "Swap for easy": Tempo for a Threshold session, Z2 45 for anything else, at the size
     * closest to [planned]'s minutes at [plannedSize]; null for a ride that is already Z2.
     */
    fun easySwap(planned: LibrarySession, plannedSize: Double): Pair<LibrarySession, Double>? {
        if (planned.id == Z2) return null
        val easy = Library.byId(if (planned.region == Region.Threshold) TEMPO else Z2)!!
        val minutes = planned.minutes(plannedSize)
        return easy to easy.sizes.minBy { kotlin.math.abs(easy.minutes(it) - minutes) }
    }

    /** Days without a completed session before the app asks what happened. */
    const val GAP_DAYS = 14

    /**
     * True if the rider should be asked about a gap: their last completed session was on
     * [lastDay], at least [GAP_DAYS] before [today], and they have not yet answered for it.
     */
    fun asksAboutGap(lastDay: Long?, today: Long, answeredForDay: Long?): Boolean =
        lastDay != null && today - lastDay >= GAP_DAYS && answeredForDay != lastDay

    /** True for anything harder than a Z2 ride; rest days are not sessions. */
    fun isHard(day: PlannedDay): Boolean = day.sessionId != null && day.sessionId != Z2

    /** [days] with every hard session from [fromDay] up to (not including) [untilDay] swapped for Z2. */
    fun easeBack(days: List<PlannedDay>, fromDay: Long, untilDay: Long): List<PlannedDay> = days.map { day ->
        // Z2 can be ridden at any size, so the planned size carries over.
        if (day.epochDay in fromDay until untilDay && isHard(day)) day.copy(sessionId = Z2, easing = true) else day
    }
}
