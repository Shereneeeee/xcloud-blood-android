package com.xcloudsuite.blood

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper

data class ActiveTrackInfo(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false,
    val coverArt: Bitmap? = null
) {
    fun hasTrack(): Boolean = title.isNotBlank()
}

/**
 * Play-Protect-safe music monitor: does NOT use any notification listener permission.
 * Reads metadata & optional artwork from standard music broadcasts (Spotify, Android Music,
 * Samsung, MIUI, Last.fm, Amazon, Apple Music) and falls back to AudioManager.isMusicActive.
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
            val art = extractArtwork(context, intent) ?: if (title == currentTrack.title) currentTrack.coverArt else null
            if (title.isNotBlank()) {
                publishTrack(ActiveTrackInfo(title.trim(), artist.trim(), album.trim(), playing, art))
            } else {
                publishTrack(currentTrack.copy(isPlaying = playing, coverArt = art))
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractArtwork(context: Context?, intent: Intent): Bitmap? {
        try {
            val b = intent.getParcelableExtra<Bitmap>("artwork")
                ?: intent.getParcelableExtra<Bitmap>("album_art")
                ?: intent.getParcelableExtra<Bitmap>("bitmap")
                ?: intent.getParcelableExtra<Bitmap>("cover")
            if (b != null) return b
            val uriStr = intent.getStringExtra("artUri")
                ?: intent.getStringExtra("album_art_uri")
                ?: intent.getStringExtra("artwork_uri")
            if (!uriStr.isNullOrBlank() && context != null) {
                val u = Uri.parse(uriStr)
                context.contentResolver.openInputStream(u)?.use { input ->
                    return BitmapFactory.decodeStream(input)
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun isAudioPlaying(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            if (am.isMusicActive) return true
            if (Build.VERSION.SDK_INT >= 26) {
                am.activePlaybackConfigurations.any { cfg ->
                    val usage = cfg.audioAttributes?.usage
                    usage == android.media.AudioAttributes.USAGE_MEDIA ||
                        usage == android.media.AudioAttributes.USAGE_GAME
                }
            } else {
                false
            }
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
            addAction("com.maxmpz.audioplayer.TRACK_CHANGED")
            addAction("com.maxmpz.audioplayer.STATUS_CHANGED")
            addAction("in.krosbits.musicolet.metachanged")
            addAction("com.piyush.music.metachanged")
            addAction("com.sonyericsson.music.metachanged")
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
            publishTrack(ActiveTrackInfo(title = "Musik sedang diputar", artist = "Audio perangkat aktif", isPlaying = true))
        } else if (!active && currentTrack.title == "Musik sedang diputar") {
            publishTrack(ActiveTrackInfo())
        } else if (currentTrack.hasTrack() && currentTrack.isPlaying != active) {
            publishTrack(currentTrack.copy(isPlaying = active))
        }
    }
}
