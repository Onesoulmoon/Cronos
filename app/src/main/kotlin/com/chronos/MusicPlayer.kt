package com.chronos

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Background music for the launcher, from files the user imported. It never starts while another app is playing audio,
 * and the runtime stops it when a game starts or the launcher leaves the screen.
 */
class MusicPlayer(ctx: Context) {
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var queue: List<File> = emptyList()
    private var index = 0
    private var volume = 0.4f
    private var key = ""

    val isPlaying: Boolean get() = player != null

    fun play(files: List<File>, volume: Float, shuffle: Boolean) = main.post {
        this.volume = volume
        val newKey = files.joinToString("|") { it.name } + shuffle
        if (player != null && newKey == key) { player?.setVolume(volume, volume); return@post }
        stopNow()
        if (files.isEmpty() || audio.isMusicActive) return@post          // never talk over another app
        key = newKey
        queue = if (shuffle) files.shuffled() else files
        index = 0
        startTrack()
    }

    fun stop() { main.post { stopNow() } }

    private fun stopNow() {
        runCatching { player?.stop() }
        player?.release()
        player = null
        key = ""
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    private fun startTrack() {
        if (queue.isEmpty()) return
        val file = queue[index % queue.size]
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        if (focus == null) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { change -> if (change == AudioManager.AUDIOFOCUS_LOSS) stopNow() }.build()
            if (audio.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            focus = req
        }
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(attrs)
            mp.setDataSource(file.path)
            mp.setVolume(volume, volume)
            mp.setOnCompletionListener { index++; mp.release(); if (player === mp) { player = null; startTrack() } }
            mp.setOnErrorListener { _, _, _ -> if (player === mp) { player = null; index++; mp.release(); if (index < queue.size * 2) startTrack() }; true }
            mp.setOnPreparedListener { it.start() }
            player = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            mp.release(); player = null
        }
    }
}
