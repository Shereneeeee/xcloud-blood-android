package com.xcloudsuite.blood

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Date

class CustomThemeStudio(
    private val context: Context,
    private val userName: String,
    private val accentColor: Int,
    private val onPickMedia: () -> Unit,
    private val onApply: (CustomThemeConfig) -> Unit
) {
    private var draft: CustomThemeConfig = CustomThemeConfig.load(context)
    private var activeSection: String = "clock" // clock | position | particle | effect | bg
    private var dialog: Dialog? = null

    private var previewBgIv: ImageView? = null
    private var previewDimView: View? = null
    private var previewOverlayCanvas: PreviewEffectView? = null
    private var previewWidgetWrap: LinearLayout? = null
    private var previewClockBox: LinearLayout? = null
    private var previewClockTv: TextView? = null
    private var previewDateTv: TextView? = null
    private var previewUserPill: TextView? = null
    private var previewMusicPill: TextView? = null
    private var previewCropHint: TextView? = null
    private var previewStage: FrameLayout? = null
    private var controlsContainer: LinearLayout? = null
    private var tabsContainer: LinearLayout? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            updatePreviewClock()
            previewOverlayCanvas?.invalidate()
            handler.postDelayed(this, 1000L)
        }
    }

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    fun show() {
        val d = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.window?.apply {
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            setBackgroundDrawable(GradientDrawable().apply { setColor(Color.parseColor("#FF050A18")) })
        }
        d.setOnDismissListener {
            handler.removeCallbacks(ticker)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setBackgroundColor(Color.parseColor("#FF050A18"))
        }

        // Header bar
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val titleCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(context).apply {
            text = "Buat Tema Sendiri (WIP)"
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        })
        titleCol.addView(TextView(context).apply {
            text = "16 Jam • 16 Posisi • 16 Partikel • 16 Efek • Background GIF/Foto + Crop"
            setTextColor(Color.parseColor("#FF8FB0D8"))
            textSize = 11f
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        header.addView(makeActionBtn("Tutup", "#33FFFFFF", "#FFD8E4F8") {
            d.dismiss()
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            rightMargin = dp(8)
        })

        header.addView(makeActionBtn("Simpan & Terapkan", "#FF2563EB", "#FFFFFFFF") {
            CustomThemeConfig.save(context, draft)
            onApply(draft)
            Toast.makeText(context, "Tema kustom disimpan & diaktifkan!", Toast.LENGTH_SHORT).show()
            d.dismiss()
        })
        root.addView(header)

        // Split horizontal body for landscape (Left: Live Preview + Crop Hint, Right: Controls)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        // === LEFT COLUMN: LIVE 16:9 PREVIEW ===
        val leftCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val stage = FrameLayout(context).apply {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(16).toFloat())
                }
            }
            clipToOutline = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#FF0F172A"), Color.parseColor("#FF1E293B"), Color.parseColor("#FF0C1A35"))
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }
        previewStage = stage

        val bgIv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.MATRIX
        }
        previewBgIv = bgIv
        stage.addView(bgIv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val dimView = View(context).apply {
            setBackgroundColor(Color.BLACK)
            alpha = draft.bgDimAlpha
        }
        previewDimView = dimView
        stage.addView(dimView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val fxView = PreviewEffectView(context)
        previewOverlayCanvas = fxView
        stage.addView(fxView, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        // Widgets overlay inside preview
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        previewWidgetWrap = wrap

        val userPill = TextView(context).apply {
            text = "● $userName"
            setTextColor(Color.WHITE)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#55091224"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
        }
        previewUserPill = userPill
        wrap.addView(userPill, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(6) })

        val clockBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
        }
        previewClockBox = clockBox
        val clockTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        previewClockTv = clockTv
        clockBox.addView(clockTv)
        val dateTv = TextView(context).apply {
            setTextColor(Color.parseColor("#FFD2E2F8"))
            textSize = 10.5f
            gravity = Gravity.CENTER
        }
        previewDateTv = dateTv
        clockBox.addView(dateTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2) })
        wrap.addView(clockBox)

        val liveTrack = MediaTrackMonitor.currentTrack
        val musicPill = TextView(context).apply {
            text = if (liveTrack.hasTrack()) {
                val art = if (liveTrack.artist.isNotBlank()) " • ${liveTrack.artist}" else ""
                "♪ ${liveTrack.title}$art"
            } else {
                "♪ Contoh Lagu • Artis"
            }
            setTextColor(Color.parseColor("#FFE2EEFF"))
            textSize = 9.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#55081120"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
        }
        previewMusicPill = musicPill
        wrap.addView(musicPill, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })

        stage.addView(wrap, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))

        // Interactive drag-to-pan crop gesture on preview stage
        var lastX = 0f
        var lastY = 0f
        stage.setOnTouchListener { v, ev ->
            if (draft.bgType == "none" || draft.bgPath.isBlank()) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.x
                    lastY = ev.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.x - lastX
                    val dy = ev.y - lastY
                    lastX = ev.x
                    lastY = ev.y
                    val denomX = (v.width.coerceAtLeast(1) * 0.45f)
                    val denomY = (v.height.coerceAtLeast(1) * 0.45f)
                    draft = draft.copy(
                        cropPanX = (draft.cropPanX + dx / denomX).coerceIn(-1f, 1f),
                        cropPanY = (draft.cropPanY + dy / denomY).coerceIn(-1f, 1f)
                    )
                    applyCropToPreview()
                    updateCropHint()
                    true
                }
                else -> false
            }
        }

        leftCol.addView(stage, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        val cropHint = TextView(context).apply {
            setTextColor(Color.parseColor("#FF9FB4D2"))
            textSize = 10.5f
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }
        previewCropHint = cropHint
        leftCol.addView(cropHint)

        // Quick widget toggles under preview
        val toggleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        fun addToggle(label: String, checked: () -> Boolean, onFlip: () -> Unit) {
            lateinit var tv: TextView
            tv = TextView(context).apply {
                text = (if (checked()) "✓ " else "") + label
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (checked()) Color.WHITE else Color.parseColor("#FF9FB4D2"))
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    setColor(if (checked()) Color.parseColor("#442563EB") else Color.parseColor("#22FFFFFF"))
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.parseColor(if (checked()) "#8860A5FA" else "#28FFFFFF"))
                }
                setOnClickListener {
                    onFlip()
                    tv.text = (if (checked()) "✓ " else "") + label
                    tv.setTextColor(if (checked()) Color.WHITE else Color.parseColor("#FF9FB4D2"))
                    tv.background = GradientDrawable().apply {
                        setColor(if (checked()) Color.parseColor("#442563EB") else Color.parseColor("#22FFFFFF"))
                        cornerRadius = dp(999).toFloat()
                        setStroke(dp(1), Color.parseColor(if (checked()) "#8860A5FA" else "#28FFFFFF"))
                    }
                    refreshPreview()
                }
            }
            toggleRow.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) })
        }
        val toggleScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        addToggle("Jam", { draft.showClock }) { draft = draft.copy(showClock = !draft.showClock) }
        addToggle("Tanggal", { draft.showDate }) { draft = draft.copy(showDate = !draft.showDate) }
        addToggle("User", { draft.showUser }) { draft = draft.copy(showUser = !draft.showUser) }
        addToggle("Musik", { draft.showMusic }) { draft = draft.copy(showMusic = !draft.showMusic) }
        addToggle("Screen Saver", { draft.screenSaverEnabled }) { draft = draft.copy(screenSaverEnabled = !draft.screenSaverEnabled) }
        toggleScroll.addView(toggleRow)
        leftCol.addView(toggleScroll)

        body.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.05f).apply {
            rightMargin = dp(14)
        })

        // === RIGHT COLUMN: TABS + PRESET GRID / BG CROP EDITOR ===
        val rightCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC0A1224"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#28FFFFFF"))
            }
        }

        val tabsHs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val tabsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tabsContainer = tabsRow
        tabsHs.addView(tabsRow)
        rightCol.addView(tabsHs, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val ctrlScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val ctrlCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        controlsContainer = ctrlCol
        ctrlScroll.addView(ctrlCol)
        rightCol.addView(ctrlScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        body.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f))

        root.addView(body, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        d.setContentView(root)
        dialog = d
        d.show()

        renderTabs()
        renderControls()
        reloadPreviewBackground()
        refreshPreview()
        handler.postDelayed(ticker, 1000L)
    }

    fun onMediaPicked(savedPath: String, isGif: Boolean) {
        draft = draft.copy(
            bgType = if (isGif) "gif" else "image",
            bgPath = savedPath,
            cropZoom = 1.0f,
            cropPanX = 0.0f,
            cropPanY = 0.0f
        )
        CustomThemeConfig.save(context, draft)
        activeSection = "bg"
        renderTabs()
        renderControls()
        reloadPreviewBackground()
        refreshPreview()
    }

    private fun renderTabs() {
        val row = tabsContainer ?: return
        row.removeAllViews()
        val pCnt = draft.particlePresets.count { it != "none" && it.isNotBlank() }
        val eCnt = draft.effectPresets.count { it != "none" && it.isNotBlank() }
        val items = listOf(
            "clock" to "Jam (16)",
            "position" to "Posisi (16)",
            "particle" to "Partikel ($pCnt/16)",
            "effect" to "Efek ($eCnt/16)",
            "bg" to "BG GIF/Foto"
        )
        for ((id, label) in items) {
            val active = (activeSection == id)
            val tv = TextView(context).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (active) Color.WHITE else Color.parseColor("#FF9FB4D2"))
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = GradientDrawable().apply {
                    setColor(if (active) accentColor else Color.parseColor("#1FFFFFFF"))
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.parseColor(if (active) "#88FFFFFF" else "#20FFFFFF"))
                }
                setOnClickListener {
                    activeSection = id
                    renderTabs()
                    renderControls()
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) })
        }
    }

    private fun renderControls() {
        val col = controlsContainer ?: return
        col.removeAllViews()
        when (activeSection) {
            "clock" -> renderPresetGrid(col, CustomThemeConfig.CLOCK_PRESETS, draft.clockPreset) {
                draft = draft.copy(clockPreset = it)
                renderControls()
                refreshPreview()
            }
            "position" -> renderPresetGrid(col, CustomThemeConfig.POSITION_PRESETS, draft.positionPreset) {
                draft = draft.copy(positionPreset = it)
                renderControls()
                refreshPreview()
            }
            "particle" -> {
                col.addView(TextView(context).apply {
                    text = "Multi-Pilih aktif: ketuk beberapa partikel sekaligus untuk ditumpuk!"
                    setTextColor(Color.parseColor("#FFBAE6FD"))
                    textSize = 10.5f
                    setPadding(dp(2), 0, dp(2), dp(8))
                })
                renderMultiPresetGrid(col, CustomThemeConfig.PARTICLE_PRESETS, draft.particlePresets) { id ->
                    val next = toggleMultiSelection(draft.particlePresets, id)
                    draft = draft.copy(
                        particlePresets = next,
                        particlePreset = next.firstOrNull().orEmpty().ifBlank { "none" }
                    )
                    renderTabs()
                    renderControls()
                    refreshPreview()
                }
            }
            "effect" -> {
                col.addView(TextView(context).apply {
                    text = "Multi-Pilih aktif: gabungkan beberapa efek visual sekaligus!"
                    setTextColor(Color.parseColor("#FFBAE6FD"))
                    textSize = 10.5f
                    setPadding(dp(2), 0, dp(2), dp(8))
                })
                renderMultiPresetGrid(col, CustomThemeConfig.EFFECT_PRESETS, draft.effectPresets) { id ->
                    val next = toggleMultiSelection(draft.effectPresets, id)
                    draft = draft.copy(
                        effectPresets = next,
                        effectPreset = next.firstOrNull().orEmpty().ifBlank { "none" }
                    )
                    renderTabs()
                    renderControls()
                    refreshPreview()
                }
            }
            "bg" -> renderBackgroundEditor(col)
        }
    }

    private fun toggleMultiSelection(current: List<String>, tapped: String): List<String> {
        if (tapped == "none") return listOf("none")
        val set = current.filter { it.isNotBlank() && it != "none" }.toMutableList()
        if (set.contains(tapped)) set.remove(tapped) else set.add(tapped)
        return if (set.isEmpty()) listOf("none") else set
    }

    private fun renderMultiPresetGrid(
        parent: LinearLayout,
        list: List<PresetMeta>,
        selectedIds: List<String>,
        onToggle: (String) -> Unit
    ) {
        val activeSet = selectedIds.toSet()
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                if (i >= list.size) {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { if (c > 0) leftMargin = dp(8) })
                    continue
                }
                val item = list[i]
                val active = activeSet.contains(item.id)
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = GradientDrawable().apply {
                        setColor(if (active) Color.parseColor("#442563EB") else Color.parseColor("#1AFFFFFF"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(if (active) 2 else 1), Color.parseColor(if (active) "#FF60A5FA" else "#24FFFFFF"))
                    }
                    setOnClickListener { onToggle(item.id) }
                }
                card.addView(TextView(context).apply {
                    text = (if (active) "✓ " else "") + item.label
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                card.addView(TextView(context).apply {
                    text = item.desc
                    setTextColor(Color.parseColor("#FF9FB4D2"))
                    textSize = 10f
                    maxLines = 2
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (c > 0) leftMargin = dp(8)
                })
                i++
            }
            parent.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
    }

    private fun renderPresetGrid(
        parent: LinearLayout,
        list: List<PresetMeta>,
        selectedId: String,
        onSelect: (String) -> Unit
    ) {
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                if (i >= list.size) {
                    row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { if (c > 0) leftMargin = dp(8) })
                    continue
                }
                val item = list[i]
                val active = (item.id == selectedId)
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(11), dp(9), dp(11), dp(9))
                    background = GradientDrawable().apply {
                        setColor(if (active) Color.parseColor("#442563EB") else Color.parseColor("#1AFFFFFF"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(if (active) 2 else 1), Color.parseColor(if (active) "#FF60A5FA" else "#24FFFFFF"))
                    }
                    setOnClickListener { onSelect(item.id) }
                }
                card.addView(TextView(context).apply {
                    text = (if (active) "● " else "") + item.label
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                card.addView(TextView(context).apply {
                    text = item.desc
                    setTextColor(Color.parseColor("#FF9FB4D2"))
                    textSize = 10f
                    maxLines = 2
                    setPadding(0, dp(2), 0, 0)
                })
                row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (c > 0) leftMargin = dp(8)
                })
                i++
            }
            parent.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
    }

    private fun renderBackgroundEditor(parent: LinearLayout) {
        // Resolution instructions card (especially for GIF)
        val guide = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#331E3A8A"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#5560A5FA"))
            }
        }
        guide.addView(TextView(context).apply {
            text = "Panduan Resolusi GIF & Foto Background"
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        })
        guide.addView(TextView(context).apply {
            text = "• Rekomendasi: 1920×1080 (16:9) atau 2400×1080 (20:9)\n" +
                "• Minimal: 1280×720 (landscape agar tidak pecah)\n" +
                "• GIF animasi: ideal < 12 MB, 15–30 fps supaya mulus & hemat RAM\n" +
                "• Setelah memilih, geser langsung di preview kiri untuk Crop & Posisi!"
            setTextColor(Color.parseColor("#FFD2E2F8"))
            textSize = 10.5f
            setPadding(0, dp(4), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1.0f)
        })
        parent.addView(guide, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        // Pick & Remove buttons
        val btnRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(makeActionBtn("Pilih Foto / GIF", "#FF2563EB", "#FFFFFFFF") {
            onPickMedia()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        btnRow.addView(makeActionBtn("Hapus Background", "#33EF4444", "#FFFCA5A5") {
            draft = draft.copy(bgType = "none", bgPath = "", cropZoom = 1f, cropPanX = 0f, cropPanY = 0f)
            reloadPreviewBackground()
            refreshPreview()
            renderControls()
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        parent.addView(btnRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        fun addStepper(label: String, valueText: String, onMinus: () -> Unit, onPlus: () -> Unit) {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#1AFFFFFF"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor("#24FFFFFF"))
                }
            }
            r.addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            r.addView(makeMiniBtn("−") { onMinus(); renderControls() })
            r.addView(TextView(context).apply {
                text = valueText
                setTextColor(Color.parseColor("#FFBAE6FD"))
                textSize = 11.5f
                gravity = Gravity.CENTER
                minWidth = dp(52)
            })
            r.addView(makeMiniBtn("+") { onPlus(); renderControls() })
            parent.addView(r, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }

        addStepper(
            "Crop Zoom",
            String.format("%.2fx", draft.cropZoom),
            { draft = draft.copy(cropZoom = (draft.cropZoom - 0.1f).coerceIn(1f, 3.5f)); applyCropToPreview(); updateCropHint() },
            { draft = draft.copy(cropZoom = (draft.cropZoom + 0.1f).coerceIn(1f, 3.5f)); applyCropToPreview(); updateCropHint() }
        )
        addStepper(
            "Crop Pan X (Kiri/Kanan)",
            "${(draft.cropPanX * 100).toInt()}%",
            { draft = draft.copy(cropPanX = (draft.cropPanX - 0.1f).coerceIn(-1f, 1f)); applyCropToPreview(); updateCropHint() },
            { draft = draft.copy(cropPanX = (draft.cropPanX + 0.1f).coerceIn(-1f, 1f)); applyCropToPreview(); updateCropHint() }
        )
        addStepper(
            "Crop Pan Y (Atas/Bawah)",
            "${(draft.cropPanY * 100).toInt()}%",
            { draft = draft.copy(cropPanY = (draft.cropPanY - 0.1f).coerceIn(-1f, 1f)); applyCropToPreview(); updateCropHint() },
            { draft = draft.copy(cropPanY = (draft.cropPanY + 0.1f).coerceIn(-1f, 1f)); applyCropToPreview(); updateCropHint() }
        )
        addStepper(
            "Kegelapan Dim BG",
            "${(draft.bgDimAlpha * 100).toInt()}%",
            { draft = draft.copy(bgDimAlpha = (draft.bgDimAlpha - 0.06f).coerceIn(0f, 0.85f)); refreshPreview() },
            { draft = draft.copy(bgDimAlpha = (draft.bgDimAlpha + 0.06f).coerceIn(0f, 0.85f)); refreshPreview() }
        )

        parent.addView(makeActionBtn("Reset Crop ke Tengah", "#22FFFFFF", "#FFE2EEFF") {
            draft = draft.copy(cropZoom = 1.0f, cropPanX = 0.0f, cropPanY = 0.0f)
            applyCropToPreview()
            renderControls()
            updateCropHint()
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })
    }

    private fun reloadPreviewBackground() {
        val iv = previewBgIv ?: return
        val dr = CustomThemeConfig.loadBackgroundDrawable(draft, 1280, 720)
        iv.setImageDrawable(dr)
        iv.post { applyCropToPreview() }
    }

    private fun applyCropToPreview() {
        val iv = previewBgIv ?: return
        CustomThemeConfig.applyCropMatrix(iv, draft)
    }

    private fun refreshPreview() {
        previewDimView?.alpha = draft.bgDimAlpha
        previewOverlayCanvas?.updateConfig(draft, accentColor)
        updatePreviewClock()
        previewUserPill?.visibility = if (draft.showUser) View.VISIBLE else View.GONE
        previewDateTv?.visibility = if (draft.showDate) View.VISIBLE else View.GONE
        previewClockBox?.visibility = if (draft.showClock || draft.showDate) View.VISIBLE else View.GONE
        previewClockTv?.visibility = if (draft.showClock) View.VISIBLE else View.GONE
        previewMusicPill?.visibility = if (draft.showMusic) View.VISIBLE else View.GONE

        val stage = previewStage ?: return
        val wrap = previewWidgetWrap ?: return
        wrap.gravity = CustomThemeConfig.contentGravityForPosition(draft.positionPreset)
        stage.post {
            CustomThemeConfig.applyPositionLayout(wrap, draft.positionPreset, stage.width, stage.height) { dp((it * 0.55f).toInt()) }
        }
        updateCropHint()
    }

    private fun updatePreviewClock() {
        val ctv = previewClockTv ?: return
        val dtv = previewDateTv ?: return
        val cbox = previewClockBox ?: return
        CustomThemeConfig.applyClockStyle(ctv, dtv, cbox, draft.clockPreset, accentColor, Date(), scale = 0.52f, dp = ::dp)
    }

    private fun updateCropHint() {
        val hint = previewCropHint ?: return
        val bgInfo = when (draft.bgType) {
            "gif" -> "BG: GIF Animasi • Zoom ${String.format("%.2fx", draft.cropZoom)} • Geser preview untuk crop"
            "image" -> "BG: Foto • Zoom ${String.format("%.2fx", draft.cropZoom)} • Geser preview untuk crop"
            else -> "Belum ada foto/GIF kustom (bisa pilih di tab 'BG GIF/Foto')"
        }
        hint.text = bgInfo
    }

    private fun makeActionBtn(label: String, bgHex: String, fgHex: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(fgHex))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setOnClickListener { onClick() }
        }

    private fun makeMiniBtn(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#332563EB"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#6660A5FA"))
            }
            setOnClickListener { onClick() }
        }

    private class PreviewEffectView(context: Context) : View(context) {
        private val renderer = CustomThemeRenderer()
        private var cfg = CustomThemeConfig()
        private var accent = Color.parseColor("#3B82F6")
        private var t = 0f

        fun updateConfig(c: CustomThemeConfig, acc: Int) {
            cfg = c
            accent = acc
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            t += 0.045f
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 1f || h <= 1f) return
            renderer.drawParticlesList(canvas, w, h, cfg.particlePresets, t, accent)
            renderer.drawEffectsList(canvas, w, h, cfg.effectPresets, t, accent)
            postInvalidateDelayed(45L)
        }
    }
}
