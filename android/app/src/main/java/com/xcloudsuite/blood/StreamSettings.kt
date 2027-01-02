package com.xcloudsuite.blood

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/**
 * Konfigurasi streaming native yang tersinkronisasi antara NativeShellStage,
 * XboxStreamClient, dan NativeTouchControllerView (paritas penuh fitur WebView v7.5.4).
 */
data class StreamSettings(
    val spoofMode: String = "tizen",
    val targetResolution: String = "1080p",
    val codec: String = "auto",
    val codecProfile: String = "high",
    val maxBitrateMbps: Int = 20,
    val regionIp: String = "",
    val serverHostOverride: String = "",
    val appTheme: String = "aurora",
    val aspectMode: String = "fit",
    val showStatsHud: Boolean = false,
    val touchEnabled: Boolean = true,
    val touchOpacity: Int = 74,
    val touchScale: Int = 100,
    val hapticEnabled: Boolean = true,
    val audioMuted: Boolean = false,
    val colorPreset: String = "normal",
    val upscaleMode: String = "balanced",
    val sharpnessPercent: Int = 40,
    val recordFps: Int = 60,
    val recordBitrateMbps: Int = 12,
    val dynamicAnalog: Boolean = false,
    val touchLayoutJson: String = ""
) {
    fun dims(): Pair<Int, Int> = when (targetResolution.lowercase()) {
        "1440p" -> 2560 to 1440
        "720p" -> 1280 to 720
        else -> 1920 to 1080
    }

    fun isTizenSpoof(): Boolean =
        spoofMode == "tizen" || spoofMode == "tizen7" || spoofMode == "samsung_hub_2022"

    fun spoofDisplayLabel(): String = when (spoofMode) {
        "tizen" -> "Tizen 8.0 HQ"
        "tizen7" -> "Tizen 7.0 HQ"
        "samsung_hub_2022" -> "Samsung Hub 2022"
        "xbox_one" -> "Xbox One"
        "edge" -> "Edge Desktop"
        "android" -> "Android Mobile"
        else -> "Tizen 8.0 HQ"
    }

    fun spoofBadge(): String {
        val c = if (codec == "auto") "AUTO" else codec.uppercase()
        return "${spoofDisplayLabel()} • ${targetResolution.uppercase()} • $c • ${maxBitrateMbps} Mbps"
    }

    fun osNameForSession(): String = when (spoofMode) {
        "tizen", "tizen7", "samsung_hub_2022" -> "tizen"
        "xbox_one" -> "xbox"
        "edge" -> "windows"
        else -> "android"
    }

    fun userAgent(clientBuild: String = "108.0.5359.1"): String = when (spoofMode) {
        "tizen" ->
            "Mozilla/5.0 (SMART-TV; LINUX; Tizen 8.0) AppleWebKit/537.36 (KHTML, like Gecko) 108.0.5359.1/8.0 TV Safari/537.36"
        "tizen7" ->
            "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) 94.0.4606.31/7.0 TV Safari/537.36"
        "samsung_hub_2022" ->
            "Mozilla/5.0 (SMART-TV; LINUX; Tizen 8.0) AppleWebKit/537.36 (KHTML, like Gecko) 120.0.6099.5/8.0 TV Safari/537.36"
        "xbox_one" ->
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; Xbox; Xbox One) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edge/44.18363.8131"
        "edge" ->
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$clientBuild Safari/537.36 Edg/$clientBuild"
        else ->
            "Mozilla/5.0 (Linux; Android ${android.os.Build.VERSION.RELEASE ?: "14"}) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }

    /**
     * Header X-MS-Device-Info sesuai spesifikasi TIZEN_HQ_V56 dari inject.js WebView
     * agar server GSSV membuka profil bitrate 1080p/1440p HQ (>15 Mbps).
     */
    fun deviceInfoJson(): String {
        val (w, h) = dims()
        val hw = JSONObject().apply {
            when (spoofMode) {
                "tizen" -> {
                    put("make", "Samsung")
                    put("model", "SMART-TV-2022")
                    put("firmwareVersion", "2020")
                    put("sdktype", "web")
                }
                "tizen7" -> {
                    put("make", "Samsung")
                    put("model", "SMART-TV-2022")
                    put("firmwareVersion", "2020")
                    put("sdktype", "web")
                }
                "samsung_hub_2022" -> {
                    put("make", "Samsung")
                    put("model", "SMART-TV-2022")
                    put("firmwareVersion", "2020")
                    put("sdktype", "web")
                }
                "xbox_one" -> {
                    put("make", "Microsoft")
                    put("model", "Xbox One")
                    put("sdktype", "web")
                }
                "edge" -> {
                    put("make", "Microsoft")
                    put("model", "Desktop")
                    put("sdktype", "web")
                }
                else -> {
                    put("make", android.os.Build.MANUFACTURER ?: "Android")
                    put("model", android.os.Build.MODEL ?: "Mobile")
                    put("sdktype", "web")
                }
            }
        }
        val os = JSONObject().apply {
            when (spoofMode) {
                "tizen" -> {
                    put("name", "tizen")
                    put("platform", "tizen")
                    put("ver", "8.0")
                    put("firmware", "T-PTMDEUC-2020.0")
                }
                "tizen7" -> {
                    put("name", "tizen")
                    put("platform", "tizen")
                    put("ver", "7.0")
                }
                "samsung_hub_2022" -> {
                    put("name", "tizen")
                    put("platform", "tizen")
                    put("ver", "8.0")
                    put("firmware", "T-PTMDEUC-2020.0")
                }
                "xbox_one" -> {
                    put("name", "xbox")
                    put("platform", "xbox")
                    put("ver", "10.0")
                }
                "edge" -> {
                    put("name", "windows")
                    put("platform", "desktop")
                    put("ver", "10.0")
                }
                else -> {
                    put("name", "android")
                    put("platform", "mobile")
                    put("ver", android.os.Build.VERSION.RELEASE ?: "14")
                }
            }
        }
        return JSONObject().apply {
            put("appInfo", JSONObject().apply {
                put("env", JSONObject().apply {
                    put("clientAppId", "www.xbox.com")
                    put("clientAppType", "browser")
                    put("clientAppVersion", "26.0.0")
                    put("clientSdkVersion", "8.5.3")
                    put("httpEnvironment", "prod")
                    put("sdkInstallId", UUID.randomUUID().toString())
                })
            })
            put("dev", JSONObject().apply {
                put("hw", hw)
                put("os", os)
                put("displayInfo", JSONObject().apply {
                    put("dimensions", JSONObject().apply {
                        put("widthInPixels", w)
                        put("heightInPixels", h)
                    })
                    put("pixelDensity", JSONObject().apply {
                        put("dpiX", 2)
                        put("dpiY", 2)
                    })
                })
            })
        }.toString()
    }

    companion object {
        private const val KEY_SPOOF = "ua_mode"
        private const val KEY_RES = "stream_target_res"
        private const val KEY_CODEC = "stream_codec"
        private const val KEY_CODEC_PROF = "stream_codec_profile"
        private const val KEY_BITRATE = "stream_max_bitrate_mbps"
        private const val KEY_REGION_IP = "region_ip"
        private const val KEY_ASPECT = "stream_aspect_mode"
        private const val KEY_STATS = "stream_show_stats"
        private const val KEY_TOUCH = "stream_touch_enabled"
        private const val KEY_TOUCH_OPACITY = "stream_touch_opacity"
        private const val KEY_TOUCH_SCALE = "stream_touch_scale"
        private const val KEY_HAPTIC = "stream_haptic_enabled"
        private const val KEY_MUTE = "stream_audio_muted"
        private const val KEY_COLOR = "stream_color_preset"
        private const val KEY_DYN_ANALOG = "stream_dynamic_analog"
        private const val KEY_TOUCH_LAYOUT = "stream_touch_layout_json"
        private const val KEY_SERVER_HOST = "stream_server_host_override"
        private const val KEY_APP_THEME = "app_theme_mode"
        private const val KEY_UPSCALE = "stream_upscale_mode"
        private const val KEY_SHARP = "stream_sharpness_pct"
        private const val KEY_REC_FPS = "stream_record_fps"
        private const val KEY_REC_BR = "stream_record_bitrate_mbps"

        fun load(context: Context, prefsName: String): StreamSettings {
            val sp = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            return StreamSettings(
                spoofMode = sp.getString(KEY_SPOOF, "tizen") ?: "tizen",
                targetResolution = sp.getString(KEY_RES, "1080p") ?: "1080p",
                codec = sp.getString(KEY_CODEC, "auto") ?: "auto",
                codecProfile = sp.getString(KEY_CODEC_PROF, "high") ?: "high",
                maxBitrateMbps = sp.getInt(KEY_BITRATE, 20).coerceIn(8, 25),
                regionIp = sp.getString(KEY_REGION_IP, "") ?: "",
                serverHostOverride = sp.getString(KEY_SERVER_HOST, "") ?: "",
                appTheme = sp.getString(KEY_APP_THEME, "aurora") ?: "aurora",
                aspectMode = sp.getString(KEY_ASPECT, "fit") ?: "fit",
                showStatsHud = sp.getBoolean(KEY_STATS, false),
                touchEnabled = sp.getBoolean(KEY_TOUCH, true),
                touchOpacity = sp.getInt(KEY_TOUCH_OPACITY, 74).coerceIn(25, 100),
                touchScale = sp.getInt(KEY_TOUCH_SCALE, 100).coerceIn(80, 130),
                hapticEnabled = sp.getBoolean(KEY_HAPTIC, true),
                audioMuted = sp.getBoolean(KEY_MUTE, false),
                colorPreset = sp.getString(KEY_COLOR, "normal") ?: "normal",
                upscaleMode = sp.getString(KEY_UPSCALE, "balanced") ?: "balanced",
                sharpnessPercent = sp.getInt(KEY_SHARP, 40).coerceIn(0, 100),
                recordFps = sp.getInt(KEY_REC_FPS, 60).coerceIn(30, 60),
                recordBitrateMbps = sp.getInt(KEY_REC_BR, 12).coerceIn(4, 25),
                dynamicAnalog = sp.getBoolean(KEY_DYN_ANALOG, false),
                touchLayoutJson = sp.getString(KEY_TOUCH_LAYOUT, "") ?: ""
            )
        }

        fun save(context: Context, prefsName: String, s: StreamSettings) {
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().apply {
                putString(KEY_SPOOF, s.spoofMode)
                putString(KEY_RES, s.targetResolution)
                putString(KEY_CODEC, s.codec)
                putString(KEY_CODEC_PROF, s.codecProfile)
                putInt(KEY_BITRATE, s.maxBitrateMbps.coerceIn(8, 25))
                putString(KEY_REGION_IP, s.regionIp)
                putString(KEY_SERVER_HOST, s.serverHostOverride)
                putString(KEY_APP_THEME, s.appTheme)
                putString(KEY_ASPECT, s.aspectMode)
                putBoolean(KEY_STATS, s.showStatsHud)
                putBoolean(KEY_TOUCH, s.touchEnabled)
                putInt(KEY_TOUCH_OPACITY, s.touchOpacity.coerceIn(25, 100))
                putInt(KEY_TOUCH_SCALE, s.touchScale.coerceIn(80, 130))
                putBoolean(KEY_HAPTIC, s.hapticEnabled)
                putBoolean(KEY_MUTE, s.audioMuted)
                putString(KEY_COLOR, s.colorPreset)
                putString(KEY_UPSCALE, s.upscaleMode)
                putInt(KEY_SHARP, s.sharpnessPercent.coerceIn(0, 100))
                putInt(KEY_REC_FPS, s.recordFps.coerceIn(30, 60))
                putInt(KEY_REC_BR, s.recordBitrateMbps.coerceIn(4, 25))
                putBoolean(KEY_DYN_ANALOG, s.dynamicAnalog)
                putString(KEY_TOUCH_LAYOUT, s.touchLayoutJson)
            }.apply()
        }
    }
}
