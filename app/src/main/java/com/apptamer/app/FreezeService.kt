package com.apptamer.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Keeps a screen-off listener alive so Freezer apps are refrozen automatically. */
class FreezeService : Service() {

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Bg.run({ FreezerList.freezeAll(this@FreezeService) }) { r ->
                update(r.fold({ "Auto-freeze on · last run froze $it app(s)" }, { "Auto-freeze on · ${it.message}" }))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Shell.init()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Auto-freeze", NotificationManager.IMPORTANCE_MIN)
        )
        ServiceCompat.startForeground(this, 2, build("Auto-freeze on · refreezes apps when the screen turns off"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun build(text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_notif)
        .setContentTitle("AppTamer")
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private fun update(text: String) =
        runCatching { getSystemService(NotificationManager::class.java).notify(2, build(text)) }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "autofreeze"
        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, FreezeService::class.java))
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, FreezeService::class.java)) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (FreezerList.autoFreeze(context)) runCatching { FreezeService.start(context) }
    }
}
