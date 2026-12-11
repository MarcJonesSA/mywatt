package com.mywatt.app

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.content.DialogInterface
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.WindowCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mywatt.app.bluetooth.BluetoothManager
import com.mywatt.app.bluetooth.ConnectionState
import com.mywatt.app.bluetooth.DeviceKind
import com.mywatt.app.bluetooth.HeartRateMonitor
import com.mywatt.app.bluetooth.HeartRateState
import com.mywatt.app.bluetooth.ScannedDevice
import com.mywatt.app.data.PowerSmoother
import com.mywatt.app.data.PowerZones
import com.mywatt.app.data.RiderSettings
import com.mywatt.app.databinding.ActivityMainBinding
import com.mywatt.app.debug.SelfTest
import com.mywatt.app.engine.HeartRateRecovery
import com.mywatt.app.ride.Ride
import com.mywatt.app.session.ActiveSession
import com.mywatt.app.session.SessionActivity
import com.mywatt.app.session.SessionService
import com.mywatt.app.engine.SessionController
import com.mywatt.app.engine.Light
import com.mywatt.app.engine.Ladder
import com.mywatt.app.data.EntryProfile
import com.mywatt.app.data.RiderProfile
import com.mywatt.app.engine.Plan
import com.mywatt.app.data.SessionCheckpoint
import com.mywatt.app.ui.padForSystemBars
import com.mywatt.app.ui.showSettingsDialog
import com.mywatt.app.history.HistoryActivity
import com.mywatt.app.data.TrainingState
import com.mywatt.app.engine.Library
import com.mywatt.app.engine.clock
import com.mywatt.app.engine.formatDrop
import com.mywatt.app.library.LibraryActivity
import com.mywatt.app.ui.shareLatestLogs
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The ride screen: live power on the rev counter, cadence and a couple of secondary
 * readouts underneath, all refreshed once a second.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    /** The ride itself (Bluetooth, smoother, log); lives outside this Activity so rotation keeps it. */
    private lateinit var ride: Ride
    private val settings: RiderSettings get() = ride.settings
    private val bluetooth: BluetoothManager get() = ride.bluetooth
    private val smoother: PowerSmoother get() = ride.smoother
    private val recovery: HeartRateRecovery get() = ride.recovery

    private var devicePickerDialog: AlertDialog? = null
    private var pickerDevices: List<ScannedDevice> = emptyList()
    private val pickerRows = ArrayList<View>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.all { it }) {
            beginConnect()
        } else {
            binding.statusText.text = getString(R.string.permission_required)
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            beginConnect()
        } else {
            binding.statusText.text = getString(R.string.bluetooth_disabled)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()

        // Nobody wants the screen dozing off mid-interval.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        ride = Ride.get(this)

        binding.revCounter.setFtp(settings.ftpWatts)
        binding.ftpButton.text = getString(R.string.ftp_button, settings.ftpWatts)
        binding.ftpButton.setOnClickListener { showFtpDialog() }
        binding.shareButton.setOnClickListener { shareLatestLogs(this) }
        binding.historyButton.setOnClickListener { startActivity(Intent(this, HistoryActivity::class.java)) }
        binding.connectButton.setOnClickListener { onConnectButtonClicked() }
        binding.startSessionButton.setOnClickListener { onStartSessionClicked() }

        renderZone(null)
        observeConnection()
        startDisplayRefresh()
        binding.mainScroll?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitDialAboveFold() }

        // Debug builds only: adb can start a check of the history and ride-log plumbing.
        if (BuildConfig.DEBUG && savedInstanceState == null &&
            intent?.getStringExtra(SelfTest.EXTRA) == "history"
        ) {
            SelfTest.run(this)
        }

        // Reconnect to the bike and strap from last time without a tap, unless they are
        // already up (after a rotation, or coming back from home with the bike connected).
        // First-run users (nothing remembered, or permissions not yet granted) still start
        // from the button.
        if (savedInstanceState == null &&
            bluetooth.connectionState.value is ConnectionState.Idle &&
            bluetooth.hasRememberedDevices() &&
            bluetooth.hasPermissions() &&
            bluetooth.isBluetoothEnabled()
        ) {
            beginConnect()
        }
        if (savedInstanceState == null) startRequestedSession(intent)
    }

    override fun onResume() {
        super.onResume()
        // A test result may have changed FTP while the session screen was on top.
        binding.ftpButton.text = getString(R.string.ftp_button, settings.ftpWatts)
        binding.revCounter.setFtp(settings.ftpWatts)
        binding.startSessionButton.setText(
            if (ActiveSession.isRunning) R.string.action_resume_session else R.string.action_start_session
        )
    }

    override fun onDestroy() {
        devicePickerDialog?.dismiss()
        devicePickerDialog = null
        super.onDestroy()
    }

    // ------------------------------------------------------------- connecting

    private fun onConnectButtonClicked() {
        when (bluetooth.connectionState.value) {
            is ConnectionState.Idle, is ConnectionState.Error -> beginConnect()
            else -> {
                ride.connectedAtElapsedMs = null
                bluetooth.disconnect()
            }
        }
    }

    private fun beginConnect() {
        if (!bluetooth.hasPermissions()) {
            permissionLauncher.launch(BluetoothManager.requiredPermissions())
            return
        }
        if (!bluetooth.isBluetoothEnabled()) {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        ride.connectedAtElapsedMs = null
        bluetooth.startScan()
    }

    private fun observeConnection() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bluetooth.connectionState.collect { state -> renderConnectionState(state) }
            }
        }
        // The picker is driven separately from the trainer state, because it may be asking
        // only about a strap while the bike is already connected.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bluetooth.pendingChoices.collect { devices ->
                    if (devices.isEmpty()) {
                        devicePickerDialog?.dismiss()
                    } else {
                        showDevicePicker(devices)
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                bluetooth.heartRate.state.collect { refreshPickerRows() }
            }
        }
    }

    private fun renderConnectionState(state: ConnectionState) {
        val connected = state is ConnectionState.Connected
        val busy = state is ConnectionState.Scanning ||
            state is ConnectionState.Connecting ||
            state is ConnectionState.Reconnecting

        binding.statusText.text = when (state) {
            is ConnectionState.Idle -> getString(R.string.status_idle)
            is ConnectionState.Scanning -> getString(R.string.status_scanning)
            is ConnectionState.DevicesFound -> getString(R.string.picker_title)
            is ConnectionState.Connecting -> getString(R.string.status_connecting, state.deviceName)
            is ConnectionState.Connected -> bikeAndStrap()
            is ConnectionState.Reconnecting ->
                getString(R.string.status_reconnecting, state.deviceName)
            is ConnectionState.Error -> state.message
        }
        val hint = (state as? ConnectionState.Error)?.hint
        binding.statusHint.text = hint ?: ""
        binding.statusHint.visibility = if (hint != null) View.VISIBLE else View.GONE
        binding.statusText.setTextColor(
            ContextCompat.getColor(
                this,
                if (state is ConnectionState.Error) R.color.zone_6 else R.color.text_secondary,
            )
        )

        val dotColour = when {
            connected -> R.color.status_connected
            busy -> R.color.zone_4
            state is ConnectionState.Error -> R.color.zone_6
            else -> R.color.status_idle
        }
        binding.statusDot.backgroundTintList =
            ContextCompat.getColorStateList(this, dotColour)

        binding.connectButton.setText(
            when {
                busy -> R.string.action_searching
                connected || state is ConnectionState.DevicesFound -> R.string.action_disconnect
                else -> R.string.action_connect
            }
        )

        refreshPickerRows()
    }

    // ---------------------------------------------------------- device picker

    private enum class PickerStatus { AVAILABLE, CONNECTING, CONNECTED }

    /**
     * Lists every bike and strap the scan found. Tapping a row connects it and the row
     * stays, ticked once the device is up. The dialog closes on Done, or by itself once
     * both a bike and a strap are connected.
     */
    private fun showDevicePicker(devices: List<ScannedDevice>) {
        if (devicePickerDialog?.isShowing == true && pickerDevices == devices) {
            refreshPickerRows()
            return
        }
        devicePickerDialog?.dismiss()

        val view = layoutInflater.inflate(R.layout.dialog_device_picker, null)
        val list = view.findViewById<LinearLayout>(R.id.deviceList)
        pickerDevices = devices
        pickerRows.clear()
        devices.forEach { device ->
            val row = layoutInflater.inflate(R.layout.item_device, list, false)
            row.findViewById<TextView>(R.id.deviceName).text = device.name
            row.findViewById<TextView>(R.id.deviceKind).setText(
                when (device.kind) {
                    DeviceKind.TRAINER -> R.string.picker_kind_bike
                    DeviceKind.HEART_RATE -> R.string.picker_kind_hr
                }
            )
            row.setOnClickListener {
                if (pickerStatus(device) == PickerStatus.AVAILABLE) bluetooth.connect(device)
                refreshPickerRows()
            }
            list.addView(row)
            pickerRows += row
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.picker_title)
            .setView(view)
            .setPositiveButton(R.string.picker_done) { _, _ -> bluetooth.dismissChoices() }
            .setOnCancelListener { bluetooth.dismissChoices() }
            .create()
        // Dismiss callbacks arrive asynchronously, so only the current dialog may clear state.
        dialog.setOnDismissListener { dismissed: DialogInterface ->
            if (devicePickerDialog === dismissed) {
                devicePickerDialog = null
                pickerDevices = emptyList()
                pickerRows.clear()
            }
        }
        devicePickerDialog = dialog
        dialog.show()
        refreshPickerRows()
    }

    private fun pickerStatus(device: ScannedDevice): PickerStatus = when (device.kind) {
        DeviceKind.TRAINER -> {
            if (device.address != bluetooth.trainerAddress) {
                PickerStatus.AVAILABLE
            } else when (bluetooth.connectionState.value) {
                is ConnectionState.Connected -> PickerStatus.CONNECTED
                is ConnectionState.Connecting, is ConnectionState.Reconnecting -> PickerStatus.CONNECTING
                else -> PickerStatus.AVAILABLE
            }
        }
        DeviceKind.HEART_RATE -> {
            if (device.address != bluetooth.heartRate.preferredAddress) {
                PickerStatus.AVAILABLE
            } else when (bluetooth.heartRate.state.value) {
                is HeartRateState.Connected -> PickerStatus.CONNECTED
                is HeartRateState.Connecting, is HeartRateState.Reconnecting -> PickerStatus.CONNECTING
                else -> PickerStatus.AVAILABLE
            }
        }
    }

    /** Repaints each row's hint and tick, and closes the picker once both devices are up. */
    private fun refreshPickerRows() {
        if (devicePickerDialog == null) return
        pickerRows.forEachIndexed { index, row ->
            val device = pickerDevices.getOrNull(index) ?: return@forEachIndexed
            val status = pickerStatus(device)
            row.findViewById<TextView>(R.id.deviceHint).setText(
                when (status) {
                    PickerStatus.AVAILABLE -> R.string.picker_tap_to_connect
                    PickerStatus.CONNECTING -> R.string.picker_connecting
                    PickerStatus.CONNECTED -> R.string.picker_connected
                }
            )
            row.findViewById<View>(R.id.deviceTick).visibility =
                if (status == PickerStatus.CONNECTED) View.VISIBLE else View.INVISIBLE
        }
        val bikeUp = bluetooth.connectionState.value is ConnectionState.Connected
        val strapUp = bluetooth.heartRate.state.value is HeartRateState.Connected
        if (bikeUp && strapUp) bluetooth.dismissChoices()
    }

    // ------------------------------------------------------------ live readout

    /**
     * Portrait only: caps the dial so that gear, HR and the recovery line under it still
     * fit in the visible part of the scroll view. On a tall screen the cap is above the
     * dial's natural size and changes nothing; on a short one the dial draws smaller.
     */
    private fun fitDialAboveFold() {
        val scroll = binding.mainScroll ?: return
        val viewport = scroll.height - scroll.paddingTop - scroll.paddingBottom
        if (viewport <= 0) return
        val below = listOf(binding.gearValue, binding.hrValue, binding.recoveryValue).sumOf { view ->
            val margins = view.layoutParams as? ViewGroup.MarginLayoutParams
            view.height + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
        }
        val dialMargins = binding.revCounter.layoutParams as? ViewGroup.MarginLayoutParams
        val dialMarginTop = dialMargins?.topMargin ?: 0
        val minimum = (MIN_DIAL_HEIGHT_DP * resources.displayMetrics.density).toInt()
        val cap = (viewport - below - dialMarginTop).coerceAtLeast(minimum)
        // Posted: changing the cap requests a layout, which must not happen inside this one.
        if (cap != binding.revCounter.maxDialHeight) binding.revCounter.post { binding.revCounter.maxDialHeight = cap }
    }

    /** Repaints every readout once a second for as long as the screen is in front. */
    private fun startDisplayRefresh() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    renderLiveData()
                    delay(REFRESH_INTERVAL_MS)
                }
            }
        }
    }

    private fun renderLiveData() {
        val now = SystemClock.elapsedRealtime()
        val sample = bluetooth.liveSample.value
        val age = sample?.let { now - it.receivedAtElapsedMs }
        val fresh = sample != null && age != null && age <= BluetoothManager.STALE_AFTER_MS
        val data = if (fresh) sample?.data else null

        // Smoothed power drives the needle and the zone chip; cadence below is left raw.
        val watts = if (fresh) smoother.average(now) else null
        binding.revCounter.setPower(watts)
        renderZone(watts)

        // Gear comes from the Wattbike custom characteristic (see WattbikeGearParser), not
        // from FTMS. It only updates on a shift, so it is not blanked by the stale rule. The
        // assumed start-of-session gear is drawn in the secondary colour until confirmed.
        val gear = ride.currentGear()
        binding.gearValue.text = gear
            ?.let { getString(R.string.gear_value, it.gear) }
            ?: getString(R.string.gear_unknown)
        binding.gearValue.setTextColor(
            ContextCompat.getColor(
                this,
                if (gear?.confirmed == true) R.color.text_primary else R.color.text_secondary,
            )
        )

        // Heart rate: "HR --" without a strap or a fresh reading, dimmed when the strap has
        // lost skin contact.
        val hr = ride.currentHeartRate(now)
        val battery = bluetooth.heartRate.battery.value
        binding.hrValue.text = when {
            bluetooth.heartRate.state.value !is HeartRateState.Connected -> getString(R.string.hr_no_strap_line)
            hr == null -> getString(R.string.hr_unknown)
            else -> getString(R.string.hr_value, hr.bpm)
        } + (battery?.let { " · " + getString(if (it <= HeartRateMonitor.BATTERY_LOW_PERCENT) R.string.hr_battery_low else R.string.hr_battery, it) } ?: "")
        binding.hrValue.setTextColor(
            ContextCompat.getColor(
                this,
                if (hr != null && !hr.contactLost) R.color.text_primary else R.color.text_secondary,
            )
        )

        binding.recoveryValue.text = recoveryText()

        binding.readouts.cadenceValue.text = data?.instantaneousCadenceRpm
            ?.roundToInt()?.toString() ?: getString(R.string.no_reading)

        binding.readouts.speedValue.text = data?.instantaneousSpeedKph?.let {
            getString(R.string.speed_value, String.format(Locale.UK, "%.1f", it))
        } ?: getString(R.string.no_reading)

        binding.readouts.elapsedValue.text = formatElapsed(data?.elapsedTimeSeconds)

        // A connected trainer that has gone quiet means the rider has stopped pedalling.
        val state = bluetooth.connectionState.value
        if (state is ConnectionState.Connected) {
            binding.statusText.text = if (fresh) bikeAndStrap() else getString(R.string.status_waiting_for_data)
        }
    }

    /** "Bike ✓ · Strap ✓", "Bike ✓ · Strap — not found" and so on, for a connected bike. */
    private fun bikeAndStrap(): String {
        val strap = when (bluetooth.heartRate.state.value) {
            is HeartRateState.Connected -> R.string.status_strap_ok
            is HeartRateState.Connecting, is HeartRateState.Reconnecting -> R.string.status_strap_connecting
            else -> R.string.status_strap_missing
        }
        return getString(R.string.status_pair, getString(R.string.status_bike_ok), getString(strap))
    }

    private fun renderZone(watts: Int?) {
        binding.zoneChip.isVisible = watts != null
        if (watts == null) return
        val ftp = settings.ftpWatts
        val zone = PowerZones.zoneFor(watts, ftp)
        val colour = ContextCompat.getColor(this, zone.colorRes)
        binding.zoneChip.text =
            getString(R.string.zone_summary, zone.number, zone.label, zone.rangeLabel(ftp))
        binding.zoneChip.setTextColor(colour)
        binding.zoneChip.backgroundTintList = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(colour, ZONE_CHIP_BACKGROUND_ALPHA)
        )
    }

    /**
     * Live during the first 60 s of a window ("Recovery · HR 146 · 23 s"), then the 60 s
     * drop while the window runs on, then both drops once 120 s is in. Outside a window
     * the last completed reading stays until the next effort replaces it.
     */
    private fun recoveryText(): String {
        val progress = recovery.progress.value
        val latest = recovery.latest.value
        return when {
            progress != null && progress.secondsSinceEnd < HeartRateRecovery.SHORT_WINDOW_SECONDS ->
                getString(
                    R.string.recovery_live,
                    progress.hrBpm?.toString() ?: getString(R.string.no_reading),
                    progress.secondsSinceEnd,
                )
            latest == null -> getString(R.string.recovery_unknown)
            latest.hrr120 != null ->
                getString(R.string.recovery_both, formatDrop(latest.hrr60), formatDrop(latest.hrr120))
            else -> getString(R.string.recovery_value, formatDrop(latest.hrr60))
        }
    }

    private fun formatElapsed(reportedSeconds: Int?): String {
        val seconds = reportedSeconds
            ?: ride.connectedAtElapsedMs?.let {
                ((SystemClock.elapsedRealtime() - it) / 1000L).toInt()
            }
            ?: return getString(R.string.no_reading)
        return clock(seconds)
    }

    // ------------------------------------------------------- training session

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startRequestedSession(intent)
    }

    /**
     * Starts the library session [EXTRA_START_SESSION] names, from FTP and the recovery
     * setting as they are now, and opens the session screen. A session already under way
     * is shown instead of replaced.
     */
    private fun startRequestedSession(intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_START_SESSION) ?: return
        intent.removeExtra(EXTRA_START_SESSION)
        val resume = intent.getBooleanExtra(EXTRA_RESUME, false)
        intent.removeExtra(EXTRA_RESUME)
        val video = intent.getStringExtra(EXTRA_VIDEO)
        intent.removeExtra(EXTRA_VIDEO)
        if (!ActiveSession.isRunning) {
            val checkpoint = if (resume) SessionCheckpoint.read(this) else null
            val resumed = checkpoint?.resume()
            if (checkpoint != null && resumed != null) {
                ActiveSession.start(resumed, checkpoint.startedAtMs)
            } else {
                val training = TrainingState(this)
                val trained = RiderProfile(this).entryProfile == EntryProfile.TRAINED
                val session = Ladder.resolve(id, training.ladderRung(trained)) ?: return
                val size = intent.getDoubleExtra(EXTRA_SIZE, 1.0).takeIf { it in session.sizes } ?: 1.0
                // A flat day: "Go 85%" eases targets and the HR gate; either choice is ridden light.
                val light = Light.entries[intent.getIntExtra(EXTRA_LIGHT, 0)]
                val boost = if (light == Light.EASED) Plan.EASED_PERCENT else training.boostPercent(id, settings.ftpWatts)
                val setting = if (light == Light.EASED) Plan.easier(settings.recoverySetting) else settings.recoverySetting
                val built = session.build(settings.ftpWatts, setting, boost, size)
                    .copy(light = light != Light.NONE, offPlan = intent.getBooleanExtra(EXTRA_OFF_PLAN, false))
                ActiveSession.start(SessionController(built))
            }
            SessionService.start(this)
        }
        val session = Intent(this, SessionActivity::class.java)
        // Something to watch opens over the session screen; the session runs on in its notification.
        val watch = video?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (watch != null && runCatching { startActivities(arrayOf(session, watch)) }.isSuccess) return
        startActivity(session)
    }

    /**
     * Opens the session screen if a session is under way, otherwise the session library
     * to pick one.
     */
    private fun onStartSessionClicked() {
        if (ActiveSession.isRunning) {
            startActivity(Intent(this, SessionActivity::class.java))
        } else {
            startActivity(Intent(this, LibraryActivity::class.java))
        }
    }

    // --------------------------------------------------------------- settings

    private fun showFtpDialog() {
        showSettingsDialog(this, settings) {
            binding.ftpButton.text = getString(R.string.ftp_button, settings.ftpWatts)
            binding.revCounter.setFtp(settings.ftpWatts)
            renderLiveData()
        }
    }

    companion object {
        /** A [Library] session id to start as soon as this screen is up. */
        private const val EXTRA_START_SESSION = "start_session"
        private const val EXTRA_SIZE = "size"
        private const val EXTRA_RESUME = "resume"
        private const val EXTRA_LIGHT = "light"
        private const val EXTRA_VIDEO = "video"
        private const val EXTRA_OFF_PLAN = "off_plan"

        /**
         * Starts [sessionId] from this screen, which owns the ride the session runs on:
         * brought back to the top if it is already open, created (and the bike reconnected)
         * if not.
         */
        fun startSession(
            context: Context,
            sessionId: String,
            size: Double,
            resume: Boolean = false,
            light: Light = Light.NONE,
            video: String? = null,
            offPlan: Boolean = false,
        ) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_START_SESSION, sessionId)
                    .putExtra(EXTRA_OFF_PLAN, offPlan)
                    .putExtra(EXTRA_VIDEO, video)
                    .putExtra(EXTRA_SIZE, size)
                    .putExtra(EXTRA_RESUME, resume)
                    .putExtra(EXTRA_LIGHT, light.ordinal)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }

        private const val REFRESH_INTERVAL_MS = 1_000L

        /** The dial never shrinks below this, however short the screen. */
        private const val MIN_DIAL_HEIGHT_DP = 140
        private const val ZONE_CHIP_BACKGROUND_ALPHA = 38
    }
}
