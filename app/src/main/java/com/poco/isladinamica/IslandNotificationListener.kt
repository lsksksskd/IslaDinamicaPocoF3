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

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        updateActiveMedia(controllers)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val component = ComponentName(this, IslandNotificationListener::class.java)
        try {
            mediaSessionManager.addOnActiveSessionsChangedListener(sessionsListener, component)
            updateActiveMedia(mediaSessionManager.getActiveSessions(component))
        } catch (_: Exception) {}
    }

    private fun updateActiveMedia(controllers: List<MediaController>?) {
        val playing = controllers?.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers?.firstOrNull()

        activeController = playing
        if (playing != null) {
            val meta = playing.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Reproduciendo música"
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: playing.packageName
            val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            val isPlaying = playing.playbackState?.state == PlaybackState.STATE_PLAYING

            DynamicIslandService.instance?.showMusic(title, artist, art, isPlaying, playing.packageName)
        } else {
            DynamicIslandService.instance?.clearMusic()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName) return
        val notif = sbn.notification ?: return
        if (notif.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            val component = ComponentName(this, IslandNotificationListener::class.java)
            try {
                updateActiveMedia(mediaSessionManager.getActiveSessions(component))
            } catch (_: Exception) {}
            return
        }

        val title = notif.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return
        val text = notif.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isBlank()) return

        DynamicIslandService.instance?.showNotification(pkg, title, text)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::mediaSessionManager.isInitialized) {
            mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        }
    }
}
