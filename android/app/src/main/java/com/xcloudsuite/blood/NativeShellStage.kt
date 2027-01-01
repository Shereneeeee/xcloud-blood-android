package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.TextView
import java.util.Locale
import kotlin.concurrent.thread

interface NativeShellCallbacks {
    fun onLaunchGame(game: XCloudGameItem)
    fun onOpenWebLogin()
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

    private val contentHost = FrameLayout(context)
    private val navPillMap = mutableMapOf<String, TextView>()
    private val miniAvatarHost = FrameLayout(context)
    private var miniAvatarNameTv: TextView? = null
    private var activeTab = "beranda"
    private var selectedCategory = "Semua"
    private var searchQuery = ""
    private var games: List<XCloudGameItem> = catalogClient.loadCachedCatalog()

    private fun dp(v: Int): Int = (v * context.resources.displayMetrics.density).toInt()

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
        rootView.visibility = View.GONE
    }

    private fun accentColorInt(): Int {
        val (_, hex, _) = callbacks.getProfileMeta()
        return try { Color.parseColor(hex) } catch (_: Exception) { Color.parseColor("#3B82F6") }
    }

    private fun buildChrome() {
        val shell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(10))
        }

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
        contentHost.removeAllViews()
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
    private fun buildBerandaTab(): View {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
        }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(18))
        }

        val auth = callbacks.getAuthState()
        val featured = games.firstOrNull() ?: catalogClient.getCuratedFallbackCatalog().first()
        val accent = accentColorInt()

        // Hero Banner
        val hero = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(135, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.parseColor("#B00B1528"),
                    Color.parseColor("#D0070D19")
                )
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), Color.parseColor("#38FFFFFF"))
            }
        }
        val heroLeft = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val badgeRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heroBadge = makeChip(if (auth.signedIn) "TERHUBUNG • ${auth.gamertag}" else "FEATURED • ${featured.badge}", "#33FFFFFF", "#FFFFFFFF")
        badgeRow.addView(heroBadge)
        if (!auth.signedIn) {
            val loginMini = makeChip("Login Microsoft", "#443B82F6", "#FFDCEBFF").apply {
                setOnClickListener { callbacks.onOpenWebLogin() }
            }
            badgeRow.addView(loginMini, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) })
        }
        heroLeft.addView(badgeRow)

        val heroTitle = TextView(context).apply {
            text = featured.title
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(2))
        }
        heroLeft.addView(heroTitle)

        val heroSub = TextView(context).apply {
            text = "${featured.publisher} • ${featured.category} • Siap streaming di ruang profil terisolasi"
            setTextColor(Color.parseColor("#FFC5D6EC"))
            textSize = 11.5f
            setPadding(0, 0, 0, dp(12))
        }
        heroLeft.addView(heroSub)

        val heroBtns = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val playBtn = TextView(context).apply {
            text = "▶  Mainkan Sekarang"
            setTextColor(Color.parseColor("#FF08101C"))
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(8), dp(18), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(18).toFloat()
            }
            setOnClickListener { callbacks.onLaunchGame(featured) }
        }
        heroBtns.addView(playBtn)

        val browseBtn = TextView(context).apply {
            text = "Lihat Library"
            setTextColor(Color.parseColor("#FFE2E8F0"))
            textSize = 12f
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFFFFF"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            setOnClickListener {
                activeTab = "library"
                updateNavStyles()
                renderActiveTab(animate = true)
            }
        }
        heroBtns.addView(browseBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { leftMargin = dp(10) })
        heroLeft.addView(heroBtns)

        hero.addView(heroLeft, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(hero, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) })

        // Category Rails matching xCloud sections
        val rails = listOf(
            "Populer di Cloud" to games.filter { it.category == "Populer" || it.category == "Gratis" }.ifEmpty { games },
            "Gratis Dimainkan" to games.filter { it.category == "Gratis" }.ifEmpty { games.take(4) },
            "Aksi & Shooter" to games.filter { it.category == "Aksi" }.ifEmpty { games.take(4) },
            "Balapan & Simulasi" to games.filter { it.category == "Balapan" }.ifEmpty { games.take(4) },
            "RPG & Petualangan" to games.filter { it.category == "RPG" }.ifEmpty { games.take(4) },
            "Santai & Keluarga" to games.filter { it.category == "Santai" }.ifEmpty { games.take(4) },
            "Baru Ditambahkan" to games.filter { it.category == "Baru" }.ifEmpty { games.takeLast(4) }
        )

        for ((railTitle, list) in rails) {
            if (list.isEmpty()) continue
            val header = TextView(context).apply {
                text = railTitle
                setTextColor(Color.WHITE)
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(2), dp(6), 0, dp(8))
            }
            col.addView(header)

            val hScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                clipToPadding = false
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for ((idx, g) in list.take(12).withIndex()) {
                val card = buildGameCard(g, 168, 96)
                row.addView(card, LinearLayout.LayoutParams(dp(168), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    if (idx > 0) leftMargin = dp(10)
                })
            }
            hScroll.addView(row)
            col.addView(hScroll, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) })
        }

        scroll.addView(col)
        return scroll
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

        fun rebuildGrid() {
            gridContainer.removeAllViews()
            val q = searchQuery.trim().lowercase(Locale.ROOT)
            val filtered = games.filter { g ->
                val catOk = (selectedCategory == "Semua" || g.category.equals(selectedCategory, ignoreCase = true))
                val qOk = (q.isEmpty() || g.title.lowercase(Locale.ROOT).contains(q) || g.publisher.lowercase(Locale.ROOT).contains(q))
                catOk && qOk
            }
            if (filtered.isEmpty()) {
                val empty = TextView(context).apply {
                    text = "Tidak ada game yang cocok dengan filter."
                    setTextColor(Color.parseColor("#FF9FB2CC"))
                    textSize = 13f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(28), 0, dp(28))
                }
                gridContainer.addView(empty)
                return
            }

            val cols = 4
            var idx = 0
            while (idx < filtered.size) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                }
                for (c in 0 until cols) {
                    if (idx < filtered.size) {
                        val card = buildGameCard(filtered[idx], 0, 88)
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
                rebuildGrid()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        rebuildGrid()
        gridScroll.addView(gridContainer)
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
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(20))
        }

        val currentRegionIp = callbacks.getSavedRegionIp()
        val currentUa = callbacks.getSavedUaMode()

        // Group 1: Region Bypass
        col.addView(buildSectionCard("Region Bypass (X-Forwarded-For)") {
            val regions = listOf(
                "Auto" to "",
                "US" to "104.244.42.1",
                "Japan" to "103.5.140.1",
                "Korea" to "211.233.1.1",
                "Singapore" to "103.21.244.1",
                "Germany" to "85.214.132.117",
                "Brazil" to "177.67.82.1"
            )
            val rowScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val accent = accentColorInt()
            for ((i, pair) in regions.withIndex()) {
                val (label, ip) = pair
                val active = (currentRegionIp == ip)
                val pill = TextView(context).apply {
                    text = label
                    textSize = 11.5f
                    setTextColor(if (active) Color.WHITE else Color.parseColor("#FFBDD0E8"))
                    typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    background = GradientDrawable().apply {
                        setColor(if (active) Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.parseColor("#18FFFFFF"))
                        cornerRadius = dp(12).toFloat()
                        setStroke(dp(1), Color.parseColor(if (active) "#88FFFFFF" else "#26FFFFFF"))
                    }
                    setOnClickListener {
                        callbacks.onSelectRegion(label, ip)
                        renderActiveTab(animate = false)
                    }
                }
                row.addView(pill, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (i > 0) leftMargin = dp(8) })
            }
            rowScroll.addView(row)
            addView(rowScroll)
        })

        val curSet = callbacks.getStreamSettings()
        val accentClr = accentColorInt()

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
        return scroll
    }

    // =========================================================================
    // TAB 4: PROFILE (Active Profile + Xbox Auth Status + Switch/Manage + Credit)
    // =========================================================================
    private fun buildProfileTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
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
            val loginBtn = TextView(context).apply {
                text = if (auth.signedIn) "Refresh Login WebView" else "Login via WebView"
                setTextColor(Color.WHITE)
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF2563EB"))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { callbacks.onOpenWebLogin() }
            }
            row.addView(loginBtn)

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

        // Credit Footer Card
        col.addView(buildSectionCard("Tentang & Developer") {
            val credit = TextView(context).apply {
                text = "xCloud Suite Blood v${callbacks.getAppVersion()} • Native Shell Tahap 1\nDeveloper: Shereneeeee (github.com/Shereneeeee)"
                setTextColor(Color.parseColor("#FFA9BBD4"))
                textSize = 11.5f
            }
            addView(credit)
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
                thread {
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
