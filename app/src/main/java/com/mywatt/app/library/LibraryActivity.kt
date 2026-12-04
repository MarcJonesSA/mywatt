package com.mywatt.app.library

import android.os.Bundle
import android.widget.LinearLayout
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.data.TrainingState
import com.mywatt.app.engine.Plan
import com.mywatt.app.ui.showSizeChips
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.ui.SessionProfileView
import com.mywatt.app.R
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.databinding.ActivityLibraryBinding
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.LibrarySession
import com.mywatt.app.engine.Ramp
import com.mywatt.app.engine.Region
import com.mywatt.app.engine.Rep
import com.mywatt.app.engine.RepKind
import com.mywatt.app.MainActivity
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.askForFtpFirst
import com.mywatt.app.ui.showSettingsDialog

/**
 * The session library: every session grouped by region, one row each with its name,
 * duration and why. Tapping a row asks to confirm with the FTP the targets will be worked
 * out from, then starts it. If FTP has never been set, the settings dialog comes first.
 */
class LibraryActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLibraryBinding
    private lateinit var settings: RiderSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityLibraryBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        settings = RiderSettings(this)

        binding.ftpButton.setOnClickListener { showSettingsDialog(this, settings) { renderFtp() } }
        binding.closeButton.setOnClickListener { finish() }
        renderFtp()
        buildList()

        if (!settings.isFtpSet && savedInstanceState == null) askFtp()
    }

    override fun onResume() {
        super.onResume()
        // FTP can change in the profile screen, opened from settings.
        renderFtp()
    }

    private fun renderFtp() {
        binding.ftpButton.text = getString(R.string.ftp_button, settings.ftpWatts)
    }

    private fun askFtp() = askForFtpFirst(this, settings, onCancelled = { if (!settings.isFtpSet) finish() }) { renderFtp() }

    private fun buildList() {
        val list = binding.sessionList
        list.removeAllViews()
        Region.entries.forEach { region ->
            val sessions = Library.sessions.filter { it.region == region }
            if (sessions.isEmpty()) return@forEach
            val header = layoutInflater.inflate(R.layout.item_list_header, list, false) as TextView
            header.text = region.label
            list.addView(header)
            sessions.forEach { session ->
                val row = layoutInflater.inflate(R.layout.item_list_row, list, false)
                row.findViewById<TextView>(R.id.rowTitle).text =
                    getString(R.string.library_row_title, session.name, session.durationMinutes)
                row.findViewById<TextView>(R.id.rowSubtitle).text = session.oneLineWhy
                row.setOnClickListener { confirm(session) }
                list.addView(row)
            }
        }
    }

    private fun confirm(session: LibrarySession) {
        if (!settings.isFtpSet) {
            askFtp()
            return
        }
        val ftp = settings.ftpWatts
        var size = minOf(
            Plan.defaultSize(RiderProfile(this).weeklyHours, session.id) + TrainingState(this).sizeStep(session.id),
            session.maxSize,
        )
        fun message(built: com.mywatt.app.engine.Session) = buildString {
            append(session.oneLineWhy)
            append("\n\n")
            append(getString(R.string.library_confirm_ftp, ftp))
            append("\n")
            append(targetSummary(built.blocks))
            append("\n")
            append(getString(R.string.library_confirm_size, Library.sizeLabel(size), session.minutes(size, ftp)))
            if (built.blocks.any { it is com.mywatt.app.engine.Recovery }) {
                append("\n")
                append(getString(R.string.library_confirm_recovery, settings.recoverySetting.label))
            }
        }
        val density = resources.displayMetrics.density
        val side = (24 * density).toInt()
        val profile = SessionProfileView(this).apply {
            setPadding(0, (8 * density).toInt(), 0, 0)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (96 * density).toInt())
        }
        val chips = LinearLayout(this).apply {
            setPadding(0, (12 * density).toInt(), 0, 0)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(side, 0, side, 0)
            addView(profile)
            addView(chips)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(session.name)
            .setMessage(message(session.build(ftp, settings.recoverySetting, size = size)))
            .setView(content)
            .setNegativeButton(R.string.ftp_dialog_cancel, null)
            .setNeutralButton(R.string.library_change_ftp) { _, _ ->
                showSettingsDialog(this, settings) {
                    renderFtp()
                    confirm(session)
                }
            }
            .setPositiveButton(R.string.session_start) { _, _ -> start(session, size) }
            .show()
        fun show(picked: Double) {
            size = picked
            val built = session.build(ftp, settings.recoverySetting, size = size)
            profile.setSession(built)
            dialog.setMessage(message(built))
            chips.showSizeChips(session, size, ::show)
        }
        show(size)
    }

    /** One line on what the rider will be asked for at this FTP. */
    private fun targetSummary(blocks: List<com.mywatt.app.engine.Block>): String {
        blocks.filterIsInstance<Ramp>().firstOrNull()?.let {
            return getString(R.string.library_confirm_ramp, it.startWatts, it.stepWatts)
        }
        val reps = blocks.filterIsInstance<Rep>()
        if (reps.any { it.kind == RepKind.SELF_PACED }) return getString(R.string.library_confirm_self_paced)
        val low = reps.minOf { it.targetWatts }
        val high = reps.maxOf { it.targetWatts }
        return if (low == high) {
            getString(R.string.library_confirm_target, low)
        } else {
            getString(R.string.library_confirm_targets, low, high)
        }
    }

    private fun start(session: LibrarySession, size: Double) {
        MainActivity.startSession(this, session.id, size)
        finish()
    }
}
