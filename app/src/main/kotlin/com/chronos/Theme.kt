package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.Provenance
import com.chronos.telemetry.ThermalState

// Terminal-style but calm: soft contrast, one teal accent, no glow.
val Ink = Color(0xFF0E1116)
val Panel = Color(0xFF151A21)
val PanelHi = Color(0xFF1D242D)
val Accent = Color(0xFF5CCFB5)
val Text1 = Color(0xFFC5CCD6)
val Dim = Color(0xFF7D8794)
val Good = Color(0xFF7DCE8E)
val Warn = Color(0xFFE5B567)
val Bad = Color(0xFFE5707E)
val Mono = FontFamily.Monospace

fun stateColor(s: ThermalState): Color = when (s) {
    ThermalState.UNKNOWN -> Dim
    ThermalState.NORMAL -> Good
    ThermalState.HIGH_TEMP -> Warn
    ThermalState.WARNING -> Warn
    ThermalState.PROBABLE_THROTTLING -> Bad
    ThermalState.CONFIRMED_THROTTLING -> Bad
}

fun provenanceTag(p: Provenance): String = when (p) {
    Provenance.MEASURED -> "MEAS"
    Provenance.ESTIMATED -> "EST"
    Provenance.UNAVAILABLE -> "N/A"
}

fun provenanceColor(p: Provenance): Color = when (p) {
    Provenance.MEASURED -> Good
    Provenance.ESTIMATED -> Warn
    Provenance.UNAVAILABLE -> Dim
}

@Composable
fun SectionTitle(text: String) {
    Text("// $text", color = Accent, fontFamily = Mono, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel).padding(12.dp)) { content() }
}
