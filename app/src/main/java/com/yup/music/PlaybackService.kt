@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.yup.music

import android.app.*
import android.graphics.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidBitmap
import kotlin.math.*

import android.content.Intent
import androidx.media3.session.*

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, Player.ensure(this)).setSessionActivity(open).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session

    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { session?.let { post(it, false) } }
    private var phase = 0f
    private var coverKey = ""
    private var cover: Bitmap? = null

    // Android 13+ already draws a good system player, so the custom one is for older phones
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) super.onUpdateNotification(session, startInForegroundRequired)
        else post(session, startInForegroundRequired)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "prev" -> Player.step(this, -1)
            "next" -> Player.step(this, 1)
            "toggle" -> Player.toggle(this)
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun action(name: String, code: Int) =
        PendingIntent.getService(this, code, Intent(this, PlaybackService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE)

    private fun wave(done: Float, playing: Boolean): Bitmap {
        val b = Bitmap.createBitmap(600, 44, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f; strokeCap = Paint.Cap.ROUND }
        val end = 10f + 580f * done.coerceIn(0f, 1f)
        fun y(x: Float) = 22f + (if (playing) 9f else 0f) * sin(x / 11f - phase)
        paint.color = 0x55FFFFFF
        c.drawLine(end, 22f, 590f, 22f, paint)
        paint.color = Color.WHITE
        val path = Path().apply { moveTo(10f, y(10f)); var x = 13f; while (x < end) { lineTo(x, y(x)); x += 3f } }
        c.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(end, y(end), 10f, paint)
        return b
    }

    private fun post(session: MediaSession, foreground: Boolean) {
        handler.removeCallbacks(tick)
        val player = session.player
        val song = Player.songs.getOrNull(Player.index) ?: return
        if (player.mediaItemCount == 0) return
        val playing = player.playWhenReady
        val key = "${song.uri}/${Extras.version}"
        if (key != coverKey) { coverKey = key; cover = loadCover(this, song.uri)?.asAndroidBitmap() }
        val small = RemoteViews(packageName, R.layout.noti_small)
        val big = RemoteViews(packageName, R.layout.noti_big)
        for (v in listOf(small, big)) {
            v.setTextViewText(R.id.title, song.title)
            v.setTextViewText(R.id.artist, song.artist)
            cover?.let { v.setImageViewBitmap(R.id.cover, it) } ?: v.setImageViewResource(R.id.cover, R.mipmap.ic_launcher)
            v.setImageViewResource(R.id.play, if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            v.setOnClickPendingIntent(R.id.prev, action("prev", 1))
            v.setOnClickPendingIntent(R.id.play, action("toggle", 2))
            v.setOnClickPendingIntent(R.id.next, action("next", 3))
        }
        val length = player.duration.coerceAtLeast(1)
        phase += 1.4f
        big.setImageViewBitmap(R.id.wave, wave(player.currentPosition.toFloat() / length, playing))
        big.setTextViewText(R.id.time, "${time(player.currentPosition.toInt())} / ${time(length.toInt())}")
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("playback", "Playback", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "playback")
        } else Notification.Builder(this)
        val n = builder.setSmallIcon(R.drawable.ic_play)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setCustomContentView(small).setCustomBigContentView(big)
            .setOnlyAlertOnce(true).setOngoing(playing).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC).build()
        if (foreground) runCatching {
            val me = Intent(this, PlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(me) else startService(me)
            startForeground(1001, n)
        } else getSystemService(NotificationManager::class.java).notify(1001, n)
        if (player.isPlaying) handler.postDelayed(tick, 700)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (session?.player?.playWhenReady != true) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        session?.release()
        session = null
        super.onDestroy()
    }
}
