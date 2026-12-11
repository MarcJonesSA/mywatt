package com.mywatt.app.engine

/**
 * The Threshold Ladder: the Threshold block's spine, one session whose rung the plan
 * chooses. Every rung is time at [PERCENT]% FTP with fixed (not gated) easy recoveries:
 * 3 min on rungs 1-4, 5 min on 5-7. The rider climbs a rung a week while every rep is
 * green and repeats the rung otherwise.
 */
object Ladder {

    const val ID = "threshold-ladder"
    const val PERCENT = 97

    /** One rung: [reps] × [minutes] min with [recoveryMinutes] easy between. */
    data class Rung(val reps: Int, val minutes: Int, val recoveryMinutes: Int) {
        /** "4×6". */
        val label: String get() = "$reps×$minutes"
    }

    val RUNGS = listOf(
        Rung(6, 4, 3), Rung(5, 5, 3), Rung(4, 6, 3), Rung(4, 8, 3),
        Rung(3, 10, 5), Rung(2, 15, 5), Rung(1, 20, 5),
    )

    /** The library session [id], or the ladder at [rung] for the ladder. */
    fun resolve(id: String, rung: Int): LibrarySession? = if (id == ID) session(rung) else Library.byId(id)

    /** The rung a rider starts on: 3 for one already training, 1 for everyone else. */
    fun startRung(trained: Boolean): Int = if (trained) 3 else 1

    /** The ladder session at [rung] (1-based), named with it, e.g. "Threshold Ladder 4×6". */
    fun session(rung: Int): LibrarySession {
        val base = Library.byId(ID)!!
        val r = RUNGS[rung.coerceIn(1, RUNGS.size) - 1]
        val text = "${r.reps} x [rep ${r.minutes}m @$PERCENT] between [easy ${r.recoveryMinutes}m @55]"
        val warm = base.blocks.takeWhile { it is WarmUpStep }
        val cool = base.blocks.takeLastWhile { it is CoolDownStep }
        return base.copy(name = "${base.name} ${r.label}", blocks = warm + Library.parseBlocks(text) + cool, rung = rung)
    }

    /**
     * The rung after a ladder ridden at [rung] with [reps]: one up (to the top) when every
     * rep was green, unless the ladder already moved up this week; else the same rung.
     */
    fun next(rung: Int, reps: List<RepResult>, advancedThisWeek: Boolean): Int =
        if (!advancedThisWeek && reps.isNotEmpty() && reps.all { it.band == Band.GREEN }) {
            (rung + 1).coerceAtMost(RUNGS.size)
        } else {
            rung
        }
}
