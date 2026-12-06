package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.DeviceExtras
import com.chronos.telemetry.Reading
import com.chronos.telemetry.Snapshot
import com.chronos.telemetry.ThermalStatusNames

private enum class LiveCat(val label: String) {
    CPU("CPU"), RAM("Memory"), THERMAL("Thermal"), BATTERY("Battery"), DEVICE("Device"), DISPLAY("FPS / Display")
}

@Composable
fun LiveScreen() {
    val p = LocalPalette.current
    val snap by ChronosRuntime.snapshot.collectAsState()
    val hist by ChronosRuntime.history.collectAsState()
    val tier by ChronosRuntime.tier.collectAsState()
    var catName by rememberSaveable { mutableStateOf(LiveCat.CPU.name) }
    val cat = LiveCat.valueOf(catName)

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(p.panel).padding(4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            LiveCat.values().forEach { c -> Pill(c.label, c == cat, { catName = c.name }, Modifier.weight(1f)) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val s = snap
            if (s == null) { Body("Reading sensors...", color = p.dim); return@Column }
            when (cat) {
                LiveCat.CPU -> CpuPanel(s, hist)
                LiveCat.RAM -> RamPanel(s, hist)
                LiveCat.THERMAL -> ThermalPanel(s, hist)
                LiveCat.BATTERY -> BatteryPanel(s)
                LiveCat.DEVICE -> DevicePanel(s)
                LiveCat.DISPLAY -> DisplayPanel(s)
            }
            Caption("Updates every ${ChronosRuntime.tierSettings.pollMs / 1000}s  |  tier ${tier.label}", Modifier.padding(bottom = 8.dp))
        }
    }
}

private fun series(hist: List<Snapshot>, pick: (Snapshot) -> Reading): List<Double?> = hist.map { h -> pick(h).takeIf { it.available }?.value }

@Composable
private fun KnobRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** One knob for a reading: [min]..[max] maps to the arc; [heatArc] colors it green to red by how hot or busy the value is. Tap for the source. */
@Composable
private fun RowScope.K(label: String, r: Reading, min: Double, max: Double, fmt: (Double) -> String, colors: List<Color>, heatArc: Boolean = false) {
    val v = r.value?.takeIf { r.available }
    val frac = v?.let { ((it - min) / (max - min)).toFloat().coerceIn(0f, 1f) }
    Knob(frac, v?.let(fmt) ?: "N/A", label, Modifier.weight(1f), stops = if (heatArc) KnobColors.heat else colors, prov = r.provenance, source = r.source)
}

@Composable
private fun CpuPanel(s: Snapshot, hist: List<Snapshot>) {
    val p = LocalPalette.current
    val ex = s.extras
    KnobRow {
        K("Load", s.cpuLoadPercent, 0.0, 100.0, { "%.0f%%".format(it) }, KnobColors.green, heatArc = true)
        K("Frequency", s.cpuFreqRatio, 0.0, 1.0, { "%.0f%%".format(it * 100) }, KnobColors.cool)
        K("Ceiling", s.cpuFreqCapRatio, 0.0, 1.0, { "%.0f%%".format(it * 100) }, KnobColors.lime)
        K("GPU load", s.gpuLoadPercent, 0.0, 100.0, { "%.0f%%".format(it) }, KnobColors.violet)
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Load history")
        val v = series(hist) { it.cpuLoadPercent }
        if (v.all { it == null }) MetricRow("CPU load", s.cpuLoadPercent)
        else LineGraph(v, Modifier.padding(top = 6.dp), min = 0.0, max = 100.0, unit = "%", label = "CPU load")
        MetricRow("Cores", Reading.measured(0.0, "Runtime"), text = "${ex?.perCoreFreqMhz?.size?.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors()}")
    }
    val cores = ex?.perCoreFreqMhz.orEmpty()
    if (cores.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
        Caption("Per-core frequency")
        cores.chunked(4).forEachIndexed { row, group ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEachIndexed { i, r ->
                    Column(Modifier.weight(1f)) {
                        Caption("cpu${row * 4 + i}")
                        Body(if (r.available) "%.0f MHz".format(r.value) else "N/A", size = 13)
                    }
                }
            }
        }
    }
}

@Composable
private fun RamPanel(s: Snapshot, hist: List<Snapshot>) {
    val p = LocalPalette.current
    val ex = s.extras ?: DeviceExtras()
    val total = ex.ramTotalMb.value ?: 1.0
    KnobRow {
        K("Used", s.ramUsedPercent, 0.0, 100.0, { "%.0f%%".format(it) }, KnobColors.violet, heatArc = true)
        K("Free", ex.ramAvailMb, 0.0, total, { "%.0f MB".format(it) }, KnobColors.cool)
        K("CRONOS", ex.ownRamMb, 0.0, 400.0, { "%.0f MB".format(it) }, KnobColors.lime)
        Knob(
            when (ex.lowMemory) { true -> 1f; false -> 0.1f; null -> null },
            when (ex.lowMemory) { true -> "LOW"; false -> "OK"; null -> "N/A" }, "Pressure", Modifier.weight(1f),
            stops = if (ex.lowMemory == true) KnobColors.heat else KnobColors.green,
            prov = if (ex.lowMemory == null) com.chronos.telemetry.Provenance.UNAVAILABLE else com.chronos.telemetry.Provenance.MEASURED,
            source = "ActivityManager low-memory flag",
        )
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Memory trend")
        val v = series(hist) { it.ramUsedPercent }
        if (v.all { it == null }) MetricRow("Memory used", s.ramUsedPercent) else LineGraph(v, Modifier.padding(top = 6.dp), min = 0.0, max = 100.0, unit = "%", label = "Memory used")
        MetricRow("Total memory (whole phone)", Reading.measured(ex.ramTotalMb.value ?: 0.0, "ActivityManager. Figures are for the whole phone: Android does not let apps read another app's memory."), text = ex.ramTotalMb.value?.let { "%.0f MB".format(it) } ?: "N/A")
    }
}

@Composable
private fun ThermalPanel(s: Snapshot, hist: List<Snapshot>) {
    val p = LocalPalette.current
    val a by ChronosRuntime.assessment.collectAsState()
    a?.let { assessment ->
        Panel(Modifier.fillMaxWidth()) {
            Heading(assessment.state.label, size = 22)
            assessment.evidence.forEach { Body("- $it", size = 11, color = p.dim, modifier = Modifier.padding(top = 3.dp)) }
            assessment.advice.forEach { Body("> $it", size = 12, color = p.warn, modifier = Modifier.padding(top = 3.dp)) }
            assessment.trendCPerMin?.let { tr ->
                Body("Trend %+.1f °C/min (estimated)".format(tr) + (assessment.minutesToWarning.takeIf { it.available }?.value?.let { ", warning level in about %.0f min".format(it) } ?: ""), size = 11, color = p.dim, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
    KnobRow {
        K("Battery", s.batteryTempC, 15.0, 50.0, { "%.1f°".format(it) }, KnobColors.cool, heatArc = true)
        K("CPU / SoC", s.socTempC, 30.0, 95.0, { "%.0f°".format(it) }, KnobColors.green, heatArc = true)
        K("GPU", s.gpuTempC, 30.0, 95.0, { "%.0f°".format(it) }, KnobColors.green, heatArc = true)
        K("Skin", s.skinTempC, 25.0, 50.0, { "%.1f°".format(it) }, KnobColors.cool, heatArc = true)
    }
    KnobRow {
        K("Android status", s.thermalStatus, 0.0, 6.0, { ThermalStatusNames.of(it.toInt()) }, KnobColors.green, heatArc = true)
        K("Forecast", s.thermalHeadroom, 0.0, 1.5, { "%.2f".format(it) }, KnobColors.amber, heatArc = true)
        K("Ceiling", s.cpuFreqCapRatio, 0.0, 1.0, { "%.0f%%".format(it * 100) }, KnobColors.lime)
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Temperature over time")
        val v = series(hist) { if (it.socTempC.available) it.socTempC else it.batteryTempC }
        if (v.all { it == null }) MetricRow("Temperature", s.socTempC) else LineGraph(v, Modifier.padding(top = 6.dp), unit = "°C", decimals = 1, label = "Temperature")
        MetricRow("Battery temperature (not CPU)", s.batteryTempC, unit = " °C")
        MetricRow("CPU / SoC temperature", s.socTempC, unit = " °C")
    }
}

@Composable
private fun BatteryPanel(s: Snapshot) {
    val p = LocalPalette.current
    val ex = s.extras ?: DeviceExtras()
    val drain by ChronosRuntime.drainPerHour.collectAsState()
    val low = (s.batteryPercent.value ?: 100.0) < 20
    KnobRow {
        K("Charge", s.batteryPercent, 0.0, 100.0, { "%.0f%%".format(it) }, if (low) KnobColors.amber else KnobColors.cool)
        K("Voltage", ex.batteryVoltageV, 3.0, 4.5, { "%.2f V".format(it) }, KnobColors.amber)
        K("Current", ex.batteryCurrentMa, 0.0, 3000.0, { "%.0f mA".format(it) }, KnobColors.violet)
        K("Drain / h", drain, 0.0, 40.0, { "%.1f%%".format(it) }, KnobColors.green, heatArc = true)
    }
    Panel(Modifier.fillMaxWidth()) {
        MetricRow("Status", Reading.measured(0.0, "BatteryManager"), text = ex.chargingLabel ?: "N/A")
        MetricRow("Health (category from Android)", Reading.measured(0.0, "BatteryManager; not a capacity measurement"), text = ex.healthLabel ?: "N/A")
        MetricRow("Estimated drain per hour", drain, decimals = 1, unit = " %")
    }
}

@Composable
private fun DevicePanel(s: Snapshot) {
    val ex = s.extras ?: DeviceExtras()
    val tier by ChronosRuntime.tier.collectAsState()
    val settings by ChronosRuntime.settings.collectAsState()
    val active by ChronosRuntime.active.collectAsState()
    Panel(Modifier.fillMaxWidth()) {
        MetricRow("Model", Reading.measured(0.0, "Build"), text = ex.model.ifBlank { "N/A" })
        MetricRow("System", Reading.measured(0.0, "Build"), text = ex.androidVersion.ifBlank { "N/A" })
        MetricRow("Uptime", ex.uptimeMs, text = ex.uptimeMs.takeIf { it.available }?.value?.let { val m = (it / 60_000).toLong(); "${m / 60}h ${m % 60}m" })
        MetricRow("CPU cores", Reading.measured(0.0, "Runtime"), text = "${Runtime.getRuntime().availableProcessors()}")
        MetricRow("Total memory", ex.ramTotalMb, decimals = 0, unit = " MB")
        MetricRow("Gaming session", Reading.measured(0.0, "CRONOS"), text = active?.let { "Recording ${it.game.name}" } ?: "None active")
        MetricRow("CRONOS performance tier", Reading.measured(0.0, "setting ${settings.tierMode.label}, current ${tier.label}"), text = tier.label)
    }
}

@Composable
private fun DisplayPanel(s: Snapshot) {
    val p = LocalPalette.current
    val ex = s.extras ?: DeviceExtras()
    val why = Reading.unavailable("Android does not expose another app's frame rate to normal apps. It needs privileged access or instrumentation.")
    KnobRow {
        K("Refresh rate", ex.refreshHz, 0.0, 144.0, { "%.0f Hz".format(it) }, KnobColors.cool)
        K("Game FPS", why, 0.0, 120.0, { "%.0f".format(it) }, KnobColors.green)
        K("Frame time", why, 0.0, 33.0, { "%.1f ms".format(it) }, KnobColors.lime)
        K("Jank", why, 0.0, 100.0, { "%.0f%%".format(it) }, KnobColors.amber)
    }
    Panel(Modifier.fillMaxWidth()) {
        MetricRow("Display refresh rate", ex.refreshHz, decimals = 0, unit = " Hz")
        MetricRow("Supported refresh rates", Reading.measured(0.0, "Display modes"), text = if (ex.refreshModesHz.isEmpty()) "N/A" else ex.refreshModesHz.joinToString(" / ") { "%.0f".format(it) } + " Hz")
        MetricRow("Game FPS, frame time, jank", why)
    }
}
