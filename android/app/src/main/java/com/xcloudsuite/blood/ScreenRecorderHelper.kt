package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.MediaStore
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct Cloud Stream Recorder (ala OpenNOW).
 * - Video: langsung dari WebRTC remoteVideoTrack (VideoSink -> MediaCodec H.264),
 *   TANPA VirtualDisplay, TANPA overlay tombol sentuh/HUD/notifikasi.
 * - Audio: internal AudioPlaybackCaptureConfiguration yang difilter khusus
 *   untuk UID aplikasi ini (Process.myUid() + USAGE_MEDIA) -> MediaCodec AAC-LC.
 * - Output: 1 file MP4 tersinkronisasi di Movies/xCloudSuite.
 */
object ScreenRecorderHelper {
    const val REQ_AUDIO_CAPTURE = 4106
    const val REQ_RECORD_AUDIO_PERM = 4107

    @Volatile
    var isRecording: Boolean = false
        private set

    @Volatile
    var startedAtMs: Long = 0L
        private set

    private const val AUDIO_SAMPLE_RATE = 48_000
    private const val AUDIO_CHANNELS = 2
    private const val AUDIO_BITRATE = 128_000

    private val stopping = AtomicBoolean(false)
    private val encoderBusy = AtomicBoolean(false)
    private val muxerLock = Any()

    private var activeVideoTrack: VideoTrack? = null
    private var activeSink: VideoSink? = null
    private var encodeThread: HandlerThread? = null
    private var encodeHandler: Handler? = null
    private var audioThread: Thread? = null

    private var mediaProjection: MediaProjection? = null
    private var audioRecord: AudioRecord? = null
    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var outputPfd: ParcelFileDescriptor? = null

    private var videoFormat: MediaFormat? = null
    private var audioFormat: MediaFormat? = null
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    private var expectAudio: Boolean = false
    private var muxerStarted: Boolean = false

    private var encWidth: Int = 0
    private var encHeight: Int = 0
    private var targetFps: Int = 60
    private var bitrateBps: Int = 12_000_000
    private var currentLabel: String = ""
    private var startMonoNs: Long = 0L
    private var lastFrameNs: Long = 0L
    private var frameIntervalNs: Long = 16_666_666L
    private var appContext: Context? = null

    private val videoBufInfo = MediaCodec.BufferInfo()
    private val audioBufInfo = MediaCodec.BufferInfo()

    fun requestAudioCapturePermission(activity: Activity) {
        if (Build.VERSION.SDK_INT < 29) return
        try {
            val mgr = activity.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return
            @Suppress("DEPRECATION")
            activity.startActivityForResult(mgr.createScreenCaptureIntent(), REQ_AUDIO_CAPTURE)
        } catch (e: Exception) {
            AppLogger.w("CloudRecord", "requestAudioCapture error: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun startCloudStream(
        context: Context,
        videoTrack: VideoTrack?,
        fps: Int,
        bitrateMbps: Int,
        gameTitle: String,
        projectionResultCode: Int? = null,
        projectionData: Intent? = null
    ): Boolean {
        if (videoTrack == null) {
            AppLogger.w("CloudRecord", "remoteVideoTrack belum tersedia")
            return false
        }
        stop(context)

        appContext = context.applicationContext
        targetFps = fps.coerceIn(30, 60)
        bitrateBps = bitrateMbps.coerceIn(4, 25) * 1_000_000
        frameIntervalNs = 1_000_000_000L / targetFps.toLong()
        startMonoNs = System.nanoTime()
        lastFrameNs = 0L
        stopping.set(false)
        encoderBusy.set(false)
        videoFormat = null
        audioFormat = null
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false

        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeTitle = gameTitle.replace(Regex("[^A-Za-z0-9]+"), "_").take(22).ifBlank { "xCloud" }
        currentLabel = "${safeTitle}_$ts.mp4"

        // Siapkan AudioPlaybackCapture khusus UID aplikasi ini (tanpa mikrofon & tanpa merekam layar)
        expectAudio = false
        if (Build.VERSION.SDK_INT >= 29 && projectionResultCode != null && projectionData != null) {
            try {
                CloudRecordService.start(context, gameTitle)
                val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                val mp = mgr?.getMediaProjection(projectionResultCode, projectionData)
                if (mp != null) {
                    mediaProjection = mp
                    expectAudio = initAudioCaptureAndEncoder(mp)
                }
            } catch (e: Exception) {
                AppLogger.w("CloudRecord", "audio capture fallback ke video-only: ${e.message}")
                expectAudio = false
                try { CloudRecordService.stop(context) } catch (_: Exception) {}
            }
        }

        val ht = HandlerThread("CloudRecordVideoThread")
        ht.start()
        encodeThread = ht
        encodeHandler = Handler(ht.looper)

        val sink = VideoSink { frame ->
            if (!isRecording || stopping.get()) return@VideoSink
            val nowNs = System.nanoTime()
            if (lastFrameNs != 0L && (nowNs - lastFrameNs) < (frameIntervalNs * 85L / 100L)) {
                return@VideoSink
            }
            if (!encoderBusy.compareAndSet(false, true)) return@VideoSink
            lastFrameNs = nowNs

            val i420 = try {
                frame.buffer.toI420()
            } catch (_: Exception) {
                encoderBusy.set(false)
                return@VideoSink
            }
            if (i420 == null) {
                encoderBusy.set(false)
                return@VideoSink
            }
            val handler = encodeHandler
            if (handler == null || stopping.get()) {
                try { i420.release() } catch (_: Exception) {}
                encoderBusy.set(false)
                return@VideoSink
            }
            val ptsUs = ((nowNs - startMonoNs) / 1000L).coerceAtLeast(0L)
            handler.post {
                try {
                    encodeI420Frame(i420, ptsUs)
                } catch (e: Exception) {
                    AppLogger.e("CloudRecord", "video encode err: ${e.message}")
                } finally {
                    try { i420.release() } catch (_: Exception) {}
                    encoderBusy.set(false)
                }
            }
        }

        return try {
            activeVideoTrack = videoTrack
            activeSink = sink
            isRecording = true
            startedAtMs = System.currentTimeMillis()
            videoTrack.addSink(sink)
            if (expectAudio) {
                startAudioCaptureLoop()
            }
            AppLogger.i(
                "CloudRecord",
                "Recording started: $currentLabel (${targetFps}fps, ${bitrateMbps}Mbps, audio=${if (expectAudio) "ON" else "OFF"})"
            )
            true
        } catch (e: Exception) {
            AppLogger.e("CloudRecord", "start failed: ${e.message}")
            stop(context)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun initAudioCaptureAndEncoder(mp: MediaProjection): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val captureCfg = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUid(Process.myUid())
                .build()

            val af = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(AUDIO_SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val minBuf = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)

            val ar = AudioRecord.Builder()
                .setAudioFormat(af)
                .setBufferSizeInBytes(minBuf * 2)
                .setAudioPlaybackCaptureConfig(captureCfg)
                .build()

            if (ar.state != AudioRecord.STATE_INITIALIZED) {
                ar.release()
                return false
            }

            val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, AUDIO_CHANNELS).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()

            audioRecord = ar
            audioCodec = aCodec
            true
        } catch (e: Exception) {
            AppLogger.w("CloudRecord", "initAudio failed: ${e.message}")
            try { audioRecord?.release() } catch (_: Exception) {}
            audioRecord = null
            try { audioCodec?.stop(); audioCodec?.release() } catch (_: Exception) {}
            audioCodec = null
            false
        }
    }

    private fun startAudioCaptureLoop() {
        val ar = audioRecord ?: return
        val ac = audioCodec ?: return
        val t = Thread({
            val pcmBuf = ByteArray(4096)
            try {
                ar.startRecording()
            } catch (e: Exception) {
                AppLogger.w("CloudRecord", "startRecording err: ${e.message}")
                return@Thread
            }
            while (isRecording && !stopping.get()) {
                val read = try { ar.read(pcmBuf, 0, pcmBuf.size) } catch (_: Exception) { -1 }
                if (read > 0) {
                    val inIdx = try { ac.dequeueInputBuffer(10_000L) } catch (_: Exception) { -1 }
                    if (inIdx >= 0) {
                        val inBuf = ac.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            inBuf.clear()
                            inBuf.put(pcmBuf, 0, read.coerceAtMost(inBuf.capacity()))
                            val ptsUs = ((System.nanoTime() - startMonoNs) / 1000L).coerceAtLeast(0L)
                            ac.queueInputBuffer(inIdx, 0, read.coerceAtMost(inBuf.capacity()), ptsUs, 0)
                        }
                    }
                    drainAudioEncoder(endOfStream = false)
                }
            }
            try {
                val inIdx = ac.dequeueInputBuffer(15_000L)
                if (inIdx >= 0) {
                    val ptsUs = ((System.nanoTime() - startMonoNs) / 1000L).coerceAtLeast(0L)
                    ac.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
                drainAudioEncoder(endOfStream = true)
            } catch (_: Exception) {}
        }, "CloudRecordAudioThread")
        audioThread = t
        t.start()
    }

    private fun ensureMuxerCreated(): MediaMuxer? {
        synchronized(muxerLock) {
            muxer?.let { return it }
            val ctx = appContext ?: return null
            val mx = if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, currentLabel)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/xCloudSuite")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("MediaStore insert gagal")
                val pfd = ctx.contentResolver.openFileDescriptor(uri, "rw")
                    ?: throw IllegalStateException("FileDescriptor gagal")
                outputPfd = pfd
                MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "xCloudSuite")
                if (!dir.exists()) dir.mkdirs()
                MediaMuxer(File(dir, currentLabel).absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            }
            muxer = mx
            return mx
        }
    }

    private fun tryStartMuxerLocked() {
        if (muxerStarted) return
        val mx = muxer ?: return
        val vf = videoFormat ?: return
        if (expectAudio && audioFormat == null) return
        videoTrackIndex = mx.addTrack(vf)
        audioFormat?.let { audioTrackIndex = mx.addTrack(it) }
        mx.start()
        muxerStarted = true
        AppLogger.i("CloudRecord", "Muxer started (audioTrack=$audioTrackIndex)")
    }

    private fun initVideoEncoderIfNeeded(srcW: Int, srcH: Int): Boolean {
        if (videoCodec != null) return true
        val w = ((srcW.coerceAtLeast(16)).coerceAtMost(1920) / 2) * 2
        val h = ((srcH.coerceAtLeast(16)).coerceAtMost(1080) / 2) * 2
        encWidth = w
        encHeight = h

        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val mc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            mc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            mc.start()
            videoCodec = mc
            ensureMuxerCreated()
            true
        } catch (e: Exception) {
            AppLogger.e("CloudRecord", "initVideoEncoder gagal: ${e.message}")
            cleanupResources()
            isRecording = false
            false
        }
    }

    private fun encodeI420Frame(i420: VideoFrame.I420Buffer, ptsUs: Long) {
        if (stopping.get()) return
        if (!initVideoEncoderIfNeeded(i420.width, i420.height)) return
        val mc = videoCodec ?: return

        val inIdx = mc.dequeueInputBuffer(10_000L)
        if (inIdx >= 0) {
            val img = try { mc.getInputImage(inIdx) } catch (_: Exception) { null }
            if (img != null) {
                fillInputImageFromI420(img, i420, encWidth, encHeight)
                val estSize = (encWidth * encHeight * 3) / 2
                mc.queueInputBuffer(inIdx, 0, estSize, ptsUs, 0)
            } else {
                val buf = mc.getInputBuffer(inIdx)
                if (buf != null) {
                    val bytesWritten = fillByteBufferFromI420(buf, i420, encWidth, encHeight)
                    mc.queueInputBuffer(inIdx, 0, bytesWritten, ptsUs, 0)
                } else {
                    mc.queueInputBuffer(inIdx, 0, 0, ptsUs, 0)
                }
            }
        }
        drainVideoEncoder(endOfStream = false)
    }

    private fun fillInputImageFromI420(image: Image, i420: VideoFrame.I420Buffer, width: Int, height: Int) {
        val planes = image.planes
        val yW = minOf(width, i420.width)
        val yH = minOf(height, i420.height)
        copyPlane(i420.dataY, i420.strideY, planes[0].buffer, planes[0].rowStride, planes[0].pixelStride, yW, yH)
        val cW = yW / 2
        val cH = yH / 2
        copyPlane(i420.dataU, i420.strideU, planes[1].buffer, planes[1].rowStride, planes[1].pixelStride, cW, cH)
        copyPlane(i420.dataV, i420.strideV, planes[2].buffer, planes[2].rowStride, planes[2].pixelStride, cW, cH)
    }

    private fun copyPlane(
        src: ByteBuffer, srcStride: Int,
        dst: ByteBuffer, dstRowStride: Int, dstPixelStride: Int,
        w: Int, h: Int
    ) {
        val srcDup = src.duplicate()
        val dstDup = dst.duplicate()
        val maxSrc = srcDup.limit()
        val maxDst = dstDup.limit()
        if (dstPixelStride == 1) {
            val rowBuf = ByteArray(w)
            for (r in 0 until h) {
                val sPos = r * srcStride
                val dPos = r * dstRowStride
                if (sPos + w > maxSrc || dPos + w > maxDst) break
                srcDup.position(sPos)
                srcDup.get(rowBuf, 0, w)
                dstDup.position(dPos)
                dstDup.put(rowBuf, 0, w)
            }
        } else {
            for (r in 0 until h) {
                val sRow = r * srcStride
                val dRow = r * dstRowStride
                for (c in 0 until w) {
                    val sPos = sRow + c
                    val dPos = dRow + c * dstPixelStride
                    if (sPos >= maxSrc || dPos >= maxDst) break
                    dstDup.put(dPos, srcDup.get(sPos))
                }
            }
        }
    }

    private fun fillByteBufferFromI420(dst: ByteBuffer, i420: VideoFrame.I420Buffer, width: Int, height: Int): Int {
        dst.clear()
        val yW = minOf(width, i420.width)
        val yH = minOf(height, i420.height)
        val yRow = ByteArray(yW)
        val srcY = i420.dataY.duplicate()
        for (r in 0 until yH) {
            val sPos = r * i420.strideY
            if (sPos + yW > srcY.limit()) break
            srcY.position(sPos)
            srcY.get(yRow, 0, yW)
            dst.put(yRow, 0, yW)
        }
        val cW = yW / 2
        val cH = yH / 2
        val srcU = i420.dataU.duplicate()
        val srcV = i420.dataV.duplicate()
        for (r in 0 until cH) {
            val uRow = r * i420.strideU
            val vRow = r * i420.strideV
            for (c in 0 until cW) {
                if (uRow + c >= srcU.limit() || vRow + c >= srcV.limit()) break
                dst.put(srcU.get(uRow + c))
                dst.put(srcV.get(vRow + c))
            }
        }
        return dst.position()
    }

    private fun drainVideoEncoder(endOfStream: Boolean) {
        val mc = videoCodec ?: return
        var tries = 0
        while (tries < 60) {
            val outIdx = mc.dequeueOutputBuffer(videoBufInfo, if (endOfStream) 15_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    tries++
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        videoFormat = mc.outputFormat
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = mc.getOutputBuffer(outIdx)
                    if ((videoBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        videoBufInfo.size = 0
                    }
                    synchronized(muxerLock) {
                        val mx = muxer
                        if (outBuf != null && videoBufInfo.size > 0 && muxerStarted && videoTrackIndex >= 0 && mx != null) {
                            outBuf.position(videoBufInfo.offset)
                            outBuf.limit(videoBufInfo.offset + videoBufInfo.size)
                            mx.writeSampleData(videoTrackIndex, outBuf, videoBufInfo)
                        }
                    }
                    mc.releaseOutputBuffer(outIdx, false)
                    if ((videoBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> return
            }
        }
    }

    private fun drainAudioEncoder(endOfStream: Boolean) {
        val ac = audioCodec ?: return
        var tries = 0
        while (tries < 60) {
            val outIdx = ac.dequeueOutputBuffer(audioBufInfo, if (endOfStream) 15_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return
                    tries++
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        audioFormat = ac.outputFormat
                        tryStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    val outBuf = ac.getOutputBuffer(outIdx)
                    if ((audioBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                        audioBufInfo.size = 0
                    }
                    synchronized(muxerLock) {
                        val mx = muxer
                        if (outBuf != null && audioBufInfo.size > 0 && muxerStarted && audioTrackIndex >= 0 && mx != null) {
                            outBuf.position(audioBufInfo.offset)
                            outBuf.limit(audioBufInfo.offset + audioBufInfo.size)
                            mx.writeSampleData(audioTrackIndex, outBuf, audioBufInfo)
                        }
                    }
                    ac.releaseOutputBuffer(outIdx, false)
                    if ((audioBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> return
            }
        }
    }

    fun stop(context: Context): String? {
        if (!isRecording && videoCodec == null && activeSink == null && audioRecord == null) return null
        val savedName = if (isRecording && muxerStarted) currentLabel else null
        isRecording = false
        startedAtMs = 0L
        stopping.set(true)

        val sink = activeSink
        val track = activeVideoTrack
        activeSink = null
        activeVideoTrack = null
        if (sink != null && track != null) {
            try { track.removeSink(sink) } catch (_: Exception) {}
        }

        try { audioThread?.join(1200L) } catch (_: Exception) {}
        audioThread = null

        val handler = encodeHandler
        val ht = encodeThread
        encodeHandler = null
        encodeThread = null

        if (handler != null) {
            val done = CountDownLatch(1)
            handler.post {
                try {
                    val mc = videoCodec
                    if (mc != null && muxerStarted) {
                        val inIdx = mc.dequeueInputBuffer(15_000L)
                        if (inIdx >= 0) {
                            val ptsUs = ((System.nanoTime() - startMonoNs) / 1000L).coerceAtLeast(0L)
                            mc.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        }
                        drainVideoEncoder(endOfStream = true)
                    }
                } catch (_: Exception) {}
                cleanupResources()
                done.countDown()
            }
            try { done.await(1500L, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        } else {
            cleanupResources()
        }

        try { ht?.quitSafely() } catch (_: Exception) {}
        try { CloudRecordService.stop(context) } catch (_: Exception) {}
        return savedName
    }

    private fun cleanupResources() {
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { audioCodec?.stop() } catch (_: Exception) {}
        try { audioCodec?.release() } catch (_: Exception) {}
        audioCodec = null
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        try { videoCodec?.stop() } catch (_: Exception) {}
        try { videoCodec?.release() } catch (_: Exception) {}
        videoCodec = null
        synchronized(muxerLock) {
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            muxer = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
            videoFormat = null
            audioFormat = null
        }
        try { outputPfd?.close() } catch (_: Exception) {}
        outputPfd = null
        encWidth = 0
        encHeight = 0
    }

    fun elapsedLabel(): String {
        if (!isRecording || startedAtMs <= 0L) return "00:00"
        val sec = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L)
    }
}
