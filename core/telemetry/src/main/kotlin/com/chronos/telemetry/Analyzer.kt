package com.chronos.telemetry

enum class ThermalState(val severity: Int, val label: String) {
    UNKNOWN(-1, "UNKNOWN"),
    NORMAL(0, "NORMAL"),
    HIGH_TEMP(1, "HIGH TEMPERATURE"),
    WARNING(2, "THERMAL WARNING"),
    PROBABLE_THROTTLING(3, "PROBABLE THROTTLING"),
    CONFIRMED_THROTTLING(4, "THROTTLING CONFIRMED"),
}

data class Assessment(
    val state: ThermalState,
    /** Each line says what was observed and where it came from. */
    val evidence: List<String>,
    val advice: List<String>,
    /** Temperature trend in degrees C per minute (positive = heating), from the primary temperature sensor. */
    val trendCPerMin: Double?,
    val minutesToWarning: Reading,
)

object ThermalAnalyzer {
    private const val TREND_WINDOW_MS = 90_000L

    fun assess(history: List<Snapshot>, thresholds: Thresholds, profile: Profile = Profile.BALANCED): Assessment {
        require(history.isNotEmpty()) { "history is empty" }
        val s = history.last()
        val evidence = ArrayList<String>()

        // 0 normal, 1 high, 2 warning, null = no data
        fun level(r: Reading, high: Double, warn: Double, name: String): Int? {
            val v = r.value?.takeIf { r.available } ?: return null
            val l = when { v >= warn -> 2; v >= high -> 1; else -> 0 }
            if (l > 0) evidence += "$name %.1f°C (${r.provenance.name.lowercase()}: ${r.source})".format(v)
            return l
        }
        val levels = listOfNotNull(
            level(s.batteryTempC, thresholds.batteryHighC, thresholds.batteryWarnC, "Battery"),
            level(s.socTempC, thresholds.socHighC, thresholds.socWarnC, "CPU/SoC"),
            level(s.gpuTempC, thresholds.socHighC, thresholds.socWarnC, "GPU"),
            level(s.skinTempC, thresholds.skinHighC, thresholds.skinWarnC, "Skin"),
        )
        val maxLevel = levels.maxOrNull()
        val status = s.thermalStatus.takeIf { it.available }?.value?.toInt()
        val headroom = s.thermalHeadroom.takeIf { it.available }?.value
        val cap = s.cpuFreqCapRatio.takeIf { it.available }?.value
        val freq = s.cpuFreqRatio.takeIf { it.available }?.value
        val load = s.cpuLoadPercent.takeIf { it.available }?.value

        val state: ThermalState = when {
            status != null && status >= 1 -> {
                evidence += "Android reports thermal status ${ThermalStatusNames.of(status)} (measured: PowerManager)"
                ThermalState.CONFIRMED_THROTTLING
            }
            cap != null && cap < thresholds.capThrottleRatio && (maxLevel ?: 0) >= 1 -> {
                evidence += "CPU frequency ceiling lowered to %.0f%% of maximum while hot (measured: cpufreq)".format(cap * 100)
                ThermalState.PROBABLE_THROTTLING
            }
            headroom != null && headroom >= 1.0 -> {
                evidence += "Thermal headroom forecast %.2f (1.0 or more means throttling is expected)".format(headroom)
                ThermalState.PROBABLE_THROTTLING
            }
            freq != null && load != null && freq < 0.6 && load >= 70 && (maxLevel ?: 0) >= 1 -> {
                evidence += "CPU runs at %.0f%% of max frequency under %.0f%% load while hot (inferred)".format(freq * 100, load)
                ThermalState.PROBABLE_THROTTLING
            }
            maxLevel == 2 -> ThermalState.WARNING
            maxLevel == 1 -> ThermalState.HIGH_TEMP
            maxLevel == 0 -> ThermalState.NORMAL
            status == 0 -> {
                evidence += "Android reports no throttling, but no temperature sensor is readable on this device"
                ThermalState.NORMAL
            }
            else -> {
                evidence += "No thermal data is readable on this device"
                ThermalState.UNKNOWN
            }
        }
        if (cap != null && cap < thresholds.capThrottleRatio && state.severity < ThermalState.PROBABLE_THROTTLING.severity)
            evidence += "CPU frequency ceiling is at %.0f%% of maximum (cause unknown: could be power saving)".format(cap * 100)

        val (trend, minutes) = trend(history, thresholds)
        return Assessment(state, evidence, advice(state, s, profile), trend, minutes)
    }

    /** Linear trend of the best available temperature over the last ~90 s, and a rough time to the warning level. */
    private fun trend(history: List<Snapshot>, t: Thresholds): Pair<Double?, Reading> {
        val none = Reading.unavailable("not enough temperature history")
        val cutoff = history.last().timeMs - TREND_WINDOW_MS
        val window = history.filter { it.timeMs >= cutoff }
        for ((pick, warn) in listOf<Pair<(Snapshot) -> Reading, Double>>(
            { x: Snapshot -> x.socTempC } to t.socWarnC, { x: Snapshot -> x.batteryTempC } to t.batteryWarnC,
        )) {
            val pts = window.mapNotNull { x -> pick(x).takeIf { it.available }?.value?.let { x.timeMs to it } }
            if (pts.size < 4 || pts.last().first - pts.first().first < 20_000) continue
            val xs = pts.map { (it.first - pts.first().first) / 60_000.0 }
            val ys = pts.map { it.second }
            val mx = xs.average(); val my = ys.average()
            val den = xs.sumOf { (it - mx) * (it - mx) }
            if (den <= 0) continue
            val slope = xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / den
            val current = ys.last()
            val eta = if (slope > 0.3 && current < warn) (warn - current) / slope else null
            val reading = if (eta != null && eta <= 60) Reading.estimated(eta, "linear trend of the last 90 s") else none
            return slope to reading
        }
        return null to none
    }

    private fun advice(state: ThermalState, s: Snapshot, profile: Profile): List<String> {
        val out = ArrayList<String>()
        when (state) {
            ThermalState.CONFIRMED_THROTTLING, ThermalState.PROBABLE_THROTTLING -> {
                out += "Lower the in-game graphics preset or frame-rate cap"
                if (profile != Profile.BATTERY_SAVER) out += "Switch to the BATTERY SAVER profile for this game"
                out += "Pause and let the device cool; take off the case"
            }
            ThermalState.WARNING -> out += "Consider lowering graphics settings before throttling starts"
            ThermalState.HIGH_TEMP -> out += "Warm but normal under load; watch the trend"
            ThermalState.UNKNOWN -> out += "Grant elevated access (Shizuku) to read thermal sensors on this device"
            ThermalState.NORMAL -> Unit
        }
        if (s.charging == true && state.severity >= ThermalState.HIGH_TEMP.severity) out += "Unplug the charger: charging adds heat"
        return out
    }
}
