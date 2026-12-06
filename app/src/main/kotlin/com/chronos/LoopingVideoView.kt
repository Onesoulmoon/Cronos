package com.chronos

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView

/** A muted, looping video that fills its bounds (cropping, never stretching). Pausing releases nothing, so resuming is instant. */
class LoopingVideoView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var videoW = 0
    private var videoH = 0

    var path: String? = null
        set(value) { if (field != value) { field = value; rebuild() } }

    var playing: Boolean = false
        set(value) { field = value; apply() }

    init {
        surfaceTextureListener = this
        isOpaque = false
    }

    private fun rebuild() {
        release()
        val p = path ?: return
        val s = surface ?: return
        val mp = MediaPlayer()
        try {
            mp.setSurface(s)
            mp.setDataSource(p)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnVideoSizeChangedListener { _, w, h -> videoW = w; videoH = h; transform() }
            mp.setOnPreparedListener { prepared = true; apply() }
            mp.setOnErrorListener { _, _, _ -> release(); true }
            player = mp
            mp.prepareAsync()
        } catch (e: Exception) {
            mp.release(); player = null
        }
    }

    private fun apply() {
        val mp = player ?: return
        if (!prepared) return
        runCatching { if (playing) { if (!mp.isPlaying) mp.start() } else if (mp.isPlaying) mp.pause() }
    }

    /** The texture is stretched to the view; scaling one axis up restores the video's proportions and crops the overflow. */
    private fun transform() {
        if (videoW == 0 || videoH == 0 || width == 0 || height == 0) return
        val viewAspect = width.toFloat() / height
        val videoAspect = videoW.toFloat() / videoH
        val m = Matrix()
        if (videoAspect > viewAspect) m.setScale(videoAspect / viewAspect, 1f, width / 2f, height / 2f)
        else m.setScale(1f, viewAspect / videoAspect, width / 2f, height / 2f)
        setTransform(m)
    }

    fun release() {
        prepared = false
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); transform() }
    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) { surface = Surface(st); rebuild() }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) { transform() }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { release(); surface?.release(); surface = null; return true }
}
