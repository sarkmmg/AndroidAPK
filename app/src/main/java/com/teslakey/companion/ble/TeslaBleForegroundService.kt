package com.teslakey.companion.ble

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
import androidx.core.app.NotificationCompat
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.telemetry.TelemetryBridgeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service (connectedDevice) that maintains BLE presence for optional passive
 * phone-key mode (OFF by default) and runs the 60s sleep-aware telemetry bridge.
 */
class TeslaBleForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var telemetryLoopJob: Job? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Android 14/15 may throw ForegroundServiceStartNotAllowedException or SecurityException
            // if BLUETOOTH_CONNECT is missing or app transitioned from background.
            stopSelf()
            return
        }
        startTelemetryPollingLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        telemetryLoopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startTelemetryPollingLoop() {
        val prefs = SecurePrefsRepository(applicationContext)
        val repository = TelemetryBridgeRepository()
        var currentIntervalMs = BASE_POLL_INTERVAL_MS

        telemetryLoopJob = serviceScope.launch {
            while (isActive) {
                val config = prefs.loadBridgeConfig()
                if (config.apiToken.isNotBlank() && config.vehicleId.isNotBlank()) {
                    val result = repository.pollAndForward(config)
                    // Back off up to 10 minutes when asleep; NEVER wake the car.
                    currentIntervalMs = if (result.isAsleep) {
                        (currentIntervalMs * 2).coerceAtMost(MAX_SLEEP_BACKOFF_MS)
                    } else {
                        BASE_POLL_INTERVAL_MS
                    }
                } else {
                    currentIntervalMs = BASE_POLL_INTERVAL_MS
                }
                delay(currentIntervalMs)
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_notification_title),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.service_notification_text)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "teslakey_connected_device"
        private const val NOTIFICATION_ID = 2110
        private const val BASE_POLL_INTERVAL_MS = 60_000L
        private const val MAX_SLEEP_BACKOFF_MS = 600_000L
        const val ACTION_STOP = "com.teslakey.companion.action.STOP_SERVICE"
    }
}
