package com.chronos.telemetry

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Where the colors of the interface come from. */
enum class PaletteMode(val label: String, val hint: String) {
    MANUAL("Manual", "Your own colors"),
    ARTWORK("Artwork", "Colors taken from the game's cover"),
    AMBIENT("Ambient", "A soft color glow from the artwork"),
    NEUTRAL("Neutral", "Clean black and graphite");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: MANUAL }
}

/** Everything the interface paints with, as ARGB longs so it can be tested without Android. */
data class GeneratedPalette(
    val accent: Long,
    val secondary: Long,
    /** Three or more stops for gauges and charts, low to high. */
    val gradient: List<Long>,
    val background: Long,
    val panelTint: Long,
    val chart: List<Long>,
    val active: Long,
    val inactive: Long,
)

/** Builds a whole palette from one accent color, so nobody has to pick every color by hand. */
object PaletteGen {
    private fun r(c: Long) = ((c shr 16) and 0xFF).toInt()
    private fun g(c: Long) = ((c shr 8) and 0xFF).toInt()
    private fun b(c: Long) = (c and 0xFF).toInt()
    fun argb(r: Int, g: Int, b: Int): Long = 0xFF000000L or (r.coerceIn(0, 255).toLong() shl 16) or (g.coerceIn(0, 255).toLong() shl 8) or b.coerceIn(0, 255).toLong()

    /** Hue 0..360, saturation 0..1, value 0..1. */
    fun toHsv(c: Long): FloatArray {
        val rf = r(c) / 255f; val gf = g(c) / 255f; val bf = b(c) / 255f
        val mx = max(rf, max(gf, bf)); val mn = min(rf, min(gf, bf)); val d = mx - mn
        val h = when {
            d == 0f -> 0f
            mx == rf -> 60f * (((gf - bf) / d) % 6f)
            mx == gf -> 60f * ((bf - rf) / d + 2f)
            else -> 60f * ((rf - gf) / d + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return floatArrayOf(h, if (mx == 0f) 0f else d / mx, mx)
    }

    fun fromHsv(h: Float, s: Float, v: Float): Long {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f); val vv = v.coerceIn(0f, 1f)
        val c = vv * ss; val x = c * (1f - abs((hh / 60f) % 2f - 1f)); val m = vv - c
        val (rr, gg, bb) = when {
            hh < 60f -> Triple(c, x, 0f); hh < 120f -> Triple(x, c, 0f); hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c); hh < 300f -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        return argb(((rr + m) * 255f + 0.5f).toInt(), ((gg + m) * 255f + 0.5f).toInt(), ((bb + m) * 255f + 0.5f).toInt())
    }

    fun mix(a: Long, b: Long, t: Float): Long {
        val k = t.coerceIn(0f, 1f)
        return argb((r(a) + (r(b) - r(a)) * k).toInt(), (g(a) + (g(b) - g(a)) * k).toInt(), (b(a) + (b(b) - b(a)) * k).toInt())
    }

    /** Relative luminance, 0..1. */
    fun luminance(c: Long): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch(r(c)) + 0.7152 * ch(g(c)) + 0.0722 * ch(b(c))
    }

    fun contrast(a: Long, b: Long): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Pulls a color into a range that stays readable on a dark interface: neither murky nor neon-white. */
    fun legible(c: Long): Long {
        val hsv = toHsv(c)
        var out = fromHsv(hsv[0], hsv[1].coerceIn(0.35f, 0.9f), hsv[2].coerceIn(0.62f, 1f))
        // deep blues and purples stay dark even at full value, so lighten until the contrast against the darkest panel is readable
        var n = 0
        while (contrast(out, 0xFF1C1C1CL) < 4.5 && n++ < 12) out = mix(out, 0xFFFFFFFFL, 0.08f)
        return out
    }

    /** One accent in, a complete coordinated palette out. */
    fun fromAccent(accentIn: Long): GeneratedPalette {
        val accent = legible(accentIn)
        val (h, s, _) = toHsv(accent).let { Triple(it[0], it[1], it[2]) }
        val secondary = fromHsv(h + 38f, s * 0.9f, 1f)
        val third = fromHsv(h - 42f, s * 0.85f, 1f)
        val gradient = listOf(third, accent, secondary, fromHsv(h + 80f, s * 0.8f, 1f))
        val background = fromHsv(h, (s * 0.45f).coerceAtMost(0.4f), 0.055f)
        val panelTint = fromHsv(h, (s * 0.30f).coerceAtMost(0.3f), 0.20f)
        val chart = listOf(accent, secondary, third, fromHsv(h + 120f, s * 0.8f, 0.95f), fromHsv(h + 200f, s * 0.7f, 0.95f), fromHsv(h + 280f, s * 0.7f, 0.95f))
        return GeneratedPalette(accent, secondary, gradient, background, panelTint, chart, active = accent, inactive = mix(background, 0xFFFFFFFFL, 0.22f))
    }

    /** Neutral: no hue at all, only graphite and white. */
    fun neutral(): GeneratedPalette = GeneratedPalette(
        accent = 0xFFE6E8EC, secondary = 0xFFB4BAC4, gradient = listOf(0xFF8A919C, 0xFFC4C9D1, 0xFFF0F2F5),
        background = 0xFF0B0C0E, panelTint = 0xFF1B1D21, chart = listOf(0xFFE6E8EC, 0xFFB4BAC4, 0xFF8A919C, 0xFF6B717B, 0xFF4F545C, 0xFFCCD0D6),
        active = 0xFFE6E8EC, inactive = 0xFF3A3D43,
    )

    /**
     * Picks the accent from an artwork's dominant colors: the most saturated one that is not nearly black or white,
     * and falls back to the dominant color itself.
     */
    fun accentFromArtwork(dominant: List<Long>): Long? {
        if (dominant.isEmpty()) return null
        val ok = dominant.filter { val v = toHsv(it); v[2] in 0.2f..0.97f && v[1] >= 0.18f }
        return (ok.maxByOrNull { toHsv(it)[1] * (0.5f + toHsv(it)[2]) } ?: dominant.first())
    }

    /** What the user sees on the "adapt to the game" preview, before anything is applied. */
    fun forMode(mode: PaletteMode, manualAccent: Long, artworkColors: List<Long>): GeneratedPalette = when (mode) {
        PaletteMode.NEUTRAL -> neutral()
        PaletteMode.MANUAL -> fromAccent(manualAccent)
        PaletteMode.ARTWORK, PaletteMode.AMBIENT -> fromAccent(accentFromArtwork(artworkColors) ?: manualAccent)
    }

    /** Samples a gradient at [t] 0..1 with smooth (not stepped) interpolation between the stops. */
    fun sample(stops: List<Long>, t: Float): Long {
        if (stops.isEmpty()) return 0xFFFFFFFFL
        if (stops.size == 1) return stops[0]
        val x = t.coerceIn(0f, 1f) * (stops.size - 1)
        val i = x.toInt().coerceAtMost(stops.size - 2)
        val f = x - i
        val smooth = f * f * (3f - 2f * f)
        return mix(stops[i], stops[i + 1], smooth)
    }
}
