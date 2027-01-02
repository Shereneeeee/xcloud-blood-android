package com.xcloudsuite.blood

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.DisplayMetrics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native screen recorder (MP4 H.264) menggunakan MediaProjection + MediaRecorder.
 * Menyimpan hasil rekaman langsung ke Movies/xCloudSuite tanpa izin berbahaya tambahan.
 */
object ScreenRecorderHelper {
    const val REQ_SCREEN_RECORD = 4105

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var startedAtMs: Long = 0L
        private set

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var currentLabel: String = ""

    fun requestStart(activity: Activity) {
        try {
            val mgr = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return
            @Suppress("DEPRECATION")
            activity.startActivityForResult(mgr.createScreenCaptureIntent(), REQ_SCREEN_RECORD)
        } catch (e: Exception) {
            AppLogger.e("ScreenRecord", "requestStart error: ${e.message}")
        }
    }

    @Suppress("DEPRECATION")
    fun startWithResult(
        activity: Activity,
        resultCode: Int,
        data: Intent,
        targetFps: Int,
        bitrateMbps: Int,
        gameTitle: String
    ): Boolean {
        stop(activity)
        return try {
            val mgr = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return false
            val mp = mgr.getMediaProjection(resultCode, data) ?: return false
            projection = mp

            val dm = DisplayMetrics()
            activity.windowManager.defaultDisplay.getRealMetrics(dm)
            // Keep width/height even for H.264 encoder compatibility
            val rawW = dm.widthPixels.coerceAtMost(1920)
            val rawH = dm.heightPixels.coerceAtMost(1080)
            val width = (rawW / 2) * 2
            val height = (rawH / 2) * 2
            val fps = targetFps.coerceIn(30, 60)
            val bps = (bitrateMbps.coerceIn(4, 25) * 1_000_000)

            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safeTitle = gameTitle.replace(Regex("[^A-Za-z0-9]+"), "_").take(22).ifBlank { "xCloud" }
            val fileName = "${safeTitle}_$ts.mp4"
            currentLabel = fileName

            val mr = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(activity) else MediaRecorder()
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mr.setVideoSize(width, height)
            mr.setVideoFrameRate(fps)
            mr.setVideoEncodingBitRate(bps)

            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/xCloudSuite")
                }
                val uri = activity.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert gagal")
                val pfd = activity.contentResolver.openFileDescriptor(uri, "w")
                    ?: throw IllegalStateException("FileDescriptor gagal")
                mr.setOutputFile(pfd.fileDescriptor)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "xCloudSuite")
                if (!dir.exists()) dir.mkdirs()
                mr.setOutputFile(File(dir, fileName).absolutePath)
            }

            mr.prepare()
            val vd = mp.createVirtualDisplay(
                "xCloudRecord",
                width, height, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                mr.surface, null, null
            )
            virtualDisplay = vd
            recorder = mr
            mr.start()
            isRecording = true
            startedAtMs = System.currentTimeMillis()
            AppLogger.i("ScreenRecord", "Recording started: $fileName (${width}x${height} ${fps}fps ${bitrateMbps}Mbps)")
            true
        } catch (e: Exception) {
            AppLogger.e("ScreenRecord", "start failed: ${e.message}")
            stop(activity)
            false
        }
    }

    fun stop(@Suppress("UNUSED_PARAMETER") context: Context): String? {
        val savedName = if (isRecording) currentLabel else null
        isRecording = false
        startedAtMs = 0L
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        return savedName
    }

    fun elapsedLabel(): String {
        if (!isRecording || startedAtMs <= 0L) return "00:00"
        val sec = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
    }
}
