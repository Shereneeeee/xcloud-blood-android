package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.json.JSONObject
import kotlin.math.hypot

/**
 * Overlay Touch Controller Xbox native multi-touch (Tahap 3):
 * - Layout ergonomis bebas tumpang tindih
 * - Dynamic Analog Stick (muncul tepat di bawah jempol saat menyentuh area kosong)
 * - Edit Mode Drag-and-Drop (geser posisi tiap tombol, D-pad & stick lalu simpan permanen)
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
    ) -> Unit,
    private val onLayoutSaved: (String) -> Unit = {}
) : View(context) {

    companion object {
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
    var dynamicAnalog: Boolean = false
        private set
    var editMode: Boolean = false
        private set

    // Custom normalized positions (id -> Pair(nx, ny))
    private val customPos = mutableMapOf<String, Pair<Float, Float>>()

    // Base (home) positions & active draw centers for dynamic analog
    private var leftStickHomeX = 0f
    private var leftStickHomeY = 0f
    private var rightStickHomeX = 0f
    private var rightStickHomeY = 0f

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

    private var draggingId: String? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f

    private val buttons = mutableListOf<ButtonZone>()
    private val pointerButtons = mutableMapOf<Int, Int>()
    private val pointerTriggers = mutableMapOf<Int, Int>()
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
    private val editDashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
        color = Color.argb(230, 250, 204, 21)
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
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

    fun applyConfig(opacityPercent: Int, scalePercent: Int, haptic: Boolean, dynAnalog: Boolean = dynamicAnalog) {
        opacityFraction = (opacityPercent.coerceIn(25, 100)) / 100f
        scaleFactor = (scalePercent.coerceIn(80, 120)) / 100f
        hapticEnabled = haptic
        dynamicAnalog = dynAnalog
        if (width > 0 && height > 0) layoutControls(width.toFloat(), height.toFloat())
        invalidate()
    }

    fun setEditMode(enabled: Boolean) {
        if (editMode == enabled) return
        editMode = enabled
        draggingId = null
        resetAllInputs()
        if (!enabled) {
            onLayoutSaved(exportLayoutJson())
        }
        invalidate()
    }

    fun resetLayout() {
        customPos.clear()
        if (width > 0 && height > 0) layoutControls(width.toFloat(), height.toFloat())
        onLayoutSaved("")
        invalidate()
    }

    fun importLayoutJson(raw: String) {
        customPos.clear()
        if (raw.isBlank()) {
            if (width > 0 && height > 0) layoutControls(width.toFloat(), height.toFloat())
            invalidate()
            return
        }
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = obj.optJSONArray(k) ?: continue
                if (arr.length() >= 2) {
                    val nx = arr.optDouble(0, 0.5).toFloat().coerceIn(0.04f, 0.96f)
                    val ny = arr.optDouble(1, 0.5).toFloat().coerceIn(0.06f, 0.95f)
                    customPos[k] = nx to ny
                }
            }
        } catch (_: Exception) {}
        if (width > 0 && height > 0) layoutControls(width.toFloat(), height.toFloat())
        invalidate()
    }

    fun exportLayoutJson(): String {
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val obj = JSONObject()
        for ((k, pair) in customPos) {
            obj.put(k, org.json.JSONArray().put(pair.first.toDouble()).put(pair.second.toDouble()))
        }
        // Pastikan koordinat elemen yang aktif selalu konsisten
        if (obj.length() == 0) return ""
        return obj.toString()
    }

    fun resetAllInputs() {
        leftStickPointerId = -1
        rightStickPointerId = -1
        leftStickDx = 0f
        leftStickDy = 0f
        rightStickDx = 0f
        rightStickDy = 0f
        leftStickBaseX = leftStickHomeX
        leftStickBaseY = leftStickHomeY
        rightStickBaseX = rightStickHomeX
        rightStickBaseY = rightStickHomeY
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

    private fun posFor(id: String, defX: Float, defY: Float, w: Float, h: Float): Pair<Float, Float> {
        val p = customPos[id]
        return if (p != null) (p.first * w to p.second * h) else (defX to defY)
    }

    private fun layoutControls(w: Float, h: Float) {
        val sc = scaleFactor
        val unit = h * 0.01f * sc

        stickRadius = (11.2f * unit).coerceIn(36f, h * 0.145f)
        stickThumbRadius = stickRadius * 0.44f

        val lHome = posFor("STICK_L", w * 0.120f, h * 0.695f, w, h)
        leftStickHomeX = lHome.first
        leftStickHomeY = lHome.second
        if (leftStickPointerId == -1) {
            leftStickBaseX = leftStickHomeX
            leftStickBaseY = leftStickHomeY
        }

        val dPos = posFor("DPAD", w * 0.258f, h * 0.790f, w, h)
        dpadRadius = (9.2f * unit).coerceIn(28f, h * 0.115f)
        dpadCx = dPos.first
        dpadCy = dPos.second

        val faceCx = w * 0.880f
        val faceCy = h * 0.645f
        val faceSpread = (10.5f * unit).coerceIn(28f, h * 0.128f)
        val faceR = (5.4f * unit).coerceIn(18f, h * 0.068f)

        val rHome = posFor("STICK_R", w * 0.718f, h * 0.790f, w, h)
        rightStickHomeX = rHome.first
        rightStickHomeY = rHome.second
        if (rightStickPointerId == -1) {
            rightStickBaseX = rightStickHomeX
            rightStickBaseY = rightStickHomeY
        }

        val shoulderW = (w * 0.056f * sc).coerceIn(38f, w * 0.075f)
        val shoulderH = (h * 0.044f * sc).coerceIn(18f, h * 0.056f)
        val utilW = (w * 0.040f * sc).coerceIn(30f, w * 0.055f)
        val utilH = (h * 0.030f * sc).coerceIn(13f, h * 0.038f)
        val clickW = (w * 0.030f * sc).coerceIn(22f, w * 0.042f)
        val clickH = (h * 0.032f * sc).coerceIn(14f, h * 0.042f)

        for (b in buttons) {
            val (defX, defY) = when (b.id) {
                "LT" -> (w * 0.088f to h * 0.165f)
                "LB" -> (w * 0.088f to h * 0.285f)
                "RT" -> (w * 0.912f to h * 0.165f)
                "RB" -> (w * 0.912f to h * 0.285f)
                "L3" -> (w * 0.088f to h * 0.425f)
                "R3" -> (w * 0.912f to h * 0.425f)
                "VIEW" -> (w * 0.405f to h * 0.932f)
                "NEXUS" -> (w * 0.500f to h * 0.932f)
                "MENU" -> (w * 0.595f to h * 0.932f)
                "Y" -> (faceCx to faceCy - faceSpread)
                "X" -> (faceCx - faceSpread to faceCy)
                "B" -> (faceCx + faceSpread to faceCy)
                "A" -> (faceCx to faceCy + faceSpread)
                else -> (b.cx to b.cy)
            }
            val pos = posFor(b.id, defX, defY, w, h)
            b.cx = pos.first
            b.cy = pos.second
            when (b.id) {
                "LT", "RT" -> { b.rx = shoulderW; b.ry = shoulderH }
                "LB", "RB" -> { b.rx = shoulderW; b.ry = shoulderH * 0.92f }
                "L3", "R3" -> { b.rx = clickW; b.ry = clickH }
                "VIEW", "MENU" -> { b.rx = utilW; b.ry = utilH }
                "NEXUS" -> { b.rx = utilW * 1.08f; b.ry = utilH * 1.06f }
                else -> { b.rx = faceR; b.ry = faceR }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val alphaBase = (opacityFraction * 255f).toInt().coerceIn(50, 255)
        val activeMask = computeButtonsMask()
        val activeLt = pointerTriggers.values.any { it == 1 }
        val activeRt = pointerTriggers.values.any { it == 2 }

        // Edit Mode Banner
        if (editMode) {
            fillPaint.color = Color.argb(175, 24, 28, 12)
            tmpRect.set(width * 0.22f, height * 0.04f, width * 0.78f, height * 0.115f)
            canvas.drawRoundRect(tmpRect, 20f, 20f, fillPaint)
            canvas.drawRoundRect(tmpRect, 20f, 20f, editDashPaint)
            textPaint.textSize = (height * 0.026f).coerceAtLeast(18f)
            textPaint.color = Color.rgb(254, 240, 138)
            val fm = textPaint.fontMetrics
            canvas.drawText(
                "MODE EDIT LAYOUT — Geser tombol • Tekan Back untuk simpan",
                width * 0.5f,
                tmpRect.centerY() - (fm.ascent + fm.descent) * 0.5f,
                textPaint
            )
        }

        // 1. D-Pad
        drawDpad(canvas, alphaBase, activeMask)
        if (editMode) canvas.drawCircle(dpadCx, dpadCy, dpadRadius * 1.08f, editDashPaint)

        // 2. Left & Right Analog Sticks (hide or show softly when dynamic analog idle)
        val showL = editMode || !dynamicAnalog || leftStickPointerId != -1
        val showR = editMode || !dynamicAnalog || rightStickPointerId != -1
        drawStick(
            canvas, leftStickBaseX, leftStickBaseY, leftStickDx, leftStickDy, "L",
            leftStickPointerId != -1,
            if (showL) alphaBase else (alphaBase * 0.28f).toInt()
        )
        drawStick(
            canvas, rightStickBaseX, rightStickBaseY, rightStickDx, rightStickDy, "R",
            rightStickPointerId != -1,
            if (showR) alphaBase else (alphaBase * 0.28f).toInt()
        )
        if (editMode) {
            canvas.drawCircle(leftStickHomeX, leftStickHomeY, stickRadius * 1.05f, editDashPaint)
            canvas.drawCircle(rightStickHomeX, rightStickHomeY, stickRadius * 1.05f, editDashPaint)
        }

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
                canvas.drawRoundRect(tmpRect, b.ry, b.ry, fillPaint)
                canvas.drawRoundRect(tmpRect, b.ry, b.ry, if (editMode) editDashPaint else strokePaint)
                textPaint.textSize = (b.ry * 0.85f).coerceAtLeast(16f)
            } else {
                canvas.drawCircle(b.cx, b.cy, b.rx, fillPaint)
                canvas.drawCircle(b.cx, b.cy, b.rx, if (editMode) editDashPaint else strokePaint)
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
            canvas.drawText(arrow, (left + right) * 0.5f, (top + bottom) * 0.5f - (fm.ascent + fm.descent) * 0.5f, textPaint)
        }

        drawPaddle(dpadCx - armW, dpadCy - outerLen, dpadCx + armW, dpadCy - innerGap, "▲", (activeMask and BTN_DPAD_UP) != 0)
        drawPaddle(dpadCx - armW, dpadCy + innerGap, dpadCx + armW, dpadCy + outerLen, "▼", (activeMask and BTN_DPAD_DOWN) != 0)
        drawPaddle(dpadCx - outerLen, dpadCy - armW, dpadCx - innerGap, dpadCy + armW, "◀", (activeMask and BTN_DPAD_LEFT) != 0)
        drawPaddle(dpadCx + innerGap, dpadCy - armW, dpadCx + outerLen, dpadCy + armW, "▶", (activeMask and BTN_DPAD_RIGHT) != 0)
    }

    private fun drawStick(
        canvas: Canvas, bx: Float, by: Float, dx: Float, dy: Float, label: String, active: Boolean, alphaBase: Int
    ) {
        fillPaint.color = Color.argb((alphaBase * 0.32f).toInt().coerceIn(18, 105), 14, 18, 28)
        canvas.drawCircle(bx, by, stickRadius, fillPaint)
        strokePaint.strokeWidth = if (active) 3f else 1.8f
        strokePaint.color = Color.argb(if (active) 225 else (alphaBase * 0.60f).toInt().coerceIn(28, 160), 255, 255, 255)
        canvas.drawCircle(bx, by, stickRadius, strokePaint)

        val tx = bx + dx
        val ty = by + dy
        fillPaint.color = if (active) Color.argb((alphaBase + 40).coerceAtMost(230), 65, 145, 255)
        else Color.argb((alphaBase * 0.65f).toInt().coerceIn(32, 175), 50, 60, 80)
        canvas.drawCircle(tx, ty, stickThumbRadius, fillPaint)
        strokePaint.strokeWidth = 1.8f
        strokePaint.color = Color.argb(if (active) 245 else (alphaBase * 0.70f).toInt().coerceIn(36, 190), 255, 255, 255)
        canvas.drawCircle(tx, ty, stickThumbRadius, strokePaint)

        textPaint.textSize = (stickThumbRadius * 0.68f).coerceAtLeast(16f)
        textPaint.color = Color.argb(if (active) 255 else (alphaBase * 0.85f).toInt().coerceIn(48, 210), 235, 242, 255)
        val fm = textPaint.fontMetrics
        canvas.drawText(label, tx, ty - (fm.ascent + fm.descent) * 0.5f, textPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (editMode) return handleEditTouch(event)

        val action = event.actionMasked
        val actionIndex = event.actionIndex
        var consumedAny = false

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                consumedAny = handlePointerDown(event.getPointerId(actionIndex), event.getX(actionIndex), event.getY(actionIndex))
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)
                    if (pid == leftStickPointerId) {
                        updateStickOffset(left = true, x, y); consumedAny = true
                    } else if (pid == rightStickPointerId) {
                        updateStickOffset(left = false, x, y); consumedAny = true
                    } else if (pointerDpad.containsKey(pid)) {
                        pointerDpad[pid] = hitTestDpadBits(x, y); consumedAny = true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                consumedAny = releasePointer(event.getPointerId(actionIndex))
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

    private fun handleEditTouch(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Find hit element to drag
                for (b in buttons) {
                    val hit = if (b.isPill) {
                        x in (b.cx - b.rx * 1.2f)..(b.cx + b.rx * 1.2f) && y in (b.cy - b.ry * 1.3f)..(b.cy + b.ry * 1.3f)
                    } else {
                        hypot((x - b.cx).toDouble(), (y - b.cy).toDouble()) <= b.rx * 1.25f
                    }
                    if (hit) {
                        draggingId = b.id; dragOffsetX = b.cx - x; dragOffsetY = b.cy - y; tapHaptic(); return true
                    }
                }
                if (hypot((x - dpadCx).toDouble(), (y - dpadCy).toDouble()) <= dpadRadius * 1.2f) {
                    draggingId = "DPAD"; dragOffsetX = dpadCx - x; dragOffsetY = dpadCy - y; tapHaptic(); return true
                }
                if (hypot((x - leftStickHomeX).toDouble(), (y - leftStickHomeY).toDouble()) <= stickRadius * 1.2f) {
                    draggingId = "STICK_L"; dragOffsetX = leftStickHomeX - x; dragOffsetY = leftStickHomeY - y; tapHaptic(); return true
                }
                if (hypot((x - rightStickHomeX).toDouble(), (y - rightStickHomeY).toDouble()) <= stickRadius * 1.2f) {
                    draggingId = "STICK_R"; dragOffsetX = rightStickHomeX - x; dragOffsetY = rightStickHomeY - y; tapHaptic(); return true
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val id = draggingId ?: return true
                val nx = ((x + dragOffsetX) / w).coerceIn(0.04f, 0.96f)
                val ny = ((y + dragOffsetY) / h).coerceIn(0.07f, 0.95f)
                customPos[id] = nx to ny
                layoutControls(w, h)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (draggingId != null) {
                    draggingId = null
                    onLayoutSaved(exportLayoutJson())
                }
            }
        }
        return true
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
                if (b.isTrigger) pointerTriggers[pid] = if (b.isLeftTrigger) 1 else 2 else pointerButtons[pid] = b.bit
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

        // Fixed or Dynamic Analog Stick
        if (dynamicAnalog) {
            if (x < width * 0.48f && leftStickPointerId == -1) {
                leftStickPointerId = pid
                leftStickBaseX = x
                leftStickBaseY = y
                leftStickDx = 0f
                leftStickDy = 0f
                tapHaptic()
                return true
            }
            if (x >= width * 0.52f && rightStickPointerId == -1) {
                rightStickPointerId = pid
                rightStickBaseX = x
                rightStickBaseY = y
                rightStickDx = 0f
                rightStickDy = 0f
                tapHaptic()
                return true
            }
        } else {
            if (leftStickPointerId == -1 && hypot((x - leftStickBaseX).toDouble(), (y - leftStickBaseY).toDouble()) <= stickRadius * 1.32f) {
                leftStickPointerId = pid; updateStickOffset(left = true, x, y); tapHaptic(); return true
            }
            if (rightStickPointerId == -1 && hypot((x - rightStickBaseX).toDouble(), (y - rightStickBaseY).toDouble()) <= stickRadius * 1.32f) {
                rightStickPointerId = pid; updateStickOffset(left = false, x, y); tapHaptic(); return true
            }
        }
        return false
    }

    private fun releasePointer(pid: Int): Boolean {
        var changed = false
        if (pointerButtons.remove(pid) != null) changed = true
        if (pointerTriggers.remove(pid) != null) changed = true
        if (pointerDpad.remove(pid) != null) changed = true
        if (pid == leftStickPointerId) {
            leftStickPointerId = -1; leftStickDx = 0f; leftStickDy = 0f
            leftStickBaseX = leftStickHomeX; leftStickBaseY = leftStickHomeY
            changed = true
        }
        if (pid == rightStickPointerId) {
            rightStickPointerId = -1; rightStickDx = 0f; rightStickDy = 0f
            rightStickBaseX = rightStickHomeX; rightStickBaseY = rightStickHomeY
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
        if (left) { leftStickDx = rawDx * scale; leftStickDy = rawDy * scale }
        else { rightStickDx = rawDx * scale; rightStickDy = rawDy * scale }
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

    private fun axisToInt16(deltaPx: Float, gain: Float = 1.0f): Int {
        val maxD = (stickRadius * 0.85f).coerceAtLeast(1f)
        val raw = (deltaPx / maxD).coerceIn(-1f, 1f)
        val absR = kotlin.math.abs(raw)
        if (absR < 0.06f) return 0
        val rescaled = ((absR - 0.06f) / 0.94f) * (if (raw < 0f) -1f else 1f)
        val boosted = (rescaled * gain).coerceIn(-1f, 1f)
        return (boosted * 32767f).toInt().coerceIn(-32767, 32767)
    }

    private fun dispatchIfChanged(force: Boolean) {
        val mask = computeButtonsMask()
        val lx = axisToInt16(leftStickDx, 1.0f)
        val ly = -axisToInt16(leftStickDy, 1.0f)
        val rx = axisToInt16(rightStickDx, 1.0f)
        // Kompensasi sensitivitas vertikal kamera game & jangkauan jempol landscape
        val ry = -axisToInt16(rightStickDy, 1.38f)
        val lt = if (pointerTriggers.values.any { it == 1 }) 65535 else 0
        val rt = if (pointerTriggers.values.any { it == 2 }) 65535 else 0
        if (!force && mask == lastMask && lx == lastLx && ly == lastLy && rx == lastRx && ry == lastRy && lt == lastLt && rt == lastRt) return
        lastMask = mask; lastLx = lx; lastLy = ly; lastRx = rx; lastRy = ry; lastLt = lt; lastRt = rt
        onStateChanged(mask, lx, ly, rx, ry, lt, rt)
    }

    private fun tapHaptic() {
        if (!hapticEnabled) return
        try { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) } catch (_: Exception) {}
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
