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
    val launchUrl: String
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
            "Populer",
            "Gratis",
            "Aksi",
            "Balapan",
            "RPG",
            "Santai",
            "Baru"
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
                        launchUrl = o.optString("launchUrl", "https://www.xbox.com/play")
                    )
                )
            }
            if (list.isNotEmpty()) list else getCuratedFallbackCatalog()
        } catch (_: Exception) {
            getCuratedFallbackCatalog()
        }
    }

    fun fetchLiveCatalog(): List<XCloudGameItem> {
        val fallback = getCuratedFallbackCatalog()
        return try {
            val siglUrl = "https://catalog.gamepass.com/sigls/v2?id=$SIGL_CLOUD_POPULAR&language=$LANG&market=$MARKET"
            val siglText = getText(siglUrl)
            val siglArr = JSONArray(siglText)
            val ids = mutableListOf<String>()
            for (i in 0 until siglArr.length()) {
                val obj = siglArr.optJSONObject(i) ?: continue
                val pid = obj.optString("id")
                if (pid.isNotBlank()) ids.add(pid)
                if (ids.size >= 36) break
            }
            if (ids.isEmpty()) return fallback
            // Pastikan ID game kurasi (termasuk Fortnite) ikut diambil gambar sampul resminya
            for (fb in fallback) {
                if (ids.none { it.equals(fb.id, true) }) ids.add(0, fb.id)
            }
            val uniqueIds = ids.distinct().take(48)
            val joined = uniqueIds.joinToString(",")
            val metaUrl = "https://displaycatalog.mp.microsoft.com/v7.0/products?bigIds=$joined&market=$MARKET&languages=$LANG&MS-CV=DGU1mcuYo0WMMp+F.1"
            val metaText = getText(metaUrl)
            val metaObj = JSONObject(metaText)
            val products = metaObj.optJSONArray("Products") ?: return fallback

            val palette = listOf("#3B82F6", "#22C55E", "#EC4899", "#F59E0B", "#8B5CF6", "#06B6D4", "#EF4444")
            val result = mutableListOf<XCloudGameItem>()

            for (i in 0 until products.length()) {
                val p = products.optJSONObject(i) ?: continue
                val pid = p.optString("ProductId")
                val lp = p.optJSONArray("LocalizedProperties")?.optJSONObject(0) ?: continue
                val prodType = p.optString("ProductType", "").trim()
                if (prodType.isNotBlank() && !prodType.equals("Game", ignoreCase = true)) continue
                val title = lp.optString("ProductTitle").trim()
                if (title.isBlank()) continue
                val lowerTitle = title.lowercase()
                val blocked = listOf(
                    "pc manager", "gaming services", "xbox app", "companion",
                    "runtime", "directx", "visual c++", "extension", "launcher",
                    "soundtrack", "add-on", "dlc", "starter pack", "v-bucks",
                    "currency", "coins", "bundle", "upgrade", "installer", "driver"
                )
                if (blocked.any { lowerTitle.contains(it) }) continue
                val publisher = lp.optString("PublisherName", "Xbox").trim()
                val props = p.optJSONObject("Properties")
                val rawCat = props?.optString("Category", "").orEmpty()
                val cat = mapCategory(rawCat, title, i)
                val imgUrl = pickBestImageUrl(lp.optJSONArray("Images"))
                val slug = title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
                val badge = when (cat) {
                    "Gratis" -> "FREE"
                    "Baru" -> "BARU"
                    "Populer" -> "POPULER"
                    else -> cat.uppercase()
                }
                result.add(
                    XCloudGameItem(
                        id = pid,
                        title = title,
                        slug = slug,
                        category = cat,
                        publisher = publisher.ifBlank { "Xbox" },
                        badge = badge,
                        accentHex = palette[i % palette.size],
                        imageUrl = imgUrl,
                        launchUrl = "https://www.xbox.com/play/games/$slug/$pid"
                    )
                )
            }

            if (result.size >= 4) {
                saveCatalogCache(result)
                result
            } else {
                fallback
            }
        } catch (e: Exception) {
            AppLogger.w(tag, "Live catalog fetch fallback: ${e.message}")
            loadCachedCatalog()
        }
    }

    private fun mapCategory(rawCat: String, title: String, idx: Int): String {
        val t = (rawCat + " " + title).lowercase()
        return when {
            t.contains("fortnite") || t.contains("warzone") || t.contains("free") -> "Gratis"
            t.contains("forza") || t.contains("racing") || t.contains("sports") || t.contains("fifa") || t.contains("f1") || t.contains("flight") -> "Balapan"
            t.contains("rpg") || t.contains("role") || t.contains("elder") || t.contains("starfield") || t.contains("fallout") || t.contains("diablo") -> "RPG"
            t.contains("shooter") || t.contains("action") || t.contains("halo") || t.contains("gears") || t.contains("call of duty") -> "Aksi"
            t.contains("family") || t.contains("simulation") || t.contains("indie") || t.contains("stardew") || t.contains("minecraft") -> "Santai"
            idx < 6 -> "Populer"
            idx % 5 == 0 -> "Baru"
            else -> "Populer"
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
                val raw = BitmapFactory.decodeStream(stream) ?: return null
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

    private fun getText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
        }
        val code = conn.responseCode
        val text = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        return text
    }
}
