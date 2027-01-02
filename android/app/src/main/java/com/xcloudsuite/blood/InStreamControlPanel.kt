package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/**
 * Panel kontrol In-Stream besar bertab (seperti Control Center build WebView sebelumnya).
 * Dibuka dan ditutup melalui tombol Back bawaan HP selama stream berlangsung.
 */
class InStreamControlPanel(
    context: Context,
    private val gameTitle: String,
    private val onClose: () -> Unit,
    private val onUpdateSettings: (StreamSettings) -> Unit,
    private val onToggleTouch: (Boolean) -> Unit,
    private val onTouchConfigChanged: (opacity: Int, scale: Int, haptic: Boolean, dynamicAnalog: Boolean) -> Unit,
    private val onEnterEditLayout: () -> Unit,
    private val onResetLayout: () -> Unit,
    private val onAspectChanged: (String) -> Unit,
    private val onColorPresetChanged: (String) -> Unit,
    private val onStatsHudToggled: (Boolean) -> Unit,
    private val onMuteToggled: (Boolean) -> Unit,
    private val onQuickButton: (Int) -> Unit,
    private val onSyncKeyframe: () -> Unit,
    private val onScreenshot: () -> Unit,
    private val onOpenLogs: () -> Unit,
    private val onFallbackWebView: () -> Unit,
    private val onExitStream: () -> Unit
) : FrameLayout(context) {

    private var activeTab = "stream"
    private var currentSettings = StreamSettings()
    private var latestStats = StreamStats()

    private val tabBtns = mutableMapOf<String, TextView>()
    private val contentHost = FrameLayout(context)
    private var liveStatsRowTv: TextView? = null
    private var panelScrollY: Int = 0
    private var activePanelScroll: ScrollView? = null

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.argb(175, 4, 7, 14))
        isClickable = true
        isFocusable = true
        visibility = View.GONE

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(246, 9, 13, 22))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.argb(72, 148, 184, 255))
            }
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }

        // Header row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = "xCloud Control Center"
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        titleCol.addView(TextView(context).apply {
            text = "$gameTitle • Tekan Back untuk kembali main"
            textSize = 11f
            setTextColor(Color.parseColor("#FF93A8C6"))
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val closeBtn = TextView(context).apply {
            text = "✕ Tutup"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.argb(120, 48, 60, 84))
                cornerRadius = dp(12).toFloat()
                setStroke(1, Color.argb(90, 255, 255, 255))
            }
            setOnClickListener { onClose() }
        }
        header.addView(closeBtn)
        card.addView(header)

        // Tab bar
        val tabBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, dp(10))
        }
        val tabs = listOf("stream" to "STREAM & VIDEO", "kontrol" to "KONTROL SENTUH", "sistem" to "SISTEM & KELUAR")
        for ((i, pair) in tabs.withIndex()) {
            val (key, label) = pair
            val btn = TextView(context).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(9), dp(10), dp(9))
                setOnClickListener {
                    activeTab = key
                    renderTabs()
                    renderBody()
                }
            }
            tabBtns[key] = btn
            tabBar.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) leftMargin = dp(8)
            })
        }
        card.addView(tabBar)

        card.addView(contentHost, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val dm = resources.displayMetrics
        val cardW = (dm.widthPixels * 0.90f).toInt().coerceAtMost(dp(920))
        val cardH = (dm.heightPixels * 0.88f).toInt().coerceAtMost(dp(560))
        addView(card, LayoutParams(cardW, cardH, Gravity.CENTER))

        // Ketuk area luar card untuk menutup panel
        setOnClickListener { onClose() }
        card.setOnClickListener { /* tahan klik di dalam card */ }
    }

    fun openPanel(settings: StreamSettings, stats: StreamStats) {
        currentSettings = settings
        latestStats = stats
        renderTabs()
        renderBody()
        alpha = 0f
        visibility = View.VISIBLE
        animate().alpha(1f).setDuration(180L).start()
    }

    fun closePanel() {
        animate().alpha(0f).setDuration(150L).withEndAction {
            visibility = View.GONE
            alpha = 1f
        }.start()
    }

    fun updateLiveStats(stats: StreamStats) {
        latestStats = stats
        if (visibility == View.VISIBLE && activeTab == "stream") {
            val res = if (stats.width > 0) "${stats.width}x${stats.height}" else "--"
            val mbps = String.format("%.1f", stats.bitrateMbps)
            val lossPct = String.format("%.1f", stats.lossPercent)
            liveStatsRowTv?.text = "FPS: ${stats.fps}   •   Resolusi: $res   •   Bitrate: $mbps Mbps   •   Ping: ${stats.rttMs} ms   •   Loss: ${stats.packetLoss}/s (${lossPct}%) [tot:${stats.totalPacketLoss}]   •   Codec: ${stats.codec}"
        }
    }

    private fun renderTabs() {
        for ((k, b) in tabBtns) {
            val active = (k == activeTab)
            b.setTextColor(if (active) Color.WHITE else Color.parseColor("#FF9EB2CF"))
            b.background = GradientDrawable().apply {
                setColor(if (active) Color.parseColor("#FF2563EB") else Color.parseColor("#18FFFFFF"))
                cornerRadius = dp(12).toFloat()
                setStroke(1, Color.parseColor(if (active) "#99FFFFFF" else "#26FFFFFF"))
            }
        }
    }

    private fun renderBody() {
        contentHost.removeAllViews()
        liveStatsRowTv = null
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(8))
        }
        when (activeTab) {
            "stream" -> buildStreamTab(col)
            "kontrol" -> buildKontrolTab(col)
            else -> buildSistemTab(col)
        }
        scroll.addView(col)
        contentHost.addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private fun buildSection(col: LinearLayout, title: String, builder: LinearLayout.() -> Unit) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#14FFFFFF"))
                cornerRadius = dp(14).toFloat()
                setStroke(1, Color.parseColor("#24FFFFFF"))
            }
        }
        box.addView(TextView(context).apply {
            text = title
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFBFD4F2"))
            setPadding(0, 0, 0, dp(8))
        })
        box.builder()
        col.addView(box, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })
    }

    private fun addChipGroup(
        parent: LinearLayout,
        options: List<Pair<String, String>>,
        activeVal: String,
        onPick: (String) -> Unit
    ) {
        val hs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((i, pair) in options.withIndex()) {
            val (v, label) = pair
            val active = (v == activeVal)
            val chip = TextView(context).apply {
                text = label
                textSize = 12f
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (active) Color.WHITE else Color.parseColor("#FFBDD0E8"))
                setPadding(dp(16), dp(9), dp(16), dp(9))
                background = GradientDrawable().apply {
                    setColor(if (active) Color.parseColor("#FF2563EB") else Color.parseColor("#1CFFFFFF"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(1, Color.parseColor(if (active) "#99FFFFFF" else "#28FFFFFF"))
                }
                setOnClickListener {
                    onPick(v)
                    renderBody()
                }
            }
            row.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) leftMargin = dp(8) })
        }
        hs.addView(row)
        parent.addView(hs)
    }

    private fun mkActionButton(label: String, bgHex: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(11), dp(14), dp(11))
        background = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(12).toFloat()
            setStroke(1, Color.parseColor("#44FFFFFF"))
        }
        setOnClickListener { onClick() }
    }

    private fun buildStreamTab(col: LinearLayout) {
        buildSection(col, "Statistik Stream Real-Time (${currentSettings.spoofDisplayLabel()})") {
            val res = if (latestStats.width > 0) "${latestStats.width}x${latestStats.height}" else "--"
            val mbps = String.format("%.1f", latestStats.bitrateMbps)
            val tv = TextView(context).apply {
                text = "FPS: ${latestStats.fps}   •   Resolusi: $res   •   Bitrate: $mbps Mbps   •   Ping: ${latestStats.rttMs} ms   •   Loss: ${latestStats.packetLoss}   •   Codec: ${latestStats.codec}"
                textSize = 12f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#FFEAF2FF"))
            }
            liveStatsRowTv = tv
            addView(tv)
        }

        buildSection(col, "Rasio Layar") {
            addChipGroup(
                this,
                listOf("fit" to "16:9 Fit (Asli)", "fill" to "Full Fill (Crop)", "stretch" to "True Stretch (Penuh)"),
                currentSettings.aspectMode
            ) { mode ->
                currentSettings = currentSettings.copy(aspectMode = mode)
                onUpdateSettings(currentSettings)
                onAspectChanged(mode)
            }
        }

        buildSection(col, "Upscaling Engine & Sharpening (GPU Live)") {
            val curEng = StreamEnhanceGlDrawer.normalizeEngine(currentSettings.upscaleMode)
            addChipGroup(
                this,
                listOf(
                    "off" to "Native",
                    "cas" to "FidelityFX CAS",
                    "rcas" to "FSR / RCAS",
                    "bicubic" to "Bicubic",
                    "anime4k" to "Anime4K-Lite"
                ),
                curEng
            ) { eng ->
                currentSettings = currentSettings.copy(upscaleMode = eng)
                StreamEnhanceGlDrawer.applySettings(eng, currentSettings.sharpnessPercent)
                onUpdateSettings(currentSettings)
            }

            val sHeader = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), dp(10), dp(2), dp(2))
            }
            sHeader.addView(TextView(context).apply {
                text = "Sharpening"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FFD2E2F8"))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val sharpValTv = TextView(context).apply {
                text = "${currentSettings.sharpnessPercent}%"
                textSize = 11.5f
                typeface = Typeface.MONOSPACE
                setTextColor(Color.parseColor("#FF7DD3FC"))
            }
            sHeader.addView(sharpValTv)
            addView(sHeader)

            val sharpBar = SeekBar(context).apply {
                max = 100
                progress = currentSettings.sharpnessPercent.coerceIn(0, 100)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        sharpValTv.text = "$progress%"
                        if (fromUser) {
                            currentSettings = currentSettings.copy(sharpnessPercent = progress)
                            StreamEnhanceGlDrawer.applySettings(currentSettings.upscaleMode, progress)
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        onUpdateSettings(currentSettings)
                    }
                })
            }
            addView(sharpBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        buildSection(col, "Native Screen Record (MP4)") {
            val fpsHdr = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            fpsHdr.addView(TextView(context).apply {
                text = "FPS Rekam"
                textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.parseColor("#FFD2E2F8"))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val fpsVal = TextView(context).apply {
                text = "${currentSettings.recordFps} FPS"
                textSize = 11.5f; typeface = Typeface.MONOSPACE; setTextColor(Color.parseColor("#FF7DD3FC"))
            }
            fpsHdr.addView(fpsVal)
            addView(fpsHdr)
            addView(SeekBar(context).apply {
                max = 30
                progress = (currentSettings.recordFps - 30).coerceIn(0, 30)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        val v = 30 + p
                        fpsVal.text = "$v FPS"
                        if (fromUser) currentSettings = currentSettings.copy(recordFps = v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) { onUpdateSettings(currentSettings) }
                })
            })

            val brHdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }
            brHdr.addView(TextView(context).apply {
                text = "Bitrate Rekam"
                textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.parseColor("#FFD2E2F8"))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val brVal = TextView(context).apply {
                text = "${currentSettings.recordBitrateMbps} Mbps"
                textSize = 11.5f; typeface = Typeface.MONOSPACE; setTextColor(Color.parseColor("#FF7DD3FC"))
            }
            brHdr.addView(brVal)
            addView(brHdr)
            addView(SeekBar(context).apply {
                max = 21
                progress = (currentSettings.recordBitrateMbps - 4).coerceIn(0, 21)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        val v = 4 + p
                        brVal.text = "$v Mbps"
                        if (fromUser) currentSettings = currentSettings.copy(recordBitrateMbps = v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) { onUpdateSettings(currentSettings) }
                })
            })
        }

        buildSection(col, "Preset Warna & Filter") {
            addChipGroup(
                this,
                listOf("normal" to "Normal", "clarity" to "Clarity", "night" to "Night", "vibrant" to "Vibrant"),
                currentSettings.colorPreset
            ) { p ->
                currentSettings = currentSettings.copy(colorPreset = p)
                onUpdateSettings(currentSettings)
                onColorPresetChanged(p)
            }
        }

        buildSection(col, "Tampilan, Audio & Aksi Cepat") {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(mkActionButton(
                "Stats HUD: ${if (currentSettings.showStatsHud) "ON" else "OFF"}",
                if (currentSettings.showStatsHud) "#4422C55E" else "#22FFFFFF"
            ) {
                currentSettings = currentSettings.copy(showStatsHud = !currentSettings.showStatsHud)
                onUpdateSettings(currentSettings)
                onStatsHudToggled(currentSettings.showStatsHud)
                renderBody()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(mkActionButton(
                "Audio: ${if (currentSettings.audioMuted) "MUTE" else "ON"}",
                if (currentSettings.audioMuted) "#44EF4444" else "#4422C55E"
            ) {
                currentSettings = currentSettings.copy(audioMuted = !currentSettings.audioMuted)
                onUpdateSettings(currentSettings)
                onMuteToggled(currentSettings.audioMuted)
                renderBody()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            r.addView(mkActionButton("Sync Video", "#443B82F6") {
                onSyncKeyframe()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            r.addView(mkActionButton("Screenshot", "#448B5CF6") {
                onClose()
                onScreenshot()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            val recActive = ScreenRecorderHelper.isRecording
            r.addView(mkActionButton(
                if (recActive) "■ Stop REC (${ScreenRecorderHelper.elapsedLabel()})" else "● Record",
                if (recActive) "#66EF4444" else "#44DC2626"
            ) {
                val act = context as? android.app.Activity
                if (act != null) {
                    if (ScreenRecorderHelper.isRecording) {
                        val saved = ScreenRecorderHelper.stop(context)
                        android.widget.Toast.makeText(
                            context,
                            if (saved != null) "Rekaman disimpan: Movies/xCloudSuite/$saved" else "Rekaman dihentikan",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        renderBody()
                    } else {
                        onClose()
                        ScreenRecorderHelper.requestStart(act)
                    }
                }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(r)
        }
    }

    private fun buildKontrolTab(col: LinearLayout) {
        buildSection(col, "Kontrol Sentuh Native (Multi-Touch)") {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(mkActionButton(
                "Touch Overlay: ${if (currentSettings.touchEnabled) "ON" else "OFF"}",
                if (currentSettings.touchEnabled) "#4422C55E" else "#22FFFFFF"
            ) {
                currentSettings = currentSettings.copy(touchEnabled = !currentSettings.touchEnabled)
                onUpdateSettings(currentSettings)
                onToggleTouch(currentSettings.touchEnabled)
                renderBody()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(mkActionButton(
                "Getar / Haptic: ${if (currentSettings.hapticEnabled) "ON" else "OFF"}",
                if (currentSettings.hapticEnabled) "#4422C55E" else "#22FFFFFF"
            ) {
                currentSettings = currentSettings.copy(hapticEnabled = !currentSettings.hapticEnabled)
                onUpdateSettings(currentSettings)
                onTouchConfigChanged(currentSettings.touchOpacity, currentSettings.touchScale, currentSettings.hapticEnabled, currentSettings.dynamicAnalog)
                renderBody()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(r)

            val r2 = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }
            r2.addView(mkActionButton(
                "Dynamic Analog: ${if (currentSettings.dynamicAnalog) "ON" else "OFF"}",
                if (currentSettings.dynamicAnalog) "#443B82F6" else "#22FFFFFF"
            ) {
                currentSettings = currentSettings.copy(dynamicAnalog = !currentSettings.dynamicAnalog)
                onUpdateSettings(currentSettings)
                onTouchConfigChanged(currentSettings.touchOpacity, currentSettings.touchScale, currentSettings.hapticEnabled, currentSettings.dynamicAnalog)
                renderBody()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r2.addView(mkActionButton("Edit Posisi Layout", "#55F59E0B") {
                onClose()
                onEnterEditLayout()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            r2.addView(mkActionButton("Reset Layout", "#44EF4444") {
                onResetLayout()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(r2)
        }

        buildSection(col, "Transparansi (Opacity)") {
            addChipGroup(
                this,
                listOf("25" to "25%", "40" to "40%", "55" to "55%", "70" to "70%", "85" to "85%", "100" to "100%"),
                currentSettings.touchOpacity.toString()
            ) { v ->
                currentSettings = currentSettings.copy(touchOpacity = v.toIntOrNull() ?: 70)
                onUpdateSettings(currentSettings)
                onTouchConfigChanged(currentSettings.touchOpacity, currentSettings.touchScale, currentSettings.hapticEnabled, currentSettings.dynamicAnalog)
            }
        }

        buildSection(col, "Ukuran Tombol (Scale)") {
            addChipGroup(
                this,
                listOf("80" to "80%", "90" to "90%", "100" to "100%", "110" to "110%", "120" to "120%"),
                currentSettings.touchScale.toString()
            ) { v ->
                currentSettings = currentSettings.copy(touchScale = v.toIntOrNull() ?: 100)
                onUpdateSettings(currentSettings)
                onTouchConfigChanged(currentSettings.touchOpacity, currentSettings.touchScale, currentSettings.hapticEnabled, currentSettings.dynamicAnalog)
            }
        }

        buildSection(col, "Tombol Cepat Konsol") {
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(mkActionButton("Xbox Guide", "#55107C10") { onQuickButton(NativeTouchControllerView.BTN_NEXUS) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(mkActionButton("Menu (Start)", "#33FFFFFF") { onQuickButton(NativeTouchControllerView.BTN_MENU) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            r.addView(mkActionButton("View (Back)", "#33FFFFFF") { onQuickButton(NativeTouchControllerView.BTN_VIEW) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(r)
        }
    }

    private fun buildSistemTab(col: LinearLayout) {
        buildSection(col, "Informasi Sesi & Spoof") {
            addView(TextView(context).apply {
                text = "Profil aktif: ${currentSettings.spoofBadge()}\nRegion IP: ${currentSettings.regionIp.ifBlank { "Auto" }}\nCatatan: perubahan spoof / resolusi / bitrate berlaku penuh saat memulai ulang game."
                textSize = 12f
                setTextColor(Color.parseColor("#FFC8DCF6"))
            })
        }

        buildSection(col, "Alat & Keluar Stream") {
            val r1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            r1.addView(mkActionButton("Log Debug", "#44F59E0B") {
                onClose()
                onOpenLogs()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r1.addView(mkActionButton("Fallback WebView", "#443B82F6") {
                onClose()
                onFallbackWebView()
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(r1)

            addView(mkActionButton("⏻ Keluar dari Stream / Kembali ke Beranda", "#CCDC2626") {
                onExitStream()
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) })
        }
    }
}
