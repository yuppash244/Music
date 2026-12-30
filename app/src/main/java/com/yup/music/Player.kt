package com.yup.music

import android.content.Context
import android.media.MediaPlayer
import android.media.audiofx.*
import android.net.Uri
import androidx.compose.runtime.*

val EFFECTS = listOf("Electronic tube", "3D rotate", "Tone low", "Surround sound", "Magic sound", "Live treble")

data class Song(val uri: Uri, val title: String, val artist: String)

object Player {
    private var mp: MediaPlayer? = null
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var loud: LoudnessEnhancer? = null
    private var reverb: PresetReverb? = null
    var songs by mutableStateOf(listOf<Song>())
    var index by mutableStateOf(0)
    var playing by mutableStateOf(false)
    var effect by mutableStateOf("Tone low")
    var on by mutableStateOf(true)
    var boost by mutableStateOf(false)
    var volume by mutableStateOf(0.8f)

    val position get() = runCatching { mp?.currentPosition }.getOrNull() ?: 0
    val duration get() = runCatching { mp?.duration }.getOrNull() ?: 0
    fun seek(ms: Int) { mp?.seekTo(ms) }

    fun play(c: Context, i: Int) {
        if (songs.isEmpty()) return
        release()
        index = (i + songs.size) % songs.size
        val p = MediaPlayer()
        runCatching {
            p.setDataSource(c.applicationContext, songs[index].uri)
            p.prepare()
        }.onFailure { p.release(); return }
        mp = p
        val id = p.audioSessionId
        eq = runCatching { Equalizer(0, id) }.getOrNull()
        bass = runCatching { BassBoost(0, id) }.getOrNull()
        virt = runCatching { Virtualizer(0, id) }.getOrNull()
        loud = runCatching { LoudnessEnhancer(id) }.getOrNull()
        reverb = runCatching { PresetReverb(0, 0) }.getOrNull()
        p.setOnCompletionListener { play(c, index + 1) }
        apply()
        p.start()
        playing = true
    }

    fun toggle(c: Context) {
        val p = mp ?: return play(c, index)
        if (p.isPlaying) p.pause() else p.start()
        playing = p.isPlaying
    }

    fun apply() = runCatching {
        val fx = if (on) effect else ""
        eq?.let { e ->
            val top = e.bandLevelRange[1]
            for (b in 0 until e.numberOfBands) {
                val hz = e.getCenterFreq(b.toShort()) / 1000
                val gain = when (fx) {
                    "Electronic tube" -> if (hz < 300) 0.35f else if (hz < 2000) 0.25f else -0.15f
                    "Tone low" -> if (hz < 300) 0.6f else if (hz > 4000) -0.25f else 0f
                    "Live treble" -> if (hz > 3000) 0.65f else if (hz > 1000) 0.3f else 0f
                    else -> 0f
                }
                e.setBandLevel(b.toShort(), (top * gain).toInt().toShort())
            }
            e.enabled = true
        }
        bass?.let { it.setStrength(900); it.enabled = fx == "Tone low" }
        virt?.let { it.setStrength(1000); it.enabled = fx == "Surround sound" }
        loud?.let { it.setTargetGain(1200); it.enabled = boost }
        reverb?.let {
            it.preset = PresetReverb.PRESET_LARGEHALL
            it.enabled = fx == "Magic sound"
            mp?.attachAuxEffect(if (it.enabled) it.id else 0)
            mp?.setAuxEffectSendLevel(if (it.enabled) 1f else 0f)
        }
        pan(0f)
    }

    fun pan(x: Float) { mp?.setVolume(volume * minOf(1f, 1f - x), volume * minOf(1f, 1f + x)) }

    private fun release() {
        listOf(eq, bass, virt, loud, reverb).forEach { it?.release() }
        mp?.release(); mp = null; playing = false
    }
}
