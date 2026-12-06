package com.chronos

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

/** Keeps the process alive and visible while a session is recorded, so sampling continues with a game in front. */
class MonitorService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ChronosRuntime.stopSession()
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Session recording", NotificationManager.IMPORTANCE_LOW))
        val active = ChronosRuntime.active.value
        val stopIntent = PendingIntent.getService(this, 1, Intent(this, MonitorService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val openIntent = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_cronos)
            .setContentTitle(if (active != null) "Recording ${active.game.name}" else "CRONOS is recording a session")
            .setContentText("Reading temperature and battery sensors")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stopIntent).build())
        if (active != null) builder.setUsesChronometer(true).setShowWhen(true).setWhen(active.startMs)
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, notification)
        ChronosRuntime.onServiceStateChanged()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        ChronosRuntime.onServiceStateChanged()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "session"
        const val ACTION_STOP = "com.chronos.STOP_SESSION"
        fun start(ctx: Context) { ctx.startForegroundService(Intent(ctx, MonitorService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, MonitorService::class.java)) }
    }
}
