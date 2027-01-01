package com.xcloudsuite.blood

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class XCloudGameItem(
    val id: String,
    val title: String,
    val slug: String,
    val category: String,
    val publisher: String,
    val badge: String,
    val accentHex: String,
    val imageUrl: String = "",
    val launchUrl: String,
    val isOwned: Boolean = false
)

class XboxCatalogClient(private val context: Context) {
    private val tag = "XboxCatalogClient"
    private val cachePrefs = "xcloud_catalog_cache"

    private val imageCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    companion object {
        val CATEGORIES = listOf(
            "Semua",
            "Gratis",
            "Milikmu",
            "Populer",
            "Aksi & Shooter",
            "RPG & Petualangan",
            "Balapan & Olahraga",
            "Santai & Simulasi",
            "Lainnya"
        )

        // SIGL publik resmi Xbox Game Pass / xCloud
        private const val SIGL_CLOUD_POPULAR = "29a81209-df6f-41fd-a528-2ae6b91f719c"
        private const val MARKET = "US"
        private const val LANG = "en-US"
    }

    fun getCuratedFallbackCatalog(): List<XCloudGameItem> = listOf(
        XCloudGameItem(
            id = "BT5P2X999VH2",
            title = "Fortnite",
            slug = "fortnite",
            category = "Gratis",
            publisher = "Epic Games",
            badge = "FREE TO PLAY",
            accentHex = "#38BDF8",
            launchUrl = "https://www.xbox.com/play/games/fortnite/BT5P2X999VH2"
        ),
        XCloudGameItem(
            id = "9NNX1VVR3KNQ",
            title = "Call of Duty: Warzone",
            slug = "call-of-duty-warzone",
            category = "Aksi",
            publisher = "Activision",
            badge = "POPULER",
            accentHex = "#F59E0B",
            launchUrl = "https://www.xbox.com/play/games/call-of-duty-warzone/9NNX1VVR3KNQ"
        ),
        XCloudGameItem(
            id = "9NNFG8BQRCXL",
            title = "Forza Horizon 5",
            slug = "forza-horizon-5",
            category = "Balapan",
            publisher = "Xbox Game Studios",
            badge = "1080P 60FPS",
            accentHex = "#EC4899",
            launchUrl = "https://www.xbox.com/play/games/forza-horizon-5/9NNFG8BQRCXL"
        ),
        XCloudGameItem(
            id = "9P90M69F22N2",
            title = "Halo Infinite",
            slug = "halo-infinite",
            category = "Aksi",
            publisher = "Halo Studios",
            badge = "POPULER",
            accentHex = "#22C55E",
            launchUrl = "https://www.xbox.com/play/games/halo-infinite/9P90M69F22N2"
        ),
        XCloudGameItem(
            id = "9MWPM2CQNLHN",
            title = "Starfield",
            slug = "starfield",
            category = "RPG",
            publisher = "Bethesda",
            badge = "BARU",
            accentHex = "#8B5CF6",
            launchUrl = "https://www.xbox.com/play/games/starfield/9MWPM2CQNLHN"
        ),
        XCloudGameItem(
            id = "9N5S2267X86B",
            title = "Minecraft Legends",
            slug = "minecraft-legends",
            category = "Santai",
            publisher = "Mojang",
            badge = "KELUARGA",
            accentHex = "#10B981",
            launchUrl = "https://www.xbox.com/play/games/minecraft-legends/9N5S2267X86B"
        ),
        XCloudGameItem(
            id = "9NBLGGH42RL1",
            title = "Sea of Thieves",
            slug = "sea-of-thieves",
            category = "Populer",
            publisher = "Rare",
            badge = "CO-OP",
            accentHex = "#06B6D4",
            launchUrl = "https://www.xbox.com/play/games/sea-of-thieves/9NBLGGH42RL1"
        ),
        XCloudGameItem(
            id = "9PM860492SZD",
            title = "Microsoft Flight Simulator",
            slug = "microsoft-flight-simulator",
            category = "Balapan",
            publisher = "Xbox Game Studios",
            badge = "SIMULASI",
            accentHex = "#3B82F6",
            launchUrl = "https://www.xbox.com/play/games/microsoft-flight-simulator/9PM860492SZD"
        ),
        XCloudGameItem(
            id = "9NX91S3F8K9D",
            title = "Gears 5",
            slug = "gears-5",
            category = "Aksi",
            publisher = "The Coalition",
            badge = "60FPS",
            accentHex = "#EF4444",
            launchUrl = "https://www.xbox.com/play/games/gears-5/9NX91S3F8K9D"
        ),
        XCloudGameItem(
            id = "9P83Q7V74325",
            title = "Fallout 4",
            slug = "fallout-4",
            category = "RPG",
            publisher = "Bethesda",
            badge = "RPG",
            accentHex = "#F59E0B",
            launchUrl = "https://www.xbox.com/play/games/fallout-4/9P83Q7V74325"
        ),
        XCloudGameItem(
            id = "9N4K7K32F940",
            title = "Stardew Valley",
            slug = "stardew-valley",
            category = "Santai",
            publisher = "ConcernedApe",
            badge = "INDIE",
            accentHex = "#84CC16",
            launchUrl = "https://www.xbox.com/play/games/stardew-valley/9N4K7K32F940"
        ),
        XCloudGameItem(
            id = "9N9K5F9D52R5",
            title = "Indiana Jones and the Great Circle",
            slug = "indiana-jones",
            category = "Baru",
            publisher = "MachineGames",
            badge = "BARU",
            accentHex = "#D97706",
            launchUrl = "https://www.xbox.com/play/games/indiana-jones-and-the-great-circle/9N9K5F9D52R5"
        )
    )

    fun loadCachedCatalog(): List<XCloudGameItem> {
        val raw = context.getSharedPreferences(cachePrefs, Context.MODE_PRIVATE)
            .getString("items_json_v3", null) ?: return getCuratedFallbackCatalog()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<XCloudGameItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                list.add(
                    XCloudGameItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        slug = o.optString("slug"),
                        category = o.optString("category", "Populer"),
                        publisher = o.optString("publisher", "Xbox"),
                        badge = o.optString("badge", "CLOUD"),
                        accentHex = o.optString("accentHex", "#3B82F6"),
                        imageUrl = o.optString("imageUrl", ""),
                        launchUrl = o.optString("launchUrl", "https://www.xbox.com/play"),
                        isOwned = o.optBoolean("isOwned", false)
                    )
                )
            }
            if (list.isNotEmpty()) list else getCuratedFallbackCatalog()
        } catch (_: Exception) {
            getCuratedFallbackCatalog()
        }
    }

    fun fetchLiveCatalog(authState: XboxAuthState? = null): List<XCloudGameItem> {
        val fallback = getCuratedFallbackCatalog()
        return try {
            val gssvProductToTitle = LinkedHashMap<String, String>()
            val gssvEntitledPids = HashSet<String>()
            var loadedFromGssv = false

            // 1. Jika sudah login, tarik SELURUH daftar game di offering akun (GET /v2/titles)
            //    Termasuk game "Stream Your Own Game" (hasEntitlement=true) tanpa batas 300!
            if (authState != null && authState.signedIn && authState.gsToken.isNotBlank()) {
                val baseHost = authState.regionBaseUri.trim().trimEnd('/').ifBlank {
                    "https://xgpuweb.gssv-play-prod.xboxlive.com"
                }
                try {
                    val gssvText = getText("$baseHost/v2/titles", authState.gsToken)
                    val gssvArr = JSONObject(gssvText).optJSONArray("results") ?: JSONArray()
                    val prioritized = mutableListOf<Pair<String, String>>()
                    val others = mutableListOf<Pair<String, String>>()
                    for (i in 0 until gssvArr.length()) {
                        val item = gssvArr.optJSONObject(i) ?: continue
                        val tid = item.optString("titleId").trim()
                        val details = item.optJSONObject("details")
                        val pid = details?.optString("productId").orEmpty().trim()
                        val hasEnt = details?.optBoolean("hasEntitlement", false) == true
                        if (pid.isNotBlank() && tid.isNotBlank()) {
                            if (hasEnt) {
                                gssvEntitledPids.add(pid)
                                gssvEntitledPids.add(pid.uppercase())
                                prioritized.add(pid to tid)
                            } else {
                                others.add(pid to tid)
                            }
                        }
                    }
                    // Prioritaskan game Stream Your Own Game / owned terlebih dahulu, lalu game populer, lalu seluruh katalog xCloud
                    for (fb in fallback) {
                        prioritized.firstOrNull { it.first.equals(fb.id, true) }?.let {
                            gssvProductToTitle[it.first] = it.second
                        }
                    }
                    for ((pid, tid) in prioritized) {
                        if (!gssvProductToTitle.containsKey(pid)) gssvProductToTitle[pid] = tid
                    }
                    for ((pid, tid) in others) {
                        if (!gssvProductToTitle.containsKey(pid)) gssvProductToTitle[pid] = tid
                    }
                    loadedFromGssv = gssvProductToTitle.isNotEmpty()
                    AppLogger.i(tag, "GSSV /v2/titles FULL loaded: total=${gssvArr.length()} selected=${gssvProductToTitle.size} entitled_byog=${prioritized.size}")
                } catch (e: Exception) {
                    AppLogger.w(tag, "GSSV /v2/titles catalog fallback to SIGL: ${e.message}")
                }
            }

            // 2. Fallback / pelengkap dari SIGL Game Pass Cloud populer (hingga 120 game)
            val orderedIds = mutableListOf<String>()
            if (loadedFromGssv) {
                orderedIds.addAll(gssvProductToTitle.keys)
            } else {
                val siglUrl = "https://catalog.gamepass.com/sigls/v2?id=$SIGL_CLOUD_POPULAR&language=$LANG&market=$MARKET"
                val siglText = getText(siglUrl)
                val siglArr = JSONArray(siglText)
                for (i in 0 until siglArr.length()) {
                    val obj = siglArr.optJSONObject(i) ?: continue
                    val pid = obj.optString("id").trim()
                    if (pid.isNotBlank()) orderedIds.add(pid)
                    if (orderedIds.size >= 120) break
                }
                for (fb in fallback) {
                    if (orderedIds.none { it.equals(fb.id, true) }) orderedIds.add(0, fb.id)
                }
            }
            if (orderedIds.isEmpty()) return fallback

            // 3. Batch-hydrate judul, kategori, publisher & artwork (60 ID per request)
            val palette = listOf("#3B82F6", "#22C55E", "#EC4899", "#F59E0B", "#8B5CF6", "#06B6D4", "#EF4444")
            val blocked = listOf(
                "pc manager", "gaming services", "xbox app", "companion",
                "runtime", "directx", "visual c++", "extension", "launcher",
                "soundtrack", "add-on", "dlc", "starter pack", "v-bucks",
                "currency", "coins", "upgrade", "installer", "driver"
            )
            val result = mutableListOf<XCloudGameItem>()
            val seenTitles = HashSet<String>()
            val batches = orderedIds.distinct().take(1800).chunked(60)
            var idx = 0

            for (batch in batches) {
                try {
                    val joined = batch.joinToString(",")
                    val metaUrl = "https://displaycatalog.mp.microsoft.com/v7.0/products?bigIds=$joined&market=$MARKET&languages=$LANG&MS-CV=DGU1mcuYo0WMMp+F.1"
                    val metaText = getText(metaUrl)
                    val products = JSONObject(metaText).optJSONArray("Products") ?: continue
                    for (i in 0 until products.length()) {
                        val p = products.optJSONObject(i) ?: continue
                        val pid = p.optString("ProductId").trim()
                        val lp = p.optJSONArray("LocalizedProperties")?.optJSONObject(0) ?: continue
                        val prodType = p.optString("ProductType", "").trim()
                        val isGssvItem = gssvProductToTitle.containsKey(pid)
                        if (!isGssvItem && prodType.isNotBlank() && !prodType.equals("Game", ignoreCase = true)) continue
                        val title = lp.optString("ProductTitle").trim()
                        if (title.isBlank()) continue
                        val lowerTitle = title.lowercase()
                        if (blocked.any { lowerTitle.contains(it) }) continue
                        if (!seenTitles.add(lowerTitle)) continue

                        val gssvTid = gssvProductToTitle[pid]
                        val launchId = gssvTid ?: pid
                        val publisher = lp.optString("PublisherName", "Xbox").trim()
                        val rawCat = p.optJSONObject("Properties")?.optString("Category", "").orEmpty()
                        val isOwnedByog = gssvEntitledPids.contains(pid) || gssvEntitledPids.contains(pid.uppercase())
                        val cat = mapCategory(rawCat, title, idx)
                        val imgUrl = pickBestImageUrl(lp.optJSONArray("Images"))
                        val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                        val badge = when {
                            cat == "Gratis" && isOwnedByog -> "FREE • MILIKMU"
                            cat == "Gratis" -> "FREE • CLOUD"
                            isOwnedByog -> "MILIKMU • BYOG"
                            gssvTid != null -> "SIAP MAIN"
                            else -> cat.uppercase()
                        }
                        result.add(
                            XCloudGameItem(
                                id = launchId,
                                title = title,
                                slug = slug,
                                category = cat,
                                publisher = publisher.ifBlank { "Xbox" },
                                badge = badge,
                                accentHex = palette[idx % palette.size],
                                imageUrl = imgUrl,
                                launchUrl = "https://www.xbox.com/play/games/$slug/$pid",
                                isOwned = isOwnedByog
                            )
                        )
                        idx++
                    }
                } catch (e: Exception) {
                    AppLogger.w(tag, "Catalog batch warn: ${e.message}")
                }
            }

            if (result.size >= 4) {
                saveCatalogCache(result)
                AppLogger.i(tag, "Live catalog ready: ${result.size} playable games (fromGssv=$loadedFromGssv)")
                result
            } else {
                fallback
            }
        } catch (e: Exception) {
            AppLogger.w(tag, "Live catalog fetch fallback: ${e.message}")
            loadCachedCatalog()
        }
    }

    private val freeToPlayKeywords = listOf(
        "fortnite", "warzone", "marvel rivals", "3on3 freestyle", "rocket league",
        "fall guys", "overwatch 2", "apex legends", "destiny 2", "warframe",
        "genshin impact", "pubg", "roblox", "efootball", "asphalt", "trackmania",
        "valorant", "naraka", "paladins", "smite", "splitgate", "the finals",
        "xdefiant", "multiversus", "brawlhalla", "kartrider", "rec room",
        "world of tanks", "war thunder", "enlisted", "neverwinter", "path of exile",
        "phantasy star", "dc universe", "star trek online", "halo infinite",
        "free to play", "f2p", "free-to-play", "freestyle", "crossfire",
        "fragpunk", "once human", "mecha break", "wuthering waves", "zenless"
    )

    private fun mapCategory(rawCat: String, title: String, idx: Int): String {
        val lt = title.lowercase()
        val lc = rawCat.lowercase()
        if (freeToPlayKeywords.any { lt.contains(it) }) return "Gratis"
        return when {
            lc.contains("racing") || lc.contains("flying") || lc.contains("sport") ||
                lt.contains("forza") || lt.contains("fifa") || lt.contains("fc 24") || lt.contains("fc 25") ||
                lt.contains("nba 2k") || lt.contains("madden") || lt.contains("f1 ") || lt.contains("mlb") ||
                lt.contains("flight simulator") || lt.contains("dirt") || lt.contains("need for speed") -> "Balapan & Olahraga"
            lc.contains("role") || lc.contains("rpg") || lc.contains("adventure") ||
                lt.contains("starfield") || lt.contains("fallout") || lt.contains("elder scrolls") ||
                lt.contains("diablo") || lt.contains("persona") || lt.contains("yakuza") ||
                lt.contains("indiana jones") || lt.contains("witcher") || lt.contains("dragon age") ||
                lt.contains("baldur") || lt.contains("mass effect") || lt.contains("tomb raider") -> "RPG & Petualangan"
            lc.contains("shooter") || lc.contains("action") || lc.contains("fighting") ||
                lt.contains("call of duty") || lt.contains("gears") || lt.contains("halo") ||
                lt.contains("doom") || lt.contains("battlefield") || lt.contains("rainbow six") ||
                lt.contains("assassin") || lt.contains("far cry") || lt.contains("titanfall") ||
                lt.contains("mortal kombat") || lt.contains("street fighter") || lt.contains("tekken") -> "Aksi & Shooter"
            lc.contains("family") || lc.contains("kids") || lc.contains("simulation") ||
                lc.contains("puzzle") || lc.contains("platform") || lc.contains("card") ||
                lt.contains("minecraft") || lt.contains("stardew") || lt.contains("sims ") ||
                lt.contains("farming") || lt.contains("cities:") || lt.contains("tetris") ||
                lt.contains("lego ") || lt.contains("unpacking") || lt.contains("human fall flat") -> "Santai & Simulasi"
            idx < 16 -> "Populer"
            else -> "Lainnya"
        }
    }

    private fun pickBestImageUrl(images: JSONArray?): String {
        if (images == null) return ""
        val preferred = listOf("BrandedKeyArt", "TitledHeroArt", "SuperHeroArt", "BoxArt", "Poster", "FeaturePromotionalSquareArt", "Hero")
        var chosen = ""
        var fallbackUrl = ""
        for (i in 0 until images.length()) {
            val img = images.optJSONObject(i) ?: continue
            val purpose = img.optString("ImagePurpose")
            var uri = img.optString("Uri")
            if (uri.startsWith("//")) uri = "https:$uri"
            if (!uri.startsWith("http")) continue
            if (preferred.any { purpose.equals(it, true) }) {
                chosen = uri
                if (purpose.equals("BrandedKeyArt", true) || purpose.equals("TitledHeroArt", true)) break
            } else if (fallbackUrl.isBlank()) {
                fallbackUrl = uri
            }
        }
        val finalUrl = chosen.ifBlank { fallbackUrl }
        return if (finalUrl.isNotBlank() && finalUrl.contains("store-images.s-microsoft.com") && !finalUrl.contains("?")) {
            "$finalUrl?w=420&q=80"
        } else {
            finalUrl
        }
    }

    private fun saveCatalogCache(list: List<XCloudGameItem>) {
        val arr = JSONArray()
        for (g in list) {
            arr.put(JSONObject().apply {
                put("id", g.id)
                put("title", g.title)
                put("slug", g.slug)
                put("category", g.category)
                put("publisher", g.publisher)
                put("badge", g.badge)
                put("accentHex", g.accentHex)
                put("imageUrl", g.imageUrl)
                put("launchUrl", g.launchUrl)
                put("isOwned", g.isOwned)
            })
        }
        context.getSharedPreferences(cachePrefs, Context.MODE_PRIVATE)
            .edit()
            .putString("items_json_v3", arr.toString())
            .commit()
    }

    fun evictImageCache() { try { imageCache.evictAll() } catch (_: Exception) {} }

    fun getCachedBitmap(url: String): Bitmap? = imageCache.get(url)

    fun loadBitmapFromUrl(url: String): Bitmap? {
        if (url.isBlank()) return null
        imageCache.get(url)?.let { return it }
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) xCloudSuite/8.0")
            }
            val bmp = conn.inputStream.use { stream ->
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
                val raw = BitmapFactory.decodeStream(stream, null, opts) ?: return null
                val targetW = 360
                val targetH = ((raw.height.toFloat() / raw.width.coerceAtLeast(1)) * targetW).toInt().coerceIn(180, 480)
                val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                if (!raw.isRecycled && scaled !== raw) raw.recycle()
                scaled
            }
            conn.disconnect()
            imageCache.put(url, bmp)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    private fun getText(urlStr: String, bearerToken: String? = null): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
        }
        val code = conn.responseCode
        val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        return text
    }
}
