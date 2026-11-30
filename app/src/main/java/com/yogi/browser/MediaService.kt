package com.yogi.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Keeps audio/video going while Yogi Browser is in the background (with Play/Pause/Stop in the notification). */
class MediaService : Service() {
    companion object {
        const val PLAY = "play"; const val PAUSE = "pause"; const val STOP = "stop"
        private const val CH = "media"
        var running = false
        var listener: ((String) -> Unit)? = null
        private var title = ""
        private var playing = true

        fun start(ctx: Context, t: String) {
            title = t; playing = true
            try {
                val i = Intent(ctx, MediaService::class.java)
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Exception) {}
        }

        fun update(ctx: Context, isPlaying: Boolean, t: String) {
            playing = isPlaying; if (t.isNotEmpty()) title = t
            if (running) try { ctx.startService(Intent(ctx, MediaService::class.java)) } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            running = false
            try { ctx.stopService(Intent(ctx, MediaService::class.java)) } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PLAY, PAUSE -> { listener?.invoke(intent.action!!); playing = intent.action == PLAY }
            STOP -> { listener?.invoke(STOP); running = false; stopForeground(true); stopSelf(); return START_NOT_STICKY }
        }
        running = true
        try { startForeground(7, build()) } catch (_: Exception) { stopSelf() }
        return START_NOT_STICKY
    }

    private fun pi(action: String, code: Int): PendingIntent {
        val f = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getService(this, code, Intent(this, MediaService::class.java).setAction(action), f)
    }

    private fun build(): android.app.Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CH) == null)
            nm.createNotificationChannel(NotificationChannel(CH, "Background play", NotificationManager.IMPORTANCE_LOW))
        val f = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), f)
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title.ifEmpty { "Playing in Yogi Browser" })
            .setContentText(if (playing) "Playing in the background" else "Paused")
            .setContentIntent(open)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play, if (playing) "Pause" else "Play", pi(if (playing) PAUSE else PLAY, 1))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", pi(STOP, 2))
            .build()
    }

    override fun onDestroy() { running = false; super.onDestroy() }
}
