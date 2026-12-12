package com.mywatt.app.session

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mywatt.app.R
import com.mywatt.app.bluetooth.BluetoothManager
import com.mywatt.app.bluetooth.ConnectionState
import com.mywatt.app.bluetooth.DeviceKind
import com.mywatt.app.bluetooth.HeartRateState
import com.mywatt.app.bluetooth.ScannedDevice
import com.mywatt.app.data.SessionCheckpoint
import com.mywatt.app.data.TrainingState
import com.mywatt.app.databinding.ActivityGetReadyBinding
import com.mywatt.app.engine.Ladder
import com.mywatt.app.engine.Light
import com.mywatt.app.engine.Plan
import com.mywatt.app.engine.SessionController
import com.mywatt.app.ride.Connector
import com.mywatt.app.ride.Ride
import com.mywatt.app.ui.padForSystemBars
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Before a session: finds the bike and strap (searching…, the name with a tick, or not
 * found with Retry; several bikes in range are listed to pick from), shows live watts once
 * the bike sends power, and starts the session (its clock and a fresh ride log) only on
 * Start session, which needs the bike connected and sending. The strap is optional.
 */
class GetReadyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGetReadyBinding
    private lateinit var ride: Ride
    private val bluetooth: BluetoothManager get() = ride.bluetooth
    private val connector = Connector(this) { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }

    /** The bike has sent power at least once on this page. */
    private var powerSeen = false
    private var shownChoices: List<ScannedDevice> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityGetReadyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.padForSystemBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ride = Ride.get(this)

        val id = intent.getStringExtra(EXTRA_SESSION) ?: return finish()
        binding.titleText.text = if (intent.getBooleanExtra(EXTRA_RESUME, false)) {
            SessionCheckpoint.read(this)?.sessionName
        } else {
            Ladder.resolve(id, TrainingState(this).ladderRung())?.name
        }
        binding.bikeRetry.setOnClickListener { connector.connect() }
        binding.strapRetry.setOnClickListener { connector.connect() }
        binding.startButton.setOnClickListener { begin(id) }

        val bike = bluetooth.connectionState.value
        if (savedInstanceState == null && (bike is ConnectionState.Idle || bike is ConnectionState.Error)) connector.connect()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    render()
                    delay(REFRESH_MS)
                }
            }
        }
    }

    private fun render() {
        val bike = bluetooth.connectionState.value
        val bikeUp = bike is ConnectionState.Connected
        val strap = bluetooth.heartRate.state.value
        val strapUp = strap is HeartRateState.Connected
        val scanning = bluetooth.isScanning

        binding.bikeStatus.text = when (bike) {
            is ConnectionState.Connected -> getString(R.string.ready_found, bike.deviceName)
            is ConnectionState.DevicesFound -> getString(R.string.ready_pick)
            is ConnectionState.Scanning, is ConnectionState.Connecting, is ConnectionState.Reconnecting -> getString(R.string.ready_searching)
            else -> getString(if (scanning) R.string.ready_searching else R.string.ready_not_found)
        }
        binding.bikeRetry.isVisible = !scanning && (bike is ConnectionState.Idle || bike is ConnectionState.Error)

        val battery = bluetooth.heartRate.battery.value
        binding.strapStatus.text = when (strap) {
            is HeartRateState.Connected ->
                if (battery != null) getString(R.string.ready_found_battery, strap.deviceName, battery) else getString(R.string.ready_found, strap.deviceName)
            is HeartRateState.Connecting, is HeartRateState.Reconnecting -> getString(R.string.ready_searching)
            else -> getString(if (scanning) R.string.ready_searching else R.string.ready_not_found)
        }
        binding.strapRetry.isVisible = !scanning && strap is HeartRateState.Idle

        renderChoices(bluetooth.pendingChoices.value.filter {
            if (it.kind == DeviceKind.TRAINER) !bikeUp else !strapUp
        })

        val sample = bluetooth.liveSample.value
        val fresh = sample != null && SystemClock.elapsedRealtime() - sample.receivedAtElapsedMs <= BluetoothManager.STALE_AFTER_MS
        val watts = sample?.data?.instantaneousPowerWatts?.takeIf { fresh && bikeUp }
        if (watts != null && watts > 0) powerSeen = true
        binding.wattsValue.isVisible = powerSeen && bikeUp
        binding.wattsValue.text = getString(R.string.ready_watts, watts ?: 0)
        binding.wattsHint.isVisible = !(powerSeen && bikeUp)
        binding.startButton.isEnabled = bikeUp && powerSeen
    }

    /** One row per device to pick from, rebuilt only when the list changes. */
    private fun renderChoices(choices: List<ScannedDevice>) {
        if (choices == shownChoices) return
        shownChoices = choices
        val list = binding.choiceList
        list.removeAllViews()
        choices.forEach { device ->
            val row = layoutInflater.inflate(R.layout.item_list_row, list, false)
            row.findViewById<TextView>(R.id.rowTitle).text = device.name
            row.findViewById<TextView>(R.id.rowSubtitle).setText(
                if (device.kind == DeviceKind.TRAINER) R.string.picker_kind_bike else R.string.picker_kind_hr
            )
            row.setOnClickListener {
                bluetooth.connect(device)
                render()
            }
            list.addView(row)
        }
    }

    /**
     * Starts the session the intent names, from FTP and the recovery setting as they are
     * now (or resumes the saved one), with a fresh ride log, and opens the session screen.
     */
    private fun begin(id: String) {
        bluetooth.dismissChoices()
        if (!ActiveSession.isRunning) {
            ride.restartRideLog()
            val settings = ride.settings
            val checkpoint = if (intent.getBooleanExtra(EXTRA_RESUME, false)) SessionCheckpoint.read(this) else null
            val resumed = checkpoint?.resume()
            if (checkpoint != null && resumed != null) {
                ActiveSession.start(resumed, checkpoint.startedAtMs)
            } else {
                val training = TrainingState(this)
                val session = Ladder.resolve(id, training.ladderRung()) ?: return finish()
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
        val screen = Intent(this, SessionActivity::class.java)
        // Something to watch opens over the session screen; the session runs on in its notification.
        val watch = intent.getStringExtra(EXTRA_VIDEO)
            ?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (watch == null || runCatching { startActivities(arrayOf(screen, watch)) }.isFailure) startActivity(screen)
        finish()
    }

    companion object {
        private const val EXTRA_SESSION = "session"
        private const val EXTRA_SIZE = "size"
        private const val EXTRA_RESUME = "resume"
        private const val EXTRA_LIGHT = "light"
        private const val EXTRA_VIDEO = "video"
        private const val EXTRA_OFF_PLAN = "off_plan"
        private const val REFRESH_MS = 500L

        /**
         * Opens the get-ready page for library session [sessionId] (or [resume]s the saved
         * one). A session already under way is shown instead.
         */
        fun start(
            context: Context,
            sessionId: String,
            size: Double,
            resume: Boolean = false,
            light: Light = Light.NONE,
            video: String? = null,
            offPlan: Boolean = false,
        ) {
            if (ActiveSession.isRunning) {
                context.startActivity(Intent(context, SessionActivity::class.java))
                return
            }
            context.startActivity(
                Intent(context, GetReadyActivity::class.java)
                    .putExtra(EXTRA_SESSION, sessionId)
                    .putExtra(EXTRA_SIZE, size)
                    .putExtra(EXTRA_RESUME, resume)
                    .putExtra(EXTRA_LIGHT, light.ordinal)
                    .putExtra(EXTRA_VIDEO, video)
                    .putExtra(EXTRA_OFF_PLAN, offPlan),
            )
        }
    }
}
