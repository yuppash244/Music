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
        Player.restore(this)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, Player.ensure(this)).setSessionActivity(open).setBitmapLoader(CacheBitmapLoader(SmallArt())).build()
    }

    override fun onGetSession(info: MediaSession.ControllerInfo) = session

    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { session?.let { post(it, false) } }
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

    private fun round(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(Bitmap.createScaledBitmap(src, 200, 200, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        Canvas(out).drawRoundRect(0f, 0f, 200f, 200f, 30f, 30f, paint)
        return out
    }

    private fun post(session: MediaSession, foreground: Boolean) {
        handler.removeCallbacks(tick)
        val player = session.player
        val song = Player.songs.getOrNull(Player.index) ?: return
        if (player.mediaItemCount == 0) return
        val playing = player.playWhenReady
        val key = "${song.uri}/${Extras.version}"
        if (key != coverKey) { coverKey = key; cover = loadCover(this, song.uri)?.asAndroidBitmap()?.let(::round) }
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
        val moving = player.isPlaying
        val left = (1000 - player.currentPosition * 1000 / length).toInt().coerceIn(0, 1000)
        big.setViewVisibility(R.id.wave, if (moving) android.view.View.VISIBLE else android.view.View.GONE)
        big.setViewVisibility(R.id.flat, if (moving) android.view.View.GONE else android.view.View.VISIBLE)
        big.setProgressBar(R.id.mask, 1000, left, false)
        big.setChronometer(R.id.time, android.os.SystemClock.elapsedRealtime() - player.currentPosition, null, moving)
        big.setTextViewText(R.id.total, time(length.toInt()))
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
        } else {
            if (!playing) stopForeground(STOP_FOREGROUND_DETACH)
            getSystemService(NotificationManager::class.java).notify(1001, n)
        }
        if (player.isPlaying) handler.postDelayed(tick, 3000)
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

// decodes notification and lock screen art off the main thread, shrunk so a huge photo cannot exhaust memory
private class SmallArt : androidx.media3.common.util.BitmapLoader {
    private val pool = com.google.common.util.concurrent.MoreExecutors.listeningDecorator(java.util.concurrent.Executors.newSingleThreadExecutor())

    override fun supportsMimeType(mimeType: String) = mimeType.startsWith("image/")
    override fun decodeBitmap(data: ByteArray) = load { BitmapFactory.decodeByteArray(data, 0, data.size, it) }
    override fun loadBitmap(uri: android.net.Uri) = load { BitmapFactory.decodeFile(uri.path, it) }

    private fun load(decode: (BitmapFactory.Options) -> Bitmap?) = pool.submit(java.util.concurrent.Callable<Bitmap> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(o)
        o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 400)
        o.inJustDecodeBounds = false
        requireNotNull(decode(o))
    })
}
