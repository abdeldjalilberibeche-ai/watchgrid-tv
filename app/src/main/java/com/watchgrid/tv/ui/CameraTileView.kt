package com.watchgrid.tv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.MediaSource
import com.watchgrid.tv.R
import com.watchgrid.tv.model.AlarmSeverity
import com.watchgrid.tv.model.AppSettings
import com.watchgrid.tv.model.CameraItem
import com.watchgrid.tv.model.CameraProtocol
import com.watchgrid.tv.model.StreamQuality
import com.watchgrid.tv.network.MjpegStreamView
import com.watchgrid.tv.util.Strings

@OptIn(UnstableApi::class)
class CameraTileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var camera: CameraItem? = null
        private set

    private var currentQuality: StreamQuality = StreamQuality.SUB
    private var currentSettings: AppSettings = AppSettings()
    private var player: ExoPlayer? = null
    private var textureView: TextureView? = null
    private var mjpegView: MjpegStreamView? = null
    private var demoView: DemoCameraView? = null
    private var isReleased = false

    private val handler = Handler(Looper.getMainLooper())
    private var reconnectRunnable: Runnable? = null

    private val borderOverlay: View
    private val titleText: TextView
    private val statusText: TextView
    private val statusDot: View
    private val centerHint: TextView

    var onAlarmEvent: ((cameraName: String, message: String, severity: AlarmSeverity) -> Unit)? = null

    init {
        setBackgroundColor(Color.parseColor("#070B14"))
        isFocusable = true
        isFocusableInTouchMode = false
        clipToPadding = false

        // Bottom info bar
        val bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B30B1120"))
            val padH = dp(8)
            val padV = dp(4)
            setPadding(padH, padV, padH, padV)
        }

        statusDot = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.text_muted))
            }
        }
        bottomBar.addView(statusDot, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
            marginEnd = dp(6)
        })

        titleText = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        bottomBar.addView(titleText, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        statusText = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        bottomBar.addView(statusText, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(6)
        })

        addView(bottomBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        centerHint = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        addView(centerHint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))

        borderOverlay = View(context).apply {
            background = ContextCompat.getDrawable(context, R.drawable.bg_tile_border)
            isDuplicateParentStateEnabled = true
        }
        addView(borderOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        setOnFocusChangeListener { _, hasFocus ->
            borderOverlay.isSelected = hasFocus
            animate().scaleX(if (hasFocus) 1.01f else 1f)
                .scaleY(if (hasFocus) 1.01f else 1f)
                .setDuration(110)
                .start()
        }
    }

    fun bind(
        cam: CameraItem,
        quality: StreamQuality,
        settings: AppSettings,
        compact: Boolean = false
    ) {
        camera = cam
        currentQuality = quality
        currentSettings = settings
        isReleased = false
        titleText.text = cam.name
        titleText.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 10f else 12f)
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 9f else 10f)
        startPlayback(cam, quality, settings)
    }

    fun setMuted(muted: Boolean) {
        player?.volume = if (muted) 0f else 1f
    }

    fun retry() {
        val cam = camera ?: return
        startPlayback(cam, currentQuality, currentSettings)
    }

    fun switchUrlOverride(url: String) {
        val cam = camera ?: return
        stopPlayback()
        playWithExoPlayer(cam.copy(protocol = CameraProtocol.RTSP), url, currentSettings)
    }

    fun captureBitmap(): Bitmap? {
        demoView?.let { return it.captureBitmap() }
        mjpegView?.let { return it.captureBitmap() }
        textureView?.let { tv ->
            return try {
                tv.bitmap
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun startPlayback(cam: CameraItem, quality: StreamQuality, settings: AppSettings) {
        stopPlayback()
        val url = cam.buildStreamUrl(quality)

        when (cam.protocol) {
            CameraProtocol.DEMO -> {
                centerHint.visibility = View.GONE
                val dv = DemoCameraView(context).apply {
                    sceneIndex = cam.demoScene
                    channelNum = cam.channel
                    cameraLabel = cam.name
                }
                demoView = dv
                addView(dv, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                dv.start()
                setStatus("DEMO", R.color.accent)
            }
            CameraProtocol.MJPEG -> {
                if (url.isBlank()) {
                    showOfflineMessage(Strings.offlineBadge)
                    return
                }
                centerHint.visibility = View.GONE
                val mv = MjpegStreamView(context)
                mv.onStatusChange = { st ->
                    when (st) {
                        "LIVE" -> setStatus(Strings.liveBadge, R.color.success)
                        "CONNECTING" -> setStatus(Strings.connectingBadge, R.color.warning)
                        "RETRYING" -> {
                            setStatus(Strings.retryingBadge, R.color.warning)
                            onAlarmEvent?.invoke(cam.name, "MJPEG stream interrupted, retrying", AlarmSeverity.WARNING)
                        }
                        else -> setStatus(Strings.offlineBadge, R.color.danger)
                    }
                }
                mjpegView = mv
                addView(mv, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                mv.startStream(url, settings.reconnectSeconds)
            }
            CameraProtocol.RTSP, CameraProtocol.HLS, CameraProtocol.HTTP -> {
                if (url.isBlank()) {
                    showOfflineMessage(Strings.offlineBadge)
                    return
                }
                playWithExoPlayer(cam, url, settings)
            }
        }
    }

    private fun playWithExoPlayer(cam: CameraItem, url: String, settings: AppSettings) {
        setStatus(Strings.connectingBadge, R.color.warning)
        centerHint.text = "${cam.name}\n${Strings.connectingBadge}"
        centerHint.visibility = View.VISIBLE

        val tv = TextureView(context)
        textureView = tv
        addView(tv, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(
                if (settings.hardwareDecode) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            )
            setEnableDecoderFallback(true)
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 6000, 500, 1000)
            .build()

        val exo = ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .build()
        player = exo
        exo.volume = if (settings.muted) 0f else 1f
        exo.setVideoTextureView(tv)

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isReleased) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> setStatus(Strings.connectingBadge, R.color.warning)
                    Player.STATE_READY -> {
                        centerHint.visibility = View.GONE
                        setStatus(Strings.liveBadge, R.color.success)
                    }
                    Player.STATE_ENDED -> {
                        scheduleReconnect(cam, settings)
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isReleased) return
                setStatus(Strings.retryingBadge, R.color.danger)
                centerHint.text = "${cam.name}\n${Strings.retryingBadge}"
                centerHint.visibility = View.VISIBLE
                onAlarmEvent?.invoke(
                    cam.name,
                    "Connection lost (${error.errorCodeName}) — auto-reconnecting",
                    AlarmSeverity.ALERT
                )
                scheduleReconnect(cam, settings)
            }
        })

        try {
            val mediaSource = buildMediaSource(cam.protocol, url, settings.rtspUseTcp)
            if (mediaSource != null) {
                exo.setMediaSource(mediaSource)
            } else {
                exo.setMediaItem(MediaItem.fromUri(url))
            }
            exo.prepare()
            exo.playWhenReady = true
        } catch (e: Exception) {
            setStatus(Strings.offlineBadge, R.color.danger)
            onAlarmEvent?.invoke(cam.name, "Invalid stream URL: ${e.message}", AlarmSeverity.WARNING)
            scheduleReconnect(cam, settings)
        }
    }

    private fun buildMediaSource(protocol: CameraProtocol, url: String, useTcp: Boolean): MediaSource? {
        val item = MediaItem.fromUri(url)
        return when {
            protocol == CameraProtocol.RTSP || url.startsWith("rtsp://", true) -> {
                RtspMediaSource.Factory()
                    .setForceUseRtpTcp(useTcp)
                    .setTimeoutMs(8000L)
                    .createMediaSource(item)
            }
            protocol == CameraProtocol.HLS || url.contains(".m3u8", true) -> {
                val httpFactory = DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(6000)
                    .setReadTimeoutMs(8000)
                HlsMediaSource.Factory(httpFactory).createMediaSource(item)
            }
            else -> null
        }
    }

    private fun scheduleReconnect(cam: CameraItem, settings: AppSettings) {
        cancelReconnect()
        if (isReleased) return
        val r = Runnable {
            if (!isReleased && camera?.id == cam.id) {
                startPlayback(cam, currentQuality, settings)
            }
        }
        reconnectRunnable = r
        handler.postDelayed(r, settings.reconnectSeconds.coerceIn(3, 60) * 1000L)
    }

    private fun cancelReconnect() {
        reconnectRunnable?.let { handler.removeCallbacks(it) }
        reconnectRunnable = null
    }

    private fun showOfflineMessage(msg: String) {
        setStatus(msg, R.color.danger)
        centerHint.text = msg
        centerHint.visibility = View.VISIBLE
    }

    private fun setStatus(text: String, colorRes: Int) {
        statusText.text = text
        val c = ContextCompat.getColor(context, colorRes)
        statusText.setTextColor(c)
        (statusDot.background as? GradientDrawable)?.setColor(c)
    }

    fun stopPlayback() {
        cancelReconnect()
        demoView?.let {
            it.stop()
            removeView(it)
        }
        demoView = null
        mjpegView?.let {
            it.stopStream()
            removeView(it)
        }
        mjpegView = null
        player?.let {
            try {
                it.stop()
                it.release()
            } catch (_: Exception) {}
        }
        player = null
        textureView?.let { removeView(it) }
        textureView = null
    }

    fun release() {
        isReleased = true
        stopPlayback()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()
}
