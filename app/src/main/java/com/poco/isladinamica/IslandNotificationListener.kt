package com.poco.isladinamica

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class IslandNotificationListener : NotificationListenerService() {

    companion object {
        var activeController: MediaController? = null
    }

    private lateinit var mediaSessionManager: MediaSessionManager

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
        } catch (_: Exception) {}
    }

    private fun bindBestController(controllers: List<MediaController>?) {
        val chosen = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()

        if (activeController?.sessionToken != chosen?.sessionToken) {
            try { activeController?.unregisterCallback(controllerCallback) } catch (_: Exception) {}
            activeController = chosen
            try { activeController?.registerCallback(controllerCallback) } catch (_: Exception) {}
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
            try {
                bindBestController(mediaSessionManager.getActiveSessions(component))
            } catch (_: Exception) {}
            return
        }

        // Ignorar resúmenes agrupados ("2 mensajes nuevos")
        if ((notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notif.extras
        var title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        var text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: ""

        if (title.isBlank() || title == "[...]") return
        if (text == "[...]") text = ""

        DynamicIslandService.instance?.showNotification(pkg, title, text)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { activeController?.unregisterCallback(controllerCallback) } catch (_: Exception) {}
        if (::mediaSessionManager.isInitialized) {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        }
    }
}
