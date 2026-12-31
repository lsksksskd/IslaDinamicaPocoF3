package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.PendingIntent
import android.app.NotificationManager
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
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
    val key: String? = null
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
    private lateinit var topRow: LinearLayout
    private lateinit var cameraSpacer: View
    private lateinit var tvMiniBadge: TextView
    private lateinit var waveContainer: LinearLayout
    private lateinit var expandedWaveContainer: LinearLayout
    private lateinit var textContainer: LinearLayout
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
    private var wasCharging = false
    private var lastRingerMode = -1

    private val collapseRunnable = Runnable { collapseIsland() }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val pct = (level * 100) / scale
                    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL

                    if (isCharging && !wasCharging) {
                        showSystemEvent(
                            iconRes = android.R.drawable.ic_lock_idle_charging,
                            title = if (pct >= 100) "Batería completa" else "Cargando POCO F3",
                            subtitle = "Nivel actual: $pct%",
                            badge = "$pct%",
                            accentColor = Color.parseColor("#30D158")
                        )
                    } else if (!isCharging && pct == 20 && wasCharging) {
                        showSystemEvent(
                            iconRes = android.R.drawable.ic_dialog_alert,
                            title = "Batería baja",
                            subtitle = "Queda $pct% de batería",
                            badge = "$pct%",
                            accentColor = Color.parseColor("#FF9F0A")
                        )
                    }
                    wasCharging = isCharging
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val mode = am.ringerMode
                    if (lastRingerMode != -1 && mode != lastRingerMode) {
                        when (mode) {
                            AudioManager.RINGER_MODE_SILENT -> showSystemEvent(
                                android.R.drawable.ic_lock_silent_mode,
                                "Modo Silencio",
                                "Notificaciones silenciadas",
                                "Silencio",
                                Color.parseColor("#FF453A")
                            )
                            AudioManager.RINGER_MODE_VIBRATE -> showSystemEvent(
                                android.R.drawable.ic_lock_silent_mode,
                                "Modo Vibración",
                                "Vibración activada",
                                "Vibrar",
                                Color.parseColor("#FF9F0A")
                            )
                            AudioManager.RINGER_MODE_NORMAL -> showSystemEvent(
                                android.R.drawable.ic_lock_silent_mode_off,
                                "Modo Timbre",
                                "Sonido activado",
                                "Sonido",
                                Color.parseColor("#FFFFFF")
                            )
                        }
                    }
                    lastRingerMode = mode
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                    }
                    val devName = try { device?.name ?: "Dispositivo Bluetooth" } catch (_: SecurityException) { "Audífonos Bluetooth" }
                    showSystemEvent(
                        android.R.drawable.stat_sys_data_bluetooth,
                        devName,
                        "Conectado por Bluetooth",
                        "BT",
                        Color.parseColor("#0A84FF")
                    )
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
        topRow = islandView.findViewById(R.id.topRow)
        cameraSpacer = islandView.findViewById(R.id.cameraSpacer)
        tvMiniBadge = islandView.findViewById(R.id.tvMiniBadge)
        waveContainer = islandView.findViewById(R.id.waveContainer)
        expandedWaveContainer = islandView.findViewById(R.id.expandedWaveContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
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
            islandView.findViewById(R.id.bar1),
            islandView.findViewById(R.id.bar2),
            islandView.findViewById(R.id.bar3),
            islandView.findViewById(R.id.bar4),
            islandView.findViewById(R.id.bar5),
            islandView.findViewById(R.id.bar6)
        )
        expandedBars = listOf(
            islandView.findViewById(R.id.ebar1),
            islandView.findViewById(R.id.ebar2),
            islandView.findViewById(R.id.ebar3),
            islandView.findViewById(R.id.ebar4),
            islandView.findViewById(R.id.ebar5)
        )

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        val savedY = prefs.getInt("pos_y", 22)

        windowParams = WindowManager.LayoutParams(
            dpToPx(368),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = savedY
        }

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - touchStartY
                    if (deltaY > 38) handleSwipeDown()
                    else if (deltaY < -35) collapseIsland()
                    else if (abs(deltaY) < 20) handleTap()
                    true
                }
                else -> false
            }
        }

        secondaryBubble.setOnClickListener { if (savedNotifications.isNotEmpty()) showHistoryPanel() }
        btnClearHistory.setOnClickListener { savedNotifications.clear(); collapseIsland() }
        btnPrev.setOnClickListener { IslandNotificationListener.activeController?.transportControls?.skipToPrevious() }
        btnPlayPause.setOnClickListener {
            val ctrl = IslandNotificationListener.activeController ?: return@setOnClickListener
            if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) ctrl.transportControls.pause()
            else ctrl.transportControls.play()
        }
        btnNext.setOnClickListener { IslandNotificationListener.activeController?.transportControls?.skipToNext() }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        registerReceiver(systemReceiver, filter)

        startKeepAliveNotification()
        islandView.visibility = View.GONE
        windowManager.addView(islandView, windowParams)
    }

    fun updateVerticalPosition(newY: Int) {
        if (::windowParams.isInitialized && ::islandView.isInitialized) {
            windowParams.y = newY
            windowManager.updateViewLayout(islandView, windowParams)
        }
    }

    private fun updateMusicProgressBar() {
        val ctrl = IslandNotificationListener.activeController ?: return
        val duration = ctrl.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val state = ctrl.playbackState ?: return
        if (duration <= 0L) {
            progressRow.visibility = View.GONE
            return
        }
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

    private fun showSystemEvent(iconRes: Int, title: String, subtitle: String, badge: String, accentColor: Int) {
        handler.post {
            showingSystemAlert = true
            setWaveState(false)
            islandView.visibility = View.VISIBLE
            secondaryBubble.visibility = View.GONE
            activeClickPkg = null
            ivIcon.setImageDrawable(null)
            ivIcon.setImageResource(iconRes)
            ivIcon.imageTintList = ColorStateList.valueOf(accentColor)
            tvTitle.text = title
            tvText.text = subtitle
            tvMiniBadge.text = badge
            tvMiniBadge.setTextColor(accentColor)
            expandSingleCard(isMusicCard = false, timeoutMs = 3200L)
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
        if (historyContainer.visibility == View.VISIBLE) collapseIsland()
        else if (isExpanded) {
            launchTarget(activePendingIntent, activeClickPkg)
            activeNotifKey?.let { k -> savedNotifications.removeAll { it.key == k } }
            activeNotifKey = null
            collapseIsland()
        } else if (hasMusic) {
            renderMusicData()
            expandSingleCard(isMusicCard = true, timeoutMs = 5500L)
        } else if (savedNotifications.isNotEmpty()) showHistoryPanel()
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
            } catch (_: Exception) {}
        }
        val tintList = ColorStateList.valueOf(accentColor)
        miniBars.forEach { it.backgroundTintList = tintList }
        expandedBars.forEach { it.backgroundTintList = tintList }
    }

    private fun launchTarget(pi: PendingIntent?, pkg: String?) {
        if (pi != null) {
            try { pi.send(); return } catch (_: Exception) {}
        }
        pkg?.let { p -> packageManager.getLaunchIntentForPackage(p)?.let { startActivity(it) } }
    }

    private fun renderMusicData() {
        showingSystemAlert = false
        activeClickPkg = musicPkg
        activePendingIntent = IslandNotificationListener.activeController?.sessionActivity
        ivIcon.imageTintList = null
        if (musicArt != null) ivIcon.setImageBitmap(musicArt)
        else if (musicPkg != null) {
            try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(musicPkg!!)) } catch (_: Exception) {}
        }
        updateWaveColorFromBitmap(musicArt)
        tvTitle.text = musicTitle
        tvText.text = musicArtist
        btnPlayPause.setImageResource(
            if (isMusicPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    fun showNotification(pkg: String, title: String, text: String, avatar: Bitmap? = null, contentIntent: PendingIntent? = null, key: String? = null) {
        handler.post {
            val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            if (savedNotifications.firstOrNull()?.let { it.title == title && it.text == text } != true) {
                savedNotifications.add(0, SavedNotif(pkg, title, text, avatar, now, contentIntent))
                if (savedNotifications.size > 12) savedNotifications.removeAt(savedNotifications.lastIndex)
            }
            if (historyContainer.visibility == View.VISIBLE) {
                showHistoryPanel()
                return@post
            }
            showingSystemAlert = true
            setWaveState(false)
            islandView.visibility = View.VISIBLE
            secondaryBubble.visibility = View.GONE
            activeClickPkg = pkg
            activePendingIntent = contentIntent
            activeNotifKey = key
            ivIcon.imageTintList = null
            ivIcon.setImageDrawable(null)
            if (avatar != null) ivIcon.setImageBitmap(avatar)
            else {
                try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg)) }
                catch (_: Exception) { ivIcon.setImageResource(android.R.drawable.sym_def_app_icon) }
            }
            tvTitle.text = title
            tvText.text = text
            expandSingleCard(isMusicCard = false, timeoutMs = 4500L)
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
                updateSecondaryBubble()
            }
            setWaveState(isPlaying)
        }
    }

    private fun updateSecondaryBubble() {
        if (hasMusic && savedNotifications.isNotEmpty() && !isExpanded) {
            val latest = savedNotifications.first()
            ivSecondaryIcon.setImageDrawable(null)
            if (latest.avatar != null) ivSecondaryIcon.setImageBitmap(latest.avatar)
            else {
                try { ivSecondaryIcon.setImageDrawable(packageManager.getApplicationIcon(latest.pkg)) } catch (_: Exception) {}
            }
            secondaryBubble.visibility = View.VISIBLE
        } else {
            secondaryBubble.visibility = View.GONE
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
        topRow.visibility = View.VISIBLE
        historyContainer.visibility = View.GONE
        cameraSpacer.visibility = View.GONE
        tvMiniBadge.visibility = View.GONE
        waveContainer.visibility = View.GONE
        textContainer.visibility = View.VISIBLE
        dragHandle.visibility = View.VISIBLE

        expandedWaveContainer.visibility = if (isMusicCard) View.VISIBLE else View.GONE
        progressRow.visibility = if (isMusicCard) View.VISIBLE else View.GONE
        mediaControls.visibility = if (isMusicCard) View.VISIBLE else View.GONE

        ivIcon.layoutParams = ivIcon.layoutParams.apply { width = dpToPx(44); height = dpToPx(44) }
        container.setPadding(dpToPx(14), dpToPx(12), dpToPx(16), dpToPx(8))
        container.layoutParams = (container.layoutParams as LinearLayout.LayoutParams).apply {
            width = dpToPx(348)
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
                if (item.avatar != null) setImageBitmap(item.avatar)
                else {
                    try { setImageDrawable(packageManager.getApplicationIcon(item.pkg)) }
                    catch (_: Exception) { setImageResource(android.R.drawable.sym_def_app_icon) }
                }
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
            updateSecondaryBubble()
            setWaveState(isMusicPlaying)
        } else if (savedNotifications.isNotEmpty()) {
            secondaryBubble.visibility = View.GONE
            val latest = savedNotifications.first()
            ivIcon.imageTintList = null
            ivIcon.setImageDrawable(null)
            if (latest.avatar != null) ivIcon.setImageBitmap(latest.avatar)
            else {
                try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(latest.pkg)) } catch (_: Exception) {}
            }
            tvMiniBadge.text = "${savedNotifications.size}"
            tvMiniBadge.setTextColor(Color.parseColor("#4DA6FF"))
            cameraSpacer.visibility = View.VISIBLE
            waveContainer.visibility = View.GONE
            tvMiniBadge.visibility = View.VISIBLE
            islandView.visibility = View.VISIBLE
        } else {
            secondaryBubble.visibility = View.GONE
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

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        setWaveState(false)
        try { unregisterReceiver(systemReceiver) } catch (_: Exception) {}
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
