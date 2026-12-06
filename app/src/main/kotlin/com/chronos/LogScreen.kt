package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.SessionCompare
import com.chronos.telemetry.SessionReport
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogScreen() {
    val sessions by ChronosRuntime.sessions.collectAsState()
    var selected by remember { mutableStateOf(listOf<String>()) }
    val ordered = sessions.sortedByDescending { it.startMs }

    Column(Modifier.fillMaxSize().background(Ink).padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("SESSIONS (${ordered.size})")
        if (ordered.isEmpty()) Text("No sessions yet. Start one from the LIVE tab.", color = Dim, fontFamily = Mono, fontSize = 12.sp)

        val picked = ordered.filter { it.id in selected }
        if (picked.size == 2) {
            Card {
                Text("COMPARISON", color = Accent, fontFamily = Mono, fontSize = 12.sp)
                SessionCompare.summarize(picked[0], picked[1]).forEach {
                    Text(it, color = Text1, fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                }
            }
        } else if (ordered.size >= 2) {
            Text("Mark two sessions with COMPARE to see them side by side.", color = Dim, fontFamily = Mono, fontSize = 11.sp)
        }

        ordered.forEach { r ->
            SessionCard(
                r, r.id in selected,
                onToggle = { selected = if (r.id in selected) selected - r.id else (selected + r.id).takeLast(2) },
                onDelete = { selected = selected - r.id; ChronosRuntime.deleteSession(r.id) },
            )
        }
    }
}

@Composable
private fun SessionCard(r: SessionReport, selected: Boolean, onToggle: () -> Unit, onDelete: () -> Unit) {
    val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(r.startMs))
    val mins = r.durationMs / 60_000.0
    fun opt(v: Double?, unit: String) = if (v == null) "N/A" else "%.1f%s".format(v, unit)
    Card {
        Text("${r.gameName}", color = Text1, fontFamily = Mono, fontSize = 14.sp)
        Text("$date  |  %.0f min  |  ${r.profile.label}".format(mins), color = Dim, fontFamily = Mono, fontSize = 11.sp)
        Text("Worst state: ${r.worstState.label}   Thermal events: ${r.events.size}", color = stateColor(r.worstState), fontFamily = Mono, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        Text("Battery used: ${opt(r.batteryDrain, " %")}   avg battery temp: ${opt(r.avgBatteryTempC, " °C")}   max: ${opt(r.maxBatteryTempC, " °C")}", color = Text1, fontFamily = Mono, fontSize = 11.sp)
        Text("Max CPU/SoC temp: ${opt(r.maxSocTempC, " °C")}   avg CPU load: ${opt(r.avgCpuLoad, " %")}", color = Text1, fontFamily = Mono, fontSize = 11.sp)
        r.events.forEach { e ->
            val len = ((e.endMs ?: e.startMs) - e.startMs) / 1000
            Text(
                "- ${e.worst.label} for ${len}s, peak ${opt(e.peakTempC, " °C")}" + (e.peakTempSource?.let { " ($it)" } ?: ""),
                color = Warn, fontFamily = Mono, fontSize = 10.sp,
            )
        }
        if (r.unavailable.isNotEmpty()) Text("No data on this device: ${r.unavailable.joinToString()}", color = Dim, fontFamily = Mono, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onToggle, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = if (selected) Accent else PanelHi, contentColor = if (selected) Ink else Accent)) {
                Text(if (selected) "COMPARING" else "COMPARE", fontFamily = Mono, fontSize = 10.sp)
            }
            Button(onDelete, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = PanelHi, contentColor = Bad)) {
                Text("DELETE", fontFamily = Mono, fontSize = 10.sp)
            }
        }
    }
}
