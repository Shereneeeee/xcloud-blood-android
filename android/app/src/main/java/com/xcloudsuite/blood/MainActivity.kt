package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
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
    private lateinit var activeProfileId: String
    private lateinit var activeProfileName: String
    private lateinit var activeClientBuild: String

    private val globalPrefsName = "xcloud_profiles_global"
    private val keyProfiles = "profiles_json"
    private val keyActiveProfile = "active_profile_id"

    private val keyRegionIp = "region_ip"
    private val keyUaMode = "ua_mode"

    private fun profilePrefsName(): String = "xcloud_prefs_$activeProfileId"

    private val avatarColors = listOf(
        "#22C55E", "#3B82F6", "#EC4899", "#F59E0B", "#8B5CF6", "#EF4444", "#06B6D4"
    )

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
        }
        val arr = JSONArray().put(defObj)
        gp.edit().putString(keyProfiles, arr.toString()).putString(keyActiveProfile, "default_p1").apply()
        return arr
    }

    private fun saveProfilesArray(arr: JSONArray) {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        gp.edit().putString(keyProfiles, arr.toString()).apply()
    }

    private fun loadActiveProfileMeta() {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        val arr = getProfilesArray()
        val wantedId = gp.getString(keyActiveProfile, null)
        var chosen: JSONObject? = null
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id") == wantedId) { chosen = o; break }
        }
        val picked: JSONObject = chosen ?: arr.getJSONObject(0)
        activeProfileId = picked.optString("id", "default_p1")
        activeProfileName = picked.optString("name", "Utama")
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
        hideSystemBars()

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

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

        setContentView(root)
        loadXboxWithSavedRegion()
    }

    private fun switchToProfileAndRestart(profileId: String) {
        val gp = getSharedPreferences(globalPrefsName, Context.MODE_PRIVATE)
        gp.edit().putString(keyActiveProfile, profileId).apply()
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(intent)
        }
        finishAffinity()
        exitProcess(0)
    }

    private fun showProfilePickerDialog() {
        val arr = getProfilesArray()
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            setBackgroundColor(Color.parseColor("#FF0E1015"))
        }

        val sub = TextView(this).apply {
            text = "Setiap profil memiliki ruang cookie, cache, dan identitas client yang terpisah total."
            setTextColor(Color.parseColor("#FF9CA3AF"))
            textSize = 11.5f
            setPadding(0, 0, 0, dp(12))
        }
        outer.addView(sub)

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        var dialogRef: AlertDialog? = null

        fun rebuildList() {
            grid.removeAllViews()
            val curArr = getProfilesArray()
            for (i in 0 until curArr.length()) {
                val o = curArr.optJSONObject(i) ?: continue
                val pid = o.optString("id")
                val pname = o.optString("name", "Profil")
                val pcolor = o.optString("color", "#22C55E")
                val isCurrent = (pid == activeProfileId)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(10), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(if (isCurrent) "#FF1C2430" else "#FF151820"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(if (isCurrent) 2 else 1), Color.parseColor(if (isCurrent) pcolor else "#FF262C38"))
                    }
                    val mlp = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                    layoutParams = mlp
                }

                val badge = TextView(this).apply {
                    text = pname.take(1).uppercase(Locale.ROOT)
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(pcolor))
                    }
                }
                row.addView(badge, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(12) })

                val meta = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }
                val tvName = TextView(this).apply {
                    text = pname + if (isCurrent) "  •  Aktif" else ""
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                }
                val tvId = TextView(this).apply {
                    text = "Client: ${o.optString("build", "94.0.4606.31")}"
                    setTextColor(Color.parseColor("#FF8B95A5"))
                    textSize = 11f
                }
                meta.addView(tvName)
                meta.addView(tvId)
                row.addView(meta, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

                if (curArr.length() > 1 && !isCurrent) {
                    val btnDel = Button(this).apply {
                        text = "Hapus"
                        textSize = 10.5f
                        isAllCaps = false
                        setOnClickListener {
                            val nextArr = JSONArray()
                            for (j in 0 until curArr.length()) {
                                val item = curArr.optJSONObject(j) ?: continue
                                if (item.optString("id") != pid) nextArr.put(item)
                            }
                            saveProfilesArray(nextArr)
                            rebuildList()
                        }
                    }
                    row.addView(btnDel)
                }

                row.setOnClickListener {
                    if (isCurrent) {
                        dialogRef?.dismiss()
                    } else {
                        dialogRef?.dismiss()
                        Toast.makeText(this, "Memindah ke profil '$pname'...", Toast.LENGTH_SHORT).show()
                        switchToProfileAndRestart(pid)
                    }
                }
                grid.addView(row)
            }
        }

        rebuildList()
        outer.addView(grid)

        val addBtn = Button(this).apply {
            text = "+ Tambah Profil Baru"
            isAllCaps = false
            setOnClickListener {
                val nameInput = EditText(this@MainActivity).apply {
                    hint = "Nama profil (mis. Akun 2)"
                    setTextColor(Color.WHITE)
                    setHintTextColor(Color.parseColor("#FF6B7280"))
                }
                AlertDialog.Builder(this@MainActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Buat Profil Terisolasi")
                    .setView(nameInput)
                    .setPositiveButton("Buat & Pakai") { _, _ ->
                        val n = nameInput.text?.toString()?.trim().orEmpty().ifEmpty { "Profil ${getProfilesArray().length() + 1}" }
                        val curArr = getProfilesArray()
                        val uid = "p_" + UUID.randomUUID().toString().replace("-", "").take(10)
                        val patchNum = 10 + (uid.hashCode() and 0x5F)
                        val color = avatarColors[curArr.length() % avatarColors.size]
                        val obj = JSONObject().apply {
                            put("id", uid)
                            put("name", n)
                            put("color", color)
                            put("build", "94.0.4606.$patchNum")
                        }
                        curArr.put(obj)
                        saveProfilesArray(curArr)
                        dialogRef?.dismiss()
                        switchToProfileAndRestart(uid)
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        }
        outer.addView(addBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val scroll = ScrollView(this).apply { addView(outer) }
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Siapa yang bermain?")
            .setView(scroll)
            .setNegativeButton("Tutup", null)
            .create()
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
            "xcloud_suite/defaults.js",
            "xcloud_suite/gamepad-emulator.js",
            "xcloud_suite/inject.js",
            "xcloud_suite/bridge.js",
            "xcloud_suite/overlay.js"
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

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }

    inner class AndroidBridge(private val ctx: Context) {
        @JavascriptInterface fun getAppVersion(): String = "6.2.2"
        @JavascriptInterface fun getProfileName(): String = activeProfileName
        @JavascriptInterface fun openProfilePicker() { runOnUiThread { showProfilePickerDialog() } }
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
                            setRequestProperty("User-Agent", "xCloudSuite-Android/6.2.2")
                        }
                        try {
                            if (conn.responseCode in 200..299) return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        } finally { conn.disconnect() }
                    }
                    fun httpGetDataUrl(urlStr: String): String? {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"; connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "xCloudSuite-Android/6.2.2")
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
