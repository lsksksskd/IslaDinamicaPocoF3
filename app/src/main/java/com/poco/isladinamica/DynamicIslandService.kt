package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.transition.TransitionManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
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
    private lateinit var textContainer: LinearLayout
    private lateinit var mediaControls: LinearLayout
    private lateinit var ivIcon: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView
    private lateinit var tvMiniIndicator: TextView
    private lateinit var btnPrev: ImageButton
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnNext: ImageButton

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var hasMusic = false
    private var lastPackageName: String? = null

    private val collapseRunnable = Runnable { collapseIsland() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        islandView = LayoutInflater.from(this).inflate(R.layout.layout_island, null)

        container = islandView.findViewById(R.id.islandContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
        mediaControls = islandView.findViewById(R.id.mediaControls)
        ivIcon = islandView.findViewById(R.id.ivAppIcon)
        tvTitle = islandView.findViewById(R.id.tvTitle)
        tvText = islandView.findViewById(R.id.tvText)
        tvMiniIndicator = islandView.findViewById(R.id.tvMiniIndicator)
        btnPrev = islandView.findViewById(R.id.btnPrev)
        btnPlayPause = islandView.findViewById(R.id.btnPlayPause)
        btnNext = islandView.findViewById(R.id.btnNext)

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
            y = 26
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
                btnPlayPause.setImageResource(android.R.drawable.ic_media_play)
            } else {
                ctrl.transportControls.play()
                btnPlayPause.setImageResource(android.R.drawable.ic_media_pause)
            }
        }

        btnNext.setOnClickListener {
            IslandNotificationListener.activeController?.transportControls?.skipToNext()
        }

        islandView.visibility = View.GONE
        windowManager.addView(islandView, params)
    }

    fun showNotification(pkg: String, title: String, text: String) {
        handler.post {
            islandView.visibility = View.VISIBLE
            lastPackageName = pkg
            try {
                ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg))
            } catch (_: Exception) {}
            tvTitle.text = title
            tvText.text = text
            expandIsland(showMedia = false)
        }
    }

    fun showMusic(title: String, artist: String, art: Bitmap?, isPlaying: Boolean, pkg: String) {
        handler.post {
            hasMusic = true
            lastPackageName = pkg
            islandView.visibility = View.VISIBLE
            if (art != null) {
                ivIcon.setImageBitmap(art)
            } else {
                try {
                    ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg))
                } catch (_: Exception) {}
            }
            tvTitle.text = title
            tvText.text = artist
            btnPlayPause.setImageResource(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )
            if (isExpanded) {
                mediaControls.visibility = View.VISIBLE
            } else {
                tvMiniIndicator.visibility = View.VISIBLE
            }
        }
    }

    fun clearMusic() {
        handler.post {
            hasMusic = false
            tvMiniIndicator.visibility = View.GONE
            mediaControls.visibility = View.GONE
            if (!isExpanded) islandView.visibility = View.GONE
        }
    }

    private fun expandIsland(showMedia: Boolean) {
        handler.removeCallbacks(collapseRunnable)
        TransitionManager.beginDelayedTransition(container)
        tvMiniIndicator.visibility = View.GONE
        textContainer.visibility = View.VISIBLE
        mediaControls.visibility = if (showMedia) View.VISIBLE else View.GONE
        container.layoutParams = container.layoutParams.apply {
            height = WindowManager.LayoutParams.WRAP_CONTENT
        }
        isExpanded = true
        handler.postDelayed(collapseRunnable, 5000)
    }

    private fun collapseIsland() {
        TransitionManager.beginDelayedTransition(container)
        textContainer.visibility = View.GONE
        mediaControls.visibility = View.GONE
        container.layoutParams = container.layoutParams.apply {
            height = dpToPx(30)
        }
        isExpanded = false
        if (hasMusic) {
            tvMiniIndicator.visibility = View.VISIBLE
        } else {
            islandView.visibility = View.GONE
        }
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
