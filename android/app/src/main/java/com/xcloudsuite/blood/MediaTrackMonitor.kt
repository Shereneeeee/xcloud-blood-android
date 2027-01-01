package com.xcloudsuite.blood

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper

data class ActiveTrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false
) {
    fun hasTrack(): Boolean = title.isNotBlank()
}

/**
 * Play-Protect-safe music monitor: does NOT use notification listener service.
 * Listens to standard music metadata broadcasts (Spotify, Android Music, Samsung, MIUI, etc.)
 * and falls back to AudioManager.isMusicActive for live playing state.
 */
object MediaTrackMonitor {
    @Volatile
    var currentTrack: ActiveTrackInfo = ActiveTrackInfo()
        private set

    private val listeners = mutableSetOf<(ActiveTrackInfo) -> Unit>()
    private var receiverRegistered = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val title = intent.getStringExtra("track")
                ?: intent.getStringExtra("title")
                ?: intent.getStringExtra("track_name")
                ?: currentTrack.title
            val artist = intent.getStringExtra("artist")
                ?: intent.getStringExtra("artist_name")
                ?: currentTrack.artist
            val album = intent.getStringExtra("album")
                ?: intent.getStringExtra("album_name")
                ?: currentTrack.album
            val playing = when {
                intent.hasExtra("playing") -> intent.getBooleanExtra("playing", true)
                intent.hasExtra("isPlaying") -> intent.getBooleanExtra("isPlaying", true)
                else -> isAudioPlaying(context)
            }
            if (title.isNotBlank()) {
                publishTrack(ActiveTrackInfo(title.trim(), artist.trim(), album.trim(), playing))
            } else {
                publishTrack(currentTrack.copy(isPlaying = playing))
            }
        }
    }

    private fun isAudioPlaying(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            am?.isMusicActive == true
        } catch (_: Exception) {
            false
        }
    }

    private fun ensureReceiver(context: Context) {
        if (receiverRegistered) return
        val appCtx = context.applicationContext
        val filter = IntentFilter().apply {
            addAction("com.android.music.metachanged")
            addAction("com.android.music.playstatechanged")
            addAction("com.android.music.playbackcomplete")
            addAction("com.spotify.music.metadatachanged")
            addAction("com.spotify.music.playbackstatechanged")
            addAction("com.samsung.sec.android.MusicPlayer.metachanged")
            addAction("com.htc.music.metachanged")
            addAction("com.miui.player.metachanged")
            addAction("fm.last.android.metachanged")
            addAction("com.amazon.mp3.metachanged")
            addAction("com.apple.android.music.playbackstatechanged")
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                appCtx.registerReceiver(mediaReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appCtx.registerReceiver(mediaReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
        }
    }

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
        mainHandler.post {
            for (cb in snap) {
                try { cb(info) } catch (_: Exception) {}
            }
        }
    }

    fun isPermissionEnabled(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = true

    fun openPermissionSettings(@Suppress("UNUSED_PARAMETER") context: Context) {
        // No special permission required (Play Protect safe).
    }

    fun refreshFromSessions(context: Context) {
        ensureReceiver(context)
        val active = isAudioPlaying(context)
        if (active && !currentTrack.hasTrack()) {
            publishTrack(ActiveTrackInfo(title = "Musik sedang diputar", artist = "Audio aktif di perangkat", isPlaying = true))
        } else if (!active && currentTrack.title == "Musik sedang diputar") {
            publishTrack(ActiveTrackInfo())
        } else if (currentTrack.hasTrack() && currentTrack.isPlaying != active) {
            publishTrack(currentTrack.copy(isPlaying = active))
        }
    }
}
