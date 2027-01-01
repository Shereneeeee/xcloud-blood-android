package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

data class PresetMeta(
    val id: String,
    val label: String,
    val desc: String
)

data class CustomThemeConfig(
    val clockPreset: String = "minimal_thin",
    val positionPreset: String = "center",
    val particlePreset: String = "aurora_dots",
    val effectPreset: String = "vignette_soft",
    val particlePresets: List<String> = listOf("aurora_dots"),
    val effectPresets: List<String> = listOf("vignette_soft"),
    val bgType: String = "none", // "none" | "image" | "gif"
    val bgPath: String = "",
    val cropZoom: Float = 1.0f,
    val cropPanX: Float = 0.0f,
    val cropPanY: Float = 0.0f,
    val bgDimAlpha: Float = 0.32f,
    val showClock: Boolean = true,
    val showDate: Boolean = true,
    val showUser: Boolean = true,
    val showMusic: Boolean = true,
    val screenSaverEnabled: Boolean = true
) {
    companion object {
        private const val PREFS_NAME = "custom_theme_prefs"

        val CLOCK_PRESETS: List<PresetMeta> = listOf(
            PresetMeta("minimal_thin", "Minimal Thin", "Tipis elegan ala konsol modern"),
            PresetMeta("bold_digital", "Bold Digital", "Angka tegas tebal berdaya tarik"),
            PresetMeta("vertical_stack", "Vertical Stack", "Jam atas • menit bawah besar"),
            PresetMeta("retro_pixel", "Retro Pixel", "Monospace kotak gaya 8-bit"),
            PresetMeta("cyber_neon", "Cyber Neon", "Glow cyan-biru futuristik"),
            PresetMeta("editorial_serif", "Editorial Serif", "Serif klasik majalah mewah"),
            PresetMeta("glass_pill", "Glass Pill", "Jam dalam kapsul kaca blur"),
            PresetMeta("outlined_stroke", "Outlined", "Bingkai neon tipis modern"),
            PresetMeta("split_accent", "Split Accent", "Jam putih • menit warna aksen"),
            PresetMeta("mono_terminal", "Terminal", "Gaya konsol kode [HH:MM:SS]"),
            PresetMeta("soft_rounded", "Soft Pastel", "Nuansa hangat lembut bulat"),
            PresetMeta("compact_inline", "Compact Line", "Jam & detik satu baris ringkas"),
            PresetMeta("big_hour_small_min", "Hero Hour", "Jam raksasa • menit kecil"),
            PresetMeta("roman_classic", "Roman Classic", "Angka Romawi eksklusif"),
            PresetMeta("japanese_kanji", "Tokyo Kanji", "Label 時 / 分 nuansa Jepang"),
            PresetMeta("dual_shadow", "Dual Shadow", "Bayangan ganda pop-art 3D")
        )

        val POSITION_PRESETS: List<PresetMeta> = listOf(
            PresetMeta("center", "Center", "Tengah layar seimbang"),
            PresetMeta("top_left", "Top Left", "Sudut kiri atas"),
            PresetMeta("top_center", "Top Center", "Tengah bagian atas"),
            PresetMeta("top_right", "Top Right", "Sudut kanan atas"),
            PresetMeta("bottom_left", "Bottom Left", "Sudut kiri bawah"),
            PresetMeta("bottom_center", "Bottom Center", "Tengah bagian bawah"),
            PresetMeta("bottom_right", "Bottom Right", "Sudut kanan bawah"),
            PresetMeta("center_left", "Center Left", "Tengah sisi kiri"),
            PresetMeta("center_right", "Center Right", "Tengah sisi kanan"),
            PresetMeta("upper_third_left", "Upper 1/3 L", "Sepertiga atas kiri"),
            PresetMeta("upper_third_center", "Upper 1/3 C", "Sepertiga atas tengah"),
            PresetMeta("upper_third_right", "Upper 1/3 R", "Sepertiga atas kanan"),
            PresetMeta("lower_third_left", "Lower 1/3 L", "Sepertiga bawah kiri"),
            PresetMeta("lower_third_center", "Lower 1/3 C", "Sepertiga bawah tengah"),
            PresetMeta("lower_third_right", "Lower 1/3 R", "Sepertiga bawah kanan"),
            PresetMeta("diagonal_split", "Cinema Split", "Geser diagonal estetik")
        )

        val PARTICLE_PRESETS: List<PresetMeta> = listOf(
            PresetMeta("none", "Tanpa Partikel", "Bersih fokus pada background"),
            PresetMeta("aurora_dots", "Aurora Dots", "Bintik cahaya melayang halus"),
            PresetMeta("snow_fall", "Snow Fall", "Salju putih turun perlahan"),
            PresetMeta("rising_embers", "Rising Embers", "Bara api naik menyala"),
            PresetMeta("star_warp", "Star Warp", "Bintang melaju dari tengah"),
            PresetMeta("sakura_petals", "Sakura Petals", "Kelopak merah muda berputar"),
            PresetMeta("neon_sparks", "Neon Sparks", "Percikan cyan listrik cepat"),
            PresetMeta("rain_streaks", "Rain Streaks", "Hujan miring sinematik"),
            PresetMeta("fireflies", "Fireflies", "Kunang-kunang berpendar acak"),
            PresetMeta("floating_hearts", "Floating Hearts", "Hati pastel mengapung"),
            PresetMeta("pixel_blocks", "Pixel Blocks", "Kotak 8-bit melayang"),
            PresetMeta("bubbles", "Glass Bubbles", "Gelembung transparan naik"),
            PresetMeta("gold_dust", "Gold Dust", "Debu emas berkilau mewah"),
            PresetMeta("matrix_rain", "Matrix Rain", "Garis digital hijau jatuh"),
            PresetMeta("confetti", "Confetti Pop", "Potongan warna ceria"),
            PresetMeta("ash_drift", "Ash Drift", "Abu lembut melayang santai")
        )

        val EFFECT_PRESETS: List<PresetMeta> = listOf(
            PresetMeta("none", "Tanpa Efek", "Warna asli background"),
            PresetMeta("vignette_soft", "Vignette Soft", "Tepi gelap lembut fokus"),
            PresetMeta("vignette_heavy", "Vignette Deep", "Fokus dramatis sudut gelap"),
            PresetMeta("scanlines_crt", "CRT Scanlines", "Garis retro layar monitor"),
            PresetMeta("bloom_glow", "Bloom Glow", "Pendaran cahaya halus atas"),
            PresetMeta("film_grain", "Film Grain", "Tekstur analog sinema"),
            PresetMeta("chromatic_edge", "Chromatic Edge", "Tepi merah-cyan bergeser"),
            PresetMeta("duotone_cyan", "Duotone Cyan", "Nuansa dingin cyberpunk"),
            PresetMeta("duotone_crimson", "Duotone Blood", "Nuansa merah gelap blood"),
            PresetMeta("duotone_amber", "Duotone Amber", "Nuansa emas senja hangat"),
            PresetMeta("blur_veil", "Frosted Veil", "Lapisan kabut kaca lembut"),
            PresetMeta("prism_border", "Prism Border", "Bingkai gradien neon halus"),
            PresetMeta("manga_ink_edge", "Manga Ink", "Coretan tinta hitam di tepi"),
            PresetMeta("comic_halftone", "Halftone Dots", "Titik komik retro di sudut"),
            PresetMeta("pulse_dim", "Pulse Dim", "Napasan cahaya perlahan"),
            PresetMeta("letterbox_cinema", "Letterbox", "Bar hitam atas-bawah film")
        )

        fun load(context: Context): CustomThemeConfig {
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val legacyP = sp.getString("particlePreset", "aurora_dots").orEmpty().ifBlank { "aurora_dots" }
            val legacyE = sp.getString("effectPreset", "vignette_soft").orEmpty().ifBlank { "vignette_soft" }
            val pCsv = sp.getString("particlePresets", "").orEmpty()
            val eCsv = sp.getString("effectPresets", "").orEmpty()
            val pList = if (pCsv.isNotBlank()) pCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("none") } else listOf(legacyP)
            val eList = if (eCsv.isNotBlank()) eCsv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("none") } else listOf(legacyE)
            return CustomThemeConfig(
                clockPreset = sp.getString("clockPreset", "minimal_thin").orEmpty().ifBlank { "minimal_thin" },
                positionPreset = sp.getString("positionPreset", "center").orEmpty().ifBlank { "center" },
                particlePreset = pList.firstOrNull().orEmpty().ifBlank { "none" },
                effectPreset = eList.firstOrNull().orEmpty().ifBlank { "none" },
                particlePresets = pList,
                effectPresets = eList,
                bgType = sp.getString("bgType", "none").orEmpty().ifBlank { "none" },
                bgPath = sp.getString("bgPath", "").orEmpty(),
                cropZoom = sp.getFloat("cropZoom", 1.0f).coerceIn(1.0f, 3.5f),
                cropPanX = sp.getFloat("cropPanX", 0.0f).coerceIn(-1.0f, 1.0f),
                cropPanY = sp.getFloat("cropPanY", 0.0f).coerceIn(-1.0f, 1.0f),
                bgDimAlpha = sp.getFloat("bgDimAlpha", 0.32f).coerceIn(0.0f, 0.85f),
                showClock = sp.getBoolean("showClock", true),
                showDate = sp.getBoolean("showDate", true),
                showUser = sp.getBoolean("showUser", true),
                showMusic = sp.getBoolean("showMusic", true),
                screenSaverEnabled = sp.getBoolean("screenSaverEnabled", true)
            )
        }

        fun save(context: Context, cfg: CustomThemeConfig) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString("clockPreset", cfg.clockPreset)
                .putString("positionPreset", cfg.positionPreset)
                .putString("particlePreset", cfg.particlePresets.firstOrNull().orEmpty().ifBlank { cfg.particlePreset })
                .putString("effectPreset", cfg.effectPresets.firstOrNull().orEmpty().ifBlank { cfg.effectPreset })
                .putString("particlePresets", cfg.particlePresets.filter { it.isNotBlank() }.distinct().joinToString(","))
                .putString("effectPresets", cfg.effectPresets.filter { it.isNotBlank() }.distinct().joinToString(","))
                .putString("bgType", cfg.bgType)
                .putString("bgPath", cfg.bgPath)
                .putFloat("cropZoom", cfg.cropZoom.coerceIn(1.0f, 3.5f))
                .putFloat("cropPanX", cfg.cropPanX.coerceIn(-1.0f, 1.0f))
                .putFloat("cropPanY", cfg.cropPanY.coerceIn(-1.0f, 1.0f))
                .putFloat("bgDimAlpha", cfg.bgDimAlpha.coerceIn(0.0f, 0.85f))
                .putBoolean("showClock", cfg.showClock)
                .putBoolean("showDate", cfg.showDate)
                .putBoolean("showUser", cfg.showUser)
                .putBoolean("showMusic", cfg.showMusic)
                .putBoolean("screenSaverEnabled", cfg.screenSaverEnabled)
                .apply()
        }

        fun toRoman(n: Int): String {
            if (n <= 0) return "0"
            val vals = intArrayOf(50, 40, 10, 9, 5, 4, 1)
            val syms = arrayOf("L", "XL", "X", "IX", "V", "IV", "I")
            var rem = n
            val sb = StringBuilder()
            for (i in vals.indices) {
                while (rem >= vals[i]) {
                    sb.append(syms[i])
                    rem -= vals[i]
                }
            }
            return sb.toString()
        }

        fun loadBackgroundDrawable(config: CustomThemeConfig, maxW: Int = 1920, maxH: Int = 1080): Drawable? {
            if (config.bgType == "none" || config.bgPath.isBlank()) return null
            val f = File(config.bgPath)
            if (!f.exists() || f.length() <= 0L) return null
            return try {
                if (Build.VERSION.SDK_INT >= 28 && config.bgType == "gif") {
                    val src = ImageDecoder.createSource(f)
                    val dr = ImageDecoder.decodeDrawable(src) { decoder, info, _ ->
                        val iw = info.size.width
                        val ih = info.size.height
                        if (iw > maxW || ih > maxH) {
                            val scale = min(maxW.toFloat() / iw, maxH.toFloat() / ih)
                            decoder.setTargetSize(max(1, (iw * scale).toInt()), max(1, (ih * scale).toInt()))
                        }
                    }
                    if (dr is AnimatedImageDrawable) {
                        dr.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        dr.start()
                    }
                    dr
                } else {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(f.absolutePath, opts)
                    var sample = 1
                    while (opts.outWidth / sample > maxW || opts.outHeight / sample > maxH) sample *= 2
                    val decOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    val bmp = BitmapFactory.decodeFile(f.absolutePath, decOpts) ?: return null
                    BitmapDrawable(null as android.content.res.Resources?, bmp)
                }
            } catch (_: Exception) {
                null
            }
        }

        fun applyCropMatrix(iv: ImageView, config: CustomThemeConfig) {
            val dr = iv.drawable ?: return
            val dw = dr.intrinsicWidth
            val dh = dr.intrinsicHeight
            val vw = iv.width
            val vh = iv.height
            if (dw <= 0 || dh <= 0 || vw <= 0 || vh <= 0) return

            iv.scaleType = ImageView.ScaleType.MATRIX
            val baseScale = max(vw.toFloat() / dw.toFloat(), vh.toFloat() / dh.toFloat())
            val totalScale = baseScale * config.cropZoom.coerceIn(1.0f, 3.5f)
            val scaledW = dw * totalScale
            val scaledH = dh * totalScale
            val maxTx = max(0f, (scaledW - vw) / 2f)
            val maxTy = max(0f, (scaledH - vh) / 2f)
            val tx = (vw - scaledW) / 2f + config.cropPanX.coerceIn(-1f, 1f) * maxTx
            val ty = (vh - scaledH) / 2f + config.cropPanY.coerceIn(-1f, 1f) * maxTy

            val m = Matrix()
            m.setScale(totalScale, totalScale)
            m.postTranslate(tx, ty)
            iv.imageMatrix = m
        }

        fun applyPositionLayout(
            view: View,
            presetId: String,
            parentW: Int,
            parentH: Int,
            padDp: (Int) -> Int
        ) {
            val lp = (view.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            lp.leftMargin = 0
            lp.rightMargin = 0
            lp.topMargin = 0
            lp.bottomMargin = 0

            val hPad = max(padDp(16), (parentW * 0.055f).toInt())
            val vPad = max(padDp(14), (parentH * 0.085f).toInt())
            val thirdTop = max(vPad, (parentH * 0.16f).toInt())
            val thirdBot = max(vPad, (parentH * 0.16f).toInt())

            when (presetId) {
                "top_left" -> { lp.gravity = Gravity.TOP or Gravity.START; lp.leftMargin = hPad; lp.topMargin = vPad }
                "top_center" -> { lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; lp.topMargin = vPad }
                "top_right" -> { lp.gravity = Gravity.TOP or Gravity.END; lp.rightMargin = hPad; lp.topMargin = vPad }
                "bottom_left" -> { lp.gravity = Gravity.BOTTOM or Gravity.START; lp.leftMargin = hPad; lp.bottomMargin = vPad }
                "bottom_center" -> { lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; lp.bottomMargin = vPad }
                "bottom_right" -> { lp.gravity = Gravity.BOTTOM or Gravity.END; lp.rightMargin = hPad; lp.bottomMargin = vPad }
                "center_left" -> { lp.gravity = Gravity.CENTER_VERTICAL or Gravity.START; lp.leftMargin = hPad }
                "center_right" -> { lp.gravity = Gravity.CENTER_VERTICAL or Gravity.END; lp.rightMargin = hPad }
                "upper_third_left" -> { lp.gravity = Gravity.TOP or Gravity.START; lp.leftMargin = hPad; lp.topMargin = thirdTop }
                "upper_third_center" -> { lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; lp.topMargin = thirdTop }
                "upper_third_right" -> { lp.gravity = Gravity.TOP or Gravity.END; lp.rightMargin = hPad; lp.topMargin = thirdTop }
                "lower_third_left" -> { lp.gravity = Gravity.BOTTOM or Gravity.START; lp.leftMargin = hPad; lp.bottomMargin = thirdBot }
                "lower_third_center" -> { lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; lp.bottomMargin = thirdBot }
                "lower_third_right" -> { lp.gravity = Gravity.BOTTOM or Gravity.END; lp.rightMargin = hPad; lp.bottomMargin = thirdBot }
                "diagonal_split" -> {
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.leftMargin = max(hPad, (parentW * 0.12f).toInt())
                    lp.topMargin = max(vPad, (parentH * 0.18f).toInt())
                }
                else -> { lp.gravity = Gravity.CENTER }
            }
            view.layoutParams = lp
        }

        fun contentGravityForPosition(presetId: String): Int = when {
            presetId.endsWith("_left") || presetId == "diagonal_split" -> Gravity.START
            presetId.endsWith("_right") -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }

        fun applyClockStyle(
            clockTv: TextView,
            dateTv: TextView,
            clockBox: LinearLayout,
            presetId: String,
            accentColor: Int,
            now: Date,
            scale: Float = 1.0f,
            dp: (Int) -> Int
        ) {
            val hh = SimpleDateFormat("HH", Locale.getDefault()).format(now)
            val mm = SimpleDateFormat("mm", Locale.getDefault()).format(now)
            val ss = SimpleDateFormat("ss", Locale.getDefault()).format(now)
            val dateStr = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("id", "ID")).format(now)

            clockBox.background = null
            clockBox.setPadding(0, 0, 0, 0)
            clockTv.setShadowLayer(10f * scale, 0f, 3f * scale, Color.parseColor("#88000000"))
            clockTv.letterSpacing = 0.0f
            clockTv.setTextColor(Color.WHITE)
            clockTv.includeFontPadding = false
            clockTv.setSingleLine(presetId != "vertical_stack")
            clockTv.maxLines = if (presetId == "vertical_stack") 2 else 1
            clockTv.ellipsize = null
            clockTv.setHorizontallyScrolling(false)
            clockTv.setPadding(dp(10), dp(4), dp(10), dp(4))
            clockTv.layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            dateTv.text = dateStr
            dateTv.textSize = 12.5f * scale
            dateTv.setTextColor(Color.parseColor("#FFD2E2F8"))
            dateTv.typeface = Typeface.DEFAULT

            when (presetId) {
                "minimal_thin" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 54f * scale
                    clockTv.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                    clockTv.letterSpacing = 0.06f
                }
                "bold_digital" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 56f * scale
                    clockTv.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                    clockTv.letterSpacing = -0.02f
                }
                "vertical_stack" -> {
                    clockTv.text = "$hh\n$mm"
                    clockTv.textSize = 46f * scale
                    clockTv.setLineSpacing(0f, 0.84f)
                    clockTv.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                }
                "retro_pixel" -> {
                    clockTv.text = "$hh:$mm:$ss"
                    clockTv.textSize = 25f * scale
                    clockTv.typeface = Typeface.MONOSPACE
                    clockTv.letterSpacing = 0.03f
                    clockTv.setTextColor(Color.parseColor("#FFFDE68A"))
                    clockTv.setShadowLayer(0f, 3f * scale, 3f * scale, Color.parseColor("#FF78350F"))
                }
                "cyber_neon" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 52f * scale
                    clockTv.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    clockTv.setTextColor(Color.parseColor("#FFE0F2FE"))
                    clockTv.setShadowLayer(20f * scale, 0f, 0f, Color.parseColor("#FF38BDF8"))
                    clockTv.letterSpacing = 0.08f
                }
                "editorial_serif" -> {
                    clockTv.text = "$hh.$mm"
                    clockTv.textSize = 54f * scale
                    clockTv.typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                    dateTv.typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
                }
                "glass_pill" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 44f * scale
                    clockTv.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    clockBox.setPadding(dp((20 * scale).toInt()), dp((12 * scale).toInt()), dp((20 * scale).toInt()), dp((12 * scale).toInt()))
                    clockBox.background = GradientDrawable().apply {
                        setColor(Color.parseColor("#55081120"))
                        cornerRadius = dp((22 * scale).toInt()).toFloat()
                        setStroke(dp(1), Color.parseColor("#55FFFFFF"))
                    }
                }
                "outlined_stroke" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 46f * scale
                    clockTv.typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
                    clockBox.setPadding(dp((18 * scale).toInt()), dp((10 * scale).toInt()), dp((18 * scale).toInt()), dp((10 * scale).toInt()))
                    clockBox.background = GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = dp((14 * scale).toInt()).toFloat()
                        setStroke(dp(2), accentColor)
                    }
                }
                "split_accent" -> {
                    val txt = "$hh:$mm"
                    val sp = SpannableString(txt)
                    sp.setSpan(ForegroundColorSpan(accentColor), 3, txt.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    clockTv.text = sp
                    clockTv.textSize = 54f * scale
                    clockTv.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                }
                "mono_terminal" -> {
                    clockTv.text = "[$hh:$mm:$ss]"
                    clockTv.textSize = 23f * scale
                    clockTv.typeface = Typeface.MONOSPACE
                    clockTv.setTextColor(Color.parseColor("#FF86EFAC"))
                    dateTv.text = "> $dateStr"
                    dateTv.typeface = Typeface.MONOSPACE
                    dateTv.setTextColor(Color.parseColor("#FF4ADE80"))
                }
                "soft_rounded" -> {
                    clockTv.text = "$hh : $mm"
                    clockTv.textSize = 46f * scale
                    clockTv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    clockTv.setTextColor(Color.parseColor("#FFFCE7F3"))
                    clockTv.setShadowLayer(12f * scale, 0f, 3f * scale, Color.parseColor("#AAEC4899"))
                }
                "compact_inline" -> {
                    clockTv.text = "$hh:$mm:$ss"
                    clockTv.textSize = 27f * scale
                    clockTv.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                    clockTv.letterSpacing = 0.04f
                }
                "big_hour_small_min" -> {
                    val txt = "$hh $mm"
                    val sp = SpannableString(txt)
                    sp.setSpan(RelativeSizeSpan(0.56f), 3, txt.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(ForegroundColorSpan(Color.parseColor("#FFD2E2F8")), 3, txt.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    clockTv.text = sp
                    clockTv.textSize = 52f * scale
                    clockTv.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                }
                "roman_classic" -> {
                    val hInt = hh.toIntOrNull() ?: 0
                    val mInt = mm.toIntOrNull() ?: 0
                    val hRom = if (hInt == 0) "XII" else toRoman(if (hInt > 12) hInt - 12 else hInt)
                    clockTv.text = "$hRom • ${toRoman(mInt)}"
                    clockTv.textSize = 24f * scale
                    clockTv.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                    clockTv.letterSpacing = 0.08f
                }
                "japanese_kanji" -> {
                    val sp = SpannableString("${hh}時${mm}分")
                    sp.setSpan(RelativeSizeSpan(0.45f), 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(RelativeSizeSpan(0.45f), 5, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(ForegroundColorSpan(accentColor), 2, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    sp.setSpan(ForegroundColorSpan(accentColor), 5, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    clockTv.text = sp
                    clockTv.textSize = 33f * scale
                    clockTv.typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
                }
                "dual_shadow" -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 54f * scale
                    clockTv.typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
                    clockTv.setTextColor(Color.WHITE)
                    clockTv.setShadowLayer(0f, 5f * scale, 5f * scale, accentColor)
                }
                else -> {
                    clockTv.text = "$hh:$mm"
                    clockTv.textSize = 54f * scale
                    clockTv.typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
                }
            }
            clockTv.requestLayout()
            clockBox.requestLayout()
        }
    }
}

class CustomThemeRenderer {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val rect = RectF()
    private val count = 44
    private val px = FloatArray(count)
    private val py = FloatArray(count)
    private val pSpeed = FloatArray(count)
    private val pSize = FloatArray(count)
    private val pSeed = FloatArray(count)
    private var inited = false

    private fun ensureInit(w: Float, h: Float) {
        if (inited || w <= 1f || h <= 1f) return
        inited = true
        for (i in 0 until count) {
            val s = (i * 0.6180339f) % 1f
            px[i] = ((i * 73 % 100) / 100f) * w
            py[i] = ((i * 41 % 100) / 100f) * h
            pSpeed[i] = 0.55f + (s * 1.15f)
            pSize[i] = 2.5f + ((i * 19 % 10) / 10f) * 6.5f
            pSeed[i] = (i * 1.37f)
        }
    }

    fun drawParticlesList(canvas: Canvas, w: Float, h: Float, presets: List<String>, t: Float, accentColor: Int) {
        for (p in presets) {
            if (p.isNotBlank() && p != "none") drawParticles(canvas, w, h, p, t, accentColor)
        }
    }

    fun drawEffectsList(canvas: Canvas, w: Float, h: Float, presets: List<String>, t: Float, accentColor: Int) {
        for (e in presets) {
            if (e.isNotBlank() && e != "none") drawEffect(canvas, w, h, e, t, accentColor)
        }
    }

    fun drawParticles(canvas: Canvas, w: Float, h: Float, preset: String, t: Float, accentColor: Int) {
        if (preset == "none") return
        ensureInit(w, h)
        when (preset) {
            "aurora_dots" -> {
                for (i in 0 until count) {
                    val x = (px[i] + sin(t * 0.5f + pSeed[i]) * 28f + w) % w
                    val y = (py[i] - t * 14f * pSpeed[i] % h + h) % h
                    val a = (80 + 120 * (0.5f + 0.5f * sin(t * 1.8f + pSeed[i]))).toInt()
                    paint.color = Color.argb(a, 186, 230, 253)
                    canvas.drawCircle(x, y, pSize[i] * 0.65f, paint)
                }
            }
            "snow_fall" -> {
                for (i in 0 until count) {
                    val x = (px[i] + sin(t * 0.9f + pSeed[i]) * 36f + w) % w
                    val y = (py[i] + t * 44f * pSpeed[i]) % h
                    paint.color = Color.argb(185, 248, 250, 252)
                    canvas.drawCircle(x, y, pSize[i] * 0.72f, paint)
                }
            }
            "rising_embers" -> {
                for (i in 0 until count) {
                    val x = (px[i] + sin(t * 1.7f + pSeed[i]) * 24f + w) % w
                    val y = (py[i] - t * 62f * pSpeed[i] % h + h) % h
                    val hot = (i % 2 == 0)
                    paint.color = if (hot) Color.argb(210, 251, 146, 60) else Color.argb(190, 239, 68, 68)
                    canvas.drawCircle(x, y, pSize[i] * 0.55f, paint)
                }
            }
            "star_warp" -> {
                val cx = w * 0.5f
                val cy = h * 0.5f
                strokePaint.strokeWidth = 2.2f
                for (i in 0 until count) {
                    val ang = pSeed[i] * 4.5f
                    val dist = ((t * 0.45f * pSpeed[i] + (i / count.toFloat())) % 1f)
                    val r0 = dist * dist * max(w, h) * 0.65f
                    val r1 = r0 + 8f + dist * 34f
                    strokePaint.color = Color.argb((dist * 220f).toInt().coerceIn(0, 230), 226, 232, 240)
                    canvas.drawLine(
                        cx + cos(ang) * r0, cy + sin(ang) * r0,
                        cx + cos(ang) * r1, cy + sin(ang) * r1,
                        strokePaint
                    )
                }
            }
            "sakura_petals" -> {
                for (i in 0 until 28) {
                    val x = (px[i] + t * 28f * pSpeed[i] + sin(t * 1.4f + pSeed[i]) * 30f) % w
                    val y = (py[i] + t * 38f * pSpeed[i]) % h
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(t * 45f * pSpeed[i] + pSeed[i] * 30f)
                    paint.color = Color.argb(195, 251, 207, 232)
                    rect.set(-pSize[i] * 1.1f, -pSize[i] * 0.55f, pSize[i] * 1.1f, pSize[i] * 0.55f)
                    canvas.drawOval(rect, paint)
                    canvas.restore()
                }
            }
            "neon_sparks" -> {
                strokePaint.strokeWidth = 2.4f
                for (i in 0 until 32) {
                    val x = (px[i] + t * 90f * pSpeed[i]) % w
                    val y = (py[i] + cos(t * 2f + pSeed[i]) * 26f + h) % h
                    strokePaint.color = if (i % 2 == 0) Color.argb(200, 56, 189, 248) else Color.argb(190, 192, 132, 252)
                    canvas.drawLine(x, y, x - 16f, y - 4f, strokePaint)
                }
            }
            "rain_streaks" -> {
                strokePaint.strokeWidth = 1.8f
                strokePaint.color = Color.argb(115, 186, 230, 253)
                for (i in 0 until count) {
                    val x = (px[i] - t * 68f * pSpeed[i] % w + w) % w
                    val y = (py[i] + t * 240f * pSpeed[i]) % h
                    canvas.drawLine(x, y, x - 10f, y + 28f, strokePaint)
                }
            }
            "fireflies" -> {
                for (i in 0 until 24) {
                    val x = (px[i] + sin(t * 0.6f + pSeed[i]) * 48f + w) % w
                    val y = (py[i] + cos(t * 0.5f + pSeed[i] * 1.3f) * 32f + h) % h
                    val pulse = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * 2.4f + pSeed[i]))
                    paint.color = Color.argb((pulse * 85).toInt(), 250, 204, 21)
                    canvas.drawCircle(x, y, pSize[i] * 2.3f, paint)
                    paint.color = Color.argb((pulse * 225).toInt(), 254, 240, 138)
                    canvas.drawCircle(x, y, pSize[i] * 0.55f, paint)
                }
            }
            "floating_hearts" -> {
                for (i in 0 until 20) {
                    val x = (px[i] + sin(t * 0.8f + pSeed[i]) * 26f + w) % w
                    val y = (py[i] - t * 34f * pSpeed[i] % h + h) % h
                    val s = pSize[i] * 0.9f
                    paint.color = Color.argb(165, 244, 114, 182)
                    path.reset()
                    path.moveTo(x, y + s * 0.6f)
                    path.cubicTo(x - s * 1.3f, y - s * 0.3f, x - s * 0.6f, y - s * 1.2f, x, y - s * 0.4f)
                    path.cubicTo(x + s * 0.6f, y - s * 1.2f, x + s * 1.3f, y - s * 0.3f, x, y + s * 0.6f)
                    canvas.drawPath(path, paint)
                }
            }
            "pixel_blocks" -> {
                for (i in 0 until 30) {
                    val x = (px[i] + sin(t * 0.7f + pSeed[i]) * 20f + w) % w
                    val y = (py[i] - t * 28f * pSpeed[i] % h + h) % h
                    val s = (pSize[i] * 1.4f).toInt().coerceAtLeast(6).toFloat()
                    paint.color = if (i % 3 == 0) Color.argb(165, 96, 165, 250)
                    else if (i % 3 == 1) Color.argb(165, 250, 204, 21)
                    else Color.argb(150, 52, 211, 153)
                    canvas.drawRect(x, y, x + s, y + s, paint)
                }
            }
            "bubbles" -> {
                strokePaint.strokeWidth = 2f
                for (i in 0 until 24) {
                    val x = (px[i] + sin(t * 0.65f + pSeed[i]) * 22f + w) % w
                    val y = (py[i] - t * 30f * pSpeed[i] % h + h) % h
                    val r = pSize[i] * 2.1f
                    paint.color = Color.argb(32, 224, 242, 254)
                    canvas.drawCircle(x, y, r, paint)
                    strokePaint.color = Color.argb(120, 224, 242, 254)
                    canvas.drawCircle(x, y, r, strokePaint)
                }
            }
            "gold_dust" -> {
                for (i in 0 until count) {
                    val x = (px[i] + sin(t * 0.4f + pSeed[i]) * 18f + w) % w
                    val y = (py[i] - t * 18f * pSpeed[i] % h + h) % h
                    val a = (60 + 165 * (0.5f + 0.5f * sin(t * 3.1f + pSeed[i]))).toInt()
                    paint.color = Color.argb(a, 253, 224, 71)
                    canvas.drawCircle(x, y, pSize[i] * 0.5f, paint)
                }
            }
            "matrix_rain" -> {
                strokePaint.strokeWidth = 2.6f
                for (i in 0 until 34) {
                    val x = ((i * (w / 34f)) + 8f)
                    val y = (py[i] + t * 145f * pSpeed[i]) % (h + 60f) - 30f
                    strokePaint.color = Color.argb(150, 74, 222, 128)
                    canvas.drawLine(x, y, x, y - 34f, strokePaint)
                    paint.color = Color.argb(230, 187, 247, 208)
                    canvas.drawCircle(x, y, 2.5f, paint)
                }
            }
            "confetti" -> {
                val cols = intArrayOf(
                    Color.argb(200, 244, 63, 94),
                    Color.argb(200, 56, 189, 248),
                    Color.argb(200, 250, 204, 21),
                    Color.argb(200, 168, 85, 247)
                )
                for (i in 0 until 32) {
                    val x = (px[i] + sin(t * 1.1f + pSeed[i]) * 30f + w) % w
                    val y = (py[i] + t * 52f * pSpeed[i]) % h
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(t * 120f * pSpeed[i] + pSeed[i] * 40f)
                    paint.color = cols[i % cols.size]
                    canvas.drawRect(-6f, -3f, 6f, 3f, paint)
                    canvas.restore()
                }
            }
            "ash_drift" -> {
                for (i in 0 until count) {
                    val x = (px[i] + t * 20f * pSpeed[i] + sin(t * 0.6f + pSeed[i]) * 18f) % w
                    val y = (py[i] + t * 12f * pSpeed[i]) % h
                    paint.color = Color.argb(115, 203, 213, 225)
                    canvas.drawCircle(x, y, pSize[i] * 0.6f, paint)
                }
            }
            else -> {
                paint.color = Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                for (i in 0 until 20) {
                    canvas.drawCircle(px[i], py[i], pSize[i] * 0.6f, paint)
                }
            }
        }
    }

    fun drawEffect(canvas: Canvas, w: Float, h: Float, preset: String, t: Float, accentColor: Int) {
        if (preset == "none") return
        when (preset) {
            "vignette_soft" -> {
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.5f, max(w, h) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#66020617")),
                    floatArrayOf(0.45f, 1.0f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            "vignette_heavy" -> {
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.5f, max(w, h) * 0.65f,
                    intArrayOf(Color.TRANSPARENT, Color.parseColor("#C2020617")),
                    floatArrayOf(0.32f, 1.0f), Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            "scanlines_crt" -> {
                paint.color = Color.argb(46, 0, 0, 0)
                var y = 0f
                while (y < h) {
                    canvas.drawRect(0f, y, w, y + 2.5f, paint)
                    y += 7f
                }
            }
            "bloom_glow" -> {
                paint.shader = RadialGradient(
                    w * 0.5f, h * 0.1f, w * 0.65f,
                    intArrayOf(Color.argb(72, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)), Color.TRANSPARENT),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
            "film_grain" -> {
                paint.color = Color.argb(26, 255, 255, 255)
                val step = ((t * 60f).toInt() * 17)
                for (i in 0 until 120) {
                    val gx = ((i * 97 + step) % w.toInt().coerceAtLeast(1)).toFloat()
                    val gy = ((i * 53 + step * 3) % h.toInt().coerceAtLeast(1)).toFloat()
                    canvas.drawRect(gx, gy, gx + 2f, gy + 2f, paint)
                }
            }
            "chromatic_edge" -> {
                strokePaint.strokeWidth = 10f
                strokePaint.color = Color.argb(75, 239, 68, 68)
                canvas.drawRect(5f, 5f, w - 5f, h - 5f, strokePaint)
                strokePaint.strokeWidth = 6f
                strokePaint.color = Color.argb(75, 56, 189, 248)
                canvas.drawRect(12f, 12f, w - 12f, h - 12f, strokePaint)
            }
            "duotone_cyan" -> {
                paint.color = Color.argb(58, 14, 165, 233)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            "duotone_crimson" -> {
                paint.color = Color.argb(66, 190, 18, 60)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            "duotone_amber" -> {
                paint.color = Color.argb(58, 217, 119, 6)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            "blur_veil" -> {
                paint.color = Color.argb(58, 226, 232, 240)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            "prism_border" -> {
                strokePaint.strokeWidth = 8f
                strokePaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    intArrayOf(Color.parseColor("#8838BDF8"), Color.parseColor("#88A855F7"), Color.parseColor("#88F43F5E")),
                    null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(4f, 4f, w - 4f, h - 4f, strokePaint)
                strokePaint.shader = null
            }
            "manga_ink_edge" -> {
                paint.color = Color.argb(210, 8, 8, 10)
                canvas.drawRect(0f, 0f, 20f, h, paint)
                canvas.drawRect(w - 20f, 0f, w, h, paint)
                for (i in 0 until 18) {
                    val ly = (i / 18f) * h
                    val len = 26f + ((i * 29) % 46)
                    canvas.drawRect(0f, ly, len, ly + 4f + (i % 4), paint)
                    canvas.drawRect(w - len, ly + 8f, w, ly + 12f + (i % 5), paint)
                }
            }
            "comic_halftone" -> {
                paint.color = Color.argb(42, 0, 0, 0)
                var x = 16f
                while (x < w) {
                    var y = 16f
                    while (y < h) {
                        val edge = min(min(x, w - x), min(y, h - y))
                        if (edge < 140f) {
                            val r = ((140f - edge) / 140f) * 6.5f
                            canvas.drawCircle(x, y, r, paint)
                        }
                        y += 28f
                    }
                    x += 28f
                }
            }
            "pulse_dim" -> {
                val a = (30 + 65 * (0.5f + 0.5f * sin(t * 1.15f))).toInt()
                paint.color = Color.argb(a, 2, 6, 23)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
            "letterbox_cinema" -> {
                val bar = h * 0.085f
                paint.color = Color.BLACK
                canvas.drawRect(0f, 0f, w, bar, paint)
                canvas.drawRect(0f, h - bar, w, h, paint)
            }
        }
    }
}
