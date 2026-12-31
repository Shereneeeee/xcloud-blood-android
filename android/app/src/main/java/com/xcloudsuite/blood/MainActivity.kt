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
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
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
        loadActiveProfileMeta()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix(activeProfileId.replace(Regex("[^a-zA-Z0-9_]"), "_"))
            } catch (_: Exception) {}
        }

        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
                    Log.d("XCSWebView", "${consoleMessage.messageLevel()}: ${consoleMessage.message()} (${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                }
                return super.onConsoleMessage(consoleMessage)
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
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

        // Layar penuh pemilihan profil gaya Netflix ("Siapa yang bermain?")
        profileGateOverlay = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#FF0B0D12"))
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
            setBackgroundColor(Color.parseColor("#FF07090D"))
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

    private fun enterXboxNow(playIntro: Boolean = true) {
        profileGateOverlay.visibility = View.GONE
        if (!hasLoadedXbox) {
            hasLoadedXbox = true
            loadXboxWithSavedRegion()
        }
        if (playIntro) {
            playFuturisticProfileIntro()
        }
    }

    private fun playFuturisticProfileIntro() {
        loadActiveProfileMeta()
        val accentHex = try {
            Color.parseColor(activeProfileColor)
            activeProfileColor
        } catch (_: Exception) {
            "#3B82F6"
        }
        val accentColor = Color.parseColor(accentHex)

        profileIntroOverlay.handler?.removeCallbacksAndMessages(null)
        profileIntroOverlay.removeAllViews()
        profileIntroOverlay.alpha = 1f
        profileIntroOverlay.scaleX = 1f
        profileIntroOverlay.scaleY = 1f
        profileIntroOverlay.visibility = View.VISIBLE

        val ambientBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(255, 7, 15, 32),
                Color.argb(255, 4, 8, 17),
                Color.argb(255, 2, 4, 8)
            )
        )
        profileIntroOverlay.background = ambientBg

        // Partikel bokeh lembut bergerak naik sepanjang intro
        val particleLayer = FrameLayout(this)
        val dm = resources.displayMetrics
        val wPx = if (dm.widthPixels > 0) dm.widthPixels else 1920
        val hPx = if (dm.heightPixels > 0) dm.heightPixels else 1080
        val particleSpecs = listOf(
            Triple(0.08f, 0.78f, 9), Triple(0.16f, 0.62f, 6), Triple(0.24f, 0.88f, 11),
            Triple(0.32f, 0.72f, 5), Triple(0.41f, 0.90f, 8), Triple(0.49f, 0.76f, 6),
            Triple(0.57f, 0.85f, 12), Triple(0.65f, 0.66f, 7), Triple(0.73f, 0.80f, 9),
            Triple(0.81f, 0.68f, 5), Triple(0.89f, 0.86f, 10), Triple(0.94f, 0.58f, 6),
            Triple(0.19f, 0.36f, 5), Triple(0.82f, 0.34f, 6)
        )
        for ((idx, spec) in particleSpecs.withIndex()) {
            val (rx, ry, sizeDp) = spec
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        when (idx % 3) {
                            0 -> accentColor
                            1 -> Color.parseColor("#FF93C5FD")
                            else -> Color.parseColor("#FFE2E8F0")
                        }
                    )
                }
                alpha = 0f
                translationX = wPx * rx
                translationY = hPx * ry
            }
            particleLayer.addView(dot, FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)))
            dot.animate()
                .alpha(if (idx % 3 == 2) 0.22f else 0.36f)
                .translationY(hPx * (ry - 0.34f))
                .setStartDelay(idx * 90L)
                .setDuration(4200L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
        profileIntroOverlay.addView(
            particleLayer,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // Aura radial berlapis
        val outerAura = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(195).toFloat()
                colors = intArrayOf(
                    Color.argb(105, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                    Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                )
            }
            alpha = 0f
            scaleX = 0.72f
            scaleY = 0.72f
        }
        profileIntroOverlay.addView(
            outerAura,
            FrameLayout.LayoutParams(dp(390), dp(390), Gravity.CENTER).apply { bottomMargin = dp(32) }
        )

        val innerAura = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(120).toFloat()
                colors = intArrayOf(
                    Color.argb(80, 226, 238, 255),
                    Color.argb(0, 226, 238, 255)
                )
            }
            alpha = 0f
            scaleX = 0.65f
            scaleY = 0.65f
        }
        profileIntroOverlay.addView(
            innerAura,
            FrameLayout.LayoutParams(dp(240), dp(240), Gravity.CENTER).apply { bottomMargin = dp(32) }
        )

        // Wrapper utama (Avatar selalu terlihat, lalu teks fase 1 diganti teks fase 2!)
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(22), dp(28), dp(22))
        }

        val avatarStage = FrameLayout(this)

        val outerRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(28).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.argb(135, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            }
            alpha = 0f
            rotation = -26f
            scaleX = 0.84f
            scaleY = 0.84f
        }
        avatarStage.addView(outerRing, FrameLayout.LayoutParams(dp(136), dp(136), Gravity.CENTER))

        val innerRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            alpha = 0f
            rotation = 18f
            scaleX = 0.88f
            scaleY = 0.88f
        }
        avatarStage.addView(innerRing, FrameLayout.LayoutParams(dp(122), dp(122), Gravity.CENTER))

        val avatarView = buildProfileAvatarView(
            activeProfileName,
            accentHex,
            activeProfileAvatarPath,
            108,
            isCurrent = true
        ).apply {
            alpha = 0f
            scaleX = 0.78f
            scaleY = 0.78f
        }
        avatarStage.addView(avatarView, FrameLayout.LayoutParams(dp(108), dp(108), Gravity.CENTER))

        centerCol.addView(avatarStage, LinearLayout.LayoutParams(dp(156), dp(156)).apply { bottomMargin = dp(14) })

        // Stage teks (ditumpuk di FrameLayout agar fase loading -> fase welcome transisi halus tanpa lompatan!)
        val textStage = FrameLayout(this)

        // === FASE 1: Loading Awal ===
        val loadingGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 1f
        }
        val eyebrowTv = TextView(this).apply {
            text = "XCLOUD SUITE  •  EXCLUSIVE SESSION"
            setTextColor(Color.parseColor("#FF7E96B8"))
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            letterSpacing = 0.24f
            alpha = 0f
            translationY = dp(8).toFloat()
        }
        loadingGroup.addView(eyebrowTv)

        val loadStatusTv = TextView(this).apply {
            text = "Menyiapkan sesi & ruang client terisolasi..."
            setTextColor(Color.parseColor("#FFB5C7E3"))
            textSize = 12f
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            alpha = 0f
            translationY = dp(10).toFloat()
            setPadding(0, dp(8), 0, dp(16))
        }
        loadingGroup.addView(loadStatusTv)

        val barTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFFFFF"))
                cornerRadius = dp(4).toFloat()
            }
        }
        val barFill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(4).toFloat()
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
        loadingGroup.addView(barTrack, LinearLayout.LayoutParams(dp(230), dp(3)))

        textStage.addView(
            loadingGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        // === FASE 2: Tulisan "Selamat datang, [User]" SETELAH loading selesai (ala PS5) ===
        val welcomeGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
            visibility = View.INVISIBLE
        }
        val welcomeTv = TextView(this).apply {
            text = "Selamat datang,"
            setTextColor(Color.parseColor("#FFC3D1E8"))
            textSize = 16.5f
            gravity = Gravity.CENTER
            letterSpacing = 0.09f
            alpha = 0f
            translationY = dp(14).toFloat()
        }
        welcomeGroup.addView(welcomeTv)

        val nameTv = TextView(this).apply {
            text = activeProfileName
            setTextColor(Color.WHITE)
            textSize = 32f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            alpha = 0f
            translationY = dp(18).toFloat()
            scaleX = 0.94f
            scaleY = 0.94f
            setPadding(0, dp(3), 0, 0)
        }
        welcomeGroup.addView(nameTv)

        textStage.addView(
            welcomeGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        centerCol.addView(textStage, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(104)))

        profileIntroOverlay.addView(
            centerCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val decel = DecelerateInterpolator()
        val smooth = AccelerateDecelerateInterpolator()

        // Mulai FASE 1 (0ms -> ~2350ms)
        outerAura.animate().alpha(1f).scaleX(1.16f).scaleY(1.16f).setDuration(2000L).setInterpolator(smooth).start()
        innerAura.animate().alpha(0.85f).scaleX(1.08f).scaleY(1.08f).setStartDelay(180L).setDuration(1800L).setInterpolator(smooth).start()
        outerRing.animate().alpha(0.75f).rotation(6f).scaleX(1f).scaleY(1f).setDuration(1600L).setInterpolator(smooth).start()
        innerRing.animate().alpha(0.60f).rotation(-5f).scaleX(1f).scaleY(1f).setStartDelay(120L).setDuration(1500L).setInterpolator(smooth).start()
        avatarView.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(80L).setDuration(720L).setInterpolator(decel).start()

        eyebrowTv.animate().alpha(0.92f).translationY(0f).setStartDelay(180L).setDuration(640L).setInterpolator(decel).start()
        loadStatusTv.animate().alpha(0.9f).translationY(0f).setStartDelay(320L).setDuration(640L).setInterpolator(decel).start()
        barFill.animate().scaleX(1f).setStartDelay(380L).setDuration(1950L).setInterpolator(smooth).start()

        // Transisi ke FASE 2 setelah loading bar selesai (2450ms)
        profileIntroOverlay.postDelayed({
            loadingGroup.animate()
                .alpha(0f)
                .translationY(dp(-10).toFloat())
                .setDuration(380L)
                .setInterpolator(decel)
                .withEndAction { loadingGroup.visibility = View.GONE }
                .start()

            // Sedikit glow-boost saat menyambut user
            outerAura.animate().scaleX(1.26f).scaleY(1.26f).setDuration(900L).setInterpolator(smooth).start()
            avatarView.animate().scaleX(1.04f).scaleY(1.04f).setDuration(650L).setInterpolator(decel).start()

            welcomeGroup.visibility = View.VISIBLE
            welcomeGroup.alpha = 1f

            welcomeTv.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(220L)
                .setDuration(650L)
                .setInterpolator(decel)
                .start()

            nameTv.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f).scaleY(1f)
                .setStartDelay(420L)
                .setDuration(780L)
                .setInterpolator(decel)
                .start()
        }, 2450L)

        // Tutup intro secara halus setelah "Selamat datang, [User]" tampil (~4.75 detik total)
        profileIntroOverlay.postDelayed({
            profileIntroOverlay.animate()
                .alpha(0f)
                .scaleX(1.05f).scaleY(1.05f)
                .setDuration(520L)
                .setInterpolator(decel)
                .withEndAction {
                    profileIntroOverlay.visibility = View.GONE
                    profileIntroOverlay.scaleX = 1f
                    profileIntroOverlay.scaleY = 1f
                    profileIntroOverlay.alpha = 1f
                }
                .start()
        }, 4750L)
    }

    private fun switchToProfileAndRestart(profileId: String) {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        gp.edit().putString(keyActiveProfile, profileId).commit()
        val restartIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (restartIntent != null) {
            restartIntent.putExtra(extraSkipProfileGate, true)
            restartIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(restartIntent)
        }
        finishAffinity()
        exitProcess(0)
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
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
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
            setStroke(dp(if (isCurrent) 3 else 1), Color.parseColor(if (isCurrent) "#FFFFFFFF" else "#33FFFFFF"))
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
                        setStroke(dp(3), Color.parseColor("#FFFFFFFF"))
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
        profileGateOverlay.removeAllViews()
        profileGateOverlay.visibility = View.VISIBLE

        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(18), dp(24), dp(18))
        }

        val title = TextView(this).apply {
            text = if (manageProfilesMode) "Kelola Profil" else "Siapa yang bermain?"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        rootCol.addView(title)

        val subtitle = TextView(this).apply {
            text = if (manageProfilesMode) {
                "Ketuk profil untuk ubah nama, ganti foto (PFP), atau hapus."
            } else {
                "Setiap profil punya ruang cookie, cache & identitas client terpisah."
            }
            setTextColor(Color.parseColor("#FF8B95A5"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(22))
        }
        rootCol.addView(subtitle)

        val hScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val arr = getProfilesArray()
        val tileSize = 104

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pid = o.optString("id")
            val pname = o.optString("name", "Profil")
            val pcolor = o.optString("color", avatarColors[i % avatarColors.size])
            val avatarPath = o.optString("avatarPath", "")
            val isCurrent = (pid == activeProfileId)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
            }

            val avatarBox = buildProfileAvatarView(pname, pcolor, avatarPath, tileSize, isCurrent)
            if (manageProfilesMode) {
                val editScrim = TextView(this).apply {
                    text = "EDIT"
                    setTextColor(Color.WHITE)
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#99000000"))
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
            }
            card.addView(avatarBox, LinearLayout.LayoutParams(dp(tileSize), dp(tileSize)))

            val nameTv = TextView(this).apply {
                text = pname
                setTextColor(if (isCurrent) Color.WHITE else Color.parseColor("#FFC7CFD9"))
                textSize = 13.5f
                typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(8), 0, 0)
            }
            card.addView(nameTv, LinearLayout.LayoutParams(dp(tileSize + 10), LinearLayout.LayoutParams.WRAP_CONTENT))

            val metaTv = TextView(this).apply {
                text = if (isCurrent) "• Aktif" else "Client terpisah"
                setTextColor(Color.parseColor(if (isCurrent) "#FF4ADE80" else "#FF64748B"))
                textSize = 10f
                gravity = Gravity.CENTER
            }
            card.addView(metaTv)

            card.setOnClickListener {
                if (manageProfilesMode) {
                    showEditProfileDialog(pid, pname, avatarPath, isCurrent, allowClose)
                } else {
                    if (isCurrent) {
                        enterXboxNow()
                    } else {
                        Toast.makeText(this, "Membuka profil '$pname'...", Toast.LENGTH_SHORT).show()
                        switchToProfileAndRestart(pid)
                    }
                }
            }

            row.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            })
        }

        // Kartu "+ Tambah Profil"
        val addCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val plusBox = TextView(this).apply {
            text = "+"
            setTextColor(Color.parseColor("#FF9CA3AF"))
            textSize = 42f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF141821"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }
        addCard.addView(plusBox, LinearLayout.LayoutParams(dp(tileSize), dp(tileSize)))
        val addLabel = TextView(this).apply {
            text = "Tambah"
            setTextColor(Color.parseColor("#FF9CA3AF"))
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        addCard.addView(addLabel)
        addCard.setOnClickListener { showCreateProfileDialog() }

        row.addView(addCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            leftMargin = dp(8)
            rightMargin = dp(8)
        })

        hScroll.addView(row)
        rootCol.addView(hScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Baris tombol aksi bawah (Kelola Profil / Selesai / Kembali)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, 0)
        }

        val btnManage = TextView(this).apply {
            text = if (manageProfilesMode) "Selesai" else "Kelola Profil"
            setTextColor(if (manageProfilesMode) Color.parseColor("#FF0B0D12") else Color.parseColor("#FFD1D5DB"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(9), dp(20), dp(9))
            background = GradientDrawable().apply {
                setColor(if (manageProfilesMode) Color.WHITE else Color.TRANSPARENT)
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor(if (manageProfilesMode) "#FFFFFFFF" else "#55FFFFFF"))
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
                setTextColor(Color.parseColor("#FF9CA3AF"))
                textSize = 12.5f
                setPadding(dp(18), dp(9), dp(18), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF181C26"))
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
                setOnClickListener {
                    manageProfilesMode = false
                    profileGateOverlay.visibility = View.GONE
                }
            }
            btnRow.addView(btnClose, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(12)
            })
        }

        rootCol.addView(btnRow)
        profileGateOverlay.addView(
            rootCol,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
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

    private fun showEditProfileDialog(pid: String, currentName: String, avatarPath: String, isCurrent: Boolean, allowClose: Boolean) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
            setBackgroundColor(Color.parseColor("#FF111318"))
        }

        val nameInput = EditText(this).apply {
            setText(currentName)
            hint = "Nama profil"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FF6B7280"))
            setSingleLine(true)
            maxLines = 1
        }
        wrap.addView(nameInput)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        var dialogRef: AlertDialog? = null

        val btnChangePfp = Button(this).apply {
            text = "Ganti Foto (PFP)"
            isAllCaps = false
            setOnClickListener {
                pendingAvatarProfileId = pid
                dialogRef?.dismiss()
                launchImagePicker(reqPickAvatarExisting)
            }
        }
        btnRow.addView(btnChangePfp)

        if (avatarPath.isNotBlank()) {
            val btnResetPfp = Button(this).apply {
                text = "Hapus Foto"
                isAllCaps = false
                setOnClickListener {
                    updateProfileAvatarPath(pid, "")
                    try { File(avatarPath).delete() } catch (_: Exception) {}
                    dialogRef?.dismiss()
                    showNetflixProfileGate(allowClose = allowClose)
                }
            }
            btnRow.addView(btnResetPfp)
        }
        wrap.addView(btnRow)

        val builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Edit Profil")
            .setView(wrap)
            .setPositiveButton("Simpan Nama") { _, _ ->
                val newName = nameInput.text?.toString()?.trim().orEmpty()
                if (newName.isNotEmpty()) {
                    val arr = getProfilesArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        if (o.optString("id") == pid) {
                            o.put("name", newName)
                            break
                        }
                    }
                    saveProfilesArray(arr)
                    if (isCurrent) activeProfileName = newName
                }
                showNetflixProfileGate(allowClose = allowClose)
            }
            .setNegativeButton("Batal", null)

        val curArr = getProfilesArray()
        if (curArr.length() > 1 && !isCurrent) {
            builder.setNeutralButton("Hapus Profil") { _, _ ->
                val nextArr = JSONArray()
                for (i in 0 until curArr.length()) {
                    val o = curArr.optJSONObject(i) ?: continue
                    if (o.optString("id") != pid) nextArr.put(o)
                }
                saveProfilesArray(nextArr)
                if (avatarPath.isNotBlank()) {
                    try { File(avatarPath).delete() } catch (_: Exception) {}
                }
                showNetflixProfileGate(allowClose = allowClose)
            }
        }

        val dialog = builder.create()
        dialogRef = dialog
        dialog.show()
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
        try { webView.onPause() } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        try { webView.onResume() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        try { profileIntroOverlay.handler?.removeCallbacksAndMessages(null) } catch (_: Exception) {}
        try { webView.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (profileGateOverlay.visibility == View.VISIBLE && hasLoadedXbox) {
            manageProfilesMode = false
            profileGateOverlay.visibility = View.GONE
            return
        }
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    inner class AndroidBridge(private val ctx: Context) {
        @JavascriptInterface fun getAppVersion(): String = "7.5.0"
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
                            setRequestProperty("User-Agent", "xCloudSuite-Android/7.5.0")
                        }
                        try {
                            if (conn.responseCode in 200..299) return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        } finally { conn.disconnect() }
                    }
                    fun httpGetDataUrl(urlStr: String): String? {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "xCloudSuite-Android/7.5.0")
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
