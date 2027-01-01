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
            "#60A5FA"
        }
        val accentColor = Color.parseColor(accentHex)

        profileIntroOverlay.handler?.removeCallbacksAndMessages(null)
        profileIntroOverlay.removeAllViews()
        profileIntroOverlay.alpha = 1f
        profileIntroOverlay.scaleX = 1f
        profileIntroOverlay.scaleY = 1f
        profileIntroOverlay.visibility = View.VISIBLE

        // Latar gelap bernuansa biru-malam PS5 yang tenang (tanpa partikel ramai)
        profileIntroOverlay.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#FF0B1424"),
                Color.parseColor("#FF060910"),
                Color.parseColor("#FF030407")
            )
        )

        // Satu sapuan cahaya atmosferik lembut di latar belakang (tenang & berkelas)
        val ambientSheen = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(260).toFloat()
                colors = intArrayOf(
                    Color.argb(46, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                    Color.argb(26, 148, 184, 232),
                    Color.argb(0, 10, 16, 28)
                )
            }
            alpha = 0f
            scaleX = 0.92f
            scaleY = 0.92f
        }
        profileIntroOverlay.addView(
            ambientSheen,
            FrameLayout.LayoutParams(dp(520), dp(520), Gravity.CENTER).apply { bottomMargin = dp(24) }
        )

        // Susunan utama di tengah layar
        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }

        // Avatar profil bersih tanpa bingkai kotak berputar
        val avatarSize = 96
        val avatarView = buildProfileAvatarView(
            activeProfileName,
            accentHex,
            activeProfileAvatarPath,
            avatarSize,
            isCurrent = false
        ).apply {
            alpha = 0f
            scaleX = 0.92f
            scaleY = 0.92f
            translationY = dp(6).toFloat()
        }
        // Tambahkan rim tipis platinum yang sangat halus di atas avatar
        val subtleRim = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#55E2E8F0"))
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
            LinearLayout.LayoutParams(dp(avatarSize), dp(avatarSize)).apply { bottomMargin = dp(22) }
        )

        // Stage teks ditumpuk agar transisi Fase 1 (Loading) -> Fase 2 (Selamat datang) mulus
        val textStage = FrameLayout(this)

        // === FASE 1: Loading minimal ala PS5 ===
        val loadingGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 1f
        }
        val loadStatusTv = TextView(this).apply {
            text = "Menyiapkan sesi..."
            setTextColor(Color.parseColor("#FF9FB0C7"))
            textSize = 12.5f
            gravity = Gravity.CENTER
            letterSpacing = 0.02f
            alpha = 0f
            translationY = dp(6).toFloat()
            setPadding(0, 0, 0, dp(14))
        }
        loadingGroup.addView(loadStatusTv)

        val barTrack = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26FFFFFF"))
                cornerRadius = dp(2).toFloat()
            }
        }
        val barFill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FFF1F5F9"))
                cornerRadius = dp(2).toFloat()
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
        loadingGroup.addView(barTrack, LinearLayout.LayoutParams(dp(200), dp(2.5f.toInt().coerceAtLeast(2))))

        textStage.addView(
            loadingGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        // === FASE 2: Sapaan tenang ala PS5 setelah loading selesai ===
        val welcomeGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
            visibility = View.INVISIBLE
        }
        val welcomeTv = TextView(this).apply {
            text = "Selamat datang,"
            setTextColor(Color.parseColor("#FFA9B9CF"))
            textSize = 15f
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            alpha = 0f
            translationY = dp(8).toFloat()
        }
        welcomeGroup.addView(welcomeTv)

        val nameTv = TextView(this).apply {
            text = activeProfileName
            setTextColor(Color.WHITE)
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            alpha = 0f
            translationY = dp(10).toFloat()
            setPadding(0, dp(2), 0, dp(10))
        }
        welcomeGroup.addView(nameTv)

        val accentRule = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#66E2E8F0"))
                cornerRadius = dp(1).toFloat()
            }
            alpha = 0f
            scaleX = 0.2f
        }
        welcomeGroup.addView(accentRule, LinearLayout.LayoutParams(dp(32), dp(2)))

        textStage.addView(
            welcomeGroup,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        centerCol.addView(
            textStage,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(88))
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

        // Fase 1 (0ms -> ~2000ms): tenang, halus, tanpa efek berlebih
        ambientSheen.animate().alpha(0.65f).scaleX(1f).scaleY(1f).setDuration(1400L).setInterpolator(smooth).start()
        avatarView.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setStartDelay(60L).setDuration(520L).setInterpolator(decel).start()
        loadStatusTv.animate().alpha(1f).translationY(0f).setStartDelay(140L).setDuration(420L).setInterpolator(decel).start()
        barFill.animate().scaleX(1f).setStartDelay(200L).setDuration(1750L).setInterpolator(smooth).start()

        // Fase 2 (2050ms -> 3950ms): loading memudar -> "Selamat datang, [Profil]" muncul bersih
        profileIntroOverlay.postDelayed({
            loadingGroup.animate()
                .alpha(0f)
                .translationY(dp(-6).toFloat())
                .setDuration(280L)
                .setInterpolator(decel)
                .withEndAction { loadingGroup.visibility = View.GONE }
                .start()

            ambientSheen.animate().alpha(0.95f).scaleX(1.06f).scaleY(1.06f).setDuration(850L).setInterpolator(smooth).start()
            avatarView.animate().scaleX(1.03f).scaleY(1.03f).setDuration(520L).setInterpolator(decel).start()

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
                .setStartDelay(280L)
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
        }, 2050L)

        // Keluar halus tanpa zoom berlebihan (3950ms -> 4400ms)
        profileIntroOverlay.postDelayed({
            profileIntroOverlay.animate()
                .alpha(0f)
                .setDuration(450L)
                .setInterpolator(decel)
                .withEndAction {
                    profileIntroOverlay.visibility = View.GONE
                    profileIntroOverlay.scaleX = 1f
                    profileIntroOverlay.scaleY = 1f
                    profileIntroOverlay.alpha = 1f
                }
                .start()
        }, 3950L)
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

        // Latar konsol biru-malam berlapis agar layar terasa hidup dan tidak kosong
        profileGateOverlay.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#FF0D1526"),
                Color.parseColor("#FF070A12"),
                Color.parseColor("#FF04060B")
            )
        )

        val backdropGlow = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(320).toFloat()
                colors = intArrayOf(
                    Color.argb(38, 96, 165, 250),
                    Color.argb(14, 148, 163, 184),
                    Color.argb(0, 7, 10, 18)
                )
            }
        }
        profileGateOverlay.addView(
            backdropGlow,
            FrameLayout.LayoutParams(dp(640), dp(420), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(-140)
            }
        )

        val arr = getProfilesArray()
        val profileCount = arr.length()
        val totalTiles = profileCount + 1 // +1 untuk kartu Tambah

        // Hitung ukuran tile adaptif agar 5–6 kartu muat penuh tanpa terpotong di landscape HP
        val dm = resources.displayMetrics
        val density = if (dm.density > 0f) dm.density else 1f
        val screenWidthDp = (dm.widthPixels / density).toInt().coerceAtLeast(360)
        val safeSideDp = 36
        val horizontalPaddingDp = 12
        val tileGapDp = 12
        val usableWidthDp = (screenWidthDp - (safeSideDp * 2) - (horizontalPaddingDp * 2)).coerceAtLeast(280)

        // Muatkan hingga 6 tile sekaligus; bila lebih dari 6 baru scroll horizontal dari kiri (anti-crop!)
        val fitCount = totalTiles.coerceAtMost(6)
        val cardExtraDp = 16 // padding kiri+kanan di dalam setiap kartu
        val maxFitTileDp = ((usableWidthDp - (tileGapDp * (fitCount - 1))) / fitCount) - cardExtraDp
        val tileSize = maxFitTileDp.coerceIn(72, 102)
        val cardWidthDp = tileSize + cardExtraDp
        val totalRowWidthDp = (totalTiles * cardWidthDp) + ((totalTiles - 1) * tileGapDp)
        val overflowsScreen = totalRowWidthDp > usableWidthDp

        val rootCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(safeSideDp), dp(16), dp(safeSideDp), dp(14))
        }

        // Top Bar ringkas: identitas app + jumlah profil
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        val brandTv = TextView(this).apply {
            text = "xCloud Suite"
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.02f
        }
        topBar.addView(brandTv)

        val countBadge = TextView(this).apply {
            text = "$profileCount Profil"
            setTextColor(Color.parseColor("#FF9FB0C7"))
            textSize = 11f
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#18FFFFFF"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#22FFFFFF"))
            }
        }
        topBar.addView(countBadge, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(10) })

        val topSpacer = View(this)
        topBar.addView(topSpacer, LinearLayout.LayoutParams(0, 1, 1f))

        val modeHint = TextView(this).apply {
            text = if (manageProfilesMode) "Mode Kelola" else "Pilih Sesi"
            setTextColor(Color.parseColor(if (manageProfilesMode) "#FF93C5FD" else "#FF7E8DA3"))
            textSize = 11.5f
        }
        topBar.addView(modeHint)

        rootCol.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Spacer atas fleksibel
        rootCol.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Judul & subjudul ringkas
        val headerBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(18))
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
            setTextColor(Color.parseColor("#FF94A3B8"))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        headerBlock.addView(subtitle)
        rootCol.addView(headerBlock)

        // Baris kartu profil (anti-potong: START saat overflow, CENTER saat muat penuh!)
        val hScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = !overflowsScreen
            clipToPadding = false
            setPadding(dp(horizontalPaddingDp), dp(6), dp(horizontalPaddingDp), dp(6))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            alpha = 0f
            translationY = dp(10).toFloat()
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (overflowsScreen) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
        }

        val radiusDp = 16
        for (i in 0 until profileCount) {
            val o = arr.optJSONObject(i) ?: continue
            val pid = o.optString("id")
            val pname = o.optString("name", "Profil")
            val pcolor = o.optString("color", avatarColors[i % avatarColors.size])
            val avatarPath = o.optString("avatarPath", "")
            val isCurrent = (pid == activeProfileId)

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply {
                    setColor(if (isCurrent) Color.parseColor("#18FFFFFF") else Color.parseColor("#0AFFFFFF"))
                    cornerRadius = dp(radiusDp + 4).toFloat()
                    setStroke(dp(1), Color.parseColor(if (isCurrent) "#44E2E8F0" else "#16FFFFFF"))
                }
            }

            val avatarBox = buildProfileAvatarView(pname, pcolor, avatarPath, tileSize, isCurrent)
            if (manageProfilesMode) {
                val editScrim = TextView(this).apply {
                    text = "EDIT"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#A6050810"))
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
                setTextColor(if (isCurrent) Color.WHITE else Color.parseColor("#FFD2DBE8"))
                textSize = 12.5f
                typeface = if (isCurrent) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(8), 0, 0)
            }
            card.addView(nameTv, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))

            // Baris status selalu tinggi tetap agar semua kartu sejajar sempurna
            val statusTv = TextView(this).apply {
                text = if (isCurrent) "• Aktif" else " "
                setTextColor(Color.parseColor("#FF60A5FA"))
                textSize = 10f
                gravity = Gravity.CENTER
                maxLines = 1
                setPadding(0, dp(1), 0, 0)
            }
            card.addView(statusTv, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))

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

            row.addView(card, LinearLayout.LayoutParams(dp(cardWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (i > 0) leftMargin = dp(tileGapDp)
            })
        }

        // Kartu "+ Tambah" dengan tinggi & baseline identik dengan kartu profil
        val addCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0AFFFFFF"))
                cornerRadius = dp(radiusDp + 4).toFloat()
                setStroke(dp(1), Color.parseColor("#24FFFFFF"))
            }
        }
        val plusBox = TextView(this).apply {
            text = "+"
            setTextColor(Color.parseColor("#FFC7D2E3"))
            textSize = (tileSize * 0.38f).coerceIn(28f, 40f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#12FFFFFF"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        addCard.addView(plusBox, LinearLayout.LayoutParams(dp(tileSize), dp(tileSize)))

        val addLabel = TextView(this).apply {
            text = "Tambah"
            setTextColor(Color.parseColor("#FFB5C3D6"))
            textSize = 12.5f
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(0, dp(8), 0, 0)
        }
        addCard.addView(addLabel, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))

        val addSpacer = TextView(this).apply {
            text = " "
            textSize = 10f
            setPadding(0, dp(1), 0, 0)
        }
        addCard.addView(addSpacer, LinearLayout.LayoutParams(dp(tileSize), LinearLayout.LayoutParams.WRAP_CONTENT))
        addCard.setOnClickListener { showCreateProfileDialog() }

        row.addView(addCard, LinearLayout.LayoutParams(dp(cardWidthDp), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (profileCount > 0) leftMargin = dp(tileGapDp)
        })

        hScroll.addView(row)
        rootCol.addView(hScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Spacer bawah fleksibel
        rootCol.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        // Baris tombol aksi bawah + catatan kecil cookie/cache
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
            setTextColor(if (manageProfilesMode) Color.parseColor("#FF0B0F17") else Color.parseColor("#FFE2E8F0"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(20), dp(9), dp(20), dp(9))
            background = GradientDrawable().apply {
                setColor(if (manageProfilesMode) Color.parseColor("#FFF1F5F9") else Color.parseColor("#14FFFFFF"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor(if (manageProfilesMode) "#FFF1F5F9" else "#38FFFFFF"))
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
                setTextColor(Color.parseColor("#FFB5C3D6"))
                textSize = 12.5f
                setPadding(dp(18), dp(9), dp(18), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#10FFFFFF"))
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), Color.parseColor("#24FFFFFF"))
                }
                setOnClickListener {
                    manageProfilesMode = false
                    profileGateOverlay.visibility = View.GONE
                }
            }
            btnRow.addView(btnClose, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(10) })
        }
        footerCol.addView(btnRow)

        val privacyNote = TextView(this).apply {
            text = "Setiap profil memiliki cookie, cache & identitas client terpisah"
            setTextColor(Color.parseColor("#FF64748B"))
            textSize = 10.5f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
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

        // Transisi masuk ringan (compositor-only, <= 240ms)
        val decel = DecelerateInterpolator()
        headerBlock.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(decel).start()
        hScroll.animate().alpha(1f).translationY(0f).setStartDelay(50L).setDuration(240L).setInterpolator(decel).start()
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
        @JavascriptInterface fun getAppVersion(): String = "7.5.1"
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
                            setRequestProperty("User-Agent", "xCloudSuite-Android/7.5.1")
                        }
                        try {
                            if (conn.responseCode in 200..299) return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        } finally { conn.disconnect() }
                    }
                    fun httpGetDataUrl(urlStr: String): String? {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "xCloudSuite-Android/7.5.1")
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
