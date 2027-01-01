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

data class DeviceCodeSession(
    val userCode: String,
    val deviceCode: String,
    val verificationUri: String,
    val intervalSec: Int,
    val expiresInSec: Int
)

data class XboxAuthState(
    val signedIn: Boolean = false,
    val gamertag: String = "",
    val xuid: String = "",
    val uhs: String = "",
    val gsToken: String = "",
    val oauthToken: String = "",
    val transferToken: String = "",
    val offeringId: String = "xgpuweb",
    val activeRegion: String = "",
    val regionBaseUri: String = "",
    val f2pGsToken: String = "",
    val f2pRegionBaseUri: String = "",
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
        const val TRANSFER_SCOPE = "service::http://Passport.NET/purpose::PURPOSE_XBOX_CLOUD_CONSOLE_TRANSFER_TOKEN"

        fun buildOAuthLoginUrl(): String {
            return "https://login.live.com/oauth20_authorize.srf" +
                "?client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
                "&response_type=token" +
                "&approval_prompt=auto" +
                "&scope=${URLEncoder.encode(SCOPE, "UTF-8")}" +
                "&redirect_uri=${URLEncoder.encode(REDIRECT_URI, "UTF-8")}"
        }

        fun buildTransferTokenUrl(): String {
            return "https://login.live.com/oauth20_authorize.srf" +
                "?client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
                "&response_type=token" +
                "&prompt=none" +
                "&scope=${URLEncoder.encode(TRANSFER_SCOPE, "UTF-8")}" +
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
        val f2pGs = p.getString("f2p_gs_token", "").orEmpty()
        val gt = p.getString("gamertag", "").orEmpty()
        val ok = gs.isNotBlank() || f2pGs.isNotBlank()
        return XboxAuthState(
            signedIn = ok,
            gamertag = gt,
            xuid = p.getString("xuid", "").orEmpty(),
            uhs = p.getString("uhs", "").orEmpty(),
            gsToken = gs,
            oauthToken = p.getString("oauth_token", "").orEmpty(),
            transferToken = p.getString("transfer_token", "").orEmpty(),
            offeringId = p.getString("offering_id", "xgpuweb").orEmpty(),
            activeRegion = p.getString("active_region", "").orEmpty(),
            regionBaseUri = p.getString("region_base_uri", "").orEmpty(),
            f2pGsToken = f2pGs,
            f2pRegionBaseUri = p.getString("f2p_region_base_uri", "").orEmpty(),
            regions = regionList,
            statusText = p.getString("status_text", if (ok) "Terhubung ($gt)" else "Belum login").orEmpty()
        )
    }

    fun saveTransferToken(token: String) {
        prefs().edit()
            .putString("transfer_token", token)
            .putLong("transfer_token_ts", System.currentTimeMillis())
            .commit()
        AppLogger.i(tag, "Transfer token saved (len=${token.length})")
    }

    fun isTokenRefreshNeeded(maxAgeMs: Long = 30L * 60L * 1000L): Boolean {
        val p = prefs()
        val tt = p.getString("transfer_token", "").orEmpty()
        val ts = p.getLong("transfer_token_ts", 0L)
        if (tt.isBlank() || ts <= 0L) return true
        return (System.currentTimeMillis() - ts) > maxAgeMs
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

    @Synchronized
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
                extraHeaders = mapOf(
                    "x-xbl-contract-version" to "1",
                    "Cache-Control" to "no-cache",
                    "Origin" to "https://www.xbox.com",
                    "Referer" to "https://www.xbox.com/"
                )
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
                    extraHeaders = mapOf(
                    "x-xbl-contract-version" to "1",
                    "Cache-Control" to "no-cache",
                    "Origin" to "https://www.xbox.com",
                    "Referer" to "https://www.xbox.com/"
                )
                )
                val xui = xstsLiveRes.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
                if (xui != null) {
                    gamertag = xui.optString("gtg", "")
                    xuid = xui.optString("xid", "")
                    uhs = xui.optString("uhs", "")
                }
            } catch (e: Exception) {
                AppLogger.w(tag, "DisplayClaims live fetch skipped: ${e.message}")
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
                extraHeaders = mapOf(
                    "x-xbl-contract-version" to "1",
                    "Cache-Control" to "no-cache",
                    "Origin" to "https://www.xbox.com",
                    "Referer" to "https://www.xbox.com/"
                )
            )
            val gssvXstsToken = xstsGssvRes.optString("Token")
            if (gssvXstsToken.isBlank()) {
                return saveError("Gagal mengambil XSTS Token GSSV")
            }

            // Step 4: Fetch BOTH xgpuweb (Game Pass Ultimate) & xgpuwebf2p (Free-to-Play like Fortnite)
            val offerings = listOf("xgpuweb", "xgpuwebf2p")
            val ipCandidates = buildList {
                if (forwardedIp.isNotBlank()) add(forwardedIp)
                add("103.5.140.1")     // Japan
                add("211.233.1.1")     // South Korea
                add("104.244.42.1")    // United States
                add("")                // Direct
            }.distinct()

            val displayName = gamertag.ifBlank { "Akun Xbox" }
            var lastErr = "Tidak ada offering GSSV tersedia"

            var primaryOffering = "xgpuweb"
            var primaryGsToken = ""
            var primaryBaseUri = ""
            var primaryRegion = ""
            var primaryRegions = emptyList<String>()
            var f2pGsToken = ""
            var f2pBaseUri = ""
            var usedBypassTag = ""

            for (offering in offerings) {
                for (ipTry in ipCandidates) {
                    try {
                        val gssvUrl = "https://$offering.gssv-play-prod.xboxlive.com/v2/login/user"
                        val headers = mutableMapOf(
                            "Content-Type" to "application/json",
                            "Cache-Control" to "no-store, must-revalidate, no-cache",
                            "x-gssv-client" to "XboxComBrowser",
                            "Origin" to "https://www.xbox.com",
                            "Referer" to "https://www.xbox.com/",
                            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"
                        )
                        if (ipTry.isNotBlank()) {
                            headers["X-Forwarded-For"] = ipTry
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
                            val regionUris = mutableMapOf<String, String>()
                            var defaultRegion = ""
                            var defaultBaseUri = ""
                            for (i in 0 until regionsArr.length()) {
                                val ro = regionsArr.optJSONObject(i) ?: continue
                                val rn = ro.optString("name")
                                val uri = ro.optString("baseUri").trimEnd('/')
                                if (rn.isNotBlank()) {
                                    regionNames.add(rn)
                                    if (uri.isNotBlank()) regionUris[rn] = uri
                                    if (ro.optBoolean("isDefault", false) && defaultRegion.isBlank()) {
                                        defaultRegion = rn
                                        defaultBaseUri = uri
                                    }
                                }
                            }
                            if (defaultRegion.isBlank() && regionNames.isNotEmpty()) {
                                defaultRegion = regionNames.first()
                            }
                            if (defaultBaseUri.isBlank()) {
                                defaultBaseUri = regionUris[defaultRegion].orEmpty().ifBlank { regionUris.values.firstOrNull().orEmpty() }
                            }
                            AppLogger.i(tag, "GSSV $offering OK defaultRegion=$defaultRegion baseUri=$defaultBaseUri totalRegions=${regionNames.size}")
                            if (offering == "xgpuwebf2p") {
                                f2pGsToken = gsToken
                                f2pBaseUri = defaultBaseUri
                            } else {
                                primaryOffering = offering
                                primaryGsToken = gsToken
                                primaryRegion = defaultRegion
                                primaryBaseUri = defaultBaseUri
                                primaryRegions = regionNames
                            }
                            if (ipTry.isNotBlank() && forwardedIp.isBlank() && usedBypassTag.isBlank()) {
                                usedBypassTag = " • Bypass JP/KR/US"
                            }
                            if (primaryRegion.isBlank()) {
                                primaryRegion = defaultRegion
                                primaryBaseUri = defaultBaseUri
                                primaryRegions = regionNames
                            }
                            break
                        }
                    } catch (e: Exception) {
                        val m = e.message ?: "error"
                        lastErr = "$offering: $m"
                        AppLogger.w(tag, "GSSV $offering (ip=$ipTry) failed: $m")
                    }
                }
            }

            if (primaryGsToken.isNotBlank() || f2pGsToken.isNotBlank()) {
                if (primaryGsToken.isBlank() && f2pGsToken.isNotBlank()) {
                    primaryOffering = "xgpuwebf2p"
                }
                val labelOfferings = buildList {
                    if (primaryGsToken.isNotBlank()) add(primaryOffering)
                    if (f2pGsToken.isNotBlank()) add("xgpuwebf2p")
                }.distinct().joinToString("+")
                val regionsJson = JSONArray()
                for (r in primaryRegions) regionsJson.put(r)
                val status = "Terhubung • $displayName ($labelOfferings)$usedBypassTag"

                prefs().edit()
                    .putString("oauth_token", accessToken)
                    .putString("gs_token", primaryGsToken)
                    .putString("f2p_gs_token", f2pGsToken)
                    .putString("gamertag", displayName)
                    .putString("xuid", xuid)
                    .putString("uhs", uhs)
                    .putString("offering_id", primaryOffering)
                    .putString("active_region", primaryRegion)
                    .putString("region_base_uri", primaryBaseUri)
                    .putString("f2p_region_base_uri", f2pBaseUri)
                    .putString("regions_json", regionsJson.toString())
                    .putString("status_text", status)
                    .putLong("updated_at", System.currentTimeMillis())
                    .commit()

                return XboxAuthState(
                    signedIn = true,
                    gamertag = displayName,
                    xuid = xuid,
                    uhs = uhs,
                    gsToken = primaryGsToken,
                    oauthToken = accessToken,
                    transferToken = prefs().getString("transfer_token", "").orEmpty(),
                    offeringId = primaryOffering,
                    activeRegion = primaryRegion,
                    regionBaseUri = primaryBaseUri,
                    f2pGsToken = f2pGsToken,
                    f2pRegionBaseUri = f2pBaseUri,
                    regions = primaryRegions,
                    statusText = status
                )
            }

            // Simpan identitas XBL walaupun GSSV menawarkan 403 (mis. akun non-GPU di region terbatas)
            val fallbackStatus = "Login Xbox berhasil ($displayName), tapi GSSV ditolak ($lastErr). Pastikan akun punya akses xCloud/F2P & region didukung."
            prefs().edit()
                .putString("oauth_token", accessToken)
                .putString("gamertag", displayName)
                .putString("xuid", xuid)
                .putString("uhs", uhs)
                .putString("status_text", fallbackStatus)
                .putLong("updated_at", System.currentTimeMillis())
                .commit()

            XboxAuthState(
                signedIn = false,
                gamertag = displayName,
                xuid = xuid,
                uhs = uhs,
                statusText = fallbackStatus
            )
        } catch (e: Exception) {
            saveError("Auth error: ${e.message ?: "gagal koneksi"}")
        }
    }

    /**
     * Memulai Microsoft OAuth 2.0 Device Code Flow (Login via Link Code seperti XStreaming).
     */
    fun requestDeviceCode(): DeviceCodeSession {
        val url = "https://login.live.com/oauth20_connect.srf"
        val body = "client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
            "&scope=${URLEncoder.encode(SCOPE, "UTF-8")}" +
            "&response_type=device_code"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 10000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val txt = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        if (code !in 200..299) {
            throw IllegalStateException("Device code HTTP $code: ${txt.take(140)}")
        }
        val o = JSONObject(txt)
        return DeviceCodeSession(
            userCode = o.optString("user_code"),
            deviceCode = o.optString("device_code"),
            verificationUri = o.optString("verification_uri", "https://www.microsoft.com/link"),
            intervalSec = o.optInt("interval", 5).coerceAtLeast(3),
            expiresInSec = o.optInt("expires_in", 600)
        )
    }

    /**
     * Poll 1x status otorisasi Device Code. Mengembalikan access_token jika user sudah approve,
     * atau null jika masih "authorization_pending".
     */
    fun pollDeviceCodeOnce(deviceCode: String): String? {
        val url = "https://login.live.com/oauth20_token.srf"
        val body = "grant_type=urn:ietf:params:oauth:grant-type:device_code" +
            "&client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
            "&device_code=${URLEncoder.encode(deviceCode, "UTF-8")}"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 10000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val txt = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        val o = try { JSONObject(txt) } catch (_: Exception) { JSONObject() }
        val access = o.optString("access_token")
        if (access.isNotBlank()) {
            val refresh = o.optString("refresh_token")
            if (refresh.isNotBlank()) {
                prefs().edit().putString("refresh_token", refresh).commit()
            }
            AppLogger.i(tag, "Device Code approved! access_token=${access.length} chars refresh=${refresh.length}")
            return access
        }
        val err = o.optString("error")
        if (err == "authorization_pending" || err == "slow_down") {
            return null
        }
        throw IllegalStateException("Link code gagal: ${err.ifBlank { txt.take(120) }}")
    }

    /**
     * Refresh otomatis via refresh_token (tanpa WebView) bila tersedia dari login Link Code!
     */
    fun hasRefreshToken(): Boolean = prefs().getString("refresh_token", "").orEmpty().isNotBlank()

    fun clearExpiredTransferToken() {
        prefs().edit().remove("transfer_token").putLong("transfer_token_ts", 0L).commit()
    }

    fun tryRefreshWithRefreshToken(forwardedIp: String = ""): Boolean {
        val rt = prefs().getString("refresh_token", "").orEmpty()
        if (rt.isBlank()) return false
        return try {
            val url = "https://login.live.com/oauth20_token.srf"
            val body = "grant_type=refresh_token" +
                "&client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
                "&refresh_token=${URLEncoder.encode(rt, "UTF-8")}" +
                "&scope=${URLEncoder.encode(SCOPE, "UTF-8")}"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 10000
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val txt = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()
            val o = JSONObject(txt)
            val at = o.optString("access_token")
            val newRt = o.optString("refresh_token")
            if (at.isNotBlank()) {
                val activeRt = if (newRt.isNotBlank()) newRt else rt
                if (newRt.isNotBlank()) prefs().edit().putString("refresh_token", newRt).commit()
                // Coba perbarui TRANSFER_TOKEN via refresh_token yang sama; jika gagal hapus token lama agar tidak MsaVeto
                try {
                    val xBody = "grant_type=refresh_token" +
                        "&client_id=${URLEncoder.encode(CLIENT_ID, "UTF-8")}" +
                        "&refresh_token=${URLEncoder.encode(activeRt, "UTF-8")}" +
                        "&scope=${URLEncoder.encode(TRANSFER_SCOPE, "UTF-8")}"
                    val xConn = (URL(url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10000
                        readTimeout = 10000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    }
                    xConn.outputStream.use { it.write(xBody.toByteArray(Charsets.UTF_8)) }
                    val xTxt = (if (xConn.responseCode in 200..299) xConn.inputStream else xConn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    xConn.disconnect()
                    val xo = JSONObject(xTxt)
                    val xTok = xo.optString("access_token")
                    if (xTok.isNotBlank()) {
                        saveTransferToken(xTok)
                        AppLogger.i(tag, "TRANSFER_TOKEN refreshed via refresh_token (${xTok.length} chars)")
                    } else {
                        prefs().edit().remove("transfer_token").putLong("transfer_token_ts", 0L).commit()
                    }
                } catch (_: Exception) {
                    prefs().edit().remove("transfer_token").putLong("transfer_token_ts", 0L).commit()
                }
                val st = exchangeOAuthTokenForGssv(at, forwardedIp)
                AppLogger.i(tag, "Pure HTTP refresh_token OK: signedIn=${st.signedIn}")
                st.signedIn
            } else false
        } catch (e: Exception) {
            AppLogger.w(tag, "refresh_token warn: ${e.message}")
            false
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

    private fun describeXboxError(raw: String): String = when {
        raw.contains("2148916233") -> "Akun ini belum memiliki profil Xbox ($raw)"
        raw.contains("2148916235") -> "Layanan Xbox tidak tersedia di region akun ini ($raw)"
        raw.contains("2148916236") || raw.contains("2148916237") -> "Akun membutuhkan verifikasi usia dewasa ($raw)"
        raw.contains("2148916238") -> "Akun anak membutuhkan izin keluarga ($raw)"
        else -> raw
    }
}
