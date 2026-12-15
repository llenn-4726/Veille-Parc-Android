package com.veilleparc.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Sends this phone's measurements every 5 seconds while "Send this phone's measurements" is on.
 * It is a foreground service with a permanent, quiet notification: the console marks a device
 * offline after 15 seconds without a report, which background jobs cannot guarantee.
 */
class ReportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private enum class State { Encrypted, Plain, Failed }
    private var lastState: State? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(getString(R.string.service_starting)), type)
        if (job?.isActive != true) job = scope.launch { loop() }
        return START_STICKY
    }

    private suspend fun loop() {
        val store = SettingsStore(this)
        while (scope.isActive) {
            val settings = store.load()
            if (!store.sendEnabled || !settings.canSend) { stopSelf(); return }
            val result = runCatching {
                Api.sendReport(settings, Api.reportJson(PhoneMetrics.deviceId(this, store), PhoneMetrics.collect(this), BuildConfig.VERSION_NAME))
            }
            store.recordSend(result)
            val state = result.fold({ encrypted -> if (encrypted) State.Encrypted else State.Plain }, { State.Failed })
            if (state != lastState) {
                lastState = state
                val text = when (state) {
                    State.Encrypted -> getString(R.string.service_ok_encrypted, settings.reportAddress)
                    State.Plain -> getString(R.string.service_ok, settings.reportAddress)
                    State.Failed -> getString(R.string.service_error, settings.reportAddress)
                }
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
            }
            delay(INTERVAL_MS)
        }
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.service_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "reporting"
        private const val NOTIFICATION_ID = 1
        private const val INTERVAL_MS = 5_000L

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ReportService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ReportService::class.java))
        }

        private fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.service_channel), NotificationManager.IMPORTANCE_LOW)
            channel.description = context.getString(R.string.service_channel_description)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }
}

/** Resumes sending after a reboot or an app update, if it was on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = SettingsStore(context)
        if (store.sendEnabled && store.load().canSend) ReportService.start(context)
    }
}
