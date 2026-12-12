package com.mywatt.app.ui

import android.app.Activity
import android.widget.LinearLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.R
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.engine.Block
import com.mywatt.app.engine.LibrarySession
import com.mywatt.app.engine.Ramp
import com.mywatt.app.engine.Recovery
import com.mywatt.app.engine.Rep
import com.mywatt.app.engine.RepKind
import com.mywatt.app.engine.Session

/**
 * The box that confirms a session before it starts: why, the FTP its targets come from,
 * the targets, a profile and size chips starting at [size]. Start hands back the size
 * picked; Change FTP edits settings ([onFtpChanged]) and asks again. With no FTP set yet,
 * the FTP box comes first. Used by the Rides and Plan tabs.
 */
fun confirmSession(
    activity: Activity,
    settings: RiderSettings,
    session: LibrarySession,
    size: Double,
    onFtpChanged: () -> Unit = {},
    onStart: (Double) -> Unit,
) {
    if (!settings.isFtpSet) {
        askForFtpFirst(activity, settings) { confirmSession(activity, settings, session, size, onFtpChanged, onStart) }
        return
    }
    val ftp = settings.ftpWatts
    var picked = size
    fun message(built: Session) = buildString {
        append(session.oneLineWhy)
        append("\n\n")
        append(activity.getString(R.string.library_confirm_ftp, ftp))
        append("\n")
        append(targetSummary(activity, built.blocks))
        append("\n")
        append(activity.getString(R.string.library_confirm_size, session.sizeLabel(picked), session.minutes(picked, ftp)))
        if (built.blocks.any { it is Recovery }) {
            append("\n")
            append(activity.getString(R.string.library_confirm_recovery, settings.recoverySetting.label))
        }
    }
    val density = activity.resources.displayMetrics.density
    val side = (24 * density).toInt()
    val profile = SessionProfileView(activity).apply {
        setPadding(0, (8 * density).toInt(), 0, 0)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (96 * density).toInt())
    }
    val chips = LinearLayout(activity).apply {
        setPadding(0, (12 * density).toInt(), 0, 0)
    }
    val content = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(side, 0, side, 0)
        addView(profile)
        addView(chips)
    }
    val dialog = MaterialAlertDialogBuilder(activity)
        .setTitle(session.name)
        .setMessage(message(session.build(ftp, settings.recoverySetting, size = picked)))
        .setView(content)
        .setNegativeButton(R.string.ftp_dialog_cancel, null)
        .setNeutralButton(R.string.library_change_ftp) { _, _ ->
            showSettingsDialog(activity, settings) {
                onFtpChanged()
                confirmSession(activity, settings, session, picked, onFtpChanged, onStart)
            }
        }
        .setPositiveButton(R.string.session_start) { _, _ -> onStart(picked) }
        .show()
    fun show(newSize: Double) {
        picked = newSize
        val built = session.build(ftp, settings.recoverySetting, size = picked)
        profile.setSession(built)
        dialog.setMessage(message(built))
        // The ladder's rung, not a size, sets its length.
        if (session.sizes.size > 1) chips.showSizeChips(session, picked, ftp, ::show)
    }
    show(picked)
}

/** One line on what the rider will be asked for at this FTP. */
private fun targetSummary(activity: Activity, blocks: List<Block>): String {
    blocks.filterIsInstance<Ramp>().firstOrNull()?.let {
        return activity.getString(R.string.library_confirm_ramp, it.startWatts, it.stepWatts)
    }
    val reps = blocks.filterIsInstance<Rep>()
    if (reps.any { it.kind == RepKind.SELF_PACED }) return activity.getString(R.string.library_confirm_self_paced)
    val low = reps.minOf { it.targetWatts }
    val high = reps.maxOf { it.targetWatts }
    return if (low == high) {
        activity.getString(R.string.library_confirm_target, low)
    } else {
        activity.getString(R.string.library_confirm_targets, low, high)
    }
}
