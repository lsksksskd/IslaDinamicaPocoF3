package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.TextUtils
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

data class SavedNotif(
    val pkg: String,
    val title: String,
    val text: String,
    val avatar: Bitmap?,
    val time: String,
    val contentIntent: PendingIntent? = null,
    val key: String? = null,
    val isLiveActivity: Boolean = false
)

class DynamicIslandService : AccessibilityService() {

    companion object {
        var instance: DynamicIslandService? = null
    }

    private lateinit var windowManager: WindowManager
    private lateinit var windowParams: WindowManager.LayoutParams
    private lateinit var islandView: View
    private lateinit var rootWrapper: LinearLayout
    private lateinit var container: LinearLayout
    private lateinit var secondaryBubble: FrameLayout
    private lateinit var ivSecondaryIcon: ImageView
    private lateinit var tertiaryBubble: FrameLayout
    private lateinit var ivTertiaryIcon: ImageView
    private lateinit var topRow: LinearLayout
    private lateinit var cameraSpacer: View
    private lateinit var tvMiniBadge: TextView
    private lateinit var privacyDot: View
    private lateinit var waveContainer: LinearLayout
    private lateinit var expandedWaveContainer: LinearLayout
    private lateinit var textContainer: LinearLayout
    private lateinit var btnAiAssistant: ImageButton
    private lateinit var progressRow: LinearLayout
    private lateinit var tvElapsed: TextView
    private lateinit var musicProgress: ProgressBar
    private lateinit var tvDuration: TextView
    private lateinit var mediaControls: LinearLayout
    private lateinit var historyContainer: LinearLayout
    private lateinit var historyList: LinearLayout
    private lateinit var btnClearHistory: TextView
    private lateinit var dragHandle: View
    private lateinit var ivIcon: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView
    private lateinit var btnPrev: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton

    private lateinit var miniBars: List<View>
    private lateinit var expandedBars: List<View>

    private val savedNotifications = mutableListOf<SavedNotif>()
    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var showingSystemAlert = false

    private var hasMusic = false
    private var isMusicPlaying = false
    private var musicTitle = ""
    private var musicArtist = ""
    private var musicArt: Bitmap? = null
    private var musicPkg: String? = null

    private var activeClickPkg: String? = null
    private var activePendingIntent: PendingIntent? = null
    private var activeNotifKey: String? = null
    private var waveTick = 0.0
    private var touchStartY = 0f
    private var touchDownTime = 0L
    private var wasCharging = false
    private var lastRingerMode = -1
    private var isTorchOn = false
    private var torchCameraId: String? = null
    private var isCameraInUse = false
    private var isMicInUse = false
    private var activityCycleIndex = 0

    private val collapseRunnable = Runnable { collapseIsland() }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val pct = (level * 100) / scale
                    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

                    if (isCharging && !wasCharging) {
                        showSystemEvent(android.R.drawable.ic_lock_idle_charging, if (pct >= 100) "Batería completa" else "Cargando POCO F3", "Nivel actual: $pct%", "$pct%", Color.parseColor("#30D158"))
                    } else if (!isCharging && pct == 20 && wasCharging) {
                        showSystemEvent(android.R.drawable.ic_dialog_alert, "Batería baja", "Queda $pct% de batería", "$pct%", Color.parseColor("#FF9F0A"))
                    }
                    wasCharging = isCharging
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val mode = am.ringerMode
                    if (lastRingerMode != -1 && mode != lastRingerMode) {
                        when (mode) {
                            AudioManager.RINGER_MODE_SILENT -> showSystemEvent(android.R.drawable.ic_lock_silent_mode, "Modo Silencio", "Notificaciones silenciadas", "Silencio", Color.parseColor("#FF453A"))
                            AudioManager.RINGER_MODE_VIBRATE -> showSystemEvent(android.R.drawable.ic_lock_silent_mode, "Modo Vibración", "Vibración activada", "Vibrar", Color.parseColor("#FF9F0A"))
                            AudioManager.RINGER_MODE_NORMAL -> showSystemEvent(android.R.drawable.ic_lock_silent_mode_off, "Modo Timbre", "Sonido activado", "Sonido", Color.parseColor("#FFFFFF"))
                        }
                    }
                    lastRingerMode = mode
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    showSystemEvent(android.R.drawable.stat_sys_data_bluetooth, "Audífonos Bluetooth", "Conectado por Bluetooth", "BT", Color.parseColor("#0A84FF"))
                }
                Intent.ACTION_USER_PRESENT -> {
                    showSystemEvent(android.R.drawable.ic_partial_secure, "Desbloqueado", "Autenticación verificada", "OK", Color.parseColor("#30D158"), 2000L)
                }
                NfcAdapter.ACTION_ADAPTER_STATE_CHANGED -> {
                    val state = intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, NfcAdapter.STATE_OFF)
                    if (state == NfcAdapter.STATE_ON) {
                        showSystemEvent(android.R.drawable.ic_dialog_info, "NFC y Pagos Listos", "Acerca el teléfono para pagar", "NFC", Color.parseColor("#38BDF8"), 2600L)
                    }
                }
                "android.net.wifi.WIFI_AP_STATE_CHANGED" -> {
                    val apState = intent.getIntExtra("wifi_state", 0)
                    if (apState == 13) {
                        showSystemEvent(android.R.drawable.ic_menu_share, "Punto de acceso activo", "Compartiendo internet Wi-Fi", "Hotspot", Color.parseColor("#30D158"), 3000L)
                    }
                }
            }
        }
    }

    private val waveLoopRunnable = object : Runnable {
        override fun run() {
            if (isMusicPlaying && !showingSystemAlert && islandView.visibility == View.VISIBLE) {
                waveTick += 0.45
                miniBars.forEachIndexed { i, bar ->
                    val wave = (sin(waveTick + i * 1.1) + 1.0) * 0.35 + Random.nextDouble(0.15, 0.35)
                    bar.scaleY = wave.toFloat().coerceIn(0.22f, 1.05f)
                }
                expandedBars.forEachIndexed { i, bar ->
                    val wave = (sin(waveTick + i * 1.3) + 1.0) * 0.35 + Random.nextDouble(0.15, 0.35)
                    bar.scaleY = wave.toFloat().coerceIn(0.22f, 1.05f)
                }
                updateMusicProgressBar()
                handler.postDelayed(this, 100)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        islandView = LayoutInflater.from(this).inflate(R.layout.layout_island, null)

        rootWrapper = islandView.findViewById(R.id.rootWrapper)
        container = islandView.findViewById(R.id.islandContainer)
        secondaryBubble = islandView.findViewById(R.id.secondaryBubble)
        ivSecondaryIcon = islandView.findViewById(R.id.ivSecondaryIcon)
        tertiaryBubble = islandView.findViewById(R.id.tertiaryBubble)
        ivTertiaryIcon = islandView.findViewById(R.id.ivTertiaryIcon)
        topRow = islandView.findViewById(R.id.topRow)
        cameraSpacer = islandView.findViewById(R.id.cameraSpacer)
        tvMiniBadge = islandView.findViewById(R.id.tvMiniBadge)
        privacyDot = islandView.findViewById(R.id.privacyDot)
        waveContainer = islandView.findViewById(R.id.waveContainer)
        expandedWaveContainer = islandView.findViewById(R.id.expandedWaveContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
        btnAiAssistant = islandView.findViewById(R.id.btnAiAssistant)
        progressRow = islandView.findViewById(R.id.progressRow)
        tvElapsed = islandView.findViewById(R.id.tvElapsed)
        musicProgress = islandView.findViewById(R.id.musicProgress)
        tvDuration = islandView.findViewById(R.id.tvDuration)
        mediaControls = islandView.findViewById(R.id.mediaControls)
        historyContainer = islandView.findViewById(R.id.historyContainer)
        historyList = islandView.findViewById(R.id.historyList)
        btnClearHistory = islandView.findViewById(R.id.btnClearHistory)
        dragHandle = islandView.findViewById(R.id.dragHandle)
        ivIcon = islandView.findViewById(R.id.ivAppIcon)
        tvTitle = islandView.findViewById(R.id.tvTitle)
        tvText = islandView.findViewById(R.id.tvText)
        btnPrev = islandView.findViewById(R.id.btnPrev)
        btnPlayPause = islandView.findViewById(R.id.btnPlayPause)
        btnNext = islandView.findViewById(R.id.btnNext)

        miniBars = listOf(
            islandView.findViewById(R.id.bar1), islandView.findViewById(R.id.bar2),
            islandView.findViewById(R.id.bar3), islandView.findViewById(R.id.bar4),
            islandView.findViewById(R.id.bar5), islandView.findViewById(R.id.bar6)
        )
        expandedBars = listOf(
            islandView.findViewById(R.id.ebar1), islandView.findViewById(R.id.ebar2),
            islandView.findViewById(R.id.ebar3), islandView.findViewById(R.id.ebar4),
            islandView.findViewById(R.id.ebar5)
        )

        windowParams = WindowManager.LayoutParams(
            dpToPx(372),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        applyLayoutPosition(addFirstTime = true)
        applyThemeStyle()

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartY = event.rawY
                    touchDownTime = SystemClock.elapsedRealtime()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - touchStartY
                    val duration = SystemClock.elapsedRealtime() - touchDownTime
                    if (deltaY > 38) handleSwipeDown()
                    else if (deltaY < -35) collapseIsland()
                    else if (abs(deltaY) < 20) {
                        if (duration >= 380) { vibrateHaptic(); handleLongPress() }
                        else handleTap()
                    }
                    true
                }
                else -> false
            }
        }

        secondaryBubble.setOnClickListener { if (savedNotifications.isNotEmpty()) showHistoryPanel() }
        tertiaryBubble.setOnClickListener { if (savedNotifications.size > 1) showHistoryPanel() }
        btnClearHistory.setOnClickListener { savedNotifications.clear(); collapseIsland() }

        btnAiAssistant.setOnClickListener {
            try { startActivity(Intent(Intent.ACTION_VOICE_COMMAND).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK }) } catch (e: Exception) {}
            collapseIsland()
        }

        btnPrev.setOnClickListener { IslandNotificationListener.activeController?.transportControls?.skipToPrevious() }
        btnPlayPause.setOnClickListener {
            val ctrl = IslandNotificationListener.activeController ?: return@setOnClickListener
            if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) ctrl.transportControls.pause()
            else ctrl.transportControls.play()
        }
        btnNext.setOnClickListener { IslandNotificationListener.activeController?.transportControls?.skipToNext() }

        registerSystemSensors()
        startKeepAliveNotification()
        islandView.visibility = View.GONE
    }

    private fun registerSystemSensors() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
            addAction("android.net.wifi.WIFI_AP_STATE_CHANGED")
        }
        registerReceiver(systemReceiver, filter)

        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            torchCameraId = cm.cameraIdList.firstOrNull()
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    isTorchOn = enabled
                    if (enabled) {
                        showSystemEvent(android.R.drawable.ic_menu_compass, "Linterna encendida", "Toca para apagar el flash", "Flash", Color.parseColor("#FFD60A"), 4000L)
                    } else if (!hasMusic && savedNotifications.isEmpty()) {
                        collapseIsland()
                    }
                }
            }, handler)

            cm.registerAvailabilityCallback(object : CameraManager.AvailabilityCallback() {
                override fun onCameraUnavailable(cameraId: String) {
                    if (!isTorchOn) { isCameraInUse = true; updatePrivacyIndicator() }
                }
                override fun onCameraAvailable(cameraId: String) {
                    isCameraInUse = false; updatePrivacyIndicator()
                }
            }, handler)
        } catch (e: Exception) {}

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.registerAudioRecordingCallback(object : AudioManager.AudioRecordingCallback() {
                    override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
                        isMicInUse = !configs.isNullOrEmpty()
                        updatePrivacyIndicator()
                    }
                }, handler)
            } catch (e: Exception) {}
        }
    }

    private fun updatePrivacyIndicator() {
        handler.post {
            if (isCameraInUse) {
                privacyDot.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#30D158"))
                privacyDot.visibility = View.VISIBLE
                if (islandView.visibility != View.VISIBLE) {
                    islandView.visibility = View.VISIBLE
                    cameraSpacer.visibility = View.VISIBLE
                }
            } else if (isMicInUse) {
                privacyDot.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FF9F0A"))
                privacyDot.visibility = View.VISIBLE
                if (islandView.visibility != View.VISIBLE) {
                    islandView.visibility = View.VISIBLE
                    cameraSpacer.visibility = View.VISIBLE
                }
            } else {
                privacyDot.visibility = View.GONE
                if (!hasMusic && savedNotifications.isEmpty() && !showingSystemAlert) {
                    islandView.visibility = View.GONE
                }
            }
        }
    }

    private fun vibrateHaptic() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(25)
            }
        } catch (e: Exception) {}
    }

    fun applyThemeStyle() {
        if (!::container.isInitialized) return
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val isGlass = prefs.getBoolean("liquid_glass", true)
        val bgRes = if (isGlass) R.drawable.liquid_glass_bg else R.drawable.island_pill_bg
        container.setBackgroundResource(bgRes)
        secondaryBubble.setBackgroundResource(bgRes)
        tertiaryBubble.setBackgroundResource(bgRes)
    }

    fun applyLayoutPosition(addFirstTime: Boolean = false) {
        if (!::windowParams.isInitialized || !::islandView.isInitialized) return
        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val savedY = prefs.getInt("pos_y", 22)
        val duoRight = prefs.getBoolean("duo_right", false)

        windowParams.y = savedY
        windowParams.gravity = if (duoRight) (Gravity.TOP or Gravity.END) else (Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        rootWrapper.gravity = if (duoRight) (Gravity.END or Gravity.CENTER_VERTICAL) else Gravity.CENTER

        if (addFirstTime) windowManager.addView(islandView, windowParams)
        else windowManager.updateViewLayout(islandView, windowParams)
    }

    private fun updateMusicProgressBar() {
        val ctrl = IslandNotificationListener.activeController ?: return
        val duration = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val state = ctrl.playbackState ?: return
        if (duration <= 0L) { progressRow.visibility = View.GONE; return }
        var pos = state.position
        if (state.state == PlaybackState.STATE_PLAYING) {
            pos += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        }
        pos = pos.coerceIn(0L, duration)
        musicProgress.progress = ((pos * 100) / duration).toInt()
        tvElapsed.text = formatTime(pos)
        tvDuration.text = formatTime(duration)
    }

    private fun formatTime(ms: Long): String {
        val totalSec = ms / 1000
        return String.format(Locale.getDefault(), "%d:%02d", totalSec / 60, totalSec % 60)
    }

    private fun showSystemEvent(iconRes: Int, title: String, subtitle: String, badge: String, accentColor: Int, timeoutMs: Long = 3200L) {
        handler.post {
            showingSystemAlert = true
            setWaveState(false)
            islandView.visibility = View.VISIBLE
            secondaryBubble.visibility = View.GONE
            tertiaryBubble.visibility = View.GONE
            activeClickPkg = null
            activePendingIntent = null
            ivIcon.setImageDrawable(null)
            ivIcon.setImageResource(iconRes)
            ivIcon.imageTintList = ColorStateList.valueOf(accentColor)
            tvTitle.text = title
            tvText.text = subtitle
            tvMiniBadge.text = badge
            tvMiniBadge.setTextColor(accentColor)
            expandSingleCard(isMusicCard = false, timeoutMs = timeoutMs)
        }
    }

    private fun handleLongPress() {
        if (hasMusic) {
            renderMusicData()
            expandSingleCard(isMusicCard = true, timeoutMs = 10000L)
        } else if (savedNotifications.isNotEmpty()) {
            showHistoryPanel()
        }
    }

    private fun handleSwipeDown() {
        if (savedNotifications.isNotEmpty()) showHistoryPanel()
        else if (hasMusic) {
            renderMusicData()
            expandSingleCard(isMusicCard = true, timeoutMs = 9000L)
        }
    }

    private fun handleTap() {
        if (isTorchOn && torchCameraId != null) {
            try { (getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(torchCameraId!!, false) } catch (e: Exception) {}
            collapseIsland()
            return
        }
        if (historyContainer.visibility == View.VISIBLE) {
            collapseIsland()
        } else if (isExpanded) {
            launchTarget(activePendingIntent, activeClickPkg)
            activeNotifKey?.let { k -> savedNotifications.removeAll { it.key == k } }
            activeNotifKey = null
            collapseIsland()
        } else if (hasMusic && savedNotifications.isNotEmpty()) {
            activityCycleIndex = (activityCycleIndex + 1) % 2
            if (activityCycleIndex == 1) {
                val latest = savedNotifications.first()
                showNotification(latest.pkg, latest.title, latest.text, latest.avatar, latest.contentIntent, latest.key, latest.isLiveActivity)
            } else {
                renderMusicData()
                expandSingleCard(isMusicCard = true, timeoutMs = 5500L)
            }
        } else if (hasMusic) {
            renderMusicData()
            expandSingleCard(isMusicCard = true, timeoutMs = 5500L)
        } else if (savedNotifications.isNotEmpty()) {
            showHistoryPanel()
        }
    }

    private fun launchTarget(pi: PendingIntent?, pkg: String?) {
        if (pi != null) {
            try { pi.send(); return } catch (e: Exception) {}
        }
        pkg?.let { p -> packageManager.getLaunchIntentForPackage(p)?.let { startActivity(it) } }
    }

    private fun setWaveState(playing: Boolean) {
        handler.removeCallbacks(waveLoopRunnable)
        if (playing && !showingSystemAlert) handler.post(waveLoopRunnable)
        else {
            miniBars.forEach { it.scaleY = 0.25f }
            expandedBars.forEach { it.scaleY = 0.25f }
        }
    }

    private fun updateWaveColorFromBitmap(bmp: Bitmap?) {
        var accentColor = Color.parseColor("#1DB954")
        if (bmp != null) {
            try {
                val scaled = Bitmap.createScaledBitmap(bmp, 1, 1, true)
                val hsv = FloatArray(3)
                Color.colorToHSV(scaled.getPixel(0, 0), hsv)
                if (hsv[2] < 0.45f) hsv[2] = 0.85f
                if (hsv[1] < 0.35f) hsv[1] = 0.70f
                accentColor = Color.HSVToColor(hsv)
            } catch (e: Exception) {}
        }
        val tintList = ColorStateList.valueOf(accentColor)
        miniBars.forEach { it.backgroundTintList = tintList }
        expandedBars.forEach { it.backgroundTintList = tintList }
    }

    private fun renderMusicData() {
        showingSystemAlert = false
        activeClickPkg = musicPkg
        activePendingIntent = IslandNotificationListener.activeController?.sessionActivity
        ivIcon.imageTintList = null
        if (musicArt != null) ivIcon.setImageBitmap(musicArt)
        else if (musicPkg != null) {
            try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(musicPkg!!)) } catch (e: Exception) {}
        }
        updateWaveColorFromBitmap(musicArt)
        tvTitle.text = musicTitle
        tvText.text = musicArtist
        btnPlayPause.setImageResource(
            if (isMusicPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    fun showNotification(pkg: String, title: String, text: String, avatar: Bitmap? = null, contentIntent: PendingIntent? = null, key: String? = null, isLiveActivity: Boolean = false, progressPct: Int = -1) {
        handler.post {
            val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            savedNotifications.removeAll { (key != null && it.key == key) || (it.pkg == pkg && it.title == title && it.text == text) }
            savedNotifications.add(0, SavedNotif(pkg, title, text, avatar, now, contentIntent, key, isLiveActivity))
            if (savedNotifications.size > 12) savedNotifications.removeAt(savedNotifications.lastIndex)

            if (historyContainer.visibility == View.VISIBLE) {
                showHistoryPanel()
                return@post
            }

            showingSystemAlert = true
            setWaveState(false)
            islandView.visibility = View.VISIBLE
            secondaryBubble.visibility = View.GONE
            tertiaryBubble.visibility = View.GONE
            activeClickPkg = pkg
            activePendingIntent = contentIntent
            activeNotifKey = key
            ivIcon.imageTintList = null
            ivIcon.setImageDrawable(null)
            if (avatar != null) ivIcon.setImageBitmap(avatar)
            else {
                try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg)) }
                catch (e: Exception) { ivIcon.setImageResource(android.R.drawable.sym_def_app_icon) }
            }
            tvTitle.text = title
            tvText.text = text

            if (progressPct in 0..100) {
                expandSingleCard(isMusicCard = false, timeoutMs = 4500L)
                progressRow.visibility = View.VISIBLE
                musicProgress.progress = progressPct
                tvElapsed.text = "Transferencia"
                tvDuration.text = "$progressPct%"
            } else {
                expandSingleCard(isMusicCard = false, timeoutMs = 4500L)
            }
        }
    }

    fun showMusic(title: String, artist: String, art: Bitmap?, isPlaying: Boolean, pkg: String) {
        handler.post {
            hasMusic = true
            isMusicPlaying = isPlaying
            musicTitle = title
            musicArtist = artist
            musicArt = art
            musicPkg = pkg
            if (showingSystemAlert || historyContainer.visibility == View.VISIBLE) return@post

            islandView.visibility = View.VISIBLE
            renderMusicData()
            if (isExpanded) {
                secondaryBubble.visibility = View.GONE
                tertiaryBubble.visibility = View.GONE
                waveContainer.visibility = View.GONE
                tvMiniBadge.visibility = View.GONE
                expandedWaveContainer.visibility = View.VISIBLE
                progressRow.visibility = View.VISIBLE
                mediaControls.visibility = View.VISIBLE
            } else {
                cameraSpacer.visibility = View.VISIBLE
                tvMiniBadge.visibility = View.GONE
                waveContainer.visibility = View.VISIBLE
                expandedWaveContainer.visibility = View.GONE
                updateSatelliteBubbles()
            }
            setWaveState(isPlaying)
        }
    }

    private fun updateSatelliteBubbles() {
        if (isExpanded) {
            secondaryBubble.visibility = View.GONE
            tertiaryBubble.visibility = View.GONE
            return
        }
        if (hasMusic && savedNotifications.isNotEmpty()) {
            loadNotifIconInto(savedNotifications[0], ivSecondaryIcon)
            secondaryBubble.visibility = View.VISIBLE
        } else if (!hasMusic && savedNotifications.size >= 2) {
            loadNotifIconInto(savedNotifications[1], ivSecondaryIcon)
            secondaryBubble.visibility = View.VISIBLE
        } else {
            secondaryBubble.visibility = View.GONE
        }

        if (hasMusic && savedNotifications.size >= 2) {
            loadNotifIconInto(savedNotifications[1], ivTertiaryIcon)
            tertiaryBubble.visibility = View.VISIBLE
        } else if (!hasMusic && savedNotifications.size >= 3) {
            loadNotifIconInto(savedNotifications[2], ivTertiaryIcon)
            tertiaryBubble.visibility = View.VISIBLE
        } else {
            tertiaryBubble.visibility = View.GONE
        }
    }

    private fun loadNotifIconInto(item: SavedNotif, target: ImageView) {
        target.setImageDrawable(null)
        if (item.avatar != null) target.setImageBitmap(item.avatar)
        else {
            try { target.setImageDrawable(packageManager.getApplicationIcon(item.pkg)) }
            catch (e: Exception) { target.setImageResource(android.R.drawable.sym_def_app_icon) }
        }
    }

    fun removeNotificationByKeyOrTitle(key: String, pkg: String, title: String?) {
        handler.post {
            val removed = savedNotifications.removeAll {
                it.key == key || (it.pkg == pkg && !title.isNullOrBlank() && it.title == title)
            }
            if (removed) {
                if (historyContainer.visibility == View.VISIBLE) {
                    if (savedNotifications.isEmpty()) collapseIsland() else showHistoryPanel()
                } else if (!isExpanded) {
                    collapseIsland()
                }
            }
        }
    }

    fun clearMusic() {
        handler.post {
            hasMusic = false
            isMusicPlaying = false
            musicArt = null
            setWaveState(false)
            if (!showingSystemAlert && historyContainer.visibility != View.VISIBLE) collapseIsland()
        }
    }

    private fun expandSingleCard(isMusicCard: Boolean, timeoutMs: Long) {
        handler.removeCallbacks(collapseRunnable)
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(1.05f)))
            addTransition(Fade())
            duration = 320
        }
        TransitionManager.beginDelayedTransition(rootWrapper, transition)

        secondaryBubble.visibility = View.GONE
        tertiaryBubble.visibility = View.GONE
        topRow.visibility = View.VISIBLE
        historyContainer.visibility = View.GONE
        cameraSpacer.visibility = View.GONE
        tvMiniBadge.visibility = View.GONE
        waveContainer.visibility = View.GONE
        textContainer.visibility = View.VISIBLE
        btnAiAssistant.visibility = View.VISIBLE
        dragHandle.visibility = View.VISIBLE

        expandedWaveContainer.visibility = if (isMusicCard) View.VISIBLE else View.GONE
        progressRow.visibility = if (isMusicCard) View.VISIBLE else View.GONE
        mediaControls.visibility = if (isMusicCard) View.VISIBLE else View.GONE

        ivIcon.layoutParams = ivIcon.layoutParams.apply { width = dpToPx(44); height = dpToPx(44) }
        container.setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(8))
        container.layoutParams = (container.layoutParams as LinearLayout.LayoutParams).apply {
            width = dpToPx(352)
            height = LinearLayout.LayoutParams.WRAP_CONTENT
        }

        isExpanded = true
        if (isMusicCard) {
            updateMusicProgressBar()
            setWaveState(isMusicPlaying)
        }
        handler.postDelayed(collapseRunnable, timeoutMs)
    }

    private fun showHistoryPanel() {
        handler.removeCallbacks(collapseRunnable)
        showingSystemAlert = true
        setWaveState(false)
        secondaryBubble.visibility = View.GONE
        tertiaryBubble.visibility = View.GONE

        historyList.removeAllViews()
        for (item in savedNotifications) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpToPx(6), dpToPx(8), dpToPx(6), dpToPx(8))
                setOnClickListener {
                    launchTarget(item.contentIntent, item.pkg)
                    savedNotifications.remove(item)
                    collapseIsland()
                }
            }
            val iconView = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dpToPx(36), dpToPx(36))
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundResource(R.drawable.circle_mask)
                clipToOutline = true
                loadNotifIconInto(item, this)
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dpToPx(10) }
            }
            val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val titleTv = TextView(this).apply {
                text = item.title; setTextColor(Color.WHITE); textSize = 13f; setTypeface(null, Typeface.BOLD)
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val timeTv = TextView(this).apply { text = item.time; setTextColor(Color.parseColor("#888888")); textSize = 11f }
            val bodyTv = TextView(this).apply {
                text = item.text; setTextColor(Color.parseColor("#CCCCCC")); textSize = 12.5f
                maxLines = 4; ellipsize = TextUtils.TruncateAt.END
            }
            headerRow.addView(titleTv); headerRow.addView(timeTv)
            col.addView(headerRow)
            if (item.text.isNotEmpty()) col.addView(bodyTv)
            row.addView(iconView); row.addView(col)
            historyList.addView(row)
        }

        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(1.03f)))
            addTransition(Fade())
            duration = 320
        }
        TransitionManager.beginDelayedTransition(rootWrapper, transition)

        islandView.visibility = View.VISIBLE
        topRow.visibility = View.GONE
        progressRow.visibility = View.GONE
        mediaControls.visibility = View.GONE
        historyContainer.visibility = View.VISIBLE
        dragHandle.visibility = View.VISIBLE

        container.setPadding(dpToPx(14), dpToPx(14), dpToPx(14), dpToPx(10))
        container.layoutParams = (container.layoutParams as LinearLayout.LayoutParams).apply {
            width = dpToPx(356)
            height = LinearLayout.LayoutParams.WRAP_CONTENT
        }

        isExpanded = true
        handler.postDelayed(collapseRunnable, 12000L)
    }

    private fun collapseIsland() {
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(0.9f)))
            addTransition(Fade())
            duration = 280
        }
        TransitionManager.beginDelayedTransition(rootWrapper, transition)

        showingSystemAlert = false
        topRow.visibility = View.VISIBLE
        historyContainer.visibility = View.GONE
        textContainer.visibility = View.GONE
        btnAiAssistant.visibility = View.GONE
        expandedWaveContainer.visibility = View.GONE
        progressRow.visibility = View.GONE
        mediaControls.visibility = View.GONE
        dragHandle.visibility = View.GONE

        ivIcon.layoutParams = ivIcon.layoutParams.apply { width = dpToPx(22); height = dpToPx(22) }
        container.setPadding(dpToPx(10), dpToPx(4), dpToPx(12), dpToPx(4))
        container.layoutParams = (container.layoutParams as LinearLayout.LayoutParams).apply {
            width = LinearLayout.LayoutParams.WRAP_CONTENT
            height = dpToPx(30)
        }

        isExpanded = false
        if (hasMusic) {
            renderMusicData()
            cameraSpacer.visibility = View.VISIBLE
            tvMiniBadge.visibility = View.GONE
            waveContainer.visibility = View.VISIBLE
            updateSatelliteBubbles()
            setWaveState(isMusicPlaying)
        } else if (savedNotifications.isNotEmpty()) {
            val latest = savedNotifications.first()
            ivIcon.imageTintList = null
            loadNotifIconInto(latest, ivIcon)
            tvMiniBadge.text = "${savedNotifications.size}"
            tvMiniBadge.setTextColor(Color.parseColor("#4DA6FF"))
            cameraSpacer.visibility = View.VISIBLE
            waveContainer.visibility = View.GONE
            tvMiniBadge.visibility = View.VISIBLE
            updateSatelliteBubbles()
            islandView.visibility = View.VISIBLE
        } else if (isCameraInUse || isMicInUse) {
            secondaryBubble.visibility = View.GONE
            tertiaryBubble.visibility = View.GONE
            updatePrivacyIndicator()
        } else {
            secondaryBubble.visibility = View.GONE
            tertiaryBubble.visibility = View.GONE
            islandView.visibility = View.GONE
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun startKeepAliveNotification() {
        val channelId = "island_keep_alive"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Servicio Isla Dinamica", NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Isla Dinamica F3 activa")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1001, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(1001, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startKeepAliveNotification()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val restartIntent = Intent(applicationContext, KeepAliveReceiver::class.java).apply {
            action = "com.poco.isladinamica.REVIVE"
        }
        val pi = PendingIntent.getBroadcast(
            applicationContext, 1, restartIntent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 800, pi)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        setWaveState(false)
        try { unregisterReceiver(systemReceiver) } catch (e: Exception) {}
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
