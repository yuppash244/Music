@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.yup.music

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.common.audio.*
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.audio.*
import java.nio.ByteBuffer
import kotlin.math.*

val EFFECTS = listOf("Electronic tube", "3D rotate", "Tone low", "Surround sound", "Magic sound", "Live treble")
data class Song(val uri: Uri, val title: String, val artist: String, val album: String = "", val call: Boolean = false)

// The effects are computed here on the samples, so they do not depend on the phone's audio effects
class Dsp : AudioProcessor {
    private var next = AudioProcessor.AudioFormat.NOT_SET
    private var inputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var buffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var output: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var done = false

    @Volatile var fx = "Tone low"
    @Volatile var boost = false
    private val low = FloatArray(2)
    private val echo = Array(2) { FloatArray(16384) }
    private var n = 0
    private var used = ""
    private var phase = 0.0

    override fun configure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(f)
        // surround files with more than two channels play untouched
        if (f.channelCount > 2) { next = AudioProcessor.AudioFormat.NOT_SET; return f }
        next = f
        return f
    }

    override fun isActive() = next != AudioProcessor.AudioFormat.NOT_SET
    override fun queueEndOfStream() { done = true }
    override fun getOutput(): ByteBuffer = output.also { output = AudioProcessor.EMPTY_BUFFER }
    override fun isEnded() = done && output === AudioProcessor.EMPTY_BUFFER
    override fun flush() { output = AudioProcessor.EMPTY_BUFFER; done = false; inputAudioFormat = next }
    override fun reset() { flush(); next = AudioProcessor.AudioFormat.NOT_SET; inputAudioFormat = next; buffer = AudioProcessor.EMPTY_BUFFER }

    private fun replaceOutputBuffer(size: Int): ByteBuffer {
        if (buffer.capacity() < size) buffer = ByteBuffer.allocateDirect(size).order(java.nio.ByteOrder.nativeOrder()) else buffer.clear()
        output = buffer
        return buffer
    }

    override fun queueInput(input: ByteBuffer) {
        val out = replaceOutputBuffer(input.remaining())
        val ch = inputAudioFormat.channelCount
        val rate = inputAudioFormat.sampleRate
        fun coef(hz: Int) = (1 - exp(-2 * PI * hz / rate)).toFloat()
        val mode = fx
        if (mode != used) { used = mode; echo.forEach { it.fill(0f) }; low.fill(0f) }
        val k = coef(if (mode == "Live treble") 3500 else 200)
        val delay = (rate * if (mode == "Magic sound") 0.09 else 0.018).toInt().coerceAtMost(16000)
        val x = FloatArray(2)
        val y = FloatArray(2)
        while (input.remaining() >= 2 * ch) {
            x[0] = input.short / 32768f
            x[1] = if (ch == 2) input.short / 32768f else x[0]
            for (c in 0..1) {
                low[c] += k * (x[c] - low[c])
                val old = echo[c][(n - delay) and 16383]
                val far = echo[c][(n - delay * 17 / 10) and 16383]
                y[c] = when (mode) {
                    "Electronic tube" -> tanh(2.5f * (x[c] + .4f * low[c])) * .75f
                    "Tone low" -> (x[c] + 2f * low[c]) * .55f
                    "Live treble" -> (x[c] + 1.8f * (x[c] - low[c])) * .65f
                    "Magic sound" -> x[c] * .75f + old * .3f + far * .2f
                    else -> x[c]
                }
                echo[c][n and 16383] = if (mode == "Magic sound") x[c] + old * .5f else x[c]
            }
            if (mode == "Surround sound") {
                val mid = (x[0] + x[1]) / 2
                val side = (x[0] - x[1])
                y[0] = (mid + side + .4f * echo[1][(n - delay) and 16383]) * .75f
                y[1] = (mid - side - .4f * echo[0][(n - delay) and 16383]) * .75f
            }
            if (mode == "3D rotate") {
                phase = (phase + 2 * PI * .12 / rate) % (2 * PI)
                val a = (sin(phase) + 1) * PI / 4
                y[0] *= (cos(a) * 1.2).toFloat()
                y[1] *= (sin(a) * 1.2).toFloat()
            }
            for (c in 0 until ch) {
                val v = if (boost) tanh(y[c] * 2f) else y[c]
                out.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
            }
            n++
        }
        out.flip()
    }
}

object Player {
    private var exo: ExoPlayer? = null
    private val dsp = Dsp()
    var songs by mutableStateOf(listOf<Song>())
    var queue by mutableStateOf(listOf<Int>())
    var index by mutableStateOf(0)
    var playing by mutableStateOf(false)
    var effect by mutableStateOf("Tone low")
    var on by mutableStateOf(true)
    var boost by mutableStateOf(false)
    var volume by mutableStateOf(1f)

    var shuffle by mutableStateOf(false)
    var repeatOne by mutableStateOf(false)
    var lastSong: String? = null
    private var resumeAt = 0
    private var store: android.content.SharedPreferences? = null

    private val loaded get() = exo?.takeIf { it.mediaItemCount > 0 }
    val position get() = loaded?.currentPosition?.toInt() ?: resumeAt
    val duration get() = exo?.duration?.coerceAtLeast(0)?.toInt() ?: 0
    fun seek(ms: Int) { exo?.seekTo(ms.toLong()) }

    // settings and the last song survive closing the app
    fun restore(c: Context) {
        if (store != null) return
        val s = c.applicationContext.getSharedPreferences("player", Context.MODE_PRIVATE)
        store = s
        effect = s.getString("effect", effect)!!
        on = s.getBoolean("on", true)
        boost = s.getBoolean("boost", false)
        volume = s.getFloat("volume", 1f)
        shuffle = s.getBoolean("shuffle", false)
        repeatOne = s.getBoolean("one", false)
        lastSong = s.getString("song", null)
        resumeAt = s.getInt("at", 0)
    }

    fun save() {
        val e = store?.edit() ?: return
        e.putString("effect", effect).putBoolean("on", on).putBoolean("boost", boost).putFloat("volume", volume)
            .putBoolean("shuffle", shuffle).putBoolean("one", repeatOne)
        if (loaded != null) songs.getOrNull(index)?.let { e.putString("song", it.uri.toString()).putInt("at", position) }
        e.apply()
    }

    private fun create(c: Context): ExoPlayer {
        val factory = object : DefaultRenderersFactory(c) {
            override fun buildAudioSink(context: Context, float: Boolean, params: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf<AudioProcessor>(dsp)).build()
        }
        val p = ExoPlayer.Builder(c, factory).setHandleAudioBecomingNoisy(true).build()
        p.setAudioAttributes(AudioAttributes.DEFAULT, true)
        p.addListener(object : androidx.media3.common.Player.Listener {
            var failures = 0
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying; if (isPlaying) failures = 0; save() }
            // a broken or deleted file is skipped instead of stopping the music
            override fun onPlayerError(error: PlaybackException) {
                if (failures++ < 3 && p.hasNextMediaItem()) { p.seekToNextMediaItem(); p.prepare(); p.play() }
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) { val found = songs.indexOfFirst { it.uri.toString() == item?.mediaId }; if (found >= 0) index = found; save() }
        })
        p.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
        p.setWakeMode(C.WAKE_MODE_LOCAL)
        return p
    }

    fun music() = songs.indices.filter { !songs[it].call }

    private var link: Any? = null

    fun ensure(c: Context): ExoPlayer = exo ?: create(c.applicationContext).also { exo = it }

    private fun item(c: Context, i: Int): MediaItem {
        val song = songs[i]
        val info = MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setAlbumTitle(song.album)
        val own = Extras.file(c, song.uri, "art")
        if (own.exists()) runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(own.path, o)
            o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 400)
            o.inJustDecodeBounds = false
            val bytes = java.io.ByteArrayOutputStream()
            android.graphics.BitmapFactory.decodeFile(own.path, o).compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, bytes)
            info.setArtworkData(bytes.toByteArray(), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        }
        return MediaItem.Builder().setUri(song.uri).setMediaId(song.uri.toString()).setMediaMetadata(info.build()).build()
    }

    fun play(c: Context, i: Int) {
        if (songs.isEmpty()) return
        val app = c.applicationContext
        val p = ensure(app)
        // connecting a controller starts the service that shows the notification
        if (link == null) link = androidx.media3.session.MediaController.Builder(app,
            androidx.media3.session.SessionToken(app, android.content.ComponentName(app, PlaybackService::class.java))).buildAsync()
        index = i.mod(songs.size)
        val q = queue.ifEmpty { music() }.filter { it in songs.indices }.let { if (index in it) it else songs.indices.filter { n -> songs[n].call == songs[index].call } }
        apply()
        p.setMediaItems(q.map { item(app, it) }, q.indexOf(index), 0L)
        p.prepare()
        p.play()
    }

    fun step(c: Context, d: Int) {
        val p = loaded ?: return play(c, index + d)
        if (d > 0) p.seekToNextMediaItem() else p.seekToPreviousMediaItem()
        p.prepare()
        p.play()
    }

    fun toggle(c: Context) {
        val p = loaded
        if (p == null) {
            val at = if (songs.getOrNull(index)?.uri?.toString() == lastSong) resumeAt else 0
            resumeAt = 0
            play(c, index)
            if (at > 0) seek(at)
        } else if (p.isPlaying) p.pause() else { p.prepare(); p.play() }
    }

    fun apply() {
        dsp.fx = if (on) effect else ""
        dsp.boost = boost
        exo?.volume = volume
        exo?.shuffleModeEnabled = shuffle
        exo?.repeatMode = if (repeatOne) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_ALL
        save()
    }

    fun pan(x: Float) { exo?.volume = volume }
}
