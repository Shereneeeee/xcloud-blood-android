package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.hypot

/**
 * Overlay Touch Controller Xbox native multi-touch (Tahap 3 — layout ergonomis bebas tumpang tindih).
 * Mengirim state 16-bit buttons + 2 analog stick (int16) + 2 trigger (uint16) ke XboxStreamClient.
 */
class NativeTouchControllerView(
    context: Context,
    private val onStateChanged: (
        buttonsMask: Int,
        leftX: Int,
        leftY: Int,
        rightX: Int,
        rightY: Int,
        leftTrigger: Int,
        rightTrigger: Int
    ) -> Unit
) : View(context) {

    companion object {
        // Microsoft xCloud ReportGamepad bitmask (terverifikasi live: 0x0002 membuka Xbox Guide)
        const val BTN_NEXUS = 0x0002
        const val BTN_MENU = 0x0004
        const val BTN_VIEW = 0x0008
        const val BTN_A = 0x0010
        const val BTN_B = 0x0020
        const val BTN_X = 0x0040
        const val BTN_Y = 0x0080
        const val BTN_DPAD_UP = 0x0100
        const val BTN_DPAD_DOWN = 0x0200
        const val BTN_DPAD_LEFT = 0x0400
        const val BTN_DPAD_RIGHT = 0x0800
        const val BTN_LB = 0x1000
        const val BTN_RB = 0x2000
        const val BTN_L3 = 0x4000
        const val BTN_R3 = 0x8000
    }

    private data class ButtonZone(
        val id: String,
        val label: String,
        val bit: Int,
        val isTrigger: Boolean,
        val isLeftTrigger: Boolean,
        val tintColor: Int,
        var cx: Float = 0f,
        var cy: Float = 0f,
        var rx: Float = 0f,
        var ry: Float = 0f,
        var isPill: Boolean = false
    )

    private var opacityFraction: Float = 0.72f
    private var scaleFactor: Float = 1.0f
    private var hapticEnabled: Boolean = true

    private var leftStickBaseX = 0f
    private var leftStickBaseY = 0f
    private var rightStickBaseX = 0f
    private var rightStickBaseY = 0f
    private var stickRadius = 0f
    private var stickThumbRadius = 0f

    private var leftStickPointerId = -1
    private var rightStickPointerId = -1
    private var leftStickDx = 0f
    private var leftStickDy = 0f
    private var rightStickDx = 0f
    private var rightStickDy = 0f

    private var dpadCx = 0f
    private var dpadCy = 0f
    private var dpadRadius = 0f

    private val buttons = mutableListOf<ButtonZone>()
    private val pointerButtons = mutableMapOf<Int, Int>()
    private val pointerTriggers = mutableMapOf<Int, Int>() // 1 = LT, 2 = RT
    private val pointerDpad = mutableMapOf<Int, Int>()

    private var lastMask = -1
    private var lastLx = 0
    private var lastLy = 0
    private var lastRx = 0
    private var lastRy = 0
    private var lastLt = 0
    private var lastRt = 0

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val tmpRect = RectF()

    init {
        isClickable = true
        isFocusable = false
        setupZones()
    }

    private fun setupZones() {
        buttons.clear()
        buttons.add(ButtonZone("LT", "LT", 0, isTrigger = true, isLeftTrigger = true, tintColor = Color.rgb(48, 62, 86), isPill = true))
        buttons.add(ButtonZone("LB", "LB", BTN_LB, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(62, 74, 96), isPill = true))
        buttons.add(ButtonZone("RT", "RT", 0, isTrigger = true, isLeftTrigger = false, tintColor = Color.rgb(48, 62, 86), isPill = true))
        buttons.add(ButtonZone("RB", "RB", BTN_RB, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(62, 74, 96), isPill = true))

        buttons.add(ButtonZone("VIEW", "VIEW", BTN_VIEW, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(52, 60, 76), isPill = true))
        buttons.add(ButtonZone("NEXUS", "XBOX", BTN_NEXUS, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(16, 124, 16), isPill = true))
        buttons.add(ButtonZone("MENU", "MENU", BTN_MENU, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(52, 60, 76), isPill = true))

        buttons.add(ButtonZone("Y", "Y", BTN_Y, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(218, 160, 22)))
        buttons.add(ButtonZone("X", "X", BTN_X, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(26, 114, 210)))
        buttons.add(ButtonZone("B", "B", BTN_B, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(204, 42, 52)))
        buttons.add(ButtonZone("A", "A", BTN_A, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(20, 148, 42)))

        buttons.add(ButtonZone("L3", "L3", BTN_L3, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(54, 64, 82), isPill = true))
        buttons.add(ButtonZone("R3", "R3", BTN_R3, isTrigger = false, isLeftTrigger = false, tintColor = Color.rgb(54, 64, 82), isPill = true))
    }

    fun applyConfig(opacityPercent: Int, scalePercent: Int, haptic: Boolean) {
        opacityFraction = (opacityPercent.coerceIn(25, 100)) / 100f
        scaleFactor = (scalePercent.coerceIn(80, 120)) / 100f
        hapticEnabled = haptic
        if (width > 0 && height > 0) layoutControls(width.toFloat(), height.toFloat())
        invalidate()
    }

    fun resetAllInputs() {
        leftStickPointerId = -1
        rightStickPointerId = -1
        leftStickDx = 0f
        leftStickDy = 0f
        rightStickDx = 0f
        rightStickDy = 0f
        pointerButtons.clear()
        pointerTriggers.clear()
        pointerDpad.clear()
        dispatchIfChanged(force = true)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutControls(w.toFloat(), h.toFloat())
    }

    private fun layoutControls(w: Float, h: Float) {
        val sc = scaleFactor
        val unit = h * 0.01f * sc

        // Proportional sizes tied strictly to screen height for guaranteed zero overlap in 16:9 / 20:9
        stickRadius = (11.2f * unit).coerceIn(36f, h * 0.145f)
        stickThumbRadius = stickRadius * 0.44f

        // Left Analog Stick (kiri bawah)
        leftStickBaseX = w * 0.120f
        leftStickBaseY = h * 0.695f

        // D-Pad (sebelah kanan-bawah Left Stick — jarak aman lebar)
        dpadRadius = (9.2f * unit).coerceIn(28f, h * 0.115f)
        dpadCx = w * 0.258f
        dpadCy = h * 0.790f

        // Right Face Buttons Diamond (kanan primary thumb)
        val faceCx = w * 0.880f
        val faceCy = h * 0.645f
        val faceSpread = (10.5f * unit).coerceIn(28f, h * 0.128f)
        val faceR = (5.4f * unit).coerceIn(18f, h * 0.068f)

        // Right Analog Stick (kiri-bawah Face Buttons — jarak sangat lega dari X!)
        rightStickBaseX = w * 0.718f
        rightStickBaseY = h * 0.790f

        val shoulderW = (w * 0.056f * sc).coerceIn(38f, w * 0.075f)
        val shoulderH = (h * 0.044f * sc).coerceIn(18f, h * 0.056f)

        val utilW = (w * 0.040f * sc).coerceIn(30f, w * 0.055f)
        val utilH = (h * 0.030f * sc).coerceIn(13f, h * 0.038f)

        val clickW = (w * 0.030f * sc).coerceIn(22f, w * 0.042f)
        val clickH = (h * 0.032f * sc).coerceIn(14f, h * 0.042f)

        for (b in buttons) {
            when (b.id) {
                "LT" -> { b.cx = w * 0.088f; b.cy = h * 0.165f; b.rx = shoulderW; b.ry = shoulderH }
                "LB" -> { b.cx = w * 0.088f; b.cy = h * 0.285f; b.rx = shoulderW; b.ry = shoulderH * 0.92f }
                "RT" -> { b.cx = w * 0.912f; b.cy = h * 0.165f; b.rx = shoulderW; b.ry = shoulderH }
                "RB" -> { b.cx = w * 0.912f; b.cy = h * 0.285f; b.rx = shoulderW; b.ry = shoulderH * 0.92f }

                "L3" -> { b.cx = w * 0.088f; b.cy = h * 0.425f; b.rx = clickW; b.ry = clickH }
                "R3" -> { b.cx = w * 0.912f; b.cy = h * 0.425f; b.rx = clickW; b.ry = clickH }

                "VIEW" -> { b.cx = w * 0.405f; b.cy = h * 0.932f; b.rx = utilW; b.ry = utilH }
                "NEXUS" -> { b.cx = w * 0.500f; b.cy = h * 0.932f; b.rx = utilW * 1.08f; b.ry = utilH * 1.06f }
                "MENU" -> { b.cx = w * 0.595f; b.cy = h * 0.932f; b.rx = utilW; b.ry = utilH }

                "Y" -> { b.cx = faceCx; b.cy = faceCy - faceSpread; b.rx = faceR; b.ry = faceR }
                "X" -> { b.cx = faceCx - faceSpread; b.cy = faceCy; b.rx = faceR; b.ry = faceR }
                "B" -> { b.cx = faceCx + faceSpread; b.cy = faceCy; b.rx = faceR; b.ry = faceR }
                "A" -> { b.cx = faceCx; b.cy = faceCy + faceSpread; b.rx = faceR; b.ry = faceR }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alphaBase = (opacityFraction * 255f).toInt().coerceIn(50, 255)
        val activeMask = computeButtonsMask()
        val activeLt = pointerTriggers.values.any { it == 1 }
        val activeRt = pointerTriggers.values.any { it == 2 }

        // 1. D-Pad
        drawDpad(canvas, alphaBase, activeMask)

        // 2. Left & Right Analog Sticks
        drawStick(canvas, leftStickBaseX, leftStickBaseY, leftStickDx, leftStickDy, "L", leftStickPointerId != -1, alphaBase)
        drawStick(canvas, rightStickBaseX, rightStickBaseY, rightStickDx, rightStickDy, "R", rightStickPointerId != -1, alphaBase)

        // 3. Buttons & Triggers
        for (b in buttons) {
            val pressed = if (b.isTrigger) {
                if (b.isLeftTrigger) activeLt else activeRt
            } else {
                (activeMask and b.bit) != 0
            }
            val a = if (pressed) (alphaBase + 58).coerceAtMost(255) else (alphaBase * 0.78f).toInt().coerceIn(45, 220)
            fillPaint.color = if (pressed) brighten(b.tintColor, 1.32f, a) else withAlpha(b.tintColor, (a * 0.76f).toInt())
            strokePaint.strokeWidth = if (pressed) 3.0f else 1.6f
            strokePaint.color = Color.argb(if (pressed) 240 else (alphaBase * 0.65f).toInt().coerceIn(50, 175), 255, 255, 255)

            if (b.isPill) {
                tmpRect.set(b.cx - b.rx, b.cy - b.ry, b.cx + b.rx, b.cy + b.ry)
                val cr = b.ry
                canvas.drawRoundRect(tmpRect, cr, cr, fillPaint)
                canvas.drawRoundRect(tmpRect, cr, cr, strokePaint)
                textPaint.textSize = (b.ry * 0.85f).coerceAtLeast(16f)
            } else {
                canvas.drawCircle(b.cx, b.cy, b.rx, fillPaint)
                canvas.drawCircle(b.cx, b.cy, b.rx, strokePaint)
                textPaint.textSize = (b.rx * 0.90f).coerceAtLeast(22f)
            }
            textPaint.color = Color.argb(if (pressed) 255 else (alphaBase + 30).coerceAtMost(245), 255, 255, 255)
            val fm = textPaint.fontMetrics
            canvas.drawText(b.label, b.cx, b.cy - (fm.ascent + fm.descent) * 0.5f, textPaint)
        }
    }

    private fun drawDpad(canvas: Canvas, alphaBase: Int, activeMask: Int) {
        val armW = dpadRadius * 0.33f
        val innerGap = dpadRadius * 0.36f
        val outerLen = dpadRadius * 1.04f
        val bgAlpha = (alphaBase * 0.52f).toInt().coerceIn(40, 155)

        // Subtle center hub
        fillPaint.color = Color.argb((bgAlpha * 0.72f).toInt(), 18, 24, 36)
        canvas.drawCircle(dpadCx, dpadCy, innerGap * 0.88f, fillPaint)
        strokePaint.strokeWidth = 1.4f
        strokePaint.color = Color.argb((alphaBase * 0.45f).toInt().coerceIn(36, 130), 255, 255, 255)
        canvas.drawCircle(dpadCx, dpadCy, innerGap * 0.88f, strokePaint)

        fun drawPaddle(left: Float, top: Float, right: Float, bottom: Float, arrow: String, pressed: Boolean) {
            fillPaint.color = if (pressed) Color.argb((alphaBase + 52).coerceAtMost(245), 60, 165, 255)
            else Color.argb(bgAlpha, 26, 32, 46)
            strokePaint.strokeWidth = if (pressed) 2.5f else 1.5f
            strokePaint.color = Color.argb(if (pressed) 240 else (alphaBase * 0.68f).toInt().coerceIn(48, 175), 255, 255, 255)
            tmpRect.set(left, top, right, bottom)
            canvas.drawRoundRect(tmpRect, armW * 0.36f, armW * 0.36f, fillPaint)
            canvas.drawRoundRect(tmpRect, armW * 0.36f, armW * 0.36f, strokePaint)

            textPaint.textSize = (armW * 0.92f).coerceAtLeast(16f)
            textPaint.color = Color.argb(if (pressed) 255 else (alphaBase * 0.88f).toInt().coerceIn(80, 220), 235, 244, 255)
            val fm = textPaint.fontMetrics
            val cx = (left + right) * 0.5f
            val cy = (top + bottom) * 0.5f - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(arrow, cx, cy, textPaint)
        }

        drawPaddle(dpadCx - armW, dpadCy - outerLen, dpadCx + armW, dpadCy - innerGap, "▲", (activeMask and BTN_DPAD_UP) != 0)
        drawPaddle(dpadCx - armW, dpadCy + innerGap, dpadCx + armW, dpadCy + outerLen, "▼", (activeMask and BTN_DPAD_DOWN) != 0)
        drawPaddle(dpadCx - outerLen, dpadCy - armW, dpadCx - innerGap, dpadCy + armW, "◀", (activeMask and BTN_DPAD_LEFT) != 0)
        drawPaddle(dpadCx + innerGap, dpadCy - armW, dpadCx + outerLen, dpadCy + armW, "▶", (activeMask and BTN_DPAD_RIGHT) != 0)
    }

    private fun drawStick(
        canvas: Canvas,
        bx: Float,
        by: Float,
        dx: Float,
        dy: Float,
        label: String,
        active: Boolean,
        alphaBase: Int
    ) {
        fillPaint.color = Color.argb((alphaBase * 0.32f).toInt().coerceIn(28, 105), 14, 18, 28)
        canvas.drawCircle(bx, by, stickRadius, fillPaint)
        strokePaint.strokeWidth = if (active) 3f else 1.8f
        strokePaint.color = Color.argb(if (active) 225 else (alphaBase * 0.60f).toInt().coerceIn(42, 160), 255, 255, 255)
        canvas.drawCircle(bx, by, stickRadius, strokePaint)

        val tx = bx + dx
        val ty = by + dy
        fillPaint.color = if (active) Color.argb((alphaBase + 40).coerceAtMost(230), 65, 145, 255)
        else Color.argb((alphaBase * 0.65f).toInt().coerceIn(50, 175), 50, 60, 80)
        canvas.drawCircle(tx, ty, stickThumbRadius, fillPaint)
        strokePaint.strokeWidth = 1.8f
        strokePaint.color = Color.argb(if (active) 245 else (alphaBase * 0.70f).toInt().coerceIn(60, 190), 255, 255, 255)
        canvas.drawCircle(tx, ty, stickThumbRadius, strokePaint)

        textPaint.textSize = (stickThumbRadius * 0.68f).coerceAtLeast(16f)
        textPaint.color = Color.argb(if (active) 255 else (alphaBase * 0.85f).toInt().coerceIn(70, 210), 235, 242, 255)
        val fm = textPaint.fontMetrics
        canvas.drawText(label, tx, ty - (fm.ascent + fm.descent) * 0.5f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val actionIndex = event.actionIndex
        var consumedAny = false

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val pid = event.getPointerId(actionIndex)
                val x = event.getX(actionIndex)
                val y = event.getY(actionIndex)
                consumedAny = handlePointerDown(pid, x, y)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pid == leftStickPointerId) {
                        updateStickOffset(left = true, x, y)
                        consumedAny = true
                    } else if (pid == rightStickPointerId) {
                        updateStickOffset(left = false, x, y)
                        consumedAny = true
                    } else if (pointerDpad.containsKey(pid)) {
                        pointerDpad[pid] = hitTestDpadBits(x, y)
                        consumedAny = true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val pid = event.getPointerId(actionIndex)
                consumedAny = releasePointer(pid)
            }
            MotionEvent.ACTION_CANCEL -> {
                resetAllInputs()
                return true
            }
        }

        if (consumedAny) {
            dispatchIfChanged(force = false)
            invalidate()
        }
        return consumedAny || super.onTouchEvent(event)
    }

    private fun handlePointerDown(pid: Int, x: Float, y: Float): Boolean {
        for (b in buttons) {
            val hit = if (b.isPill) {
                x in (b.cx - b.rx * 1.18f)..(b.cx + b.rx * 1.18f) &&
                    y in (b.cy - b.ry * 1.28f)..(b.cy + b.ry * 1.28f)
            } else {
                hypot((x - b.cx).toDouble(), (y - b.cy).toDouble()) <= b.rx * 1.24f
            }
            if (hit) {
                if (b.isTrigger) {
                    pointerTriggers[pid] = if (b.isLeftTrigger) 1 else 2
                } else {
                    pointerButtons[pid] = b.bit
                }
                tapHaptic()
                return true
            }
        }

        val dpadBits = hitTestDpadBits(x, y)
        if (dpadBits != 0 && hypot((x - dpadCx).toDouble(), (y - dpadCy).toDouble()) <= dpadRadius * 1.22f) {
            pointerDpad[pid] = dpadBits
            tapHaptic()
            return true
        }

        if (leftStickPointerId == -1 && hypot((x - leftStickBaseX).toDouble(), (y - leftStickBaseY).toDouble()) <= stickRadius * 1.32f) {
            leftStickPointerId = pid
            updateStickOffset(left = true, x, y)
            tapHaptic()
            return true
        }

        if (rightStickPointerId == -1 && hypot((x - rightStickBaseX).toDouble(), (y - rightStickBaseY).toDouble()) <= stickRadius * 1.32f) {
            rightStickPointerId = pid
            updateStickOffset(left = false, x, y)
            tapHaptic()
            return true
        }

        return false
    }

    private fun releasePointer(pid: Int): Boolean {
        var changed = false
        if (pointerButtons.remove(pid) != null) changed = true
        if (pointerTriggers.remove(pid) != null) changed = true
        if (pointerDpad.remove(pid) != null) changed = true
        if (pid == leftStickPointerId) {
            leftStickPointerId = -1
            leftStickDx = 0f
            leftStickDy = 0f
            changed = true
        }
        if (pid == rightStickPointerId) {
            rightStickPointerId = -1
            rightStickDx = 0f
            rightStickDy = 0f
            changed = true
        }
        return changed
    }

    private fun updateStickOffset(left: Boolean, x: Float, y: Float) {
        val bx = if (left) leftStickBaseX else rightStickBaseX
        val by = if (left) leftStickBaseY else rightStickBaseY
        val rawDx = x - bx
        val rawDy = y - by
        val dist = hypot(rawDx.toDouble(), rawDy.toDouble()).toFloat()
        val maxD = stickRadius * 0.85f
        val scale = if (dist > maxD && dist > 0f) maxD / dist else 1f
        if (left) {
            leftStickDx = rawDx * scale
            leftStickDy = rawDy * scale
        } else {
            rightStickDx = rawDx * scale
            rightStickDy = rawDy * scale
        }
    }

    private fun hitTestDpadBits(x: Float, y: Float): Int {
        val dx = x - dpadCx
        val dy = y - dpadCy
        val dead = dpadRadius * 0.24f
        var bits = 0
        if (dy < -dead) bits = bits or BTN_DPAD_UP
        if (dy > dead) bits = bits or BTN_DPAD_DOWN
        if (dx < -dead) bits = bits or BTN_DPAD_LEFT
        if (dx > dead) bits = bits or BTN_DPAD_RIGHT
        return bits
    }

    private fun computeButtonsMask(): Int {
        var mask = 0
        for (b in pointerButtons.values) mask = mask or b
        for (d in pointerDpad.values) mask = mask or d
        return mask
    }

    private fun axisToInt16(deltaPx: Float): Int {
        val maxD = (stickRadius * 0.85f).coerceAtLeast(1f)
        val norm = (deltaPx / maxD).coerceIn(-1f, 1f)
        if (kotlin.math.abs(norm) < 0.08f) return 0
        return (norm * 32767f).toInt().coerceIn(-32767, 32767)
    }

    private fun dispatchIfChanged(force: Boolean) {
        val mask = computeButtonsMask()
        val lx = axisToInt16(leftStickDx)
        val ly = -axisToInt16(leftStickDy)
        val rx = axisToInt16(rightStickDx)
        val ry = -axisToInt16(rightStickDy)
        val lt = if (pointerTriggers.values.any { it == 1 }) 65535 else 0
        val rt = if (pointerTriggers.values.any { it == 2 }) 65535 else 0

        if (!force && mask == lastMask && lx == lastLx && ly == lastLy && rx == lastRx && ry == lastRy && lt == lastLt && rt == lastRt) {
            return
        }
        lastMask = mask
        lastLx = lx
        lastLy = ly
        lastRx = rx
        lastRy = ry
        lastLt = lt
        lastRt = rt
        onStateChanged(mask, lx, ly, rx, ry, lt, rt)
    }

    private fun tapHaptic() {
        if (!hapticEnabled) return
        try {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        } catch (_: Exception) {}
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun brighten(color: Int, factor: Float, alpha: Int): Int =
        Color.argb(
            alpha.coerceIn(0, 255),
            (Color.red(color) * factor).toInt().coerceIn(0, 255),
            (Color.green(color) * factor).toInt().coerceIn(0, 255),
            (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        )
}
