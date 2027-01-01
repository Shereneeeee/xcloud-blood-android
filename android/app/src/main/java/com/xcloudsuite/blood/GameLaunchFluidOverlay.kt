package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animasi fluid loading saat masuk game:
 * Partikel titik di background mengumpul dengan fisika pegas/orbital menjadi
 * bentuk ring loading bercahaya di tengah layar, lengkap dengan status proses
 * real-time di bawahnya. Saat frame pertama masuk, partikel meledak keluar halus.
 */
class GameLaunchFluidOverlay(
    context: Context,
    private val onCancel: () -> Unit,
    private val onFallbackWebView: () -> Unit,
    private val onOpenLogs: () -> Unit
) : FrameLayout(context) {

    private val particleView = ConvergingParticleView(context)
    private val gameTitleTv: TextView
    private val configPillTv: TextView
    private val stepTitleTv: TextView
    private val stepDetailTv: TextView
    private val stepDots = mutableListOf<View>()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    init {
        setBackgroundColor(Color.parseColor("#FF05070D"))
        isClickable = true
        isFocusable = true

        addView(
            particleView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )

        // Blok teks status persis di bawah lingkaran partikel loading
        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(14), dp(24), dp(18))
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
                setColor(Color.argb(110, 26, 62, 130))
                cornerRadius = dp(12).toFloat()
                setStroke(1, Color.argb(110, 120, 185, 255))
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
            setTextColor(Color.parseColor("#FF99B0D0"))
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

        // 5-step progress indicator dots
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
                bottomMargin = dp(44)
            }
        )

        // Bar tombol cepat kanan atas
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

        alpha = 1f
        visibility = View.VISIBLE
        particleView.beginConverge(accent)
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
            "GAGAL" -> Triple(particleView.getProgress(), stepDots.size - 1, "Gagal masuk ke game")
            else -> Triple(0.45f, 1, stage)
        }
        stepTitleTv.text = title
        stepDetailTv.text = detail
        updateStepDots(stepIdx, particleView.accentColor)
        particleView.setTargetProgress(pct)
    }

    fun completeAndBurstOut() {
        particleView.setTargetProgress(1.0f)
        particleView.triggerBurstOut()
        animate()
            .alpha(0f)
            .setStartDelay(220L)
            .setDuration(420L)
            .withEndAction {
                particleView.stop()
                visibility = View.GONE
                alpha = 1f
            }
            .start()
    }

    fun hideImmediate() {
        animate().cancel()
        particleView.stop()
        visibility = View.GONE
        alpha = 1f
    }

    private fun updateStepDots(activeIdx: Int, accent: Int) {
        for (i in stepDots.indices) {
            val d = stepDots[i]
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(
                    when {
                        i < activeIdx -> Color.argb(230, 34, 197, 94)
                        i == activeIdx -> accent
                        else -> Color.argb(75, 180, 200, 230)
                    }
                )
            }
            d.background = bg
            val size = if (i == activeIdx) dp(9) else dp(7)
            val lp = d.layoutParams as LinearLayout.LayoutParams
            lp.width = size
            lp.height = size
            d.layoutParams = lp
        }
    }

    private class ConvergingParticleView(context: Context) : View(context) {
        private data class DotParticle(
            var x: Float,
            var y: Float,
            var vx: Float,
            var vy: Float,
            val targetAngle: Float,
            val radiusOffset: Float,
            val size: Float,
            val phase: Float,
            val layer: Int // 0 = inner ring, 1 = main ring, 2 = ambient dust
        )

        private val particles = mutableListOf<DotParticle>()
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = Color.WHITE
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val arcRect = RectF()

        var accentColor: Int = Color.parseColor("#3B82F6")
            private set

        private var running = false
        private var lastFrameMs = 0L
        private var elapsed = 0f
        private var progress = 0.08f
        private var targetProgress = 0.14f
        private var bursting = false
        private var burstTime = 0f

        fun getProgress(): Float = progress

        fun beginConverge(accent: Int) {
            accentColor = accent
            progress = 0.08f
            targetProgress = 0.16f
            bursting = false
            burstTime = 0f
            elapsed = 0f
            if (width > 0 && height > 0) seedParticles(width.toFloat(), height.toFloat())
            if (!running) {
                running = true
                lastFrameMs = SystemClock.uptimeMillis()
                postInvalidateOnAnimation()
            }
        }

        fun setTargetProgress(p: Float) {
            targetProgress = p.coerceIn(0.05f, 1.0f)
        }

        fun triggerBurstOut() {
            if (bursting) return
            bursting = true
            burstTime = 0f
            val cx = width * 0.5f
            val cy = height * 0.38f
            for (p in particles) {
                val dx = p.x - cx
                val dy = p.y - cy
                val d = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                val speed = 620f + (p.phase * 380f)
                p.vx = (dx / d) * speed
                p.vy = (dy / d) * speed
            }
        }

        fun stop() {
            running = false
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w > 0 && h > 0 && particles.isEmpty()) {
                seedParticles(w.toFloat(), h.toFloat())
            }
        }

        private fun seedParticles(w: Float, h: Float) {
            particles.clear()
            val rng = Random(SystemClock.uptimeMillis())
            val count = 112
            for (i in 0 until count) {
                val layer = when {
                    i < 64 -> 1 // main ring
                    i < 92 -> 0 // inner pulsing ring
                    else -> 2   // outer ambient halo
                }
                val startX = rng.nextFloat() * w
                val startY = rng.nextFloat() * h
                val angle = ((i % 64).toFloat() / 64f) * (2f * PI.toFloat())
                val offset = (rng.nextFloat() - 0.5f) * (if (layer == 2) 120f else 18f)
                val size = when (layer) {
                    1 -> 3.0f + rng.nextFloat() * 3.4f
                    0 -> 2.0f + rng.nextFloat() * 2.2f
                    else -> 1.6f + rng.nextFloat() * 2.0f
                }
                particles.add(
                    DotParticle(
                        x = startX,
                        y = startY,
                        vx = (rng.nextFloat() - 0.5f) * 90f,
                        vy = (rng.nextFloat() - 0.5f) * 90f,
                        targetAngle = angle,
                        radiusOffset = offset,
                        size = size,
                        phase = rng.nextFloat() * (2f * PI.toFloat()),
                        layer = layer
                    )
                )
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            if (particles.isEmpty()) seedParticles(w, h)

            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastFrameMs) / 1000f).coerceIn(0.008f, 0.05f)
            lastFrameMs = now
            elapsed += dt
            if (bursting) burstTime += dt

            progress += (targetProgress - progress) * (dt * 3.2f).coerceIn(0f, 1f)

            val cx = w * 0.5f
            val cy = h * 0.38f
            val baseR = min(w, h) * 0.165f
            val ar = Color.red(accentColor)
            val ag = Color.green(accentColor)
            val ab = Color.blue(accentColor)

            // 1. Soft breathing radial aura glow behind converging particles
            val pulse = 1.0f + 0.09f * sin(elapsed * 2.6f)
            val glowAlpha = if (bursting) (85f * (1f - burstTime * 1.8f)).toInt().coerceIn(0, 85) else 76
            glowPaint.shader = RadialGradient(
                cx, cy, baseR * 2.4f * pulse,
                intArrayOf(
                    Color.argb(glowAlpha, ar, ag, ab),
                    Color.argb((glowAlpha * 0.35f).toInt(), ar, ag, ab),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, baseR * 2.4f * pulse, glowPaint)

            // 2. Converging dot particles physics
            for (p in particles) {
                if (bursting) {
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vx *= 0.96f
                    p.vy *= 0.96f
                } else {
                    val spin = if (p.layer == 0) -elapsed * 1.6f else if (p.layer == 1) elapsed * 1.05f else elapsed * 0.32f
                    val targetR = when (p.layer) {
                        0 -> baseR * 0.72f + sin(elapsed * 3.2f + p.phase) * 7f
                        1 -> baseR + p.radiusOffset + sin(elapsed * 2.4f + p.phase) * 6f
                        else -> baseR * 1.85f + p.radiusOffset + cos(elapsed * 1.1f + p.phase) * 18f
                    }
                    val tx = cx + cos(p.targetAngle + spin) * targetR
                    val ty = cy + sin(p.targetAngle + spin) * targetR
                    val stiffness = when (p.layer) {
                        1 -> 5.6f
                        0 -> 4.8f
                        else -> 2.1f
                    }
                    val ax = (tx - p.x) * stiffness
                    val ay = (ty - p.y) * stiffness
                    p.vx = (p.vx + ax * dt) * 0.84f
                    p.vy = (p.vy + ay * dt) * 0.84f
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                }

                val twinkle = 0.62f + 0.38f * sin(elapsed * 3.8f + p.phase)
                val baseAlpha = when (p.layer) {
                    1 -> 235f
                    0 -> 175f
                    else -> 95f
                }
                val burstFade = if (bursting) (1f - burstTime * 1.9f).coerceIn(0f, 1f) else 1f
                val alpha = (baseAlpha * twinkle * burstFade).toInt().coerceIn(0, 255)
                if (alpha <= 2) continue

                if (p.layer == 1) {
                    dotPaint.color = Color.argb(alpha, ((ar + 225) / 2).coerceIn(0, 255), ((ag + 235) / 2).coerceIn(0, 255), ((ab + 255) / 2).coerceIn(0, 255))
                } else {
                    dotPaint.color = Color.argb(alpha, ar, ag, ab)
                }
                canvas.drawCircle(p.x, p.y, p.size, dotPaint)
            }

            // 3. Crisp progress arc inside the particle ring
            val arcR = baseR * 0.86f
            arcRect.set(cx - arcR, cy - arcR, cx + arcR, cy + arcR)
            arcPaint.strokeWidth = 5f
            arcPaint.color = Color.argb(if (bursting) 0 else 42, 255, 255, 255)
            canvas.drawCircle(cx, cy, arcR, arcPaint)

            arcPaint.strokeWidth = 6f
            arcPaint.color = Color.argb(if (bursting) 0 else 235, ar, ag, ab)
            canvas.drawArc(arcRect, -90f, progress * 360f, false, arcPaint)

            // 4. Center percentage
            if (!bursting) {
                pctPaint.textSize = (baseR * 0.38f).coerceAtLeast(28f)
                val fm = pctPaint.fontMetrics
                canvas.drawText("${(progress * 100f).toInt()}%", cx, cy - (fm.ascent + fm.descent) * 0.5f, pctPaint)
            }

            if (running) {
                postInvalidateOnAnimation()
            }
        }
    }
}
