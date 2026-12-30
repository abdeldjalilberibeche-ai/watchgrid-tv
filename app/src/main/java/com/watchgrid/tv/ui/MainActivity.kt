package com.watchgrid.tv.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.watchgrid.tv.R
import com.watchgrid.tv.WatchGridApp
import com.watchgrid.tv.data.AppRepository
import com.watchgrid.tv.model.AlarmSeverity
import com.watchgrid.tv.model.AppSettings
import com.watchgrid.tv.model.CameraItem
import com.watchgrid.tv.model.CameraProtocol
import com.watchgrid.tv.model.RtspTemplate
import com.watchgrid.tv.model.StreamQuality
import com.watchgrid.tv.network.LocalWebHelper
import com.watchgrid.tv.network.OnvifHelper
import com.watchgrid.tv.util.Strings
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {

    private enum class Tab { LIVE, DEVICES, PTZ, PLAYBACK, ALARMS, SETTINGS }

    private lateinit var repo: AppRepository
    private lateinit var settings: AppSettings
    private lateinit var rootContainer: LinearLayout
    private lateinit var sidebar: LinearLayout
    private lateinit var contentHost: FrameLayout
    private val navButtons = mutableMapOf<Tab, Button>()

    private var currentTab = Tab.LIVE
    private var gridSize = 4
    private var currentPage = 0
    private var currentQuality = StreamQuality.SUB
    private var isMuted = true
    private var isTourActive = false
    private var fullscreenIndex: Int? = null
    private var ptzSelectedIndex = 0
    private var ptzSpeed = 0.5f

    private val activeTiles = mutableListOf<CameraTileView>()
    private var ptzTile: CameraTileView? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private var webHelper: LocalWebHelper? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var pinUnlocked = false

    private val tourRunnable = object : Runnable {
        override fun run() {
            if (!isTourActive || currentTab != Tab.LIVE) return
            val cams = repo.loadCameras()
            if (cams.isNotEmpty()) {
                val fs = fullscreenIndex
                if (fs != null) {
                    fullscreenIndex = (fs + 1) % cams.size
                    renderLiveFullscreen(cams, fullscreenIndex!!)
                } else {
                    val pages = ceil(cams.size.toDouble() / gridSize).toInt().coerceAtLeast(1)
                    if (pages > 1) {
                        currentPage = (currentPage + 1) % pages
                        renderLiveGrid()
                    }
                }
            }
            uiHandler.postDelayed(this, settings.tourSeconds.coerceIn(5, 120) * 1000L)
        }
    }

    private val repoListener: () -> Unit = {
        runOnUiThread {
            if (currentTab == Tab.DEVICES) {
                renderDevicesScreen()
            } else if (currentTab == Tab.LIVE && fullscreenIndex == null) {
                renderLiveGrid()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        repo = (application as WatchGridApp).repository
        settings = repo.loadSettings()
        Strings.setLanguage(settings.language)
        gridSize = settings.defaultGrid
        currentQuality = settings.defaultQuality
        isMuted = settings.muted
        pinUnlocked = settings.pinCode.isBlank()

        webHelper = LocalWebHelper(repo, 8080) {
            runOnUiThread {
                toast(Strings.t("تمت إضافة كاميرا جديدة من الهاتف!", "New camera added from phone!"))
                repo.logAlarm("WebSetup", "Camera added via local phone helper", AlarmSeverity.INFO)
                if (currentTab == Tab.DEVICES) renderDevicesScreen()
            }
        }

        repo.addChangeListener(repoListener)
        buildShell()
    }

    override fun onDestroy() {
        repo.removeChangeListener(repoListener)
        stopTour()
        releaseActiveTiles()
        webHelper?.stop()
        releaseMulticastLock()
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun buildShell() {
        Strings.setLanguage(settings.language)
        window.decorView.layoutDirection = if (Strings.isArabic()) {
            View.LAYOUT_DIRECTION_RTL
        } else {
            View.LAYOUT_DIRECTION_LTR
        }

        if (!pinUnlocked && settings.pinCode.isNotBlank()) {
            setContentView(buildPinLockScreen())
            return
        }

        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(color(R.color.bg))
        }

        sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.surface))
            setPadding(dp(12), dp(18), dp(12), dp(16))
        }

        // Brand Header
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), dp(16))
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_watchgrid_logo)
        }
        brandRow.addView(logo, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
            marginEnd = dp(10)
        })
        val brandTextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandTextCol.addView(TextView(this).apply {
            text = Strings.appTitle
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
        })
        brandTextCol.addView(TextView(this).apply {
            text = Strings.appSubtitle
            setTextColor(color(R.color.accent))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        })
        brandRow.addView(brandTextCol)
        sidebar.addView(brandRow)

        // Divider
        sidebar.addView(View(this).apply {
            setBackgroundColor(color(R.color.border))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            bottomMargin = dp(14)
        })

        // Nav items
        navButtons.clear()
        val tabs = listOf(
            Tab.LIVE to "📺  ${Strings.navLive}",
            Tab.DEVICES to "📷  ${Strings.navDevices}",
            Tab.PTZ to "🎯  ${Strings.navPtz}",
            Tab.PLAYBACK to "🗂  ${Strings.navPlayback}",
            Tab.ALARMS to "🔔  ${Strings.navAlarms}",
            Tab.SETTINGS to "⚙  ${Strings.navSettings}"
        )
        tabs.forEach { (tab, label) ->
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                isFocusable = true
                setOnClickListener { switchTab(tab) }
            }
            navButtons[tab] = btn
            sidebar.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        // Spacer + Status footer
        sidebar.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val footerText = TextView(this).apply {
            val camCount = repo.loadCameras().size
            text = "${Strings.t("الأجهزة", "Devices")}: $camCount\nRTSP: ${if (settings.rtspUseTcp) "TCP" else "UDP"}"
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(8), dp(8), 0)
        }
        sidebar.addView(footerText)

        contentHost = FrameLayout(this).apply {
            setBackgroundColor(color(R.color.bg))
        }

        rootContainer.addView(sidebar, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.MATCH_PARENT))
        rootContainer.addView(contentHost, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        setContentView(rootContainer)
        switchTab(currentTab)
    }

    private fun buildPinLockScreen(): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(color(R.color.bg))
            setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
            setPadding(dp(32), dp(28), dp(32), dp(28))
        }
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_watchgrid_logo)
        }, LinearLayout.LayoutParams(dp(64), dp(64)).apply { bottomMargin = dp(12) })
        card.addView(TextView(this).apply {
            text = Strings.enterPin
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        val pinInput = makeInput(Strings.t("****", "****"), "").apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        }
        card.addView(pinInput, LinearLayout.LayoutParams(dp(220), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(16)
            bottomMargin = dp(16)
        })
        val unlockBtn = makeAccentButton(Strings.unlock) {
            if (pinInput.text.toString() == settings.pinCode) {
                pinUnlocked = true
                buildShell()
            } else {
                toast(Strings.wrongPin)
                pinInput.setText("")
            }
        }
        card.addView(unlockBtn, LinearLayout.LayoutParams(dp(220), dp(48)))
        wrap.addView(card)
        return wrap
    }

    private fun switchTab(tab: Tab) {
        currentTab = tab
        if (tab != Tab.LIVE) {
            fullscreenIndex = null
            stopTour()
        }
        navButtons.forEach { (t, btn) ->
            btn.isSelected = (t == tab)
            btn.setTextColor(color(if (t == tab) R.color.focus else R.color.text_primary))
        }
        releaseActiveTiles()
        when (tab) {
            Tab.LIVE -> renderLiveGrid()
            Tab.DEVICES -> renderDevicesScreen()
            Tab.PTZ -> renderPtzScreen()
            Tab.PLAYBACK -> renderPlaybackScreen()
            Tab.ALARMS -> renderAlarmsScreen()
            Tab.SETTINGS -> renderSettingsScreen()
        }
    }

    private fun releaseActiveTiles() {
        activeTiles.forEach { it.release() }
        activeTiles.clear()
        ptzTile?.release()
        ptzTile = null
    }

    // ==================== LIVE VIEW ====================

    private fun renderLiveGrid() {
        releaseActiveTiles()
        val cams = repo.loadCameras()
        val fs = fullscreenIndex
        if (fs != null && fs in cams.indices) {
            renderLiveFullscreen(cams, fs)
            return
        }
        fullscreenIndex = null

        val screen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        // Top toolbar
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }

        val gridOptions = listOf(1 to Strings.grid1, 4 to Strings.grid4, 9 to Strings.grid9, 16 to Strings.grid16)
        gridOptions.forEach { (size, label) ->
            val btn = if (gridSize == size) makeAccentButton(label) {
                gridSize = size; currentPage = 0; renderLiveGrid()
            } else makeButton(label) {
                gridSize = size; currentPage = 0; renderLiveGrid()
            }
            toolbar.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply {
                marginEnd = dp(6)
            })
        }

        val pages = ceil(cams.size.toDouble() / gridSize).toInt().coerceAtLeast(1)
        if (currentPage >= pages) currentPage = pages - 1

        if (pages > 1) {
            toolbar.addView(makeButton("◀ ${currentPage + 1}/$pages") {
                currentPage = (currentPage - 1 + pages) % pages
                renderLiveGrid()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })
            toolbar.addView(makeButton("${Strings.nextPage} ▶") {
                currentPage = (currentPage + 1) % pages
                renderLiveGrid()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })
        }

        toolbar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val qualityLabel = if (currentQuality == StreamQuality.MAIN) Strings.qualityMain else Strings.qualitySub
        toolbar.addView(makeButton(qualityLabel) {
            currentQuality = if (currentQuality == StreamQuality.MAIN) StreamQuality.SUB else StreamQuality.MAIN
            renderLiveGrid()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

        val muteLabel = if (isMuted) "🔇 ${Strings.muted}" else "🔊 ${Strings.audioOn}"
        toolbar.addView(makeButton(muteLabel) {
            isMuted = !isMuted
            activeTiles.forEach { it.setMuted(isMuted) }
            settings = settings.copy(muted = isMuted)
            repo.saveSettings(settings)
            renderLiveGrid()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

        val tourBtn = if (isTourActive) makeAccentButton(Strings.tourOn) { toggleTour() }
        else makeButton(Strings.tourOff) { toggleTour() }
        toolbar.addView(tourBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

        toolbar.addView(makeButton("↻ ${Strings.retryAll}") {
            activeTiles.forEach { it.retry() }
            toast(Strings.t("جاري إعادة الاتصال بكل الكاميرات...", "Reconnecting all cameras..."))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))

        screen.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        if (cams.isEmpty()) {
            screen.addView(buildEmptyState(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            replaceContent(screen)
            return
        }

        val cols = sqrt(gridSize.toDouble()).toInt()
        val rows = cols
        val startIdx = currentPage * gridSize
        val gridContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        for (r in 0 until rows) {
            val rowLayout = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until cols) {
                val absoluteIdx = startIdx + r * cols + c
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(3), dp(3), dp(3), dp(3))
                }
                if (absoluteIdx < cams.size) {
                    val cam = cams[absoluteIdx]
                    val tile = CameraTileView(this).apply {
                        onAlarmEvent = { name, msg, sev ->
                            repo.logAlarm(name, msg, sev)
                        }
                        setOnClickListener {
                            fullscreenIndex = absoluteIdx
                            renderLiveFullscreen(repo.loadCameras(), absoluteIdx)
                        }
                    }
                    tile.bind(cam, currentQuality, settings.copy(muted = isMuted), compact = gridSize >= 9)
                    activeTiles.add(tile)
                    rowLayout.addView(tile, lp)
                } else {
                    val placeholder = FrameLayout(this).apply {
                        setBackgroundColor(Color.parseColor("#0D1526"))
                        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tile_border)
                    }
                    placeholder.addView(TextView(this).apply {
                        text = "CH ${(absoluteIdx + 1).toString().padStart(2, '0')}"
                        setTextColor(color(R.color.border))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        gravity = Gravity.CENTER
                    }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                    rowLayout.addView(placeholder, lp)
                }
            }
            gridContainer.addView(rowLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        screen.addView(gridContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        replaceContent(screen)
        activeTiles.firstOrNull()?.requestFocus()
    }

    private fun renderLiveFullscreen(cams: List<CameraItem>, index: Int) {
        releaseActiveTiles()
        if (cams.isEmpty()) {
            fullscreenIndex = null
            renderLiveGrid()
            return
        }
        val safeIdx = index.coerceIn(0, cams.lastIndex)
        fullscreenIndex = safeIdx
        val cam = cams[safeIdx]

        val wrap = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val tile = CameraTileView(this).apply {
            onAlarmEvent = { name, msg, sev -> repo.logAlarm(name, msg, sev) }
            setOnClickListener { captureTileSnapshot(this) }
        }
        tile.bind(cam, StreamQuality.MAIN, settings.copy(muted = isMuted), compact = false)
        activeTiles.add(tile)
        wrap.addView(tile, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Top overlay controls
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#B30B1120"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        topBar.addView(makeButton("← ${Strings.backToGrid}") {
            fullscreenIndex = null
            renderLiveGrid()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(8) })
        topBar.addView(makeButton("◀") {
            renderLiveFullscreen(cams, (safeIdx - 1 + cams.size) % cams.size)
        }, LinearLayout.LayoutParams(dp(48), dp(40)).apply { marginEnd = dp(6) })
        topBar.addView(makeButton("▶") {
            renderLiveFullscreen(cams, (safeIdx + 1) % cams.size)
        }, LinearLayout.LayoutParams(dp(48), dp(40)).apply { marginEnd = dp(10) })

        topBar.addView(TextView(this).apply {
            text = "${safeIdx + 1}/${cams.size}  •  ${cam.name}"
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        topBar.addView(makeAccentButton("📸 ${Strings.snapshot}") {
            captureTileSnapshot(tile)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

        topBar.addView(makeButton(if (isMuted) "🔇" else "🔊") {
            isMuted = !isMuted
            tile.setMuted(isMuted)
            renderLiveFullscreen(cams, safeIdx)
        }, LinearLayout.LayoutParams(dp(50), dp(40)))

        wrap.addView(topBar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val hint = TextView(this).apply {
            text = Strings.fullscreenHint
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundColor(Color.parseColor("#990B1120"))
            setPadding(dp(12), dp(6), dp(12), dp(6))
        }
        wrap.addView(hint, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(42)
        })

        replaceContent(wrap)
        tile.requestFocus()
    }

    private fun captureTileSnapshot(tile: CameraTileView) {
        val camName = tile.camera?.name ?: "camera"
        val bmp = tile.captureBitmap()
        if (bmp == null) {
            toast(Strings.snapshotFailed)
            return
        }
        val file = repo.saveSnapshot(camName, bmp)
        if (file != null) {
            repo.logAlarm(camName, "Snapshot captured: ${file.name}", AlarmSeverity.INFO)
            toast("${Strings.snapshotSaved}: ${file.name}")
        } else {
            toast(Strings.snapshotFailed)
        }
    }

    private fun toggleTour() {
        isTourActive = !isTourActive
        if (isTourActive) {
            uiHandler.postDelayed(tourRunnable, settings.tourSeconds * 1000L)
        } else {
            stopTour()
        }
        renderLiveGrid()
    }

    private fun stopTour() {
        isTourActive = false
        uiHandler.removeCallbacks(tourRunnable)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (currentTab == Tab.LIVE && fullscreenIndex != null) {
            val cams = repo.loadCameras()
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    renderLiveFullscreen(cams, (fullscreenIndex!! + 1) % cams.size.coerceAtLeast(1))
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    renderLiveFullscreen(cams, (fullscreenIndex!! - 1 + cams.size) % cams.size.coerceAtLeast(1))
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    fullscreenIndex = null
                    renderLiveGrid()
                    return true
                }
            }
        }
        if (keyCode == KeyEvent.KEYCODE_BACK && currentTab != Tab.LIVE) {
            switchTab(Tab.LIVE)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun buildEmptyState(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
            setPadding(dp(28), dp(28), dp(28), dp(28))
        }
        box.addView(TextView(this).apply {
            text = Strings.noCamerasTitle
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = Strings.noCamerasDesc
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(18))
        })
        box.addView(makeAccentButton(Strings.addCamera) { switchTab(Tab.DEVICES) },
            LinearLayout.LayoutParams(dp(240), dp(48)))
        return box
    }

    // ==================== DEVICES SCREEN ====================

    private fun renderDevicesScreen() {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }

        col.addView(makeHeader(Strings.navDevices, Strings.t("إدارة كاميرات IP و NVR/DVR والبحث في الشبكة المحلية", "Manage IP cameras, NVR/DVR channels, and LAN discovery")))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(14))
        }
        actions.addView(makeAccentButton(Strings.addCamera) { showCameraEditorDialog(null) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(8) })
        actions.addView(makeButton(Strings.addNvr) { showQuickNvrDialog() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(8) })
        actions.addView(makeButton("🔍 ${Strings.scanLan}") { runLanDiscovery() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(8) })

        val helper = webHelper
        val serverRunning = helper?.isRunning == true
        actions.addView(makeButton(if (serverRunning) "⏹ ${Strings.phoneHelperStop}" else "📱 ${Strings.phoneHelperStart}") {
            if (serverRunning) helper?.stop() else helper?.start()
            renderDevicesScreen()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))

        col.addView(actions)

        // Phone web setup banner if active
        if (serverRunning && helper != null) {
            val banner = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(color(R.color.accent_dark))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(2), color(R.color.focus))
                }
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            banner.addView(TextView(this).apply {
                text = Strings.t(
                    "افتح هذا الرابط من متصفح هاتفك لإضافة الكاميرات بسهولة (نفس شبكة الواي فاي):",
                    "Open this address on your phone browser (same Wi-Fi) to add cameras quickly:"
                )
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            })
            banner.addView(TextView(this).apply {
                text = helper.getServerUrl()
                setTextColor(color(R.color.focus))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                typeface = Typeface.MONOSPACE
                setPadding(0, dp(4), 0, 0)
            })
            col.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            })
        }

        // Demo quick toggle row
        val cams = repo.loadCameras()
        val hasDemos = cams.any { it.protocol == CameraProtocol.DEMO }
        val demoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(10))
        }
        demoRow.addView(makeButton(if (hasDemos) Strings.removeDemos else Strings.restoreDemos) {
            if (hasDemos) repo.removeDemoCameras() else repo.restoreDemoCameras()
            renderDevicesScreen()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        col.addView(demoRow)

        // Camera list
        cams.forEachIndexed { idx, cam ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }

            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply {
                text = "${idx + 1}.  ${cam.name}"
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = Typeface.DEFAULT_BOLD
            })
            val maskedUrl = cam.buildStreamUrl(StreamQuality.MAIN).replace(Regex(":([^:@/]+)@"), ":****@")
            info.addView(TextView(this).apply {
                text = "${cam.protocol.name}  •  CH ${cam.channel}  •  $maskedUrl"
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                maxLines = 1
            })
            card.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            card.addView(makeButton("▶ ${Strings.view}") {
                fullscreenIndex = idx
                switchTab(Tab.LIVE)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

            card.addView(makeButton("↑") {
                repo.moveCamera(cam.id, -1)
                renderDevicesScreen()
            }, LinearLayout.LayoutParams(dp(42), dp(40)).apply { marginEnd = dp(4) })

            card.addView(makeButton("↓") {
                repo.moveCamera(cam.id, 1)
                renderDevicesScreen()
            }, LinearLayout.LayoutParams(dp(42), dp(40)).apply { marginEnd = dp(6) })

            card.addView(makeButton(Strings.edit) {
                showCameraEditorDialog(cam)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply { marginEnd = dp(6) })

            card.addView(makeButton(Strings.delete) {
                repo.deleteCamera(cam.id)
                renderDevicesScreen()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))

            col.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        scroll.addView(col)
        replaceContent(scroll)
    }

    private fun showCameraEditorDialog(existing: CameraItem?) {
        val scroll = ScrollView(this)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }

        val nameInput = makeInput(Strings.t("اسم الكاميرا", "Camera Name"), existing?.name ?: "")
        val protoSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, CameraProtocol.entries.map { it.name })
            setSelection(CameraProtocol.entries.indexOf(existing?.protocol ?: CameraProtocol.RTSP).coerceAtLeast(0))
        }
        val tplSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                RtspTemplate.entries.map { if (Strings.isArabic()) it.labelAr else it.labelEn }
            )
            setSelection(RtspTemplate.entries.indexOf(existing?.template ?: RtspTemplate.REALMONITOR).coerceAtLeast(0))
        }
        val hostInput = makeInput("192.168.1.100 / DDNS", existing?.host ?: "")
        val portInput = makeInput("554", (existing?.port ?: 554).toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val onvifInput = makeInput("80", (existing?.onvifPort ?: 80).toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val userInput = makeInput("admin", existing?.username ?: "")
        val passInput = makeInput("password", existing?.password ?: "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val chInput = makeInput("1", (existing?.channel ?: 1).toString()).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val urlInput = makeInput("rtsp://... / http://... / .m3u8", existing?.customMainUrl ?: "")

        fun field(label: String, v: View) {
            form.addView(TextView(this).apply {
                text = label
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(8), 0, dp(3))
            })
            form.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        field(Strings.t("الاسم", "Name"), nameInput)
        field(Strings.t("البروتوكول", "Protocol"), protoSpinner)
        field(Strings.t("قالب RTSP", "RTSP Template"), tplSpinner)
        field(Strings.t("عنوان IP / Host", "IP / Host"), hostInput)
        field(Strings.t("منفذ RTSP (الافتراضي 554)", "RTSP Port (default 554)"), portInput)
        field(Strings.t("منفذ ONVIF للتحكم PTZ (الافتراضي 80)", "ONVIF Port for PTZ (default 80)"), onvifInput)
        field(Strings.t("اسم المستخدم", "Username"), userInput)
        field(Strings.t("كلمة المرور", "Password"), passInput)
        field(Strings.t("رقم القناة (Channel)", "Channel Number"), chInput)
        field(Strings.t("رابط مباشر (اختياري أو لـ HLS/MJPEG/Custom)", "Direct URL (optional or for HLS/MJPEG/Custom)"), urlInput)

        scroll.addView(form)

        AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
            .setTitle(if (existing == null) Strings.addCamera else Strings.edit)
            .setView(scroll)
            .setPositiveButton(Strings.save) { _, _ ->
                val proto = CameraProtocol.entries[protoSpinner.selectedItemPosition]
                val tpl = RtspTemplate.entries[tplSpinner.selectedItemPosition]
                val item = CameraItem(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = nameInput.text.toString().ifBlank { "Camera ${chInput.text}" },
                    protocol = proto,
                    host = hostInput.text.toString().trim(),
                    port = portInput.text.toString().toIntOrNull() ?: 554,
                    onvifPort = onvifInput.text.toString().toIntOrNull() ?: 80,
                    username = userInput.text.toString().trim(),
                    password = passInput.text.toString(),
                    channel = (chInput.text.toString().toIntOrNull() ?: 1).coerceIn(1, 32),
                    template = tpl,
                    customMainUrl = urlInput.text.toString().trim(),
                    demoScene = existing?.demoScene ?: (repo.loadCameras().size % 4)
                )
                if (existing == null) repo.addCamera(item) else repo.updateCamera(item)
                toast(Strings.t("تم الحفظ", "Saved"))
                renderDevicesScreen()
            }
            .setNegativeButton(Strings.cancel, null)
            .show()
    }

    private fun showQuickNvrDialog() {
        val scroll = ScrollView(this)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        val prefixInput = makeInput(Strings.t("بادئة الاسم (مثال: منزل)", "Name Prefix (e.g. Home)"), Strings.t("كاميرا", "CAM"))
        val hostInput = makeInput("192.168.1.100", "")
        val portInput = makeInput("554", "554").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val userInput = makeInput("admin", "admin")
        val passInput = makeInput("password", "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val tplSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                RtspTemplate.entries.take(3).map { if (Strings.isArabic()) it.labelAr else it.labelEn }
            )
        }
        val chCountSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("4", "8", "16"))
        }

        fun field(label: String, v: View) {
            form.addView(TextView(this).apply {
                text = label
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(8), 0, dp(3))
            })
            form.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        field(Strings.t("بادئة الأسماء", "Name Prefix"), prefixInput)
        field(Strings.t("عنوان IP جهاز NVR / DVR", "NVR / DVR IP Address"), hostInput)
        field(Strings.t("منفذ RTSP", "RTSP Port"), portInput)
        field(Strings.t("اسم المستخدم", "Username"), userInput)
        field(Strings.t("كلمة المرور", "Password"), passInput)
        field(Strings.t("نوع القالب", "Stream Template"), tplSpinner)
        field(Strings.t("عدد القنوات", "Channel Count"), chCountSpinner)
        scroll.addView(form)

        AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
            .setTitle(Strings.addNvr)
            .setView(scroll)
            .setPositiveButton(Strings.addSelected) { _, _ ->
                val host = hostInput.text.toString().trim()
                if (host.isBlank()) {
                    toast(Strings.t("أدخل عنوان IP أولاً", "Enter an IP address first"))
                    return@setPositiveButton
                }
                val count = chCountSpinner.selectedItem.toString().toIntOrNull() ?: 4
                val tpl = RtspTemplate.entries[tplSpinner.selectedItemPosition]
                val prefix = prefixInput.text.toString().ifBlank { "CAM" }
                val port = portInput.text.toString().toIntOrNull() ?: 554
                val user = userInput.text.toString().trim()
                val pass = passInput.text.toString()

                val batch = (1..count).map { ch ->
                    CameraItem(
                        name = "$prefix $ch",
                        protocol = CameraProtocol.RTSP,
                        host = host,
                        port = port,
                        username = user,
                        password = pass,
                        channel = ch,
                        template = tpl
                    )
                }
                repo.addCameras(batch)
                repo.logAlarm("NVR Wizard", "Added $count channels from $host", AlarmSeverity.INFO)
                toast(Strings.t("تمت إضافة $count قنوات بنجاح", "Added $count channels successfully"))
                renderDevicesScreen()
            }
            .setNegativeButton(Strings.cancel, null)
            .show()
    }

    private fun runLanDiscovery() {
        toast(Strings.scanningLan)
        acquireMulticastLock()
        ioExecutor.execute {
            val found = OnvifHelper.discoverCameras(3500)
            runOnUiThread {
                releaseMulticastLock()
                if (found.isEmpty()) {
                    AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
                        .setTitle(Strings.scanLan)
                        .setMessage(Strings.noDevicesFound)
                        .setPositiveButton("OK", null)
                        .show()
                } else {
                    val labels = found.map { "${it.name}  (${it.ip}:${it.port})" }.toTypedArray()
                    val checked = BooleanArray(found.size) { true }
                    AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
                        .setTitle(Strings.foundDevices)
                        .setMultiChoiceItems(labels, checked) { _, idx, isChecked ->
                            checked[idx] = isChecked
                        }
                        .setPositiveButton(Strings.addSelected) { _, _ ->
                            val newCams = found.filterIndexed { idx, _ -> checked[idx] }.map { d ->
                                CameraItem(
                                    name = d.name,
                                    protocol = CameraProtocol.RTSP,
                                    host = d.ip,
                                    port = 554,
                                    onvifPort = d.port,
                                    username = "admin",
                                    channel = 1,
                                    template = RtspTemplate.REALMONITOR
                                )
                            }
                            if (newCams.isNotEmpty()) {
                                repo.addCameras(newCams)
                                toast(Strings.t("تمت إضافة ${newCams.size} جهاز", "Added ${newCams.size} device(s)"))
                                renderDevicesScreen()
                            }
                        }
                        .setNegativeButton(Strings.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun acquireMulticastLock() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (multicastLock == null) {
                multicastLock = wm?.createMulticastLock("watchgrid_onvif")?.apply {
                    setReferenceCounted(false)
                }
            }
            multicastLock?.acquire()
        } catch (_: Exception) {}
    }

    private fun releaseMulticastLock() {
        try {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        } catch (_: Exception) {}
    }

    // ==================== PTZ CONTROL ====================

    private fun renderPtzScreen() {
        val cams = repo.loadCameras()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        root.addView(makeHeader(Strings.ptzTitle, Strings.ptzHint))

        if (cams.isEmpty()) {
            root.addView(buildEmptyState(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            replaceContent(root)
            return
        }

        if (ptzSelectedIndex >= cams.size) ptzSelectedIndex = 0
        val selectedCam = cams[ptzSelectedIndex]

        // Camera selector row
        val camRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(10))
        }
        cams.take(8).forEachIndexed { i, c ->
            val btn = if (i == ptzSelectedIndex) makeAccentButton(c.name) {
                ptzSelectedIndex = i; renderPtzScreen()
            } else makeButton(c.name) {
                ptzSelectedIndex = i; renderPtzScreen()
            }
            camRow.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply {
                marginEnd = dp(6)
            })
        }
        root.addView(camRow)

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        // Left: Live preview
        val tile = CameraTileView(this).apply {
            onAlarmEvent = { n, m, s -> repo.logAlarm(n, m, s) }
        }
        tile.bind(selectedCam, StreamQuality.MAIN, settings)
        ptzTile = tile
        body.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.6f).apply {
            marginEnd = dp(16)
        })

        // Right: D-Pad PTZ panel
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        fun sendMove(pan: Float, tilt: Float, zoom: Float, label: String) {
            if (selectedCam.protocol == CameraProtocol.DEMO || selectedCam.host.isBlank()) {
                toast(Strings.ptzDemoNote)
                return
            }
            ioExecutor.execute {
                val ok = OnvifHelper.ptzContinuousMove(
                    selectedCam.host, selectedCam.onvifPort, selectedCam.username, selectedCam.password,
                    pan * ptzSpeed, tilt * ptzSpeed, zoom * ptzSpeed
                )
                runOnUiThread {
                    repo.logAlarm(selectedCam.name, "PTZ $label (${if (ok) "OK" else "FAIL"})", AlarmSeverity.INFO)
                    toast(if (ok) "${Strings.ptzSent}: $label" else Strings.t("فشل الاتصال بـ ONVIF PTZ", "ONVIF PTZ request failed"))
                }
            }
        }

        fun sendStop() {
            if (selectedCam.protocol == CameraProtocol.DEMO || selectedCam.host.isBlank()) return
            ioExecutor.execute {
                OnvifHelper.ptzStop(selectedCam.host, selectedCam.onvifPort, selectedCam.username, selectedCam.password)
            }
        }

        panel.addView(makeButton(Strings.ptzUp) { sendMove(0f, 1f, 0f, "UP") },
            LinearLayout.LayoutParams(dp(140), dp(46)).apply { bottomMargin = dp(8) })

        val midRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        midRow.addView(makeButton(Strings.ptzLeft) { sendMove(-1f, 0f, 0f, "LEFT") },
            LinearLayout.LayoutParams(dp(96), dp(46)).apply { marginEnd = dp(6) })
        midRow.addView(makeAccentButton(Strings.ptzStop) { sendStop() },
            LinearLayout.LayoutParams(dp(96), dp(46)).apply { marginEnd = dp(6) })
        midRow.addView(makeButton(Strings.ptzRight) { sendMove(1f, 0f, 0f, "RIGHT") },
            LinearLayout.LayoutParams(dp(96), dp(46)))
        panel.addView(midRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        panel.addView(makeButton(Strings.ptzDown) { sendMove(0f, -1f, 0f, "DOWN") },
            LinearLayout.LayoutParams(dp(140), dp(46)).apply { bottomMargin = dp(14) })

        val zoomRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        zoomRow.addView(makeButton(Strings.zoomIn) { sendMove(0f, 0f, 1f, "ZOOM+") },
            LinearLayout.LayoutParams(dp(135), dp(44)).apply { marginEnd = dp(8) })
        zoomRow.addView(makeButton(Strings.zoomOut) { sendMove(0f, 0f, -1f, "ZOOM-") },
            LinearLayout.LayoutParams(dp(135), dp(44)))
        panel.addView(zoomRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        })

        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in 1..4) {
            presetRow.addView(makeButton("${Strings.preset} $p") {
                if (selectedCam.protocol == CameraProtocol.DEMO) {
                    toast(Strings.ptzDemoNote)
                } else {
                    ioExecutor.execute {
                        OnvifHelper.ptzGotoPreset(selectedCam.host, selectedCam.onvifPort, selectedCam.username, selectedCam.password, p)
                        runOnUiThread { toast("${Strings.preset} $p") }
                    }
                }
            }, LinearLayout.LayoutParams(dp(68), dp(40)).apply { marginEnd = if (p < 4) dp(5) else 0 })
        }
        panel.addView(presetRow)

        panel.addView(makeButton("${Strings.t("السرعة", "Speed")}: ${(ptzSpeed * 100).toInt()}%") {
            ptzSpeed = when {
                ptzSpeed < 0.4f -> 0.5f
                ptzSpeed < 0.8f -> 1.0f
                else -> 0.25f
            }
            renderPtzScreen()
        }, LinearLayout.LayoutParams(dp(200), dp(40)).apply { topMargin = dp(12) })

        body.addView(panel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        replaceContent(root)
    }

    // ==================== PLAYBACK & SNAPSHOTS ====================

    private fun renderPlaybackScreen() {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }
        col.addView(makeHeader(Strings.snapshotsTitle, Strings.t("عرض اللقطات المحفوظة أو فتح تسجيلات NVR عبر RTSP", "View saved local snapshots or open NVR RTSP recordings")))

        col.addView(makeAccentButton("⏮ ${Strings.playbackLauncher}") {
            showRemotePlaybackDialog()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply {
            topMargin = dp(10)
            bottomMargin = dp(16)
        })

        val files = repo.listSnapshots()
        if (files.isEmpty()) {
            col.addView(TextView(this).apply {
                text = Strings.noSnapshots
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            })
        } else {
            val cols = 3
            var row: LinearLayout? = null
            files.forEachIndexed { idx, file ->
                if (idx % cols == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(12)
                    })
                }
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    isFocusable = true
                    setOnClickListener { showSnapshotDialog(file) }
                }
                val iv = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    if (bmp != null) setImageBitmap(bmp)
                }
                card.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)))
                card.addView(TextView(this).apply {
                    text = file.name.removePrefix("SNAP_").removeSuffix(".png")
                    setTextColor(color(R.color.text_primary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    maxLines = 1
                    setPadding(dp(4), dp(6), dp(4), 0)
                })
                row?.addView(card, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(10)
                })
            }
        }
        scroll.addView(col)
        replaceContent(scroll)
    }

    private fun showSnapshotDialog(file: File) {
        val iv = ImageView(this).apply {
            adjustViewBounds = true
            setImageBitmap(BitmapFactory.decodeFile(file.absolutePath))
        }
        AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
            .setTitle(file.name)
            .setView(iv)
            .setPositiveButton("OK", null)
            .setNegativeButton(Strings.delete) { _, _ ->
                file.delete()
                renderPlaybackScreen()
            }
            .show()
    }

    private fun showRemotePlaybackDialog() {
        val cams = repo.loadCameras()
        if (cams.isEmpty()) {
            toast(Strings.noCamerasTitle)
            return
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, cams.map { it.name })
        }
        val today = SimpleDateFormat("yyyy_MM_dd", Locale.US).format(Date())
        val startInput = makeInput("2026_12_30_08_00_00", "${today}_08_00_00")
        val endInput = makeInput("2026_12_30_09_00_00", "${today}_09_00_00")

        form.addView(TextView(this).apply { text = Strings.t("اختر الكاميرا", "Camera"); setTextColor(color(R.color.text_muted)) })
        form.addView(spinner)
        form.addView(TextView(this).apply { text = Strings.t("وقت البداية (YYYY_MM_DD_HH_MM_SS)", "Start Time"); setTextColor(color(R.color.text_muted)); setPadding(0, dp(8), 0, 0) })
        form.addView(startInput)
        form.addView(TextView(this).apply { text = Strings.t("وقت النهاية", "End Time"); setTextColor(color(R.color.text_muted)); setPadding(0, dp(8), 0, 0) })
        form.addView(endInput)

        AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
            .setTitle(Strings.playbackLauncher)
            .setView(form)
            .setPositiveButton(Strings.openStream) { _, _ ->
                val cam = cams[spinner.selectedItemPosition]
                val pbUrl = cam.buildPlaybackUrl(startInput.text.toString().trim(), endInput.text.toString().trim())
                val wrap = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
                val tile = CameraTileView(this)
                wrap.addView(tile, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(360)))
                tile.bind(cam.copy(name = "${cam.name} (Playback)"), StreamQuality.MAIN, settings)
                if (cam.protocol != CameraProtocol.DEMO) {
                    tile.switchUrlOverride(pbUrl)
                }
                AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
                    .setTitle("${cam.name} — Playback")
                    .setView(wrap)
                    .setPositiveButton("Close") { _, _ -> tile.release() }
                    .setOnDismissListener { tile.release() }
                    .show()
            }
            .setNegativeButton(Strings.cancel, null)
            .show()
    }

    // ==================== ALARMS SCREEN ====================

    private fun renderAlarmsScreen() {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }
        col.addView(makeHeader(Strings.navAlarms, Strings.t("حالة التنبيهات وسجل اتصال الكاميرات وإعادة الاتصال التلقائي", "Alert arm status and live camera connection/reconnect event log")))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(14))
        }
        val armBtn = if (settings.alarmArmed) {
            makeAccentButton("🛡 ${Strings.alarmArmed}") {
                settings = settings.copy(alarmArmed = false)
                repo.saveSettings(settings)
                renderAlarmsScreen()
            }
        } else {
            makeButton("🛡 ${Strings.alarmDisarmed}") {
                settings = settings.copy(alarmArmed = true)
                repo.saveSettings(settings)
                renderAlarmsScreen()
            }
        }
        actions.addView(armBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)).apply { marginEnd = dp(10) })
        actions.addView(makeButton("🗑 ${Strings.clearLog}") {
            repo.clearAlarms()
            renderAlarmsScreen()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)))
        col.addView(actions)

        val alarms = repo.loadAlarms()
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        if (alarms.isEmpty()) {
            col.addView(TextView(this).apply {
                text = Strings.noAlarms
                setTextColor(color(R.color.text_muted))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                setPadding(dp(20), dp(24), dp(20), dp(24))
            })
        } else {
            alarms.forEach { ev ->
                val badgeColor = when (ev.severity) {
                    AlarmSeverity.ALERT -> color(R.color.danger)
                    AlarmSeverity.WARNING -> color(R.color.warning)
                    AlarmSeverity.INFO -> color(R.color.success)
                }
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                }
                row.addView(View(this).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(badgeColor)
                    }
                }, LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) })
                val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                txt.addView(TextView(this).apply {
                    text = "${ev.cameraName}  —  ${ev.message}"
                    setTextColor(color(R.color.text_primary))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                })
                txt.addView(TextView(this).apply {
                    text = sdf.format(Date(ev.timestampMs))
                    setTextColor(color(R.color.text_muted))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                })
                row.addView(txt)
                col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        }
        scroll.addView(col)
        replaceContent(scroll)
    }

    // ==================== SETTINGS SCREEN ====================

    private fun renderSettingsScreen() {
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }
        col.addView(makeHeader(Strings.navSettings, Strings.t("تخصيص اللغة والشبكة وجودة البث وحماية التطبيق", "Configure language, default grid, RTSP transport, and PIN lock")))

        fun settingRow(title: String, value: String, onClick: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_card)
                setPadding(dp(18), dp(14), dp(18), dp(14))
                isFocusable = true
                setOnClickListener { onClick() }
            }
            row.addView(TextView(this).apply {
                text = title
                setTextColor(color(R.color.text_primary))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = value
                setTextColor(color(R.color.focus))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
            })
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        settingRow(Strings.langSetting, if (settings.language == "ar") "العربية (RTL)" else "English (LTR)") {
            settings = settings.copy(language = if (settings.language == "ar") "en" else "ar")
            repo.saveSettings(settings)
            buildShell()
        }
        settingRow(Strings.defaultGridSetting, "${sqrt(settings.defaultGrid.toDouble()).toInt()}×${sqrt(settings.defaultGrid.toDouble()).toInt()}") {
            val next = when (settings.defaultGrid) { 1 -> 4; 4 -> 9; 9 -> 16; else -> 1 }
            settings = settings.copy(defaultGrid = next)
            gridSize = next
            repo.saveSettings(settings)
            renderSettingsScreen()
        }
        settingRow(Strings.transportSetting, if (settings.rtspUseTcp) "TCP (Recommended)" else "UDP (Low Latency)") {
            settings = settings.copy(rtspUseTcp = !settings.rtspUseTcp)
            repo.saveSettings(settings)
            renderSettingsScreen()
        }
        settingRow(Strings.decoderSetting, if (settings.hardwareDecode) Strings.hwDecode else Strings.swDecode) {
            settings = settings.copy(hardwareDecode = !settings.hardwareDecode)
            repo.saveSettings(settings)
            renderSettingsScreen()
        }
        settingRow(Strings.reconnectSetting, "${settings.reconnectSeconds}s") {
            val vals = listOf(3, 5, 8, 15, 30)
            val next = vals[(vals.indexOf(settings.reconnectSeconds) + 1) % vals.size]
            settings = settings.copy(reconnectSeconds = next)
            repo.saveSettings(settings)
            renderSettingsScreen()
        }
        settingRow(Strings.tourSetting, "${settings.tourSeconds}s") {
            val vals = listOf(8, 12, 20, 30, 60)
            val next = vals[(vals.indexOf(settings.tourSeconds) + 1) % vals.size]
            settings = settings.copy(tourSeconds = next)
            repo.saveSettings(settings)
            renderSettingsScreen()
        }
        settingRow(Strings.pinSetting, if (settings.pinCode.isBlank()) Strings.pinDisabled else Strings.pinEnabled) {
            showPinSetupDialog()
        }
        settingRow(Strings.clearCache, Strings.t("تنظيف", "Clean")) {
            val bytes = repo.clearCache()
            toast(Strings.t("تم تحرير ${bytes / 1024} كيلوبايت", "Cleared ${bytes / 1024} KB"))
        }
        settingRow(Strings.exportBackup, "JSON") {
            val f = repo.saveBackupFile()
            AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
                .setTitle(Strings.exportBackup)
                .setMessage(if (f != null) "Saved to:\n${f.absolutePath}\n\n${repo.exportConfigJson()}" else repo.exportConfigJson())
                .setPositiveButton("OK", null)
                .show()
        }
        settingRow(Strings.importBackup, "JSON") {
            val input = makeInput("{ \"cameras\": [...] }", "").apply {
                minLines = 4
                isSingleLine = false
            }
            AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
                .setTitle(Strings.importBackup)
                .setView(input)
                .setPositiveButton(Strings.save) { _, _ ->
                    try {
                        val count = repo.importConfigJson(input.text.toString())
                        settings = repo.loadSettings()
                        toast(Strings.t("تمت استعادة $count كاميرا", "Restored $count cameras"))
                        buildShell()
                    } catch (e: Exception) {
                        toast("Invalid JSON: ${e.message}")
                    }
                }
                .setNegativeButton(Strings.cancel, null)
                .show()
        }

        scroll.addView(col)
        replaceContent(scroll)
    }

    private fun showPinSetupDialog() {
        val input = makeInput("1234", settings.pinCode).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this, R.style.Theme_WatchGridTV_Dialog)
            .setTitle(Strings.pinSetting)
            .setMessage(Strings.t("اترك الحقل فارغاً لإلغاء القفل", "Leave empty to disable PIN lock"))
            .setView(input)
            .setPositiveButton(Strings.save) { _, _ ->
                settings = settings.copy(pinCode = input.text.toString().trim())
                repo.saveSettings(settings)
                renderSettingsScreen()
            }
            .setNegativeButton(Strings.cancel, null)
            .show()
    }

    // ==================== UI HELPERS ====================

    private fun replaceContent(view: View) {
        contentHost.removeAllViews()
        contentHost.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun makeHeader(title: String, subtitle: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(6))
        }
        box.addView(TextView(this).apply {
            text = title
            setTextColor(color(R.color.text_primary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.DEFAULT_BOLD
        })
        box.addView(TextView(this).apply {
            text = subtitle
            setTextColor(color(R.color.text_muted))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        })
        return box
    }

    private fun makeButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(color(R.color.text_primary))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_button)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun makeAccentButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(color(R.color.on_accent))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.DEFAULT_BOLD
        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_accent_btn)
        setPadding(dp(14), dp(6), dp(14), dp(6))
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun makeInput(hintText: String, value: String): EditText = EditText(this).apply {
        hint = hintText
        setText(value)
        setTextColor(color(R.color.text_primary))
        setHintTextColor(color(R.color.text_muted))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_tv_input)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isSingleLine = true
    }

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
