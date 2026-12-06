package com.chronos.telemetry

/** Where a number came from. The UI shows this next to every metric. Nothing is ever invented. */
enum class Provenance { MEASURED, ESTIMATED, UNAVAILABLE }

data class Reading(val value: Double?, val provenance: Provenance, val source: String) {
    val available: Boolean get() = value != null && provenance != Provenance.UNAVAILABLE

    companion object {
        fun measured(v: Double, source: String) = Reading(v, Provenance.MEASURED, source)
        fun estimated(v: Double, source: String) = Reading(v, Provenance.ESTIMATED, source)
        fun unavailable(reason: String) = Reading(null, Provenance.UNAVAILABLE, reason)
    }
}

/** One moment in time. Every field can be unavailable on a given device. */
data class Snapshot(
    val timeMs: Long,
    val batteryPercent: Reading,
    /** Battery temperature. This is NOT the CPU/SoC temperature. */
    val batteryTempC: Reading,
    val socTempC: Reading,
    val gpuTempC: Reading,
    val skinTempC: Reading,
    val cpuLoadPercent: Reading,
    /** Current CPU frequency divided by the hardware maximum, averaged over cores (0..1). */
    val cpuFreqRatio: Reading,
    /** Frequency ceiling currently allowed by the kernel divided by the hardware maximum (0..1). Thermal caps lower this. */
    val cpuFreqCapRatio: Reading,
    val gpuLoadPercent: Reading,
    val ramUsedPercent: Reading,
    /** Android's own thermal status, 0 (none) to 6 (shutdown). */
    val thermalStatus: Reading,
    /** Android's thermal forecast: 1.0 means throttling is expected at that point. */
    val thermalHeadroom: Reading,
    val charging: Boolean?,
    /** Extra device details for the LIVE cockpit. Null in tests and when not collected. */
    val extras: DeviceExtras? = null,
) {
    companion object {
        fun empty(timeMs: Long, why: String = "not collected") = Reading.unavailable(why).let {
            Snapshot(timeMs, it, it, it, it, it, it, it, it, it, it, it, it, null)
        }
    }
}

object ThermalStatusNames {
    private val names = listOf("NONE", "LIGHT", "MODERATE", "SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN")
    fun of(code: Int): String = names.getOrElse(code) { "UNKNOWN($code)" }
}

/** Additional readings shown in the LIVE cockpit. Every one is a Reading, so provenance is never lost. */
data class DeviceExtras(
    val perCoreFreqMhz: List<Reading> = emptyList(),
    val ramTotalMb: Reading = Reading.unavailable("not collected"),
    val ramAvailMb: Reading = Reading.unavailable("not collected"),
    /** True when Android reports low memory (the system is under memory pressure). */
    val lowMemory: Boolean? = null,
    val ownRamMb: Reading = Reading.unavailable("not collected"),
    val batteryVoltageV: Reading = Reading.unavailable("not collected"),
    val batteryCurrentMa: Reading = Reading.unavailable("not collected"),
    val chargingLabel: String? = null,
    val healthLabel: String? = null,
    val uptimeMs: Reading = Reading.unavailable("not collected"),
    val refreshHz: Reading = Reading.unavailable("not collected"),
    val refreshModesHz: List<Double> = emptyList(),
    val model: String = "",
    val androidVersion: String = "",
)

object BatteryEstimator {
    /** Estimated battery drain in percentage points per hour, from the recent battery level history. */
    fun drainPerHour(history: List<Snapshot>, windowMs: Long = 30 * 60_000L, minSpanMs: Long = 5 * 60_000L): Reading {
        if (history.isEmpty()) return Reading.unavailable("no history yet")
        val cutoff = history.last().timeMs - windowMs
        val pts = history.filter { it.timeMs >= cutoff && it.batteryPercent.available }
        if (pts.size < 2) return Reading.unavailable("needs a few minutes of readings")
        if (pts.any { it.charging == true }) return Reading.unavailable("device is charging")
        val first = pts.first(); val last = pts.last()
        val span = last.timeMs - first.timeMs
        if (span < minSpanMs) return Reading.unavailable("needs a few minutes of readings")
        val delta = first.batteryPercent.value!! - last.batteryPercent.value!!
        if (delta <= 0) return Reading.unavailable("battery level has not dropped yet")
        return Reading.estimated(delta * 3_600_000.0 / span, "battery level change over ${span / 60_000} min")
    }
}
