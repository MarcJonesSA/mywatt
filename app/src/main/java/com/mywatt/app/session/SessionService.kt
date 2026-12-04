package com.mywatt.app.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.mywatt.app.R
import com.mywatt.app.data.SessionCheckpoint
import com.mywatt.app.engine.Recovery
import com.mywatt.app.engine.SessionController
import com.mywatt.app.engine.SessionState
import com.mywatt.app.engine.clock
import com.mywatt.app.ride.Ride
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Keeps a training session running when the screen is off, during a call or with the app
 * in the background: a foreground service holding the [Ride] (Bluetooth, ride log, the
 * 1 Hz session clock and the cues) and a partial wake lock, with a notification showing
 * the block and time left and Pause and End buttons. Every [CHECKPOINT_MS] it writes a
 * [SessionCheckpoint] so a crash can be resumed. Stops itself when the session ends.
 */
class SessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Ride.get(this)
        val controller = ActiveSession.controller.value
        // Foreground first in every case: a service started this way must call it even to stop.
        val started = goForeground(notification(controller, controller?.state?.value, false))
        if (!started || controller == null || controller.ended) {
            stopSelf()
            return
        }
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyWatt:session")
            .apply { acquire(MAX_SESSION_MS) }
        scope.launch {
            ActiveSession.controller.collectLatest { c ->
                if (c == null) {
                    stopSelf()
                    return@collectLatest
                }
                launch { checkpoints(c) }
                combine(c.state, c.paused, c.result) { state, paused, result -> Triple(state, paused, result) }
                    .collect { (state, paused, result) ->
                        if (result != null) stopSelf() else notify(notification(c, state, paused))
                    }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = ActiveSession.controller.value
        when (intent?.action) {
            ACTION_PAUSE -> controller?.togglePause()
            ACTION_END -> controller?.end()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private suspend fun checkpoints(controller: SessionController) {
        while (!controller.ended) {
            delay(CHECKPOINT_MS)
            if (controller.ended) break
            withContext(Dispatchers.IO) {
                runCatching { SessionCheckpoint.write(applicationContext, controller, ActiveSession.startedAtMs) }
                    .onFailure { Log.w(TAG, "Could not write checkpoint", it) }
            }
        }
    }

    /** Starts in the foreground; false if the system refuses (e.g. no Bluetooth permission on Android 14). */
    private fun goForeground(notification: Notification): Boolean = runCatching {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }.onFailure { Log.w(TAG, "Could not start in the foreground", it) }.isSuccess

    private fun notify(notification: Notification) {
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification) }
    }

    private fun notification(controller: SessionController?, state: SessionState?, paused: Boolean): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val block = state?.block?.label ?: getString(R.string.session_complete)
        val time = when {
            paused -> getString(R.string.session_paused)
            state?.block is Recovery -> getString(R.string.notification_recovering, clock(state.secondsInBlock))
            else -> state?.secondsLeft?.let { getString(R.string.notification_left, clock(it)) }.orEmpty()
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(controller?.session?.name ?: getString(R.string.app_name))
            .setContentText(listOf(block, time).filter { it.isNotEmpty() }.joinToString(" · "))
            .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, getString(if (paused) R.string.action_resume else R.string.action_pause), action(ACTION_PAUSE))
            .addAction(0, getString(R.string.action_end), action(ACTION_END))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .build()
    }

    private fun action(name: String): PendingIntent = PendingIntent.getService(
        this, name.hashCode(), Intent(this, SessionService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "SessionService"
        private const val CHANNEL = "session"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_PAUSE = "com.mywatt.app.PAUSE"
        private const val ACTION_END = "com.mywatt.app.END"
        private const val CHECKPOINT_MS = 10_000L

        /** The wake lock lets go after this long even if the session somehow never ends. */
        private const val MAX_SESSION_MS = 5 * 60 * 60 * 1000L

        /**
         * Starts the service for the session [ActiveSession] holds. Android 14 lets a
         * connected-device service run only with Bluetooth permission; without it there is
         * no bike to keep, and the session runs while the app is open, as before.
         */
        fun start(context: Context) {
            if (Build.VERSION.SDK_INT >= 34 &&
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            runCatching { ContextCompat.startForegroundService(context, Intent(context, SessionService::class.java)) }
                .onFailure { Log.w(TAG, "Could not start the session service", it) }
        }
    }
}
