package com.mywatt.app.data

import android.content.Context
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.PowerCurve
import com.mywatt.app.engine.RideAverages
import com.mywatt.app.engine.Trace
import com.mywatt.app.engine.RideSecond
import com.mywatt.app.engine.SessionResult
import com.mywatt.app.engine.RecoverySetting
import com.mywatt.app.engine.RepResult
import com.mywatt.app.engine.SessionController
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A session in progress, written every few seconds so that if the app dies mid-ride the
 * rider can resume it, or save what was done. One file; cleared once the result is saved.
 */
data class SessionCheckpoint(
    val sessionId: String,
    val sessionName: String,
    val ftpWatts: Int,
    val recoverySetting: RecoverySetting,
    val size: Double,
    val boostPercent: Int,
    val light: Boolean,
    val offPlan: Boolean,
    val rung: Int,
    val startedAtMs: Long,
    val blockIndex: Int,
    val reps: List<RepResult>,
    val seconds: List<RideSecond>,
) {
    /** The session rebuilt as it was, resuming at the start of the block it died in. */
    fun resume(): SessionController? {
        val library = if (rung > 0) Ladder.session(rung) else Library.byId(sessionId) ?: return null
        val session = library.build(ftpWatts, recoverySetting, boostPercent, size).copy(light = light, offPlan = offPlan)
        if (blockIndex !in session.blocks.indices) return null
        return SessionController(session, blockIndex, reps, seconds)
    }

    /** What was done, as a result ended early, for saving without resuming. */
    fun result(): SessionResult = SessionResult(
        sessionName = sessionName,
        reps = reps,
        completed = false,
        recoverySetting = recoverySetting,
        sessionId = sessionId,
        ftpWatts = ftpWatts,
        ftpTest = Library.byId(sessionId)?.ftpTest,
        powerCurve = PowerCurve.of(seconds.map { it.watts }),
        light = light,
        offPlan = offPlan,
        averages = RideAverages.of(seconds, reps),
        powerTrace = Trace.of(seconds.map { it.watts }),
        targetTrace = Trace.of(seconds.map { it.targetWatts }),
    )

    private fun toJson(): String = JSONObject()
        .put("sessionId", sessionId)
        .put("sessionName", sessionName)
        .put("ftpWatts", ftpWatts)
        .put("recoverySetting", recoverySetting.name)
        .put("size", size)
        .put("boostPercent", boostPercent)
        .put("light", light)
        .put("offPlan", offPlan)
        .put("rung", rung)
        .put("startedAtMs", startedAtMs)
        .put("blockIndex", blockIndex)
        .put("reps", JSONArray(reps.map { repJson(it) }))
        .put("rawWatts", JSONArray(seconds.map { it.watts ?: JSONObject.NULL }))
        .put("hr", JSONArray(seconds.map { it.hr ?: JSONObject.NULL }))
        .put("target", JSONArray(seconds.map { it.targetWatts ?: JSONObject.NULL }))
        .put("recovery", JSONArray(seconds.map { it.recovery }))
        .toString()

    companion object {
        private const val FILE_NAME = "session_checkpoint.json"

        private fun file(context: Context) = File(context.filesDir, FILE_NAME)

        /** Checkpoints [controller]'s session, started at [startedAtMs]; a session not from the library is not. */
        fun write(context: Context, controller: SessionController, startedAtMs: Long) {
            val session = controller.session
            val ftp = session.ftpWatts ?: return
            if (Library.byId(session.id) == null) return
            val state = controller.state.value
            val checkpoint = SessionCheckpoint(
                session.id, session.name, ftp, session.recoverySetting, session.size, session.boostPercent, session.light, session.offPlan, session.rung,
                startedAtMs, state.blockIndex, state.reps, controller.seconds,
            )
            val target = file(context)
            val temp = File(target.path + ".tmp")
            temp.writeText(checkpoint.toJson())
            temp.renameTo(target)
        }

        /** The checkpoint left by a session that never finished, or null. */
        fun read(context: Context): SessionCheckpoint? = runCatching {
            val o = JSONObject(file(context).takeIf { it.exists() }?.readText() ?: return null)
            val reps = o.getJSONArray("reps")
            val raw = o.getJSONArray("rawWatts")
            // Older checkpoints carry watts only.
            val hr = o.optJSONArray("hr")
            val target = o.optJSONArray("target")
            val recovery = o.optJSONArray("recovery")
            fun JSONArray?.intAt(i: Int): Int? = if (this == null || isNull(i)) null else getInt(i)
            SessionCheckpoint(
                sessionId = o.getString("sessionId"),
                sessionName = o.getString("sessionName"),
                ftpWatts = o.getInt("ftpWatts"),
                recoverySetting = RecoverySetting.fromName(o.getString("recoverySetting")),
                size = o.getDouble("size"),
                boostPercent = o.getInt("boostPercent"),
                light = o.optBoolean("light"),
                offPlan = o.optBoolean("offPlan"),
                rung = o.optInt("rung"),
                startedAtMs = o.getLong("startedAtMs"),
                blockIndex = o.getInt("blockIndex"),
                reps = (0 until reps.length()).map { repFromJson(reps.getJSONObject(it)) },
                seconds = (0 until raw.length()).map {
                    RideSecond(raw.intAt(it), hr.intAt(it), target.intAt(it), recovery?.optBoolean(it) == true)
                },
            )
        }.getOrNull()

        fun clear(context: Context) {
            file(context).delete()
        }

        private fun repJson(r: RepResult) = JSONObject()
            .put("repNumber", r.repNumber)
            .put("targetWatts", r.targetWatts)
            .put("seconds", r.seconds)
            .put("averageWatts", r.averageWatts ?: JSONObject.NULL)
            .put("gear", r.gear ?: JSONObject.NULL)
            .put("preHr", r.preHr ?: JSONObject.NULL)
            .put("peakHr", r.peakHr ?: JSONObject.NULL)
            .put("gateHr", r.gateHr ?: JSONObject.NULL)
            .put("hrAt60", r.hrAt60 ?: JSONObject.NULL)
            .put("hrr60", r.hrr60 ?: JSONObject.NULL)
            .put("minuteDrops", JSONArray(r.minuteDrops))
            .put("recoverySeconds", r.recoverySeconds ?: JSONObject.NULL)
            .put("gateTimedOut", r.gateTimedOut)
            .put("cadenceTarget", r.cadenceTarget ?: JSONObject.NULL)
            .put("averageCadence", r.averageCadence ?: JSONObject.NULL)

        private fun repFromJson(o: JSONObject): RepResult {
            fun int(key: String): Int? = if (o.isNull(key)) null else o.getInt(key)
            val drops = o.getJSONArray("minuteDrops")
            return RepResult(
                repNumber = o.getInt("repNumber"),
                targetWatts = o.getInt("targetWatts"),
                seconds = o.getInt("seconds"),
                averageWatts = int("averageWatts"),
                gear = int("gear"),
                preHr = int("preHr"),
                peakHr = int("peakHr"),
                gateHr = int("gateHr"),
                hrAt60 = int("hrAt60"),
                hrr60 = int("hrr60"),
                minuteDrops = (0 until drops.length()).map { drops.getInt(it) },
                recoverySeconds = int("recoverySeconds"),
                gateTimedOut = o.getBoolean("gateTimedOut"),
                cadenceTarget = int("cadenceTarget"),
                averageCadence = int("averageCadence"),
            )
        }
    }
}
