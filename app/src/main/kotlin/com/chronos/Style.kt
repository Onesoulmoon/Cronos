package com.chronos

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.AppSettings
import com.chronos.telemetry.ControllerSkin
import com.chronos.telemetry.FontChoice
import com.chronos.telemetry.IconShape
import com.chronos.telemetry.Profile

/** Look-and-feel choices from Settings that every component reads. */
data class Style(
    val radius: Dp, val cardScale: Float, val spacing: Dp, val font: FontFamily?, val blur: Dp, val iconShape: IconShape, val ambient: Int,
)

fun fontFor(f: FontChoice): FontFamily? = when (f) {
    FontChoice.DEFAULT -> null
    FontChoice.SANS -> FontFamily.SansSerif
    FontChoice.SERIF -> FontFamily.Serif
    FontChoice.MONO -> FontFamily.Monospace
    FontChoice.CURSIVE -> FontFamily.Cursive
}

fun styleFor(s: AppSettings) = Style(s.cardRadiusDp.dp, s.cardSize.scale, s.carouselSpacingDp.dp, fontFor(s.font), s.blurDp.dp, s.iconShape, s.ambient)

val LocalStyle = staticCompositionLocalOf { Style(14.dp, 1f, 14.dp, null, 18.dp, IconShape.ORIGINAL, 1) }

/** The detected (or chosen) controller's button labels, or null when no controller hints should be shown. */
val LocalSkin = staticCompositionLocalOf<ControllerSkin?> { null }

/** True when the confirm button arrives as Android's BUTTON_B (Nintendo layout, or swapped in Settings). */
val LocalConfirmEast = staticCompositionLocalOf { false }

/** CUSTOM thresholds cannot be edited yet, so it is not offered. */
val selectableProfiles: List<Profile> = listOf(Profile.BALANCED, Profile.BATTERY_SAVER, Profile.PERFORMANCE)

fun nextProfile(p: Profile): Profile = selectableProfiles[(selectableProfiles.indexOf(p) + 1).mod(selectableProfiles.size)]
