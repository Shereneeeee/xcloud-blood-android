package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private val prefsName = "xcloud_suite_prefs"
    private val keyRegionIp = "region_ip"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        webView = WebView(this)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }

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
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view != null && url != null && url.contains("xbox.com")) {
                    injectExtensionSuite(view)
                }
            }
        }

        setContentView(webView)
        loadXboxWithSavedRegion()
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
                    Object.keys(items || {}).forEach(function(k) {
                      try { localStorage.setItem(prefix + k, JSON.stringify(items[k])); } catch (_) {}
                    });
                    if (typeof cb === 'function') { cb(); return; }
                    return Promise.resolve();
                  },
                  remove: function(keys, cb) {
                    const arr = Array.isArray(keys) ? keys : [keys];
                    arr.forEach(function(k) { try { localStorage.removeItem(prefix + k); } catch (_) {} });
                    if (typeof cb === 'function') { cb(); return; }
                    return Promise.resolve();
                  }
                },
                onChanged: { addListener: function() {}, removeListener: function() {} }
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
        fun getAppVersion(): String = "5.3.2"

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
