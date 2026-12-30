package com.watchgrid.tv.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class MjpegStreamView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val running = AtomicBoolean(false)
    private var worker: Thread? = null
    @Volatile
    private var latestBitmap: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val srcRect = Rect()
    private val dstRect = Rect()
    var onStatusChange: ((String) -> Unit)? = null

    fun startStream(url: String, reconnectDelaySec: Int = 6) {
        stopStream()
        if (url.isBlank()) {
            onStatusChange?.invoke("OFFLINE")
            return
        }
        running.set(true)
        worker = Thread {
            while (running.get()) {
                var conn: HttpURLConnection? = null
                try {
                    post { onStatusChange?.invoke("CONNECTING") }
                    conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 8000
                        useCaches = false
                    }
                    conn.connect()
                    val input = BufferedInputStream(conn.inputStream, 16384)
                    val baos = ByteArrayOutputStream(65536)
                    var prev = -1
                    var inJpeg = false
                    var reportedLive = false

                    while (running.get()) {
                        val b = input.read()
                        if (b == -1) break
                        if (!inJpeg) {
                            if (prev == 0xFF && b == 0xD8) {
                                inJpeg = true
                                baos.reset()
                                baos.write(0xFF)
                                baos.write(0xD8)
                            }
                        } else {
                            baos.write(b)
                            if (prev == 0xFF && b == 0xD9) {
                                val data = baos.toByteArray()
                                val bmp = BitmapFactory.decodeByteArray(data, 0, data.size)
                                if (bmp != null) {
                                    latestBitmap = bmp
                                    if (!reportedLive) {
                                        reportedLive = true
                                        post { onStatusChange?.invoke("LIVE") }
                                    }
                                    postInvalidate()
                                }
                                inJpeg = false
                            }
                            if (baos.size() > 2_000_000) inJpeg = false
                        }
                        prev = b
                    }
                } catch (_: Exception) {
                    if (running.get()) post { onStatusChange?.invoke("RETRYING") }
                } finally {
                    conn?.disconnect()
                }
                if (running.get()) {
                    try {
                        Thread.sleep((reconnectDelaySec.coerceIn(3, 30)) * 1000L)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }.apply {
            isDaemon = true
            name = "mjpeg-reader"
            start()
        }
    }

    fun stopStream() {
        running.set(false)
        worker?.interrupt()
        worker = null
    }

    fun captureBitmap(): Bitmap? = latestBitmap?.copy(Bitmap.Config.ARGB_8888, false)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.parseColor("#070B14"))
        val bmp = latestBitmap ?: return
        if (bmp.isRecycled) return
        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (vw <= 0 || vh <= 0 || bw <= 0 || bh <= 0) return

        val scale = minOf(vw / bw, vh / bh)
        val dw = (bw * scale).toInt()
        val dh = (bh * scale).toInt()
        val dx = ((vw - dw) / 2f).toInt()
        val dy = ((vh - dh) / 2f).toInt()
        srcRect.set(0, 0, bmp.width, bmp.height)
        dstRect.set(dx, dy, dx + dw, dy + dh)
        canvas.drawBitmap(bmp, srcRect, dstRect, paint)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopStream()
    }
}
