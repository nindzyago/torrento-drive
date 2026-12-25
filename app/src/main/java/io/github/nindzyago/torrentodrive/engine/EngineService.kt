package io.github.nindzyago.torrentodrive.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import io.github.nindzyago.torrentodrive.R

/**
 * Keeps this process, and the torrent engine in it, alive while another app plays the film: without it Android may
 * close us in the background on a box short of memory. Ends by itself when nobody has been reading for a while.
 */
class EngineService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var idle = 0
    private val check = object : Runnable {
        override fun run() {
            idle = if (TorrentEngine.busy()) 0 else idle + 1
            if (idle >= IDLE_CHECKS) stopSelf() else handler.postDelayed(this, CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.engine_streaming), NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.engine_streaming))
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(1, notification)
        handler.postDelayed(check, CHECK_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        idle = 0
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(check)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "engine"
        private const val CHECK_MS = 30_000L
        private const val IDLE_CHECKS = 10

        fun start(context: Context) { context.startForegroundService(Intent(context, EngineService::class.java)) }
        fun stop(context: Context) { context.stopService(Intent(context, EngineService::class.java)) }
    }
}
