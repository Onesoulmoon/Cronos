package com.chronos

import com.chronos.telemetry.ArtCandidate
import com.chronos.telemetry.ArtMeta
import com.chronos.telemetry.SteamArt
import java.net.HttpURLConnection
import java.net.URL

/** Downloads artwork and details. Only used when the user turned online artwork on; the rest of CRONOS never needs the internet. */
class ArtworkFetcher {
    /** Returns the response body, or null on any failure (offline, 404, too large). Call from a background thread. */
    fun get(url: String, maxBytes: Int = 8_000_000): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000; c.readTimeout = 12_000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "CRONOS personal game launcher")
        try {
            if (c.responseCode != 200) return null
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            c.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) return null
                }
            }
            out.toByteArray()
        } finally { c.disconnect() }
    }.getOrNull()

    fun search(term: String): List<ArtCandidate> =
        get(SteamArt.searchUrl(term), 2_000_000)?.toString(Charsets.UTF_8)?.let { SteamArt.parseSearch(it) }.orEmpty()

    fun details(appId: Long): ArtMeta? =
        get(SteamArt.detailsUrl(appId), 2_000_000)?.toString(Charsets.UTF_8)?.let { SteamArt.parseDetails(it, appId) }

    /** The first URL in the list that returns an image. */
    fun firstImage(urls: List<String>): ByteArray? {
        for (u in urls) get(u)?.let { return it }
        return null
    }
}
