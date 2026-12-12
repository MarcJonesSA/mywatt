package com.mywatt.app.ride

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.mywatt.app.R
import com.mywatt.app.bluetooth.BluetoothManager
import com.mywatt.app.bluetooth.ConnectionState

/**
 * Starts a scan for the bike and strap from [activity], first asking for Bluetooth
 * permissions and for Bluetooth to be switched on if needed; [onBlocked] gets the message
 * when the rider says no. Made as a property of the activity, before it is created.
 */
class Connector(private val activity: ComponentActivity, private val onBlocked: (Int) -> Unit) {

    private val permissions = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.all { granted -> granted }) connect() else onBlocked(R.string.permission_required)
    }

    private val enable = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK) connect() else onBlocked(R.string.bluetooth_disabled)
    }

    fun connect() {
        val ride = Ride.get(activity)
        val bluetooth = ride.bluetooth
        if (!bluetooth.hasPermissions()) {
            permissions.launch(BluetoothManager.requiredPermissions())
            return
        }
        if (!bluetooth.isBluetoothEnabled()) {
            enable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            return
        }
        // A scan for the strap alone leaves the bike's connection clock running.
        if (bluetooth.connectionState.value !is ConnectionState.Connected) ride.connectedAtElapsedMs = null
        bluetooth.startScan()
    }
}
