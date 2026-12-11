package com.mywatt.app.today

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.mywatt.app.MainActivity
import com.mywatt.app.R
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.data.SessionCheckpoint
import com.mywatt.app.session.ActiveSession
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.data.TrainingState
import com.mywatt.app.data.history.HistoryDatabase
import com.mywatt.app.data.history.saveSession
import com.mywatt.app.data.localEpochDay
import com.mywatt.app.databinding.ActivityTodayBinding
import com.mywatt.app.engine.GapReason
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.Plan
import com.mywatt.app.engine.PlannedDay
import com.mywatt.app.engine.Light
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.WatchList
import com.mywatt.app.data.EntryProfile
import com.mywatt.app.data.history.SessionWithReps
import com.mywatt.app.engine.LibrarySession
import com.mywatt.app.engine.Progression
import com.mywatt.app.engine.RepResult
import com.mywatt.app.history.HistoryActivity
import com.mywatt.app.library.LibraryActivity
import com.mywatt.app.profile.OnboardingActivity
import com.mywatt.app.ride.Ride
import com.mywatt.app.ui.askForFtpFirst
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.showAnswers
import com.mywatt.app.ui.showSettingsDialog
import com.mywatt.app.ui.showSizeChips
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Home: today's planned session with Start, this week as a strip of seven days (done,
 * planned or rest), and the way to Quick Ride, the library, history and settings. A done
 * session ticks its day; a missed day is simply left as it was.
 *
 * The ride (Bluetooth links included) is created by the Quick Ride screen and outlives it,
 * so going back here keeps the bike connected; leaving the app from here ends it.
 */
class TodayActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTodayBinding
    private lateinit var settings: RiderSettings
    private lateinit var profile: RiderProfile
    private lateinit var training: TrainingState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityTodayBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        settings = RiderSettings(this)
        profile = RiderProfile(this)
        training = TrainingState(this)

        binding.quickRideButton.setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
        binding.libraryButton.setOnClickListener { startActivity(Intent(this, LibraryActivity::class.java)) }
        binding.historyButton.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        binding.settingsButton.setOnClickListener { showSettingsDialog(this, settings) { render() } }

        if (savedInstanceState == null && !profile.entryQuestionsDone) {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        if (savedInstanceState == null && !ActiveSession.isRunning) offerResume()
    }

    /**
     * A checkpoint with no session running means the app died mid-session: offer to resume
     * it from the block it was in, or to save what was done as ended early.
     */
    private fun offerResume() {
        val checkpoint = SessionCheckpoint.read(this) ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.resume_title, checkpoint.sessionName))
            .setMessage(getString(R.string.resume_message, checkpoint.reps.size))
            .setCancelable(false)
            .setNegativeButton(R.string.resume_save) { _, _ ->
                lifecycleScope.launch {
                    if (!saveSession(this@TodayActivity, checkpoint.result(), checkpoint.startedAtMs)) {
                        Toast.makeText(this@TodayActivity, R.string.save_failed, Toast.LENGTH_LONG).show()
                    }
                    render()
                }
            }
            .setPositiveButton(R.string.resume_resume) { _, _ ->
                MainActivity.startSession(this, checkpoint.sessionId, checkpoint.size, resume = true)
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        // Answers, FTP and finished sessions can all change while another screen is on top.
        render()
    }

    override fun onDestroy() {
        // Only leaving the app from home ends the ride; rotating does not, and nor does
        // leaving with a session under way (its service holds the ride until it ends).
        if (isFinishing && !isChangingConfigurations && !ActiveSession.isRunning) Ride.release()
        super.onDestroy()
    }

    private fun render() {
        val today = localEpochDay(System.currentTimeMillis())
        val start = training.planStartDay(today)
        val weekStart = weekStart(today)
        val planned = Plan.generate(profile.entryProfile, profile.weeklyHours, start, ((weekStart - start) / 7 + 1).toInt())
        val week = Plan.easeBack(planned, training.easeFromDay, training.easeUntilDay).filter { it.epochDay >= weekStart }
        binding.dateText.text = format(today, "EEEE d MMMM")
        val day = week.first { it.epochDay == today }
        lifecycleScope.launch {
            val (doneTimes, lastReps) = withContext(Dispatchers.IO) {
                runCatching {
                    val dao = HistoryDatabase.get(this@TodayActivity).dao()
                    dao.lastCompleted(Ladder.ID)?.let { dao.sessionWithReps(it.id) }?.let { countLadder(it) }
                    val last = day.sessionId?.let { dao.lastCompleted(it) }?.let { dao.sessionWithReps(it.id) }
                    dao.completedStartTimes() to last?.repResults
                }.getOrDefault(emptyList<Long>() to null)
            }
            val doneDays = doneTimes.map { localEpochDay(it) }.toSet()
            val lastTime = doneTimes.maxOrNull()
            val lastDay = lastTime?.let { localEpochDay(it) }
            val askGap = Plan.asksAboutGap(lastDay, today, training.gapAnsweredForDay)
            binding.gapCard.isVisible = askGap
            binding.todayCard.isVisible = !askGap
            if (askGap) renderGap(lastTime!!, lastDay!!, today)
            renderCard(day, today in doneDays, lastReps)
            renderStrip(week, today, doneDays)
        }
    }

    private val trained: Boolean get() = profile.entryProfile == EntryProfile.TRAINED

    /**
     * Moves the ladder once for each ladder ride: up a rung if every rep was green and it
     * has not already moved up that week, else it stays.
     */
    private fun countLadder(ride: SessionWithReps) {
        val startedAt = ride.session.startedAtMs
        if (startedAt <= training.ladderCountedAtMs) return
        val day = localEpochDay(startedAt)
        val weekStart = weekStart(day)
        val upThisWeek = training.ladderAdvancedOnDay?.let { it in weekStart until weekStart + 7 } == true
        val rung = training.ladderRung(trained)
        training.countLadder(startedAt, day, rung, Ladder.next(rung, ride.repResults, upThisWeek))
    }

    private fun renderCard(day: PlannedDay, done: Boolean, lastReps: List<RepResult>?) {
        binding.blockText.text = getString(R.string.today_block, day.blockName, day.weekInBlock, day.blockWeeks)
        val rung = training.ladderRung(trained)
        val session = day.sessionId?.let { Ladder.resolve(it, rung) }
        binding.metaText.isVisible = session != null
        binding.whyText.isVisible = session != null
        binding.startButton.isVisible = session != null
        binding.doneText.isVisible = done
        binding.boostButton.isVisible = false
        binding.sizeChips.isVisible = false
        binding.flatLink.isVisible = false
        binding.flatChoices.isVisible = false
        binding.watchRow.isVisible = false
        if (session == null) {
            binding.nameText.setText(R.string.today_rest)
            return
        }
        binding.nameText.text = session.name
        val planned = minOf(day.size + training.sizeStep(session.id), session.maxSize)
        val size = training.chosenSize(day.epochDay)?.takeIf { it in session.sizes } ?: planned
        val minutes = session.minutes(size, settings.ftpWatts)
        val meta = if (session.rung > 0) {
            getString(R.string.today_rung_meta, session.rung, Ladder.RUNGS.size, minutes, session.region.label)
        } else {
            getString(R.string.today_meta, session.sizeLabel(size), minutes, session.region.label)
        }
        binding.sizeChips.isVisible = session.sizes.size > 1
        binding.sizeChips.showSizeChips(session, size) { picked ->
            training.chooseSize(day.epochDay, picked)
            renderCard(day, done, lastReps)
        }
        val boost = training.boostPercent(session.id, settings.ftpWatts)
        binding.metaText.text = if (boost > 0) getString(R.string.today_boosted, meta, boost) else meta
        val weekStart = weekStart(day.epochDay)
        val progressedThisWeek = training.progressedOnDay?.let { it in weekStart until weekStart + 7 } == true
        // The ladder progresses by its rung instead.
        val progression = if (session.rung > 0) null else Plan.progression(session.region, lastReps, size, session.maxSize, boost > 0, progressedThisWeek)
        when (progression) {
            Progression.SIZE -> offer(getString(R.string.today_size_offer, Library.sizeLabel(Plan.SIZE_STEP))) {
                training.takeSizeStep(session.id, day.epochDay)
            }
            Progression.TARGET -> offer(getString(R.string.today_boost_offer, Plan.BOOST_PERCENT)) {
                training.takeBoost(session.id, settings.ftpWatts, day.epochDay)
            }
            null -> Unit
        }
        binding.whyText.text = if (day.easing) getString(R.string.today_easing) else session.oneLineWhy
        binding.startButton.setOnClickListener { start(session.id, size) }
        renderFlat(session, size)
        renderWatch(session, size, minutes)
    }

    /** "Watch something" on a steady ride: a tap starts the ride with the video over it. */
    private fun renderWatch(session: LibrarySession, size: Double, minutes: Int) {
        val picks = WatchList.forRide(session, minutes)
        binding.watchRow.isVisible = picks.isNotEmpty()
        binding.watchList.removeAllViews()
        picks.forEach { video ->
            val row = layoutInflater.inflate(R.layout.item_watch, binding.watchList, false) as TextView
            row.text = video.title
            row.setOnClickListener { start(session.id, size, video = video.url) }
            binding.watchList.addView(row)
        }
    }

    /** "Feeling flat?": Go 85% of the planned session, or swap it for an easy one. Both start at once. */
    private fun renderFlat(session: LibrarySession, size: Double) {
        binding.flatLink.isVisible = true
        binding.flatChoices.isVisible = false
        binding.flatLink.setOnClickListener {
            binding.flatLink.isVisible = false
            binding.flatChoices.isVisible = true
        }
        binding.easeButton.setOnClickListener { start(session.id, size, Light.EASED) }
        val swap = Plan.easySwap(session, size)
        binding.swapButton.isVisible = swap != null
        swap?.let { (easy, easySize) -> binding.swapButton.setOnClickListener { start(easy.id, easySize, Light.SWAPPED) } }
    }

    /** Shows the one-tap progression offer; tapping it takes the step and redraws the card. */
    private fun offer(text: String, take: () -> Unit) {
        binding.boostButton.text = text
        binding.boostButton.isVisible = true
        binding.boostButton.setOnClickListener {
            take()
            render()
        }
    }

    /** The first day of the plan week [epochDay] is in. */
    private fun weekStart(epochDay: Long): Long {
        val start = training.planStartDay(epochDay)
        return start + (epochDay - start) / 7 * 7
    }

    /** "Last session was 20 Nov — what've you been up to?" and one tap per answer. */
    private fun renderGap(lastTime: Long, lastDay: Long, today: Long) {
        binding.gapText.text = getString(R.string.today_gap, SimpleDateFormat("d MMM", Locale.UK).format(Date(lastTime)))
        binding.gapAnswers.showAnswers(GapReason.entries.map { it.label }) { i ->
            training.answerGap(GapReason.entries[i], lastDay, today)
            render()
        }
    }

    private fun start(sessionId: String, size: Double, light: Light = Light.NONE, video: String? = null) {
        val go = { MainActivity.startSession(this, sessionId, size, light = light, video = video) }
        if (settings.isFtpSet) go() else askForFtpFirst(this, settings) { go() }
    }

    /** One cell per day: weekday letter, date, and ✓ done / ● planned / – rest. Today is outlined. */
    private fun renderStrip(week: List<PlannedDay>, today: Long, doneDays: Set<Long>) {
        val strip = binding.weekStrip
        strip.removeAllViews()
        val density = resources.displayMetrics.density
        val primary = ContextCompat.getColor(this, R.color.text_primary)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        week.forEach { day ->
            val done = day.epochDay in doneDays
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val pad = (8 * density).toInt()
                setPadding(0, pad, 0, pad)
                if (day.epochDay == today) setBackgroundResource(R.drawable.bg_card)
            }
            fun text(value: String, size: Float, colour: Int, bold: Boolean = false) = TextView(this).apply {
                text = value
                textSize = size
                setTextColor(colour)
                gravity = Gravity.CENTER
                if (bold) typeface = Typeface.DEFAULT_BOLD
            }
            cell.addView(text(format(day.epochDay, "EEEEE"), 12f, secondary))
            cell.addView(text(format(day.epochDay, "d"), 16f, primary, bold = day.epochDay == today))
            val mark = when {
                done -> text("✓", 18f, ContextCompat.getColor(this, R.color.zone_2), bold = true)
                day.isRest -> text("–", 18f, secondary)
                else -> text("●", 14f, if (day.epochDay < today) secondary else primary)
            }
            cell.addView(mark)
            cell.contentDescription = listOfNotNull(
                format(day.epochDay, "EEEE"),
                when {
                    done -> getString(R.string.today_done)
                    day.isRest -> getString(R.string.today_rest_short)
                    else -> day.sessionId?.let { Library.byId(it)?.name }
                },
            ).joinToString(", ")
            strip.addView(cell, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** [epochDay] formatted with [pattern]; epoch days are UTC midnights, so formatted in UTC. */
    private fun format(epochDay: Long, pattern: String): String =
        SimpleDateFormat(pattern, Locale.UK).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date(epochDay * 86_400_000L))
}
