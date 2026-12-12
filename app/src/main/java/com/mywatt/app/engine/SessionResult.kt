package com.mywatt.app.engine

/**
 * What a session produced, built when the cool-down finishes or the rider ends early.
 * Only completed reps are included; a rep cut short by End is dropped.
 */
data class SessionResult(
    val sessionName: String,
    val reps: List<RepResult>,
    /** True if every block ran to the end, false if the rider pressed End. */
    val completed: Boolean,
    /** The recovery setting the session's HR gates used. */
    val recoverySetting: RecoverySetting = RecoverySetting.DEFAULT,
    /** Library id of the session, empty for one built by hand. */
    val sessionId: String = "",
    /** The FTP the session's targets were worked out from, if it was built from FTP. */
    val ftpWatts: Int? = null,
    /** Which FTP test this was, if any. */
    val ftpTest: FtpTest? = null,
    /** Best average watts by duration in seconds; see [PowerCurve]. */
    val powerCurve: Map<Int, Int> = emptyMap(),
    /** See [Session.light]. */
    val light: Boolean = false,
    /** See [Session.offPlan]. */
    val offPlan: Boolean = false,
    /** Null for a result rebuilt without its seconds. */
    val averages: RideAverages? = null,
    /** Power and target over the session; see [Trace]. */
    val powerTrace: List<Int?> = emptyList(),
    val targetTrace: List<Int?> = emptyList(),
) {
    /** The highest HR seen in the session (a rep's peak, which runs 30 s past it); null without a strap. */
    val highestHr: Int? get() = reps.mapNotNull { it.peakHr }.maxOrNull()

    /** For an FTP test, the estimate it produced; null otherwise or if the test fell short. */
    val ftpEstimate: Int? get() = ftpTest?.estimate(reps)

    /** This result with what its [seconds] give: power curve, averages and traces. */
    fun withSeconds(seconds: List<RideSecond>): SessionResult = copy(
        powerCurve = PowerCurve.of(seconds.map { it.watts }),
        averages = RideAverages.of(seconds, reps),
        powerTrace = Trace.of(seconds.map { it.watts }),
        targetTrace = Trace.of(seconds.map { it.targetWatts }),
    )

    /** One line summing the session up, e.g. "All 3 reps on target · Recovery 60 / 65 / 72 s". */
    val verdict: String get() = if (ftpTest != null) testVerdict(ftpTest, reps, completed) else verdict(reps, completed)

    companion object {
        fun of(state: SessionState, completed: Boolean, seconds: List<RideSecond> = emptyList()): SessionResult = SessionResult(
            sessionName = state.session.name,
            reps = state.reps,
            completed = completed,
            recoverySetting = state.session.recoverySetting,
            sessionId = state.session.id,
            ftpWatts = state.session.ftpWatts,
            ftpTest = state.session.ftpTest,
            light = state.session.light,
            offPlan = state.session.offPlan,
        ).withSeconds(seconds)

        /** The verdict for an FTP test: the estimate and what it was worked out from. */
        fun testVerdict(test: FtpTest, reps: List<RepResult>, completed: Boolean): String {
            val parts = ArrayList<String>()
            val estimate = test.estimate(reps)
            parts += if (estimate != null) "FTP estimate $estimate W" else "No FTP estimate"
            reps.lastOrNull()?.let { last ->
                parts += when (test) {
                    FtpTest.RAMP -> "Last full step ${last.targetWatts} W"
                    FtpTest.TWENTY_MINUTE -> "20 min average ${last.averageWatts?.toString() ?: "--"} W"
                }
            }
            if (!completed) parts += "Ended early"
            return parts.joinToString(" · ")
        }

        /**
         * The verdict text: how many reps were on target (green), the recovery times in
         * order, which reps' gates timed out, and whether the session was ended early.
         */
        fun verdict(reps: List<RepResult>, completed: Boolean): String {
            if (reps.isEmpty()) return if (completed) "No reps" else "Ended before the first rep"
            val parts = ArrayList<String>()
            val onTarget = reps.count { it.band == Band.GREEN }
            val noPower = reps.count { it.averageWatts == null }
            parts += if (onTarget == reps.size) {
                "All ${reps.size} reps on target"
            } else {
                "$onTarget of ${reps.size} reps on target"
            }
            if (noPower > 0) parts += "$noPower without power data"
            val recoveries = reps.mapNotNull { it.recoverySeconds }
            if (recoveries.isNotEmpty()) parts += "Recovery " + recoveries.joinToString(" / ") + " s"
            val timedOut = reps.filter { it.gateTimedOut }
            if (timedOut.isNotEmpty()) {
                parts += "Gate timed out on rep " + timedOut.joinToString(", ") { it.repNumber.toString() }
            }
            if (!completed) parts += "Ended early"
            return parts.joinToString(" · ")
        }
    }
}
