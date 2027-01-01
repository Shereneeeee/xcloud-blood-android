package com.xcloudsuite.blood

import android.content.Context
import android.net.Uri
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class XboxAuthState(
    val signedIn: Boolean = false,
    val gamertag: String = "",
    val xuid: String = "",
    val uhs: String = "",
    val gsToken: String = "",
    val offeringId: String = "xgpuweb",
    val activeRegion: String = "",
    val regions: List<String> = emptyList(),
    val statusText: String = "Belum login"
)

class XboxAuthManager(private val context: Context, private val profileId: String) {
    private val tag = "XboxAuthManager"
    private val prefsName = "xcloud_auth_$profileId"

    companion object {
        const val CLIENT_ID = "000000004c12ae6f"
        const val REDIRECT_URI = "https://login.live.com/oauth20_desktop.srf"
        const val SCOPE = "service::user.auth.xboxlive.com::MBI_SSL"

        fun buildOAuthLoginUrl(): String {
            return "https://login.live.com/oauth20_authorize.srf" +
                "?client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
                "&response_type=token" +
                "&approval_prompt=auto" +
                "&scope=${URLEncoder.encode(SCOPE, "UTF-8")}" +
                "&redirect_uri=${URLEncoder.encode(REDIRECT_URI, "UTF-8")}"
        }
    }

    private fun prefs() = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    fun loadState(): XboxAuthState {
        val p = prefs()
        val rawRegions = p.getString("regions_json", "[]") ?: "[]"
        val regionList = mutableListOf<String>()
        try {
            val arr = JSONArray(rawRegions)
            for (i in 0 until arr.length()) {
                val r = arr.optString(i)
                if (r.isNotBlank()) regionList.add(r)
            }
        } catch (_: Exception) {}

        val gs = p.getString("gs_token", "").orEmpty()
        val gt = p.getString("gamertag", "").orEmpty()
        val ok = gs.isNotBlank()
        return XboxAuthState(
            signedIn = ok,
            gamertag = gt,
            xuid = p.getString("xuid", "").orEmpty(),
            uhs = p.getString("uhs", "").orEmpty(),
            gsToken = gs,
            offeringId = p.getString("offering_id", "xgpuweb").orEmpty(),
            activeRegion = p.getString("active_region", "").orEmpty(),
            regions = regionList,
            statusText = p.getString("status_text", if (ok) "Terhubung ($gt)" else "Belum login").orEmpty()
        )
    }

    fun clearAuth() {
        prefs().edit().clear().commit()
    }

    fun extractAccessTokenFromUrl(url: String): String? {
        if (!url.contains("access_token=")) return null
        val fragment = url.substringAfter("#", url.substringAfter("?", ""))
        val pairs = fragment.split("&")
        for (pair in pairs) {
            val idx = pair.indexOf('=')
            if (idx > 0) {
                val k = pair.substring(0, idx)
                val v = pair.substring(idx + 1)
                if (k == "access_token") {
                    return try {
                        Uri.decode(v)
                    } catch (_: Exception) {
                        v
                    }
                }
            }
        }
        return null
    }

    fun exchangeOAuthTokenForGssv(accessToken: String, forwardedIp: String = ""): XboxAuthState {
        return try {
            // Step 1: OAuth RPS -> XBL User Token
            val xblBody = JSONObject().apply {
                put("Properties", JSONObject().apply {
                    put("AuthMethod", "RPS")
                    put("SiteName", "user.auth.xboxlive.com")
                    put("RpsTicket", "d=$accessToken")
                })
                put("RelyingParty", "http://auth.xboxlive.com")
                put("TokenType", "JWT")
            }
            val xblRes = postJson(
                "https://user.auth.xboxlive.com/user/authenticate",
                xblBody,
                extraHeaders = mapOf("x-xbl-contract-version" to "1")
            )
            val xblToken = xblRes.optString("Token")
            if (xblToken.isBlank()) {
                return saveError("Gagal mengambil XBL Token")
            }

            // Step 2: XBL -> XSTS for Xbox Live profile (Gamertag / XUID)
            var gamertag = ""
            var xuid = ""
            var uhs = ""
            try {
                val xstsLiveBody = JSONObject().apply {
                    put("Properties", JSONObject().apply {
                        put("SandboxId", "RETAIL")
                        put("UserTokens", JSONArray().put(xblToken))
                    })
                    put("RelyingParty", "http://xboxlive.com")
                    put("TokenType", "JWT")
                }
                val xstsLiveRes = postJson(
                    "https://xsts.auth.xboxlive.com/xsts/authorize",
                    xstsLiveBody,
                    extraHeaders = mapOf("x-xbl-contract-version" to "1")
                )
                val xui = xstsLiveRes.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
                if (xui != null) {
                    gamertag = xui.optString("gtg", "")
                    xuid = xui.optString("xid", "")
                    uhs = xui.optString("uhs", "")
                }
            } catch (e: Exception) {
                Log.w(tag, "DisplayClaims live fetch skipped: ${e.message}")
            }

            // Step 3: XBL -> XSTS for GSSV (http://gssv.xboxlive.com/)
            val xstsGssvBody = JSONObject().apply {
                put("Properties", JSONObject().apply {
                    put("SandboxId", "RETAIL")
                    put("UserTokens", JSONArray().put(xblToken))
                })
                put("RelyingParty", "http://gssv.xboxlive.com/")
                put("TokenType", "JWT")
            }
            val xstsGssvRes = postJson(
                "https://xsts.auth.xboxlive.com/xsts/authorize",
                xstsGssvBody,
                extraHeaders = mapOf("x-xbl-contract-version" to "1")
            )
            val gssvXstsToken = xstsGssvRes.optString("Token")
            if (gssvXstsToken.isBlank()) {
                return saveError("Gagal mengambil XSTS Token GSSV")
            }

            // Step 4: Try Game Pass Ultimate offering first, then F2P offering (Fortnite etc.)
            val offerings = listOf("xgpuweb", "xgpuwebf2p")
            var lastErr = "Tidak ada offering GSSV tersedia"
            for (offering in offerings) {
                try {
                    val gssvUrl = "https://$offering.gssv-play-prod.xboxlive.com/v2/login/user"
                    val headers = mutableMapOf("Content-Type" to "application/json")
                    if (forwardedIp.isNotBlank()) {
                        headers["X-Forwarded-For"] = forwardedIp
                    }
                    val gssvBody = JSONObject().apply {
                        put("offeringId", offering)
                        put("token", gssvXstsToken)
                    }
                    val gssvRes = postJson(gssvUrl, gssvBody, headers)
                    val gsToken = gssvRes.optString("gsToken")
                    if (gsToken.isNotBlank()) {
                        val settings = gssvRes.optJSONObject("offeringSettings")
                        val regionsArr = settings?.optJSONArray("regions") ?: JSONArray()
                        val regionNames = mutableListOf<String>()
                        var defaultRegion = ""
                        for (i in 0 until regionsArr.length()) {
                            val ro = regionsArr.optJSONObject(i) ?: continue
                            val rn = ro.optString("name")
                            if (rn.isNotBlank()) {
                                regionNames.add(rn)
                                if (ro.optBoolean("isDefault", false) && defaultRegion.isBlank()) {
                                    defaultRegion = rn
                                }
                            }
                        }
                        if (defaultRegion.isBlank() && regionNames.isNotEmpty()) {
                            defaultRegion = regionNames.first()
                        }

                        val regionsJson = JSONArray()
                        for (r in regionNames) regionsJson.put(r)
                        val displayName = gamertag.ifBlank { "Akun Xbox" }
                        val status = "Terhubung • $displayName ($offering)"

                        prefs().edit()
                            .putString("oauth_token", accessToken)
                            .putString("gs_token", gsToken)
                            .putString("gamertag", displayName)
                            .putString("xuid", xuid)
                            .putString("uhs", uhs)
                            .putString("offering_id", offering)
                            .putString("active_region", defaultRegion)
                            .putString("regions_json", regionsJson.toString())
                            .putString("status_text", status)
                            .putLong("updated_at", System.currentTimeMillis())
                            .commit()

                        return XboxAuthState(
                            signedIn = true,
                            gamertag = displayName,
                            xuid = xuid,
                            uhs = uhs,
                            gsToken = gsToken,
                            offeringId = offering,
                            activeRegion = defaultRegion,
                            regions = regionNames,
                            statusText = status
                        )
                    }
                } catch (e: Exception) {
                    lastErr = "${offering}: ${e.message ?: "error"}"
                    Log.w(tag, "GSSV offering $offering failed: ${e.message}")
                }
            }
            saveError("Login XBL berhasil, tapi GSSV gagal ($lastErr)")
        } catch (e: Exception) {
            saveError("Auth error: ${e.message ?: "gagal koneksi"}")
        }
    }

    private fun saveError(msg: String): XboxAuthState {
        prefs().edit().putString("status_text", msg).commit()
        return loadState().copy(statusText = msg)
    }

    private fun postJson(
        urlStr: String,
        body: JSONObject,
        extraHeaders: Map<String, String> = emptyMap()
    ): JSONObject {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 12000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag())
            for ((k, v) in extraHeaders) {
                setRequestProperty(k, v)
            }
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(body.toString())
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else ""
        conn.disconnect()
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code ${text.take(120)}")
        }
        return if (text.isNotBlank()) JSONObject(text) else JSONObject()
    }
}
