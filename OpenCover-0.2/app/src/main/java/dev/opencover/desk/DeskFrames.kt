package dev.opencover.desk

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.PixelCopy
import android.view.SurfaceView
import java.io.ByteArrayOutputStream

internal class DeskFrames(width: Int, height: Int, private val monitor: SurfaceView? = null) : AutoCloseable {
    private val thread = HandlerThread("desk-frames").apply { start() }
    private val worker = Handler(thread.looper)
    private val scale = minOf(1f, 1280f / maxOf(width, height))
    private val w = (width * scale).toInt().coerceAtLeast(1)
    private val h = (height * scale).toInt().coerceAtLeast(1)
    private val reader = if (monitor == null) ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3) else null
    val surface get() = reader?.surface
    @Volatile var jpeg: ByteArray? = null; private set
    @Volatile private var closed = false
    private var last = 0L
    private val picture = Bitmap.createBitmap(if (reader != null) width else w, if (reader != null) height else h, Bitmap.Config.ARGB_8888)
    private val pixels = if (reader != null) IntArray(width * height) else IntArray(0)
    private val capture = object : Runnable {
        override fun run() {
            if (closed || monitor == null) return
            runCatching {
                PixelCopy.request(monitor, picture, { result ->
                    if (!closed && result == PixelCopy.SUCCESS) encode(picture)
                    if (!closed) worker.postDelayed(this, 130)
                }, worker)
            }.onFailure { if (!closed) worker.postDelayed(this, 300) }
        }
    }

    init {
        if (reader == null) worker.post(capture)
        else reader.setOnImageAvailableListener({ source ->
            runCatching {
                source.acquireLatestImage()?.use { image ->
                    if (closed || SystemClock.elapsedRealtime() - last < 130) return@use
                    val plane = image.planes.single()
                    val stride = plane.rowStride / plane.pixelStride
                    if (plane.pixelStride != 4 || stride < width || image.width != width || image.height != height) return@use
                    for (y in 0 until height) {
                        val row = plane.buffer.duplicate().order(java.nio.ByteOrder.nativeOrder())
                        row.position(y * plane.rowStride)
                        row.asIntBuffer().get(pixels, y * width, width)
                    }
                    for (i in pixels.indices) {
                        val color = pixels[i]
                        pixels[i] = (color and 0xff00ff00.toInt()) or ((color and 0xff) shl 16) or ((color ushr 16) and 0xff)
                    }
                    picture.setPixels(pixels, 0, width, 0, 0, width, height)
                    encode(picture)
                }
            }
        }, worker)
    }

    private fun encode(bitmap: Bitmap) {
        last = SystemClock.elapsedRealtime()
        val encoded = if (bitmap.width == w && bitmap.height == h) bitmap else Bitmap.createScaledBitmap(bitmap, w, h, true)
        try { jpeg = ByteArrayOutputStream().also { encoded.compress(Bitmap.CompressFormat.JPEG, 72, it) }.toByteArray() }
        finally { if (encoded !== bitmap) encoded.recycle() }
    }

    override fun close() {
        if (closed) return
        closed = true
        worker.post {
            reader?.close()
            thread.quitSafely()
        }
    }
}
