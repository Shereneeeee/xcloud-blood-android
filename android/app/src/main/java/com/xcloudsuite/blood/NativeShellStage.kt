package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale
import kotlin.concurrent.thread

interface NativeShellCallbacks {
    fun onLaunchGame(game: XCloudGameItem)
    fun onOpenWebLogin()
    fun onOpenLinkCodeLogin()
    fun onManualRefreshToken()
    fun onOpenCookieEditor()
    fun onOpenProfileGate()
    fun onOpenManageActiveProfile()
    fun onSignOutXbox()
    fun onRefreshCatalog()
    fun onSelectRegion(regionName: String, ipValue: String)
    fun onSelectUaMode(mode: String)
    fun onOpenFullWebView()
    fun onOpenDebugLogs()
    fun buildAvatarView(name: String, colorHex: String, avatarPath: String, sizeDp: Int, isCurrent: Boolean): FrameLayout
    fun getProfileMeta(): Triple<String, String, String> // name, colorHex, avatarPath
    fun getProfileBuild(): String
    fun getSavedRegionIp(): String
    fun getSavedUaMode(): String
    fun getAuthState(): XboxAuthState
    fun getRecentGameIds(): List<String>
    fun getAppVersion(): String
    fun getStreamSettings(): StreamSettings
    fun updateStreamSettings(settings: StreamSettings)
    fun onOpenCustomThemeStudio()
    fun onCustomThemeApplied(config: CustomThemeConfig)
}

class NativeShellStage(
    private val context: Context,
    private val catalogClient: XboxCatalogClient,
    private val callbacks: NativeShellCallbacks
) {
    val rootView: FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        isFocusable = true
        visibility = View.GONE
    }

    private val ssHandler = Handler(Looper.getMainLooper())
    private var ssTicker: Runnable? = null
    private var ssTrackListener: ((ActiveTrackInfo) -> Unit)? = null
    private var ssLastTrackKey: String = ""
    private var topChromeBar: View? = null
    private var screenSaverOverlay: FrameLayout? = null
    private var mainShellView: View? = null

    private fun stopScreenSaverHooks() {
        ssTicker?.let { ssHandler.removeCallbacks(it) }
        ssTicker = null
        ssTrackListener?.let { MediaTrackMonitor.removeListener(it) }
        ssTrackListener = null
    }

    fun hideScreenSaver(animate: Boolean = true) {
        stopScreenSaverHooks()
        val sh = mainShellView
        val ov = screenSaverOverlay ?: return
        if (ov.visibility != View.VISIBLE) {
            sh?.visibility = View.VISIBLE
            sh?.alpha = 1f
            sh?.translationY = 0f
            return
        }
        if (animate) {
            sh?.visibility = View.VISIBLE
            sh?.alpha = 0f
            sh?.translationY = dp(18).toFloat()
            sh?.animate()?.alpha(1f)?.translationY(0f)?.setDuration(260L)
                ?.setInterpolator(DecelerateInterpolator())?.start()
            ov.animate().alpha(0f).translationY(-dp(28).toFloat()).setDuration(220L).withEndAction {
                ov.visibility = View.GONE
                ov.alpha = 1f
                ov.translationY = 0f
            }.start()
        } else {
            ov.visibility = View.GONE
            ov.alpha = 1f
            ov.translationY = 0f
            sh?.visibility = View.VISIBLE
            sh?.alpha = 1f
            sh?.translationY = 0f
        }
    }

    fun showScreenSaverOverlay() {
        val cfg = CustomThemeConfig.load(context)
        if (!cfg.screenSaverEnabled) return
        val ov = screenSaverOverlay ?: return
        stopScreenSaverHooks()
        ov.removeAllViews()
        ov.isClickable = true
        ov.isFocusable = true

        val accent = accentColorInt()
        val auth = callbacks.getAuthState()
        val (pName, pColor, pAvatar) = callbacks.getProfileMeta()
        val userDisplay = if (auth.signedIn && auth.gamertag.isNotBlank()) auth.gamertag else pName

        val ssWidgetCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = CustomThemeConfig.contentGravityForPosition(cfg.positionPreset)
            clipChildren = false
            clipToPadding = false
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }

        if (cfg.showUser) {
            val uRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(5), dp(14), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#66091224"))
                    cornerRadius = dp(999).toFloat()
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                }
            }
            val avView = callbacks.buildAvatarView(pName, pColor, pAvatar, 26, true).apply {
                clipChildren = true
                clipToPadding = true
            }
            uRow.addView(avView, LinearLayout.LayoutParams(dp(26), dp(26)))
            uRow.addView(TextView(context).apply {
                text = userDisplay
                setTextColor(Color.WHITE)
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), 0, 0, 0)
            })
            ssWidgetCol.addView(uRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
        }

        val ssClockBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = CustomThemeConfig.contentGravityForPosition(cfg.positionPreset)
            clipChildren = false
            clipToPadding = false
        }
        val ssClockTv = TextView(context).apply {
            setTextColor(Color.WHITE)
            gravity = CustomThemeConfig.contentGravityForPosition(cfg.positionPreset)
        }
        val ssDateTv = TextView(context).apply {
            setTextColor(Color.parseColor("#FFD2E2F8"))
            gravity = CustomThemeConfig.contentGravityForPosition(cfg.positionPreset)
        }
        if (cfg.showClock) ssClockBox.addView(ssClockTv)
        if (cfg.showDate) ssClockBox.addView(ssDateTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(3) })
        if (cfg.showClock || cfg.showDate) {
            ssWidgetCol.addView(ssClockBox)
            var tickCount = 0
            val tick = object : Runnable {
                override fun run() {
                    CustomThemeConfig.applyClockStyle(
                        ssClockTv, ssDateTv, ssClockBox,
                        cfg.clockPreset, accent, java.util.Date(),
                        scale = 1.0f, dp = ::dp
                    )
                    MediaTrackMonitor.refreshFromSessions(context)
                    tickCount++
                    ssHandler.postDelayed(this, 1000L)
                }
            }
            ssTicker = tick
            tick.run()
        }

        if (cfg.showMusic) {
            val musicCard = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#66081120"))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.parseColor("#3DFFFFFF"))
                }
            }
            val coverWrap = FrameLayout(context).apply {
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                    }
                }
                clipToOutline = true
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(accent, Color.parseColor("#FF1E293B"))
                )
            }
            val coverIv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                visibility = View.GONE
            }
            val noteFallback = TextView(context).apply {
                text = "♪"
                textSize = 16f
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }
            coverWrap.addView(noteFallback, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            coverWrap.addView(coverIv, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            musicCard.addView(coverWrap, LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                rightMargin = dp(10)
            })

            val infoCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val titleTv = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val artistTv = TextView(context).apply {
                setTextColor(Color.parseColor("#FFBFD4EE"))
                textSize = 10.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            infoCol.addView(titleTv)
            infoCol.addView(artistTv)
            musicCard.addView(infoCol)

            val trackCb: (ActiveTrackInfo) -> Unit = { track ->
                val key = "${track.title}|${track.artist}|${track.isPlaying}|${track.coverArt != null}"
                if (key != ssLastTrackKey) {
                    val firstPaint = ssLastTrackKey.isEmpty()
                    ssLastTrackKey = key
                    val applyText = {
                        if (track.hasTrack()) {
                            musicCard.visibility = View.VISIBLE
                            titleTv.text = track.title
                            artistTv.text = (if (track.artist.isNotBlank()) track.artist else "Audio Aktif") +
                                if (track.isPlaying) " • ▶" else " • ⏸"
                            if (track.coverArt != null) {
                                coverIv.setImageBitmap(track.coverArt)
                                coverIv.visibility = View.VISIBLE
                                noteFallback.visibility = View.GONE
                            } else {
                                coverIv.setImageBitmap(null)
                                coverIv.visibility = View.GONE
                                noteFallback.visibility = View.VISIBLE
                            }
                        } else {
                            musicCard.visibility = View.GONE
                        }
                    }
                    if (firstPaint) {
                        applyText()
                    } else {
                        musicCard.animate().alpha(0f).translationY(-dp(6).toFloat()).setDuration(180L).withEndAction {
                            applyText()
                            musicCard.translationY = dp(8).toFloat()
                            musicCard.animate().alpha(1f).translationY(0f).setDuration(260L)
                                .setInterpolator(DecelerateInterpolator()).start()
                        }.start()
                    }
                }
            }
            ssLastTrackKey = ""
            ssTrackListener = trackCb
            MediaTrackMonitor.addListener(trackCb)
            MediaTrackMonitor.refreshFromSessions(context)
            ssWidgetCol.addView(musicCard, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) })
        }

        ov.addView(ssWidgetCol, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        ))
        ov.post {
            CustomThemeConfig.applyPositionLayout(
                ssWidgetCol, cfg.positionPreset, ov.width, ov.height, ::dp
            )
        }

        // Minimal, non-intrusive dismiss hint at bottom
        val hintTv = TextView(context).apply {
            text = "↑ Geser untuk Beranda"
            setTextColor(Color.parseColor("#B8FFFFFF"))
            textSize = 10.5f
            setPadding(dp(14), dp(8), dp(14), dp(10))
            setShadowLayer(6f, 0f, 1f, Color.parseColor("#AA000000"))
            setOnClickListener { hideScreenSaver(true) }
        }
        ov.addView(hintTv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = dp(8) })

        // Swipe UP anywhere on overlay to dismiss smoothly
        var startY = 0f
        ov.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { startY = ev.y; true }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - startY
                    if (dy < 0f) {
                        ov.translationY = dy * 0.45f
                        ov.alpha = (1f + dy / dp(260)).coerceIn(0.35f, 1f)
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val dy = ev.y - startY
                    if (dy < -dp(80)) {
                        hideScreenSaver(true)
                    } else {
                        ov.animate().translationY(0f).alpha(1f).setDuration(180L).start()
                    }
                    true
                }
                else -> false
            }
        }

        mainShellView?.animate()?.alpha(0f)?.translationY(dp(20).toFloat())?.setDuration(220L)
            ?.withEndAction {
                mainShellView?.visibility = View.GONE
                mainShellView?.translationY = 0f
            }?.start()
        ov.alpha = 0f
        ov.translationY = -dp(20).toFloat()
        ov.visibility = View.VISIBLE
        ov.animate().alpha(1f).translationY(0f).setDuration(280L)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private val contentHost = FrameLayout(context)
    private val navPillMap = mutableMapOf<String, TextView>()
    private val miniAvatarHost = FrameLayout(context)
    private var miniAvatarNameTv: TextView? = null
    private var activeTab = "beranda"
    private var selectedCategory = "Semua"
    private var searchQuery = ""
    private var settingsScrollY = 0
    private var activeSettingsScroll: ScrollView? = null
    private val uiHandler = Handler(Looper.getMainLooper())
    private var berandaSearchRunnable: Runnable? = null
    private var librarySearchRunnable: Runnable? = null
    private var libraryVisibleLimit = 24
    private val libraryPageStep = 24

    private fun normalizeSearchText(s: String): String =
        s.lowercase(Locale.ROOT)
            .replace(Regex("[:\\-'’™®.]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    private var games: List<XCloudGameItem> = catalogClient.loadCachedCatalog()

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

    private val revealRect = Rect()
    private val revealTargets = mutableListOf<View>()

    private fun prepareCardForReveal(v: View) {
        v.alpha = 0f
        v.translationY = dp(20).toFloat()
        v.scaleX = 0.92f
        v.scaleY = 0.92f
        v.tag = "reveal_pending"
        revealTargets.add(v)
    }

    private fun runRevealPass(container: View) {
        var stagger = 0
        val it = revealTargets.iterator()
        while (it.hasNext()) {
            val v = it.next()
            if (v.tag != "reveal_pending" || !v.isAttachedToWindow) {
                if (!v.isAttachedToWindow && v.parent == null) it.remove()
                continue
            }
            if (v.getGlobalVisibleRect(revealRect) && revealRect.height() > dp(8) && revealRect.width() > dp(8)) {
                v.tag = "revealed"
                val delay = (stagger.coerceAtMost(6) * 28L)
                stagger++
                v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(delay)
                    .setDuration(290L)
                    .setInterpolator(DecelerateInterpolator(1.9f))
                    .start()
                it.remove()
            }
        }
    }

    private fun attachScrollReveal(scrollView: View) {
        scrollView.viewTreeObserver.addOnScrollChangedListener {
            runRevealPass(scrollView)
        }
        scrollView.post { runRevealPass(scrollView) }
        scrollView.postDelayed({ runRevealPass(scrollView) }, 220L)
    }

    private fun openSelectionDrawer(
        title: String,
        subtitle: String,
        options: List<Triple<String, String, String>>, // value, label, sublabel
        activeValue: String,
        onSelect: (String, String) -> Unit
    ) {
        val scrim = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#AA020612"))
            isClickable = true
            isFocusable = true
            alpha = 0f
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F50B1324"))
                cornerRadii = floatArrayOf(
                    dp(24).toFloat(), dp(24).toFloat(),
                    dp(24).toFloat(), dp(24).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
            translationY = dp(320).toFloat()
        }

        fun closeDrawer(after: (() -> Unit)? = null) {
            sheet.animate()
                .translationY(dp(340).toFloat())
                .setDuration(210L)
                .setInterpolator(DecelerateInterpolator(1.6f))
                .start()
            scrim.animate()
                .alpha(0f)
                .setDuration(210L)
                .withEndAction {
                    rootView.removeView(scrim)
                    after?.invoke()
                }
                .start()
        }

        // Drag handle pill
        val handle = View(context).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#55FFFFFF"))
                cornerRadius = dp(3).toFloat()
            }
        }
        sheet.addView(handle, LinearLayout.LayoutParams(dp(44), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(12)
        })

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val hdrTextCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        hdrTextCol.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        hdrTextCol.addView(TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#FF93A8C6"))
            textSize = 11.5f
            setPadding(0, dp(2), 0, 0)
        })
        headerRow.addView(hdrTextCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26FFFFFF"))
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener { closeDrawer() }
        }
        headerRow.addView(closeBtn, LinearLayout.LayoutParams(dp(32), dp(32)))
        sheet.addView(headerRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) })

        val listScroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val listCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val accent = accentColorInt()
        for ((value, label, sub) in options) {
            val active = (value == activeValue)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(
                        if (active) Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))
                        else Color.parseColor("#18FFFFFF")
                    )
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor(if (active) "#AAFFFFFF" else "#22FFFFFF"))
                }
                setOnClickListener {
                    closeDrawer { onSelect(value, label) }
                }
            }
            val txtCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            txtCol.addView(TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 13.5f
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            })
            if (sub.isNotBlank()) {
                txtCol.addView(TextView(context).apply {
                    text = sub
                    setTextColor(Color.parseColor(if (active) "#FFDCEBFF" else "#FF8FA4C0"))
                    textSize = 11f
                    setPadding(0, dp(2), 0, 0)
                })
            }
            row.addView(txtCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(context).apply {
                text = if (active) "✓" else "○"
                setTextColor(if (active) Color.parseColor("#FF86EFAC") else Color.parseColor("#66FFFFFF"))
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            })
            listCol.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
        listScroll.addView(listCol)
        sheet.addView(listScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(260)
        ))

        scrim.setOnClickListener { closeDrawer() }
        scrim.addView(sheet, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))
        rootView.addView(scrim, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        scrim.animate().alpha(1f).setDuration(200L).start()
        sheet.animate()
            .translationY(0f)
            .setDuration(260L)
            .setInterpolator(DecelerateInterpolator(2.1f))
            .start()
    }

    private fun buildDrawerTriggerRow(title: String, subtitle: String, activeLabel: String, onClick: () -> Unit): LinearLayout {
        val accent = accentColorInt()
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#20FFFFFF"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setOnClickListener { onClick() }
        }
        val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
        })
        left.addView(TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#FF93A8C6"))
            textSize = 11f
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val pill = TextView(context).apply {
            text = "$activeLabel  ▾"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
        }
        row.addView(pill, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(10) })
        return row
    }

    private fun buildThemeMiniPreview(themeId: String): View = object : View(context) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            when (themeId) {
                "cybergrid" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#0A0318"), Color.parseColor("#1D0B38"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    // Horizon glow sun
                    p.color = Color.parseColor("#CCEC4899")
                    c.drawCircle(w * 0.5f, h * 0.44f, h * 0.24f, p)
                    // 3D perspective grid lines
                    p.color = Color.parseColor("#AA22D3EE")
                    p.strokeWidth = 2f
                    val hy = h * 0.52f
                    for (k in 0..5) {
                        val fy = hy + (h - hy) * (k / 5f) * (k / 5f)
                        c.drawLine(0f, fy, w, fy, p)
                    }
                    for (k in -4..4) {
                        c.drawLine(w * 0.5f + k * w * 0.04f, hy, w * 0.5f + k * w * 0.22f, h, p)
                    }
                    p.color = Color.parseColor("#FFF472B6")
                    p.strokeWidth = 3f
                    c.drawLine(0f, hy, w, hy, p)
                }
                "starfield" -> {
                    p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#02040A"), Color.parseColor("#0B162C"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    val cx = w * 0.5f; val cy = h * 0.5f
                    p.color = Color.parseColor("#5538BDF8")
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2f
                    c.drawCircle(cx, cy, h * 0.26f, p)
                    p.style = Paint.Style.FILL
                    val angles = floatArrayOf(0.2f, 0.8f, 1.5f, 2.2f, 2.9f, 3.6f, 4.4f, 5.1f, 5.8f, 0.55f, 1.9f, 3.25f)
                    p.strokeWidth = 2.5f
                    for ((i, a) in angles.withIndex()) {
                        val r1 = h * (0.14f + (i % 3) * 0.14f)
                        val r2 = r1 + h * 0.28f
                        p.color = if (i % 2 == 0) Color.parseColor("#DDE0F2FE") else Color.parseColor("#AA38BDF8")
                        c.drawLine(
                            cx + kotlin.math.cos(a) * r1, cy + kotlin.math.sin(a) * r1,
                            cx + kotlin.math.cos(a) * r2, cy + kotlin.math.sin(a) * r2, p
                        )
                    }
                }
                "ember" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#110404"), Color.parseColor("#3B0A0A"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    // Warm bottom glow
                    p.color = Color.parseColor("#88EF4444")
                    c.drawCircle(w * 0.35f, h * 0.95f, h * 0.65f, p)
                    p.color = Color.parseColor("#66F59E0B")
                    c.drawCircle(w * 0.72f, h * 0.95f, h * 0.5f, p)
                    // Rising diamond embers
                    val xs = floatArrayOf(0.16f, 0.30f, 0.44f, 0.56f, 0.70f, 0.84f, 0.24f, 0.64f)
                    val ys = floatArrayOf(0.32f, 0.62f, 0.26f, 0.54f, 0.38f, 0.68f, 0.76f, 0.22f)
                    for (i in xs.indices) {
                        val ex = w * xs[i]; val ey = h * ys[i]; val r = if (i % 2 == 0) 5f else 3.5f
                        p.color = if (i % 2 == 0) Color.parseColor("#FFFBBF24") else Color.parseColor("#FFFB7185")
                        path.reset()
                        path.moveTo(ex, ey - r); path.lineTo(ex + r, ey)
                        path.lineTo(ex, ey + r); path.lineTo(ex - r, ey); path.close()
                        c.drawPath(path, p)
                    }
                }
                "pixel" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#111033"), Color.parseColor("#2A1B54"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    // Blocky pixel horizon hills
                    p.color = Color.parseColor("#FF22C55E")
                    val blk = (h / 9f).coerceAtLeast(4f)
                    val heights = intArrayOf(2, 3, 3, 4, 3, 2, 3, 4, 3, 2, 2, 3)
                    for (i in heights.indices) {
                        val bx = i * (w / heights.size)
                        c.drawRect(bx, h - heights[i] * blk * 0.65f, bx + (w / heights.size) + 1f, h, p)
                    }
                    // Pixel moon + stars
                    p.color = Color.parseColor("#FFFDE047")
                    c.drawRect(w * 0.72f, h * 0.14f, w * 0.72f + blk * 1.4f, h * 0.14f + blk * 1.4f, p)
                    p.color = Color.parseColor("#FFE0E7FF")
                    c.drawRect(w * 0.16f, h * 0.22f, w * 0.16f + blk * 0.55f, h * 0.22f + blk * 0.55f, p)
                    c.drawRect(w * 0.42f, h * 0.16f, w * 0.42f + blk * 0.55f, h * 0.16f + blk * 0.55f, p)
                    c.drawRect(w * 0.28f, h * 0.36f, w * 0.28f + blk * 0.55f, h * 0.36f + blk * 0.55f, p)
                    // Pixel cloud
                    p.color = Color.parseColor("#AA94A3B8")
                    c.drawRect(w * 0.12f, h * 0.42f, w * 0.36f, h * 0.54f, p)
                    c.drawRect(w * 0.18f, h * 0.34f, w * 0.30f, h * 0.42f, p)
                }
                "comic" -> {
                    p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#1E1B4B"), Color.parseColor("#312E81"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    val cx = w * 0.5f; val cy = h * 0.5f
                    // Bold pop-art sunburst wedges
                    for (i in 0 until 8) {
                        val a1 = i * 0.7854f
                        val a2 = a1 + 0.34f
                        p.color = if (i % 2 == 0) Color.parseColor("#55FACC15") else Color.parseColor("#44EF4444")
                        path.reset()
                        path.moveTo(cx, cy)
                        path.lineTo(cx + kotlin.math.cos(a1) * w, cy + kotlin.math.sin(a1) * w)
                        path.lineTo(cx + kotlin.math.cos(a2) * w, cy + kotlin.math.sin(a2) * w)
                        path.close()
                        c.drawPath(path, p)
                    }
                    // Halftone dots
                    p.color = Color.parseColor("#88FDE047")
                    for (gx in 0..7) for (gy in 0..4) {
                        c.drawCircle(w * (0.08f + gx * 0.12f), h * (0.14f + gy * 0.18f), 2.1f, p)
                    }
                    // Comic ink border
                    p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Color.parseColor("#FFFACC15")
                    c.drawRect(2f, 2f, w - 2f, h - 2f, p)
                    p.style = Paint.Style.FILL
                }
                "manga" -> {
                    p.shader = null
                    p.color = Color.parseColor("#09090B")
                    c.drawRect(0f, 0f, w, h, p)
                    val rowH = (h - 8f) / 3f
                    val shifts = floatArrayOf(0f, -14f, -6f)
                    for (r in 0 until 3) {
                        val ry = 2f + r * (rowH + 2f)
                        var x = shifts[r]
                        var idx = 0
                        while (x < w + 24f) {
                            val pw = 24f + (idx % 2) * 10f
                            p.color = if ((idx + r) % 2 == 0) Color.parseColor("#FF27272A") else Color.parseColor("#FF3F3F46")
                            c.drawRect(x, ry, x + pw - 2f, ry + rowH, p)
                            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f; p.color = Color.parseColor("#AAE4E4E7")
                            c.drawRect(x, ry, x + pw - 2f, ry + rowH, p)
                            p.style = Paint.Style.FILL
                            // Diagonal ink slash accent
                            p.color = Color.parseColor("#55FAFAFA")
                            c.drawLine(x + 3f, ry + rowH - 3f, x + pw - 5f, ry + 3f, p)
                            x += pw
                            idx++
                        }
                    }
                }
                "cute" -> {
                    p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#3B1D5E"), Color.parseColor("#6D2856"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    // Soft pastel bubbles
                    p.color = Color.parseColor("#44F9A8D4")
                    c.drawCircle(w * 0.22f, h * 0.32f, h * 0.22f, p)
                    p.color = Color.parseColor("#44C4B5FD")
                    c.drawCircle(w * 0.78f, h * 0.65f, h * 0.26f, p)
                    // Hearts & sparkles
                    val hx = floatArrayOf(0.32f, 0.62f, 0.80f, 0.48f)
                    val hy = floatArrayOf(0.56f, 0.32f, 0.26f, 0.72f)
                    for (i in hx.indices) {
                        val x = w * hx[i]; val y = h * hy[i]; val r = 5.5f
                        p.color = if (i % 2 == 0) Color.parseColor("#FFF472B6") else Color.parseColor("#FFFCE7F3")
                        c.drawCircle(x - r * 0.45f, y - r * 0.25f, r * 0.52f, p)
                        c.drawCircle(x + r * 0.45f, y - r * 0.25f, r * 0.52f, p)
                        path.reset()
                        path.moveTo(x - r * 0.92f, y)
                        path.lineTo(x, y + r * 1.05f)
                        path.lineTo(x + r * 0.92f, y)
                        path.close()
                        c.drawPath(path, p)
                    }
                }
                "custom" -> {
                    p.shader = LinearGradient(0f, 0f, w, h,
                        intArrayOf(Color.parseColor("#FF0F172A"), Color.parseColor("#FF1D4ED8"), Color.parseColor("#FF9333EA")),
                        null, Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    p.color = Color.parseColor("#AAFFFFFF")
                    c.drawCircle(w * 0.25f, h * 0.35f, 3f, p)
                    c.drawCircle(w * 0.72f, h * 0.62f, 4f, p)
                    c.drawCircle(w * 0.52f, h * 0.28f, 2.5f, p)
                    p.color = Color.WHITE
                    p.textSize = h * 0.30f
                    p.textAlign = Paint.Align.CENTER
                    p.typeface = Typeface.DEFAULT_BOLD
                    c.drawText("12:30", w * 0.5f, h * 0.62f, p)
                    p.textAlign = Paint.Align.LEFT
                }
                "sakura" -> {
                    p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor("#24112B"), Color.parseColor("#4A1D3D"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    // Soft moon
                    p.color = Color.parseColor("#55FCE7F3")
                    c.drawCircle(w * 0.78f, h * 0.28f, h * 0.28f, p)
                    p.color = Color.parseColor("#DDFDF2F8")
                    c.drawCircle(w * 0.78f, h * 0.28f, h * 0.16f, p)
                    // Falling sakura petals
                    val px = floatArrayOf(0.14f, 0.28f, 0.42f, 0.56f, 0.68f, 0.85f, 0.22f, 0.50f, 0.62f)
                    val py = floatArrayOf(0.24f, 0.58f, 0.34f, 0.68f, 0.42f, 0.72f, 0.76f, 0.22f, 0.54f)
                    for (i in px.indices) {
                        c.save()
                        c.translate(w * px[i], h * py[i])
                        c.rotate((i * 37f) % 180f)
                        p.color = if (i % 2 == 0) Color.parseColor("#EEF9A8D4") else Color.parseColor("#DDFBCFE8")
                        c.drawOval(-6f, -3.2f, 6f, 3.2f, p)
                        c.restore()
                    }
                }
                else -> {
                    p.shader = LinearGradient(0f, 0f, w, h, Color.parseColor("#0B162E"), Color.parseColor("#050A14"), Shader.TileMode.CLAMP)
                    c.drawRect(0f, 0f, w, h, p)
                    p.shader = null
                    p.color = Color.parseColor("#883B82F6")
                    path.reset(); path.moveTo(0f, h); path.lineTo(0f, h * 0.55f)
                    path.cubicTo(w * 0.3f, h * 0.25f, w * 0.7f, h * 0.85f, w, h * 0.48f)
                    path.lineTo(w, h); path.close(); c.drawPath(path, p)
                    p.color = Color.parseColor("#7738BDF8")
                    path.reset(); path.moveTo(0f, h); path.lineTo(0f, h * 0.72f)
                    path.cubicTo(w * 0.35f, h * 0.48f, w * 0.65f, h * 0.92f, w, h * 0.64f)
                    path.lineTo(w, h); path.close(); c.drawPath(path, p)
                }
            }
        }
    }

    private val tabLabels = listOf(
        "beranda" to "Beranda",
        "library" to "Library",
        "settings" to "Settings",
        "profile" to "Profile"
    )

    init {
        buildChrome()
    }

    fun updateCatalog(newGames: List<XCloudGameItem>) {
        if (newGames.isNotEmpty()) {
            games = newGames
            if (rootView.visibility == View.VISIBLE && (activeTab == "beranda" || activeTab == "library")) {
                renderActiveTab(animate = false)
            }
        }
    }

    fun refreshCurrentTab() {
        updateNavStyles()
        renderActiveTab(animate = false)
    }

    fun show(initialTab: String = "beranda") {
        activeTab = initialTab
        updateNavStyles()
        renderActiveTab(animate = true)
        rootView.alpha = 0f
        rootView.visibility = View.VISIBLE
        rootView.animate().alpha(1f).setDuration(320L).setInterpolator(DecelerateInterpolator()).start()
    }

    fun hide() {
        hideScreenSaver(animate = false)
        topChromeBar?.alpha = 1f
        topChromeBar?.translationY = 0f
        rootView.visibility = View.GONE
    }

    private fun accentColorInt(): Int {
        val (_, hex, _) = callbacks.getProfileMeta()
        return try { Color.parseColor(hex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
    }

    private fun buildChrome() {
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(30), dp(18), dp(30), dp(18))
            clipChildren = false
            clipToPadding = false
        }
        mainShellView = shell

        // === TOP CONSOLE BAR ===
        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(2), dp(6), dp(10))
        }

        val brandCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val brandTitle = TextView(context).apply {
            text = "xCloud Suite"
            setTextColor(Color.WHITE)
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.02f
        }
        val brandSub = TextView(context).apply {
            text = "Native Console"
            setTextColor(Color.parseColor("#FF93A8C6"))
            textSize = 9.5f
        }
        brandCol.addView(brandTitle)
        brandCol.addView(brandSub)
        topBar.addView(brandCol)

        topBar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        // Segmented Floating Glass Nav Bar (Beranda | Library | Settings | Profile)
        val navDock = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#44091120"))
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#2EFFFFFF"))
            }
        }
        navPillMap.clear()
        for ((id, label) in tabLabels) {
            val pill = TextView(context).apply {
                text = label
                textSize = 11.5f
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(6), dp(14), dp(6))
                setOnClickListener {
                    if (activeTab != id) {
                        activeTab = id
                        updateNavStyles()
                        renderActiveTab(animate = true)
                    }
                }
            }
            navPillMap[id] = pill
            navDock.addView(pill)
        }
        topBar.addView(navDock)

        topBar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))

        // Mini Avatar Switcher on Top Right
        val miniAvatarWrap = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#330A1220"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#2AFFFFFF"))
            }
            setOnClickListener { callbacks.onOpenProfileGate() }
        }
        miniAvatarWrap.addView(miniAvatarHost, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(6) })
        val avName = TextView(context).apply {
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        miniAvatarNameTv = avName
        miniAvatarWrap.addView(avName, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        updateMiniProfilePill()
        topBar.addView(miniAvatarWrap)

        topChromeBar = topBar
        shell.addView(topBar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        // Main Tab Content Host
        shell.addView(contentHost, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))

        rootView.addView(shell, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val ssOv = FrameLayout(context).apply {
            visibility = View.GONE
            clipChildren = false
            clipToPadding = false
        }
        screenSaverOverlay = ssOv
        rootView.addView(ssOv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        updateNavStyles()
    }

    private fun updateMiniProfilePill() {
        val (pname, pcolor, ppath) = callbacks.getProfileMeta()
        miniAvatarHost.removeAllViews()
        val av = callbacks.buildAvatarView(pname, pcolor, ppath, 24, false)
        miniAvatarHost.addView(av, FrameLayout.LayoutParams(dp(24), dp(24)))
        miniAvatarNameTv?.text = pname
    }

    private fun updateNavStyles() {
        updateMiniProfilePill()
        val accent = accentColorInt()
        for ((id, pill) in navPillMap) {
            val active = (id == activeTab)
            pill.setTextColor(if (active) Color.WHITE else Color.parseColor("#FF9FB2CC"))
            pill.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            pill.background = if (active) {
                GradientDrawable().apply {
                    setColor(Color.argb(175, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    cornerRadius = dp(16).toFloat()
                }
            } else null
        }
    }

    private fun renderActiveTab(animate: Boolean) {
        if (activeTab == "settings") {
            activeSettingsScroll?.let { settingsScrollY = it.scrollY }
        }
        contentHost.removeAllViews()
        hideScreenSaver(animate = false)
        topChromeBar?.alpha = 1f
        topChromeBar?.translationY = 0f
        val view: View = when (activeTab) {
            "library" -> buildLibraryTab()
            "settings" -> buildSettingsTab()
            "profile" -> buildProfileTab()
            else -> buildBerandaTab()
        }
        contentHost.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        if (animate) {
            view.alpha = 0f
            view.translationY = dp(8).toFloat()
            view.animate().alpha(1f).translationY(0f).setDuration(200L).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    // =========================================================================
    // TAB 1: BERANDA (Hero Featured + xCloud Category Rails)
    // =========================================================================
    private var berandaSearchQuery: String = ""
    private var berandaShowAllList: Boolean = false
    private var berandaAllListLimit: Int = 30
    private val imageExecutor = java.util.concurrent.Executors.newFixedThreadPool(4)

    private fun buildBerandaTab(): View {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(4), dp(6), dp(12))
        }

        val auth = callbacks.getAuthState()
        val accent = accentColorInt()

        // Top compact Search Bar + status chip (menggantikan hero banner besar)
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#550B1426"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
        }
        val searchIcon = TextView(context).apply {
            text = "⌕"
            textSize = 18f
            setTextColor(Color.parseColor("#FFB9CFEA"))
            setPadding(dp(4), 0, dp(8), 0)
        }
        topRow.addView(searchIcon)

        val searchInput = EditText(context).apply {
            hint = "Cari game xCloud (Fortnite, Marvel Rivals, dll)..."
            setHintTextColor(Color.parseColor("#FF8098B8"))
            setTextColor(Color.WHITE)
            textSize = 13f
            setText(berandaSearchQuery)
            background = null
            maxLines = 1
            setPadding(0, dp(2), 0, dp(2))
        }
        topRow.addView(searchInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val statusChip = makeChip(
            if (auth.signedIn) "● ${auth.gamertag}" else "Login Xbox",
            if (auth.signedIn) "#3322C55E" else "#553B82F6",
            if (auth.signedIn) "#FF86EFAC" else "#FFDCEBFF"
        ).apply {
            setOnClickListener {
                if (!auth.signedIn) callbacks.onOpenWebLogin()
                else callbacks.onRefreshCatalog()
            }
        }
        topRow.addView(statusChip, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })

        val cfg = CustomThemeConfig.load(context)
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            isVerticalFadingEdgeEnabled = false
            setFadingEdgeLength(dp(18))
        }
        val contentContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(6), dp(2), dp(22))
        }

        // Subtle pull-down indicator (muncul hanya saat user menarik berat dari paling atas)
        val pullHint = TextView(context).apply {
            text = "↓ Tarik lagi untuk Screen Saver"
            setTextColor(Color.parseColor("#DDE2EEFF"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            visibility = View.GONE
            alpha = 0f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#55081120"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        contentContainer.addView(pullHint, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(6)
        })

        // Strict manual pull-down: ONLY triggers if gesture STARTED at scrollY == 0 & pulled straight DOWN >= 175dp
        if (cfg.screenSaverEnabled) {
            val triggerPx = dp(175).toFloat()
            val deadzonePx = dp(36).toFloat()
            var pullStartY = 0f
            var pullStartX = 0f
            var startedAtTop = false
            var pullingDown = false
            var currentPull = 0f
            scroll.setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        startedAtTop = (scroll.scrollY == 0)
                        pullStartY = ev.rawY
                        pullStartX = ev.rawX
                        pullingDown = false
                        currentPull = 0f
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        if (!startedAtTop || scroll.scrollY > 0) {
                            if (pullingDown) {
                                pullingDown = false
                                currentPull = 0f
                                pullHint.alpha = 0f
                                pullHint.visibility = View.GONE
                                contentContainer.translationY = 0f
                            }
                            startedAtTop = false
                        } else {
                            val dy = ev.rawY - pullStartY
                            val dx = kotlin.math.abs(ev.rawX - pullStartX)
                            if (dy > deadzonePx && dy > dx * 1.6f) {
                                pullingDown = true
                                currentPull = dy
                                val ratio = ((dy - deadzonePx) / triggerPx).coerceIn(0f, 1f)
                                pullHint.visibility = View.VISIBLE
                                pullHint.alpha = ratio
                                pullHint.text = if (ratio >= 1f) "Lepas untuk buka Screen Saver" else "↓ Tarik lebih berat untuk Screen Saver"
                                contentContainer.translationY = (dy - deadzonePx) * 0.16f
                            } else if (pullingDown && dy <= deadzonePx) {
                                currentPull = 0f
                                pullHint.alpha = 0f
                                pullHint.visibility = View.GONE
                                contentContainer.translationY = 0f
                            }
                        }
                    }
                    android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                        if (pullingDown) {
                            val shouldOpen = startedAtTop && scroll.scrollY == 0 && (currentPull - deadzonePx) >= triggerPx
                            pullHint.animate().alpha(0f).setDuration(150L).withEndAction {
                                pullHint.visibility = View.GONE
                            }.start()
                            contentContainer.animate().translationY(0f).setDuration(180L).start()
                            pullingDown = false
                            startedAtTop = false
                            currentPull = 0f
                            if (shouldOpen) {
                                showScreenSaverOverlay()
                                return@setOnTouchListener true
                            }
                        }
                        startedAtTop = false
                    }
                }
                false
            }
        }

        contentContainer.addView(topRow, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) })

        val railsCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        contentContainer.addView(railsCol, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        fun addRail(title: String, items: List<XCloudGameItem>) {
            if (items.isEmpty()) return
            val hdr = TextView(context).apply {
                text = "$title (${items.size})"
                setTextColor(Color.WHITE)
                textSize = 14.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(2), dp(8), dp(2), dp(7))
            }
            railsCol.addView(hdr)
            val hs = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
                setPadding(dp(4), dp(2), dp(8), dp(4))
                isHorizontalFadingEdgeEnabled = false
                setFadingEdgeLength(dp(18))
            }
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((idx, game) in items.take(14).withIndex()) {
                val card = buildGameCard(game, widthDp = 176, artHeightDp = 98)
                row.addView(card, LinearLayout.LayoutParams(
                    dp(176),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) leftMargin = dp(10) })
            }
            hs.addView(row)
            attachScrollReveal(hs)
            railsCol.addView(hs)
        }

        fun rebuildRails(query: String) {
            railsCol.removeAllViews()
            val q = normalizeSearchText(query)
            val all = if (games.isNotEmpty()) games else catalogClient.getCuratedFallbackCatalog()
            if (q.isNotEmpty()) {
                val hits = all.filter {
                    normalizeSearchText(it.title).contains(q) ||
                        normalizeSearchText(it.publisher).contains(q) ||
                        normalizeSearchText(it.category).contains(q) ||
                        normalizeSearchText(it.id).contains(q)
                }
                if (hits.isEmpty()) {
                    railsCol.addView(TextView(context).apply {
                        text = "Tidak ada game yang cocok dengan \"$query\""
                        setTextColor(Color.parseColor("#FF9FB4D2"))
                        textSize = 12.5f
                        setPadding(dp(4), dp(18), dp(4), dp(18))
                    })
                } else {
                    addRail("Hasil Pencarian", hits)
                }
                return
            }

            if (berandaShowAllList) {
                val backBtn = TextView(context).apply {
                    text = "← Kembali ke Beranda Kategori"
                    setTextColor(Color.WHITE)
                    textSize = 12.5f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(14), dp(9), dp(14), dp(9))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#332563EB"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.parseColor("#6660A5FA"))
                    }
                    setOnClickListener {
                        berandaShowAllList = false
                        berandaAllListLimit = 30
                        rebuildRails(berandaSearchQuery)
                        scroll.scrollTo(0, 0)
                    }
                }
                railsCol.addView(backBtn, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4); bottomMargin = dp(10) })

                val sorted = all.sortedBy { it.title.lowercase(Locale.ROOT) }
                val hdr = TextView(context).apply {
                    text = "Semua Game xCloud (A–Z) • Menampilkan ${minOf(berandaAllListLimit, sorted.size)} dari ${sorted.size}"
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(dp(2), dp(2), dp(2), dp(8))
                }
                railsCol.addView(hdr)

                for (game in sorted.take(berandaAllListLimit)) {
                    val rowCard = buildGameListRow(game)
                    railsCol.addView(rowCard, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) })
                }

                if (berandaAllListLimit < sorted.size) {
                    scroll.post { runRevealPass(scroll) }
                    val rem = sorted.size - berandaAllListLimit
                    val step = minOf(30, rem)
                    val moreBtn = TextView(context).apply {
                        text = "Muat Lebih Banyak (+$step) • Sisa $rem game"
                        setTextColor(Color.WHITE)
                        textSize = 12f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        setPadding(dp(16), dp(11), dp(16), dp(11))
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#332563EB"))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(1), Color.parseColor("#6660A5FA"))
                        }
                        setOnClickListener {
                            berandaAllListLimit += 30
                            rebuildRails(berandaSearchQuery)
                        }
                    }
                    railsCol.addView(moreBtn, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(4); bottomMargin = dp(10) })
                }
                return
            }

            val freeList = all.filter { it.category.equals("Gratis", true) || it.badge.contains("FREE", true) }
            val ownedList = all.filter { it.isOwned || it.badge.contains("MILIKMU", true) || it.badge.contains("BYOG", true) }
            val actionList = all.filter { it.category.equals("Aksi & Shooter", true) }
            val rpgList = all.filter { it.category.equals("RPG & Petualangan", true) }
            val sportList = all.filter { it.category.equals("Balapan & Olahraga", true) }
            val casualList = all.filter { it.category.equals("Santai & Simulasi", true) }
            val popList = all.filter { it.category.equals("Populer", true) }

            addRail("Gratis • Free to Play", freeList)
            addRail("Milikmu • Stream Your Own Game", ownedList)
            addRail("Aksi & Shooter", actionList)
            addRail("RPG & Petualangan", rpgList)
            addRail("Balapan & Olahraga", sportList)
            addRail("Santai & Simulasi", casualList)
            addRail("Populer di Cloud", popList)

            scroll.post { runRevealPass(scroll) }
            val allBtn = TextView(context).apply {
                text = "Lihat Semua Game (${all.size}) • List A–Z"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(14), dp(18), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#442563EB"))
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.parseColor("#8860A5FA"))
                }
                setOnClickListener {
                    berandaShowAllList = true
                    berandaAllListLimit = 30
                    rebuildRails(berandaSearchQuery)
                    scroll.scrollTo(0, 0)
                }
            }
            railsCol.addView(allBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14); bottomMargin = dp(8) })
        }

        rebuildRails(berandaSearchQuery)
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                berandaSearchQuery = s?.toString().orEmpty()
                berandaSearchRunnable?.let { uiHandler.removeCallbacks(it) }
                val r = Runnable { rebuildRails(berandaSearchQuery) }
                berandaSearchRunnable = r
                uiHandler.postDelayed(r, 180L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        scroll.addView(contentContainer)
        attachScrollReveal(scroll)
        col.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        return col
    }

    // =========================================================================
    // TAB 2: LIBRARY (Live Search + Category Chips + Grid)
    // =========================================================================
    private fun buildLibraryTab(): View {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), 0)
        }

        val searchInput = EditText(context).apply {
            hint = "Cari game di katalog xCloud..."
            setText(searchQuery)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#FF889BB5"))
            textSize = 13f
            setSingleLine(true)
            maxLines = 1
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#440B1426"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
        }
        wrap.addView(searchInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(8) })

        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val gridScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val gridContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(16))
        }

        var currentFilteredCount = 0
        var isAppendingPage = false

        fun filterLibraryGames(): List<XCloudGameItem> {
            val q = normalizeSearchText(searchQuery)
            val all = if (games.isNotEmpty()) games else catalogClient.getCuratedFallbackCatalog()
            val ownedOnly = all.filter { g ->
                g.isOwned ||
                    g.badge.contains("MILIKMU", true) ||
                    g.badge.contains("BYOG", true) ||
                    g.category.equals("Milikmu", true)
            }
            return ownedOnly.filter { g ->
                val catOk = when {
                    selectedCategory == "Semua" || selectedCategory.equals("Milikmu", true) -> true
                    else -> g.category.equals(selectedCategory, ignoreCase = true)
                }
                val qOk = q.isEmpty() ||
                    normalizeSearchText(g.title).contains(q) ||
                    normalizeSearchText(g.publisher).contains(q) ||
                    normalizeSearchText(g.category).contains(q) ||
                    normalizeSearchText(g.id).contains(q)
                catOk && qOk
            }
        }

        fun rebuildGrid(resetPage: Boolean = true) {
            if (resetPage) libraryVisibleLimit = libraryPageStep
            gridContainer.removeAllViews()
            val filtered = filterLibraryGames()
            currentFilteredCount = filtered.size
            if (filtered.isEmpty()) {
                val empty = TextView(context).apply {
                    text = "Belum ada game yang dimiliki (Stream Your Own Game) ditemukan.\nLogin Xbox & Refresh Katalog, atau buka Beranda → Lihat Semua Game."
                    setTextColor(Color.parseColor("#FF9FB2CC"))
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(28), 0, dp(28))
                }
                gridContainer.addView(empty)
                return
            }

            val countInfo = TextView(context).apply {
                val shown = minOf(libraryVisibleLimit, filtered.size)
                text = "Menampilkan $shown dari ${filtered.size} game"
                setTextColor(Color.parseColor("#FF93A8C6"))
                textSize = 11f
                setPadding(dp(2), 0, dp(2), dp(6))
            }
            gridContainer.addView(countInfo)

            val pageItems = filtered.take(libraryVisibleLimit)
            val cols = 4
            var idx = 0
            while (idx < pageItems.size) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (c in 0 until cols) {
                    if (idx < pageItems.size) {
                        val card = buildGameCard(pageItems[idx], 0, 88)
                        row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (c > 0) leftMargin = dp(10)
                        })
                        idx++
                    } else {
                        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply {
                            if (c > 0) leftMargin = dp(10)
                        })
                    }
                }
                gridContainer.addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) })
            }

            gridScroll.post { runRevealPass(gridScroll) }
            if (libraryVisibleLimit < filtered.size) {
                val rem = filtered.size - libraryVisibleLimit
                val loadStep = minOf(libraryPageStep, rem)
                val moreBtn = TextView(context).apply {
                    text = "Muat Lebih Banyak (+$loadStep) • Sisa $rem game"
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(16), dp(11), dp(16), dp(11))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#332563EB"))
                        cornerRadius = dp(14).toFloat()
                        setStroke(dp(1), Color.parseColor("#6660A5FA"))
                    }
                    setOnClickListener {
                        libraryVisibleLimit += libraryPageStep
                        rebuildGrid(resetPage = false)
                    }
                }
                gridContainer.addView(moreBtn, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4); bottomMargin = dp(8) })
            }
        }

        val accent = accentColorInt()
        for ((i, cat) in XboxCatalogClient.CATEGORIES.withIndex()) {
            val active = (cat == selectedCategory)
            val chip = TextView(context).apply {
                text = cat
                textSize = 11.5f
                setTextColor(if (active) Color.WHITE else Color.parseColor("#FF9FB2CC"))
                typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply {
                    setColor(if (active) Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.parseColor("#330B1426"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor(if (active) "#88FFFFFF" else "#22FFFFFF"))
                }
                setOnClickListener {
                    selectedCategory = cat
                    libraryVisibleLimit = libraryPageStep
                    renderActiveTab(animate = false)
                }
            }
            chipRow.addView(chip, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) leftMargin = dp(8) })
        }
        chipScroll.addView(chipRow)
        wrap.addView(chipScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) })

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                librarySearchRunnable?.let { uiHandler.removeCallbacks(it) }
                val r = Runnable { rebuildGrid(resetPage = true) }
                librarySearchRunnable = r
                uiHandler.postDelayed(r, 180L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        rebuildGrid(resetPage = true)
        gridScroll.addView(gridContainer)
        attachScrollReveal(gridScroll)
        gridScroll.viewTreeObserver.addOnScrollChangedListener {
            if (!isAppendingPage && libraryVisibleLimit < currentFilteredCount) {
                val child = gridScroll.getChildAt(0) ?: return@addOnScrollChangedListener
                val diff = child.bottom - (gridScroll.height + gridScroll.scrollY)
                if (diff <= dp(220)) {
                    isAppendingPage = true
                    libraryVisibleLimit += libraryPageStep
                    rebuildGrid(resetPage = false)
                    gridScroll.post { isAppendingPage = false }
                }
            }
        }
        wrap.addView(gridScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        return wrap
    }

    // =========================================================================
    // TAB 3: SETTINGS (xCloud Suite Full Feature Integration)
    // =========================================================================
    private fun buildSettingsTab(): View {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            isVerticalFadingEdgeEnabled = false
            setFadingEdgeLength(dp(16))
        }
        activeSettingsScroll = scroll
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(20))
        }

        val currentRegionIp = callbacks.getSavedRegionIp()
        val currentUa = callbacks.getSavedUaMode()

        val curSet = callbacks.getStreamSettings()
        val accentClr = accentColorInt()

        // Group 0: Tema Tampilan (Live Preview — 10 Tema + Studio Kustom)
        col.addView(buildSectionCard("Tema Tampilan (Live Preview • 10 Tema + Kustom)") {
            val studioBtn = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(Color.parseColor("#552563EB"), Color.parseColor("#559333EA"))
                ).apply {
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor("#88A78BFA"))
                }
                setOnClickListener { callbacks.onOpenCustomThemeStudio() }
            }
            val studioTxt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            studioTxt.addView(TextView(context).apply {
                text = "✦  Buat Tema Sendiri (WIP)"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
            })
            studioTxt.addView(TextView(context).apply {
                text = "16 Jam • 16 Posisi • Multi-Partikel (16) • Multi-Efek (16) • BG GIF/Foto + Crop"
                setTextColor(Color.parseColor("#FFDCEBFF"))
                textSize = 10.5f
                setPadding(0, dp(2), 0, 0)
            })
            studioBtn.addView(studioTxt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            studioBtn.addView(TextView(context).apply {
                text = "Buka ›"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#44FFFFFF"))
                    cornerRadius = dp(999).toFloat()
                }
            })
            addView(studioBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })

            val curCustom = CustomThemeConfig.load(context)
            val ssRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#240B1426"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor(if (curCustom.screenSaverEnabled) "#6660A5FA" else "#28FFFFFF"))
                }
                setOnClickListener {
                    val next = curCustom.copy(screenSaverEnabled = !curCustom.screenSaverEnabled)
                    CustomThemeConfig.save(context, next)
                    settingsScrollY = scroll.scrollY
                    renderActiveTab(animate = false)
                }
            }
            val ssTxt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            ssTxt.addView(TextView(context).apply {
                text = "Screen Saver (WIP)"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
            })
            ssTxt.addView(TextView(context).apply {
                text = if (curCustom.screenSaverEnabled) "Aktif — tarik agak berat di paling atas Beranda untuk membuka" else "Nonaktif — tarik bawah di Beranda tidak membuka Screen Saver"
                setTextColor(Color.parseColor("#FF9FB4D2"))
                textSize = 10f
            })
            ssRow.addView(ssTxt, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            ssRow.addView(TextView(context).apply {
                text = if (curCustom.screenSaverEnabled) "AKTIF" else "MATI"
                setTextColor(Color.WHITE)
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(5), dp(12), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(if (curCustom.screenSaverEnabled) "#FF2563EB" else "#44FFFFFF"))
                    cornerRadius = dp(999).toFloat()
                }
            })
            addView(ssRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })

            val themes = listOf(
                Triple("aurora", "Aurora Fluid", "Gelombang aurora + partikel"),
                Triple("cybergrid", "Cyber Grid 3D", "Grid neon perspektif synth"),
                Triple("starfield", "Deep Warp", "Bintang warp 3D luar angkasa"),
                Triple("ember", "Crimson Ember", "Bara vulkanik menyala"),
                Triple("pixel", "Retro Pixel", "Langit & awan 8-bit kotak"),
                Triple("comic", "Pop Comic", "Sunburst & halftone pop-art"),
                Triple("manga", "Manga 3-Row", "CSM • Vagabond • Berserk"),
                Triple("cute", "Pastel Cute", "Hati & gelembung pastel"),
                Triple("sakura", "Sakura Breeze", "Kelopak sakura malam bulan"),
                Triple("custom", "Tema Kustom (WIP)", "BG GIF/Foto + 64 preset")
            )
            var idx = 0
            while (idx < themes.size) {
                val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                for (c in 0 until 3) {
                    if (idx >= themes.size) {
                        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply { if (c > 0) leftMargin = dp(8) })
                        continue
                    }
                    val (tid, tname, tdesc) = themes[idx]
                    val active = (curSet.appTheme == tid)
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(8), dp(8), dp(8), dp(10))
                        background = GradientDrawable().apply {
                            setColor(if (active) Color.parseColor("#442563EB") else Color.parseColor("#240B1426"))
                            cornerRadius = dp(14).toFloat()
                            setStroke(dp(if (active) 2 else 1), Color.parseColor(if (active) "#FF60A5FA" else "#28FFFFFF"))
                        }
                        setOnClickListener {
                            callbacks.updateStreamSettings(curSet.copy(appTheme = tid))
                            renderActiveTab(animate = false)
                        }
                    }
                    val prevBox = FrameLayout(context).apply {
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, outline: Outline) {
                                outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                            }
                        }
                        clipToOutline = true
                    }
                    prevBox.addView(buildThemeMiniPreview(tid), FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ))
                    if (active) {
                        prevBox.addView(TextView(context).apply {
                            text = "AKTIF"
                            setTextColor(Color.WHITE)
                            textSize = 9f
                            typeface = Typeface.DEFAULT_BOLD
                            setPadding(dp(7), dp(2), dp(7), dp(2))
                            background = GradientDrawable().apply {
                                setColor(Color.parseColor("#CC2563EB"))
                                cornerRadius = dp(6).toFloat()
                            }
                        }, FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.END
                        ).apply { topMargin = dp(6); rightMargin = dp(6) })
                    }
                    card.addView(prevBox, LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(68)
                    ))
                    card.addView(TextView(context).apply {
                        text = tname
                        setTextColor(Color.WHITE)
                        textSize = 12.5f
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(dp(2), dp(7), dp(2), 0)
                    })
                    card.addView(TextView(context).apply {
                        text = tdesc
                        setTextColor(Color.parseColor("#FF9FB4D2"))
                        textSize = 10.5f
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(dp(2), dp(1), dp(2), 0)
                    })
                    row.addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (c > 0) leftMargin = dp(10)
                    })
                    idx++
                }
                addView(row, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) })
            }
        })

        // Group 1: Region Bypass & Server Streaming (Clickable Smooth Bottom Drawers)
        col.addView(buildSectionCard("Jaringan & Lokasi Streaming") {
            val regions = listOf(
                Triple("", "Auto (Default)", "Gunakan IP asli tanpa bypass"),
                Triple("104.244.42.1", "United States (US)", "X-Forwarded-For: 104.244.42.1"),
                Triple("103.5.140.1", "Japan (JP)", "X-Forwarded-For: 103.5.140.1"),
                Triple("211.233.1.1", "South Korea (KR)", "X-Forwarded-For: 211.233.1.1"),
                Triple("103.21.244.1", "Singapore (SG)", "X-Forwarded-For: 103.21.244.1"),
                Triple("85.214.132.117", "Germany (DE)", "X-Forwarded-For: 85.214.132.117"),
                Triple("177.67.82.1", "Brazil (BR)", "X-Forwarded-For: 177.67.82.1")
            )
            val activeRegLbl = regions.firstOrNull { it.first == currentRegionIp }?.second ?: "Custom"
            addView(buildDrawerTriggerRow(
                "Region Bypass (X-Forwarded-For)",
                "Klik untuk membuka daftar wilayah bypass login & xCloud",
                activeRegLbl
            ) {
                openSelectionDrawer(
                    "Pilih Region Bypass",
                    "Header X-Forwarded-For saat autentikasi & sesi",
                    regions,
                    currentRegionIp
                ) { ip, label ->
                    callbacks.onSelectRegion(label, ip)
                    renderActiveTab(animate = false)
                }
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })

            val servers = listOf(
                Triple("", "Auto (Default)", "Ikuti server terdekat dari akun Xbox"),
                Triple("sia", "South India (sia)", "sia.core.gssv-play-prod.xboxlive.com"),
                Triple("ckr", "Korea Central (ckr)", "ckr.core.gssv-play-prod.xboxlive.com"),
                Triple("ejp", "Japan East (ejp)", "ejp.core.gssv-play-prod.xboxlive.com"),
                Triple("eau", "Australia East (eau)", "eau.core.gssv-play-prod.xboxlive.com"),
                Triple("seau", "Australia SE (seau)", "seau.core.gssv-play-prod.xboxlive.com"),
                Triple("weu", "West Europe (weu)", "weu.core.gssv-play-prod.xboxlive.com"),
                Triple("uks", "UK South (uks)", "uks.core.gssv-play-prod.xboxlive.com"),
                Triple("eus", "East US (eus)", "eus.core.gssv-play-prod.xboxlive.com"),
                Triple("eus2", "East US 2 (eus2)", "eus2.core.gssv-play-prod.xboxlive.com"),
                Triple("wus", "West US (wus)", "wus.core.gssv-play-prod.xboxlive.com"),
                Triple("wus2", "West US 2 (wus2)", "wus2.core.gssv-play-prod.xboxlive.com"),
                Triple("ncus", "North Central US (ncus)", "ncus.core.gssv-play-prod.xboxlive.com"),
                Triple("scus", "South Central US (scus)", "scus.core.gssv-play-prod.xboxlive.com"),
                Triple("brs", "Brazil South (brs)", "brs.core.gssv-play-prod.xboxlive.com"),
                Triple("mxc", "Mexico Central (mxc)", "mxc.core.gssv-play-prod.xboxlive.com")
            )
            val activeSrvLbl = servers.firstOrNull { it.first == curSet.serverHostOverride }?.second ?: curSet.serverHostOverride
            addView(buildDrawerTriggerRow(
                "Server Streaming (Data Center)",
                "Klik untuk memilih server datacenter xCloud",
                activeSrvLbl
            ) {
                openSelectionDrawer(
                    "Pilih Server Streaming",
                    "Datacenter resmi Microsoft GSSV",
                    servers,
                    curSet.serverHostOverride
                ) { code, _ ->
                    callbacks.updateStreamSettings(curSet.copy(serverHostOverride = code))
                    renderActiveTab(animate = false)
                }
            })
        })

        fun addChipRow(parent: LinearLayout, title: String, options: List<Pair<String, String>>, activeVal: String, onPick: (String) -> Unit) {
            val lbl = TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#FFBFD4F2"))
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(6), 0, dp(5))
            }
            parent.addView(lbl)
            val hs = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val r = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for ((i, opt) in options.withIndex()) {
                val (value, label) = opt
                val active = value == activeVal
                val pill = TextView(context).apply {
                    text = label
                    textSize = 11.5f
                    setTextColor(if (active) Color.WHITE else Color.parseColor("#FFBDD0E8"))
                    typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setPadding(dp(13), dp(7), dp(13), dp(7))
                    background = GradientDrawable().apply {
                        setColor(if (active) Color.argb(180, Color.red(accentClr), Color.green(accentClr), Color.blue(accentClr)) else Color.parseColor("#18FFFFFF"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.parseColor(if (active) "#99FFFFFF" else "#26FFFFFF"))
                    }
                    setOnClickListener {
                        onPick(value)
                        renderActiveTab(animate = false)
                    }
                }
                r.addView(pill, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (i > 0) leftMargin = dp(8) })
            }
            hs.addView(r)
            parent.addView(hs)
        }

        // Group 2: Spoof Engine (Tizen HQ Native)
        // Group: Upscaling Engine & Sharpening Control Bar (GPU Shader)
        col.addView(buildSectionCard("Upscaling Engine & Sharpening (GPU Live)") {
            addView(TextView(context).apply {
                text = "Engine Upscaling"
                setTextColor(Color.parseColor("#FFD2E2F8"))
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(6))
            })
            val curEng = StreamEnhanceGlDrawer.normalizeEngine(curSet.upscaleMode)
            val engBtns = mutableMapOf<String, TextView>()
            val engScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val uRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val engines = listOf(
                "off" to "Native",
                "cas" to "FidelityFX CAS",
                "rcas" to "FSR / RCAS",
                "bicubic" to "Bicubic Smooth",
                "anime4k" to "Anime4K-Lite"
            )
            fun styleEngBtn(tv: TextView, active: Boolean) {
                tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#FF9FB4D2"))
                tv.background = GradientDrawable().apply {
                    setColor(if (active) accentClr else Color.parseColor("#22FFFFFF"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor(if (active) "#99FFFFFF" else "#24FFFFFF"))
                }
            }
            for ((idxU, pair) in engines.withIndex()) {
                val (eid, elabel) = pair
                val tv = TextView(context).apply {
                    text = elabel
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    setOnClickListener {
                        val latest = callbacks.getStreamSettings()
                        val next = latest.copy(upscaleMode = eid)
                        callbacks.updateStreamSettings(next)
                        for ((k, btn) in engBtns) styleEngBtn(btn, k == eid)
                    }
                }
                styleEngBtn(tv, curEng == eid)
                engBtns[eid] = tv
                uRow.addView(tv, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idxU > 0) leftMargin = dp(7) })
            }
            engScroll.addView(uRow)
            addView(engScroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) })

            val sHdr = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), 0, dp(2), dp(2))
            }
            sHdr.addView(TextView(context).apply {
                text = "Sharpening"
                setTextColor(Color.parseColor("#FFD2E2F8"))
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val sValTv = TextView(context).apply {
                text = "${curSet.sharpnessPercent}%"
                setTextColor(Color.parseColor("#FF7DD3FC"))
                textSize = 12f
                typeface = Typeface.MONOSPACE
            }
            sHdr.addView(sValTv)
            addView(sHdr)

            val sharpSeek = SeekBar(context).apply {
                max = 100
                progress = curSet.sharpnessPercent.coerceIn(0, 100)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        sValTv.text = "$progress%"
                        if (fromUser) {
                            StreamEnhanceGlDrawer.applySettings(
                                callbacks.getStreamSettings().upscaleMode,
                                progress
                            )
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        val latest = callbacks.getStreamSettings()
                        callbacks.updateStreamSettings(latest.copy(sharpnessPercent = progress))
                    }
                })
            }
            addView(sharpSeek, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })

            val rfHdr = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            rfHdr.addView(TextView(context).apply {
                text = "Record FPS (Native MP4)"
                setTextColor(Color.parseColor("#FFD2E2F8"))
                textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val rfVal = TextView(context).apply {
                text = "${curSet.recordFps} FPS"
                setTextColor(Color.parseColor("#FF7DD3FC"))
                textSize = 11.5f; typeface = Typeface.MONOSPACE
            }
            rfHdr.addView(rfVal)
            addView(rfHdr)
            addView(SeekBar(context).apply {
                max = 30
                progress = (curSet.recordFps - 30).coerceIn(0, 30)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        rfVal.text = "${30 + p} FPS"
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        val latest = callbacks.getStreamSettings()
                        callbacks.updateStreamSettings(latest.copy(recordFps = 30 + progress))
                    }
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

            val rbHdr = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            rbHdr.addView(TextView(context).apply {
                text = "Record Bitrate (Native MP4)"
                setTextColor(Color.parseColor("#FFD2E2F8"))
                textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val rbVal = TextView(context).apply {
                text = "${curSet.recordBitrateMbps} Mbps"
                setTextColor(Color.parseColor("#FF7DD3FC"))
                textSize = 11.5f; typeface = Typeface.MONOSPACE
            }
            rbHdr.addView(rbVal)
            addView(rbHdr)
            addView(SeekBar(context).apply {
                max = 21
                progress = (curSet.recordBitrateMbps - 4).coerceIn(0, 21)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        rbVal.text = "${4 + p} Mbps"
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        val latest = callbacks.getStreamSettings()
                        callbacks.updateStreamSettings(latest.copy(recordBitrateMbps = 4 + progress))
                    }
                })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        })

        col.addView(buildSectionCard("Spoof Perangkat & Kualitas Native (Aktif Langsung)") {
            addChipRow(
                this,
                "Profil Spoof (X-MS-Device-Info + osName + User-Agent)",
                listOf(
                    "tizen" to "Tizen 8.0 HQ",
                    "tizen7" to "Tizen 7.0 HQ",
                    "samsung_hub_2022" to "Samsung Hub 2022",
                    "xbox_one" to "Xbox One",
                    "edge" to "Edge Desktop",
                    "android" to "Android Mobile"
                ),
                curSet.spoofMode
            ) { mode ->
                callbacks.onSelectUaMode(mode)
                callbacks.updateStreamSettings(curSet.copy(spoofMode = mode))
            }

            addChipRow(
                this,
                "Target Resolusi",
                listOf("720p" to "720p", "1080p" to "1080p HQ", "1440p" to "1440p HQ"),
                curSet.targetResolution
            ) { res -> callbacks.updateStreamSettings(curSet.copy(targetResolution = res)) }

            addChipRow(
                this,
                "Prioritas Codec SDP",
                listOf("auto" to "Auto", "h264" to "H.264", "vp9" to "VP9", "av1" to "AV1"),
                curSet.codec
            ) { c -> callbacks.updateStreamSettings(curSet.copy(codec = c)) }

            addChipRow(
                this,
                "Batas Bitrate Maksimal (SDP b=AS & x-google-max-bitrate)",
                listOf("8" to "8 Mbps", "12" to "12 Mbps", "15" to "15 Mbps", "20" to "20 Mbps HQ", "25" to "25 Mbps MAX"),
                curSet.maxBitrateMbps.toString()
            ) { b -> callbacks.updateStreamSettings(curSet.copy(maxBitrateMbps = b.toIntOrNull() ?: 20)) }

            addChipRow(
                this,
                "Rasio Layar & Filter Visual",
                listOf("fit" to "16:9 Fit", "fill" to "Full Fill", "stretch" to "Stretch"),
                curSet.aspectMode
            ) { a -> callbacks.updateStreamSettings(curSet.copy(aspectMode = a)) }

            addChipRow(
                this,
                "Preset Warna / Clarity",
                listOf("normal" to "Normal", "clarity" to "Clarity", "night" to "Night", "vibrant" to "Vibrant"),
                curSet.colorPreset
            ) { p -> callbacks.updateStreamSettings(curSet.copy(colorPreset = p)) }

            val toggleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            fun mkToggle(label: String, on: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
                text = "$label: ${if (on) "ON" else "OFF"}"
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    setColor(if (on) Color.parseColor("#3B22C55E") else Color.parseColor("#18FFFFFF"))
                    cornerRadius = dp(11).toFloat()
                    setStroke(dp(1), Color.parseColor(if (on) "#AA22C55E" else "#33FFFFFF"))
                }
                setOnClickListener {
                    onClick()
                    renderActiveTab(animate = false)
                }
            }
            toggleRow.addView(mkToggle("Touch", curSet.touchEnabled) {
                callbacks.updateStreamSettings(curSet.copy(touchEnabled = !curSet.touchEnabled))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            toggleRow.addView(mkToggle("Stats HUD", curSet.showStatsHud) {
                callbacks.updateStreamSettings(curSet.copy(showStatsHud = !curSet.showStatsHud))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            toggleRow.addView(mkToggle("Getar", curSet.hapticEnabled) {
                callbacks.updateStreamSettings(curSet.copy(hapticEnabled = !curSet.hapticEnabled))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(8) })
            addView(toggleRow)

            val note = TextView(context).apply {
                text = "Aktif saat ini: ${curSet.spoofBadge()} • Semua fitur ini diterapkan langsung di Native WebRTC Engine tanpa WebView."
                setTextColor(Color.parseColor("#FF93A8C6"))
                textSize = 10.5f
                setPadding(0, dp(8), 0, 0)
            }
            addView(note)
        })

        // Group 3: Quick Actions & Tools
        col.addView(buildSectionCard("Alat & Integrasi xCloud Suite") {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val tools = listOf(
                Triple("Login via Link Code", "#248B5CF6") { callbacks.onOpenLinkCodeLogin() },
                Triple("Cookie Login / Editor", "#2422C55E") { callbacks.onOpenCookieEditor() },
                Triple("Login via WebView", "#243B82F6") { callbacks.onOpenWebLogin() },
                Triple("Refresh Katalog", "#20FFFFFF") { callbacks.onRefreshCatalog() },
                Triple("Buka WebView Penuh", "#20FFFFFF") { callbacks.onOpenFullWebView() },
                Triple("Log Debug", "#24F59E0B") { callbacks.onOpenDebugLogs() }
            )
            for ((i, item) in tools.withIndex()) {
                val (label, bgHex, action) = item
                val btn = TextView(context).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor(bgHex))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                    }
                    setOnClickListener { action() }
                }
                row.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) leftMargin = dp(8)
                })
            }
            addView(row)
        })

        scroll.addView(col)
        if (settingsScrollY > 0) {
            val restoreY = settingsScrollY
            scroll.post { scroll.scrollTo(0, restoreY) }
        }
        return scroll
    }

    // =========================================================================
    // TAB 4: PROFILE (Active Profile + Xbox Auth Status + Switch/Manage + Credit)
    // =========================================================================
    private fun buildProfileTab(): View {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            isVerticalFadingEdgeEnabled = false
            setFadingEdgeLength(dp(16))
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(20))
        }

        val (pname, pcolor, ppath) = callbacks.getProfileMeta()
        val auth = callbacks.getAuthState()
        val buildTok = callbacks.getProfileBuild()

        // Active Profile Hero Card
        col.addView(buildSectionCard("Profil Aktif") {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val av = callbacks.buildAvatarView(pname, pcolor, ppath, 68, true)
            row.addView(av, LinearLayout.LayoutParams(dp(68), dp(68)).apply { rightMargin = dp(16) })

            val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val nameTv = TextView(context).apply {
                text = pname
                setTextColor(Color.WHITE)
                textSize = 20f
                typeface = Typeface.DEFAULT_BOLD
            }
            val subTv = TextView(context).apply {
                text = "Client Build: $buildTok • Isolasi Chromium Aktif"
                setTextColor(Color.parseColor("#FFA9BBD4"))
                textSize = 11.5f
                setPadding(0, dp(2), 0, dp(8))
            }
            info.addView(nameTv)
            info.addView(subTv)

            val btns = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val btnManage = TextView(context).apply {
                text = "Kelola Profil"
                setTextColor(Color.parseColor("#FF0A101D"))
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { callbacks.onOpenManageActiveProfile() }
            }
            btns.addView(btnManage)

            val btnSwitch = TextView(context).apply {
                text = "Ganti Profil"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#24FFFFFF"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
                setOnClickListener { callbacks.onOpenProfileGate() }
            }
            btns.addView(btnSwitch, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })
            info.addView(btns)
            row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(row)
        })

        // Xbox Account / GSSV Auth Diagnostics Card
        col.addView(buildSectionCard("Akun Xbox & Token Native (GSSV)") {
            val status = TextView(context).apply {
                text = if (auth.signedIn) {
                    "Status: Terhubung (${auth.gamertag})\nOffering: ${auth.offeringId} • Region: ${auth.activeRegion.ifBlank { "Default" }}\nXUID: ${auth.xuid.ifBlank { "-" }}"
                } else {
                    "Status: ${auth.statusText}\nLogin via WebView OAuth untuk menukar token XBL → XSTS → GSSV secara native."
                }
                setTextColor(Color.parseColor(if (auth.signedIn) "#FFBBF7D0" else "#FFC5D4E8"))
                textSize = 12f
                setPadding(0, 0, 0, dp(10))
            }
            addView(status)

            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val linkCodeBtn = TextView(context).apply {
                text = "Login via Link Code"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF7C3AED"))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { callbacks.onOpenLinkCodeLogin() }
            }
            row.addView(linkCodeBtn)

            val loginBtn = TextView(context).apply {
                text = if (auth.signedIn) "Refresh WebView" else "Login WebView"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF2563EB"))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { callbacks.onOpenWebLogin() }
            }
            row.addView(loginBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })

            val refreshTokBtn = TextView(context).apply {
                text = "↻ Refresh Token"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#240EA5E9"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor("#5538BDF8"))
                }
                setOnClickListener { callbacks.onManualRefreshToken() }
            }
            row.addView(refreshTokBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })

            val cookieBtn = TextView(context).apply {
                text = "Cookie Login"
                setTextColor(Color.WHITE)
                textSize = 12f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2422C55E"))
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), Color.parseColor("#4422C55E"))
                }
                setOnClickListener { callbacks.onOpenCookieEditor() }
            }
            row.addView(cookieBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })

            if (auth.signedIn) {
                val outBtn = TextView(context).apply {
                    text = "Sign Out"
                    setTextColor(Color.parseColor("#FFFCA5A5"))
                    textSize = 12f
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#24EF4444"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.parseColor("#44EF4444"))
                    }
                    setOnClickListener { callbacks.onSignOutXbox() }
                }
                row.addView(outBtn, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = dp(8) })
            }
            addView(row)
        })

        // Realtime GitHub Developer Card (https://github.com/Shereneeeee)
        col.addView(buildSectionCard("Developer • GitHub Realtime") {
            val ghRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val ghAvatarIv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#24FFFFFF"))
                }
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: Outline) {
                        outline.setOval(0, 0, v.width, v.height)
                    }
                }
            }
            ghRow.addView(ghAvatarIv, LinearLayout.LayoutParams(dp(58), dp(58)))

            val ghMetaCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
            }
            val ghNameTv = TextView(context).apply {
                text = "Shereneeeee"
                setTextColor(Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
            }
            val ghBioTv = TextView(context).apply {
                text = "Memuat profil GitHub..."
                setTextColor(Color.parseColor("#FFAEC4E0"))
                textSize = 11.5f
                maxLines = 2
            }
            val ghStatsTv = TextView(context).apply {
                text = "Repos: --  •  Followers: --  •  Following: --"
                setTextColor(Color.parseColor("#FF7DD3FC"))
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, 0)
            }
            val ghSubTv = TextView(context).apply {
                text = "xCloud Suite Blood v${callbacks.getAppVersion()} • github.com/Shereneeeee"
                setTextColor(Color.parseColor("#FF7E96B8"))
                textSize = 10f
                setPadding(0, dp(2), 0, 0)
            }
            ghMetaCol.addView(ghNameTv)
            ghMetaCol.addView(ghBioTv)
            ghMetaCol.addView(ghStatsTv)
            ghMetaCol.addView(ghSubTv)
            ghRow.addView(ghMetaCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(ghRow)

            val ghBtnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            val syncBtn = TextView(context).apply {
                text = "↻ Sync GitHub"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2A3B82F6"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#553B82F6"))
                }
            }
            val openBtn = TextView(context).apply {
                text = "Buka GitHub ↗"
                setTextColor(Color.WHITE)
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(7), dp(14), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#24FFFFFF"))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                }
                setOnClickListener {
                    try {
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/Shereneeeee"))
                        context.startActivity(intent)
                    } catch (_: Exception) {}
                }
            }
            ghBtnRow.addView(syncBtn)
            ghBtnRow.addView(openBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })
            addView(ghBtnRow)

            val ghPrefs = context.getSharedPreferences("github_dev_card", Context.MODE_PRIVATE)
            fun applyGhJson(raw: String) {
                try {
                    val o = org.json.JSONObject(raw)
                    val login = o.optString("login", "Shereneeeee")
                    val name = o.optString("name", "").ifBlank { login }
                    val bio = o.optString("bio", "").ifBlank { "Developer xCloud Suite Blood" }
                    val repos = o.optInt("public_repos", 0)
                    val followers = o.optInt("followers", 0)
                    val following = o.optInt("following", 0)
                    val gists = o.optInt("public_gists", 0)
                    val loc = o.optString("location", "")
                    val avatarUrl = o.optString("avatar_url", "")
                    ghNameTv.text = "$name  @$login"
                    ghBioTv.text = bio
                    ghStatsTv.text = "Repos: $repos  •  Followers: $followers  •  Following: $following  •  Gists: $gists"
                    ghSubTv.text = listOfNotNull(loc.ifBlank { null }, "xCloud Suite Blood v${callbacks.getAppVersion()}", "github.com/$login").joinToString(" • ")
                    if (avatarUrl.isNotBlank()) {
                        Thread {
                            try {
                                val bmp = catalogClient.loadBitmapFromUrl(avatarUrl)
                                if (bmp != null) {
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        ghAvatarIv.setImageBitmap(bmp)
                                    }
                                }
                            } catch (_: Exception) {}
                        }.start()
                    }
                } catch (_: Exception) {}
            }
            val cachedRaw = ghPrefs.getString("user_json", "").orEmpty()
            if (cachedRaw.isNotBlank()) applyGhJson(cachedRaw)

            fun fetchGhLive() {
                syncBtn.text = "Menyinkronkan..."
                Thread {
                    var ok = false
                    var resp = ""
                    try {
                        val conn = (java.net.URL("https://api.github.com/users/Shereneeeee").openConnection() as java.net.HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = 8000
                            readTimeout = 8000
                            setRequestProperty("Accept", "application/vnd.github+json")
                            setRequestProperty("User-Agent", "xCloudSuiteBlood/${callbacks.getAppVersion()}")
                        }
                        if (conn.responseCode in 200..299) {
                            resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                            ghPrefs.edit().putString("user_json", resp).putLong("ts", System.currentTimeMillis()).apply()
                            ok = true
                        }
                        conn.disconnect()
                    } catch (_: Exception) {}
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        syncBtn.text = if (ok) "↻ Sync GitHub" else "↻ Coba Lagi"
                        if (ok && resp.isNotBlank()) applyGhJson(resp)
                    }
                }.start()
            }
            syncBtn.setOnClickListener { fetchGhLive() }
            val lastTs = ghPrefs.getLong("ts", 0L)
            if (cachedRaw.isBlank() || (System.currentTimeMillis() - lastTs) > 5 * 60 * 1000L) {
                fetchGhLive()
            }
        })

        scroll.addView(col)
        return scroll
    }

    private fun buildSectionCard(title: String, builder: LinearLayout.() -> Unit): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#420B1324"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#28FFFFFF"))
            }
        }
        val titleTv = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(10))
        }
        card.addView(titleTv)
        card.builder()
        card.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
        return card
    }

    private fun buildGameListRow(game: XCloudGameItem): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B0A1222"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#26FFFFFF"))
            }
            setOnClickListener { callbacks.onLaunchGame(game) }
        }
        val accent = try { Color.parseColor(game.accentHex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        val thumbBox = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.parseColor("#FF0B1424")
                )
            ).apply { cornerRadius = dp(10).toFloat() }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }
            clipToOutline = true
        }
        val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        thumbBox.addView(iv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        val initTv = TextView(context).apply {
            text = game.title.take(2).uppercase(Locale.ROOT)
            setTextColor(Color.argb(170, 255, 255, 255))
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        thumbBox.addView(initTv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))
        if (game.imageUrl.isNotBlank()) {
            val cached = catalogClient.getCachedBitmap(game.imageUrl)
            if (cached != null) {
                iv.setImageBitmap(cached)
                initTv.visibility = View.GONE
            } else {
                iv.tag = game.imageUrl
                imageExecutor.execute {
                    val bmp = catalogClient.loadBitmapFromUrl(game.imageUrl)
                    if (bmp != null) {
                        iv.post {
                            if (iv.tag == game.imageUrl) {
                                iv.setImageBitmap(bmp)
                                initTv.visibility = View.GONE
                            }
                        }
                    }
                }
            }
        }
        row.addView(thumbBox, LinearLayout.LayoutParams(dp(92), dp(52)).apply { rightMargin = dp(12) })

        val meta = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        meta.addView(TextView(context).apply {
            text = game.title
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        meta.addView(TextView(context).apply {
            text = "${game.publisher} • ${game.category}"
            setTextColor(Color.parseColor("#FF9FB4D2"))
            textSize = 11f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(meta, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val badgeTv = TextView(context).apply {
            text = game.badge
            setTextColor(Color.WHITE)
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#552563EB"))
                cornerRadius = dp(8).toFloat()
            }
        }
        row.addView(badgeTv, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(8) })
        prepareCardForReveal(row)
        return row
    }

    private fun buildGameCard(game: XCloudGameItem, widthDp: Int, artHeightDp: Int): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#3B0A1222"))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.parseColor("#26FFFFFF"))
            }
            setOnClickListener { callbacks.onLaunchGame(game) }
        }

        val accent = try { Color.parseColor(game.accentHex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        val artBox = FrameLayout(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.parseColor("#FF0B1424")
                )
            ).apply {
                cornerRadius = dp(10).toFloat()
            }
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
                }
            }
            clipToOutline = true
        }

        val iv = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        artBox.addView(iv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val initialTv = TextView(context).apply {
            text = game.title.take(2).uppercase(Locale.ROOT)
            setTextColor(Color.argb(165, 255, 255, 255))
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        artBox.addView(initialTv, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val badge = TextView(context).apply {
            text = game.badge
            setTextColor(Color.WHITE)
            textSize = 8.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(2), dp(6), dp(2))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99040812"))
                cornerRadius = dp(6).toFloat()
            }
        }
        artBox.addView(badge, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(5)
            rightMargin = dp(5)
        })

        if (game.imageUrl.isNotBlank()) {
            val cached = catalogClient.getCachedBitmap(game.imageUrl)
            if (cached != null) {
                iv.setImageBitmap(cached)
                initialTv.visibility = View.GONE
            } else {
                iv.tag = game.imageUrl
                imageExecutor.execute {
                    val bmp = catalogClient.loadBitmapFromUrl(game.imageUrl)
                    if (bmp != null) {
                        iv.post {
                            if (iv.tag == game.imageUrl) {
                                iv.setImageBitmap(bmp)
                                initialTv.visibility = View.GONE
                            }
                        }
                    }
                }
            }
        }

        card.addView(artBox, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(artHeightDp)
        ))

        val titleTv = TextView(context).apply {
            text = game.title
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(3), dp(6), dp(3), 0)
        }
        card.addView(titleTv)

        val pubTv = TextView(context).apply {
            text = "${game.publisher} • ${game.category}"
            setTextColor(Color.parseColor("#FF93A8C6"))
            textSize = 9.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(3), dp(1), dp(3), 0)
        }
        card.addView(pubTv)

        if (widthDp > 0) {
            card.layoutParams = LinearLayout.LayoutParams(dp(widthDp), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        prepareCardForReveal(card)
        return card
    }

    private fun makeChip(text: String, bgHex: String, fgHex: String): TextView {
        return TextView(context).apply {
            this.text = text
            setTextColor(Color.parseColor(fgHex))
            textSize = 9.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(8).toFloat()
            }
        }
    }
}
