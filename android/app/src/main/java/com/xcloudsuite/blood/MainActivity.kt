package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioManager
import kotlin.math.sin
import kotlin.math.cos
import android.os.SystemClock
import android.graphics.Shader
import android.graphics.RadialGradient
import android.graphics.Path
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.system.exitProcess

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var cookieBtn: TextView
    private lateinit var profileGateOverlay: FrameLayout
    private lateinit var profileIntroOverlay: FrameLayout
    private lateinit var fluidBgView: FluidAuroraView
    private lateinit var customBgImageView: ImageView
    private lateinit var customBgDimView: View
    private var activeCustomStudio: CustomThemeStudio? = null
    private val reqPickCustomThemeMedia = 3099
    private var activeStreamTitleForRecord: String = "xCloud"
    private var pendingRecordClient: XboxStreamClient? = null
    private var pendingRecordFps: Int = 60
    private var pendingRecordBitrate: Int = 12
    private lateinit var authManager: XboxAuthManager
    private lateinit var catalogClient: XboxCatalogClient
    private lateinit var nativeShell: NativeShellStage
    private lateinit var nativeStreamOverlay: FrameLayout
    private lateinit var nativeStreamSurfaceContainer: FrameLayout
    private lateinit var nativeStreamStatusTv: TextView
    private lateinit var nativeStreamMetaTv: TextView
    private lateinit var nativeStreamHud: LinearLayout
    private lateinit var nativeStreamFallbackBtn: TextView
    private var activeStreamClient: XboxStreamClient? = null
    private var activeStreamGame: XCloudGameItem? = null
    private var activeLaunchFluidOverlay: GameLaunchFluidOverlay? = null
    private var activeTouchController: NativeTouchControllerView? = null
    private var activeInStreamPanel: InStreamControlPanel? = null
    private var latestStreamStats: StreamStats = StreamStats()
    private var pendingAutoRetryGame: XCloudGameItem? = null
    private var autoTokenRefreshInFlight = false
    private val autoRefreshTimeoutRunnable = Runnable {
        if (autoTokenRefreshInFlight) {
            autoTokenRefreshInFlight = false
            inOAuthLoginMode = false
            inOAuthTransferMode = false
            val failedGame = pendingAutoRetryGame
            pendingAutoRetryGame = null
            AppLogger.w("XboxAuthManager", "Auto-refresh token timeout (12s) — meminta login ulang")
            Toast.makeText(this, "Token tidak bisa diperbarui otomatis — silakan login via Link Code atau WebView", Toast.LENGTH_LONG).show()
            exitNativeStream(returnToHome = true)
            showLinkCodeLoginDialog()
        }
    }
    private var fallbackVeilRunnable: Runnable? = null
    private lateinit var homePillBtn: TextView
    private var inOAuthLoginMode = false
    private var inOAuthTransferMode = false
    private var pendingPrimaryOAuthToken: String? = null
    private val transferTokenTimeoutRunnable = Runnable {
        if (inOAuthTransferMode) {
            inOAuthTransferMode = false
            AppLogger.w("XboxAuthManager", "TRANSFER_TOKEN timeout (10s) — lanjut dengan primary OAuth")
            val primary = pendingPrimaryOAuthToken
            pendingPrimaryOAuthToken = null
            try {
                webView.stopLoading()
                webView.loadUrl("about:blank")
            } catch (_: Exception) {}
            cookieBtn.visibility = View.GONE
            showNativeHomeShell(withBurst = false)
            if (!primary.isNullOrBlank()) handleOAuthTokenCaptured(primary)
        }
    }
    private lateinit var activeProfileId: String
    private lateinit var activeProfileName: String
    private lateinit var activeProfileColor: String
    private lateinit var activeProfileAvatarPath: String
    private lateinit var activeClientBuild: String

    private var hasLoadedXbox = false
    private var manageProfilesMode = false
    private var pendingAvatarProfileId: String? = null
    private var pendingNewProfilePreview: ImageView? = null
    private var pendingNewProfileTempPath: String? = null

    private val reqPickAvatarExisting = 7001
    private val reqPickAvatarNew = 7002

    private val globalPrefsName = "xcloud_profiles_global"
    private val keyProfiles = "profiles_json"
    private val keyActiveProfile = "active_profile_id"
    private val extraSkipProfileGate = "skip_profile_gate"

    private val keyRegionIp = "region_ip"
    private val keyUaMode = "ua_mode"

    private fun profilePrefsName(): String = "xcloud_prefs_$activeProfileId"

    private val avatarColors = listOf(
        "#22C55E", "#3B82F6", "#EC4899", "#F59E0B", "#8B5CF6", "#EF4444", "#06B6D4"
    )

    private fun getPfpDir(): File {
        val dir = File(filesDir, "profile_pfps")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun getProfilesArray(): JSONArray {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        val raw = gp.getString(keyProfiles, null)
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                if (arr.length() > 0) return arr
            } catch (_: Exception) {}
        }
        val defObj = JSONObject().apply {
            put("id", "default_p1")
            put("name", "Utama")
            put("color", "#22C55E")
            put("build", "94.0.4606.31")
            put("edgeBuild", "131.0.0.0")
            put("avatarPath", "")
        }
        val arr = JSONArray().put(defObj)
        gp.edit().putString(keyProfiles, arr.toString()).putString(keyActiveProfile, "default_p1").commit()
        return arr
    }

    private fun saveProfilesArray(arr: JSONArray) {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        gp.edit().putString(keyProfiles, arr.toString()).commit()
    }

    private fun loadActiveProfileMeta() {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        val arr = getProfilesArray()
        val wantedId = gp.getString(keyActiveProfile, null)
        var chosen: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == wantedId) {
                chosen = o
                break
            }
        }
        val picked: JSONObject = chosen ?: arr.getJSONObject(0)
        activeProfileId = picked.optString("id", "default_p1")
        activeProfileName = picked.optString("name", "Utama")
        activeProfileColor = picked.optString("color", "#22C55E")
        activeProfileAvatarPath = picked.optString("avatarPath", "")
        activeClientBuild = picked.optString("build", "94.0.4606.31")
    }

    private fun uaTizenForProfile(): String =
        "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) $activeClientBuild/7.0 TV Safari/537.36"

    private fun uaEdgeForProfile(): String {
        val minor = (activeProfileId.hashCode() and 0x7F) + 10
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.$minor.0 Safari/537.36 Edg/131.0.$minor.0"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Isolasi data Chromium penuh per profil (harus dipanggil SEBELUM WebView pertama kali dibuat!)
        AppLogger.init(this)
        loadActiveProfileMeta()
        AppLogger.i("Profile", "Aktif: $activeProfileName ($activeProfileId) build=$activeClientBuild")
        authManager = XboxAuthManager(this, activeProfileId)
        catalogClient = XboxCatalogClient(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix(activeProfileId.replace(Regex("[^a-zA-Z0-9_]"), "_"))
            } catch (_: Exception) {}
        }

        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        // Lock preferred display mode & refresh rate to 60 Hz for smooth 60 FPS xCloud frame pacing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val attrs = window.attributes
                attrs.preferredRefreshRate = 60f
                @Suppress("DEPRECATION")
                val disp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
                if (disp != null) {
                    val cur = disp.mode
                    val best60 = disp.supportedModes
                        .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                        .minByOrNull { kotlin.math.abs(it.refreshRate - 60f) }
                    if (best60 != null && best60.refreshRate in 58f..62f) {
                        attrs.preferredDisplayModeId = best60.modeId
                    }
                }
                window.attributes = attrs
            } catch (_: Exception) {}
        }
        hideSystemBars()

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#FF0B0D12"))

        webView = WebView(this)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString = resolveUserAgent(getSavedUaMode())
        }

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                if (consoleMessage != null) {
                    AppLogger.d("XCSWebView", "${consoleMessage.messageLevel()}: ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }
        webView.webViewClient = object : WebViewClient() {
            private fun handleOAuthRedirectUrl(view: WebView?, u: String?): Boolean {
                if (u == null) return false
                if (inOAuthLoginMode && u.contains("access_token=")) {
                    val tok = authManager.extractAccessTokenFromUrl(u)
                    if (!tok.isNullOrBlank()) {
                        inOAuthLoginMode = false
                        pendingPrimaryOAuthToken = tok
                        inOAuthTransferMode = true
                        AppLogger.i("XboxAuthManager", "Primary OAuth token tertangkap (${tok.length} chars) — meminta TRANSFER_TOKEN...")
                        view?.stopLoading()
                        view?.removeCallbacks(transferTokenTimeoutRunnable)
                        view?.postDelayed(transferTokenTimeoutRunnable, 10_000L)
                        view?.loadUrl(XboxAuthManager.buildTransferTokenUrl())
                        return true
                    }
                }
                if (inOAuthTransferMode && u.contains("access_token=")) {
                    val xferTok = authManager.extractAccessTokenFromUrl(u)
                    if (!xferTok.isNullOrBlank()) {
                        inOAuthTransferMode = false
                        view?.removeCallbacks(transferTokenTimeoutRunnable)
                        authManager.saveTransferToken(xferTok)
                        AppLogger.i("XboxAuthManager", "TRANSFER_TOKEN tertangkap & disimpan (${xferTok.length} chars)")
                        val primary = pendingPrimaryOAuthToken
                        pendingPrimaryOAuthToken = null
                        view?.stopLoading()
                        view?.loadUrl("about:blank")
                        cookieBtn.visibility = View.GONE
                        showNativeHomeShell(withBurst = false)
                        if (!primary.isNullOrBlank()) handleOAuthTokenCaptured(primary)
                        return true
                    }
                }
                if (inOAuthTransferMode && (u.contains("error=") || u.contains("error_description="))) {
                    inOAuthTransferMode = false
                    view?.removeCallbacks(transferTokenTimeoutRunnable)
                    AppLogger.w("XboxAuthManager", "TRANSFER_TOKEN gagal (redirect error): ${u.take(180)}")
                    val primary = pendingPrimaryOAuthToken
                    pendingPrimaryOAuthToken = null
                    view?.stopLoading()
                    view?.loadUrl("about:blank")
                    cookieBtn.visibility = View.GONE
                    showNativeHomeShell(withBurst = false)
                    if (!primary.isNullOrBlank()) handleOAuthTokenCaptured(primary)
                    return true
                }
                return false
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                if (handleOAuthRedirectUrl(view, request?.url?.toString())) return true
                return super.shouldOverrideUrlLoading(view, request)
            }
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (handleOAuthRedirectUrl(view, url)) return
                view?.tag = null
                updateCookieButtonState(url)
                if (view != null && url != null && url.contains("xbox.com")) {
                    try {
                        view.evaluateJavascript(readAssetText("xcloud_suite/touch-control.js"), null)
                    } catch (_: Exception) {}
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                updateCookieButtonState(url)
                if (view != null && url != null && url.contains("xbox.com")) {
                    injectExtensionSuite(view)
                }
            }
        }

        root.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Tombol native Cookie Editor (HANYA muncul di halaman login Microsoft)
        cookieBtn = TextView(this).apply {
            text = "Cookie Login"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = buildPillDrawable(isLogin = true)
            visibility = View.GONE
            setOnClickListener { showCookieEditorDialog() }
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            topMargin = dp(10)
            leftMargin = dp(12)
        }
        root.addView(cookieBtn, lp)

        // Custom user photo/GIF background layer (dibawah fluidBgView agar partikel & efek kustom tampil di atas)
        customBgImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.MATRIX
            visibility = View.GONE
        }
        root.addView(
            customBgImageView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        customBgDimView = View(this).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0.32f
            visibility = View.GONE
        }
        root.addView(
            customBgDimView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Live procedural fluid aurora background (ala PS5, berjalan mulus antar stage tanpa cut)
        fluidBgView = FluidAuroraView(this).apply {
            setCustomThemeConfig(CustomThemeConfig.load(this@MainActivity))
            setThemeMode(StreamSettings.load(this@MainActivity, profilePrefsName()).appTheme)
            visibility = View.GONE
        }
        root.addView(
            fluidBgView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        refreshCustomThemeBackground(
            StreamSettings.load(this@MainActivity, profilePrefsName()).appTheme,
            CustomThemeConfig.load(this@MainActivity)
        )

        // Tombol ringkas kembali ke Native Home saat sedang berada di WebView Stream / Login
        homePillBtn = TextView(this).apply {
            text = "‹ Home"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#B00A1324"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            visibility = View.GONE
            setOnClickListener {
                inOAuthLoginMode = false
                showNativeHomeShell(withBurst = false)
            }
        }
        val homeLp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(12)
            rightMargin = dp(14)
        }
        root.addView(homePillBtn, homeLp)

        // Native XStreaming-style 4-tab console stage (Beranda, Library, Settings, Profile)
        nativeShell = NativeShellStage(this, catalogClient, object : NativeShellCallbacks {
            override fun onLaunchGame(game: XCloudGameItem) {
                launchGameInStreamStage(game)
            }
            override fun onOpenWebLogin() {
                openOAuthLoginWebView()
            }
            override fun onOpenCookieEditor() {
                showCookieEditorDialog()
            }
            override fun onOpenProfileGate() {
                nativeShell.hide()
                homePillBtn.visibility = View.GONE
                showNetflixProfileGate(allowClose = true)
            }
            override fun onOpenManageActiveProfile() {
                nativeShell.hide()
                manageProfilesMode = false
                showNetflixProfileGate(allowClose = true)
                showEditProfileDialog(activeProfileId, activeProfileName, activeProfileAvatarPath, true, true)
            }
            override fun onSignOutXbox() {
                authManager.clearAuth()
                try { CookieManager.getInstance().removeAllCookies(null) } catch (_: Exception) {}
                Toast.makeText(this@MainActivity, "Akun Xbox dikeluarkan", Toast.LENGTH_SHORT).show()
                nativeShell.refreshCurrentTab()
            }
            override fun onRefreshCatalog() {
                Toast.makeText(this@MainActivity, "Memperbarui katalog xCloud...", Toast.LENGTH_SHORT).show()
                thread {
                    val fresh = catalogClient.fetchLiveCatalog(authManager.loadState())
                    runOnUiThread {
                        nativeShell.updateCatalog(fresh)
                        Toast.makeText(this@MainActivity, "Katalog diperbarui (${fresh.size} game)", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            override fun onSelectRegion(regionName: String, ipValue: String) {
                getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE)
                    .edit().putString(keyRegionIp, ipValue).commit()
                Toast.makeText(this@MainActivity, "Region diset: $regionName", Toast.LENGTH_SHORT).show()
            }
            override fun onSelectUaMode(mode: String) {
                val cur = StreamSettings.load(this@MainActivity, profilePrefsName())
                val updated = cur.copy(spoofMode = mode)
                StreamSettings.save(this@MainActivity, profilePrefsName(), updated)
                webView.settings.userAgentString = updated.userAgent(activeClientBuild)
                Toast.makeText(this@MainActivity, "Spoof: ${updated.spoofDisplayLabel()}", Toast.LENGTH_SHORT).show()
            }
            override fun onOpenFullWebView() {
                inOAuthLoginMode = false
                nativeShell.hide()
                fluidBgView.stop()
                fluidBgView.visibility = View.GONE
                homePillBtn.visibility = View.VISIBLE
                if (!hasLoadedXbox) {
                    hasLoadedXbox = true
                    loadXboxWithSavedRegion()
                }
            }
            override fun buildAvatarView(name: String, colorHex: String, avatarPath: String, sizeDp: Int, isCurrent: Boolean): FrameLayout =
                buildProfileAvatarView(name, colorHex, avatarPath, sizeDp, isCurrent)
            override fun getProfileMeta(): Triple<String, String, String> =
                Triple(activeProfileName, activeProfileColor, activeProfileAvatarPath)
            override fun getProfileBuild(): String = activeClientBuild
            override fun getSavedRegionIp(): String =
                getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "").orEmpty()
            override fun getSavedUaMode(): String = this@MainActivity.getSavedUaMode()
            override fun getAuthState(): XboxAuthState = authManager.loadState()
            override fun getRecentGameIds(): List<String> = emptyList()
            override fun onOpenLinkCodeLogin() {
                showLinkCodeLoginDialog()
            }
            override fun onManualRefreshToken() {
                val ip = getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "").orEmpty()
                Toast.makeText(this@MainActivity, "Memperbarui token...", Toast.LENGTH_SHORT).show()
                thread {
                    val ok = authManager.tryRefreshWithRefreshToken(ip)
                    runOnUiThread {
                        if (ok) {
                            Toast.makeText(this@MainActivity, "Token berhasil diperbarui otomatis!", Toast.LENGTH_SHORT).show()
                            nativeShell.refreshCurrentTab()
                        } else {
                            authManager.clearExpiredTransferToken()
                            Toast.makeText(this@MainActivity, "Belum ada refresh_token aktif — login via Link Code agar auto-refresh selalu aktif", Toast.LENGTH_LONG).show()
                            showLinkCodeLoginDialog()
                        }
                    }
                }
            }
            override fun onOpenDebugLogs() {
                AppLogger.showLogViewerDialog(this@MainActivity)
            }
            override fun getAppVersion(): String = "8.0.0-beta40"
            override fun getStreamSettings(): StreamSettings = StreamSettings.load(this@MainActivity, profilePrefsName())
            override fun updateStreamSettings(settings: StreamSettings) {
                StreamSettings.save(this@MainActivity, profilePrefsName(), settings)
                webView.settings.userAgentString = settings.userAgent(activeClientBuild)
                val cfg = CustomThemeConfig.load(this@MainActivity)
                fluidBgView.setCustomThemeConfig(cfg)
                StreamEnhanceGlDrawer.applySettings(settings.upscaleMode, settings.sharpnessPercent)
                fluidBgView.setThemeMode(settings.appTheme)
                refreshCustomThemeBackground(settings.appTheme, cfg)
            }
            override fun onOpenCustomThemeStudio() {
                val acc = try { Color.parseColor(activeProfileColor) } catch (_: Exception) { Color.parseColor("#3B82F6") }
                val st = CustomThemeStudio(
                    context = this@MainActivity,
                    userName = activeProfileName,
                    accentColor = acc,
                    onPickMedia = {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                        try {
                            @Suppress("DEPRECATION")
                            startActivityForResult(intent, reqPickCustomThemeMedia)
                        } catch (_: Exception) {
                            Toast.makeText(this@MainActivity, "Tidak dapat membuka pemilih file", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onApply = { cfg ->
                        onCustomThemeApplied(cfg)
                    }
                )
                activeCustomStudio = st
                st.show()
            }
            override fun onCustomThemeApplied(config: CustomThemeConfig) {
                val cur = StreamSettings.load(this@MainActivity, profilePrefsName())
                val updated = cur.copy(appTheme = "custom")
                StreamSettings.save(this@MainActivity, profilePrefsName(), updated)
                fluidBgView.setCustomThemeConfig(config)
                fluidBgView.setThemeMode("custom")
                refreshCustomThemeBackground("custom", config)
                nativeShell.refreshCurrentTab()
            }
        })
        root.addView(
            nativeShell.rootView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Overlay Native WebRTC Stream Engine (Tahap 2 — SurfaceViewRenderer + Telemetry HUD)
        nativeStreamOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
            isClickable = true
            isFocusable = true
        }
        nativeStreamSurfaceContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }
        nativeStreamOverlay.addView(
            nativeStreamSurfaceContainer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val hudTopBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#B80A0F14"))
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        nativeStreamHud = hudTopBar

        val statusCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        nativeStreamStatusTv = TextView(this).apply {
            text = "SESSION • Menyiapkan stream..."
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setSingleLine(true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        nativeStreamMetaTv = TextView(this).apply {
            text = "GSSV v5 • WebRTC Native (XStreaming pipeline)"
            setTextColor(Color.parseColor("#B3FFFFFF"))
            textSize = 11f
            setSingleLine(true)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        statusCol.addView(nativeStreamStatusTv)
        statusCol.addView(nativeStreamMetaTv)
        hudTopBar.addView(statusCol)

        nativeStreamFallbackBtn = TextView(this).apply {
            text = "Fallback WebView"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#332563EB"))
                setStroke(dp(1), Color.parseColor("#663B82F6"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
            setOnClickListener { fallbackToWebViewStream() }
        }
        val streamLogBtn = TextView(this).apply {
            text = "Log"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#33F59E0B"))
                setStroke(dp(1), Color.parseColor("#66FBBF24"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
            setOnClickListener { AppLogger.showLogViewerDialog(this@MainActivity) }
        }
        hudTopBar.addView(streamLogBtn)
        hudTopBar.addView(nativeStreamFallbackBtn)

        val exitStreamBtn = TextView(this).apply {
            text = "‹ Keluar Stream"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#44EF4444"))
                setStroke(dp(1), Color.parseColor("#66F87171"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
            setOnClickListener { exitNativeStream(returnToHome = true) }
        }
        hudTopBar.addView(exitStreamBtn)

        nativeStreamOverlay.addView(
            hudTopBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(14)
                leftMargin = dp(18)
                rightMargin = dp(18)
            }
        )

        root.addView(
            nativeStreamOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Fetch live catalog in background
        thread {
            val fresh = catalogClient.fetchLiveCatalog(authManager.loadState())
            runOnUiThread { nativeShell.updateCatalog(fresh) }
        }

        // Layar penuh pemilihan profil gaya Netflix ("Siapa yang bermain?")
        profileGateOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }
        root.addView(
            profileGateOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Overlay animasi masuk profil futuristik & profesional
        profileIntroOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            isFocusable = true
            visibility = View.GONE
        }
        root.addView(
            profileIntroOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

        val skipGate = intent?.getBooleanExtra(extraSkipProfileGate, false) ?: false
        if (skipGate) {
            profileGateOverlay.visibility = View.GONE
            enterXboxNow(playIntro = true)
        } else {
            showNetflixProfileGate(allowClose = false)
        }
    }

    private fun showNativeHomeShell(withBurst: Boolean = true) {
        val accentColor = try { Color.parseColor(activeProfileColor) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        profileGateOverlay.visibility = View.GONE
        profileIntroOverlay.visibility = View.GONE
        homePillBtn.visibility = View.GONE
        cookieBtn.visibility = View.GONE

        fluidBgView.alpha = 1f
        fluidBgView.visibility = View.VISIBLE
        fluidBgView.resumeFromStream()
        try {
            val s = StreamSettings.load(this@MainActivity, profilePrefsName())
            val c = CustomThemeConfig.load(this@MainActivity)
            refreshCustomThemeBackground(s.appTheme, c)
        } catch (_: Exception) {}

        if (withBurst) {
            fluidBgView.triggerBurstToParticles(accentColor)
        } else {
            fluidBgView.setStage(FluidAuroraView.STAGE_PARTICLES, accentColor)
        }
        nativeShell.show("beranda")
    }

    private fun openOAuthLoginWebView() {
        inOAuthLoginMode = true
        inOAuthTransferMode = false
        pendingPrimaryOAuthToken = null
        webView.removeCallbacks(transferTokenTimeoutRunnable)
        nativeShell.hide()
        fluidBgView.stop()
        fluidBgView.visibility = View.GONE
        homePillBtn.visibility = View.VISIBLE
        cookieBtn.visibility = View.VISIBLE
        Toast.makeText(this, "Silakan login akun Microsoft Xbox...", Toast.LENGTH_SHORT).show()
        webView.loadUrl(XboxAuthManager.buildOAuthLoginUrl())
    }

    private fun showLinkCodeLoginDialog() {
        val pad = dp(18)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(16), pad, dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF0E172A"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#448B5CF6"))
            }
        }
        val titleTv = TextView(this).apply {
            text = "Login via Link Code Microsoft"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
        }
        val descTv = TextView(this).apply {
            text = "Buka microsoft.com/link di browser/HP lain, lalu masukkan kode di bawah. Login ini menghasilkan refresh_token agar sesi tidak mudah kedaluwarsa."
            setTextColor(Color.parseColor("#FFA9BBD4"))
            textSize = 12f
            setPadding(0, dp(6), 0, dp(12))
        }
        val codeBox = TextView(this).apply {
            text = "Meminta kode..."
            setTextColor(Color.parseColor("#FFD8B4FE"))
            textSize = 28f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(14), dp(12), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33000000"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#66A855F7"))
            }
        }
        val statusTv = TextView(this).apply {
            text = "Menghubungi login.live.com..."
            setTextColor(Color.parseColor("#FF93C5FD"))
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(12))
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val copyBtn = TextView(this).apply {
            text = "Salin Kode"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF7C3AED"))
                cornerRadius = dp(12).toFloat()
            }
        }
        val openBtn = TextView(this).apply {
            text = "Buka microsoft.com/link"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF2563EB"))
                cornerRadius = dp(12).toFloat()
            }
        }
        btnRow.addView(copyBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(openBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = dp(8)
        })
        container.addView(titleTv)
        container.addView(descTv)
        container.addView(codeBox)
        container.addView(statusTv)
        container.addView(btnRow)

        val dlg = AlertDialog.Builder(this)
            .setView(container)
            .setNegativeButton("Tutup", null)
            .create()

        var cancelled = false
        var activeUserCode = ""
        var activeVerifyUri = "https://www.microsoft.com/link"
        copyBtn.setOnClickListener {
            if (activeUserCode.isNotBlank()) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Xbox Link Code", activeUserCode))
                Toast.makeText(this, "Kode disalin: $activeUserCode", Toast.LENGTH_SHORT).show()
            }
        }
        openBtn.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(activeVerifyUri)))
            } catch (_: Exception) {
                Toast.makeText(this, "Tidak dapat membuka browser", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.setOnDismissListener { cancelled = true }
        dlg.show()

        thread {
            try {
                val session = authManager.requestDeviceCode()
                activeUserCode = session.userCode
                activeVerifyUri = session.verificationUri.ifBlank { "https://www.microsoft.com/link" }
                runOnUiThread {
                    if (!cancelled) {
                        codeBox.text = session.userCode
                        statusTv.text = "Menunggu persetujuan di ${session.verificationUri}..."
                    }
                }
                val deadline = SystemClock.elapsedRealtime() + session.expiresInSec * 1000L
                while (!cancelled && SystemClock.elapsedRealtime() < deadline) {
                    Thread.sleep(session.intervalSec * 1000L)
                    if (cancelled) break
                    val access = authManager.pollDeviceCodeOnce(session.deviceCode)
                    if (!access.isNullOrBlank()) {
                        runOnUiThread {
                            if (!cancelled) {
                                statusTv.text = "Disetujui! Menukar token GSSV..."
                                dlg.dismiss()
                                handleOAuthTokenCaptured(access)
                            }
                        }
                        break
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!cancelled) {
                        codeBox.text = "GAGAL"
                        statusTv.text = e.message ?: "Gagal meminta kode Microsoft"
                    }
                }
            }
        }
    }

    private fun handleOAuthTokenCaptured(accessToken: String) {
        webView.removeCallbacks(autoRefreshTimeoutRunnable)
        Toast.makeText(this, "Token OAuth tertangkap! Menukar token GSSV...", Toast.LENGTH_SHORT).show()
        val ip = getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "").orEmpty()
        thread {
            val st = authManager.exchangeOAuthTokenForGssv(accessToken, ip)
            runOnUiThread {
                AppLogger.i("XboxAuthManager", "OAuth exchange done: signedIn=${st.signedIn} offering=${st.offeringId} region=${st.activeRegion} status=${st.statusText}")
                val retryGame = pendingAutoRetryGame
                if (st.signedIn && retryGame != null) {
                    pendingAutoRetryGame = null
                    autoTokenRefreshInFlight = false
                    Toast.makeText(this, "Token diperbarui otomatis — melanjutkan ${retryGame.title}...", Toast.LENGTH_SHORT).show()
                    launchGameInStreamStage(retryGame)
                    return@runOnUiThread
                }
                autoTokenRefreshInFlight = false
                pendingAutoRetryGame = null
                if (st.signedIn) {
                    Toast.makeText(this, "Login Native berhasil: ${st.gamertag} (${st.offeringId})", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, st.statusText, Toast.LENGTH_LONG).show()
                }
                showNativeHomeShell(withBurst = true)
            }
        }
    }

    private fun launchGameInStreamStage(game: XCloudGameItem) {
        inOAuthLoginMode = false
        inOAuthTransferMode = false
        pendingPrimaryOAuthToken = null
        webView.removeCallbacks(transferTokenTimeoutRunnable)
        hasLoadedXbox = true
        activeStreamGame = game

        val st = authManager.loadState()
        if (!st.signedIn || (st.gsToken.isBlank() && st.f2pGsToken.isBlank())) {
            nativeShell.hide()
            Toast.makeText(this, "Token native belum aktif — membuka via WebView...", Toast.LENGTH_SHORT).show()
            fallbackToWebViewStream()
            return
        }

        // Jalankan Native WebRTC Engine (Tahap 3)
        exitNativeStream(returnToHome = false)
        activeStreamGame = game
        homePillBtn.visibility = View.GONE
        cookieBtn.visibility = View.GONE

        var cfg = StreamSettings.load(this, profilePrefsName())
        val accentClr = try { Color.parseColor(game.accentHex) } catch (_: Exception) { Color.parseColor("#3B82F6") }

        // Smooth fade-out Home widgets sambil mempertahankan partikel FluidAuroraView agar berkumpul ke tengah!
        fluidBgView.visibility = View.VISIBLE
        fluidBgView.alpha = 1f
        fluidBgView.start()
        fluidBgView.setParticleConverge(true, accentClr)
        nativeShell.rootView.animate()
            .alpha(0f)
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(360L)
            .withEndAction {
                nativeShell.hide()
                nativeShell.rootView.alpha = 1f
                nativeShell.rootView.scaleX = 1f
                nativeShell.rootView.scaleY = 1f
            }
            .start()

        val renderer = SurfaceViewRenderer(this).apply {
            setEnableHardwareScaler(false)
            alpha = 0f
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        }

        var lastVideoW = 1920
        var lastVideoH = 1080
        fun applyAspectToRenderer(mode: String) {
            val cw = nativeStreamSurfaceContainer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val ch = nativeStreamSurfaceContainer.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            val videoAspect = if (lastVideoW > 0 && lastVideoH > 0) lastVideoW.toFloat() / lastVideoH.toFloat() else (16f / 9f)
            val screenAspect = cw.toFloat() / ch.toFloat().coerceAtLeast(1f)

            val fitW: Int
            val fitH: Int
            if (screenAspect > videoAspect) {
                fitH = ch
                fitW = (ch * videoAspect).toInt().coerceAtLeast(1)
            } else {
                fitW = cw
                fitH = (cw / videoAspect).toInt().coerceAtLeast(1)
            }

            when (mode) {
                "fill" -> {
                    renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                    renderer.layoutParams = FrameLayout.LayoutParams(cw, ch, Gravity.CENTER)
                    renderer.scaleX = 1f
                    renderer.scaleY = 1f
                }
                "stretch" -> {
                    renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    renderer.layoutParams = FrameLayout.LayoutParams(fitW, fitH, Gravity.CENTER)
                    renderer.scaleX = cw.toFloat() / fitW.toFloat()
                    renderer.scaleY = ch.toFloat() / fitH.toFloat()
                }
                else -> {
                    renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                    renderer.layoutParams = FrameLayout.LayoutParams(fitW, fitH, Gravity.CENTER)
                    renderer.scaleX = 1f
                    renderer.scaleY = 1f
                }
            }
            renderer.requestLayout()
        }

        // Transparan saat loading agar FluidAuroraView & partikel berkumpul terlihat mulus
        nativeStreamOverlay.setBackgroundColor(Color.TRANSPARENT)
        nativeStreamSurfaceContainer.setBackgroundColor(Color.TRANSPARENT)
        nativeStreamSurfaceContainer.removeAllViews()
        nativeStreamSurfaceContainer.addView(
            renderer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )
        renderer.post { applyAspectToRenderer(cfg.aspectMode) }
        nativeStreamSurfaceContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (activeStreamClient != null) applyAspectToRenderer(cfg.aspectMode)
        }

        val colorVeil = View(this).apply {
            isClickable = false
            isFocusable = false
        }
        fun applyColorVeil(preset: String) {
            when (preset) {
                "clarity" -> colorVeil.setBackgroundColor(Color.argb(18, 220, 238, 255))
                "night" -> colorVeil.setBackgroundColor(Color.argb(65, 22, 12, 4))
                "vibrant" -> colorVeil.setBackgroundColor(Color.argb(20, 60, 120, 255))
                else -> colorVeil.setBackgroundColor(Color.TRANSPARENT)
            }
        }
        applyColorVeil(cfg.colorPreset)
        nativeStreamSurfaceContainer.addView(
            colorVeil,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // Live Stats HUD pill (kiri atas)
        val statsHudTv = TextView(this).apply {
            text = "FPS -- • -- • -- Mbps • -- ms • ${cfg.spoofDisplayLabel()}"
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#FFEAF2FF"))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(165, 10, 14, 22))
                cornerRadius = dp(10).toFloat()
                setStroke(1, Color.argb(80, 120, 180, 255))
            }
            visibility = View.GONE
        }

        val launchOverlay = GameLaunchFluidOverlay(
            this,
            onCancel = { exitNativeStream(returnToHome = true) },
            onFallbackWebView = { fallbackToWebViewStream() },
            onOpenLogs = { AppLogger.showLogViewerDialog(this@MainActivity) }
        )
        activeLaunchFluidOverlay = launchOverlay

        var touchCtrlRef: NativeTouchControllerView? = null
        var panelRef: InStreamControlPanel? = null

        val isF2p = game.category.equals("Gratis", ignoreCase = true) || game.badge.contains("FREE", ignoreCase = true)
        val client = XboxStreamClient(
            this,
            st,
            renderer,
            object : StreamStateListener {
                override fun onStageChanged(stage: String, detail: String) {
                    AppLogger.i("XboxStreamClient", "[$stage] ${game.title}: $detail")
                    nativeStreamStatusTv.text = "$stage • ${game.title}"
                    nativeStreamMetaTv.text = detail
                    launchOverlay.updateStage(stage, detail)
                }

                override fun onStreamConnected() {
                    AppLogger.i("XboxStreamClient", "[PLAYING] ${game.title} terhubung (${cfg.spoofDisplayLabel()})")
                    nativeStreamStatusTv.text = "PLAYING • ${game.title}"
                    nativeStreamMetaTv.text = cfg.spoofBadge()
                    nativeStreamHud.visibility = View.GONE

                    nativeStreamOverlay.setBackgroundColor(Color.BLACK)
                    nativeStreamSurfaceContainer.setBackgroundColor(Color.BLACK)
                    renderer.animate().alpha(1f).setDuration(320L).start()
                    applyAspectToRenderer(cfg.aspectMode)

                    if (cfg.touchEnabled) touchCtrlRef?.visibility = View.VISIBLE
                    if (cfg.showStatsHud) statsHudTv.visibility = View.VISIBLE

                    // Ledakkan partikel FluidAuroraView keluar & fade out overlay loading
                    activeStreamTitleForRecord = game.title
                    fluidBgView.triggerConvergeBurstOut()
                    // Beri waktu 420ms agar ledakan shockwave & partikel terlihat penuh sebelum masuk stream
                    fluidBgView.postDelayed({
                        launchOverlay.completeAndFadeOut {
                            fluidBgView.animate().alpha(0f).setDuration(340L).withEndAction {
                                fluidBgView.pauseForStream()
                                fluidBgView.visibility = View.GONE
                                fluidBgView.alpha = 1f
                                try {
                                    (customBgImageView.drawable as? android.graphics.drawable.AnimatedImageDrawable)?.stop()
                                    customBgImageView.visibility = View.GONE
                                    customBgDimView.visibility = View.GONE
                                } catch (_: Exception) {}
                            }.start()
                        }
                    }, 420L)
                }

                override fun onStreamFailed(reason: String) {
                    AppLogger.e("XboxStreamClient", "[GAGAL] ${game.title}: $reason")
                    val isTokenExpired = reason.contains("MsaVeto", true) ||
                        reason.contains("UserNeedsToSignInAgainWithMSA", true) ||
                        reason.contains("Expired token", true)
                    if (isTokenExpired && !autoTokenRefreshInFlight) {
                        autoTokenRefreshInFlight = true
                        pendingAutoRetryGame = game
                        launchOverlay.updateStage("SESSION", "Token kedaluwarsa — memperbarui otomatis di latar belakang...")
                        AppLogger.i("XboxAuthManager", "Auto-refreshing expired OAuth & TRANSFER_TOKEN (refresh_token first)...")
                        val savedIp = getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "").orEmpty()
                        thread {
                            val ok = authManager.tryRefreshWithRefreshToken(savedIp)
                            runOnUiThread {
                                if (ok) {
                                    val retry = pendingAutoRetryGame
                                    pendingAutoRetryGame = null
                                    autoTokenRefreshInFlight = false
                                    if (retry != null) {
                                        Toast.makeText(this@MainActivity, "Token diperbarui via refresh_token — melanjutkan ${retry.title}...", Toast.LENGTH_SHORT).show()
                                        launchGameInStreamStage(retry)
                                    }
                                } else {
                                    authManager.clearExpiredTransferToken()
                                    webView.settings.userAgentString = resolveUserAgent("edge")
                                    inOAuthLoginMode = true
                                    inOAuthTransferMode = false
                                    webView.removeCallbacks(autoRefreshTimeoutRunnable)
                                    webView.postDelayed(autoRefreshTimeoutRunnable, 12000L)
                                    webView.loadUrl(XboxAuthManager.buildOAuthLoginUrl())
                                }
                            }
                        }
                        return
                    }
                    autoTokenRefreshInFlight = false
                    pendingAutoRetryGame = null
                    nativeStreamStatusTv.text = "GAGAL • ${game.title}"
                    nativeStreamMetaTv.text = "$reason"
                    launchOverlay.updateStage("GAGAL", reason)
                    Toast.makeText(this@MainActivity, "Stream gagal: $reason", Toast.LENGTH_LONG).show()
                }

                override fun onStatsUpdated(stats: StreamStats) {
                    latestStreamStats = stats
                    if (stats.width > 0 && stats.height > 0 && (stats.width != lastVideoW || stats.height != lastVideoH)) {
                        lastVideoW = stats.width
                        lastVideoH = stats.height
                        if (cfg.aspectMode == "stretch") applyAspectToRenderer("stretch")
                    }
                    if (statsHudTv.visibility == View.VISIBLE) {
                        val res = if (stats.width > 0) "${stats.width}x${stats.height}" else "--"
                        val mbps = String.format("%.1f", stats.bitrateMbps)
                        val lossTag = if (stats.packetLoss > 0) "${stats.packetLoss}/s(${String.format("%.1f", stats.lossPercent)}%)" else "0/s"
                        statsHudTv.text = "${stats.fps}fps • $res • ${mbps}Mbps • ${stats.rttMs}ms • loss:$lossTag • ${stats.codec} • ${cfg.spoofDisplayLabel()}"
                    }
                    panelRef?.updateLiveStats(stats)
                }
            },
            streamSettings = cfg
        )
        activeStreamClient = client

        val touchCtrl = NativeTouchControllerView(
            this,
            onStateChanged = { mask, lx, ly, rx, ry, lt, rt ->
                client.updateGamepadState(mask, lx, ly, rx, ry, lt, rt)
            },
            onLayoutSaved = { json ->
                cfg = cfg.copy(touchLayoutJson = json)
                StreamSettings.save(this@MainActivity, profilePrefsName(), cfg)
            }
        ).apply {
            importLayoutJson(cfg.touchLayoutJson)
            applyConfig(cfg.touchOpacity, cfg.touchScale, cfg.hapticEnabled, cfg.dynamicAnalog)
            visibility = View.GONE
        }
        touchCtrlRef = touchCtrl
        activeTouchController = touchCtrl
        nativeStreamSurfaceContainer.addView(
            touchCtrl,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        nativeStreamSurfaceContainer.addView(
            statsHudTv,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply { setMargins(dp(12), dp(12), dp(12), dp(12)) }
        )

        // Big 3-tab In-Stream Control Panel (dibuka oleh tombol Back HP — tanpa tombol panel mengambang!)
        val panel = InStreamControlPanel(
            this,
            gameTitle = game.title,
            onClose = { panelRef?.closePanel() },
            onUpdateSettings = { updated ->
                cfg = updated
                StreamSettings.save(this@MainActivity, profilePrefsName(), cfg)
            },
            onToggleTouch = { enabled ->
                touchCtrl.visibility = if (enabled) View.VISIBLE else View.GONE
            },
            onTouchConfigChanged = { opacity, scale, haptic, dynAnalog ->
                touchCtrl.applyConfig(opacity, scale, haptic, dynAnalog)
            },
            onEnterEditLayout = {
                touchCtrl.visibility = View.VISIBLE
                touchCtrl.setEditMode(true)
            },
            onResetLayout = {
                touchCtrl.resetLayout()
                Toast.makeText(this@MainActivity, "Layout kontrol di-reset ke default", Toast.LENGTH_SHORT).show()
            },
            onAspectChanged = { mode ->
                applyAspectToRenderer(mode)
            },
            onColorPresetChanged = { preset ->
                applyColorVeil(preset)
            },
            onStatsHudToggled = { show ->
                statsHudTv.visibility = if (show) View.VISIBLE else View.GONE
            },
            onMuteToggled = { muted ->
                client.setMuted(muted)
            },
            onQuickButton = { bit ->
                client.sendQuickButtonPress(bit)
            },
            onSyncKeyframe = {
                client.requestKeyframe()
                Toast.makeText(this@MainActivity, "Keyframe diminta", Toast.LENGTH_SHORT).show()
            },
            onScreenshot = {
                takeNativeStreamScreenshot(renderer, game.title)
            },
            onToggleRecord = {
                if (ScreenRecorderHelper.isRecording) {
                    val saved = client.stopCloudRecording()
                    Toast.makeText(
                        this@MainActivity,
                        if (saved != null) "Rekaman cloud disimpan: Movies/xCloudSuite/$saved" else "Rekaman cloud dihentikan",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    pendingRecordClient = client
                    pendingRecordFps = cfg.recordFps
                    pendingRecordBitrate = cfg.recordBitrateMbps
                    activeStreamTitleForRecord = game.title
                    panelRef?.closePanel()
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        val hasAudioPerm = androidx.core.content.ContextCompat.checkSelfPermission(
                            this@MainActivity, android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (!hasAudioPerm) {
                            androidx.core.app.ActivityCompat.requestPermissions(
                                this@MainActivity,
                                arrayOf(android.Manifest.permission.RECORD_AUDIO),
                                ScreenRecorderHelper.REQ_RECORD_AUDIO_PERM
                            )
                        } else {
                            ScreenRecorderHelper.requestAudioCapturePermission(this@MainActivity)
                        }
                    } else {
                        val ok = client.startCloudRecording(cfg.recordFps, cfg.recordBitrateMbps, game.title)
                        Toast.makeText(
                            this@MainActivity,
                            if (ok) "● Merekam stream cloud (${cfg.recordFps} FPS • ${cfg.recordBitrateMbps} Mbps)" else "Stream video belum siap",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onOpenLogs = {
                AppLogger.showLogViewerDialog(this@MainActivity)
            },
            onFallbackWebView = {
                fallbackToWebViewStream()
            },
            onExitStream = {
                exitNativeStream(returnToHome = true)
            }
        )
        panelRef = panel
        activeInStreamPanel = panel
        nativeStreamSurfaceContainer.addView(
            panel,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )

        // Overlay teks & ring loading transparan di atas FluidAuroraView
        nativeStreamSurfaceContainer.addView(
            launchOverlay,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        launchOverlay.startLaunch(game.title, game.accentHex, cfg.spoofBadge())

        nativeStreamStatusTv.text = "SESSION • ${game.title}"
        nativeStreamMetaTv.text = cfg.spoofBadge()
        nativeStreamHud.visibility = View.GONE
        nativeStreamOverlay.visibility = View.VISIBLE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        client.start(game.id, preferF2p = isF2p, gameTitle = game.title)
    }

    private fun takeNativeStreamScreenshot(renderer: SurfaceViewRenderer, gameTitle: String) {
        if (renderer.width <= 0 || renderer.height <= 0) {
            Toast.makeText(this, "Frame belum siap untuk screenshot", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val bmp = Bitmap.createBitmap(renderer.width, renderer.height, Bitmap.Config.ARGB_8888)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                PixelCopy.request(renderer, bmp, { result ->
                    if (result == PixelCopy.SUCCESS) {
                        val safe = gameTitle.replace(Regex("[^a-zA-Z0-9]+"), "_").take(24)
                        val fn = "xcloud_${safe}_${System.currentTimeMillis()}.png"
                        try {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, fn)
                                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/xCloudBlood")
                                }
                            }
                            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            if (uri != null) {
                                contentResolver.openOutputStream(uri)?.use { out ->
                                    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                                }
                                Toast.makeText(this, "Screenshot tersimpan: $fn", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(this, "Gagal simpan screenshot: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(this, "PixelCopy gagal (kode $result)", Toast.LENGTH_SHORT).show()
                    }
                }, Handler(Looper.getMainLooper()))
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Screenshot error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun exitNativeStream(returnToHome: Boolean) {
        try { fluidBgView.setParticleConverge(false, Color.parseColor("#3B82F6")) } catch (_: Exception) {}
        try { activeTouchController?.resetAllInputs() } catch (_: Exception) {}
        activeTouchController = null
        try { activeLaunchFluidOverlay?.hideImmediate() } catch (_: Exception) {}
        activeLaunchFluidOverlay = null
        activeInStreamPanel = null
        try {
            activeStreamClient?.stop()
        } catch (_: Exception) {}
        activeStreamClient = null
        try {
            nativeStreamSurfaceContainer.removeAllViews()
        } catch (_: Exception) {}
        nativeStreamOverlay.setBackgroundColor(Color.BLACK)
        nativeStreamOverlay.visibility = View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (returnToHome) {
            showNativeHomeShell(withBurst = false)
        }
    }

    private fun fallbackToWebViewStream() {
        val game = activeStreamGame
        exitNativeStream(returnToHome = false)
        if (game == null) {
            showNativeHomeShell(withBurst = false)
            return
        }
        homePillBtn.visibility = View.VISIBLE
        cookieBtn.visibility = View.GONE
        val accent = try { Color.parseColor(game.accentHex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        fluidBgView.alpha = 1f
        fluidBgView.visibility = View.VISIBLE
        fluidBgView.setStage(FluidAuroraView.STAGE_LOADING, accent)
        fluidBgView.start()

        val ip = getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "").orEmpty()
        val headers = mutableMapOf<String, String>()
        if (ip.isNotBlank()) headers["X-Forwarded-For"] = ip
        if (headers.isNotEmpty()) webView.loadUrl(game.launchUrl, headers) else webView.loadUrl(game.launchUrl)
        Toast.makeText(this, "Fallback WebView: ${game.title}", Toast.LENGTH_SHORT).show()

        fallbackVeilRunnable?.let { profileIntroOverlay.removeCallbacks(it) }
        val veilTask = Runnable {
            fluidBgView.animate().alpha(0f).setDuration(420L).withEndAction {
                fluidBgView.stop()
                fluidBgView.visibility = View.GONE
                fluidBgView.alpha = 1f
            }.start()
        }
        fallbackVeilRunnable = veilTask
        profileIntroOverlay.postDelayed(veilTask, 1600L)
    }

    private fun enterXboxNow(playIntro: Boolean = true) {
        profileGateOverlay.visibility = View.GONE
        if (!hasLoadedXbox) {
            hasLoadedXbox = true
            loadXboxWithSavedRegion()
        }
        if (playIntro) {
            playFuturisticProfileIntro()
        } else {
            showNativeHomeShell(withBurst = true)
        }
    }

    private fun playFuturisticProfileIntro() {
        loadActiveProfileMeta()
        val accentHex = try {
            Color.parseColor(activeProfileColor)
            activeProfileColor
        } catch (_: Exception) {
            "#60A5FA"
        }
        val accentColor = Color.parseColor(accentHex)

        // Nyalakan / lanjutkan live fluid background & morph halus ke Stage 1 (Loading)
        fluidBgView.alpha = 1f
        fluidBgView.visibility = View.VISIBLE
        fluidBgView.setStage(FluidAuroraView.STAGE_LOADING, accentColor)
        fluidBgView.start()

        profileIntroOverlay.handler?.removeCallbacksAndMessages(null)
        profileIntroOverlay.removeAllViews()
        profileIntroOverlay.background = null
        profileIntroOverlay.alpha = 1f
        profileIntroOverlay.scaleX = 1f
        profileIntroOverlay.scaleY = 1f
        profileIntroOverlay.visibility = View.VISIBLE

        // Top bar tipis agar layar widescreen terasa seimbang
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(28), dp(16), dp(28), dp(12))
            alpha = 0f
        }
        val brandTv = TextView(this).apply {
            text = "xCloud Suite"
            setTextColor(Color.parseColor("#E6F1F5F9"))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.03f
        }
        topBar.addView(brandTv)
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val sessionTag = TextView(this).apply {
            text = "Memuat Sesi"
            setTextColor(Color.parseColor("#FFC5D6EC"))
            textSize = 11f
            setPadding(dp(11), dp(4), dp(11), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#240A1220"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        topBar.addView(sessionTag)
        profileIntroOverlay.addView(
            topBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Konten tengah
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(36), dp(20), dp(36), dp(12))
        }

        // Avatar bersih di atas fluid background (tanpa cincin hollow kaku)
        val avatarSize = 104
        val avatarView = buildProfileAvatarView(
            activeProfileName,
            accentHex,
            activeProfileAvatarPath,
            avatarSize,
            isCurrent = false
        ).apply {
            alpha = 0f
            scaleX = 0.88f
            scaleY = 0.88f
            translationY = dp(8).toFloat()
        }
        val subtleRim = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(2), Color.parseColor("#99FFFFFF"))
            }
        }
        avatarView.addView(
            subtleRim,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        centerCol.addView(
            avatarView,
            LinearLayout.LayoutParams(dp(avatarSize), dp(avatarSize)).apply { bottomMargin = dp(20) }
        )

        // Stage teks penuh MATCH_PARENT (bebas truncation!)
        val textStage = FrameLayout(this)

        // === FASE 1: Loading Awal (0ms -> 2250ms) ===
        val loadingGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 1f
        }
        val loadTitleTv = TextView(this).apply {
            text = "Menyiapkan ruang bermain"
            setTextColor(Color.WHITE)
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dp(8).toFloat()
        }
        loadingGroup.addView(
            loadTitleTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val loadStatusTv = TextView(this).apply {
            text = "Mengisolasi cookie & cache untuk $activeProfileName..."
            setTextColor(Color.parseColor("#FFC5D4E8"))
            textSize = 12.5f
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dp(8).toFloat()
            setPadding(0, dp(5), 0, dp(16))
        }
        loadingGroup.addView(
            loadStatusTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val barTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#33FFFFFF"))
                cornerRadius = dp(3).toFloat()
            }
        }
        val barFill = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(
                    Color.parseColor("#FFBFD7FF"),
                    Color.WHITE
                )
            ).apply {
                cornerRadius = dp(3).toFloat()
            }
            pivotX = 0f
            scaleX = 0f
        }
        barTrack.addView(
            barFill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        loadingGroup.addView(barTrack, LinearLayout.LayoutParams(dp(290), dp(4)))

        textStage.addView(
            loadingGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        // === FASE 2: "Selamat datang, [Nama Profil]" (2250ms -> 4450ms) ===
        val welcomeGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
            visibility = View.INVISIBLE
        }
        val welcomeTv = TextView(this).apply {
            text = "Selamat datang,"
            setTextColor(Color.parseColor("#FFD2DFEF"))
            textSize = 18f
            gravity = Gravity.CENTER
            letterSpacing = 0.03f
            alpha = 0f
            translationY = dp(10).toFloat()
        }
        welcomeGroup.addView(
            welcomeTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val nameTv = TextView(this).apply {
            text = activeProfileName
            setTextColor(Color.WHITE)
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
            alpha = 0f
            translationY = dp(12).toFloat()
            setPadding(0, dp(2), 0, dp(8))
        }
        welcomeGroup.addView(
            nameTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val accentRule = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99E2E8F0"))
                cornerRadius = dp(2).toFloat()
            }
            alpha = 0f
            scaleX = 0.25f
        }
        welcomeGroup.addView(
            accentRule,
            LinearLayout.LayoutParams(dp(44), dp(2)).apply { bottomMargin = dp(10) }
        )

        val readySubTv = TextView(this).apply {
            text = "Sesi terisolasi siap digunakan"
            setTextColor(Color.parseColor("#FFB4C6DF"))
            textSize = 12f
            gravity = Gravity.CENTER
            alpha = 0f
        }
        welcomeGroup.addView(
            readySubTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        textStage.addView(
            welcomeGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        centerCol.addView(
            textStage,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(136))
        )

        profileIntroOverlay.addView(
            centerCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val decel = DecelerateInterpolator()
        val smooth = AccelerateDecelerateInterpolator()

        topBar.animate().alpha(1f).setDuration(420L).setInterpolator(decel).start()
        avatarView.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(60L).setDuration(520L).setInterpolator(decel).start()
        loadTitleTv.animate().alpha(1f).translationY(0f).setStartDelay(140L).setDuration(460L).setInterpolator(decel).start()
        loadStatusTv.animate().alpha(1f).translationY(0f).setStartDelay(240L).setDuration(460L).setInterpolator(decel).start()
        barFill.animate().scaleX(1f).setStartDelay(280L).setDuration(1850L).setInterpolator(smooth).start()

        // Pertengahan loading: fluid morph sedikit lebih cepat & teks status update
        profileIntroOverlay.postDelayed({
            loadStatusTv.animate().alpha(0f).setDuration(180L).withEndAction {
                loadStatusTv.text = "Menghubungkan ke Xbox Cloud Gaming..."
                loadStatusTv.animate().alpha(1f).setDuration(220L).start()
            }.start()
        }, 1250L)

        // Transisi ke Fase 2: fluid background morph halus ke mode Welcome yang lapang & tenang
        profileIntroOverlay.postDelayed({
            fluidBgView.setStage(FluidAuroraView.STAGE_WELCOME, accentColor)
            sessionTag.text = "Sesi Siap"

            loadingGroup.animate()
                .alpha(0f)
                .translationY(dp(-8).toFloat())
                .setDuration(280L)
                .setInterpolator(decel)
                .withEndAction { loadingGroup.visibility = View.GONE }
                .start()

            avatarView.animate().scaleX(1.04f).scaleY(1.04f).setDuration(560L).setInterpolator(decel).start()

            welcomeGroup.visibility = View.VISIBLE
            welcomeGroup.alpha = 1f

            welcomeTv.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(160L)
                .setDuration(480L)
                .setInterpolator(decel)
                .start()

            nameTv.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(290L)
                .setDuration(560L)
                .setInterpolator(decel)
                .start()

            accentRule.animate()
                .alpha(1f)
                .scaleX(1f)
                .setStartDelay(440L)
                .setDuration(420L)
                .setInterpolator(decel)
                .start()

            readySubTv.animate()
                .alpha(1f)
                .setStartDelay(520L)
                .setDuration(420L)
                .setInterpolator(decel)
                .start()
        }, 2250L)

        // Setelah sapaan selesai: LEDAKKAN aurora menjadi live particle field & tampilkan Native Home Stage!
        profileIntroOverlay.postDelayed({
            fluidBgView.triggerBurstToParticles(accentColor)
            nativeShell.show("beranda")

            profileIntroOverlay.animate()
                .alpha(0f)
                .setDuration(460L)
                .setInterpolator(decel)
                .withEndAction {
                    profileIntroOverlay.visibility = View.GONE
                    profileIntroOverlay.scaleX = 1f
                    profileIntroOverlay.scaleY = 1f
                    profileIntroOverlay.alpha = 1f
                }
                .start()
        }, 4350L)
    }

    private fun switchToProfileAndRestart(profileId: String, accentHex: String? = null) {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        gp.edit().putString(keyActiveProfile, profileId).commit()

        val targetColor = try {
            if (!accentHex.isNullOrBlank()) Color.parseColor(accentHex) else Color.parseColor("#3B82F6")
        } catch (_: Exception) {
            Color.parseColor("#3B82F6")
        }

        // Morph fluid background terlebih dahulu & fade-out kartu agar perpindahan terasa mulus tanpa black flash
        try {
            fluidBgView.alpha = 1f
            fluidBgView.visibility = View.VISIBLE
            fluidBgView.setStage(FluidAuroraView.STAGE_LOADING, targetColor)
            fluidBgView.start()
        } catch (_: Exception) {}

        profileGateOverlay.animate()
            .alpha(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        profileGateOverlay.postDelayed({
            val restartIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (restartIntent != null) {
                restartIntent.putExtra(extraSkipProfileGate, true)
                restartIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
                startActivity(restartIntent)
            }
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            finishAffinity()
            exitProcess(0)
        }, 230L)
    }

    private fun loadScaledBitmapFromFile(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val f = File(path)
        if (!f.exists() || f.length() == 0L) return null
        return try {
            BitmapFactory.decodeFile(f.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveAvatarUriToFile(uri: Uri, targetName: String): String? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sample = 1
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxDim / sample > 1024) sample *= 2

            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val rawBmp = contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return null

            val side = minOf(rawBmp.width, rawBmp.height).coerceAtLeast(1)
            val startX = ((rawBmp.width - side) / 2).coerceAtLeast(0)
            val startY = ((rawBmp.height - side) / 2).coerceAtLeast(0)
            val square = Bitmap.createBitmap(rawBmp, startX, startY, side, side)
            val scaled = Bitmap.createScaledBitmap(square, 256, 256, true)
            val outFile = File(getPfpDir(), "$targetName.png")
            FileOutputStream(outFile).use { fos ->
                scaled.compress(Bitmap.CompressFormat.PNG, 92, fos)
            }
            if (!scaled.isRecycled && scaled !== square && scaled !== rawBmp) scaled.recycle()
            if (!square.isRecycled && square !== rawBmp) square.recycle()
            if (!rawBmp.isRecycled) rawBmp.recycle()
            outFile.absolutePath
        } catch (e: Exception) {
            Log.e("XCSWebView", "saveAvatarUriToFile error", e)
            null
        }
    }

    private fun updateProfileAvatarPath(profileId: String, avatarPath: String) {
        val arr = getProfilesArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == profileId) {
                o.put("avatarPath", avatarPath)
                break
            }
        }
        saveProfilesArray(arr)
        if (profileId == activeProfileId) {
            activeProfileAvatarPath = avatarPath
        }
    }

    private fun launchImagePicker(requestCode: Int) {
        val pickIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(pickIntent, "Pilih Foto Profil"), requestCode)
        } catch (_: Exception) {
            Toast.makeText(this, "Tidak ada aplikasi galeri tersedia", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == ScreenRecorderHelper.REQ_RECORD_AUDIO_PERM) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted && android.os.Build.VERSION.SDK_INT >= 29) {
                ScreenRecorderHelper.requestAudioCapturePermission(this)
            } else {
                val c = pendingRecordClient ?: return
                val ok = c.startCloudRecording(pendingRecordFps, pendingRecordBitrate, activeStreamTitleForRecord)
                Toast.makeText(
                    this,
                    if (ok) "● Merekam stream cloud (video saja — izin audio ditolak)" else "Stream video belum siap",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == ScreenRecorderHelper.REQ_AUDIO_CAPTURE) {
            val c = pendingRecordClient ?: return
            pendingRecordClient = null
            if (resultCode == Activity.RESULT_OK && data != null) {
                val ok = c.startCloudRecording(
                    pendingRecordFps, pendingRecordBitrate, activeStreamTitleForRecord,
                    projectionResultCode = resultCode, projectionData = data
                )
                Toast.makeText(
                    this,
                    if (ok) "● Merekam cloud + audio internal (${pendingRecordFps} FPS • ${pendingRecordBitrate} Mbps)" else "Stream video belum siap",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                val ok = c.startCloudRecording(pendingRecordFps, pendingRecordBitrate, activeStreamTitleForRecord)
                Toast.makeText(
                    this,
                    if (ok) "● Merekam video cloud saja (tanpa audio)" else "Stream video belum siap",
                    Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return

        if (requestCode == reqPickAvatarExisting) {
            val pid = pendingAvatarProfileId ?: return
            val savedPath = saveAvatarUriToFile(uri, pid)
            if (savedPath != null) {
                updateProfileAvatarPath(pid, savedPath)
                Toast.makeText(this, "Foto profil diperbarui", Toast.LENGTH_SHORT).show()
                if (profileGateOverlay.visibility == View.VISIBLE) {
                    showNetflixProfileGate(allowClose = hasLoadedXbox)
                }
            } else {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == reqPickCustomThemeMedia) {
            val saved = saveCustomThemeMediaUri(uri)
            if (saved != null) {
                val (path, isGif) = saved
                activeCustomStudio?.onMediaPicked(path, isGif)
                Toast.makeText(this, if (isGif) "GIF animasi dimuat — geser preview untuk crop!" else "Foto dimuat — geser preview untuk crop!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Gagal memuat foto/GIF", Toast.LENGTH_SHORT).show()
            }
        } else if (requestCode == reqPickAvatarNew) {
            val tempName = "tmp_" + UUID.randomUUID().toString().replace("-", "").take(8)
            val savedPath = saveAvatarUriToFile(uri, tempName)
            if (savedPath != null) {
                pendingNewProfileTempPath = savedPath
                val bmp = loadScaledBitmapFromFile(savedPath)
                val iv = pendingNewProfilePreview
                if (bmp != null && iv != null) {
                    iv.setImageBitmap(bmp)
                    iv.visibility = View.VISIBLE
                }
            } else {
                Toast.makeText(this, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun applyRoundedOutline(view: View, radiusPx: Float) {
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
    }

    private fun buildProfileAvatarView(pname: String, pcolor: String, avatarPath: String, sizeDp: Int, isCurrent: Boolean): FrameLayout {
        val frame = FrameLayout(this)
        val radius = dp(18).toFloat()
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor(pcolor))
            cornerRadius = radius
            setStroke(dp(if (isCurrent) 2 else 1), Color.parseColor(if (isCurrent) "#FFFFFFFF" else "#2AFFFFFF"))
        }
        frame.background = bg

        val bmp = loadScaledBitmapFromFile(avatarPath)
        if (bmp != null) {
            val iv = ImageView(this).apply {
                setImageBitmap(bmp)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            applyRoundedOutline(iv, radius)
            frame.addView(
                iv,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            // Tambahkan bingkai putih tipis di atas foto untuk profil aktif
            if (isCurrent) {
                val borderOverlay = View(this).apply {
                    background = GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = radius
                        setStroke(dp(2), Color.parseColor("#FFFFFFFF"))
                    }
                }
                frame.addView(
                    borderOverlay,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
            }
        } else {
            val initial = TextView(this).apply {
                text = pname.take(1).uppercase(Locale.ROOT)
                setTextColor(Color.WHITE)
                textSize = (sizeDp * 0.36f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            frame.addView(
                initial,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        return frame
    }

    private fun showNetflixProfileGate(allowClose: Boolean) {
        val activeAccent = try { Color.parseColor(activeProfileColor) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        fluidBgView.alpha = 1f
        fluidBgView.visibility = View.VISIBLE
        fluidBgView.setStage(FluidAuroraView.STAGE_PICKER, activeAccent)
        fluidBgView.start()

        profileGateOverlay.removeAllViews()
        profileGateOverlay.background = null
        profileGateOverlay.alpha = 1f
        profileGateOverlay.visibility = View.VISIBLE

        val arr = getProfilesArray()
        val profileCount = arr.length()
        val totalTiles = profileCount + 1 // +1 untuk kartu Tambah

        // Kalkulasi responsif: <= 8 kartu muat 1 layar penuh; 9+ scroll horizontal dari paling kiri (START) tanpa terpotong!
        val dm = resources.displayMetrics
        val density = if (dm.density > 0f) dm.density else 1f
        val screenWidthDp = (dm.widthPixels / density).toInt().coerceAtLeast(360)
        val outerSideDp = 24
        val dockPadDp = 12
        val tileGapDp = if (totalTiles >= 7) 8 else 12
        val cardPadDp = if (totalTiles >= 7) 6 else 8
        val usableWidthDp = (screenWidthDp - (outerSideDp * 2) - (dockPadDp * 2) - 8).coerceAtLeast(280)

        val useScroll = totalTiles > 8
        val fitCount = if (useScroll) 8 else totalTiles
        val rawTileDp = ((usableWidthDp - (tileGapDp * (fitCount - 1))) / fitCount) - (cardPadDp * 2)
        val tileSize = if (useScroll) 78 else rawTileDp.coerceIn(58, 102)
        val cardWidthDp = tileSize + (cardPadDp * 2)

        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(outerSideDp), dp(14), dp(outerSideDp), dp(12))
        }

        // Top Bar konsol
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(6), 0)
        }
        val brandTv = TextView(this).apply {
            text = "xCloud Suite"
            setTextColor(Color.parseColor("#FFF1F5F9"))
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.02f
        }
        topBar.addView(brandTv)

        val countBadge = TextView(this).apply {
            text = "$profileCount Profil"
            setTextColor(Color.parseColor("#FFC5D6EC"))
            textSize = 11f
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#240A1220"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        topBar.addView(countBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(10) })

        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val modeHint = TextView(this).apply {
            text = if (manageProfilesMode) "Mode Kelola" else "Mode Isolasi • Siap"
            setTextColor(Color.parseColor(if (manageProfilesMode) "#FF93C5FD" else "#FFC5D6EC"))
            textSize = 11f
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#240A1220"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#2AFFFFFF"))
            }
        }
        topBar.addView(modeHint)

        rootCol.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        rootCol.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Header
        val headerBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(14))
            alpha = 0f
            translationY = dp(8).toFloat()
        }
        val title = TextView(this).apply {
            text = if (manageProfilesMode) "Kelola Profil" else "Siapa yang bermain?"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        headerBlock.addView(title)

        val subtitle = TextView(this).apply {
            text = if (manageProfilesMode) {
                "Ketuk profil untuk ubah nama, ganti foto, atau hapus"
            } else {
                "Pilih akun untuk masuk ke sesi xCloud terisolasi"
            }
            setTextColor(Color.parseColor("#FFBACBE2"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
        }
        headerBlock.addView(subtitle)
        rootCol.addView(headerBlock)

        // Dock kaca MATCH_PARENT saat scroll (9+ kartu) agar profil #1 tidak pernah terpotong di kiri!
        val dockFrame = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(dockPadDp), dp(14), dp(dockPadDp), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#380B1324"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            alpha = 0f
            translationY = dp(10).toFloat()
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (useScroll) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
            if (useScroll) {
                setPadding(dp(6), 0, dp(6), 0)
            }
        }

        for (i in 0 until profileCount) {
            val o = arr.optJSONObject(i) ?: continue
            val pid = o.optString("id")
            val pname = o.optString("name", "Profil")
            val pcolor = o.optString("color", avatarColors[i % avatarColors.size])
            val avatarPath = o.optString("avatarPath", "")
            val isCurrent = (pid == activeProfileId)

            val parsedAccent = try { Color.parseColor(pcolor) } catch (_: Exception) { Color.parseColor("#60A5FA") }
            val cardBgColor = if (isCurrent) {
                Color.argb(60, Color.red(parsedAccent), Color.green(parsedAccent), Color.blue(parsedAccent))
            } else {
                Color.parseColor("#1AFFFFFF")
            }
            val cardStrokeColor = if (isCurrent) {
                Color.argb(185, Color.red(parsedAccent), Color.green(parsedAccent), Color.blue(parsedAccent))
            } else {
                Color.parseColor("#26FFFFFF")
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(cardPadDp), dp(cardPadDp), dp(cardPadDp), dp(cardPadDp))
                background = GradientDrawable().apply {
                    setColor(cardBgColor)
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(1), cardStrokeColor)
                }
            }

            val avatarBox = buildProfileAvatarView(pname, pcolor, avatarPath, tileSize, isCurrent)
            if (manageProfilesMode) {
                val editScrim = TextView(this).apply {
                    text = "EDIT"
                    setTextColor(Color.WHITE)
                    textSize = 10.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#B0050912"))
                        cornerRadius = dp(18).toFloat()
                    }
                }
                avatarBox.addView(
                    editScrim,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                )
                if (profileCount > 1) {
                    val delBadge = TextView(this).apply {
                        text = "×"
                        setTextColor(Color.WHITE)
                        textSize = 14f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(Color.parseColor("#E6EF4444"))
                            setStroke(dp(1), Color.parseColor("#99FFFFFF"))
                        }
                        setOnClickListener {
                            confirmAndDeleteProfile(pid, pname, avatarPath, isCurrent, allowClose, card)
                        }
                    }
                    avatarBox.addView(
                        delBadge,
                        FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(4)
                            rightMargin = dp(4)
                        }
                    )
                }
            }
            card.addView(avatarBox, LinearLayout.LayoutParams(dp(tileSize), dp(tileSize)))

            val nameTv = TextView(this).apply {
                text = pname
                setTextColor(if (isCurrent) Color.WHITE else Color.parseColor("#FFE2E8F0"))
                textSize = if (tileSize < 70) 11f else 12.5f
                typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(7), 0, 0)
            }
            card.addView(nameTv, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))

            val statusTv = TextView(this).apply {
                text = if (isCurrent) "AKTIF" else " "
                setTextColor(if (isCurrent) Color.WHITE else Color.TRANSPARENT)
                textSize = 8.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(dp(6), dp(1), dp(6), dp(1))
                background = if (isCurrent) {
                    GradientDrawable().apply {
                        setColor(Color.argb(145, Color.red(parsedAccent), Color.green(parsedAccent), Color.blue(parsedAccent)))
                        cornerRadius = dp(8).toFloat()
                    }
                } else null
            }
            card.addView(statusTv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) })

            card.setOnClickListener {
                if (manageProfilesMode) {
                    showEditProfileDialog(pid, pname, avatarPath, isCurrent, allowClose)
                } else {
                    if (isCurrent) {
                        enterXboxNow()
                    } else {
                        Toast.makeText(this, "Membuka profil '$pname'...", Toast.LENGTH_SHORT).show()
                        switchToProfileAndRestart(pid, pcolor)
                    }
                }
            }

            row.addView(card, LinearLayout.LayoutParams(dp(cardWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) leftMargin = dp(tileGapDp)
            })
        }

        // Kartu "+ Tambah"
        val addCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(cardPadDp), dp(cardPadDp), dp(cardPadDp), dp(cardPadDp))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18FFFFFF"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        val plusBox = TextView(this).apply {
            text = "+"
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = (tileSize * 0.36f).coerceIn(22f, 38f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1AFFFFFF"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }
        addCard.addView(plusBox, LinearLayout.LayoutParams(dp(tileSize), dp(tileSize)))

        val addLabel = TextView(this).apply {
            text = "Tambah"
            setTextColor(Color.parseColor("#FFC5D6EC"))
            textSize = if (tileSize < 70) 11f else 12.5f
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(0, dp(7), 0, 0)
        }
        addCard.addView(addLabel, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))

        val addSpacer = TextView(this).apply {
            text = " "
            textSize = 8.5f
            setPadding(dp(6), dp(1), dp(6), dp(1))
        }
        addCard.addView(addSpacer, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(3) })
        addCard.setOnClickListener { showCreateProfileDialog() }

        row.addView(addCard, LinearLayout.LayoutParams(dp(cardWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (profileCount > 0) leftMargin = dp(tileGapDp)
        })

        if (useScroll) {
            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                isFillViewport = false
                clipToPadding = false
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            }
            hScroll.addView(row, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.START or Gravity.CENTER_VERTICAL
            ))
            dockFrame.addView(hScroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            rootCol.addView(dockFrame, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        } else {
            dockFrame.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            rootCol.addView(dockFrame, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        rootCol.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Footer aksi bawah
        val footerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
        }
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val btnManage = TextView(this).apply {
            text = if (manageProfilesMode) "Selesai" else "Kelola Profil"
            setTextColor(if (manageProfilesMode) Color.parseColor("#FF0B0F17") else Color.parseColor("#FFF1F5F9"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(22), dp(9), dp(22), dp(9))
            background = GradientDrawable().apply {
                setColor(if (manageProfilesMode) Color.parseColor("#FFF1F5F9") else Color.parseColor("#280A1220"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor(if (manageProfilesMode) "#FFF1F5F9" else "#48FFFFFF"))
            }
            setOnClickListener {
                manageProfilesMode = !manageProfilesMode
                showNetflixProfileGate(allowClose = allowClose)
            }
        }
        btnRow.addView(btnManage)

        if (allowClose) {
            val btnClose = TextView(this).apply {
                text = "Kembali"
                setTextColor(Color.parseColor("#FFD2DFEF"))
                textSize = 12.5f
                setPadding(dp(18), dp(9), dp(18), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#240A1220"))
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
                setOnClickListener {
                    manageProfilesMode = false
                    profileGateOverlay.visibility = View.GONE
                    showNativeHomeShell(withBurst = false)
                }
            }
            btnRow.addView(btnClose, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(10) })
        }
        footerCol.addView(btnRow)

        val privacyNote = TextView(this).apply {
            text = if (useScroll) {
                "Geser horizontal untuk melihat semua profil • Setiap profil terisolasi"
            } else {
                "Setiap profil memiliki cookie, cache & identitas client terpisah"
            }
            setTextColor(Color.parseColor("#FFA6B7D0"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(9), 0, 0)
        }
        footerCol.addView(privacyNote)

        rootCol.addView(footerCol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        profileGateOverlay.addView(
            rootCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val decel = DecelerateInterpolator()
        headerBlock.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(decel).start()
        dockFrame.animate().alpha(1f).translationY(0f).setStartDelay(50L).setDuration(240L).setInterpolator(decel).start()
        footerCol.animate().alpha(1f).setStartDelay(100L).setDuration(220L).setInterpolator(decel).start()
    }

    private fun showCreateProfileDialog() {
        pendingNewProfileTempPath = null
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundColor(Color.parseColor("#FF111318"))
        }

        val previewRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val previewIv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF1E2430"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        applyRoundedOutline(previewIv, dp(12).toFloat())
        pendingNewProfilePreview = previewIv
        previewRow.addView(previewIv, LinearLayout.LayoutParams(dp(58), dp(58)).apply { rightMargin = dp(12) })

        val btnPickPfp = Button(this).apply {
            text = "Pilih Foto Profil (PFP)"
            isAllCaps = false
            setOnClickListener { launchImagePicker(reqPickAvatarNew) }
        }
        previewRow.addView(btnPickPfp)
        wrap.addView(previewRow)

        val nameInput = EditText(this).apply {
            hint = "Nama profil (mis. Akun 2)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FF6B7280"))
            setSingleLine(true)
            maxLines = 1
        }
        wrap.addView(nameInput)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Buat Profil Terisolasi")
            .setView(wrap)
            .setPositiveButton("Buat & Masuk") { _, _ ->
                val curArr = getProfilesArray()
                val n = nameInput.text?.toString()?.trim().orEmpty().ifEmpty { "Profil ${curArr.length() + 1}" }
                val uid = "p_" + UUID.randomUUID().toString().replace("-", "").take(10)
                val patchNum = 10 + (uid.hashCode() and 0x5F)
                val color = avatarColors[curArr.length() % avatarColors.size]
                var finalAvatar = ""
                val tempPath = pendingNewProfileTempPath
                if (!tempPath.isNullOrBlank()) {
                    val tempFile = File(tempPath)
                    if (tempFile.exists()) {
                        val dest = File(getPfpDir(), "$uid.png")
                        if (tempFile.renameTo(dest)) finalAvatar = dest.absolutePath
                        else finalAvatar = tempPath
                    }
                }
                val obj = JSONObject().apply {
                    put("id", uid)
                    put("name", n)
                    put("color", color)
                    put("build", "94.0.4606.$patchNum")
                    put("avatarPath", finalAvatar)
                }
                curArr.put(obj)
                saveProfilesArray(curArr)
                pendingNewProfilePreview = null
                pendingNewProfileTempPath = null
                manageProfilesMode = false
                switchToProfileAndRestart(uid)
            }
            .setNegativeButton("Batal") { _, _ ->
                pendingNewProfilePreview = null
                pendingNewProfileTempPath = null
            }
            .show()
    }

    private fun resetProfileSessionData(pid: String) {
        try {
            val safeSuffix = pid.replace(Regex("[^a-zA-Z0-9_]"), "_")
            getSharedPreferences("xcloud_prefs_$pid", Context.MODE_PRIVATE).edit().clear().commit()
            val webDir = File(dataDir, "app_webview_$safeSuffix")
            if (webDir.exists()) webDir.deleteRecursively()
        } catch (_: Exception) {}
    }

    private fun confirmAndDeleteProfile(
        pid: String,
        pname: String,
        avatarPath: String,
        isCurrent: Boolean,
        allowClose: Boolean,
        cardViewToAnimate: View? = null
    ) {
        val curArr = getProfilesArray()
        if (curArr.length() <= 1) {
            Toast.makeText(this, "Minimal harus ada 1 profil tersisa", Toast.LENGTH_SHORT).show()
            return
        }

        val msg = if (isCurrent) {
            "Profil aktif '$pname' beserta data sesi cookie & cache-nya akan dihapus. Aplikasi akan berpindah otomatis ke profil lain."
        } else {
            "Profil '$pname' beserta data sesi cookie & cache-nya akan dihapus permanen."
        }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Hapus Profil?")
            .setMessage(msg)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                // Fluid crimson-slate pulse di background saat menghapus
                try {
                    fluidBgView.alpha = 1f
                    fluidBgView.visibility = View.VISIBLE
                    fluidBgView.setStage(FluidAuroraView.STAGE_DELETE, Color.parseColor("#EF4444"))
                    fluidBgView.start()
                } catch (_: Exception) {}

                val performRemoval = {
                    val freshArr = getProfilesArray()
                    val nextArr = JSONArray()
                    for (i in 0 until freshArr.length()) {
                        val o = freshArr.optJSONObject(i) ?: continue
                        if (o.optString("id") != pid) nextArr.put(o)
                    }
                    saveProfilesArray(nextArr)
                    if (avatarPath.isNotBlank()) {
                        try { File(avatarPath).delete() } catch (_: Exception) {}
                    }
                    resetProfileSessionData(pid)

                    Toast.makeText(this, "Profil '$pname' dihapus", Toast.LENGTH_SHORT).show()

                    if (isCurrent && nextArr.length() > 0) {
                        val fallback = nextArr.getJSONObject(0)
                        val fbId = fallback.optString("id", "default_p1")
                        val fbColor = fallback.optString("color", "#3B82F6")
                        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
                        gp.edit().putString(keyActiveProfile, fbId).commit()
                        if (hasLoadedXbox) {
                            switchToProfileAndRestart(fbId, fbColor)
                        } else {
                            loadActiveProfileMeta()
                            showNetflixProfileGate(allowClose = allowClose)
                        }
                    } else {
                        showNetflixProfileGate(allowClose = allowClose)
                    }
                }

                if (cardViewToAnimate != null) {
                    cardViewToAnimate.animate()
                        .alpha(0f)
                        .scaleX(0.62f)
                        .scaleY(0.62f)
                        .translationY(dp(26).toFloat())
                        .setDuration(360L)
                        .setInterpolator(AccelerateDecelerateInterpolator())
                        .withEndAction {
                            profileGateOverlay.postDelayed({ performRemoval() }, 80L)
                        }
                        .start()
                } else {
                    profileGateOverlay.postDelayed({ performRemoval() }, 240L)
                }
            }
            .show()
    }

    private fun showEditProfileDialog(
        pid: String,
        currentName: String,
        avatarPath: String,
        isCurrent: Boolean,
        allowClose: Boolean
    ) {
        val arr0 = getProfilesArray()
        var currentColor = "#3B82F6"
        var buildToken = "94.0.4606.31"
        for (i in 0 until arr0.length()) {
            val o = arr0.optJSONObject(i) ?: continue
            if (o.optString("id") == pid) {
                currentColor = o.optString("color", avatarColors[i % avatarColors.size])
                buildToken = o.optString("build", buildToken)
                break
            }
        }
        var selectedColor = currentColor
        val parsedInit = try { Color.parseColor(selectedColor) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        fluidBgView.setStage(FluidAuroraView.STAGE_PICKER, parsedInit)

        // Backdrop modal gelap transparan di atas fluid background (lebih elegan dari AlertDialog default)
        val modalRoot = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#99040812"))
            isClickable = true
            isFocusable = true
            alpha = 0f
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE0E182B"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            scaleX = 0.94f
            scaleY = 0.94f
            alpha = 0f
        }

        val closeModal: () -> Unit = {
            panel.animate().alpha(0f).scaleX(0.95f).scaleY(0.95f).setDuration(160L).start()
            modalRoot.animate().alpha(0f).setDuration(180L).withEndAction {
                profileGateOverlay.removeView(modalRoot)
            }.start()
        }

        modalRoot.setOnClickListener { closeModal() }
        panel.setOnClickListener { /* tahan klik di dalam panel */ }

        // Header
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(this).apply {
            text = "Kelola Profil"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }
        headRow.addView(titleTv)
        headRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val closeBtn = TextView(this).apply {
            text = "×"
            setTextColor(Color.parseColor("#FFC5D4E8"))
            textSize = 20f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { closeModal() }
        }
        headRow.addView(closeBtn)
        panel.addView(headRow)

        val metaTv = TextView(this).apply {
            text = (if (isCurrent) "Profil Aktif • " else "") + "Client Build $buildToken"
            setTextColor(Color.parseColor("#FF93A8C6"))
            textSize = 11f
            setPadding(0, dp(2), 0, dp(12))
        }
        panel.addView(metaTv)

        // Baris atas: preview avatar + input nama + aksi PFP
        val bodyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val avatarContainer = FrameLayout(this)
        val previewBox = buildProfileAvatarView(currentName, selectedColor, avatarPath, 76, isCurrent)
        avatarContainer.addView(previewBox, FrameLayout.LayoutParams(dp(76), dp(76)))
        bodyRow.addView(avatarContainer, LinearLayout.LayoutParams(dp(76), dp(76)).apply { rightMargin = dp(16) })

        val rightCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val nameInput = EditText(this).apply {
            setText(currentName)
            hint = "Nama profil"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FF6E8099"))
            textSize = 14f
            setSingleLine(true)
            maxLines = 1
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1AFFFFFF"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        rightCol.addView(nameInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        val pfpBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        val btnChangePfp = TextView(this).apply {
            text = "Ganti Foto"
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 11.5f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1FFFFFFF"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setOnClickListener {
                pendingAvatarProfileId = pid
                closeModal()
                launchImagePicker(reqPickAvatarExisting)
            }
        }
        pfpBtnRow.addView(btnChangePfp)

        if (avatarPath.isNotBlank()) {
            val btnResetPfp = TextView(this).apply {
                text = "Hapus Foto"
                setTextColor(Color.parseColor("#FFFCA5A5"))
                textSize = 11.5f
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#24EF4444"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#44EF4444"))
                }
                setOnClickListener {
                    updateProfileAvatarPath(pid, "")
                    try { File(avatarPath).delete() } catch (_: Exception) {}
                    closeModal()
                    showNetflixProfileGate(allowClose = allowClose)
                }
            }
            pfpBtnRow.addView(btnResetPfp, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })
        }
        rightCol.addView(pfpBtnRow)
        bodyRow.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(bodyRow)

        // Color Accent Picker
        val colorLabel = TextView(this).apply {
            text = "Warna Aksen & Fluid"
            setTextColor(Color.parseColor("#FFA9BBD4"))
            textSize = 11f
            setPadding(0, dp(12), 0, dp(6))
        }
        panel.addView(colorLabel)

        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatchViews = mutableListOf<View>()
        for (hex in avatarColors) {
            val cInt = try { Color.parseColor(hex) } catch (_: Exception) { Color.BLUE }
            val sw = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(cInt)
                    setStroke(dp(if (hex.equals(selectedColor, true)) 3 else 1), Color.parseColor(if (hex.equals(selectedColor, true)) "#FFFFFFFF" else "#33FFFFFF"))
                }
            }
            sw.setOnClickListener {
                selectedColor = hex
                avatarContainer.removeAllViews()
                avatarContainer.addView(
                    buildProfileAvatarView(nameInput.text?.toString().orEmpty().ifBlank { currentName }, selectedColor, avatarPath, 76, isCurrent),
                    FrameLayout.LayoutParams(dp(76), dp(76))
                )
                for ((idx, v) in swatchViews.withIndex()) {
                    val h2 = avatarColors[idx]
                    val active = h2.equals(selectedColor, true)
                    v.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(h2))
                        setStroke(dp(if (active) 3 else 1), Color.parseColor(if (active) "#FFFFFFFF" else "#33FFFFFF"))
                    }
                }
            }
            swatchViews.add(sw)
            swatchRow.addView(sw, LinearLayout.LayoutParams(dp(26), dp(26)).apply { rightMargin = dp(10) })
        }
        panel.addView(swatchRow)

        // Baris tombol aksi bawah (Hapus / Reset Sesi / Masuk / Simpan)
        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(16), 0, 0)
        }

        if (arr0.length() > 1) {
            val btnDel = TextView(this).apply {
                text = "Hapus Profil"
                setTextColor(Color.parseColor("#FFFCA5A5"))
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#29EF4444"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor("#55EF4444"))
                }
                setOnClickListener {
                    closeModal()
                    confirmAndDeleteProfile(pid, currentName, avatarPath, isCurrent, allowClose, null)
                }
            }
            actionRow.addView(btnDel)
        }

        val btnResetSession = TextView(this).apply {
            text = "Reset Sesi"
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 12f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18FFFFFF"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#2AFFFFFF"))
            }
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Reset Sesi '$currentName'?")
                    .setMessage("Cookie & cache profil ini akan dibersihkan (nama & foto tetap aman).")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Reset") { _, _ ->
                        resetProfileSessionData(pid)
                        Toast.makeText(this@MainActivity, "Sesi '$currentName' dibersihkan", Toast.LENGTH_SHORT).show()
                        if (isCurrent) {
                            try { CookieManager.getInstance().removeAllCookies(null) } catch (_: Exception) {}
                        }
                    }
                    .show()
            }
        }
        actionRow.addView(btnResetSession, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })

        actionRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        val btnSave = TextView(this).apply {
            text = "Simpan"
            setTextColor(Color.parseColor("#FF0A0F1A"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FFF1F5F9"))
                cornerRadius = dp(12).toFloat()
            }
            setOnClickListener {
                val newName = nameInput.text?.toString()?.trim().orEmpty()
                val arr = getProfilesArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("id") == pid) {
                        if (newName.isNotEmpty()) o.put("name", newName)
                        o.put("color", selectedColor)
                        break
                    }
                }
                saveProfilesArray(arr)
                if (isCurrent) {
                    if (newName.isNotEmpty()) activeProfileName = newName
                    activeProfileColor = selectedColor
                }
                closeModal()
                showNetflixProfileGate(allowClose = allowClose)
            }
        }
        actionRow.addView(btnSave)
        panel.addView(actionRow)

        modalRoot.addView(
            panel,
            FrameLayout.LayoutParams(dp(460), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        profileGateOverlay.addView(
            modalRoot,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        modalRoot.animate().alpha(1f).setDuration(180L).start()
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220L).setInterpolator(DecelerateInterpolator()).start()
    }

    private fun savePngToGallery(base64DataUrl: String, fileName: String): Boolean {
        return try {
            val cleanB64 = base64DataUrl.substringAfter(",", base64DataUrl)
            val bytes = Base64.decode(cleanB64, Base64.DEFAULT)
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifEmpty { "xcloud-shot.png" }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/xCloudSuite")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "xCloudSuite")
                if (!dir.exists()) dir.mkdirs()
                val outFile = File(dir, safeName)
                FileOutputStream(outFile).use { it.write(bytes) }
            }
            runOnUiThread {
                Toast.makeText(this, "Screenshot tersimpan di Galeri/xCloudSuite!", Toast.LENGTH_SHORT).show()
            }
            true
        } catch (e: Exception) {
            Log.e("XCSWebView", "savePngToGallery error", e)
            runOnUiThread {
                Toast.makeText(this, "Gagal menyimpan screenshot", Toast.LENGTH_SHORT).show()
            }
            false
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildPillDrawable(isLogin: Boolean): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(if (isLogin) Color.parseColor("#E6107C10") else Color.parseColor("#B316181D"))
            setStroke(dp(1), if (isLogin) Color.parseColor("#FF4ADE80") else Color.parseColor("#66FFFFFF"))
        }
    }

    private fun isLoginPageUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val u = url.lowercase(Locale.ROOT)
        return u.contains("login.live.com") ||
            u.contains("login.microsoftonline.com") ||
            u.contains("account.live.com") ||
            u.contains("sisu.xboxlive.com") ||
            u.contains("oauth2") ||
            u.contains("signin")
    }

    private fun updateCookieButtonState(url: String?) {
        runOnUiThread {
            val onLogin = isLoginPageUrl(url)
            cookieBtn.visibility = if (onLogin) View.VISIBLE else View.GONE
            if (onLogin) {
                cookieBtn.text = "Cookie Login"
                cookieBtn.alpha = 1.0f
                cookieBtn.background = buildPillDrawable(isLogin = true)
            }
        }
    }

    private fun showCookieEditorDialog() {
        val currentUrl = webView.url ?: "https://www.xbox.com/play"

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
            setBackgroundColor(Color.parseColor("#FF111318"))
        }

        val infoText = TextView(this).apply {
            text = "Profil aktif: $activeProfileName\nPaste cookie format Cookie-Editor (JSON), Netscape (.txt), atau Header (name=value; ...)."
            setTextColor(Color.parseColor("#FFB4BCC8"))
            textSize = 11.5f
            setPadding(0, 0, 0, dp(8))
        }
        container.addView(infoText)

        val input = EditText(this).apply {
            hint = "[{\"name\":\"...\",\"value\":\"...\",\"domain\":\".live.com\",...}]"
            setHintTextColor(Color.parseColor("#FF5C6470"))
            setTextColor(Color.parseColor("#FFF1F5F9"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            minLines = 6
            maxLines = 10
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF1B1F27"))
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), Color.parseColor("#FF2E3542"))
            }
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        container.addView(input, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        val btnExport = Button(this).apply { text = "Export"; textSize = 11.5f; isAllCaps = false }
        val btnCopy = Button(this).apply { text = "Copy"; textSize = 11.5f; isAllCaps = false }
        val btnClear = Button(this).apply { text = "Clear"; textSize = 11.5f; isAllCaps = false }
        btnRow.addView(btnExport); btnRow.addView(btnCopy); btnRow.addView(btnClear)
        container.addView(btnRow)

        val scroll = ScrollView(this).apply { addView(container) }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Cookie Editor · $activeProfileName")
            .setView(scroll)
            .setPositiveButton("Import & Login", null)
            .setNegativeButton("Tutup", null)
            .create()

        btnExport.setOnClickListener {
            input.setText(exportCookiesText(currentUrl))
            Toast.makeText(this, "Cookie saat ini ditampilkan", Toast.LENGTH_SHORT).show()
        }
        btnCopy.setOnClickListener {
            val txt = input.text?.toString() ?: ""
            if (txt.isNotBlank()) {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("xcloud_cookies", txt))
                Toast.makeText(this, "Disalin ke clipboard", Toast.LENGTH_SHORT).show()
            }
        }
        btnClear.setOnClickListener {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies {
                cm.flush()
                runOnUiThread {
                    Toast.makeText(this, "Cookie profil '$activeProfileName' dihapus", Toast.LENGTH_SHORT).show()
                    input.setText("")
                }
            }
        }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text?.toString()?.trim() ?: ""
                if (raw.isEmpty()) {
                    Toast.makeText(this, "Tempel cookie terlebih dahulu", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val result = importCookiesSmart(raw, currentUrl)
                if (result.first > 0) {
                    Toast.makeText(this, "Berhasil impor ${result.first} cookie (${result.second}). Memuat Xbox...", Toast.LENGTH_LONG).show()
                    dialog.dismiss()
                    webView.tag = null
                    loadXboxWithSavedRegion()
                } else {
                    Toast.makeText(this, "Format cookie tidak terbaca", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    private fun exportCookiesText(currentUrl: String): String {
        val cm = CookieManager.getInstance()
        val urls = listOf(currentUrl, "https://www.xbox.com", "https://login.live.com", "https://login.microsoftonline.com").distinct()
        val sb = StringBuilder()
        for (u in urls) {
            val c = cm.getCookie(u)
            if (!c.isNullOrBlank()) sb.append("# ").append(u).append("\n").append(c).append("\n\n")
        }
        return if (sb.isEmpty()) "(Kosong)" else sb.toString().trim()
    }

    private fun formatHttpDate(epochSeconds: Double): String {
        val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("GMT")
        return sdf.format(Date((epochSeconds * 1000.0).toLong()))
    }

    private fun setOneCookie(
        cm: CookieManager, name: String, value: String, domainRaw: String?,
        pathRaw: String?, secure: Boolean, httpOnly: Boolean, sameSiteRaw: String?,
        expiresEpoch: Double?, fallbackUrl: String
    ): Boolean {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return false
        val isHostPrefix = cleanName.startsWith("__Host-")
        val path = if (isHostPrefix) "/" else (pathRaw?.takeIf { it.isNotBlank() } ?: "/")
        val fallbackHost = try { Uri.parse(fallbackUrl).host ?: "www.xbox.com" } catch (_: Exception) { "www.xbox.com" }
        val domainClean = (domainRaw ?: "").trim()
        val hostNoDot = if (domainClean.isNotEmpty()) domainClean.trimStart('.') else fallbackHost
        val targetUrl = "https://$hostNoDot$path"
        val parts = mutableListOf("$cleanName=$value", "Path=$path")
        if (!isHostPrefix && domainClean.isNotEmpty()) parts.add("Domain=$domainClean")
        if (expiresEpoch != null && expiresEpoch > 0) parts.add("Expires=${formatHttpDate(expiresEpoch)}")
        if (secure || isHostPrefix) parts.add("Secure")
        if (httpOnly) parts.add("HttpOnly")
        when ((sameSiteRaw ?: "").lowercase(Locale.ROOT)) {
            "no_restriction", "none" -> { parts.add("SameSite=None"); if (!parts.contains("Secure")) parts.add("Secure") }
            "lax" -> parts.add("SameSite=Lax")
            "strict" -> parts.add("SameSite=Strict")
        }
        return try { cm.setCookie(targetUrl, parts.joinToString("; ")); true } catch (_: Exception) { false }
    }

    private fun importCookiesSmart(raw: String, fallbackUrl: String): Pair<Int, String> {
        val cm = CookieManager.getInstance()
        var count = 0
        if (raw.startsWith("[") || raw.startsWith("{")) {
            try {
                val arr = if (raw.startsWith("[")) JSONArray(raw) else {
                    val obj = JSONObject(raw)
                    if (obj.has("cookies")) obj.getJSONArray("cookies") else JSONArray().put(obj)
                }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name", "")
                    val value = o.optString("value", "")
                    val hostOnly = o.optBoolean("hostOnly", false)
                    val rawDom = o.optString("domain", "")
                    val passDomain = if (hostOnly) null else rawDom
                    val urlForHost = if (hostOnly && rawDom.isNotBlank()) "https://${rawDom.trimStart('.')}/" else fallbackUrl
                    val exp = when {
                        o.optBoolean("session", false) -> null
                        o.has("expirationDate") -> o.optDouble("expirationDate", 0.0).takeIf { it > 0 }
                        o.has("expires") -> o.optDouble("expires", 0.0).takeIf { it > 0 }
                        else -> null
                    }
                    if (setOneCookie(cm, name, value, passDomain, o.optString("path", "/"), o.optBoolean("secure", true), o.optBoolean("httpOnly", false), o.optString("sameSite", ""), exp, urlForHost)) count++
                }
                cm.flush()
                if (count > 0) return Pair(count, "JSON")
            } catch (_: Exception) {}
        }
        if (raw.contains("\t")) {
            for (rawLine in raw.split(Regex("\\r?\\n"))) {
                var line = rawLine.trim()
                if (line.isEmpty()) continue
                var httpOnly = false
                if (line.startsWith("#HttpOnly_")) { httpOnly = true; line = line.removePrefix("#HttpOnly_") }
                else if (line.startsWith("#")) continue
                val cols = line.split("\t", limit = 7)
                if (cols.size < 7) continue
                if (setOneCookie(cm, cols[5].trim(), cols[6], cols[0].trim(), cols[2].trim().ifEmpty { "/" }, cols[3].equals("TRUE", true), httpOnly, null, cols[4].toDoubleOrNull()?.takeIf { it > 0 }, fallbackUrl)) count++
            }
            cm.flush()
            if (count > 0) return Pair(count, "Netscape")
        }
        if (raw.contains("=")) {
            for (pair in raw.split(";")) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                if (setOneCookie(cm, pair.substring(0, eq).trim(), pair.substring(eq + 1).trim(), null, "/", true, false, null, null, fallbackUrl)) count++
            }
            cm.flush()
            if (count > 0) return Pair(count, "Header")
        }
        return Pair(0, "Unknown")
    }

    private fun getSavedUaMode(): String =
        getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyUaMode, "tizen") ?: "tizen"

    private fun resolveUserAgent(mode: String): String =
        if (mode.equals("edge", ignoreCase = true)) uaEdgeForProfile() else uaTizenForProfile()

    private fun getSavedRegionIp(): String =
        getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).getString(keyRegionIp, "") ?: ""

    private fun loadXboxWithSavedRegion() {
        val ip = getSavedRegionIp().trim()
        val headers = mutableMapOf<String, String>()
        if (ip.matches(Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}$"))) {
            headers["X-Forwarded-For"] = ip
            headers["X-Real-IP"] = ip
        }
        if (headers.isNotEmpty()) webView.loadUrl("https://www.xbox.com/play", headers)
        else webView.loadUrl("https://www.xbox.com/play")
    }

    private fun readAssetText(path: String): String =
        assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    private fun injectExtensionSuite(view: WebView) {
        val pageKey = "xcs_loaded_" + (view.url ?: "")
        if (view.tag == pageKey) return
        view.tag = pageKey

        val polyfill = """
            (function() {
              if (window.__xcsPolyfillLoaded) return;
              window.__xcsPolyfillLoaded = true;
              const prefix = '__xcs_store_';
              const storageListeners = [];
              function emitStorageChanged(changes) {
                storageListeners.forEach(function(fn) {
                  try { fn(changes, 'local'); } catch (_) {}
                });
              }
              window.chrome = window.chrome || {};
              window.chrome.runtime = window.chrome.runtime || {
                id: 'xcloud-suite-android',
                lastError: null,
                getURL: function(p) { return p; },
                sendMessage: function(_m, cb) { if (typeof cb === 'function') cb({}); },
                onMessage: { addListener: function() {}, removeListener: function() {} }
              };
              window.chrome.storage = window.chrome.storage || {
                local: {
                  get: function(keys, cb) {
                    const out = {};
                    const arr = Array.isArray(keys) ? keys : (typeof keys === 'string' ? [keys] : Object.keys(keys || {}));
                    if (!arr.length && keys == null) {
                      for (let i = 0; i < localStorage.length; i++) {
                        const k = localStorage.key(i);
                        if (k && k.indexOf(prefix) === 0) {
                          try { out[k.slice(prefix.length)] = JSON.parse(localStorage.getItem(k)); } catch (_) {}
                        }
                      }
                    } else {
                      arr.forEach(function(k) {
                        const raw = localStorage.getItem(prefix + k);
                        if (raw != null) { try { out[k] = JSON.parse(raw); } catch (_) { out[k] = raw; } }
                        else if (keys && typeof keys === 'object' && !Array.isArray(keys) && k in keys) out[k] = keys[k];
                      });
                    }
                    if (typeof cb === 'function') { cb(out); return; }
                    return Promise.resolve(out);
                  },
                  set: function(items, cb) {
                    const changes = {};
                    Object.keys(items || {}).forEach(function(k) {
                      let oldVal = undefined;
                      try { const prev = localStorage.getItem(prefix + k); if (prev != null) oldVal = JSON.parse(prev); } catch (_) {}
                      try { localStorage.setItem(prefix + k, JSON.stringify(items[k])); } catch (_) {}
                      changes[k] = { oldValue: oldVal, newValue: items[k] };
                    });
                    emitStorageChanged(changes);
                    if (typeof cb === 'function') { cb(); return; }
                    return Promise.resolve();
                  },
                  remove: function(keys, cb) {
                    const changes = {};
                    const arr = Array.isArray(keys) ? keys : [keys];
                    arr.forEach(function(k) {
                      let oldVal = undefined;
                      try { const prev = localStorage.getItem(prefix + k); if (prev != null) oldVal = JSON.parse(prev); } catch (_) {}
                      try { localStorage.removeItem(prefix + k); } catch (_) {}
                      changes[k] = { oldValue: oldVal, newValue: undefined };
                    });
                    emitStorageChanged(changes);
                    if (typeof cb === 'function') { cb(); return; }
                    return Promise.resolve();
                  }
                },
                onChanged: {
                  addListener: function(fn) { if (typeof fn === 'function' && storageListeners.indexOf(fn) === -1) storageListeners.push(fn); },
                  removeListener: function(fn) { const i = storageListeners.indexOf(fn); if (i !== -1) storageListeners.splice(i, 1); }
                }
              };
            })();
        """.trimIndent()
        view.evaluateJavascript(polyfill, null)

        val scripts = listOf(
            "xcloud_suite/touch-control.js",
            "xcloud_suite/inject.js",
            "xcloud_suite/bridge.js"
        )
        for (path in scripts) {
            try { view.evaluateJavascript(readAssetText(path), null) }
            catch (e: Exception) { Log.e("XCSWebView", "Failed to inject $path", e) }
        }
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            window.attributes = attrs
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                window.setDecorFitsSystemWindows(false)
            } catch (_: Exception) {}
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onPause() {
        super.onPause()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        try { fluidBgView.stop() } catch (_: Exception) {}
        try { webView.onPause() } catch (_: Exception) {}
    }

    private fun refreshCustomThemeBackground(appTheme: String, cfg: CustomThemeConfig) {
        if (!::customBgImageView.isInitialized || !::customBgDimView.isInitialized) return
        if (appTheme == "custom" && cfg.bgType != "none" && cfg.bgPath.isNotBlank()) {
            val dr = CustomThemeConfig.loadBackgroundDrawable(cfg, 1920, 1080)
            if (dr != null) {
                customBgImageView.setImageDrawable(dr)
                customBgImageView.visibility = View.VISIBLE
                customBgDimView.alpha = cfg.bgDimAlpha
                customBgDimView.visibility = View.VISIBLE
                customBgImageView.post { CustomThemeConfig.applyCropMatrix(customBgImageView, cfg) }
                return
            }
        }
        customBgImageView.setImageDrawable(null)
        customBgImageView.visibility = View.GONE
        customBgDimView.visibility = View.GONE
    }

    private fun saveCustomThemeMediaUri(uri: android.net.Uri): Pair<String, Boolean>? {
        return try {
            val mime = contentResolver.getType(uri).orEmpty().lowercase(java.util.Locale.ROOT)
            val isGif = mime.contains("gif") || uri.toString().lowercase(java.util.Locale.ROOT).endsWith(".gif")
            val dir = java.io.File(filesDir, "custom_theme").apply { if (!exists()) mkdirs() }
            val ext = if (isGif) "gif" else "jpg"
            val outFile = java.io.File(dir, "bg_custom.$ext")
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            if (outFile.length() <= 0L) return null
            Pair(outFile.absolutePath, isGif)
        } catch (_: Exception) {
            null
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (::nativeStreamOverlay.isInitialized && nativeStreamOverlay.visibility == View.VISIBLE) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        try { if (fluidBgView.visibility == View.VISIBLE) fluidBgView.start() } catch (_: Exception) {}
        try { webView.onResume() } catch (_: Exception) {}
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            try { catalogClient.evictImageCache() } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        try { ScreenRecorderHelper.stop(this) } catch (_: Exception) {}
        try { activeStreamClient?.stop() } catch (_: Exception) {}
        activeStreamClient = null
        if (isFinishing) { try { WebRtcEngine.shutdown() } catch (_: Exception) {} }
        try { fluidBgView.stop() } catch (_: Exception) {}
        try { profileIntroOverlay.handler?.removeCallbacksAndMessages(null) } catch (_: Exception) {}
        try { webView.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (nativeStreamOverlay.visibility == View.VISIBLE) {
            val launch = activeLaunchFluidOverlay
            if (launch != null && launch.visibility == View.VISIBLE) {
                exitNativeStream(returnToHome = true)
                return
            }
            val tc = activeTouchController
            if (tc != null && tc.editMode) {
                tc.setEditMode(false)
                Toast.makeText(this, "Posisi layout kontrol tersimpan!", Toast.LENGTH_SHORT).show()
                return
            }
            val panel = activeInStreamPanel
            if (panel != null) {
                if (panel.visibility == View.VISIBLE) {
                    panel.closePanel()
                } else {
                    activeTouchController?.resetAllInputs()
                    panel.openPanel(StreamSettings.load(this, profilePrefsName()), latestStreamStats)
                }
                return
            }
            exitNativeStream(returnToHome = true)
            return
        }
        if (profileGateOverlay.visibility == View.VISIBLE && hasLoadedXbox) {
            manageProfilesMode = false
            profileGateOverlay.visibility = View.GONE
            return
        }
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    inner class AndroidBridge(private val ctx: Context) {
        @JavascriptInterface fun getAppVersion(): String = "8.0.0-beta40"
        @JavascriptInterface fun getProfileName(): String = activeProfileName
        @JavascriptInterface fun openProfilePicker() {
            runOnUiThread {
                manageProfilesMode = false
                showNetflixProfileGate(allowClose = hasLoadedXbox)
            }
        }
        @JavascriptInterface fun saveScreenshot(dataUrl: String, fileName: String): Boolean = savePngToGallery(dataUrl, fileName)
        @JavascriptInterface fun getUaMode(): String = getSavedUaMode()

        @JavascriptInterface
        fun setUaMode(mode: String, reload: Boolean) {
            val clean = if (mode.equals("edge", ignoreCase = true)) "edge" else "tizen"
            ctx.getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).edit().putString(keyUaMode, clean).apply()
            runOnUiThread {
                webView.settings.userAgentString = resolveUserAgent(clean)
                Toast.makeText(ctx, if (clean == "tizen") "UA: Samsung Smart TV (1080p HQ)" else "UA: Desktop Edge", Toast.LENGTH_SHORT).show()
                if (reload) { webView.tag = null; loadXboxWithSavedRegion() }
            }
        }

        @JavascriptInterface
        fun fetchGitHubCard(username: String) {
            val safeUser = username.replace(Regex("[^a-zA-Z0-9-]"), "").ifEmpty { "Shereneeeee" }
            thread(start = true) {
                try {
                    fun httpGetText(urlStr: String): String {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("User-Agent", "xCloudSuite-Android/8.0.0-beta19")
                        }
                        try {
                            if (conn.responseCode in 200..299) return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        } finally { conn.disconnect() }
                    }
                    fun httpGetDataUrl(urlStr: String): String? {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "xCloudSuite-Android/8.0.0-beta19")
                        }
                        return try {
                            if (conn.responseCode in 200..299) {
                                val bytes = conn.inputStream.use { it.readBytes() }
                                val mime = conn.contentType?.substringBefore(";")?.ifBlank { "image/png" } ?: "image/png"
                                "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                            } else null
                        } catch (_: Exception) { null } finally { conn.disconnect() }
                    }
                    val userJson = JSONObject(httpGetText("https://api.github.com/users/$safeUser"))
                    val reposJson = try { JSONArray(httpGetText("https://api.github.com/users/$safeUser/repos?sort=updated&per_page=4")) } catch (_: Exception) { JSONArray() }
                    val avUrl = userJson.optString("avatar_url", "")
                    if (avUrl.isNotBlank()) httpGetDataUrl(avUrl)?.let { userJson.put("avatar_data_url", it) }
                    val payload = JSONObject().put("user", userJson).put("repos", reposJson).toString()
                    runOnUiThread { webView.evaluateJavascript("window.__xcsOnGhData && window.__xcsOnGhData($payload);", null) }
                } catch (_: Exception) {
                    runOnUiThread { webView.evaluateJavascript("window.__xcsOnGhData && window.__xcsOnGhData(null);", null) }
                }
            }
        }

        @JavascriptInterface fun openCookieEditor() { runOnUiThread { showCookieEditorDialog() } }
        @JavascriptInterface fun getRegionIp(): String = getSavedRegionIp()
        @JavascriptInterface fun setRegionIp(ip: String) {
            ctx.getSharedPreferences(profilePrefsName(), Context.MODE_PRIVATE).edit().putString(keyRegionIp, ip.trim()).apply()
        }
        @JavascriptInterface fun reloadWithRegion(ip: String) {
            setRegionIp(ip)
            runOnUiThread {
                Toast.makeText(ctx, if (ip.isNotBlank()) "Reload Region Bypass: $ip" else "Reload tanpa Region Bypass", Toast.LENGTH_SHORT).show()
                webView.tag = null
                loadXboxWithSavedRegion()
            }
        }
        @JavascriptInterface fun showToast(msg: String) { runOnUiThread { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() } }
    }
}

class FluidAuroraView(context: Context) : View(context) {
    companion object {
        const val STAGE_PICKER = 0
        const val STAGE_LOADING = 1
        const val STAGE_WELCOME = 2
        const val STAGE_DELETE = 3
        const val STAGE_BURST = 4
        const val STAGE_PARTICLES = 5
    }

    private var running = false
    private var lastFrameMs = 0L
    private var phase = 0f

    // Current smoothed fluid state
    private var curSpeed = 0.42f
    private var tgtSpeed = 0.42f
    private var curAmp = 0.11f
    private var tgtAmp = 0.11f
    private var curLum = 0.78f
    private var tgtLum = 0.78f

    // Base & accent RGB (interpolated smoothly on stage transitions)
    private var curTopR = 11f; private var curTopG = 22f; private var curTopB = 46f
    private var tgtTopR = 11f; private var tgtTopG = 22f; private var tgtTopB = 46f

    private var curC1R = 37f; private var curC1G = 99f; private var curC1B = 235f
    private var tgtC1R = 37f; private var tgtC1G = 99f; private var tgtC1B = 235f

    private var curC2R = 56f; private var curC2G = 189f; private var curC2B = 248f
    private var tgtC2R = 56f; private var tgtC2G = 189f; private var tgtC2B = 248f

    private var curC3R = 148f; private var curC3G = 184f; private var curC3B = 235f
    private var tgtC3R = 148f; private var tgtC3G = 184f; private var tgtC3B = 235f

    private val bgPaint = Paint(Paint.DITHER_FLAG)
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ribbonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ribbonPath = Path()
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var burstProgress = 1f
    private var burstActive = false
    private var burstAccent = Color.parseColor("#60A5FA")
    private var particleAlpha = 0f
    private var targetParticleAlpha = 0f
    private val pCount = 42
    private val pX = FloatArray(pCount)
    private val pY = FloatArray(pCount)
    private val pVX = FloatArray(pCount)
    private val pVY = FloatArray(pCount)
    private val pSize = FloatArray(pCount)
    private val pPhase = FloatArray(pCount)
    private var particlesInited = false
    private var convergeActive = false
    private var convergeBlend = 0f
    private var convergeBurstActive = false
    private var convergeBurstTime = 0f
    private var convergeAccent = Color.parseColor("#3B82F6")
    private var shadersWarmedUp = false
    private var themeMode: String = "aurora"
    private var customCfg: CustomThemeConfig = CustomThemeConfig()
    private val customRenderer = CustomThemeRenderer()
    private var customAccentColor: Int = Color.parseColor("#3B82F6")

    private var pausedForStream = false
    private var savedStageForResume = STAGE_PARTICLES
    private var tickScheduled = false
    private val tickRunnable = Runnable {
        tickScheduled = false
        if (running && !pausedForStream && visibility == View.VISIBLE) {
            invalidate()
        }
    }

    private fun scheduleNextFrame(delayMs: Long = 33L) {
        if (!running || pausedForStream || visibility != View.VISIBLE) return
        if (tickScheduled && delayMs > 0L) return
        removeCallbacks(tickRunnable)
        tickScheduled = true
        if (delayMs <= 0L) {
            post(tickRunnable)
        } else {
            postDelayed(tickRunnable, delayMs)
        }
    }

    private fun cancelScheduledFrame() {
        removeCallbacks(tickRunnable)
        tickScheduled = false
    }

    fun pauseForStream() {
        pausedForStream = true
        savedStageForResume = currentStageIndex()
        running = false
        cancelScheduledFrame()
    }

    fun resumeFromStream() {
        pausedForStream = false
        lastFrameMs = 0L
        running = true
        if (visibility == View.VISIBLE) {
            scheduleNextFrame(0L)
        }
    }

    private fun currentStageIndex(): Int = if (convergeActive) STAGE_PARTICLES else STAGE_PICKER

    fun setCustomThemeConfig(cfg: CustomThemeConfig) {
        customCfg = cfg
        lastFrameMs = 0L
        pausedForStream = false
        if (visibility == View.VISIBLE) {
            running = true
            scheduleNextFrame(0L)
        }
    }
    private val themePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mangaBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        val cm = android.graphics.ColorMatrix().apply { setSaturation(0f) }
        colorFilter = android.graphics.ColorMatrixColorFilter(cm)
    }
    private val mangaRowLabels = arrayOf("CHAINSAW MAN", "VAGABOND", "BERSERK")
    private val mangaSubreddits = arrayOf(
        "ChainsawMan",
        "vagabondmanga",
        "Berserk"
    )
    private val mangaSeedUrls = arrayOf(
        arrayOf(
            "https://cdna.artstation.com/p/assets/images/images/055/464/596/large/nestor-ramos-rochaku-chainsaw-man-estilo-kentaro-miura-2.jpg?1666995441",
            "https://i.redd.it/hml1juqsw4ad1.png",
            "https://i.redd.it/1aqyf6uywlf21.jpg"
        ),
        emptyArray<String>(),
        arrayOf(
            "https://i.ebayimg.com/images/g/s9sAAeSwU8Fpp3u3/s-l1200.jpg",
            "https://i.redd.it/l41y2gm8nxd21.png"
        )
    )
    private val mangaBitmaps = Array<MutableList<Bitmap>>(3) { mutableListOf() }
    @Volatile private var mangaLoadStarted = false
    private val inkEdgePath = Path()

    fun setThemeMode(mode: String) {
        themeMode = mode.ifBlank { "aurora" }
        lastFrameMs = 0L
        pausedForStream = false
        if (visibility == View.VISIBLE) {
            running = true
            scheduleNextFrame(0L)
        }
    }
    private fun fetchMangaImageBytes(url: String, cacheFile: java.io.File): ByteArray? {
        if (cacheFile.exists() && cacheFile.length() > 1024L) {
            return try { cacheFile.readBytes() } catch (_: Exception) { null }
        }
        return try {
            val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 6500
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) xCloudSuiteBlood/8.0")
            }
            val data = if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else null
            conn.disconnect()
            if (data != null && data.size > 1024) {
                try { cacheFile.writeBytes(data) } catch (_: Exception) {}
            }
            data
        } catch (_: Exception) {
            null
        }
    }

    private fun decodePortraitBitmap(bytes: ByteArray, requirePortrait: Boolean): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val bw = bounds.outWidth
            val bh = bounds.outHeight
            if (bw <= 0 || bh <= 0) return null
            if (requirePortrait && bw > (bh * 1.12f).toInt()) return null
            var sample = 1
            while (bw / sample > 420) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureMangaPanelsLoaded() {
        if (mangaLoadStarted) return
        mangaLoadStarted = true
        kotlin.concurrent.thread {
            val cacheDir = java.io.File(context.cacheDir, "manga_panels_v2").apply { mkdirs() }
            for (rowIdx in mangaSubreddits.indices) {
                val targetList = mutableListOf<String>()
                // 1. Ambil daftar panel portrait asli dari feed Reddit publik (filter SFW & portrait)
                try {
                    val sub = mangaSubreddits[rowIdx]
                    val apiUrl = "https://www.reddit.com/r/$sub/top.json?t=all&limit=45"
                    val conn = (java.net.URL(apiUrl).openConnection() as java.net.HttpURLConnection).apply {
                        connectTimeout = 7000
                        readTimeout = 8000
                        setRequestProperty("User-Agent", "android:com.xcloudsuite.blood:v8.0 (by /u/Shereneeeee)")
                    }
                    if (conn.responseCode in 200..299) {
                        val jsonTxt = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                        val children = org.json.JSONObject(jsonTxt)
                            .optJSONObject("data")
                            ?.optJSONArray("children")
                        if (children != null) {
                            for (i in 0 until children.length()) {
                                val d = children.optJSONObject(i)?.optJSONObject("data") ?: continue
                                if (d.optBoolean("over_18", false)) continue
                                val hint = d.optString("post_hint", "")
                                val u = d.optString("url_overridden_by_dest", d.optString("url", ""))
                                if ((hint == "image" || u.endsWith(".jpg", true) || u.endsWith(".png", true) || u.endsWith(".jpeg", true)) &&
                                    (u.contains("i.redd.it") || u.contains("i.imgur.com"))
                                ) {
                                    // Cek dimensi preview bila tersedia agar dominan portrait
                                    val srcObj = d.optJSONObject("preview")
                                        ?.optJSONArray("images")
                                        ?.optJSONObject(0)
                                        ?.optJSONObject("source")
                                    val pw = srcObj?.optInt("width", 0) ?: 0
                                    val ph = srcObj?.optInt("height", 0) ?: 0
                                    if (pw == 0 || ph == 0 || pw <= (ph * 1.15f).toInt()) {
                                        if (!targetList.contains(u)) targetList.add(u)
                                    }
                                }
                                if (targetList.size >= 14) break
                            }
                        }
                    }
                    conn.disconnect()
                } catch (_: Exception) {}

                // 2. Tambahkan seed terverifikasi (fallback jika Reddit dibatasi)
                for (seed in mangaSeedUrls[rowIdx]) {
                    if (!targetList.contains(seed)) targetList.add(seed)
                }

                var loadedCount = 0
                for (url in targetList) {
                    if (loadedCount >= 10) break
                    val hash = kotlin.math.abs(url.hashCode()).toString(16)
                    val f = java.io.File(cacheDir, "r${rowIdx}_$hash.img")
                    val bytes = fetchMangaImageBytes(url, f) ?: continue
                    val bmp = decodePortraitBitmap(bytes, requirePortrait = loadedCount < 8 && !mangaSeedUrls[rowIdx].contains(url))
                        ?: continue
                    synchronized(mangaBitmaps) {
                        mangaBitmaps[rowIdx].add(bmp)
                    }
                    loadedCount++
                    if (loadedCount <= 3 || loadedCount % 2 == 0) postInvalidate()
                }
            }
        }
    }

    init {
        initParticles()
    }

    private fun initParticles() {
        var seed = 1337
        fun nextF(): Float {
            seed = (seed * 1103515245 + 12345) and 0x7fffffff
            return (seed % 10000) / 10000f
        }
        for (i in 0 until pCount) {
            pX[i] = nextF()
            pY[i] = nextF()
            pVX[i] = (nextF() - 0.5f) * 0.018f
            pVY[i] = -0.008f - nextF() * 0.022f
            pSize[i] = 1.4f + nextF() * 3.0f
            pPhase[i] = nextF() * 6.28f
        }
        particlesInited = true
    }

    fun setParticleConverge(active: Boolean, accentColor: Int) {
        if (!particlesInited) initParticles()
        convergeActive = active
        convergeBurstActive = false
        convergeBurstTime = 0f
        convergeAccent = accentColor
        if (active) {
            targetParticleAlpha = 1f
            setStage(STAGE_LOADING, accentColor)
            targetParticleAlpha = 1f
            start()
        } else {
            convergeBlend = 0f
            setStage(STAGE_PARTICLES, accentColor)
        }
    }

    fun triggerConvergeBurstOut() {
        if (!particlesInited) initParticles()
        convergeBurstActive = true
        convergeBurstTime = 0f
        burstActive = true
        burstProgress = 0f
        burstAccent = convergeAccent
        targetParticleAlpha = 1f
        particleAlpha = maxOf(particleAlpha, 0.88f)
        pausedForStream = false
        lastFrameMs = 0L
        running = true
        if (visibility != View.VISIBLE) visibility = View.VISIBLE
        alpha = 1f
        invalidate()
        scheduleNextFrame(0L)
    }

    fun triggerBurstToParticles(accentColor: Int) {
        if (!particlesInited) initParticles()
        convergeActive = false
        convergeBurstActive = false
        convergeBurstTime = 0f
        burstAccent = accentColor
        burstProgress = 0f
        burstActive = true
        targetParticleAlpha = 1f
        particleAlpha = maxOf(particleAlpha, 0.65f)
        pausedForStream = false
        lastFrameMs = 0L
        setStage(STAGE_PARTICLES, accentColor)
        running = true
        if (visibility != View.VISIBLE) visibility = View.VISIBLE
        alpha = 1f
        invalidate()
        scheduleNextFrame(0L)
    }

    fun setStage(stage: Int, accentColor: Int) {
        val aR = Color.red(accentColor).toFloat()
        val aG = Color.green(accentColor).toFloat()
        val aB = Color.blue(accentColor).toFloat()

        when (stage) {
            STAGE_PICKER -> {
                targetParticleAlpha = 0f
                tgtSpeed = 0.42f
                tgtAmp = 0.10f
                tgtLum = 0.78f
                tgtTopR = 11f; tgtTopG = 22f; tgtTopB = 46f
                tgtC1R = 37f; tgtC1G = 99f; tgtC1B = 235f
                tgtC2R = 56f; tgtC2G = 189f; tgtC2B = 248f
                tgtC3R = 148f; tgtC3G = 184f; tgtC3B = 235f
            }
            STAGE_LOADING -> {
                targetParticleAlpha = 0f
                tgtSpeed = 0.92f
                tgtAmp = 0.15f
                tgtLum = 0.96f
                tgtTopR = (10f + aR * 0.10f).coerceIn(0f, 45f)
                tgtTopG = (20f + aG * 0.10f).coerceIn(0f, 55f)
                tgtTopB = (48f + aB * 0.12f).coerceIn(0f, 80f)
                tgtC1R = aR; tgtC1G = aG; tgtC1B = aB
                tgtC2R = (aR * 0.45f + 96f * 0.55f)
                tgtC2G = (aG * 0.45f + 165f * 0.55f)
                tgtC2B = (aB * 0.45f + 250f * 0.55f)
                tgtC3R = 186f; tgtC3G = 214f; tgtC3B = 255f
            }
            STAGE_DELETE -> {
                targetParticleAlpha = 0f
                tgtSpeed = 1.15f
                tgtAmp = 0.16f
                tgtLum = 0.92f
                tgtTopR = 46f; tgtTopG = 14f; tgtTopB = 24f
                tgtC1R = 239f; tgtC1G = 68f; tgtC1B = 68f
                tgtC2R = 190f; tgtC2G = 56f; tgtC2B = 82f
                tgtC3R = 148f; tgtC3G = 163f; tgtC3B = 184f
            }
            STAGE_PARTICLES, STAGE_BURST -> {
                targetParticleAlpha = 1f
                tgtSpeed = 0.28f
                tgtAmp = 0.06f
                tgtLum = 0.56f
                tgtTopR = (8f + aR * 0.06f).coerceIn(0f, 34f)
                tgtTopG = (16f + aG * 0.06f).coerceIn(0f, 44f)
                tgtTopB = (34f + aB * 0.08f).coerceIn(0f, 68f)
                tgtC1R = (aR * 0.5f + 59f * 0.5f)
                tgtC1G = (aG * 0.5f + 130f * 0.5f)
                tgtC1B = (aB * 0.5f + 246f * 0.5f)
                tgtC2R = 96f; tgtC2G = 165f; tgtC2B = 250f
                tgtC3R = 186f; tgtC3G = 214f; tgtC3B = 255f
            }
            else -> { // STAGE_WELCOME
                targetParticleAlpha = 0f
                tgtSpeed = 0.52f
                tgtAmp = 0.12f
                tgtLum = 1.12f
                tgtTopR = (14f + aR * 0.12f).coerceIn(0f, 55f)
                tgtTopG = (26f + aG * 0.12f).coerceIn(0f, 65f)
                tgtTopB = (58f + aB * 0.14f).coerceIn(0f, 95f)
                tgtC1R = (aR * 0.55f + 147f * 0.45f)
                tgtC1G = (aG * 0.55f + 197f * 0.45f)
                tgtC1B = (aB * 0.55f + 253f * 0.45f)
                tgtC2R = 186f; tgtC2G = 220f; tgtC2B = 255f
                tgtC3R = 226f; tgtC3G = 238f; tgtC3B = 255f
            }
        }
    }

    fun start() {
        pausedForStream = false
        running = true
        if (lastFrameMs == 0L) lastFrameMs = SystemClock.uptimeMillis()
        scheduleNextFrame(0L)
    }

    fun stop() {
        running = false
        cancelScheduledFrame()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && running && !pausedForStream && visibility == View.VISIBLE) {
            scheduleNextFrame(0L)
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == View.VISIBLE && running && !pausedForStream) {
            lastFrameMs = 0L
            scheduleNextFrame(0L)
        } else if (visibility != View.VISIBLE) {
            cancelScheduledFrame()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE && running && !pausedForStream && this.visibility == View.VISIBLE) {
            lastFrameMs = 0L
            scheduleNextFrame(0L)
        } else if (visibility != View.VISIBLE) {
            cancelScheduledFrame()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        running = false
        cancelScheduledFrame()
    }

    private fun lerp(cur: Float, tgt: Float, t: Float): Float = cur + (tgt - cur) * t

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            if (running && !pausedForStream && visibility == View.VISIBLE) {
                scheduleNextFrame(33L)
            }
            return
        }

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs <= 0L) 0.016f else ((now - lastFrameMs).coerceIn(1L, 64L)) / 1000f
        lastFrameMs = now

        val blend = (dt * 2.2f).coerceIn(0f, 1f)
        curSpeed = lerp(curSpeed, tgtSpeed, blend)
        curAmp = lerp(curAmp, tgtAmp, blend)
        curLum = lerp(curLum, tgtLum, blend)

        curTopR = lerp(curTopR, tgtTopR, blend)
        curTopG = lerp(curTopG, tgtTopG, blend)
        curTopB = lerp(curTopB, tgtTopB, blend)

        curC1R = lerp(curC1R, tgtC1R, blend)
        curC1G = lerp(curC1G, tgtC1G, blend)
        curC1B = lerp(curC1B, tgtC1B, blend)

        curC2R = lerp(curC2R, tgtC2R, blend)
        curC2G = lerp(curC2G, tgtC2G, blend)
        curC2B = lerp(curC2B, tgtC2B, blend)

        curC3R = lerp(curC3R, tgtC3R, blend)
        curC3G = lerp(curC3G, tgtC3G, blend)
        curC3B = lerp(curC3B, tgtC3B, blend)

        phase += dt * curSpeed

        when (themeMode) {
            "cybergrid" -> drawCyberGridTheme(canvas, w, h)
            "starfield" -> drawStarfieldTheme(canvas, w, h)
            "ember" -> drawEmberTheme(canvas, w, h)
            "pixel" -> drawPixelTheme(canvas, w, h)
            "comic" -> drawComicTheme(canvas, w, h)
            "manga" -> drawMangaTheme(canvas, w, h)
            "cute" -> drawCuteTheme(canvas, w, h)
            "sakura" -> drawSakuraTheme(canvas, w, h)
            "custom" -> drawCustomTheme(canvas, w, h)
            else -> {
        // 1. Base vertical-diagonal gradient
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                Color.rgb(curTopR.toInt(), curTopG.toInt(), curTopB.toInt()),
                Color.rgb((curTopR * 0.55f).toInt(), (curTopG * 0.55f).toInt(), (curTopB * 0.62f).toInt()),
                Color.rgb(4, 7, 14)
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // 2. Soft drifting fluid light pools
        val bx1 = w * (0.24f + 0.14f * sin(phase * 0.72f))
        val by1 = h * (0.28f + 0.12f * cos(phase * 0.55f))
        val r1 = w * 0.52f
        blobPaint.shader = RadialGradient(
            bx1, by1, r1,
            Color.argb((76 * curLum).toInt().coerceIn(0, 125), curC1R.toInt(), curC1G.toInt(), curC1B.toInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(bx1, by1, r1, blobPaint)

        val bx2 = w * (0.76f + 0.12f * cos(phase * 0.61f))
        val by2 = h * (0.64f + 0.14f * sin(phase * 0.48f))
        val r2 = w * 0.48f
        blobPaint.shader = RadialGradient(
            bx2, by2, r2,
            Color.argb((64 * curLum).toInt().coerceIn(0, 110), curC2R.toInt(), curC2G.toInt(), curC2B.toInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(bx2, by2, r2, blobPaint)

        val bx3 = w * (0.52f + 0.16f * sin(phase * 0.43f + 1.8f))
        val by3 = h * (0.46f + 0.10f * cos(phase * 0.66f + 0.9f))
        val r3 = w * 0.42f
        blobPaint.shader = RadialGradient(
            bx3, by3, r3,
            Color.argb((42 * curLum).toInt().coerceIn(0, 82), curC3R.toInt(), curC3G.toInt(), curC3B.toInt()),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(bx3, by3, r3, blobPaint)

        // 3. Flowing silk mesh ribbons (3 overlapping smooth wave bands)
        drawFluidRibbon(canvas, w, h, 0.56f, 0.0f, 1.0f, curC1R, curC1G, curC1B, (46 * curLum).toInt().coerceIn(0, 80))
        drawFluidRibbon(canvas, w, h, 0.64f, 1.9f, 1.25f, curC2R, curC2G, curC2B, (36 * curLum).toInt().coerceIn(0, 68))
        drawFluidRibbon(canvas, w, h, 0.72f, 3.6f, 0.85f, curC3R, curC3G, curC3B, (28 * curLum).toInt().coerceIn(0, 56))

            }
        }

        // 4. Radial Aurora Burst Shockwave (saat selesai memilih profil)
        if (burstActive) {
            burstProgress += dt * 1.45f
            if (burstProgress >= 1f) {
                burstProgress = 1f
                burstActive = false
            }
            val bEase = 1f - (1f - burstProgress) * (1f - burstProgress)
            val maxR = kotlin.math.max(w, h) * 0.72f
            val curR = maxR * (0.08f + 0.92f * bEase)
            val bAlpha = ((1f - burstProgress) * 145f).toInt().coerceIn(0, 160)
            blobPaint.shader = RadialGradient(
                w * 0.5f, h * 0.5f, curR.coerceAtLeast(1f),
                intArrayOf(
                    Color.argb((bAlpha * 0.45f).toInt(), 255, 255, 255),
                    Color.argb(bAlpha, Color.red(burstAccent), Color.green(burstAccent), Color.blue(burstAccent)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.0f, 0.58f, 1.0f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.5f, h * 0.5f, curR, blobPaint)
        }

        // 5. Live micro-particle field (pre-rendered dari awal masuk app agar ledakan pertama 0 stutter!)
        if (!particlesInited) initParticles()
        for (i in 0 until pCount) {
            pX[i] = (pX[i] + pVX[i] * dt + 1f) % 1f
            pY[i] = (pY[i] + pVY[i] * dt + 1f) % 1f
        }
        if (!shadersWarmedUp && w > 0f && h > 0f) {
            shadersWarmedUp = true
            particlePaint.color = Color.argb(1, 220, 234, 255)
            canvas.drawCircle(-100f, -100f, 4f, particlePaint)
            blobPaint.shader = RadialGradient(
                -100f, -100f, 16f,
                intArrayOf(Color.argb(1, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(-100f, -100f, 16f, blobPaint)
        }
        particleAlpha = lerp(particleAlpha, targetParticleAlpha, (dt * 2.8f).coerceIn(0f, 1f))
        convergeBlend = lerp(convergeBlend, if (convergeActive) 1f else 0f, (dt * 2.6f).coerceIn(0f, 1f))
        if (convergeBurstActive) convergeBurstTime += dt
        if (particleAlpha > 0.02f) {
            if (!particlesInited) initParticles()
            val density = resources.displayMetrics.density
            val ringCx = w * 0.5f
            val ringCy = h * 0.39f
            val ringBaseR = kotlin.math.min(w, h) * 0.168f
            val acR = Color.red(convergeAccent)
            val acG = Color.green(convergeAccent)
            val acB = Color.blue(convergeAccent)
            for (i in 0 until pCount) {
                var drawX = pX[i] * w
                var drawY = pY[i] * h
                if (convergeBlend > 0.01f) {
                    val angle = (i.toFloat() / pCount.toFloat()) * 6.283185f + phase * (if (i % 2 == 0) 1.4f else -0.95f)
                    val ringLayerR = ringBaseR * (if (i % 3 == 0) 0.78f else if (i % 3 == 1) 1.02f else 1.24f) + sin(phase * 3f + pPhase[i]) * 8f
                    val burstExpand = if (convergeBurstActive) (1f + convergeBurstTime * 3.8f) else 1f
                    val tx = ringCx + cos(angle) * ringLayerR * burstExpand
                    val ty = ringCy + sin(angle) * ringLayerR * burstExpand
                    drawX = lerp(drawX, tx, convergeBlend)
                    drawY = lerp(drawY, ty, convergeBlend)
                }
                val twinkle = 0.58f + 0.42f * sin(phase * 3.8f + pPhase[i])
                val burstFade = if (convergeBurstActive) (1f - convergeBurstTime * 1.9f).coerceIn(0f, 1f) else 1f
                val maxA = lerp(118f, 235f, convergeBlend)
                val a = (particleAlpha * twinkle * maxA * burstFade).toInt().coerceIn(0, 255)
                val sizeBoost = lerp(1f, 1.38f, convergeBlend) * (if (burstActive) (1f + (1f - burstProgress) * 0.9f) else 1f)
                val r = pSize[i] * density * sizeBoost
                if (convergeBlend > 0.2f && i % 2 == 0) {
                    particlePaint.color = Color.argb(a, ((acR + 215) / 2).coerceIn(0, 255), ((acG + 228) / 2).coerceIn(0, 255), ((acB + 255) / 2).coerceIn(0, 255))
                } else if (i % 3 == 0) {
                    particlePaint.color = Color.argb(a, curC1R.toInt().coerceIn(0, 255), curC1G.toInt().coerceIn(0, 255), curC1B.toInt().coerceIn(0, 255))
                } else {
                    particlePaint.color = Color.argb(a, 220, 234, 255)
                }
                canvas.drawCircle(drawX, drawY, r, particlePaint)
            }
        }

        if (running && !pausedForStream && visibility == View.VISIBLE) {
            scheduleNextFrame(33L)
        }
    }

    private fun drawCyberGridTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#06020F"), Color.parseColor("#180830"), Color.parseColor("#090314")),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val horizonY = h * 0.52f
        val sunR = kotlin.math.min(w, h) * 0.24f
        blobPaint.shader = RadialGradient(
            w * 0.5f, horizonY - sunR * 0.2f, sunR * 1.45f,
            intArrayOf(Color.parseColor("#AAEC4899"), Color.parseColor("#55A855F7"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.5f, horizonY - sunR * 0.2f, sunR * 1.45f, blobPaint)

        // Moving 3D perspective floor grid
        themePaint.style = Paint.Style.STROKE
        themePaint.strokeWidth = 2f * resources.displayMetrics.density * 0.65f
        val scrollOff = (phase * 0.9f) % 1f
        val hLines = 12
        for (i in 0 until hLines) {
            val t = ((i + scrollOff) / hLines.toFloat())
            val py = horizonY + (h - horizonY) * (t * t)
            val a = (35 + 165 * t).toInt().coerceIn(0, 220)
            themePaint.color = Color.argb(a, 34, 211, 238)
            canvas.drawLine(0f, py, w, py, themePaint)
        }
        val vCount = 10
        for (k in -vCount..vCount) {
            val topX = w * 0.5f + k * w * 0.032f
            val botX = w * 0.5f + k * w * 0.19f
            themePaint.color = Color.argb(115, 236, 72, 153)
            canvas.drawLine(topX, horizonY, botX, h, themePaint)
        }
        // Bright horizon laser line
        themePaint.strokeWidth = 3f * resources.displayMetrics.density * 0.7f
        themePaint.color = Color.parseColor("#EEF472B6")
        canvas.drawLine(0f, horizonY, w, horizonY, themePaint)
        themePaint.style = Paint.Style.FILL
    }

    private fun drawStarfieldTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#010308"), Color.parseColor("#040B1A"), Color.parseColor("#010206")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f
        val cy = h * 0.48f
        val maxR = kotlin.math.max(w, h) * 0.62f

        // Faint nebula ring
        blobPaint.shader = RadialGradient(
            cx, cy, maxR * 0.68f,
            intArrayOf(Color.parseColor("#2238BDF8"), Color.parseColor("#186366F1"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, maxR * 0.68f, blobPaint)

        // 3D warp star streaks flying radially outward
        themePaint.style = Paint.Style.STROKE
        for (i in 0 until 44) {
            val angle = (i * 2.39996f) + phase * 0.04f
            val speed = 0.28f + (i % 5) * 0.09f
            val progress = ((phase * speed) + (i * 0.17f)) % 1f
            val r1 = maxR * (progress * progress)
            val streakLen = maxR * (0.018f + progress * 0.11f)
            val r2 = r1 + streakLen
            val a = (progress * 215f).toInt().coerceIn(0, 230)
            themePaint.strokeWidth = (0.9f + progress * 2.2f) * resources.displayMetrics.density * 0.65f
            themePaint.color = if (i % 3 == 0) Color.argb(a, 125, 211, 252) else Color.argb(a, 240, 249, 255)
            canvas.drawLine(
                cx + cos(angle) * r1, cy + sin(angle) * r1,
                cx + cos(angle) * r2, cy + sin(angle) * r2,
                themePaint
            )
        }
        themePaint.style = Paint.Style.FILL
    }

    private fun drawEmberTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0B0303"), Color.parseColor("#1F0606"), Color.parseColor("#350907")),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Warm volcanic bottom glow pools
        val gx = w * (0.35f + 0.18f * sin(phase * 0.5f))
        blobPaint.shader = RadialGradient(
            gx, h * 0.96f, h * 0.62f,
            intArrayOf(Color.parseColor("#77EF4444"), Color.parseColor("#33B91C1C"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(gx, h * 0.96f, h * 0.62f, blobPaint)

        val gx2 = w * (0.72f + 0.14f * cos(phase * 0.42f))
        blobPaint.shader = RadialGradient(
            gx2, h * 0.92f, h * 0.48f,
            intArrayOf(Color.parseColor("#55F59E0B"), Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(gx2, h * 0.92f, h * 0.48f, blobPaint)

        // Rising diamond embers
        val d = resources.displayMetrics.density
        for (i in 0 until 26) {
            val baseX = ((i * 0.37f) % 1f)
            val rise = ((phase * (0.14f + (i % 4) * 0.05f)) + (i * 0.13f)) % 1f
            val ex = (baseX + sin(phase * 1.4f + i) * 0.03f) * w
            val ey = h * (1.05f - rise * 1.15f)
            val r = (2.2f + (i % 3) * 1.3f) * d
            val a = (sin(rise * 3.14159f) * 210f).toInt().coerceIn(0, 225)
            themePaint.color = if (i % 2 == 0) Color.argb(a, 251, 191, 36) else Color.argb(a, 248, 113, 113)
            ribbonPath.reset()
            ribbonPath.moveTo(ex, ey - r)
            ribbonPath.lineTo(ex + r * 0.85f, ey)
            ribbonPath.lineTo(ex, ey + r)
            ribbonPath.lineTo(ex - r * 0.85f, ey)
            ribbonPath.close()
            canvas.drawPath(ribbonPath, themePaint)
        }
    }

    private fun drawPixelTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0D0A29"), Color.parseColor("#1D1347"), Color.parseColor("#16213E")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cell = (kotlin.math.min(w, h) / 26f).coerceAtLeast(10f)
        // Pixel stars blinking
        for (i in 0 until 24) {
            val sx = ((i * 3.71f) % 1f) * w
            val sy = ((i * 1.93f) % 0.62f) * h
            val blink = if (((phase * 3.2f + i) % 2f) > 0.7f) 210 else 80
            val qx = (sx / cell).toInt() * cell
            val qy = (sy / cell).toInt() * cell
            themePaint.color = if (i % 4 == 0) Color.argb(blink, 253, 224, 71) else Color.argb(blink, 224, 231, 255)
            canvas.drawRect(qx, qy, qx + cell * 0.45f, qy + cell * 0.45f, themePaint)
        }
        // Pixel moon
        val mx = w * 0.80f; val my = h * 0.14f
        themePaint.color = Color.parseColor("#44FDE047")
        canvas.drawRect(mx - cell * 0.5f, my - cell * 0.5f, mx + cell * 2.5f, my + cell * 2.5f, themePaint)
        themePaint.color = Color.parseColor("#FFFDE047")
        canvas.drawRect(mx, my, mx + cell * 2f, my + cell * 2f, themePaint)
        // Drifting blocky pixel clouds
        for (cIdx in 0 until 4) {
            val cx = (((phase * (0.04f + cIdx * 0.015f)) + cIdx * 0.28f) % 1.25f - 0.12f) * w
            val cy = h * (0.20f + cIdx * 0.11f)
            themePaint.color = Color.argb(48 + cIdx * 12, 165, 180, 252)
            canvas.drawRect(cx, cy, cx + cell * 4.5f, cy + cell, themePaint)
            canvas.drawRect(cx + cell, cy - cell * 0.75f, cx + cell * 3.5f, cy, themePaint)
        }
        // Stepped 8-bit pixel hills scrolling subtly
        val cols = (w / cell).toInt() + 2
        val hillShift = (phase * 1.4f).toInt()
        for (col in 0 until cols) {
            val hh = 2 + kotlin.math.abs(((col + hillShift) * 3 + (col + hillShift) / 3) % 4)
            val x = col * cell
            themePaint.color = if (col % 2 == 0) Color.parseColor("#5522C55E") else Color.parseColor("#4416A34A")
            canvas.drawRect(x, h - hh * cell, x + cell + 1f, h, themePaint)
        }
    }

    private fun drawComicTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#111033"), Color.parseColor("#1E1B4B"), Color.parseColor("#2E1065")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val cx = w * 0.5f; val cy = h * 0.48f
        val maxR = kotlin.math.max(w, h) * 0.85f
        val wedges = 14
        val rot = phase * 0.14f
        for (i in 0 until wedges) {
            val a1 = rot + i * (6.28318f / wedges)
            val a2 = a1 + (6.28318f / wedges) * 0.42f
            themePaint.color = when (i % 3) {
                0 -> Color.parseColor("#22FACC15")
                1 -> Color.parseColor("#22EF4444")
                else -> Color.parseColor("#1C38BDF8")
            }
            ribbonPath.reset()
            ribbonPath.moveTo(cx, cy)
            ribbonPath.lineTo(cx + cos(a1) * maxR, cy + sin(a1) * maxR)
            ribbonPath.lineTo(cx + cos(a2) * maxR, cy + sin(a2) * maxR)
            ribbonPath.close()
            canvas.drawPath(ribbonPath, themePaint)
        }
        // Subtle Ben-Day halftone dot matrix
        val step = (kotlin.math.min(w, h) / 14f).coerceAtLeast(28f)
        val dotR = 2.4f * resources.displayMetrics.density * 0.6f
        themePaint.color = Color.argb(46, 250, 204, 21)
        var y = step * 0.5f
        while (y < h) {
            var x = step * 0.5f
            while (x < w) {
                canvas.drawCircle(x, y, dotR, themePaint)
                x += step
            }
            y += step
        }
        // Bold comic frame accent
        val d = resources.displayMetrics.density
        themePaint.style = Paint.Style.STROKE
        themePaint.strokeWidth = 3f * d
        themePaint.color = Color.parseColor("#44FACC15")
        canvas.drawRect(6f * d, 6f * d, w - 6f * d, h - 6f * d, themePaint)
        themePaint.style = Paint.Style.FILL
    }

    private fun drawMangaTheme(canvas: Canvas, w: Float, h: Float) {
        ensureMangaPanelsLoaded()
        val d = resources.displayMetrics.density
        bgPaint.shader = null
        bgPaint.color = Color.parseColor("#060608")
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val gutter = 6f * d
        val rowH = (h - gutter * 4f) / 3f
        // Panel PORTRAIT agar banyak variasi terlihat sekaligus dan tidak repetitive!
        val panelW = (rowH * 0.72f).coerceAtLeast(78f * d)
        val stride = panelW + gutter
        val srcRect = android.graphics.Rect()
        val dstRect = android.graphics.RectF()
        val speeds = floatArrayOf(22f * d, -28f * d, 19f * d)

        for (r in 0 until 3) {
            val ry = gutter + r * (rowH + gutter)
            val bmps = synchronized(mangaBitmaps) { mangaBitmaps[r].toList() }
            // Indeks kontinu berbasis floor() agar panel TIDAK PERNAH melompat/ganti sendiri saat wrap!
            val totalOffset = phase * speeds[r] * 1.9f
            val baseIndex = kotlin.math.floor((totalOffset / stride).toDouble()).toInt()
            val startX = totalOffset - baseIndex * stride - stride
            val count = ((w / stride).toInt() + 4)

            for (slot in 0 until count) {
                val x = startX + slot * stride
                val worldId = slot - baseIndex
                dstRect.set(x, ry, x + panelW, ry + rowH)
                if (bmps.isNotEmpty()) {
                    val idx = ((worldId + r * 3) % bmps.size + bmps.size) % bmps.size
                    val bmp = bmps[idx]
                    val bw = bmp.width; val bh = bmp.height
                    val targetRatio = panelW / rowH
                    val bmpRatio = bw.toFloat() / bh.coerceAtLeast(1).toFloat()
                    if (bmpRatio > targetRatio) {
                        val cw = (bh * targetRatio).toInt().coerceAtLeast(1)
                        val cx0 = (bw - cw) / 2
                        srcRect.set(cx0, 0, cx0 + cw, bh)
                    } else {
                        val ch = (bw / targetRatio).toInt().coerceAtLeast(1)
                        val cy0 = (bh - ch) / 2
                        srcRect.set(0, cy0, bw, cy0 + ch)
                    }
                    canvas.drawBitmap(bmp, srcRect, dstRect, mangaBitmapPaint)
                } else {
                    themePaint.style = Paint.Style.FILL
                    themePaint.color = if (((worldId + r) and 1) == 0) Color.parseColor("#FF18181B") else Color.parseColor("#FF242429")
                    canvas.drawRect(dstRect, themePaint)
                    themePaint.color = Color.argb(42, 255, 255, 255)
                    for (k in 0..4) {
                        canvas.drawLine(
                            dstRect.left + k * (panelW / 4f), dstRect.bottom,
                            dstRect.left + k * (panelW / 4f) + 18f * d, dstRect.top, themePaint
                        )
                    }
                    themePaint.color = Color.argb(115, 244, 244, 245)
                    themePaint.textSize = 10.5f * d
                    themePaint.typeface = Typeface.DEFAULT_BOLD
                    canvas.drawText(mangaRowLabels[r], dstRect.left + 8f * d, dstRect.centerY() + 4f * d, themePaint)
                }
                // Border tinta tegas di sekeliling panel
                themePaint.style = Paint.Style.STROKE
                themePaint.strokeWidth = 2.0f * d
                themePaint.color = Color.argb(190, 244, 244, 245)
                canvas.drawRect(dstRect, themePaint)
                themePaint.style = Paint.Style.FILL
            }
        }

        // Scrim gelap lembut agar UI tetap jelas terbaca
        themePaint.color = Color.parseColor("#B0060609")
        canvas.drawRect(0f, 0f, w, h, themePaint)

        // Efek coretan ink tebal random di pinggir-pinggir layar (statis per seed agar tidak berkedip)
        themePaint.style = Paint.Style.STROKE
        themePaint.strokeCap = Paint.Cap.ROUND
        // Pinggir kiri & kanan (goresan kuas miring tebal)
        val sideSeed = floatArrayOf(0.08f, 0.19f, 0.34f, 0.49f, 0.63f, 0.78f, 0.91f)
        for ((i, sy) in sideSeed.withIndex()) {
            val y0 = sy * h
            val lenL = (18f + (i % 3) * 14f) * d
            themePaint.strokeWidth = (3.5f + (i % 3) * 2.8f) * d
            themePaint.color = if (i % 2 == 0) Color.argb(190, 0, 0, 0) else Color.argb(135, 250, 250, 250)
            inkEdgePath.reset()
            inkEdgePath.moveTo(-4f * d, y0)
            inkEdgePath.lineTo(lenL, y0 + ((if (i % 2 == 0) -1 else 1) * (8f + (i % 4) * 4f) * d))
            canvas.drawPath(inkEdgePath, themePaint)

            val lenR = (16f + ((i + 1) % 3) * 15f) * d
            inkEdgePath.reset()
            inkEdgePath.moveTo(w + 4f * d, y0 + 12f * d)
            inkEdgePath.lineTo(w - lenR, y0 + ((if (i % 2 == 0) 1 else -1) * (10f + (i % 3) * 5f) * d))
            canvas.drawPath(inkEdgePath, themePaint)
        }
        // Pinggir atas & bawah (coretan tinta tebal + percikan dot)
        val topSeed = floatArrayOf(0.06f, 0.17f, 0.31f, 0.44f, 0.58f, 0.73f, 0.88f)
        for ((i, sx) in topSeed.withIndex()) {
            val x0 = sx * w
            val lenT = (12f + (i % 3) * 10f) * d
            themePaint.strokeWidth = (3.8f + (i % 2) * 3.0f) * d
            themePaint.color = if (i % 3 == 0) Color.argb(145, 250, 250, 250) else Color.argb(200, 0, 0, 0)
            canvas.drawLine(x0, -3f * d, x0 + (if (i % 2 == 0) 12f else -10f) * d, lenT, themePaint)
            canvas.drawLine(x0 + 18f * d, h + 3f * d, x0 + (if (i % 2 == 0) 6f else 28f) * d, h - lenT, themePaint)
        }
        // Percikan tinta kecil di sudut layar
        themePaint.style = Paint.Style.FILL
        val splatX = floatArrayOf(0.03f, 0.05f, 0.08f, 0.92f, 0.95f, 0.97f, 0.04f, 0.96f)
        val splatY = floatArrayOf(0.09f, 0.14f, 0.06f, 0.08f, 0.15f, 0.05f, 0.90f, 0.88f)
        for (i in splatX.indices) {
            themePaint.color = if (i % 2 == 0) Color.argb(180, 0, 0, 0) else Color.argb(130, 244, 244, 245)
            canvas.drawCircle(splatX[i] * w, splatY[i] * h, (2.2f + (i % 3) * 1.9f) * d, themePaint)
        }
    }

    private fun drawCuteTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#2E1047"), Color.parseColor("#541D4F"), Color.parseColor("#231942")),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        blobPaint.shader = RadialGradient(
            w * 0.25f, h * 0.30f, h * 0.52f,
            intArrayOf(Color.parseColor("#44F9A8D4"), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.25f, h * 0.30f, h * 0.52f, blobPaint)
        blobPaint.shader = RadialGradient(
            w * 0.78f, h * 0.68f, h * 0.56f,
            intArrayOf(Color.parseColor("#44C4B5FD"), Color.TRANSPARENT),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.78f, h * 0.68f, h * 0.56f, blobPaint)

        val d = resources.displayMetrics.density
        for (i in 0 until 14) {
            val baseX = ((i * 0.29f + 0.08f) % 1f) * w + sin(phase * 1.1f + i) * 18f * d
            val rise = ((phase * (0.08f + (i % 3) * 0.03f)) + i * 0.19f) % 1f
            val y = h * (1.08f - rise * 1.18f)
            val r = (5.5f + (i % 3) * 2.2f) * d
            val a = (sin(rise * 3.14159f) * 175f).toInt().coerceIn(0, 195)
            themePaint.color = if (i % 2 == 0) Color.argb(a, 244, 114, 182) else Color.argb(a, 252, 231, 243)
            canvas.drawCircle(baseX - r * 0.45f, y - r * 0.25f, r * 0.52f, themePaint)
            canvas.drawCircle(baseX + r * 0.45f, y - r * 0.25f, r * 0.52f, themePaint)
            ribbonPath.reset()
            ribbonPath.moveTo(baseX - r * 0.92f, y)
            ribbonPath.lineTo(baseX, y + r * 1.05f)
            ribbonPath.lineTo(baseX + r * 0.92f, y)
            ribbonPath.close()
            canvas.drawPath(ribbonPath, themePaint)
        }
        for (i in 0 until 10) {
            val bx = ((i * 0.41f + 0.15f) % 1f) * w
            val by = ((phase * (0.05f + (i % 2) * 0.02f) + i * 0.23f) % 1f) * h
            themePaint.color = Color.argb(45, 255, 255, 255)
            canvas.drawCircle(bx, by, (10f + (i % 4) * 5f) * d, themePaint)
        }
    }

    private fun drawSakuraTheme(canvas: Canvas, w: Float, h: Float) {
        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#1D0E26"), Color.parseColor("#3B1836"), Color.parseColor("#1A1024")),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val mx = w * 0.80f; val my = h * 0.24f
        val mr = kotlin.math.min(w, h) * 0.14f
        blobPaint.shader = RadialGradient(
            mx, my, mr * 2.6f,
            intArrayOf(Color.parseColor("#44FCE7F3"), Color.parseColor("#22F472B6"), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(mx, my, mr * 2.6f, blobPaint)
        themePaint.color = Color.parseColor("#CCFDF2F8")
        canvas.drawCircle(mx, my, mr * 0.65f, themePaint)

        val d = resources.displayMetrics.density
        for (i in 0 until 28) {
            val fall = ((phase * (0.11f + (i % 4) * 0.03f)) + (i * 0.17f)) % 1f
            val driftX = ((i * 0.37f) + fall * 0.26f + sin(phase * 1.4f + i) * 0.04f) % 1.15f - 0.08f
            val px = driftX * w
            val py = (fall * 1.16f - 0.08f) * h
            val rx = (5.5f + (i % 3) * 2.4f) * d
            val ry = rx * 0.52f
            val a = (sin(fall * 3.14159f) * 205f).toInt().coerceIn(0, 220)
            canvas.save()
            canvas.translate(px, py)
            canvas.rotate((phase * 48f + i * 33f) % 360f)
            themePaint.color = if (i % 3 == 0) Color.argb(a, 249, 168, 212) else if (i % 3 == 1) Color.argb(a, 251, 207, 232) else Color.argb(a, 253, 242, 248)
            canvas.drawOval(-rx, -ry, rx, ry, themePaint)
            canvas.restore()
        }
    }

    private fun drawCustomTheme(canvas: Canvas, w: Float, h: Float) {
        // Jika tidak ada foto/GIF custom yang dipilih, gambar base gradient gelap elegan
        if (customCfg.bgType == "none" || customCfg.bgPath.isBlank()) {
            bgPaint.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    Color.parseColor("#FF050A18"),
                    Color.parseColor("#FF0D1B38"),
                    Color.parseColor("#FF14122B")
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, bgPaint)
            bgPaint.shader = null
        }
        customRenderer.drawParticlesList(canvas, w, h, customCfg.particlePresets, phase, customAccentColor)
        customRenderer.drawEffectsList(canvas, w, h, customCfg.effectPresets, phase, customAccentColor)
    }

    private fun drawFluidRibbon(
        canvas: Canvas,
        w: Float,
        h: Float,
        baseRatioY: Float,
        phaseOffset: Float,
        freq: Float,
        r: Float,
        g: Float,
        b: Float,
        alpha: Int
    ) {
        val baseY = h * baseRatioY
        val amp = h * curAmp
        val steps = 8
        val dx = w / steps

        ribbonPath.reset()
        ribbonPath.moveTo(0f, h)
        var prevX = 0f
        var prevY = baseY + amp * sin(phase * freq + phaseOffset)
        ribbonPath.lineTo(prevX, prevY)

        for (i in 1..steps) {
            val x = dx * i
            val norm = x / w
            val y = baseY +
                amp * sin(norm * 5.2f + phase * freq + phaseOffset) +
                (amp * 0.42f) * cos(norm * 3.1f - phase * 0.75f + phaseOffset * 0.5f)
            val midX = (prevX + x) * 0.5f
            ribbonPath.cubicTo(midX, prevY, midX, y, x, y)
            prevX = x
            prevY = y
        }
        ribbonPath.lineTo(w, h)
        ribbonPath.close()

        ribbonPaint.shader = LinearGradient(
            0f, baseY - amp, 0f, h,
            intArrayOf(
                Color.argb(alpha, r.toInt(), g.toInt(), b.toInt()),
                Color.argb((alpha * 0.35f).toInt(), r.toInt(), g.toInt(), b.toInt()),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(ribbonPath, ribbonPaint)
    }
}

