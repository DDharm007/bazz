package com.example.core.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.example.core.permissions.PermissionManager

/**
 * Android 14+ compliant connectedDevice foreground service for background connection monitoring
 * and left-behind location recording.
 */
class BazzMonitorService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val deviceLabel = intent?.getStringExtra(EXTRA_DEVICE_LABEL) ?: "Monitoring wireless audio"
        val notification = BazzNotificationHelper.buildMonitorNotification(this, deviceLabel)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    BazzNotificationHelper.NOTIF_ID_MONITOR,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(BazzNotificationHelper.NOTIF_ID_MONITOR, notification)
            }
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    companion object {
        const val ACTION_START = "com.example.bazz.ACTION_START_MONITOR"
        const val ACTION_STOP = "com.example.bazz.ACTION_STOP_MONITOR"
        const val EXTRA_DEVICE_LABEL = "extra_device_label"

        fun start(context: Context, deviceLabel: String) {
            if (!PermissionManager.hasBluetoothConnect(context)) return
            val intent = Intent(context, BazzMonitorService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_DEVICE_LABEL, deviceLabel)
            }
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, BazzMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }
}
