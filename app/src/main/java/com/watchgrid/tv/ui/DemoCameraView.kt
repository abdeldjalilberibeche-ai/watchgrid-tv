package com.watchgrid.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

/**
 * Generates an animated synthetic CCTV camera preview when a camera is in DEMO mode.
 * Allows testing 1x1, 2x2, 3x3, and 4x4 grids offline before real IP cameras are configured.
 */
class DemoCameraView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var sceneIndex: Int = 0
    var channelNum: Int = 1
    var cameraLabel: String = "CAM"
    private var tick: Long = 0L
    private var isAnimating = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f
    }
    private val shapePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 20f
        isFakeBoldText = true
    }
    private val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 14f
    }
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US)

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isAnimating) return
            tick++
            invalidate()
            postDelayed(this, 100L)
        }
    }

    fun start() {
        if (isAnimating) return
        isAnimating = true
        post(frameRunnable)
    }

    fun stop() {
        isAnimating = false
        removeCallbacks(frameRunnable)
    }

    fun captureBitmap(): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp))
        return bmp
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return

        val topColor: Int
        val botColor: Int
        val accent: Int
        when (sceneIndex % 4) {
            0 -> { topColor = Color.parseColor("#0F1B2E"); botColor = Color.parseColor("#162A3E"); accent = Color.parseColor("#22D3EE") }
            1 -> { topColor = Color.parseColor("#111B24"); botColor = Color.parseColor("#1A2D36"); accent = Color.parseColor("#34D399") }
            2 -> { topColor = Color.parseColor("#0F1E22"); botColor = Color.parseColor("#193033"); accent = Color.parseColor("#38BDF8") }
            else -> { topColor = Color.parseColor("#14192A"); botColor = Color.parseColor("#20263B"); accent = Color.parseColor("#FBBF24") }
        }

        bgPaint.shader = LinearGradient(0f, 0f, 0f, h, topColor, botColor, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Perspective surveillance floor grid
        val horizonY = h * 0.48f
        linePaint.color = Color.argb(42, Color.red(accent), Color.green(accent), Color.blue(accent))
        for (i in 0..8) {
            val t = i / 8f
            val bx = w * t
            val tx = w * 0.5f + (bx - w * 0.5f) * 0.25f
            canvas.drawLine(tx, horizonY, bx, h, linePaint)
        }
        for (j in 0..5) {
            val y = horizonY + (h - horizonY) * (j / 5f) * (j / 5f)
            canvas.drawLine(0f, y, w, y, linePaint)
        }

        // Architectural silhouettes per scene
        shapePaint.color = Color.argb(110, 8, 15, 28)
        when (sceneIndex % 4) {
            0 -> { // Main Entrance Gate
                canvas.drawRect(w * 0.10f, h * 0.22f, w * 0.22f, horizonY + h * 0.08f, shapePaint)
                canvas.drawRect(w * 0.78f, h * 0.22f, w * 0.90f, horizonY + h * 0.08f, shapePaint)
                val barX = w * 0.22f
                canvas.drawRect(barX, h * 0.34f, w * 0.78f, h * 0.365f, shapePaint)
                // Moving light beacon / vehicle
                val vx = w * ((tick * 1.4f + sceneIndex * 30f) % 120f) / 100f - w * 0.1f
                shapePaint.color = Color.argb(190, Color.red(accent), Color.green(accent), Color.blue(accent))
                canvas.drawRoundRect(vx, h * 0.54f, vx + w * 0.12f, h * 0.65f, 8f, 8f, shapePaint)
            }
            1 -> { // Parking Lot
                for (slot in 0..3) {
                    val sx = w * (0.12f + slot * 0.21f)
                    shapePaint.color = Color.argb(120, 12, 22, 36)
                    canvas.drawRoundRect(sx, h * 0.43f, sx + w * 0.14f, h * 0.56f, 6f, 6f, shapePaint)
                }
                val scanX = (sin(tick * 0.07) * 0.4 + 0.5).toFloat() * w
                linePaint.color = Color.argb(90, 52, 211, 153)
                canvas.drawLine(scanX, h * 0.32f, scanX, h * 0.85f, linePaint)
            }
            2 -> { // Garden perimeter
                for (tree in 0..4) {
                    val tx = w * (0.10f + tree * 0.20f)
                    val sway = (sin(tick * 0.05 + tree) * 4f).toFloat()
                    val path = Path().apply {
                        moveTo(tx + sway, h * 0.18f)
                        lineTo(tx - w * 0.07f, horizonY)
                        lineTo(tx + w * 0.07f, horizonY)
                        close()
                    }
                    shapePaint.color = Color.argb(120, 10, 32, 30)
                    canvas.drawPath(path, shapePaint)
                }
            }
            else -> { // Warehouse aisle
                canvas.drawRect(0f, h * 0.18f, w * 0.28f, h * 0.72f, shapePaint)
                canvas.drawRect(w * 0.72f, h * 0.18f, w, h * 0.72f, shapePaint)
                val pulse = ((sin(tick * 0.12) + 1.0) * 60 + 50).toInt()
                shapePaint.color = Color.argb(pulse, 251, 191, 36)
                canvas.drawCircle(w * 0.5f, h * 0.52f, minOf(w, h) * 0.08f, shapePaint)
            }
        }

        // Crosshair reticle in center
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = minOf(w, h) * 0.08f
        linePaint.color = Color.argb(85, 241, 245, 249)
        canvas.drawLine(cx - r, cy, cx - r * 0.3f, cy, linePaint)
        canvas.drawLine(cx + r * 0.3f, cy, cx + r, cy, linePaint)
        canvas.drawLine(cx, cy - r, cx, cy - r * 0.3f, linePaint)
        canvas.drawLine(cx, cy + r * 0.3f, cx, cy + r, linePaint)

        // Subtle scanline
        val sy = ((tick * 6f) % h)
        linePaint.color = Color.argb(26, 255, 255, 255)
        canvas.drawLine(0f, sy, w, sy, linePaint)

        // Top-right timestamp OSD
        val scale = (minOf(w, h) / 360f).coerceIn(0.45f, 1.3f)
        metaPaint.textSize = 16f * scale
        val ts = timeFormat.format(Date())
        val tw = metaPaint.measureText(ts)
        canvas.drawText(ts, w - tw - 12f * scale, 26f * scale, metaPaint)

        // Bottom-right FPS / telemetry OSD
        val fps = 24 + (tick % 3)
        val br = 1020 + (tick * 7 % 180)
        val osd = "CH${channelNum.toString().padStart(2, '0')} • ${fps}fps • ${br}kb/s"
        val ow = metaPaint.measureText(osd)
        canvas.drawText(osd, w - ow - 12f * scale, h - 12f * scale, metaPaint)

        // Flashing REC dot
        if ((tick / 6) % 2 == 0L) {
            shapePaint.color = Color.parseColor("#F87171")
            canvas.drawCircle(16f * scale, 20f * scale, 5f * scale, shapePaint)
        }
        textPaint.textSize = 15f * scale
        canvas.drawText("DEMO", 28f * scale, 25f * scale, textPaint)
    }
}
