package com.chronos.telemetry

import java.net.URLEncoder

data class ArtCandidate(val appId: Long, val name: String, val thumbUrl: String?)
data class ArtMeta(val developer: String?, val genre: String?, val description: String?)

/**
 * Finds cover art and basic details through Steam's public store pages. This is an unofficial use of public endpoints,
 * so it is optional and every function here only builds URLs and reads the replies: the network call itself lives in the app.
 */
object SteamArt {
    fun searchUrl(term: String) = "https://store.steampowered.com/api/storesearch/?term=${URLEncoder.encode(term, "UTF-8")}&l=english&cc=US"
    fun detailsUrl(appId: Long) = "https://store.steampowered.com/api/appdetails?appids=$appId&l=english"

    /** Portrait cover, best first. Older games lack the large one, so several fallbacks are listed. */
    fun coverUrls(appId: Long) = listOf(
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/library_600x900.jpg",
        "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900.jpg",
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/header.jpg",
    )

    /** Wide background, best first. */
    fun heroUrls(appId: Long) = listOf(
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/library_hero.jpg",
        "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg",
        "https://cdn.cloudflare.steamstatic.com/steam/apps/$appId/page_bg_generated_v6b.jpg",
    )

    @Suppress("UNCHECKED_CAST")
    fun parseSearch(json: String): List<ArtCandidate> {
        val root = runCatching { MiniJson.parse(json) as? Map<String, Any?> }.getOrNull() ?: return emptyList()
        val items = root["items"] as? List<Map<String, Any?>> ?: return emptyList()
        return items.mapNotNull { m ->
            if (m["type"] != "app") return@mapNotNull null            // skip DLC, bundles and other store entries
            val id = (m["id"] as? Number)?.toLong() ?: return@mapNotNull null
            val name = m["name"] as? String ?: return@mapNotNull null
            ArtCandidate(id, name, m["tiny_image"] as? String)
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseDetails(json: String, appId: Long): ArtMeta? {
        val root = runCatching { MiniJson.parse(json) as? Map<String, Any?> }.getOrNull() ?: return null
        val entry = root[appId.toString()] as? Map<String, Any?> ?: return null
        if (entry["success"] != true) return null
        val data = entry["data"] as? Map<String, Any?> ?: return null
        val dev = (data["developers"] as? List<String>)?.firstOrNull()
        val genre = ((data["genres"] as? List<Map<String, Any?>>)?.firstOrNull()?.get("description")) as? String
        val desc = (data["short_description"] as? String)?.replace(Regex("<[^>]*>"), "")?.replace("&quot;", "\"")?.replace("&amp;", "&")?.trim()
        return ArtMeta(dev, genre, desc?.ifBlank { null })
    }

    private val noise = Regex("\\b(definitive|complete|deluxe|ultimate|gold|goty|game of the year|remastered|enhanced|special|collectors?|edition|the)\\b")

    fun normalize(s: String): String = s.lowercase().replace(noise, " ").replace(Regex("[^a-z0-9]"), "")

    /** 1.0 for the same title ignoring punctuation and edition words, lower the further apart the names are. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a); val y = normalize(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        if (x == y) return 1.0
        if (x.startsWith(y) || y.startsWith(x)) return 0.88
        val d = levenshtein(x, y)
        return 1.0 - d.toDouble() / maxOf(x.length, y.length)
    }

    /** A match is only returned when it is clearly the same title; otherwise the user chooses. */
    fun bestMatch(name: String, candidates: List<ArtCandidate>, minScore: Double = 0.9): ArtCandidate? {
        val ranked = candidates.map { it to similarity(name, it.name) }.sortedByDescending { it.second }
        val top = ranked.firstOrNull() ?: return null
        if (top.second < minScore) return null
        // two different apps tying for the same score means it is ambiguous
        if (ranked.size > 1 && ranked[1].second >= top.second && ranked[1].first.appId != top.first.appId) return null
        return top.first
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}
