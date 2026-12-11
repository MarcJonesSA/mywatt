package com.mywatt.app.plan

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.mywatt.app.MainActivity
import com.mywatt.app.R
import com.mywatt.app.data.EntryProfile
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.data.TrainingState
import com.mywatt.app.data.formatEpochDay
import com.mywatt.app.data.localEpochDay
import com.mywatt.app.databinding.ActivityPlanBinding
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.LibrarySession
import com.mywatt.app.engine.Plan
import com.mywatt.app.engine.PlanBlock
import com.mywatt.app.engine.PlannedDay
import com.mywatt.app.library.LibraryActivity
import com.mywatt.app.ui.Tab
import com.mywatt.app.ui.askForFtpFirst
import com.mywatt.app.ui.confirmSession
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.setupBottomNav
import com.mywatt.app.ui.showRungChips
import com.mywatt.app.ui.showSizeChips

/**
 * The Plan tab: the current block and those ahead as a timeline, each with its weeks, what
 * it builds and its sessions (size chips, or the ladder's rungs, and a one-line why). A
 * session tapped here is confirmed and ridden as a free ride: it ticks no day. "All
 * sessions" at the bottom opens the library.
 */
class PlanActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlanBinding
    private lateinit var settings: RiderSettings
    private lateinit var training: TrainingState
    private lateinit var profile: RiderProfile

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityPlanBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        settings = RiderSettings(this)
        training = TrainingState(this)
        profile = RiderProfile(this)
        setupBottomNav(binding.nav, Tab.PLAN) { render() }
    }

    override fun onResume() {
        super.onResume()
        // The ladder's rung and the plan's sizes move as sessions are ridden.
        render()
    }

    private fun render() {
        val today = localEpochDay(System.currentTimeMillis())
        val start = training.planStartDay(today)
        val weeks = ((today - start) / 7 + 1 + AHEAD_WEEKS).toInt()
        val days = Plan.easeBack(
            Plan.generate(profile.entryProfile, profile.weeklyHours, start, weeks),
            training.easeFromDay,
            training.easeUntilDay,
        )
        val blocks = Plan.blocks(days).dropWhile { it.days.last().epochDay < today }
        val list = binding.planList
        list.removeAllViews()
        blocks.forEach { block ->
            val here = block.days.firstOrNull { it.epochDay == today }
            if (here != null) {
                val marker = layoutInflater.inflate(R.layout.item_list_header, list, false) as TextView
                marker.text = getString(R.string.plan_here, here.weekInBlock, here.blockWeeks)
                marker.setTextColor(ContextCompat.getColor(this, R.color.accent))
                list.addView(marker)
            }
            list.addView(blockCard(block))
            block.sessions.forEach { list.addView(sessionRow(it)) }
        }
        val all = layoutInflater.inflate(R.layout.item_list_header, list, false) as TextView
        all.setText(R.string.plan_all_sessions)
        all.setTextColor(ContextCompat.getColor(this, R.color.accent))
        all.setOnClickListener { startActivity(Intent(this, LibraryActivity::class.java)) }
        list.addView(all)
    }

    private fun blockCard(block: PlanBlock) = layoutInflater.inflate(R.layout.item_list_row, binding.planList, false).apply {
        isClickable = false
        findViewById<TextView>(R.id.rowTitle).text =
            getString(R.string.plan_block, block.name, block.weeks, formatEpochDay(block.firstDay, "d MMM"))
        findViewById<TextView>(R.id.rowSubtitle).text = Plan.adaptation(block.name)
    }

    private fun sessionRow(day: PlannedDay): LinearLayout {
        val rung = training.ladderRung(profile.entryProfile == EntryProfile.TRAINED)
        val session = Ladder.resolve(day.sessionId!!, rung)!!
        val size = minOf(day.size + training.sizeStep(session.id), session.maxSize)
        val row = layoutInflater.inflate(R.layout.item_list_row, binding.planList, false) as LinearLayout
        (row.layoutParams as ViewGroup.MarginLayoutParams).marginStart = (16 * resources.displayMetrics.density).toInt()
        row.findViewById<TextView>(R.id.rowTitle).text = if (session.rung > 0) {
            getString(R.string.plan_rung, session.name, session.rung, Ladder.RUNGS.size)
        } else {
            session.name
        }
        row.findViewById<TextView>(R.id.rowSubtitle).text = session.oneLineWhy
        val chips = LinearLayout(this)
        chips.setPadding(0, (8 * resources.displayMetrics.density).toInt(), 0, 0)
        when {
            session.rung > 0 -> chips.showRungChips(session.rung)
            session.sizes.size > 1 -> chips.showSizeChips(session, size) { confirm(session, it) }
        }
        if (chips.childCount > 0) row.addView(chips)
        row.setOnClickListener { confirm(session, size) }
        return row
    }

    private fun confirm(session: LibrarySession, size: Double) {
        if (!settings.isFtpSet) {
            askForFtpFirst(this, settings) { confirm(session, size) }
            return
        }
        confirmSession(this, settings, session, size) {
            MainActivity.startSession(this, session.id, it, offPlan = true)
        }
    }

    companion object {
        /** How far ahead the timeline reaches. */
        private const val AHEAD_WEEKS = 26
    }
}
