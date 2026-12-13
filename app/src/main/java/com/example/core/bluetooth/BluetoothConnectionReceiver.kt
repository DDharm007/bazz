package com.example.core.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

sealed class BluetoothSystemEvent {
    data class AclConnected(val address: String, val name: String?) : BluetoothSystemEvent()
    data class AclDisconnected(val address: String, val name: String?) : BluetoothSystemEvent()
    data class AdapterStateChanged(val enabled: Boolean) : BluetoothSystemEvent()
}

object BluetoothEventBus {
    private val _events = MutableSharedFlow<BluetoothSystemEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<BluetoothSystemEvent> = _events.asSharedFlow()

    fun emit(event: BluetoothSystemEvent) {
        _events.tryEmit(event)
    }
}

class BluetoothConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                val device = extractDevice(intent) ?: return
                val name = runCatching { device.name }.getOrNull()
                BluetoothEventBus.emit(BluetoothSystemEvent.AclConnected(device.address, name))
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                val device = extractDevice(intent) ?: return
                val name = runCatching { device.name }.getOrNull()
                BluetoothEventBus.emit(BluetoothSystemEvent.AclDisconnected(device.address, name))
            }
            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state == BluetoothAdapter.STATE_ON || state == BluetoothAdapter.STATE_OFF) {
                    BluetoothEventBus.emit(
                        BluetoothSystemEvent.AdapterStateChanged(state == BluetoothAdapter.STATE_ON)
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }
}
