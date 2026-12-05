package com.example.floatai

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager

/** Menangkap layar lewat MediaProjection. Frame terbaru ditahan sehingga screenshot instan & selalu segar. */
class ScreenGrabber(private val ctx: Context) {
    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var latest: Image? = null
    private val h = Handler(Looper.getMainLooper())
    var onStopped: (() -> Unit)? = null
    val active: Boolean get() = proj != null

    fun start(resultCode: Int, data: Intent) {
        stop()
        val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = mpm.getMediaProjection(resultCode, data)
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { h.post { val was = proj != null; stop(); if (was) onStopped?.invoke() } }
        }, h)
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val sz = Point()
        if (Build.VERSION.SDK_INT >= 30) { val b = wm.currentWindowMetrics.bounds; sz.set(b.width(), b.height()) }
        else @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(sz)
        val sc = minOf(1f, 1280f / maxOf(sz.x, sz.y))
        val w = (sz.x * sc).toInt().let { it - it % 2 }; val hh = (sz.y * sc).toInt().let { it - it % 2 }
        val r = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ rd ->
            try {
                val img = rd.acquireLatestImage()
                if (img != null) { latest?.close(); latest = img }
            } catch (_: Exception) {}
        }, h)
        reader = r
        vd = p.createVirtualDisplay("floatai", w, hh, ctx.resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, h)
        proj = p
    }

    /** Bitmap layar saat ini, atau null bila belum ada frame. */
    fun grab(): Bitmap? {
        val img = latest ?: return null
        val pl = img.planes[0]; val buf = pl.buffer; buf.rewind()
        val full = Bitmap.createBitmap(pl.rowStride / pl.pixelStride, img.height, Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(buf)
        return if (full.width == img.width) full else Bitmap.createBitmap(full, 0, 0, img.width, img.height).also { full.recycle() }
    }

    fun stop() {
        val p = proj; proj = null
        try { vd?.release() } catch (_: Exception) {}; vd = null
        try { latest?.close() } catch (_: Exception) {}; latest = null
        try { reader?.close() } catch (_: Exception) {}; reader = null
        try { p?.stop() } catch (_: Exception) {}
    }
}
