package io.github.claudeime.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.ExifInterface
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File

/**
 * The user's photo or (muted, looping) video behind the keyboard, with a dimming layer for brightness.
 * Like [Overlay] it never decides the IME's height: it fills whatever the keyboard measures.
 */
class KeyboardBackground(ctx: Context) : FrameLayout(ctx) {
    private val image = ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val dim = View(ctx)
    private var texture: TextureView? = null
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var loaded: String? = null
    private var videoW = 0
    private var videoH = 0
    var hasMedia = false
        private set

    init {
        addView(image, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(dim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = View.GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        else setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 0)
    }

    /** [brightness] 0..100 (100 = untouched). Reloads the media only when [file] / [version] change. */
    fun show(type: String, file: File, version: Long, brightness: Int) {
        dim.setBackgroundColor(Color.argb(((100 - brightness.coerceIn(0, 100)) * 2.55f).toInt(), 0, 0, 0))
        visibility = View.VISIBLE
        val key = "$type|${file.path}|$version"
        if (key == loaded) return
        release()
        loaded = key
        if (type == "video") showVideo(file) else showImage(file)
    }

    fun clear() {
        release()
        loaded = null
        visibility = View.GONE
    }

    fun pause() { try { player?.takeIf { it.isPlaying }?.pause() } catch (_: Exception) {} }
    fun resume() { try { player?.takeIf { !it.isPlaying }?.start() } catch (_: Exception) {} }

    private fun showImage(file: File) {
        val target = resources.displayMetrics.widthPixels.coerceAtLeast(480)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target / 2) sample *= 2
        var bmp: Bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        // camera photos store their orientation in EXIF
        val rot = try {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        if (rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
        image.setImageBitmap(bmp)
        image.visibility = View.VISIBLE
        hasMedia = true
    }

    private fun showVideo(file: File) {
        image.setImageDrawable(null)
        image.visibility = View.GONE
        val tv = TextureView(context)
        texture = tv
        addView(tv, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        hasMedia = true
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                try {
                    val s = Surface(st); surface = s
                    player = MediaPlayer().apply {
                        setDataSource(file.path)
                        setSurface(s)
                        isLooping = true
                        setVolume(0f, 0f)
                        setOnVideoSizeChangedListener { _, vw, vh -> videoW = vw; videoH = vh; cropVideo() }
                        setOnPreparedListener { it.start() }
                        setOnErrorListener { _, _, _ -> true }
                        prepareAsync()
                    }
                } catch (_: Exception) {}
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = cropVideo()
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { releasePlayer(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    /** Centre-crop the video into the keyboard area. */
    private fun cropVideo() {
        val tv = texture ?: return
        val w = tv.width.toFloat(); val h = tv.height.toFloat()
        if (w <= 0 || h <= 0 || videoW <= 0 || videoH <= 0) return
        val scale = maxOf(w / videoW, h / videoH)
        val m = Matrix()
        m.setScale(videoW * scale / w, videoH * scale / h, w / 2, h / 2)
        tv.setTransform(m)
    }

    private fun releasePlayer() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        surface?.release(); surface = null
    }

    private fun release() {
        releasePlayer()
        texture?.let { removeView(it) }
        texture = null
        image.setImageDrawable(null)
        hasMedia = false
    }
}
