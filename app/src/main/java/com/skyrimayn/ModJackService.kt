package com.skyrimayn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import app.gamenative.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps the app and Wi-Fi awake while a Wabbajack list downloads and installs, with its progress as a notification. */
class ModJackService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "ModJack", NotificationManager.IMPORTANCE_LOW))
        startForeground(ID, notification())
        lastStart = startId
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SkyrimAYN:modjack").apply { setReferenceCounted(false); acquire(24 * 3600_000L) }
            @Suppress("DEPRECATION")
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "SkyrimAYN:modjack").apply { setReferenceCounted(false); acquire() }
            scope.launch {
                // stopSelfResult refuses when CARRY ON has just started the service again, so that start isn't lost.
                do {
                    while (isActive && ModJack.isWorking) { delay(2000); manager.notify(ID, notification()) }
                    val ended = stopSelfResult(lastStart)
                    if (!ended) delay(500)
                } while (isActive && !ended)
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val s = ModJack.state.value
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s?.list ?: "ModJack").setContentText(listOfNotNull(s?.title, ModJack.live.value?.left?.takeIf { it >= 0 }?.let { MjMeter.time(it) + " left" }).joinToString("  ·  "))
            .setProgress(1000, ((s?.progress ?: 0f) * 1000).toInt().coerceAtLeast(0), (s?.progress ?: -1f) < 0f)
            .setOngoing(true).setOnlyAlertOnce(true).setPriority(NotificationCompat.PRIORITY_LOW).setContentIntent(open).build()
    }

    /** Android 15 and later stop this kind of service after six hours. The job can be carried on from its screen. */
    override fun onTimeout(startId: Int, fgsType: Int) { ModJack.pause(); stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        wake?.takeIf { it.isHeld }?.release()
        wifi?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private companion object { const val CHANNEL = "modjack"; const val ID = 7104 }
}
