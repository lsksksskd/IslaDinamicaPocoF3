package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.OvershootInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class DynamicIslandService : AccessibilityService() {

    companion object {
        var instance: DynamicIslandService? = null
    }

    private lateinit var windowManager: WindowManager
    private lateinit var islandView: View
    private lateinit var container: LinearLayout
    private lateinit var cameraSpacer: View
    private lateinit var waveContainer: LinearLayout
    private lateinit var textContainer: LinearLayout
    private lateinit var mediaControls: LinearLayout
    private lateinit var ivIcon: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView
    private lateinit var btnPrev: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton

    private val waveAnimators = mutableListOf<ObjectAnimator>()
    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var hasMusic = false
    private var isMusicPlaying = false
    private var lastPackageName: String? = null

    private val collapseRunnable = Runnable { collapseIsland() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        islandView = LayoutInflater.from(this).inflate(R.layout.layout_island, null)

        container = islandView.findViewById(R.id.islandContainer)
        cameraSpacer = islandView.findViewById(R.id.cameraSpacer)
        waveContainer = islandView.findViewById(R.id.waveContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
        mediaControls = islandView.findViewById(R.id.mediaControls)
        ivIcon = islandView.findViewById(R.id.ivAppIcon)
        tvTitle = islandView.findViewById(R.id.tvTitle)
        tvText = islandView.findViewById(R.id.tvText)
        btnPrev = islandView.findViewById(R.id.btnPrev)
        btnPlayPause = islandView.findViewById(R.id.btnPlayPause)
        btnNext = islandView.findViewById(R.id.btnNext)

        setupWaveAnimations()

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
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

        container.setOnClickListener {
            if (isExpanded) {
                lastPackageName?.let { pkg ->
                    packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                }
                collapseIsland()
            } else {
                expandIsland(hasMusic)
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

        startKeepAliveNotification()
        islandView.visibility = View.GONE
        windowManager.addView(islandView, params)
    }

    private fun setupWaveAnimations() {
        val bars = listOf<View>(
            islandView.findViewById(R.id.bar1),
            islandView.findViewById(R.id.bar2),
            islandView.findViewById(R.id.bar3),
            islandView.findViewById(R.id.bar4)
        )
        bars.forEachIndexed { index, bar ->
            val anim = ObjectAnimator.ofFloat(bar, "scaleY", 0.35f, 1.15f).apply {
                duration = (320 + index * 90).toLong()
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
            }
            waveAnimators.add(anim)
        }
    }

    private fun setWaveState(playing: Boolean) {
        if (playing) {
            waveAnimators.forEach { if (!it.isStarted) it.start() }
        } else {
            waveAnimators.forEach { it.cancel() }
        }
    }

    fun showNotification(pkg: String, title: String, text: String) {
        handler.post {
            islandView.visibility = View.VISIBLE
            lastPackageName = pkg
            try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg)) } catch (_: Exception) {}
            tvTitle.text = title
            tvText.text = text
            expandIsland(showMedia = false)
        }
    }

    fun showMusic(title: String, artist: String, art: Bitmap?, isPlaying: Boolean, pkg: String) {
        handler.post {
            hasMusic = true
            isMusicPlaying = isPlaying
            lastPackageName = pkg
            islandView.visibility = View.VISIBLE

            if (art != null) {
                ivIcon.setImageBitmap(art)
            } else {
                try { ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg)) } catch (_: Exception) {}
            }

            tvTitle.text = title
            tvText.text = artist
            btnPlayPause.setImageResource(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            if (isExpanded) {
                waveContainer.visibility = View.GONE
                mediaControls.visibility = View.VISIBLE
            } else {
                cameraSpacer.visibility = View.VISIBLE
                waveContainer.visibility = View.VISIBLE
                setWaveState(isPlaying)
            }
        }
    }

    fun clearMusic() {
        handler.post {
            hasMusic = false
            isMusicPlaying = false
            setWaveState(false)
            waveContainer.visibility = View.GONE
            mediaControls.visibility = View.GONE
            if (!isExpanded) islandView.visibility = View.GONE
        }
    }

    private fun expandIsland(showMedia: Boolean) {
        handler.removeCallbacks(collapseRunnable)
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(1.1f)))
            addTransition(Fade())
            duration = 320
        }
        TransitionManager.beginDelayedTransition(container, transition)

        cameraSpacer.visibility = View.GONE
        waveContainer.visibility = View.GONE
        textContainer.visibility = View.VISIBLE
        mediaControls.visibility = if (showMedia) View.VISIBLE else View.GONE

        ivIcon.layoutParams = ivIcon.layoutParams.apply {
            width = dpToPx(42)
            height = dpToPx(42)
        }
        container.setPadding(dpToPx(14), dpToPx(12), dpToPx(16), dpToPx(12))
        container.layoutParams = container.layoutParams.apply {
            width = dpToPx(340)
            height = WindowManager.LayoutParams.WRAP_CONTENT
        }

        isExpanded = true
        handler.postDelayed(collapseRunnable, 4500)
    }

    private fun collapseIsland() {
        val transition = TransitionSet().apply {
            addTransition(ChangeBounds().setInterpolator(OvershootInterpolator(0.9f)))
            addTransition(Fade())
            duration = 280
        }
        TransitionManager.beginDelayedTransition(container, transition)

        textContainer.visibility = View.GONE
        mediaControls.visibility = View.GONE
        ivIcon.layoutParams = ivIcon.layoutParams.apply {
            width = dpToPx(22)
            height = dpToPx(22)
        }
        container.setPadding(dpToPx(10), dpToPx(4), dpToPx(12), dpToPx(4))
        container.layoutParams = container.layoutParams.apply {
            width = WindowManager.LayoutParams.WRAP_CONTENT
            height = dpToPx(30)
        }

        isExpanded = false
        if (hasMusic) {
            cameraSpacer.visibility = View.VISIBLE
            waveContainer.visibility = View.VISIBLE
            setWaveState(isMusicPlaying)
        } else {
    
        startKeepAliveNotification()

        startKeepAliveNotification()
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
                "Servicio Isla Dinámica",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Isla Dinámica F3 activa")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        startForeground(1001, notif)
    }


    private fun startKeepAliveNotification() {
        val channelId = "island_keep_alive"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Servicio Isla Dinámica",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Isla Dinámica F3 activa")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .build()
        startForeground(1001, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        setWaveState(false)
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
