package com.xcloudsuite.blood

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView

    private val chromePolyfillJs = """
        (function(){
          if (window.__XCS_WEBVIEW_POLYFILL__) return;
          window.__XCS_WEBVIEW_POLYFILL__ = true;
          const PREFIX = '__xcs_store_';
          const storageListeners = [];
          const msgListeners = [];
          function readKey(k) {
            try {
              const raw = localStorage.getItem(PREFIX + k);
              return raw ? JSON.parse(raw) : undefined;
            } catch (_) { return undefined; }
          }
          function writeObj(obj) {
            const changes = {};
            Object.keys(obj || {}).forEach(function(k) {
              const oldVal = readKey(k);
              const newVal = obj[k];
              try { localStorage.setItem(PREFIX + k, JSON.stringify(newVal)); } catch (_) {}
              changes[k] = { oldValue: oldVal, newValue: newVal };
            });
            storageListeners.forEach(function(fn) {
              try { fn(changes, 'local'); } catch (_) {}
            });
          }
          window.chrome = window.chrome || {};
          window.chrome.runtime = window.chrome.runtime || {
            lastError: null,
            id: 'xcloud-suite-apk',
            getURL: function(p) { return p || ''; },
            onMessage: { addListener: function(fn) { msgListeners.push(fn); } },
            sendMessage: function(msg, cb) {
              let resp = undefined;
              msgListeners.forEach(function(fn) {
                try { fn(msg, {}, function(r){ resp = r; }); } catch (_) {}
              });
              if (typeof cb === 'function') cb(resp);
              return Promise.resolve(resp);
            }
          };
          window.chrome.storage = window.chrome.storage || {
            local: {
              get: function(keys, cb) {
                const out = {};
                if (typeof keys === 'string') {
                  const v = readKey(keys);
                  if (v !== undefined) out[keys] = v;
                } else if (Array.isArray(keys)) {
                  keys.forEach(function(k) {
                    const v = readKey(k);
                    if (v !== undefined) out[k] = v;
                  });
                } else if (keys && typeof keys === 'object') {
                  Object.keys(keys).forEach(function(k) {
                    const v = readKey(k);
                    out[k] = v !== undefined ? v : keys[k];
                  });
                }
                if (typeof cb === 'function') cb(out);
                return Promise.resolve(out);
              },
              set: function(obj, cb) {
                writeObj(obj);
                if (typeof cb === 'function') cb();
                return Promise.resolve();
              },
              remove: function(keys, cb) {
                const arr = Array.isArray(keys) ? keys : [keys];
                arr.forEach(function(k) { try { localStorage.removeItem(PREFIX + k); } catch (_) {} });
                if (typeof cb === 'function') cb();
                return Promise.resolve();
              }
            },
            onChanged: {
              addListener: function(fn) { storageListeners.push(fn); }
            }
          };
        })();
    """.trimIndent()

    private fun readAsset(name: String): String {
        return try {
            assets.open("xcloud_suite/$name").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            ""
        }
    }

    private fun injectExtensionSuite(view: WebView) {
        view.evaluateJavascript(chromePolyfillJs, null)
        val scripts = listOf(
            "defaults.js",
            "gamepad-emulator.js",
            "inject.js",
            "bridge.js",
            "overlay.js"
        )
        for (file in scripts) {
            val code = readAsset(file)
            if (code.isNotEmpty()) {
                view.evaluateJavascript(code, null)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        webView = WebView(this)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view != null && url != null && url.contains("xbox.com")) {
                    injectExtensionSuite(view)
                }
            }
        }

        setContentView(webView)
        webView.loadUrl("https://www.xbox.com/play")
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
}
