package com.xcloudsuite.blood

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class ActiveTrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false
) {
    fun hasTrack(): Boolean = title.isNotBlank()
}

class MediaTrackMonitor : NotificationListenerService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sessionManager: MediaSessionManager? = null
    private var activeController: MediaController? = null

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            pushFromController(activeController)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            pushFromController(activeController)
        }
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        bindBestController(list)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            val sm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            sessionManager = sm
            val cn = ComponentName(this, MediaTrackMonitor::class.java)
            sm.addOnActiveSessionsChangedListener(sessionsListener, cn)
            bindBestController(sm.getActiveSessions(cn))
        } catch (_: Exception) {
        }
    }

    override fun onListenerDisconnected() {
        try {
            activeController?.unregisterCallback(controllerCallback)
            activeController = null
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshFromSessions(this)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshFromSessions(this)
    }

    private fun bindBestController(list: List<MediaController>?) {
        val chosen = list?.firstOrNull {
            val st = it.playbackState?.state
            st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
        } ?: list?.firstOrNull {
            !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        }

        if (activeController?.sessionToken != chosen?.sessionToken) {
            try { activeController?.unregisterCallback(controllerCallback) } catch (_: Exception) {}
            activeController = chosen
            try { activeController?.registerCallback(controllerCallback, mainHandler) } catch (_: Exception) {}
        }
        pushFromController(chosen)
    }

    private fun pushFromController(c: MediaController?) {
        val meta = c?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
            .ifBlank { meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty() }
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            .ifBlank { meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty() }
            .ifBlank { meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).orEmpty() }
        val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        val info = ActiveTrackInfo(title = title.trim(), artist = artist.trim(), album = album.trim(), isPlaying = playing)
        publishTrack(info)
    }

    companion object {
        @Volatile
        var currentTrack: ActiveTrackInfo = ActiveTrackInfo()
            private set

        private val listeners = mutableSetOf<(ActiveTrackInfo) -> Unit>()

        fun addListener(cb: (ActiveTrackInfo) -> Unit) {
            synchronized(listeners) { listeners.add(cb) }
            cb(currentTrack)
        }

        fun removeListener(cb: (ActiveTrackInfo) -> Unit) {
            synchronized(listeners) { listeners.remove(cb) }
        }

        private fun publishTrack(info: ActiveTrackInfo) {
            if (info == currentTrack) return
            currentTrack = info
            val snap = synchronized(listeners) { listeners.toList() }
            Handler(Looper.getMainLooper()).post {
                for (cb in snap) {
                    try { cb(info) } catch (_: Exception) {}
                }
            }
        }

        fun isPermissionEnabled(context: Context): Boolean {
            return try {
                val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                flat.contains(context.packageName)
            } catch (_: Exception) {
                false
            }
        }

        fun openPermissionSettings(context: Context) {
            try {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            } catch (_: Exception) {
            }
        }

        fun refreshFromSessions(context: Context) {
            if (!isPermissionEnabled(context)) return
            try {
                val sm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
                val cn = ComponentName(context, MediaTrackMonitor::class.java)
                val list = sm.getActiveSessions(cn)
                val chosen = list.firstOrNull {
                    val st = it.playbackState?.state
                    st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
                } ?: list.firstOrNull {
                    !it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
                }
                val meta = chosen?.metadata
                val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty()
                    .ifBlank { meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty() }
                val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
                    .ifBlank { meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty() }
                val album = meta?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty()
                val playing = chosen?.playbackState?.state == PlaybackState.STATE_PLAYING
                publishTrack(ActiveTrackInfo(title.trim(), artist.trim(), album.trim(), playing))
            } catch (_: Exception) {
            }
        }
    }
}
