package com.xcloudsuite.blood

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import org.webrtc.audio.JavaAudioDeviceModule
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RendererCommon
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

data class StreamStats(
    val fps: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateMbps: Double = 0.0,
    val rttMs: Int = 0,
    val packetLoss: Int = 0,
    val codec: String = "-",
    val totalPacketLoss: Int = 0,
    val lossPercent: Double = 0.0
)

interface StreamStateListener {
    fun onStageChanged(stage: String, detail: String)
    fun onStreamConnected()
    fun onStreamFailed(reason: String)
    fun onStatsUpdated(stats: StreamStats) {}
}

/**
 * Process-level WebRTC singleton to prevent Android NetworkMonitor callback leaks
 * (SIGABRT at jvm.cc:81 after repeatedly creating/disposing PeerConnectionFactory).
 */
object WebRtcEngine {
    private var initialized = false
    var eglBase: EglBase? = null
        private set
    var factory: PeerConnectionFactory? = null
        private set

    // In-memory cache for /v2/titles mapping: "offering|baseHost" -> map(uppercaseKey -> titleId)
    val titleLookupCache = ConcurrentHashMap<String, Map<String, String>>()

    @Synchronized
    fun ensureReady(context: Context): Pair<EglBase, PeerConnectionFactory> {
        val existingEgl = eglBase
        val existingFactory = factory
        if (initialized && existingEgl != null && existingFactory != null) {
            return existingEgl to existingFactory
        }
        val appCtx = context.applicationContext
        if (!initialized) {
            val initOpts = PeerConnectionFactory.InitializationOptions.builder(appCtx)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(initOpts)
            initialized = true
        }
        val egl = existingEgl ?: EglBase.create().also { eglBase = it }
        val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
        val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val audioDeviceModule = JavaAudioDeviceModule.builder(appCtx)
            .setAudioAttributes(audioAttrs)
            .setUseHardwareAcousticEchoCanceler(false)
            .setUseHardwareNoiseSuppressor(false)
            .setUseStereoOutput(true)
            .createAudioDeviceModule()
        val f = existingFactory ?: PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoDecoderFactory(decoderFactory)
            .setVideoEncoderFactory(encoderFactory)
            .createPeerConnectionFactory()
            .also { factory = it }
        audioDeviceModule.release()
        AppLogger.i("WebRtcEngine", "Singleton PeerConnectionFactory ready")
        return egl to f
    }

    @Synchronized
    fun shutdown() {
        try { factory?.dispose() } catch (_: Exception) {}
        factory = null
        try { eglBase?.release() } catch (_: Exception) {}
        eglBase = null
        initialized = false
        titleLookupCache.clear()
        AppLogger.i("WebRtcEngine", "Singleton shut down")
    }
}

/**
 * Hardened native Xbox Cloud Gaming (GSSV v5) WebRTC signaling & rendering client.
 */
class XboxStreamClient(
    private val context: Context,
    private val authState: XboxAuthState,
    private val renderer: SurfaceViewRenderer,
    private val listener: StreamStateListener,
    private val streamSettings: StreamSettings = StreamSettings()
) {
    private val tag = "XboxStreamClient"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(false)
    private val sdpPosted = AtomicBoolean(false)
    private val handshakeSent = AtomicBoolean(false)
    private val handshakeDone = AtomicBoolean(false)
    private val firstFrameSeen = AtomicBoolean(false)
    private val connectedNotified = AtomicBoolean(false)
    private val inputSequence = AtomicInteger(0)
    private val keepAliveFailures = AtomicInteger(0)

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null

    private var chatChannel: DataChannel? = null
    private var controlChannel: DataChannel? = null
    private var inputChannel: DataChannel? = null
    private var messageChannel: DataChannel? = null

    private var activeOffering: String = authState.offeringId.ifBlank { "xgpuweb" }
    private var activeGsToken: String = authState.gsToken
    private var baseHost: String = resolveBaseHost(authState.regionBaseUri, authState.activeRegion)
    private var sessionPath: String = ""
    private var keepAliveRunnable: Runnable? = null
    private var handshakeTimeoutRunnable: Runnable? = null
    private var iceFlushRunnable: Runnable? = null
    private var serverIceServers = mutableListOf<PeerConnection.IceServer>()

    private val pendingLocalCandidates = mutableListOf<JSONObject>()
    private var iceFlushScheduled = false

    private fun resolveBaseHost(savedUri: String, regionName: String): String {
        val rawOverride = streamSettings.serverHostOverride.trim().lowercase()
        if (rawOverride.isNotBlank()) {
            val mapped = when (rawOverride) {
                "kor" -> "ckr"
                "jpn" -> "ejp"
                "aue" -> "eau"
                else -> rawOverride
            }
            return "https://$mapped.core.gssv-play-prod.xboxlive.com"
        }
        val raw = savedUri.trim().trimEnd('/')
        if (raw.startsWith("https://") && raw.contains(".gssv-play-prod.xboxlive.com")) {
            return raw
        }
        val regionKey = regionName.uppercase().replace(" ", "")
        val sub = when {
            regionKey.contains("SOUTHINDIA") -> "sia"
            regionKey.contains("INDIA") || regionKey.contains("SOUTHEAST") || regionKey.contains("SINGAPORE") || regionKey.contains("ASIA") -> "sia"
            regionKey.contains("KOREA") -> "ckr"
            regionKey.contains("JAPAN") -> "ejp"
            regionKey.contains("AUSTRALIASOUTHEAST") -> "seau"
            regionKey.contains("AUSTRALIA") -> "eau"
            regionKey.contains("MEXICO") -> "mxc"
            regionKey.contains("WESTUS2") -> "wus2"
            regionKey.contains("WESTUS") -> "wus"
            regionKey.contains("EASTUS2") -> "eus2"
            regionKey.contains("EASTUS") -> "eus"
            regionKey.contains("NORTHCENTRAL") -> "ncus"
            regionKey.contains("SOUTHCENTRAL") -> "scus"
            regionKey.contains("WESTERNEUROPE") -> "weu"
            regionKey.contains("NORTHEUROPE") -> "neu"
            regionKey.contains("UK") -> "uks"
            regionKey.contains("BRAZIL") -> "brs"
            else -> "ejp"
        }
        return "https://$sub.core.gssv-play-prod.xboxlive.com"
    }

    private fun buildDeviceInfoHeader(): String {
        val json = streamSettings.deviceInfoJson()
        AppLogger.i(tag, "X-MS-Device-Info active: spoof=${streamSettings.spoofMode} os=${streamSettings.osNameForSession()} res=${streamSettings.targetResolution}")
        return json
    }

    private fun configureGameAudio() {
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.mode = AudioManager.MODE_NORMAL
            am.isSpeakerphoneOn = true
        } catch (e: Exception) {
            AppLogger.w(tag, "AudioManager setup warn: ${e.message}")
        }
    }

    fun start(productIdOrTitleId: String, preferF2p: Boolean = false, gameTitle: String = "") {
        stopped.set(false)
        sdpPosted.set(false)
        handshakeSent.set(false)
        handshakeDone.set(false)
        firstFrameSeen.set(false)
        connectedNotified.set(false)
        keepAliveFailures.set(0)
        serverIceServers.clear()

        configureGameAudio()
        val (egl, f) = WebRtcEngine.ensureReady(context)
        factory = f

        try {
            StreamEnhanceGlDrawer.applySettings(streamSettings.upscaleMode, streamSettings.sharpnessPercent)
            renderer.init(egl.eglBaseContext, object : RendererCommon.RendererEvents {
                override fun onFirstFrameRendered() {
                    if (firstFrameSeen.compareAndSet(false, true)) {
                        AppLogger.i(tag, "First video frame rendered!")
                        emitStage("PLAYING", "Video aktif • $activeOffering")
                        notifyConnectedOnce()
                    }
                }
                override fun onFrameResolutionChanged(videoWidth: Int, videoHeight: Int, rotation: Int) {
                    AppLogger.i(tag, "Video resolution: ${videoWidth}x${videoHeight} rot=$rotation")
                }
            }, org.webrtc.EglBase.CONFIG_PLAIN, StreamEnhanceGlDrawer())
            renderer.setEnableHardwareScaler(true)
            renderer.setMirror(false)
        } catch (e: Exception) {
            AppLogger.w(tag, "Renderer init warn: ${e.message}")
        }

        val candidates = buildOfferingCandidates(preferF2p)
        val first = candidates.first()
        activeOffering = first.offering
        activeGsToken = first.gsToken
        baseHost = first.baseHost

        emitStage("SESSION", "Menyiapkan sesi $productIdOrTitleId ($activeOffering)...")
        thread {
            try {
                // 0. Resolve Store productId -> GSSV titleId across cached/live /v2/titles
                var resolvedTitleId = ""
                for (cand in candidates) {
                    if (stopped.get()) return@thread
                    activeOffering = cand.offering
                    activeGsToken = cand.gsToken
                    baseHost = cand.baseHost
                    val found = lookupGssvTitleId(productIdOrTitleId, cand.offering, cand.baseHost, cand.gsToken, gameTitle)
                    if (found != null) {
                        resolvedTitleId = found
                        AppLogger.i(tag, "Matched $productIdOrTitleId -> $resolvedTitleId in offering=${cand.offering} @ ${cand.baseHost}")
                        break
                    }
                }
                if (resolvedTitleId.isBlank()) {
                    activeOffering = first.offering
                    activeGsToken = first.gsToken
                    baseHost = first.baseHost
                    resolvedTitleId = productIdOrTitleId
                    AppLogger.w(tag, "Title $productIdOrTitleId not matched in any offering; trying direct launch on $activeOffering")
                }

                val clientSessionId = UUID.randomUUID().toString()
                val tzOffsetMin = -(TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000)
                val fallbackRegions = JSONArray()
                for (r in authState.regions) {
                    if (!r.equals(authState.activeRegion, ignoreCase = true) && fallbackRegions.length() < 4) {
                        fallbackRegions.put(r)
                    }
                }

                val hostLabel = baseHost.removePrefix("https://")
                AppLogger.i(tag, "Launching sessionId=$clientSessionId offering=$activeOffering title=$resolvedTitleId host=$hostLabel")
                emitStage("SESSION", "$activeOffering • $resolvedTitleId @ $hostLabel")

                // 1. POST /v5/sessions/cloud/play
                val startBody = JSONObject().apply {
                    put("titleId", resolvedTitleId)
                    put("systemUpdateGroup", "")
                    put("clientSessionId", clientSessionId)
                    put("settings", JSONObject().apply {
                        put("nanoVersion", "V3;WebrtcTransport.dll")
                        put("enableTextToSpeech", false)
                        put("highContrast", 0)
                        put("locale", "en-US")
                        put("useIceConnection", false)
                        put("timezoneOffsetMinutes", tzOffsetMin)
                        put("sdkType", "web")
                        put("osName", streamSettings.osNameForSession())
                        if (streamSettings.isTizenSpoof()) {
                            put("deviceModel", "SMART-TV-2022")
                            put("firmwareVersion", "2020")
                        } else if (streamSettings.spoofMode == "xbox_one") {
                            put("deviceModel", "Xbox One")
                        }
                    })
                    put("serverId", "")
                    put("fallbackRegionNames", fallbackRegions)
                }
                val startRes = httpJson(
                    method = "POST",
                    urlStr = "$baseHost/v5/sessions/cloud/play",
                    body = startBody,
                    extraHeaders = mapOf("X-MS-Device-Info" to buildDeviceInfoHeader())
                )
                AppLogger.i(tag, "sessions/cloud/play resp: ${startRes.toString().take(200)}")
                sessionPath = startRes.optString("sessionPath").trimStart('/')
                if (sessionPath.isBlank()) {
                    val sid = startRes.optString("sessionId")
                    if (sid.isNotBlank()) sessionPath = "v5/sessions/cloud/$sid"
                }
                if (sessionPath.isBlank()) {
                    fail("Response sessions/cloud/play tanpa sessionPath: ${startRes.toString().take(160)}")
                    return@thread
                }
                AppLogger.i(tag, "Session created: $sessionPath ($activeOffering @ $hostLabel)")
                emitStage("PROVISIONING", "Sesi dibuat • menunggu server siap...")

                // 2. State-based /state polling (WaitingForResources up to 30 minutes)
                val maxWaitMs = 30 * 60 * 1000L
                val pollStart = System.currentTimeMillis()
                var ready = false
                var connectSent = false
                var attempt = 0
                while (!stopped.get()) {
                    attempt++
                    val elapsedMs = System.currentTimeMillis() - pollStart
                    if (elapsedMs > maxWaitMs) {
                        fail("Timeout antrean server (melebihi 30 menit)")
                        return@thread
                    }
                    val stRes = try {
                        httpJson("GET", "$baseHost/$sessionPath/state", null, retryOnTransient = true)
                    } catch (e: Exception) {
                        val m = e.message.orEmpty()
                        if (m.contains("HTTP 404")) {
                            fail("Sesi berakhir di server saat antre (session expired)")
                            return@thread
                        }
                        throw e
                    }
                    val state = stRes.optString("state", "Unknown")
                    val errDetails = stRes.optJSONObject("errorDetails")
                    val errCode = errDetails?.opt("code")
                    val hasRealError = errCode != null && errCode != JSONObject.NULL &&
                        errCode.toString().isNotBlank() && errCode.toString() != "0"

                    AppLogger.d(tag, "Poll #$attempt state=$state elapsed=${elapsedMs / 1000}s")
                    when {
                        state.equals("Provisioned", true) -> {
                            ready = true
                            break
                        }
                        state.equals("ReadyToConnect", true) -> {
                            if (!connectSent) {
                                connectSent = true
                                emitStage("PROVISIONING", "Mengirim /connect • menunggu Provisioned...")
                                try {
                                    val connectToken = authState.transferToken.ifBlank { authState.oauthToken.ifBlank { activeGsToken } }
                                    AppLogger.i(tag, "/connect using ${if (authState.transferToken.isNotBlank()) "TRANSFER_TOKEN" else "FALLBACK_OAUTH"} (len=${connectToken.length})")
                                    val connBody = JSONObject().apply {
                                        put("userToken", connectToken)
                                    }
                                    val connRes = httpJson("POST", "$baseHost/$sessionPath/connect", connBody, retryOnTransient = true)
                                    AppLogger.i(tag, "/connect OK: ${connRes.toString().take(160)}")
                                } catch (e: Exception) {
                                    AppLogger.w(tag, "/connect warn: ${e.message}")
                                }
                            } else {
                                emitStage("PROVISIONING", "Menunggu server menjadi Provisioned... #$attempt")
                            }
                            Thread.sleep(1500L)
                        }
                        state.equals("Failed", true) || hasRealError -> {
                            val msg = errDetails?.optString("message").orEmpty()
                            fail("Server provisioning gagal (${errCode ?: state}): ${msg.take(260).ifBlank { stRes.toString().take(140) }}")
                            return@thread
                        }
                        state.equals("WaitingForResources", true) -> {
                            val waitSec = extractWaitSeconds(stRes)
                            val detail = if (waitSec > 0) "Antrean server: ~${waitSec}s ($state)" else "Dalam antrean server ($state) • ${elapsedMs / 1000}s"
                            emitStage("PROVISIONING", detail)
                            Thread.sleep(4000L)
                        }
                        else -> {
                            emitStage("PROVISIONING", "Menyiapkan server ($state) • #$attempt")
                            Thread.sleep(1500L)
                        }
                    }
                }

                if (stopped.get()) return@thread
                if (!ready) {
                    fail("Timeout menunggu server ReadyToConnect")
                    return@thread
                }

                // 3. Parse /configuration for server details & TURN/ICE servers if provided
                fetchAndParseConfiguration()

                // 4. Create WebRTC PeerConnection & 4 protocol-tagged DataChannels
                emitStage("WEBRTC", "Menyiapkan PeerConnection & DataChannel...")
                mainHandler.post {
                    if (!stopped.get()) {
                        createPeerConnectionAndOffer()
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(tag, "start error", e)
                val msg = e.message ?: "koneksi gagal"
                if (msg.contains("OfferingDoesNotContainTitle")) {
                    fail("Game ini tidak tersedia di katalog $activeOffering (coba game lain atau Fallback WebView)")
                } else {
                    fail("GSSV error: $msg")
                }
            }
        }
    }

    private fun extractWaitSeconds(stRes: JSONObject): Int {
        val wt = stRes.opt("waitingTimes") ?: return 0
        if (wt is Number) return wt.toInt()
        if (wt is JSONObject) {
            return wt.optInt("estimatedTotalWaitTimeInSeconds", 0)
        }
        return 0
    }

    private fun fetchAndParseConfiguration() {
        try {
            val cfg = httpJson("GET", "$baseHost/$sessionPath/configuration", null, retryOnTransient = true)
            val sd = cfg.optJSONObject("serverDetails")
            if (sd != null) {
                val ip = sd.optString("ipAddress")
                val port = sd.optInt("port", 0)
                if (ip.isNotBlank()) {
                    AppLogger.i(tag, "ServerDetails: $ip:$port")
                }
                val iceArr = sd.optJSONArray("iceServers") ?: JSONArray()
                for (i in 0 until iceArr.length()) {
                    val obj = iceArr.optJSONObject(i) ?: continue
                    val urls = mutableListOf<String>()
                    val rawUrls = obj.opt("urls")
                    if (rawUrls is JSONArray) {
                        for (j in 0 until rawUrls.length()) {
                            val u = rawUrls.optString(j)
                            if (u.isNotBlank()) urls.add(u)
                        }
                    } else if (rawUrls is String && rawUrls.isNotBlank()) {
                        urls.add(rawUrls)
                    }
                    if (urls.isNotEmpty()) {
                        val b = PeerConnection.IceServer.builder(urls)
                        val user = obj.optString("username")
                        val pass = obj.optString("credential")
                        if (user.isNotBlank()) b.setUsername(user)
                        if (pass.isNotBlank()) b.setPassword(pass)
                        serverIceServers.add(b.createIceServer())
                    }
                }
                if (serverIceServers.isNotEmpty()) {
                    AppLogger.i(tag, "Loaded ${serverIceServers.size} ICE/TURN server(s) from /configuration")
                }
            }
        } catch (e: Exception) {
            AppLogger.w(tag, "configuration fetch skipped: ${e.message}")
        }
    }

    private data class OfferingCandidate(val offering: String, val gsToken: String, val baseHost: String)

    private fun buildOfferingCandidates(preferF2p: Boolean): List<OfferingCandidate> {
        val list = mutableListOf<OfferingCandidate>()
        val gpu = if (authState.gsToken.isNotBlank()) {
            OfferingCandidate(
                offering = authState.offeringId.ifBlank { "xgpuweb" },
                gsToken = authState.gsToken,
                baseHost = resolveBaseHost(authState.regionBaseUri, authState.activeRegion)
            )
        } else null
        val f2p = if (authState.f2pGsToken.isNotBlank()) {
            OfferingCandidate(
                offering = "xgpuwebf2p",
                gsToken = authState.f2pGsToken,
                baseHost = resolveBaseHost(authState.f2pRegionBaseUri.ifBlank { authState.regionBaseUri }, authState.activeRegion)
            )
        } else null

        if (preferF2p) {
            f2p?.let { list.add(it) }
            gpu?.let { list.add(it) }
        } else {
            gpu?.let { list.add(it) }
            f2p?.let { list.add(it) }
        }
        if (list.isEmpty()) {
            list.add(OfferingCandidate("xgpuweb", authState.gsToken, resolveBaseHost(authState.regionBaseUri, authState.activeRegion)))
        }
        return list.distinctBy { it.offering }
    }

    private fun createPeerConnectionAndOffer() {
        val f = factory ?: return fail("PeerConnectionFactory belum siap")
        val iceServers = mutableListOf<PeerConnection.IceServer>().apply {
            addAll(serverIceServers)
            add(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer())
            add(PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer())
            add(PeerConnection.IceServer.builder("stun:stun.xboxlive.com:3478").createIceServer())
        }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = f.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                if (!stopped.get()) AppLogger.d(tag, "SignalingState: $state")
            }

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                if (stopped.get()) return
                AppLogger.i(tag, "IceConnectionState: $state")
                when (state) {
                    PeerConnection.IceConnectionState.CHECKING -> emitStage("ICE", "Menghubungkan jalur ICE...")
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        if (!firstFrameSeen.get()) {
                            emitStage("PLAYING", "ICE terhubung • menunggu handshake & frame video...")
                        }
                        startKeepAlive()
                    }
                    PeerConnection.IceConnectionState.FAILED -> {
                        logServerStateAsync("ICE_FAILED")
                        fail("Koneksi ICE gagal (NAT / firewall / butuh TURN)")
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        logServerStateAsync("ICE_DISCONNECTED")
                        emitStage("ICE", "Koneksi ICE terputus sementara...")
                    }
                    else -> {}
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                if (stopped.get()) return
                AppLogger.d(tag, "PeerConnectionState: $newState")
                if (newState == PeerConnection.PeerConnectionState.FAILED) {
                    fail("PeerConnection gagal tersambung")
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                if (!stopped.get()) AppLogger.d(tag, "IceGatheringState: $state")
            }

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null || stopped.get()) return
                val candObj = JSONObject().apply {
                    put("candidate", candidate.sdp)
                    put("sdpMid", candidate.sdpMid ?: "0")
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                }
                synchronized(pendingLocalCandidates) {
                    pendingLocalCandidates.add(candObj)
                    scheduleIceFlushIfReady()
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {
                if (!stopped.get()) AppLogger.d(tag, "Remote DataChannel: ${dc?.label()}")
            }
            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                if (stopped.get()) return
                val track = receiver?.track() ?: return
                AppLogger.i(tag, "onAddTrack: kind=${track.kind()} id=${track.id()}")
                if (track.kind() == MediaStreamTrack.VIDEO_TRACK_KIND && track is VideoTrack) {
                    remoteVideoTrack = track
                    mainHandler.post {
                        if (!stopped.get()) {
                            try { track.addSink(renderer) } catch (e: Exception) {
                                AppLogger.w(tag, "addSink warn: ${e.message}")
                            }
                        }
                    }
                } else if (track.kind() == MediaStreamTrack.AUDIO_TRACK_KIND && track is AudioTrack) {
                    remoteAudioTrack = track
                    try { track.setEnabled(!streamSettings.audioMuted) } catch (_: Exception) {}
                    AppLogger.i(tag, "Remote AudioTrack ready (muted=${streamSettings.audioMuted})")
                }
            }
        }) ?: return fail("Gagal membuat PeerConnection")

        peerConnection = pc

        chatChannel = pc.createDataChannel("chat", DataChannel.Init().apply { ordered = true; protocol = "chatV1" })
        controlChannel = pc.createDataChannel("control", DataChannel.Init().apply { ordered = true; protocol = "controlV1" })
        inputChannel = pc.createDataChannel("input", DataChannel.Init().apply { ordered = true; protocol = "1.0" })
        messageChannel = pc.createDataChannel("message", DataChannel.Init().apply { ordered = true; protocol = "messageV1" })

        val channelObserver = { name: String ->
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {
                    if (stopped.get()) return
                    val state = when (name) {
                        "chat" -> chatChannel?.state()
                        "control" -> controlChannel?.state()
                        "input" -> inputChannel?.state()
                        else -> messageChannel?.state()
                    }
                    AppLogger.d(tag, "DataChannel[$name] state=$state")
                    if (state == DataChannel.State.OPEN) {
                        maybeSendMessageHandshake()
                    }
                }
                override fun onMessage(buffer: DataChannel.Buffer?) {
                    if (stopped.get() || buffer == null) return
                    if (name == "message" && !buffer.binary) {
                        handleMessageChannelText(buffer)
                    } else if (name == "input" && buffer.binary) {
                        handleInputChannelBinary(buffer)
                    } else if (!buffer.binary) {
                        val b = ByteArray(buffer.data.remaining())
                        buffer.data.get(b)
                        AppLogger.d(tag, "$name<- ${String(b, Charsets.UTF_8).take(240)}")
                    } else {
                        AppLogger.d(tag, "$name<- [binary ${buffer.data.remaining()} bytes]")
                    }
                }
            }
        }

        chatChannel?.registerObserver(channelObserver("chat"))
        controlChannel?.registerObserver(channelObserver("control"))
        inputChannel?.registerObserver(channelObserver("input"))
        messageChannel?.registerObserver(channelObserver("message"))

        pc.addTransceiver(
            MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        )
        pc.addTransceiver(
            MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        )

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }

        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null || stopped.get()) return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() {
                        sendOfferAndPollAnswer(desc.description)
                    }
                    override fun onSetFailure(err: String?) { fail("setLocalDescription gagal: $err") }
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, desc)
            }
            override fun onCreateFailure(err: String?) { fail("createOffer gagal: $err") }
            override fun onSetSuccess() {}
            override fun onSetFailure(p0: String?) {}
        }, constraints)
    }

    private fun scheduleIceFlushIfReady() {
        if (!sdpPosted.get() || iceFlushScheduled || stopped.get()) return
        iceFlushScheduled = true
        val r = Runnable { flushLocalIceCandidates() }
        iceFlushRunnable = r
        mainHandler.postDelayed(r, 200L)
    }

    private fun maybeSendMessageHandshake() {
        if (handshakeSent.get() || stopped.get()) return
        val allOpen =
            controlChannel?.state() == DataChannel.State.OPEN &&
            inputChannel?.state() == DataChannel.State.OPEN &&
            messageChannel?.state() == DataChannel.State.OPEN
        if (!allOpen) return
        if (!handshakeSent.compareAndSet(false, true)) return

        val handshake = JSONObject().apply {
            put("type", "Handshake")
            put("version", "messageV1")
            put("id", "be0bfc6d-1e83-4c8a-90ed-fa8601c5a179")
            put("cv", "0")
        }.toString()
        sendText(messageChannel, handshake)
        AppLogger.i(tag, "Core DataChannels OPEN (chat=${chatChannel?.state()}) — sent messageV1 Handshake")

        // Guard against silent handshake stall
        val timeout = Runnable {
            if (!stopped.get() && !handshakeDone.get()) {
                AppLogger.w(tag, "HandshakeAck timeout (15s) — attempting post-handshake init anyway")
                if (handshakeDone.compareAndSet(false, true)) {
                    sendPostHandshakeInit()
                }
            }
        }
        handshakeTimeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 15000L)
    }

    private fun handleMessageChannelText(buffer: DataChannel.Buffer) {
        val bytes = ByteArray(buffer.data.remaining())
        buffer.data.get(bytes)
        val raw = String(bytes, Charsets.UTF_8)
        AppLogger.d(tag, "message<- ${raw.take(180)}")
        try {
            val obj = JSONObject(raw)
            val type = obj.optString("type")
            if (type.equals("HandshakeAck", ignoreCase = true) && handshakeDone.compareAndSet(false, true)) {
                handshakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                AppLogger.i(tag, "HandshakeAck received — sending client config & control init")
                sendPostHandshakeInit()
            }
        } catch (e: Exception) {
            AppLogger.w(tag, "message parse warn: ${e.message}")
        }
    }

    private fun sendPostHandshakeInit() {
        // 1. Essential client config messages on messageChannel
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/systemUi/configuration")
            put("content", JSONObject().apply { put("version", JSONArray().put(0).put(2).put(0)) }.toString())
        }.toString())
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/properties/clientappinstallidchanged")
            put("content", JSONObject().apply { put("clientAppInstallId", UUID.randomUUID().toString()) }.toString())
        }.toString())
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/properties/orientationchanged")
            put("content", JSONObject().apply { put("orientation", 0) }.toString())
        }.toString())
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/characteristics/touchinputenabledchanged")
            put("content", JSONObject().apply { put("touchInputEnabled", false) }.toString())
        }.toString())
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/characteristics/clientdevicecapabilities")
            put("content", JSONObject().toString())
        }.toString())
        sendText(messageChannel, JSONObject().apply {
            put("type", "Message")
            put("id", UUID.randomUUID().toString())
            put("target", "/streaming/characteristics/dimensionschanged")
            put("content", JSONObject().apply {
                put("horizontal", 1920)
                put("vertical", 1080)
                put("preferredWidth", 1920)
                put("preferredHeight", 1080)
                put("safeAreaLeft", 0)
                put("safeAreaTop", 0)
                put("safeAreaRight", 1920)
                put("safeAreaBottom", 1080)
                put("supportsCustomResolution", true)
            }.toString())
        }.toString())

        AppLogger.i(tag, "Init[1/4]: sent 6 message config JSONs")
        emitStage("PLAYING", "Handshake selesai • $activeOffering aktif")
        notifyConnectedOnce()

        // Bogus authorizationRequest removed (beta14 proved it closed all DataChannels in 66ms).
        // Proceed straight to gamepadChanged + videoKeyframeRequested, then ReportClientMetadata.
        mainHandler.postDelayed({
            if (stopped.get() || controlChannel?.state() != DataChannel.State.OPEN) {
                AppLogger.w(tag, "Init[2/3] skipped (control=${controlChannel?.state()})")
                return@postDelayed
            }
            for (wasAdded in listOf(true, false, true)) {
                sendText(controlChannel, JSONObject().apply {
                    put("message", "gamepadChanged")
                    put("gamepadIndex", 0)
                    put("wasAdded", wasAdded)
                }.toString())
            }
            requestKeyframe()
            AppLogger.i(tag, "Init[2/3]: sent gamepadChanged (added/removed/added) + videoKeyframeRequested")
        }, 500L)

        mainHandler.postDelayed({
            if (stopped.get() || inputChannel?.state() != DataChannel.State.OPEN) {
                AppLogger.w(tag, "Init[3/3] skipped (input=${inputChannel?.state()})")
                return@postDelayed
            }
            val meta = ByteBuffer.allocate(15).order(ByteOrder.LITTLE_ENDIAN)
            meta.putShort(8.toShort()) // ReportClientMetadata
            meta.putInt(inputSequence.incrementAndGet())
            meta.putDouble(SystemClock.elapsedRealtime().toDouble())
            meta.put(10.toByte())
            meta.flip()
            try {
                inputChannel?.send(DataChannel.Buffer(meta, true))
                AppLogger.i(tag, "Init[3/3]: sent ReportClientMetadata (15B)")
                startGamepadHeartbeat()
            } catch (e: Exception) {
                AppLogger.w(tag, "clientMetadata send warn: ${e.message}")
            }
        }, 1000L)

        // Auto-retry keyframe if first frame still hasn't rendered after 3s
        mainHandler.postDelayed({
            if (!stopped.get() && !firstFrameSeen.get() && controlChannel?.state() == DataChannel.State.OPEN) {
                AppLogger.w(tag, "No video frame after 3s — re-requesting keyframe")
                requestKeyframe()
            }
        }, 3000L)
    }

    private fun notifyConnectedOnce() {
        if (connectedNotified.compareAndSet(false, true)) {
            mainHandler.post { if (!stopped.get()) listener.onStreamConnected() }
        }
    }

    private fun handleInputChannelBinary(buffer: DataChannel.Buffer) {
        val data = buffer.data.order(ByteOrder.LITTLE_ENDIAN)
        if (data.remaining() < 14) return
        val type = data.short.toInt() and 0xFFFF
        data.int
        data.double
        if (type == 16 && data.remaining() >= 4) {
            // Note: Server metadata sends height FIRST, then width
            val height = data.short.toInt() and 0xFFFF
            val width = data.short.toInt() and 0xFFFF
            AppLogger.i(tag, "ServerMetadata: ${width}x${height}")
        } else if (type == 128) {
            AppLogger.d(tag, "Rumble vibration report received")
        }
    }

    private val disconnectStateLogged = AtomicBoolean(false)
    private fun logServerStateAsync(reason: String) {
        if (sessionPath.isBlank() || !disconnectStateLogged.compareAndSet(false, true)) return
        thread {
            try {
                val st = httpJson("GET", "$baseHost/$sessionPath/state", null, retryOnTransient = false)
                AppLogger.w(tag, "Server /state on $reason: ${st.toString().take(500)}")
            } catch (e: Exception) {
                AppLogger.w(tag, "Server /state check failed on $reason: ${e.message}")
            }
        }
    }

    fun requestKeyframe() {
        sendText(controlChannel, JSONObject().apply {
            put("message", "videoKeyframeRequested")
            put("ifrRequested", true)
        }.toString())
    }

    private fun sendText(dc: DataChannel?, text: String) {
        if (stopped.get() || dc == null || dc.state() != DataChannel.State.OPEN) return
        try {
            dc.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray(Charsets.UTF_8)), false))
        } catch (e: Exception) {
            AppLogger.w(tag, "sendText warn: ${e.message}")
        }
    }

    private fun mungeSdpOffer(rawSdp: String): String {
        val maxKbps = (streamSettings.maxBitrateMbps.coerceIn(8, 25)) * 1000
        val startKbps = (maxKbps * 0.78).toInt().coerceIn(8000, 20000)
        val minKbps = (maxKbps * 0.45).toInt().coerceIn(6000, 14000)
        val preferred = streamSettings.codec.lowercase()

        val lines = rawSdp.replace("\r\n", "\n").split("\n").toMutableList()
        var videoStart = -1
        var videoEnd = lines.size
        for (i in lines.indices) {
            if (lines[i].startsWith("m=video ")) {
                videoStart = i
            } else if (videoStart != -1 && lines[i].startsWith("m=")) {
                videoEnd = i
                break
            }
        }
        if (videoStart == -1) return rawSdp

        if (preferred in listOf("h264", "vp9", "av1")) {
            val targetName = when (preferred) {
                "h264" -> "H264"
                "vp9" -> "VP9"
                else -> "AV1"
            }
            val codecMap = mutableMapOf<String, String>()
            val rtxToApt = mutableMapOf<String, String>()
            for (i in videoStart until videoEnd) {
                val rm = Regex("^a=rtpmap:(\\d+)\\s+([^/\\s]+)/", RegexOption.IGNORE_CASE).find(lines[i])
                if (rm != null) codecMap[rm.groupValues[1]] = rm.groupValues[2].uppercase()
                val fm = Regex("^a=fmtp:(\\d+)\\s+.*apt=(\\d+)", RegexOption.IGNORE_CASE).find(lines[i])
                if (fm != null) rtxToApt[fm.groupValues[1]] = fm.groupValues[2]
            }
            val mParts = lines[videoStart].split(" ").toMutableList()
            if (mParts.size > 3) {
                val header = mParts.take(3)
                val pts = mParts.drop(3)
                val preferredPts = mutableListOf<String>()
                val otherPts = mutableListOf<String>()
                for (pt in pts) {
                    val cname = codecMap[pt] ?: ""
                    val isTarget = cname == targetName || (cname == "RTX" && codecMap[rtxToApt[pt]] == targetName)
                    if (isTarget) preferredPts.add(pt) else otherPts.add(pt)
                }
                if (preferredPts.isNotEmpty()) {
                    lines[videoStart] = (header + preferredPts + otherPts).joinToString(" ")
                    AppLogger.i(tag, "SDP codec prioritized: $targetName (${preferredPts.size} PTs)")
                }
            }
        }

        var hasBandwidth = false
        for (i in videoStart until videoEnd) {
            if (lines[i].startsWith("b=AS:")) {
                lines[i] = "b=AS:$maxKbps"
                hasBandwidth = true
                break
            }
        }
        if (!hasBandwidth) {
            val insertAt = (videoStart + 1).coerceAtMost(lines.size)
            lines.add(insertAt, "b=AS:$maxKbps")
            videoEnd++
        }
        for (i in videoStart until videoEnd) {
            if (lines[i].startsWith("a=fmtp:") && !lines[i].contains("apt=")) {
                var line = lines[i]
                if (!line.contains("x-google-max-bitrate=")) {
                    line += ";x-google-min-bitrate=$minKbps;x-google-start-bitrate=$startKbps;x-google-max-bitrate=$maxKbps"
                    lines[i] = line
                }
            }
        }
        AppLogger.i(tag, "SDP bitrate cap applied: max=${streamSettings.maxBitrateMbps}Mbps start=${startKbps / 1000}Mbps spoof=${streamSettings.spoofMode}")
        return lines.joinToString("\r\n")
    }

    private fun sendOfferAndPollAnswer(sdpOffer: String) {
        emitStage("SDP", "Mengirim SDP offer (${streamSettings.spoofDisplayLabel()} • ${streamSettings.maxBitrateMbps} Mbps)...")
        thread {
            try {
                val tunedOffer = mungeSdpOffer(sdpOffer)
                val payload = JSONObject().apply {
                    put("messageType", "offer")
                    put("sdp", tunedOffer)
                    put("configuration", JSONObject().apply {
                        put("chatConfiguration", JSONObject().apply {
                            put("bytesPerSample", 2)
                            put("expectedClipDurationMs", 20)
                            put("format", JSONObject().apply {
                                put("codec", "opus")
                                put("container", "webm")
                            })
                            put("numChannels", 1)
                            put("sampleFrequencyHz", 24000)
                        })
                        put("chat", JSONObject().apply { put("minVersion", 1); put("maxVersion", 1) })
                        put("control", JSONObject().apply { put("minVersion", 1); put("maxVersion", 3) })
                        put("input", JSONObject().apply { put("minVersion", 1); put("maxVersion", 8) })
                        put("message", JSONObject().apply { put("minVersion", 1); put("maxVersion", 1) })
                    })
                }
                val sdpPostResp = httpJson("POST", "$baseHost/$sessionPath/sdp", payload, retryOnTransient = true)
                if (sdpPostResp.length() > 0) {
                    AppLogger.d(tag, "POST /sdp resp: ${sdpPostResp.toString().take(240)}")
                }
                sdpPosted.set(true)
                synchronized(pendingLocalCandidates) { scheduleIceFlushIfReady() }

                // Poll GET /sdp up to 40x (750ms ≈ 30s), accepting 204 / null / ""
                var answerSdp: String? = null
                for (i in 1..40) {
                    if (stopped.get()) return@thread
                    val res = httpJson("GET", "$baseHost/$sessionPath/sdp", null, retryOnTransient = true)
                    val ex = res.optString("exchangeResponse")
                    if (ex.isNotBlank() && ex != "null") {
                        try {
                            val obj = if (ex.trim().startsWith("[")) {
                                val arr = JSONArray(ex)
                                if (arr.length() > 0) arr.optJSONObject(0) else null
                            } else {
                                JSONObject(ex)
                            }
                            val s = obj?.optString("sdp")
                            if (!s.isNullOrBlank()) {
                                AppLogger.i(
                                    tag,
                                    "SDP answer negotiated: status=${obj.optString("status")} chat=${obj.opt("chat")} control=${obj.opt("control")} input=${obj.opt("input")} message=${obj.opt("message")}"
                                )
                                answerSdp = s
                                break
                            }
                        } catch (_: Exception) {}
                    }
                    Thread.sleep(750L)
                }

                if (answerSdp.isNullOrBlank()) {
                    fail("Server tidak membalas SDP answer (timeout 30 detik)")
                    return@thread
                }

                emitStage("SDP", "SDP answer diterima • memasang remote description...")
                val finalAnswer = answerSdp
                mainHandler.post {
                    val pc = peerConnection ?: return@post
                    if (stopped.get()) return@post
                    val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, finalAnswer)
                    pc.setRemoteDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            pollRemoteIceCandidates()
                        }
                        override fun onSetFailure(err: String?) {
                            fail("setRemoteDescription gagal: $err")
                        }
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onCreateFailure(p0: String?) {}
                    }, remoteDesc)
                }
            } catch (e: Exception) {
                fail("SDP exchange error: ${e.message ?: "error"}")
            }
        }
    }

    private fun flushLocalIceCandidates() {
        if (stopped.get() || !sdpPosted.get()) return
        val batch: List<JSONObject>
        synchronized(pendingLocalCandidates) {
            iceFlushScheduled = false
            if (pendingLocalCandidates.isEmpty()) return
            batch = ArrayList(pendingLocalCandidates)
            pendingLocalCandidates.clear()
        }
        thread {
            try {
                for (c in batch) {
                    if (stopped.get()) return@thread
                    val payload = JSONObject().apply {
                        put("messageType", "iceCandidate")
                        put("candidate", c.toString())
                    }
                    httpJson("POST", "$baseHost/$sessionPath/ice", payload, retryOnTransient = true)
                }
            } catch (e: Exception) {
                AppLogger.w(tag, "ICE post warning: ${e.message}")
            }
        }
    }

    private fun pollRemoteIceCandidates() {
        emitStage("ICE", "Mengambil ICE candidates server...")
        thread {
            try {
                val seen = HashSet<String>()
                var pollsAfterFirst = 0
                for (attempt in 1..25) {
                    if (stopped.get()) return@thread
                    val res = httpJson("GET", "$baseHost/$sessionPath/ice", null, retryOnTransient = true)
                    val ex = res.optString("exchangeResponse")
                    if (ex.isNotBlank() && ex != "null") {
                        val arr = try { JSONArray(ex) } catch (_: Exception) { JSONArray() }
                        var gotRelayOrSrflx = false
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val rawCand = obj.optString("candidate")
                            if (rawCand.isBlank() || rawCand.contains("end-of-candidates")) continue
                            if (!seen.add(rawCand)) continue
                            if (rawCand.contains("typ relay") || rawCand.contains("typ srflx")) {
                                gotRelayOrSrflx = true
                            }
                            val sdpMidRaw = obj.opt("sdpMid")
                            val sdpMid = if (sdpMidRaw == null || sdpMidRaw == JSONObject.NULL) "0" else sdpMidRaw.toString()
                            val idx = obj.optInt("sdpMLineIndex", 0)
                            mainHandler.post {
                                if (!stopped.get()) {
                                    peerConnection?.addIceCandidate(IceCandidate(sdpMid, idx, rawCand))
                                }
                            }
                        }
                        if (gotRelayOrSrflx) {
                            AppLogger.i(tag, "Added ${seen.size} remote ICE candidates (incl. srflx/relay)")
                            return@thread
                        }
                    }
                    if (seen.isNotEmpty()) {
                        pollsAfterFirst++
                        if (pollsAfterFirst >= 6) {
                            AppLogger.i(tag, "Finished ICE polling with ${seen.size} candidates")
                            return@thread
                        }
                    }
                    Thread.sleep(700L)
                }
            } catch (e: Exception) {
                AppLogger.w(tag, "ICE poll warning: ${e.message}")
            }
        }
    }

    private fun startKeepAlive() {
        stopKeepAlive()
        val r = object : Runnable {
            override fun run() {
                if (stopped.get() || sessionPath.isBlank()) return
                thread {
                    try {
                        httpJson("POST", "$baseHost/$sessionPath/keepalive", JSONObject())
                        keepAliveFailures.set(0)
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (msg.contains("HTTP 404")) {
                            fail("Session expired (keepalive HTTP 404)")
                        } else {
                            val n = keepAliveFailures.incrementAndGet()
                            AppLogger.w(tag, "keepalive warn #$n: $msg")
                            if (n >= 3) {
                                fail("Koneksi keepalive gagal 3x berturut-turut")
                            }
                        }
                    }
                }
                mainHandler.postDelayed(this, 30000L)
            }
        }
        keepAliveRunnable = r
        mainHandler.postDelayed(r, 30000L)
    }

    private fun stopKeepAlive() {
        keepAliveRunnable?.let { mainHandler.removeCallbacks(it) }
        keepAliveRunnable = null
    }

    private var gamepadHeartbeatRunnable: Runnable? = null
    @Volatile private var activeButtonsMask: Int = 0
    @Volatile private var activeLx: Int = 0
    @Volatile private var activeLy: Int = 0
    @Volatile private var activeRx: Int = 0
    @Volatile private var activeRy: Int = 0
    @Volatile private var activeLt: Int = 0
    @Volatile private var activeRt: Int = 0

    private var statsRunnable: Runnable? = null
    private var prevBytesReceived: Long = -1L
    private var prevPacketsLost: Int = -1
    private var prevPacketsReceived: Long = -1L
    private var prevStatsTsMs: Long = 0L

    fun setMuted(muted: Boolean) {
        try {
            remoteAudioTrack?.setEnabled(!muted)
            AppLogger.i(tag, "Audio muted=$muted")
        } catch (_: Exception) {}
    }

    fun updateGamepadState(
        buttonsMask: Int,
        leftX: Int,
        leftY: Int,
        rightX: Int,
        rightY: Int,
        leftTrigger: Int,
        rightTrigger: Int
    ) {
        activeButtonsMask = buttonsMask
        activeLx = leftX.coerceIn(-32767, 32767)
        activeLy = leftY.coerceIn(-32767, 32767)
        activeRx = rightX.coerceIn(-32767, 32767)
        activeRy = rightY.coerceIn(-32767, 32767)
        activeLt = leftTrigger.coerceIn(0, 65535)
        activeRt = rightTrigger.coerceIn(0, 65535)
        sendGamepadReportNow()
    }

    fun sendQuickButtonPress(buttonBit: Int) {
        if (stopped.get() || inputChannel?.state() != DataChannel.State.OPEN) return
        activeButtonsMask = activeButtonsMask or buttonBit
        sendGamepadReportNow()
        mainHandler.postDelayed({
            activeButtonsMask = activeButtonsMask and buttonBit.inv()
            sendGamepadReportNow()
        }, 120L)
    }

    private fun sendGamepadReportNow() {
        if (stopped.get() || inputChannel?.state() != DataChannel.State.OPEN) return
        try {
            inputChannel?.send(
                DataChannel.Buffer(
                    buildGamepadReport(activeButtonsMask, activeLx, activeLy, activeRx, activeRy, activeLt, activeRt),
                    true
                )
            )
        } catch (_: Exception) {}
    }

    private fun buildGamepadReport(
        buttonsMask: Int,
        lx: Int,
        ly: Int,
        rx: Int,
        ry: Int,
        lt: Int,
        rt: Int
    ): ByteBuffer {
        val buf = ByteBuffer.allocate(38).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(2.toShort()) // ReportGamepad
        buf.putInt(inputSequence.incrementAndGet())
        buf.putDouble(SystemClock.elapsedRealtime().toDouble())
        buf.put(1.toByte())       // gamepad count = 1
        buf.put(0.toByte())       // gamepad index = 0
        buf.putShort((buttonsMask and 0xFFFF).toShort())
        buf.putShort(lx.toShort())
        buf.putShort(ly.toShort())
        buf.putShort(rx.toShort())
        buf.putShort(ry.toShort())
        buf.putShort((lt and 0xFFFF).toShort())
        buf.putShort((rt and 0xFFFF).toShort())
        buf.putInt(1)             // physicality = 1 (LE)
        buf.put(0.toByte())
        buf.put(0.toByte())
        buf.put(0.toByte())
        buf.put(1.toByte())
        buf.flip()
        return buf
    }

    private fun startGamepadHeartbeat() {
        stopGamepadHeartbeat()
        val r = object : Runnable {
            override fun run() {
                if (stopped.get() || inputChannel?.state() != DataChannel.State.OPEN) return
                sendGamepadReportNow()
                mainHandler.postDelayed(this, 33L)
            }
        }
        gamepadHeartbeatRunnable = r
        mainHandler.postDelayed(r, 33L)
        AppLogger.i(tag, "Gamepad heartbeat started (38B full analog frame @ ~30Hz)")
        startStatsPolling()
    }

    private fun stopGamepadHeartbeat() {
        gamepadHeartbeatRunnable?.let { mainHandler.removeCallbacks(it) }
        gamepadHeartbeatRunnable = null
        stopStatsPolling()
    }

    private fun startStatsPolling() {
        stopStatsPolling()
        val r = object : Runnable {
            override fun run() {
                if (stopped.get()) return
                val pc = peerConnection ?: return
                try {
                    pc.getStats { report ->
                        if (stopped.get()) return@getStats
                        var fps = 0
                        var w = 0
                        var h = 0
                        var bytesRecv = 0L
                        var packetsRecv = 0L
                        var packetsLost = 0
                        var rttMs = 0
                        var codecId = ""
                        val codecs = mutableMapOf<String, String>()
                        for (s in report.statsMap.values) {
                            when (s.type) {
                                "codec" -> {
                                    val mime = s.members["mimeType"]?.toString().orEmpty()
                                    if (mime.startsWith("video/", true)) {
                                        codecs[s.id] = mime.substringAfter("/").uppercase()
                                    }
                                }
                                "inbound-rtp" -> {
                                    val kind = s.members["kind"]?.toString() ?: s.members["mediaType"]?.toString()
                                    if (kind == "video") {
                                        fps = (s.members["framesPerSecond"] as? Number)?.toInt() ?: fps
                                        w = (s.members["frameWidth"] as? Number)?.toInt() ?: w
                                        h = (s.members["frameHeight"] as? Number)?.toInt() ?: h
                                        bytesRecv = (s.members["bytesReceived"] as? Number)?.toLong() ?: bytesRecv
                                        packetsRecv = (s.members["packetsReceived"] as? Number)?.toLong() ?: packetsRecv
                                        packetsLost = (s.members["packetsLost"] as? Number)?.toInt() ?: packetsLost
                                        codecId = s.members["codecId"]?.toString().orEmpty()
                                    }
                                }
                                "candidate-pair" -> {
                                    val state = s.members["state"]?.toString()
                                    val nominated = s.members["nominated"] as? Boolean ?: false
                                    if (state == "succeeded" || nominated) {
                                        val rttSec = (s.members["currentRoundTripTime"] as? Number)?.toDouble() ?: 0.0
                                        if (rttSec > 0.0) rttMs = (rttSec * 1000.0).toInt()
                                    }
                                }
                            }
                        }
                        val nowMs = SystemClock.elapsedRealtime()
                        var mbps = 0.0
                        if (prevBytesReceived >= 0L && bytesRecv >= prevBytesReceived && nowMs > prevStatsTsMs) {
                            val deltaBytes = bytesRecv - prevBytesReceived
                            val deltaSec = (nowMs - prevStatsTsMs) / 1000.0
                            mbps = (deltaBytes * 8.0) / (deltaSec * 1_000_000.0)
                        }
                        val lossDelta = if (prevPacketsLost >= 0 && packetsLost >= prevPacketsLost) {
                            packetsLost - prevPacketsLost
                        } else 0
                        val recvDelta = if (prevPacketsReceived >= 0L && packetsRecv >= prevPacketsReceived) {
                            packetsRecv - prevPacketsReceived
                        } else 0L
                        val totalDeltaPkts = recvDelta + lossDelta
                        val lossPct = if (totalDeltaPkts > 0L) (lossDelta * 100.0) / totalDeltaPkts.toDouble() else 0.0
                        prevBytesReceived = bytesRecv
                        prevPacketsLost = packetsLost
                        prevPacketsReceived = packetsRecv
                        prevStatsTsMs = nowMs
                        val codecName = codecs[codecId] ?: "-"
                        mainHandler.post {
                            if (!stopped.get()) {
                                listener.onStatsUpdated(StreamStats(fps, w, h, mbps, rttMs, lossDelta, codecName, packetsLost, lossPct))
                            }
                        }
                    }
                } catch (_: Exception) {}
                mainHandler.postDelayed(this, 1000L)
            }
        }
        statsRunnable = r
        mainHandler.postDelayed(r, 1200L)
    }

    private fun stopStatsPolling() {
        statsRunnable?.let { mainHandler.removeCallbacks(it) }
        statsRunnable = null
        prevBytesReceived = -1L
        prevPacketsLost = -1
        prevPacketsReceived = -1L
        prevStatsTsMs = 0L
    }

    fun stop() {
        if (stopped.getAndSet(true)) return
        try {
            if (inputChannel?.state() == DataChannel.State.OPEN) {
                inputChannel?.send(DataChannel.Buffer(buildGamepadReport(0, 0, 0, 0, 0, 0, 0), true))
            }
        } catch (_: Exception) {}
        stopGamepadHeartbeat()
        stopKeepAlive()
        handshakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        handshakeTimeoutRunnable = null
        iceFlushRunnable?.let { mainHandler.removeCallbacks(it) }
        iceFlushRunnable = null
        synchronized(pendingLocalCandidates) {
            pendingLocalCandidates.clear()
            iceFlushScheduled = false
        }

        val sp = sessionPath
        val hostCopy = baseHost
        val tokenCopy = activeGsToken
        sessionPath = ""

        if (sp.isNotBlank()) {
            thread(isDaemon = true) {
                try {
                    httpJson("DELETE", "$hostCopy/$sp", null, tokenOverride = tokenCopy)
                    AppLogger.i(tag, "Session deleted: $sp")
                } catch (_: Exception) {}
            }
        }

        mainHandler.post {
            try { ScreenRecorderHelper.stop(context) } catch (_: Exception) {}
            try { remoteVideoTrack?.removeSink(renderer) } catch (_: Exception) {}
            try { chatChannel?.close(); chatChannel?.dispose() } catch (_: Exception) {}
            try { controlChannel?.close(); controlChannel?.dispose() } catch (_: Exception) {}
            try { inputChannel?.close(); inputChannel?.dispose() } catch (_: Exception) {}
            try { messageChannel?.close(); messageChannel?.dispose() } catch (_: Exception) {}
            try { peerConnection?.close(); peerConnection?.dispose() } catch (_: Exception) {}
            peerConnection = null
            try { renderer.release() } catch (_: Exception) {}
        }
    }


    fun startCloudRecording(
        fps: Int,
        bitrateMbps: Int,
        gameTitle: String,
        projectionResultCode: Int? = null,
        projectionData: Intent? = null
    ): Boolean {
        return ScreenRecorderHelper.startCloudStream(
            context, remoteVideoTrack, fps, bitrateMbps, gameTitle, projectionResultCode, projectionData
        )
    }

    fun stopCloudRecording(): String? {
        return ScreenRecorderHelper.stop(context)
    }

    private fun emitStage(stage: String, detail: String) {
        mainHandler.post { if (!stopped.get()) listener.onStageChanged(stage, detail) }
    }

    private fun fail(reason: String) {
        AppLogger.e(tag, "FAIL: $reason")
        mainHandler.post { if (!stopped.get()) listener.onStreamFailed(reason) }
    }

    private fun normalizeTitleKey(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9]"), "")

    private fun lookupGssvTitleId(inputId: String, offering: String, host: String, token: String, gameTitle: String = ""): String? {
        val target = inputId.trim().uppercase()
        val normName = normalizeTitleKey(gameTitle)
        val cacheKey = "$offering|$host"
        WebRtcEngine.titleLookupCache[cacheKey]?.let { cachedMap ->
            cachedMap[target]?.let { cached ->
                AppLogger.d(tag, "Cache hit: $inputId -> $cached ($offering)")
                return cached
            }
            if (normName.length >= 4) {
                cachedMap["NAME:$normName"]?.let { cached ->
                    AppLogger.d(tag, "Cache hit by name '$gameTitle' -> $cached ($offering)")
                    return cached
                }
            }
        }
        return try {
            val res = httpJson("GET", "$host/v2/titles", null, tokenOverride = token, retryOnTransient = true)
            val arr = res.optJSONArray("results") ?: JSONArray()
            val map = HashMap<String, String>(arr.length() * 3)
            val samples = mutableListOf<String>()
            var fuzzyMatched: String? = null
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val tid = item.optString("titleId")
                val details = item.optJSONObject("details")
                val pid = details?.optString("productId").orEmpty()
                val xtid = details?.optString("xboxTitleId").orEmpty()
                if (tid.isNotBlank()) {
                    map[tid.uppercase()] = tid
                    val normTid = normalizeTitleKey(tid)
                    if (normTid.isNotBlank()) map["NAME:$normTid"] = tid
                    if (pid.isNotBlank()) map[pid.uppercase()] = tid
                    if (xtid.isNotBlank()) map[xtid.uppercase()] = tid
                    if (fuzzyMatched == null && normName.length >= 4) {
                        if (normTid == normName || (normName.contains("warzone") && normTid.contains("warzone"))) {
                            fuzzyMatched = tid
                        } else if (normTid.length >= 5 && (normName.contains(normTid) || normTid.contains(normName))) {
                            fuzzyMatched = tid
                        }
                    }
                    if (samples.size < 5) samples.add("$tid($pid)")
                }
            }
            if (map.isNotEmpty()) {
                WebRtcEngine.titleLookupCache[cacheKey] = map
            }
            val matched = map[target] ?: (if (normName.length >= 4) map["NAME:$normName"] else null) ?: fuzzyMatched
            if (matched == null) {
                AppLogger.w(tag, "Title $inputId ('$gameTitle') not found in $host/v2/titles (total=${arr.length()}, samples=${samples.joinToString()})")
            } else if (map[target] == null) {
                AppLogger.i(tag, "Fuzzy matched '$gameTitle' ($inputId) -> $matched in $offering")
            }
            matched
        } catch (e: Exception) {
            AppLogger.w(tag, "/v2/titles lookup failed at $host: ${e.message}")
            null
        }
    }

    private fun httpJson(
        method: String,
        urlStr: String,
        body: JSONObject?,
        extraHeaders: Map<String, String> = emptyMap(),
        tokenOverride: String? = null,
        retryOnTransient: Boolean = false
    ): JSONObject {
        val maxAttempts = if (retryOnTransient) 3 else 1
        var lastEx: Exception? = null
        for (attempt in 1..maxAttempts) {
            var conn: HttpURLConnection? = null
            try {
                val token = tokenOverride ?: activeGsToken
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = 10000
                    readTimeout = 15000
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("x-gssv-client", "XboxComBrowser")
                    setRequestProperty("Origin", "https://www.xbox.com")
                    setRequestProperty("Referer", "https://www.xbox.com/")
                    setRequestProperty("User-Agent", streamSettings.userAgent())
                    if (streamSettings.regionIp.isNotBlank()) {
                        setRequestProperty("X-Forwarded-For", streamSettings.regionIp)
                    }
                    for ((k, v) in extraHeaders) {
                        setRequestProperty(k, v)
                    }
                    if (body != null && (method == "POST" || method == "PUT")) {
                        doOutput = true
                    }
                }
                if (body != null && (method == "POST" || method == "PUT")) {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = if (stream != null) {
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                } else ""
                if (code == 204 || text.isBlank()) return JSONObject()
                if (code in listOf(429, 502, 503) && attempt < maxAttempts) {
                    AppLogger.w(tag, "Transient HTTP $code on $method $urlStr — retry $attempt/$maxAttempts")
                    Thread.sleep(600L * attempt)
                    continue
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code ${text.take(160)}")
                }
                val ct = conn.contentType.orEmpty()
                if (!text.trimStart().startsWith("{") && !ct.contains("json", true)) {
                    throw IllegalStateException("HTTP $code non-JSON response (${ct.take(40)})")
                }
                return JSONObject(text)
            } catch (e: SocketTimeoutException) {
                lastEx = e
                if (attempt < maxAttempts) {
                    Thread.sleep(600L * attempt)
                    continue
                }
            } catch (e: Exception) {
                throw e
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }
        throw lastEx ?: IllegalStateException("HTTP gagal setelah $maxAttempts percobaan")
    }
}
