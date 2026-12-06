package com.chronos

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.Reading

@Composable
fun InfoScreen() {
    val ctx = LocalContext.current
    val snap by ChronosRuntime.snapshot.collectAsState()
    val profile by ChronosRuntime.profile.collectAsState()
    val active by ChronosRuntime.active.collectAsState()

    Column(Modifier.fillMaxSize().background(Ink).padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("ALERT PROFILE")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            selectableProfiles.forEach { p ->
                Button(
                    { ChronosRuntime.setProfile(p) }, Modifier.weight(1f), enabled = active == null,
                    colors = if (p == profile) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Accent),
                ) { Text(p.label, fontFamily = Mono, fontSize = 9.sp) }
            }
        }
        Text(profile.description, color = Dim, fontFamily = Mono, fontSize = 11.sp)
        Text(
            "Profiles change how early Chronos warns and what it advises. Without elevated access an app cannot force CPU or GPU clocks, " +
                "so Chronos never claims to. During a session the game's own profile is used and the previous one is restored afterwards.",
            color = Dim, fontFamily = Mono, fontSize = 10.sp,
        )
        Button(
            { ctx.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Accent),
        ) { Text("OPEN ANDROID BATTERY SAVER SETTINGS", fontFamily = Mono, fontSize = 11.sp) }

        SectionTitle("READING LABELS")
        Card {
            Text("MEAS  read directly from the device", color = Good, fontFamily = Mono, fontSize = 11.sp)
            Text("EST   calculated from measurements (trends, forecasts)", color = Warn, fontFamily = Mono, fontSize = 11.sp)
            Text("N/A   this device does not expose it to normal apps", color = Dim, fontFamily = Mono, fontSize = 11.sp)
            Text("Chronos never invents a value. Battery temperature is the battery sensor, not the CPU.", color = Dim, fontFamily = Mono, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
        }

        SectionTitle("WHAT THIS DEVICE EXPOSES")
        val s = snap
        if (s == null) {
            Text("Waiting for the first reading...", color = Dim, fontFamily = Mono, fontSize = 11.sp)
        } else {
            Card {
                ReadingRow("Battery level", s.batteryPercent); ReadingRow("Battery temperature", s.batteryTempC)
                ReadingRow("CPU/SoC temperature", s.socTempC); ReadingRow("GPU temperature", s.gpuTempC); ReadingRow("Skin temperature", s.skinTempC)
                ReadingRow("CPU load", s.cpuLoadPercent); ReadingRow("CPU frequency", s.cpuFreqRatio); ReadingRow("Frequency ceiling", s.cpuFreqCapRatio)
                ReadingRow("GPU load", s.gpuLoadPercent); ReadingRow("Android thermal status", s.thermalStatus); ReadingRow("Thermal forecast", s.thermalHeadroom)
            }
        }
        Text(
            "Elevated access (Shizuku) would unlock more sensors on many phones. It is not connected in this version.",
            color = Dim, fontFamily = Mono, fontSize = 10.sp,
        )
    }
}

@Composable
private fun ReadingRow(label: String, r: Reading) {
    Column(Modifier.padding(vertical = 3.dp)) {
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Text1, fontFamily = Mono, fontSize = 11.sp)
            Text(provenanceTag(r.provenance), color = provenanceColor(r.provenance), fontFamily = Mono, fontSize = 11.sp)
        }
        if (!r.available) Text(r.source, color = Dim, fontFamily = Mono, fontSize = 9.sp)
    }
}
