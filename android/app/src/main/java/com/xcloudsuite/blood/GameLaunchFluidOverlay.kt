package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.min

/**
 * Overlay teks & progress ring transparan di atas FluidAuroraView.
 * Partikel titik yang mengumpul berasal langsung dari background FluidAuroraView
 * yang sudah berjalan di layar Beranda/Library sehingga transisi 100% menyatu.
 */
class GameLaunchFluidOverlay(
    context: Context,
    private val onCancel: () -> Unit,
    private val onFallbackWebView: () -> Unit,
    private val onOpenLogs: () -> Unit
) : FrameLayout(context) {

    private val ringView = ProgressRingView(context)
    private val gameTitleTv: TextView
    private val configPillTv: TextView
    private val stepTitleTv: TextView
    private val stepDetailTv: TextView
    private val stepDots = mutableListOf<View>()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = true
        isFocusable = true

        addView(ringView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(10), dp(24), dp(16))
        }

        gameTitleTv = TextView(context).apply {
            text = "Menyiapkan Game..."
            textSize = 20f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setShadowLayer(12f, 0f, 3f, Color.argb(180, 0, 0, 0))
        }
        infoCol.addView(gameTitleTv)

        configPillTv = TextView(context).apply {
            text = "TIZEN 8.0 HQ • 1080P • 20 Mbps"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFD2E5FF"))
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.argb(120, 20, 48, 108))
                cornerRadius = dp(12).toFloat()
                setStroke(1, Color.argb(115, 130, 190, 255))
            }
        }
        infoCol.addView(
            configPillTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        stepTitleTv = TextView(context).apply {
            text = "Membuat sesi cloud..."
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.parseColor("#FFEAF2FF"))
            gravity = Gravity.CENTER
        }
        infoCol.addView(
            stepTitleTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )

        stepDetailTv = TextView(context).apply {
            text = "Mengirim profil perangkat Tizen HQ ke server Xbox Cloud"
            textSize = 11.5f
            setTextColor(Color.parseColor("#FFA6BCE0"))
            gravity = Gravity.CENTER
            maxLines = 2
        }
        infoCol.addView(
            stepDetailTv,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        )

        val dotRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (i in 0 until 5) {
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(80, 180, 200, 230))
                }
            }
            stepDots.add(dot)
            dotRow.addView(
                dot,
                LinearLayout.LayoutParams(dp(7), dp(7)).apply {
                    if (i > 0) leftMargin = dp(8)
                }
            )
        }
        infoCol.addView(
            dotRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )

        addView(
            infoCol,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = dp(38)
            }
        )

        val topActions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun mkAction(label: String, bgHex: String, onClick: () -> Unit): TextView = TextView(context).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bgHex))
                cornerRadius = dp(14).toFloat()
                setStroke(1, Color.argb(85, 255, 255, 255))
            }
            setOnClickListener { onClick() }
        }
        topActions.addView(mkAction("Log", "#55F59E0B") { onOpenLogs() })
        topActions.addView(
            mkAction("WebView", "#553B82F6") { onFallbackWebView() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        )
        topActions.addView(
            mkAction("Batal", "#66DC2626") { onCancel() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            }
        )
        addView(
            topActions,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(18)
                rightMargin = dp(18)
            }
        )
    }

    fun startLaunch(gameTitle: String, accentHex: String, configBadge: String) {
        val accent = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
        gameTitleTv.text = gameTitle
        configPillTv.text = configBadge
        stepTitleTv.text = "Menyiapkan sesi cloud..."
        stepDetailTv.text = "Menghubungkan ke server GSSV & mengirim profil perangkat"
        updateStepDots(0, accent)

        ringView.start(accent)
        alpha = 0f
        visibility = View.VISIBLE
        animate().alpha(1f).setStartDelay(160L).setDuration(380L).start()
    }

    fun updateStage(stage: String, detail: String) {
        val (pct, stepIdx, title) = when (stage.uppercase()) {
            "SESSION", "LOOKUP" -> Triple(0.18f, 0, "Menyiapkan sesi game...")
            "PROVISIONING" -> Triple(0.38f, 1, "Menunggu server cloud siap...")
            "CONFIG" -> Triple(0.50f, 1, "Membaca konfigurasi server...")
            "SDP" -> Triple(0.64f, 2, "Negosiasi SDP & codec HQ...")
            "ICE" -> Triple(0.78f, 3, "Menghubungkan jalur WebRTC...")
            "HANDSHAKE", "CONNECTING" -> Triple(0.90f, 4, "Membuka DataChannel kontrol...")
            "PLAYING" -> Triple(1.0f, 4, "Stream siap! Masuk ke game...")
            "GAGAL" -> Triple(ringView.progress, stepDots.size - 1, "Gagal masuk ke game")
            else -> Triple(0.45f, 1, stage)
        }
        stepTitleTv.text = title
        stepDetailTv.text = detail
        updateStepDots(stepIdx, ringView.accentColor)
        ringView.targetProgress = pct
    }

    fun completeAndFadeOut(onDone: () -> Unit = {}) {
        ringView.targetProgress = 1.0f
        animate()
            .alpha(0f)
            .setStartDelay(140L)
            .setDuration(400L)
            .withEndAction {
                ringView.stop()
                visibility = View.GONE
                alpha = 1f
                onDone()
            }
            .start()
    }

    fun hideImmediate() {
        animate().cancel()
        ringView.stop()
        visibility = View.GONE
        alpha = 1f
    }

    private fun updateStepDots(activeIdx: Int, accent: Int) {
        for (i in stepDots.indices) {
            val d = stepDots[i]
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    when {
                        i < activeIdx -> Color.argb(230, 34, 197, 94)
                        i == activeIdx -> accent
                        else -> Color.argb(75, 180, 200, 230)
                    }
                )
            }
            val size = if (i == activeIdx) dp(9) else dp(7)
            val lp = d.layoutParams as LinearLayout.LayoutParams
            lp.width = size
            lp.height = size
            d.layoutParams = lp
        }
    }

    private class ProgressRingView(context: Context) : View(context) {
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = Color.WHITE
        }
        private val arcRect = RectF()
        private var running = false
        private var lastMs = 0L

        var accentColor: Int = Color.parseColor("#3B82F6")
        var progress: Float = 0.08f
        var targetProgress: Float = 0.16f

        fun start(accent: Int) {
            accentColor = accent
            progress = 0.08f
            targetProgress = 0.16f
            if (!running) {
                running = true
                lastMs = SystemClock.uptimeMillis()
                postInvalidateOnAnimation()
            }
        }

        fun stop() {
            running = false
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastMs) / 1000f).coerceIn(0.008f, 0.05f)
            lastMs = now
            progress += (targetProgress - progress) * (dt * 3.4f).coerceIn(0f, 1f)

            val cx = w * 0.5f
            val cy = h * 0.39f
            val arcR = min(w, h) * 0.145f
            arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)

            arcPaint.strokeWidth = 4.5f
            arcPaint.color = Color.argb(46, 255, 255, 255)
            canvas.drawCircle(cx, cy, arcR, arcPaint)

            arcPaint.strokeWidth = 6.5f
            arcPaint.color = accentColor
            canvas.drawArc(arcRect, -90f, progress * 360f, false, arcPaint)

            pctPaint.textSize = (arcR * 0.42f).coerceAtLeast(28f)
            val fm = pctPaint.fontMetrics
            canvas.drawText("${(progress * 100f).toInt()}%", cx, cy - (fm.ascent + fm.descent) * 0.5f, pctPaint)

            if (running) postInvalidateOnAnimation()
        }
    }
}
