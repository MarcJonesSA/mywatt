package com.mywatt.app.library

import android.os.Bundle
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.data.TrainingState
import com.mywatt.app.engine.Plan
import com.mywatt.app.engine.Ladder
import com.mywatt.app.ui.confirmSession
import com.mywatt.app.ui.Tab
import com.mywatt.app.ui.setupBottomNav
import com.mywatt.app.MainActivity
import android.content.Intent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import com.mywatt.app.R
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.databinding.ActivityLibraryBinding
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.LibrarySession
import com.mywatt.app.engine.Region
import com.mywatt.app.session.GetReadyActivity
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.askForFtpFirst

/**
 * The Rides tab: Quick Ride (a free ride, no session) first, then every library session
 * grouped by region, one row each with its name,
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

        setupBottomNav(binding.nav, Tab.RIDES) {}
        buildList()
    }

    private fun buildList() {
        val list = binding.sessionList
        list.removeAllViews()
        // First, a ride with no session at all.
        val quick = layoutInflater.inflate(R.layout.item_list_row, list, false)
        quick.findViewById<TextView>(R.id.rowTitle).setText(R.string.rides_quick_ride)
        quick.findViewById<TextView>(R.id.rowSubtitle).setText(R.string.rides_quick_ride_why)
        quick.setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        list.addView(quick)
        Region.entries.forEach { region ->
            val sessions = Library.sessions.filter { it.region == region }
            if (sessions.isEmpty()) return@forEach
            val header = layoutInflater.inflate(R.layout.item_list_header, list, false) as TextView
            header.text = region.label
            list.addView(header)
            sessions.forEach { session ->
                val row = layoutInflater.inflate(R.layout.item_list_row, list, false)
                row.findViewById<TextView>(R.id.rowTitle).text =
                    getString(R.string.library_row_title, session.name, session.minutes())
                row.findViewById<TextView>(R.id.rowSubtitle).text = session.oneLineWhy
                row.setOnClickListener { confirm(session) }
                list.addView(row)
            }
        }
    }

    private fun confirm(session: LibrarySession) {
        if (!settings.isFtpSet) {
            askForFtpFirst(this, settings) { confirm(session) }
            return
        }
        val resolved = Ladder.resolve(session.id, TrainingState(this).ladderRung()) ?: return
        val size = minOf(
            Plan.defaultSize(RiderProfile(this).weeklyHours, session.id) + TrainingState(this).sizeStep(session.id),
            session.maxSize,
        )
        confirmSession(this, settings, resolved, size) { start(session, it) }
    }

    private fun start(session: LibrarySession, size: Double) {
        GetReadyActivity.start(this, session.id, size, offPlan = true)
        finish()
    }
}
