package com.chronos

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.chronos.telemetry.AppSettings
import com.chronos.telemetry.GeneratedPalette
import com.chronos.telemetry.PaletteGen
import com.chronos.telemetry.PaletteMode
import com.chronos.telemetry.Tier
import com.chronos.telemetry.TierSettings
import com.chronos.telemetry.Tiers

/** Colors for the current appearance. Panels are translucent so artwork shows through. */
data class Palette(
    val bg: Color, val accent: Color, val panel: Color, val panelHi: Color, val line: Color,
    val text: Color, val dim: Color, val good: Color, val warn: Color, val bad: Color,
    val secondary: Color = accent,
    /** Always four stops, low to high, used by gauges and charts. */
    val gradient: List<Color> = listOf(accent, accent, accent, accent),
    val chart: List<Color> = listOf(accent),
    val active: Color = accent,
    val inactive: Color = Color.White.copy(alpha = 0.15f),
)

private fun c(v: Long) = Color(v.toInt())

fun Palette.gradientAt(t: Float): Color {
    val x = t.coerceIn(0f, 1f) * (gradient.size - 1)
    val i = x.toInt().coerceAtMost(gradient.size - 2)
    val f = x - i
    return lerp(gradient[i], gradient[i + 1], f * f * (3f - 2f * f))      // smooth, not stepped
}

/** The generated colors for a mode, before the user's overrides. Used by the previews in Settings and on a game's page. */
fun generatedFor(s: AppSettings, mode: PaletteMode, artColors: List<Long>): GeneratedPalette = PaletteGen.forMode(mode, s.accentArgb, artColors)

/**
 * The palette for the current settings. [mode] and [artColors] let one game override the global color mode.
 * In MANUAL mode the user's own accent, gradient, background and panel colors win; in every other mode the colors are generated.
 */
fun paletteFor(s: AppSettings, mode: PaletteMode = s.paletteMode, artColors: List<Long> = emptyList()): Palette {
    val gen = generatedFor(s, mode, artColors)
    val manual = mode == PaletteMode.MANUAL
    val accent = c(gen.accent)
    val stops: List<Long> = if (manual && (s.gradientStartArgb != null || s.gradientEndArgb != null))
        listOf(s.gradientStartArgb ?: gen.gradient.first(), gen.accent, s.gradientEndArgb ?: gen.gradient.last())
    else gen.gradient
    val gradient = (0 until 4).map { c(PaletteGen.sample(stops, it / 3f)) }
    val bg = c(if (manual) s.backgroundArgb ?: gen.background else gen.background)
    val tint = c(PaletteGen.mix(if (manual) s.panelArgb ?: gen.panelTint else gen.panelTint, 0xFFFFFFFFL, 0.5f))
    val base = s.panelAlpha
    return Palette(
        bg = bg, accent = accent,
        panel = tint.copy(alpha = base), panelHi = tint.copy(alpha = (base * 2f).coerceAtMost(0.45f)),
        line = Color.White.copy(alpha = 0.14f),
        text = Color(0xFFF2F4F8), dim = Color(0xFF9AA3B2),
        good = Color(0xFF6FD6A0), warn = Color(0xFFF0B866), bad = Color(0xFFF07178),
        secondary = c(gen.secondary), gradient = gradient, chart = gen.chart.map { c(it) },
        active = c(gen.active), inactive = c(gen.inactive),
    )
}

/** Animation length multiplier: user setting times the tier. Zero means no animation. */
data class Motion(val factor: Float) {
    fun ms(base: Int): Int = (base * factor).toInt().coerceAtLeast(0)
    val reduced: Boolean get() = factor <= 0f
}

/** Short vibration feedback for choices and value changes. Honours the Settings switch. */
class Haptics(private val view: View?, private val enabled: Boolean) {
    fun tick() { if (enabled) view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    fun confirm() { if (enabled) view?.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY) }
    fun heavy() { if (enabled) view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
}

val LocalPalette = staticCompositionLocalOf { paletteFor(AppSettings()) }
val LocalMotion = staticCompositionLocalOf { Motion(1f) }
val LocalTier = staticCompositionLocalOf { Tiers.settings(Tier.BALANCED) }
val LocalHaptics = staticCompositionLocalOf { Haptics(null, false) }
