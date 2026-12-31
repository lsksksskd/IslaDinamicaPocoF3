package com.poco.isladinamica

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.transition.TransitionManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class DynamicIslandService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private lateinit var islandView: View
    private lateinit var container: LinearLayout
    private lateinit var textContainer: LinearLayout
    private lateinit var ivIcon: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var isExpanded = false
    private var lastPackageName: String? = null
    private val collapseRunnable = Runnable { collapseIsland() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        islandView = LayoutInflater.from(this).inflate(R.layout.layout_island, null)

        container = islandView.findViewById(R.id.islandContainer)
        textContainer = islandView.findViewById(R.id.textContainer)
        ivIcon = islandView.findViewById(R.id.ivAppIcon)
        tvTitle = islandView.findViewById(R.id.tvTitle)
        tvText = islandView.findViewById(R.id.tvText)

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
            y = 18
        }

        container.setOnClickListener {
            if (isExpanded) {
                lastPackageName?.let { pkg ->
                    packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                }
                collapseIsland()
            } else if (tvTitle.text.isNotEmpty()) {
                expandIsland()
            }
        }

        windowManager.addView(islandView, params)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            val pkg = event.packageName?.toString() ?: return
            if (pkg == packageName) return

            val notification = event.parcelableData as? Notification ?: return
            val extras = notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

            lastPackageName = pkg
            try {
                ivIcon.setImageDrawable(packageManager.getApplicationIcon(pkg))
            } catch (_: Exception) {
                ivIcon.setImageResource(android.R.drawable.sym_def_app_icon)
            }

            tvTitle.text = title
            tvText.text = text
            expandIsland()
        }
    }

    private fun expandIsland() {
        handler.removeCallbacks(collapseRunnable)
        TransitionManager.beginDelayedTransition(container)
        textContainer.visibility = View.VISIBLE
        container.layoutParams = container.layoutParams.apply { height = dpToPx(58) }
        isExpanded = true
        handler.postDelayed(collapseRunnable, 4500)
    }

    private fun collapseIsland() {
        TransitionManager.beginDelayedTransition(container)
        textContainer.visibility = View.GONE
        container.layoutParams = container.layoutParams.apply { height = dpToPx(34) }
        isExpanded = false
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        if (::islandView.isInitialized) windowManager.removeView(islandView)
    }
}
