package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class DynamicIslandService : AccessibilityService() {

    companion object {
        var instance: DynamicIslandService? = null
    }

    private lateinit var windowManager: WindowManager
    private lateinit var islandView: View
    private lateinit var rootWrapper: FrameLayout
    private lateinit var container: LinearLayout
    private lateinit var cameraSpacer: View
    private lateinit var waveContainer: LinearLayout
    private lateinit var expandedWaveContainer: LinearLayout
    private lateinit var textContainer: LinearLayout
    private lateinit var mediaControls: LinearLayout
    private lateinit var dragHandle: View
    private lateinit var ivIcon: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView
    private lateinit var btnPrev: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton

    private lateinit var miniBars: List<View>
    private lateinit var expandedBars: List<View>

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var isSuperExpanded = false
    private var showingNotification = false

    private var hasMusic = false
    private var isMusicPlaying = false
    private var musicTitle = ""
    private var musicArtist = ""
    private var musicArt: Bitmap? = null
    private var musicPkg: String? = null

    private var lastNotifPkg: String? = null
    private var lastNotifTitle = ""
    private var lastNotifText = ""
    private var lastNotifAvatar: Bitmap? = null

    private var activeClickPkg: String? = null
    private var waveTick = 0.0
    private var touchStartY = 0f

    private val collapseRunnable = Runnable { collapseIsland() }

    private val waveLoopRunnable = object : Runnable {
        override fun run() {
            if (isMusicPlaying && !showingNotification && islandView.visibility == View.VISIBLE) {
                waveTick += 0.45
                miniBars.forEachIndexed { i, bar ->
                    val wave = (sin(waveTick + i * 1.1) + 1.0) * 0.35 + Random.nextDouble(0.15, 0.35)
                    bar.scaleY = wave.toFloat().coerceIn(0.22f, 1.05f)
                }
                expandedBars.forEachIndexed { i, bar ->
                    val wave = (sin(waveTick + i * 1.3) + 1.0) * 0.35 + Random.nextDouble(0.15, 0.35)
                    bar.scaleY = wave.toFloat().coerceIn(0.22f, 1.05f)
                }
                handler.postDelayed(this, 95)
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
        cameraSpacer = islandView.findViewById(R.id.cameraSpacer)
        waveContainer = islandView.findViewById(R.id.waveContainer)
        expandedWaveContainer = islandView.findViewById(R.id.expandedWaveContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
        mediaControls = islandView.findViewById(R.id.mediaControls)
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

        val params = WindowManager.LayoutParams(
            dpToPx(364),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 22
        }

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val deltaY = event.rawY - touchStartY
                    if (deltaY > 40) {
                        handleSwipeDown()
                    } else if (deltaY < -35) {
                        collapseIsland()
                    } else if (abs(deltaY) < 20) {
                        handleTap()
                    }
                    true
                }
                else -> false
            }
        }

        btnPrev.setOnClickListener {
            IslandNotificationListener.activeController?.transportControls?.skipToPrevious()
        }

        btnPlayPause.setOnClickListener {
            val ctrl = IslandNotificationListener.activeController ?: return@setOnClickListener
            if (ctrl.playbackState?.state == PlaybackState.STATE_PLAYING) {
                ctrl.transportControls.pause()
            } else {
                ctrl.transportControls.play()
            }
        }

        btnNext.setOnClickListener {
            IslandNotificationListener.activeController?.transportControls?.skipToNext()
        }

        startKeepAliveNotification()
        islandView.visibility = View.GONE
        windowManager.addView(islandView, params)
    }

    private fun handleSwipeDown() {
        if (showingNotification || (!hasMusic && lastNotifTitle.isNotEmpty())) {
            renderLastNotificationData()
            expandIsland(isMusicCard = false, largeMode = true)
        } else if (hasMusic) {
            renderMusicData()
            expandIsland(isMusicCard = true, largeMode = true)
        }
    }

    private fun handleTap() {
        if (isExpanded) {
            activeClickPkg?.let { pkg ->
                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
            }
            collapseIsland()
        } else if (hasMusic) {
            renderMusicData()
            expandIsland(isMusicCard = true, largeMode = false)
        } else if (lastNotifTitle.isNotEmpty()) {
            renderLastNotificationData()
            expandIsland(isMusicCard = false, largeMode = true)
        }
    }

    private fun setWaveState(playing: Boolean) {
        handler.removeCallbacks(waveLoopRunnable)
        if (playing && !showingNotification) {
            handler.post(waveLoopRunnable)
        } else {
            miniBars.forEach { it.scaleY = 0.25f }
            expandedBars.forEach { it.scaleY = 0.25f }
        }
    }

    private fun updateWaveColorFromBitmap(bmp: Bitmap?) {
        var accentColor = Color.parseColor("#1DB954")
        if (bmp != null) {
            try {
                val scaled = Bitmap.createScaledBitmap(bmp, 1, 1, true)
                val pixel = scaled.getPixel(0, 0)
                val hsv = FloatArray(3)
                Color.colorToHSV(pixel, hsv)
                if (hsv[2] < 0.45f) hsv[2] = 0.85f
                if (hsv[1] < 0.35f) hsv[1] = 0.70f
                accentColor = Color.HSVToColor(hsv)
            } catch (_: Exception) {}
        }
        val tintList = ColorStateList.valueOf(accentColor)
        miniBars.forEach { it.backgroundTintList = tintList }
        expandedBars.forEach { it.backgroundTintList = tintList }
    }

    private fun renderMusicData() {
        showingNotification = false
        activeClickPkg = musicPkg
        if (musicArt != null) {
            ivIcon.setImageBitmap(musicArt)
        } else if (musicPkg != null) {
            try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(musicPkg!!)) } catch (_: Exception) {}
        }
        updateWaveColorFromBitmap(musicArt)
        tvTitle.text = musicTitle
        tvText.text = musicArtist
        btnPlayPause.setImageResource(
            if (isMusicPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun renderLastNotificationData() {
        showingNotification = true
        setWaveState(false)
        activeClickPkg = lastNotifPkg
        ivIcon.setImageDrawable(null)
        if (lastNotifAvatar != null) {
            ivIcon.setImageBitmap(lastNotifAvatar)
        } else if (lastNotifPkg != null) {
            try {
                ivIcon.setImageDrawable(packageManager.getApplicationIcon(lastNotifPkg!!))
            } catch (_: Exception) {
                ivIcon.setImageResource(android.R.drawable.sym_def_app_icon)
            }
        }
        tvTitle.text = lastNotifTitle
        tvText.text = lastNotifText
    }

    fun showNotification(pkg: String, title: String, text: String, avatar: Bitmap? = null) {
        handler.post {
            lastNotifPkg = pkg
            lastNotifTitle = title
            lastNotifText = text
            lastNotifAvatar = avatar
            islandView.visibility = View.VISIBLE
            renderLastNotificationData()
            expandIsland(isMusicCard = false, largeMode = false)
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

            if (showingNotification) return@post

            islandView.visibility = View.VISIBLE
            renderMusicData()

            if (isExpanded) {
                waveContainer.visibility = View.GONE
                expandedWaveContainer.visibility = View.VISIBLE
                mediaControls.visibility = View.VISIBLE
            } else {
                cameraSpacer.visibility = View.VISIBLE
                waveContainer.visibility = View.VISIBLE
                expandedWaveContainer.visibility = View.GONE
            }
            setWaveState(isPlaying)
        }
    }

    fun clearMusic() {
        handler.post {
            hasMusic = false
            isMusicPlaying = false
            musicArt = null
            setWaveState(false)
            if (!showingNotification) {
                waveContainer.visibility = View.GONE
                expandedWaveContainer.visibility = View.GONE
                mediaControls.visibility = View.GONE
                if (!isExpanded) islandView.visibility = View.GONE
            }
        }
    }

    private fun expandIsland(isMusicCard: Boolean, largeMode: Boolean) {
        handler.removeCallbacks(collapseRunnable)
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(1.05f)))
            addTransition(Fade())
            duration = 320
        }
        TransitionManager.beginDelayedTransition(rootWrapper, transition)

        cameraSpacer.visibility = View.GONE
        waveContainer.visibility = View.GONE
        textContainer.visibility = View.VISIBLE
        dragHandle.visibility = View.VISIBLE

        expandedWaveContainer.visibility = if (isMusicCard) View.VISIBLE else View.GONE
        mediaControls.visibility = if (isMusicCard) View.VISIBLE else View.GONE

        if (largeMode) {
            tvTitle.textSize = 15f
            tvText.textSize = 13.5f
            tvText.maxLines = 6
            ivIcon.layoutParams = ivIcon.layoutParams.apply {
                width = dpToPx(54)
                height = dpToPx(54)
            }
            container.setPadding(dpToPx(16), dpToPx(16), dpToPx(18), dpToPx(10))
            container.layoutParams = (container.layoutParams as FrameLayout.LayoutParams).apply {
                width = dpToPx(356)
                height = FrameLayout.LayoutParams.WRAP_CONTENT
            }
            isSuperExpanded = true
        } else {
            tvTitle.textSize = 13f
            tvText.textSize = 12f
            tvText.maxLines = 2
            ivIcon.layoutParams = ivIcon.layoutParams.apply {
                width = dpToPx(44)
                height = dpToPx(44)
            }
            container.setPadding(dpToPx(14), dpToPx(12), dpToPx(16), dpToPx(8))
            container.layoutParams = (container.layoutParams as FrameLayout.LayoutParams).apply {
                width = dpToPx(342)
                height = FrameLayout.LayoutParams.WRAP_CONTENT
            }
            isSuperExpanded = false
        }

        isExpanded = true
        if (isMusicCard) setWaveState(isMusicPlaying)
        val timeout = if (largeMode) 10000L else 4500L
        handler.postDelayed(collapseRunnable, timeout)
    }

    private fun collapseIsland() {
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(0.9f)))
            addTransition(Fade())
            duration = 280
        }
        TransitionManager.beginDelayedTransition(rootWrapper, transition)

        showingNotification = false
        isSuperExpanded = false
        textContainer.visibility = View.GONE
        expandedWaveContainer.visibility = View.GONE
        mediaControls.visibility = View.GONE
        dragHandle.visibility = View.GONE

        ivIcon.layoutParams = ivIcon.layoutParams.apply {
            width = dpToPx(22)
            height = dpToPx(22)
        }
        container.setPadding(dpToPx(10), dpToPx(4), dpToPx(12), dpToPx(4))
        container.layoutParams = (container.layoutParams as FrameLayout.LayoutParams).apply {
            width = FrameLayout.LayoutParams.WRAP_CONTENT
            height = dpToPx(30)
        }

        isExpanded = false
        if (hasMusic) {
            renderMusicData()
            cameraSpacer.visibility = View.VISIBLE
            waveContainer.visibility = View.VISIBLE
            setWaveState(isMusicPlaying)
        } else {
            islandView.visibility = View.GONE
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun startKeepAliveNotification() {
        val channelId = "island_keep_alive"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Servicio Isla Dinamica",
                NotificationManager.IMPORTANCE_MIN
            ).apply { setShowBadge(false) }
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
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
