package com.mywatt.app.session

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.addCallback
import androidx.annotation.ColorInt
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import com.mywatt.app.engine.Easy
import com.mywatt.app.bluetooth.HeartRateMonitor
import com.mywatt.app.bluetooth.HeartRateState
import com.mywatt.app.ride.Ride
import com.mywatt.app.engine.SessionProfile
import com.mywatt.app.ui.SessionProfileView
import com.mywatt.app.ui.showAverages
import kotlin.math.roundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.R
import com.mywatt.app.engine.clock
import com.mywatt.app.engine.formatDrop
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.data.history.saveSession
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.databinding.ActivitySessionBinding
import com.mywatt.app.engine.Band
import com.mywatt.app.engine.Recovery
import com.mywatt.app.engine.ScreenMode
import com.mywatt.app.engine.RecoveryPhase
import com.mywatt.app.engine.SessionController
import com.mywatt.app.engine.SessionResult
import com.mywatt.app.engine.SessionState
import com.mywatt.app.ui.ResultsTable
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.shareLatestLogs
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The training-session screen: big numbers, no dial. It displays the [SessionController]
 * held by [ActiveSession]; the ride screen underneath keeps the Bluetooth link and feeds
 * the controller from its 1 Hz loop. When the session ends the live page gives way to a
 * results table, a verdict line and the usual share button.
 */
class SessionActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySessionBinding
    private lateinit var controller: SessionController

    /** Dial sessions lead with the rev counter, NumberFirst ones with the big watts number. */
    private val dialMode: Boolean get() = controller.session.screenMode == ScreenMode.Dial

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val active = ActiveSession.controller.value
        if (active == null) {
            finish()
            return
        }
        controller = active
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySessionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The session's notification (block, time left, Pause and End) needs this on Android 13+.
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }

        if (dialMode) {
            binding.revCounter.setFtp(controller.session.ftpWatts ?: RiderSettings(this).ftpWatts)
            binding.revCounter.visibility = View.VISIBLE
            binding.wattsValue.visibility = View.GONE
            binding.wattsUnit.visibility = View.GONE
        }

        binding.profileStrip.setSession(controller.session)
        binding.pauseButton.setOnClickListener { controller.togglePause() }
        binding.muteButton.setOnClickListener { ActiveSession.muted.value = !ActiveSession.muted.value }
        binding.muteButton.visibility = if (RiderSettings(this).cueSettings.enabled) View.VISIBLE else View.GONE
        binding.endButton.setOnClickListener { controller.end() }
        binding.shareResultsButton.setOnClickListener { shareLatestLogs(this) }
        binding.doneButton.setOnClickListener { done() }

        // Back during a session pauses it rather than abandoning it; End is the way out.
        onBackPressedDispatcher.addCallback(this) {
            if (controller.ended) {
                done()
            } else {
                controller.setPaused(true)
                Toast.makeText(this@SessionActivity, R.string.session_back_paused, Toast.LENGTH_SHORT).show()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(controller.state, controller.paused, ActiveSession.live) { state, paused, live ->
                    Triple(state, paused, live)
                }.collect { (state, paused, live) -> renderLive(state, paused, live) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.result.collect { result -> if (result != null) renderResults(result) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ActiveSession.saveFailed.collect { failed -> if (failed) toastSaveFailed() }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ActiveSession.muted.collect { muted ->
                    binding.muteButton.setText(if (muted) R.string.cues_unmute else R.string.cues_mute)
                }
            }
        }
    }

    /**
     * Leaves the results page, unless the result could not be saved: then it tries again
     * and, if that fails too, says so and stays, so the result is not lost.
     */
    private fun done() {
        val result = controller.result.value
        if (!ActiveSession.saveFailed.value || result == null) return leave()
        lifecycleScope.launch {
            if (saveSession(this@SessionActivity, result, ActiveSession.startedAtMs)) {
                ActiveSession.saveFailed.value = false
                leave()
            } else {
                toastSaveFailed()
            }
        }
    }

    private fun toastSaveFailed() = Toast.makeText(this, R.string.save_failed, Toast.LENGTH_LONG).show()

    private fun leave() {
        ActiveSession.clear()
        finish()
    }

    // ------------------------------------------------------------- live page

    private fun renderLive(state: SessionState, paused: Boolean, live: LiveReadout?) {
        val block = state.block
        val inRep = state.targetWatts != null
        val inRecovery = block is Recovery
        binding.profileStrip.setPosition(state.blockIndex, state.secondsInBlock)

        binding.blockTitle.text = block?.label ?: getString(R.string.session_complete)
        binding.repLine.text = when {
            state.rampStep != null && state.targetWatts != null ->
                getString(R.string.session_ramp_step, state.rampStep, state.targetWatts)
            state.repNumber > 0 && state.setNumber > 0 ->
                getString(
                    R.string.session_set_rep_of,
                    state.setNumber, state.session.setCount, state.repNumber, state.session.repCount,
                )
            state.repNumber > 0 && state.session.repCount > 0 ->
                getString(R.string.session_rep_of, state.repNumber, state.session.repCount)
            else -> state.session.name
        }
        binding.statusLine.text = when {
            paused -> getString(R.string.session_paused)
            live?.smoothedWatts == null && state.targetWatts != null ->
                state.statusLine + " · " + getString(R.string.session_no_power)
            else -> state.statusLine
        }

        binding.wattsValue.text = live?.smoothedWatts?.toString() ?: getString(R.string.no_reading)
        if (dialMode) binding.revCounter.setPower(live?.smoothedWatts)
        val cadenceTarget = state.cadenceTarget
        binding.targetValue.text = when {
            // A cadence rep is scored on cadence; its watts are only a ceiling.
            cadenceTarget != null && state.targetWatts != null -> getString(R.string.session_ceiling, state.targetWatts)
            state.targetWatts != null -> getString(R.string.session_target, state.targetWatts)
            state.easyTargetWatts != null -> getString(R.string.session_easy_target, state.easyTargetWatts)
            else -> getString(R.string.session_easy)
        }
        binding.targetValue.setTextColor(
            ContextCompat.getColor(this, if (inRep) R.color.text_primary else R.color.text_secondary)
        )

        val background = ContextCompat.getColor(this, R.color.background)
        val band = state.band?.takeIf { cadenceTarget != null || live?.smoothedWatts != null }
        // Portrait tints the whole page; landscape only the watts column.
        (binding.bandPanel ?: binding.livePanel).setBackgroundColor(
            if (band != null) ColorUtils.blendARGB(background, bandColor(band), BAND_TINT) else background
        )
        binding.gearNag.visibility = if (state.gearNag) View.VISIBLE else View.INVISIBLE

        renderDialBand(state)

        val readouts = binding.readouts
        val none = getString(R.string.no_reading)
        val hr = live?.hrBpm
        val strap = Ride.get(this).bluetooth.heartRate
        val strapUp = strap.state.value is HeartRateState.Connected
        // No strap: the card greys out until one connects.
        readouts.hrCard.alpha = if (strapUp) 1f else NO_STRAP_ALPHA
        readouts.hrValue.text = if (strapUp) hr?.toString() ?: none else getString(R.string.hr_no_strap)
        // The strap's battery under the value: a quiet "80%", or a red warning at 10% or less.
        val battery = strap.battery.value.takeIf { strapUp }
        readouts.hrBattery.isVisible = battery != null
        if (battery != null) {
            val low = battery <= HeartRateMonitor.BATTERY_LOW_PERCENT
            readouts.hrBattery.text = getString(if (low) R.string.hr_battery_low else R.string.hr_battery, battery)
            readouts.hrBattery.setTextColor(ContextCompat.getColor(this, if (low) R.color.zone_6 else R.color.text_secondary))
        }
        readouts.hrValue.setTextColor(
            ContextCompat.getColor(
                this,
                if (hr != null && !live.hrContactLost) R.color.text_primary else R.color.text_secondary,
            )
        )
        val gear = live?.gear
        readouts.gearValue.text = gear?.gear?.toString() ?: none
        readouts.gearValue.setTextColor(
            ContextCompat.getColor(this, if (gear?.confirmed == true) R.color.text_primary else R.color.text_secondary)
        )
        readouts.cadenceValue.text = getString(R.string.session_rpm, live?.cadenceRpm?.toString() ?: none)
        readouts.cadenceTarget.isVisible = cadenceTarget != null
        cadenceTarget?.let { readouts.cadenceTarget.text = getString(R.string.session_cadence_target, it) }
        val cadenceBand = state.band?.takeIf { cadenceTarget != null }
        ViewCompat.setBackgroundTintList(
            readouts.cadenceCard,
            cadenceBand?.let {
                ColorStateList.valueOf(ColorUtils.blendARGB(ContextCompat.getColor(this, R.color.surface), bandColor(it), CARD_TINT))
            },
        )

        if (inRecovery) {
            val hrText = hr?.toString() ?: getString(R.string.no_reading)
            val elapsed = clock(state.secondsInBlock)
            binding.recoveryLine.text = when {
                state.gateHr != null -> getString(R.string.session_recover, hrText, state.gateHr.toString(), elapsed)
                state.recoveryPhase == RecoveryPhase.BUILDING && hr != null ->
                    getString(R.string.session_recover, hrText, getString(R.string.session_building), elapsed)
                else -> getString(R.string.session_recover_no_gate, hrText, elapsed)
            }
            binding.recoveryLine.visibility = View.VISIBLE
            val drops = state.reps.lastOrNull()?.minuteDrops.orEmpty()
            binding.minuteDrops.text = drops.joinToString(" | ") { formatDrop(it) }
            binding.minuteDrops.visibility = if (drops.isEmpty()) View.INVISIBLE else View.VISIBLE
        } else {
            binding.recoveryLine.visibility = View.INVISIBLE
            binding.minuteDrops.visibility = View.INVISIBLE
        }

        val releaseIn = state.releaseIn
        if (inRecovery && releaseIn != null) {
            binding.timeLabel.setText(R.string.session_time_to_target)
            binding.timeValue.text = clock(releaseIn)
        } else if (inRecovery) {
            binding.timeLabel.setText(R.string.session_time_recovering)
            binding.timeValue.text = clock(state.secondsInBlock)
        } else {
            binding.timeLabel.setText(R.string.session_time_left)
            binding.timeValue.text = state.secondsLeft?.let { clock(it) } ?: getString(R.string.no_reading)
        }

        binding.pauseButton.setText(if (paused) R.string.action_resume else R.string.action_pause)
    }

    /**
     * On the dial, the band to ride in: the rep's target ±4% in the colour of its bar on the
     * profile strip, or the recovery's target ±10% in amber. A cadence rep's watts are only
     * a ceiling, so it gets no band, and nor do warm-up and cool-down.
     */
    private fun renderDialBand(state: SessionState) {
        if (!dialMode) return
        val session = controller.session
        val ftp = SessionProfile.ftpFor(session)
        val block = state.block
        val (watts, margin, recovery) = when {
            state.targetWatts != null && state.cadenceTarget == null -> Triple(state.targetWatts, REP_MARGIN, false)
            block is Easy -> Triple(block.targetWatts, RECOVERY_MARGIN, true)
            block is Recovery -> Triple((SessionProfile.GATED_PERCENT * ftp / 100).roundToInt(), RECOVERY_MARGIN, true)
            else -> Triple(null, 0.0, false)
        }
        if (watts == null) {
            binding.revCounter.clearTargetBand()
            return
        }
        binding.revCounter.setTargetBand(
            (watts * (1 - margin)).roundToInt(),
            (watts * (1 + margin)).roundToInt(),
            SessionProfileView.colourFor(this, watts.toDouble(), ftp, recovery),
        )
    }

    // ---------------------------------------------------------- results page

    private fun renderResults(result: SessionResult) {
        binding.livePanel.visibility = View.GONE
        binding.resultsPanel.visibility = View.VISIBLE
        binding.resultsTitle.setText(if (result.completed) R.string.session_complete else R.string.session_ended)
        binding.verdictText.text = result.verdict + System.lineSeparator() +
            getString(R.string.results_recovery_setting, result.recoverySetting.label)
        binding.averages.showAverages(result.averages?.lines(result.reps).orEmpty())
        if (result.ftpTest != null) offerTestResults(result)

        ResultsTable.render(binding.resultsTable, result.reps)
    }

    /**
     * Asks once whether to save what an FTP test found: the FTP estimate, and the highest HR
     * in the test as max HR if it is above the profile's. Both are ticked; untick to skip
     * one. A new FTP re-scales every planned session, since targets are worked out at the
     * start of each ride.
     */
    private fun offerTestResults(result: SessionResult) {
        if (ActiveSession.ftpOfferAnswered) return
        val settings = RiderSettings(this)
        val profile = RiderProfile(this)
        val ftp = result.ftpEstimate?.takeIf { it in RiderSettings.MIN_FTP..RiderSettings.MAX_FTP }
        val maxHr = result.highestHr?.takeIf { hr -> hr in RiderProfile.MAX_HR_RANGE && profile.maxHr.let { it == null || hr > it } }
        val items = listOfNotNull(
            ftp?.let { getString(R.string.test_offer_ftp, it, settings.ftpWatts) to { settings.ftpWatts = it } },
            maxHr?.let {
                val now = profile.maxHr?.let { m -> "$m bpm" } ?: getString(R.string.test_offer_not_set)
                getString(R.string.test_offer_max_hr, it, now) to { profile.maxHr = it }
            },
        )
        if (items.isEmpty()) return
        val ticked = BooleanArray(items.size) { true }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.test_offer_title)
            .setMultiChoiceItems(items.map { it.first }.toTypedArray(), ticked) { _, i, on -> ticked[i] = on }
            .setNegativeButton(R.string.test_offer_skip) { _, _ -> ActiveSession.ftpOfferAnswered = true }
            .setPositiveButton(R.string.test_offer_save) { _, _ ->
                ActiveSession.ftpOfferAnswered = true
                items.filterIndexed { i, _ -> ticked[i] }.forEach { it.second() }
                if (ticked.any { it }) Toast.makeText(this, R.string.test_saved, Toast.LENGTH_SHORT).show()
            }
            .show()
    }

    // --------------------------------------------------------------- helpers

    @ColorInt
    private fun bandColor(band: Band): Int = ResultsTable.bandColor(this, band)



    companion object {
        /** How strongly a greyed-out card (no strap) still shows. */
        private const val NO_STRAP_ALPHA = 0.4f

        /** How strongly the band colour shows through the background during a rep. */
        private const val BAND_TINT = 0.28f

        /** How strongly the cadence card takes the band colour. */
        private const val CARD_TINT = 0.45f

        /** The dial's target band either side of target: a rep's, then a recovery's. */
        private const val REP_MARGIN = 0.04
        private const val RECOVERY_MARGIN = 0.10
    }
}
