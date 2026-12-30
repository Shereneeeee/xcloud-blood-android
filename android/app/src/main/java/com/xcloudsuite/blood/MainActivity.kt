package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var cookieBtn: TextView
    private val prefsName = "xcloud_suite_prefs"
    private val keyRegionIp = "region_ip"
    private val keyUaMode = "ua_mode"

    private val uaTizen =
        "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) 94.0.4606.31/7.0 TV Safari/537.36"
    private val uaEdgeDesktop =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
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

        // Tombol native Cookie Editor (selalu jelas di halaman login Microsoft/Xbox, transparan ringan saat in-game)
        cookieBtn = TextView(this).apply {
            text = "Cookie"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = buildPillDrawable(isLogin = false)
            alpha = 1.0f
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
            u.contains("signin") ||
            u.contains("login")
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
            text = "Paste cookie format Cookie-Editor (JSON), Netscape (.txt), atau Header (name=value; ...).\nMenulis HttpOnly/Secure langsung ke CookieManager WebView."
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
        container.addView(
            input,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }

        val btnExport = Button(this).apply {
            text = "Export"
            textSize = 11.5f
            isAllCaps = false
        }
        val btnClear = Button(this).apply {
            text = "Clear"
            textSize = 11.5f
            isAllCaps = false
        }
        val btnCopy = Button(this).apply {
            text = "Copy"
            textSize = 11.5f
            isAllCaps = false
        }
        btnRow.addView(btnExport)
        btnRow.addView(btnCopy)
        btnRow.addView(btnClear)
        container.addView(btnRow)

        val scroll = ScrollView(this).apply { addView(container) }

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Cookie Editor (WebView)")
            .setView(scroll)
            .setPositiveButton("Import & Login", null)
            .setNegativeButton("Tutup", null)
            .create()

        btnExport.setOnClickListener {
            val exported = exportCookiesText(currentUrl)
            input.setText(exported)
            Toast.makeText(this, "Cookie saat ini ditampilkan (tanpa nilai HttpOnly tersembunyi)", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(this, "Semua cookie WebView dihapus", Toast.LENGTH_SHORT).show()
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
                    Toast.makeText(
                        this,
                        "Berhasil impor ${result.first} cookie (${result.second}). Memuat Xbox...",
                        Toast.LENGTH_LONG
                    ).show()
                    dialog.dismiss()
                    webView.tag = null
                    loadXboxWithSavedRegion()
                } else {
                    Toast.makeText(
                        this,
                        "Format cookie tidak terbaca. Gunakan JSON Cookie-Editor, Netscape .txt, atau name=value;",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun exportCookiesText(currentUrl: String): String {
        val cm = CookieManager.getInstance()
        val urls = listOf(currentUrl, "https://www.xbox.com", "https://login.live.com", "https://login.microsoftonline.com")
            .distinct()
        val sb = StringBuilder()
        for (u in urls) {
            val c = cm.getCookie(u)
            if (!c.isNullOrBlank()) {
                sb.append("# ").append(u).append("\n")
                sb.append(c).append("\n\n")
            }
        }
        return if (sb.isEmpty()) "(Kosong)" else sb.toString().trim()
    }

    private fun formatHttpDate(epochSeconds: Double): String {
        val sdf = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("GMT")
        return sdf.format(Date((epochSeconds * 1000.0).toLong()))
    }

    private fun setOneCookie(
        cm: CookieManager,
        name: String,
        value: String,
        domainRaw: String?,
        pathRaw: String?,
        secure: Boolean,
        httpOnly: Boolean,
        sameSiteRaw: String?,
        expiresEpoch: Double?,
        fallbackUrl: String
    ): Boolean {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return false
        val isHostPrefix = cleanName.startsWith("__Host-")
        val path = if (isHostPrefix) "/" else (pathRaw?.takeIf { it.isNotBlank() } ?: "/")

        val fallbackHost = try {
            Uri.parse(fallbackUrl).host ?: "www.xbox.com"
        } catch (_: Exception) {
            "www.xbox.com"
        }

        val domainClean = (domainRaw ?: "").trim()
        val hostNoDot = if (domainClean.isNotEmpty()) domainClean.trimStart('.') else fallbackHost
        val targetUrl = (if (secure || isHostPrefix) "https://" else "https://") + hostNoDot + path

        val parts = mutableListOf<String>()
        parts.add("$cleanName=$value")
        parts.add("Path=$path")

        // Sesuai RFC 6265bis: cookie __Host- TIDAK BOLEH memiliki atribut Domain
        if (!isHostPrefix && domainClean.isNotEmpty()) {
            parts.add("Domain=$domainClean")
        }

        if (expiresEpoch != null && expiresEpoch > 0) {
            parts.add("Expires=${formatHttpDate(expiresEpoch)}")
        }
        if (secure || isHostPrefix) parts.add("Secure")
        if (httpOnly) parts.add("HttpOnly")

        when ((sameSiteRaw ?: "").lowercase(Locale.ROOT)) {
            "no_restriction", "none" -> {
                parts.add("SameSite=None")
                if (!parts.contains("Secure")) parts.add("Secure")
            }
            "lax" -> parts.add("SameSite=Lax")
            "strict" -> parts.add("SameSite=Strict")
        }

        return try {
            cm.setCookie(targetUrl, parts.joinToString("; "))
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun importCookiesSmart(raw: String, fallbackUrl: String): Pair<Int, String> {
        val cm = CookieManager.getInstance()
        var count = 0

        // 1. JSON Array atau {"cookies":[...]} (format ekstensi Cookie-Editor / EditThisCookie)
        if (raw.startsWith("[") || raw.startsWith("{")) {
            try {
                val arr: JSONArray = if (raw.startsWith("[")) {
                    JSONArray(raw)
                } else {
                    val obj = JSONObject(raw)
                    when {
                        obj.has("cookies") -> obj.getJSONArray("cookies")
                        else -> JSONArray().put(obj)
                    }
                }
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name", "")
                    val value = o.optString("value", "")
                    val hostOnly = o.optBoolean("hostOnly", false)
                    val domain = if (hostOnly) "" else o.optString("domain", "")
                    val path = o.optString("path", "/")
                    val secure = o.optBoolean("secure", true)
                    val httpOnly = o.optBoolean("httpOnly", false)
                    val sameSite = o.optString("sameSite", "")
                    val isSession = o.optBoolean("session", false)
                    val exp = when {
                        isSession -> null
                        o.has("expirationDate") -> o.optDouble("expirationDate", 0.0).takeIf { it > 0 }
                        o.has("expires") -> o.optDouble("expires", 0.0).takeIf { it > 0 }
                        else -> null
                    }
                    // Jika hostOnly=true tetapi domain masih ada, pakai sebagai targetUrl host tanpa atribut Domain
                    val effectiveDomain = if (hostOnly && domain.isEmpty()) o.optString("domain", "").trimStart('.') else domain
                    val passDomain = if (hostOnly) null else effectiveDomain
                    val urlForHost = if (hostOnly && effectiveDomain.isNotEmpty()) "https://$effectiveDomain/" else fallbackUrl
                    if (setOneCookie(cm, name, value, passDomain, path, secure, httpOnly, sameSite, exp, urlForHost)) {
                        count++
                    }
                }
                cm.flush()
                if (count > 0) return Pair(count, "JSON")
            } catch (_: Exception) {
            }
        }

        // 2. Netscape cookies.txt (7 kolom dipisahkan TAB, mendukung prefix #HttpOnly_)
        if (raw.contains("\t")) {
            val lines = raw.split(Regex("\\r?\\n"))
            for (rawLine in lines) {
                var line = rawLine.trim()
                if (line.isEmpty()) continue
                var httpOnly = false
                if (line.startsWith("#HttpOnly_")) {
                    httpOnly = true
                    line = line.removePrefix("#HttpOnly_")
                } else if (line.startsWith("#")) {
                    continue
                }
                val cols = line.split("\t", limit = 7)
                if (cols.size < 7) continue
                val domain = cols[0].trim()
                val path = cols[2].trim().ifEmpty { "/" }
                val secure = cols[3].equals("TRUE", ignoreCase = true)
                val exp = cols[4].toDoubleOrNull()?.takeIf { it > 0 }
                val name = cols[5].trim()
                val value = cols[6]
                if (setOneCookie(cm, name, value, domain, path, secure, httpOnly, null, exp, fallbackUrl)) {
                    count++
                }
            }
            cm.flush()
            if (count > 0) return Pair(count, "Netscape")
        }

        // 3. Header string (name1=value1; name2=value2; ...)
        if (raw.contains("=")) {
            val pairs = raw.split(";")
            for (pair in pairs) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val name = pair.substring(0, eq).trim()
                val value = pair.substring(eq + 1).trim()
                if (name.isEmpty()) continue
                if (setOneCookie(cm, name, value, null, "/", true, false, null, null, fallbackUrl)) {
                    count++
                }
            }
            cm.flush()
            if (count > 0) return Pair(count, "Header")
        }

        return Pair(0, "Unknown")
    }

    private fun getSavedUaMode(): String {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        return prefs.getString(keyUaMode, "tizen") ?: "tizen"
    }

    private fun resolveUserAgent(mode: String): String {
        return if (mode.equals("edge", ignoreCase = true)) uaEdgeDesktop else uaTizen
    }

    private fun getSavedRegionIp(): String {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        return prefs.getString(keyRegionIp, "") ?: ""
    }

    private fun loadXboxWithSavedRegion() {
        val ip = getSavedRegionIp().trim()
        val headers = mutableMapOf<String, String>()
        if (ip.matches(Regex("^(?:\\d{1,3}\\.){3}\\d{1,3}$"))) {
            headers["X-Forwarded-For"] = ip
            headers["X-Real-IP"] = ip
        }
        if (headers.isNotEmpty()) {
            webView.loadUrl("https://www.xbox.com/play", headers)
        } else {
            webView.loadUrl("https://www.xbox.com/play")
        }
    }

    private fun readAssetText(path: String): String {
        return assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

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

        // Inject langsung tanpa eval() agar tidak diblokir CSP unsafe-eval xbox.com
        view.evaluateJavascript(polyfill, null)

        val scripts = listOf(
            "xcloud_suite/defaults.js",
            "xcloud_suite/gamepad-emulator.js",
            "xcloud_suite/inject.js",
            "xcloud_suite/bridge.js",
            "xcloud_suite/overlay.js"
        )
        for (path in scripts) {
            try {
                val js = readAssetText(path)
                view.evaluateJavascript(js, null)
            } catch (e: Exception) {
                Log.e("XCSWebView", "Failed to inject $path", e)
            }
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
        @JavascriptInterface
        fun getAppVersion(): String = "6.0.1"

        @JavascriptInterface
        fun getUaMode(): String = getSavedUaMode()

        @JavascriptInterface
        fun setUaMode(mode: String, reload: Boolean) {
            val clean = if (mode.equals("edge", ignoreCase = true)) "edge" else "tizen"
            val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            prefs.edit().putString(keyUaMode, clean).apply()
            runOnUiThread {
                webView.settings.userAgentString = resolveUserAgent(clean)
                Toast.makeText(
                    ctx,
                    if (clean == "tizen") "UA: Samsung Smart TV (1080p HQ)" else "UA: Desktop Edge",
                    Toast.LENGTH_SHORT
                ).show()
                if (reload) {
                    webView.tag = null
                    loadXboxWithSavedRegion()
                }
            }
        }


        @JavascriptInterface
        fun fetchGitHubCard(username: String) {
            val safeUser = username.replace(Regex("[^a-zA-Z0-9-]"), "").ifEmpty { "Shereneeeee" }
            thread(start = true) {
                try {
                    fun httpGetText(urlStr: String): String {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 8000
                            readTimeout = 8000
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("User-Agent", "xCloudSuite-Android/6.0.1")
                        }
                        try {
                            if (conn.responseCode in 200..299) {
                                return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            }
                            throw RuntimeException("HTTP ${conn.responseCode}")
                        } finally {
                            conn.disconnect()
                        }
                    }

                    fun httpGetDataUrl(urlStr: String): String? {
                        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 8000
                            readTimeout = 8000
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", "xCloudSuite-Android/6.0.1")
                        }
                        return try {
                            if (conn.responseCode in 200..299) {
                                val bytes = conn.inputStream.use { it.readBytes() }
                                val mime = conn.contentType?.substringBefore(";")?.ifBlank { "image/png" } ?: "image/png"
                                "data:$mime;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
                            } else null
                        } catch (_: Exception) {
                            null
                        } finally {
                            conn.disconnect()
                        }
                    }

                    val userJson = JSONObject(httpGetText("https://api.github.com/users/$safeUser"))
                    val reposJson = try {
                        JSONArray(httpGetText("https://api.github.com/users/$safeUser/repos?sort=updated&per_page=4"))
                    } catch (_: Exception) {
                        JSONArray()
                    }
                    val avUrl = userJson.optString("avatar_url", "")
                    if (avUrl.isNotBlank()) {
                        val dataUrl = httpGetDataUrl(avUrl)
                        if (!dataUrl.isNullOrBlank()) userJson.put("avatar_data_url", dataUrl)
                    }
                    val payload = JSONObject().put("user", userJson).put("repos", reposJson).toString()
                    runOnUiThread {
                        webView.evaluateJavascript("window.__xcsOnGhData && window.__xcsOnGhData($payload);", null)
                    }
                } catch (_: Exception) {
                    runOnUiThread {
                        webView.evaluateJavascript("window.__xcsOnGhData && window.__xcsOnGhData(null);", null)
                    }
                }
            }
        }

        @JavascriptInterface
        fun openCookieEditor() {
            runOnUiThread { showCookieEditorDialog() }
        }

        @JavascriptInterface
        fun getRegionIp(): String = getSavedRegionIp()

        @JavascriptInterface
        fun setRegionIp(ip: String) {
            val clean = ip.trim()
            val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            prefs.edit().putString(keyRegionIp, clean).apply()
        }

        @JavascriptInterface
        fun reloadWithRegion(ip: String) {
            setRegionIp(ip)
            runOnUiThread {
                Toast.makeText(
                    ctx,
                    if (ip.isNotBlank()) "Reload Region Bypass: $ip" else "Reload tanpa Region Bypass",
                    Toast.LENGTH_SHORT
                ).show()
                webView.tag = null
                loadXboxWithSavedRegion()
            }
        }

        @JavascriptInterface
        fun showToast(msg: String) {
            runOnUiThread {
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }
}
