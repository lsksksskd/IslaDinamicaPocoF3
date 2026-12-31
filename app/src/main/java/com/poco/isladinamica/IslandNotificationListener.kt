package com.poco.isladinamica

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationListener : NotificationListenerService() {

    companion object {
        var activeController: MediaController? = null
    }

    private lateinit var mediaSessionManager: MediaSessionManager
    private val selfCanceledKeys = mutableSetOf<String>()

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushMediaUpdate(activeController)
        }
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushMediaUpdate(activeController)
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        bindBestController(controllers)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, IslandNotificationListener::class.java)
        try {
            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, component)
            bindBestController(mediaSessionManager.getActiveSessions(component))
        } catch (e: Exception) {}
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        val chosen = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()

        if (activeController?.sessionToken != chosen?.sessionToken) {
            try { activeController?.unregisterCallback(controllerCallback) } catch (e: Exception) {}
            activeController = chosen
            try { activeController?.registerCallback(controllerCallback) } catch (e: Exception) {}
        }
        pushMediaUpdate(chosen)
    }

    private fun pushMediaUpdate(ctrl: MediaController?) {
        if (ctrl == null) {
            DynamicIslandService.instance?.clearMusic()
            return
        }
        val state = ctrl.playbackState?.state ?: PlaybackState.STATE_NONE
        if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_STOPPED) {
            DynamicIslandService.instance?.clearMusic()
            return
        }

        val meta = ctrl.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: "Música"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: ""
        val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)

        val isPlaying = (state == PlaybackState.STATE_PLAYING)
        DynamicIslandService.instance?.showMusic(title, artist, art, isPlaying, ctrl.packageName)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        val notif = sbn.notification ?: return

        if (notif.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            val component = ComponentName(this, IslandNotificationListener::class.java)
            try { bindBestController(mediaSessionManager.getActiveSessions(component)) } catch (e: Exception) {}
            return
        }

        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notif.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        var text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?: ""

        val cleanTitle = title.replace(" ", "")
        if (title.isBlank() || cleanTitle == "[...]" || cleanTitle == "WhatsApp") return
        if (text.startsWith("Mensajes nuevos en") || text.contains("Buscando mensajes")) return
        if (text == "[...]") text = ""

        val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0
        val category = notif.category ?: ""

        // Detectar Live Activities en segundo plano (Mapas, Llamadas, Temporizadores, Grabación, Transferencias)
        val isLiveActivity = isOngoing ||
                category == Notification.CATEGORY_CALL ||
                category == Notification.CATEGORY_NAVIGATION ||
                category == Notification.CATEGORY_ALARM ||
                category == Notification.CATEGORY_PROGRESS ||
                pkg.contains("maps") || pkg.contains("waze") ||
                pkg.contains("dialer") || pkg.contains("telecom") ||
                pkg.contains("clock") || pkg.contains("deskclock") ||
                pkg.contains("soundrecorder") || pkg.contains("screenrecorder")

        var avatar: Bitmap? = null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val largeIcon = notif.getLargeIcon()
                if (largeIcon != null) {
                    val drawable = largeIcon.loadDrawable(this)
                    if (drawable is android.graphics.drawable.BitmapDrawable) {
                        avatar = drawable.bitmap
                    }
                }
            }
        } catch (e: Exception) {}

        val progress = extras.getInt(Notification.EXTRA_PROGRESS, -1)
        val maxProgress = extras.getInt(Notification.EXTRA_PROGRESS_MAX, -1)
        val progressPct = if (progress >= 0 && maxProgress > 0) (progress * 100) / maxProgress else -1

        DynamicIslandService.instance?.showNotification(
            pkg = pkg,
            title = title,
            text = text,
            avatar = avatar,
            contentIntent = notif.contentIntent,
            key = sbn.key,
            isLiveActivity = isLiveActivity,
            progressPct = progressPct
        )

        val prefs = getSharedPreferences("island_prefs", Context.MODE_PRIVATE)
        if (!isLiveActivity && prefs.getBoolean("hide_system_notifs", true)) {
            try {
                selfCanceledKeys.add(sbn.key)
                cancelNotification(sbn.key)
            } catch (e: Exception) {}
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        if (selfCanceledKeys.remove(key)) return
        val pkg = sbn.packageName ?: return
        val title = sbn.notification?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        DynamicIslandService.instance?.removeNotificationByKeyOrTitle(key, pkg, title)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { activeController?.unregisterCallback(controllerCallback) } catch (e: Exception) {}
        if (::mediaSessionManager.isInitialized) {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        }
    }
}
