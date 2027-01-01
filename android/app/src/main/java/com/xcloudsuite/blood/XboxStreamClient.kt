package com.xcloudsuite.blood

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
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
import java.net.URL
import java.nio.ByteBuffer
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

interface StreamStateListener {
    fun onStageChanged(stage: String, detail: String)
    fun onStreamConnected()
    fun onStreamFailed(reason: String)
}

/**
 * Native Xbox Cloud Gaming (GSSV v5) WebRTC signaling & rendering client.
 * Modeled after XStreaming's cloud play pipeline:
 *   POST /v5/sessions/cloud/play -> poll /state -> createOffer (input/control/message/chat)
 *   -> POST/GET /sdp -> POST/GET /ice -> Hardware Video Decode to SurfaceViewRenderer
 */
class XboxStreamClient(
    private val context: Context,
    private val authState: XboxAuthState,
    private val renderer: SurfaceViewRenderer,
    private val listener: StreamStateListener
) {
    private val tag = "XboxStreamClient"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopped = AtomicBoolean(false)

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null

    private var inputChannel: DataChannel? = null
    private var controlChannel: DataChannel? = null
    private var messageChannel: DataChannel? = null
    private var chatChannel: DataChannel? = null

    private var baseHost: String = resolveBaseHost(authState)

    private fun resolveBaseHost(st: XboxAuthState): String {
        val raw = st.regionBaseUri.trim().trimEnd('/')
        if (raw.startsWith("https://") && raw.contains(".gssv-play-prod.xboxlive.com")) {
            return raw
        }
        val regionKey = st.activeRegion.uppercase().replace(" ", "")
        val sub = when {
            regionKey.contains("INDIA") || regionKey.contains("SOUTHEAST") || regionKey.contains("SINGAPORE") || regionKey.contains("ASIA") -> "sin"
            regionKey.contains("KOREA") -> "kor"
            regionKey.contains("JAPAN") -> "jpn"
            regionKey.contains("AUSTRALIA") -> "aue"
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
            else -> "jpn"
        }
        return "https://$sub.core.gssv-play-prod.xboxlive.com"
    }
    private var sessionPath: String = ""
    private var keepAliveRunnable: Runnable? = null

    private val pendingLocalCandidates = mutableListOf<JSONObject>()
    private var iceFlushScheduled = false

    fun start(titleId: String, forwardedIp: String = "") {
        stopped.set(false)
        initWebRtc()

        AppLogger.i(tag, "Using baseHost=$baseHost (region=${authState.activeRegion}, savedBaseUri=${authState.regionBaseUri})")
        val hostLabel = baseHost.removePrefix("https://")
        emitStage("SESSION", "Memulai sesi $titleId @ $hostLabel...")
        thread {
            try {
                // 1. POST /v5/sessions/cloud/play
                val startBody = JSONObject().apply {
                    put("titleId", titleId)
                    put("systemUpdateGroup", "")
                    put("clientSessionId", UUID.randomUUID().toString())
                    put("settings", JSONObject().apply {
                        put("nanoVersion", "V3;WebrtcTransport.dll")
                        put("enableTextToSpeech", false)
                        put("highContrast", 0)
                        put("locale", "en-US")
                        put("useIceConnection", false)
                        put("timezoneOffsetMinutes", -(TimeZone.getDefault().rawOffset / 60000))
                        put("sdkType", "web")
                        put("osName", "android")
                    })
                    put("serverId", "")
                    put("fallbackRegionNames", JSONArray())
                }
                val startRes = httpJson("POST", "$baseHost/v5/sessions/cloud/play", startBody, forwardedIp)
                sessionPath = startRes.optString("sessionPath").trimStart('/')
                if (sessionPath.isBlank()) {
                    val sid = startRes.optString("sessionId")
                    if (sid.isNotBlank()) {
                        sessionPath = "v5/sessions/cloud/$sid"
                    }
                }
                if (sessionPath.isBlank()) {
                    fail("Response sessions/cloud/play tidak berisi sessionPath: ${startRes.toString().take(160)}")
                    return@thread
                }
                AppLogger.d(tag, "Session created: $sessionPath")
                emitStage("PROVISIONING", "Sesi dibuat • menunggu server siap...")

                // 2. Poll /state until ReadyToConnect / Provisioned
                var ready = false
                for (attempt in 1..40) {
                    if (stopped.get()) return@thread
                    val stRes = httpJson("GET", "$baseHost/$sessionPath/state", null, forwardedIp)
                    val state = stRes.optString("state", "Unknown")
                    AppLogger.d(tag, "Poll #$attempt state=$state")
                    when {
                        state.equals("ReadyToConnect", true) || state.equals("Provisioned", true) -> {
                            ready = true
                            break
                        }
                        state.equals("Failed", true) -> {
                            val err = stRes.optJSONObject("errorDetails")?.optString("message").orEmpty()
                            fail("Server provisioning gagal: ${err.ifBlank { stRes.toString().take(140) }}")
                            return@thread
                        }
                        else -> {
                            val waitSec = stRes.optInt("waitingTimes", 0)
                            val detail = if (waitSec > 0) "Antrean server: ${waitSec}s ($state)" else "Menunggu resource ($state) • #$attempt"
                            emitStage("PROVISIONING", detail)
                        }
                    }
                    Thread.sleep(1500L)
                }

                if (!ready) {
                    fail("Timeout menunggu server ReadyToConnect")
                    return@thread
                }

                // 3. Optional /configuration check
                try {
                    httpJson("GET", "$baseHost/$sessionPath/configuration", null, forwardedIp)
                } catch (e: Exception) {
                    AppLogger.w(tag, "configuration fetch skipped: ${e.message}")
                }

                // 4. Create WebRTC PeerConnection & DataChannels
                emitStage("WEBRTC", "Menyiapkan PeerConnection & SDP offer...")
                mainHandler.post {
                    if (!stopped.get()) {
                        createPeerConnectionAndOffer(forwardedIp)
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(tag, "start error", e)
                fail("GSSV error: ${e.message ?: "koneksi gagal"}")
            }
        }
    }

    private fun initWebRtc() {
        val egl = EglBase.create()
        eglBase = egl
        renderer.init(egl.eglBaseContext, null)
        renderer.setEnableHardwareScaler(true)
        renderer.setMirror(false)

        val initOpts = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
            .setEnableInternalTracer(false)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOpts)

        val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
        val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        factory = PeerConnectionFactory.builder()
            .setVideoDecoderFactory(decoderFactory)
            .setVideoEncoderFactory(encoderFactory)
            .createPeerConnectionFactory()
    }

    private fun createPeerConnectionAndOffer(forwardedIp: String) {
        val f = factory ?: return fail("PeerConnectionFactory belum siap")
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = f.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                AppLogger.d(tag, "SignalingState: $state")
            }

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                AppLogger.d(tag, "IceConnectionState: $state")
                when (state) {
                    PeerConnection.IceConnectionState.CHECKING -> emitStage("ICE", "Menghubungkan jalur ICE...")
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        emitStage("PLAYING", "Terhubung • Hardware Decode aktif")
                        mainHandler.post { listener.onStreamConnected() }
                        startKeepAlive(forwardedIp)
                    }
                    PeerConnection.IceConnectionState.FAILED -> fail("Koneksi ICE gagal (NAT / firewall)")
                    PeerConnection.IceConnectionState.DISCONNECTED -> emitStage("ICE", "Koneksi terputus sementara...")
                    else -> {}
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                AppLogger.d(tag, "IceGatheringState: $state")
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
                    if (!iceFlushScheduled) {
                        iceFlushScheduled = true
                        mainHandler.postDelayed({ flushLocalIceCandidates(forwardedIp) }, 250L)
                    }
                }
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {}
            override fun onRemoveStream(stream: MediaStream?) {}

            override fun onDataChannel(dc: DataChannel?) {
                AppLogger.d(tag, "Remote DataChannel: ${dc?.label()}")
            }

            override fun onRenegotiationNeeded() {}

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                val track = receiver?.track() ?: return
                AppLogger.d(tag, "onAddTrack: kind=${track.kind()} id=${track.id()}")
                if (track.kind() == MediaStreamTrack.VIDEO_TRACK_KIND && track is VideoTrack) {
                    remoteVideoTrack = track
                    mainHandler.post {
                        track.addSink(renderer)
                    }
                } else if (track.kind() == MediaStreamTrack.AUDIO_TRACK_KIND && track is AudioTrack) {
                    remoteAudioTrack = track
                    track.setEnabled(true)
                }
            }
        }) ?: return fail("Gagal membuat PeerConnection")

        peerConnection = pc

        // Create XStreaming-compatible DataChannels before Offer
        val dcInit = DataChannel.Init().apply { ordered = true }
        inputChannel = pc.createDataChannel("input", dcInit)
        controlChannel = pc.createDataChannel("control", dcInit)
        messageChannel = pc.createDataChannel("message", dcInit)
        chatChannel = pc.createDataChannel("chat", dcInit)

        controlChannel?.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                if (controlChannel?.state() == DataChannel.State.OPEN) {
                    AppLogger.d(tag, "Control channel OPEN — sending authorizationRequest")
                    val authReq = JSONObject().apply {
                        put("message", "authorizationRequest")
                        put("accessKey", "4FE36350-9806-4473-B8A3-97E444D36A72")
                    }.toString()
                    controlChannel?.send(DataChannel.Buffer(ByteBuffer.wrap(authReq.toByteArray(Charsets.UTF_8)), false))
                }
            }
            override fun onMessage(buffer: DataChannel.Buffer?) {}
        })

        // RecvOnly transceivers for video + audio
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
                        sendOfferAndPollAnswer(desc.description, forwardedIp)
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

    private fun sendOfferAndPollAnswer(sdpOffer: String, forwardedIp: String) {
        emitStage("SDP", "Mengirim SDP offer ke server...")
        thread {
            try {
                val payload = JSONObject().apply {
                    put("messageType", "offer")
                    put("sdp", sdpOffer)
                    put("configuration", JSONObject().apply {
                        put("chatConfiguration", JSONObject().apply {
                            put("bytesPerSample", 2)
                            put("expectedClipDurationMs", 20)
                            put("format", JSONObject().apply {
                                put("codec", "opus")
                                put("container", "webm")
                            })
                            put("numChannels", 1)
                            put("sampleRateHz", 24000)
                        })
                        put("chat", JSONObject().apply { put("minVersion", 1); put("maxVersion", 1) })
                        put("control", JSONObject().apply { put("minVersion", 1); put("maxVersion", 3) })
                        put("input", JSONObject().apply { put("minVersion", 1); put("maxVersion", 8) })
                        put("message", JSONObject().apply { put("minVersion", 1); put("maxVersion", 1) })
                    })
                }
                httpJson("POST", "$baseHost/$sessionPath/sdp", payload, forwardedIp)

                // Poll GET /sdp until answer arrives
                var answerSdp: String? = null
                for (i in 1..20) {
                    if (stopped.get()) return@thread
                    val res = httpJson("GET", "$baseHost/$sessionPath/sdp", null, forwardedIp)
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
                                answerSdp = s
                                break
                            }
                        } catch (_: Exception) {}
                    }
                    Thread.sleep(600L)
                }

                if (answerSdp.isNullOrBlank()) {
                    fail("Server tidak membalas SDP answer")
                    return@thread
                }

                emitStage("SDP", "SDP answer diterima • memasang remote description...")
                val finalAnswer = answerSdp
                mainHandler.post {
                    val pc = peerConnection ?: return@post
                    val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, finalAnswer)
                    pc.setRemoteDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            pollRemoteIceCandidates(forwardedIp)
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

    private fun flushLocalIceCandidates(forwardedIp: String) {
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
                    httpJson("POST", "$baseHost/$sessionPath/ice", payload, forwardedIp)
                }
            } catch (e: Exception) {
                AppLogger.w(tag, "ICE post warning: ${e.message}")
            }
        }
    }

    private fun pollRemoteIceCandidates(forwardedIp: String) {
        emitStage("ICE", "Mengambil ICE candidates server...")
        thread {
            try {
                for (attempt in 1..10) {
                    if (stopped.get()) return@thread
                    val res = httpJson("GET", "$baseHost/$sessionPath/ice", null, forwardedIp)
                    val ex = res.optString("exchangeResponse")
                    if (ex.isNotBlank() && ex != "null") {
                        val arr = try { JSONArray(ex) } catch (_: Exception) { JSONArray() }
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val rawCand = obj.optString("candidate")
                            if (rawCand.isBlank() || rawCand.contains("end-of-candidates")) continue
                            val sdpMid = obj.optString("sdpMid", "0")
                            val idx = obj.optInt("sdpMLineIndex", 0)
                            mainHandler.post {
                                peerConnection?.addIceCandidate(IceCandidate(sdpMid, idx, rawCand))
                            }
                        }
                        if (arr.length() > 0) return@thread
                    }
                    Thread.sleep(700L)
                }
            } catch (e: Exception) {
                AppLogger.w(tag, "ICE poll warning: ${e.message}")
            }
        }
    }

    private fun startKeepAlive(forwardedIp: String) {
        stopKeepAlive()
        val r = object : Runnable {
            override fun run() {
                if (stopped.get() || sessionPath.isBlank()) return
                thread {
                    try {
                        httpJson("POST", "$baseHost/$sessionPath/keepalive", JSONObject(), forwardedIp)
                    } catch (e: Exception) {
                        AppLogger.w(tag, "keepalive warn: ${e.message}")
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

    fun stop() {
        if (stopped.getAndSet(true)) return
        stopKeepAlive()
        val sp = sessionPath
        sessionPath = ""
        if (sp.isNotBlank()) {
            thread {
                try {
                    httpJson("DELETE", "$baseHost/$sp", null, "")
                } catch (_: Exception) {}
            }
        }
        try {
            remoteVideoTrack?.removeSink(renderer)
        } catch (_: Exception) {}
        try { inputChannel?.close(); inputChannel?.dispose() } catch (_: Exception) {}
        try { controlChannel?.close(); controlChannel?.dispose() } catch (_: Exception) {}
        try { messageChannel?.close(); messageChannel?.dispose() } catch (_: Exception) {}
        try { chatChannel?.close(); chatChannel?.dispose() } catch (_: Exception) {}
        try { peerConnection?.close(); peerConnection?.dispose() } catch (_: Exception) {}
        peerConnection = null
        try { renderer.release() } catch (_: Exception) {}
        try { eglBase?.release() } catch (_: Exception) {}
        eglBase = null
        try { factory?.dispose() } catch (_: Exception) {}
        factory = null
    }

    private fun emitStage(stage: String, detail: String) {
        mainHandler.post { if (!stopped.get()) listener.onStageChanged(stage, detail) }
    }

    private fun fail(reason: String) {
        AppLogger.e(tag, "FAIL: $reason")
        mainHandler.post { if (!stopped.get()) listener.onStreamFailed(reason) }
    }

    private fun httpJson(method: String, urlStr: String, body: JSONObject?, forwardedIp: String): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("Authorization", "Bearer ${authState.gsToken}")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("x-gssv-client", "XboxComBrowser")
            setRequestProperty("Origin", "https://www.xbox.com")
            setRequestProperty("Referer", "https://www.xbox.com/")
            if (forwardedIp.isNotBlank()) {
                setRequestProperty("X-Forwarded-For", forwardedIp)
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
        conn.disconnect()
        if (code == 202 || code == 204 || text.isBlank()) return JSONObject()
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code ${text.take(160)}")
        }
        return JSONObject(text)
    }
}
