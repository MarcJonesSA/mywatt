package com.mywatt.app.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.databinding.BottomNavBinding
import com.mywatt.app.history.HistoryActivity
import com.mywatt.app.library.LibraryActivity
import com.mywatt.app.plan.PlanActivity
import com.mywatt.app.today.TodayActivity

enum class Tab { TODAY, PLAN, RIDES, HISTORY }

/**
 * Wires Today · Plan · Rides · History · Settings. Today is always the screen underneath:
 * going home returns to it, and moving between the other tabs swaps one for the next.
 * Settings is the settings box, opened over [current]; [onSettingsSaved] refreshes it.
 */
fun Activity.setupBottomNav(nav: BottomNavBinding, current: Tab, onSettingsSaved: () -> Unit) {
    val tabs = mapOf(Tab.TODAY to nav.navToday, Tab.PLAN to nav.navPlan, Tab.RIDES to nav.navRides, Tab.HISTORY to nav.navHistory)
    tabs.forEach { (tab, view) ->
        val here = tab == current
        view.setTextColor(ContextCompat.getColor(this, if (here) R.color.text_primary else R.color.text_secondary))
        view.setTypeface(null, if (here) Typeface.BOLD else Typeface.NORMAL)
        if (here) return@forEach
        view.setOnClickListener {
            when (tab) {
                Tab.TODAY -> finish()
                Tab.PLAN -> startActivity(Intent(this, PlanActivity::class.java))
                Tab.RIDES -> startActivity(Intent(this, LibraryActivity::class.java))
                Tab.HISTORY -> startActivity(Intent(this, HistoryActivity::class.java))
            }
            if (current != Tab.TODAY && tab != Tab.TODAY) finish()
        }
    }
    nav.navSettings.setOnClickListener { showSettingsDialog(this, RiderSettings(this), onSaved = onSettingsSaved) }
}
