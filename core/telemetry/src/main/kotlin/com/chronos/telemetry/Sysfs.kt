package com.chronos.telemetry

import java.io.File
import kotlin.math.abs

/** File access abstraction so the probing logic can be tested with fake file systems. */
interface FileAccess {
    fun read(path: String): String?
    fun list(path: String): List<String>
}

class JvmFileAccess : FileAccess {
    override fun read(path: String): String? = runCatching { File(path).readText().trim() }.getOrNull()
    override fun list(path: String): List<String> = runCatching { File(path).list()?.sorted() }.getOrNull() ?: emptyList()
}

data class CpuTimes(val total: Long, val idle: Long)
enum class ZoneKind { SOC, GPU, BATTERY, SKIN, OTHER }
data class ZoneTemps(val soc: Reading, val gpu: Reading, val battery: Reading, val skin: Reading)
data class FreqReadings(val ratio: Reading, val cap: Reading, val perCore: List<Reading> = emptyList())

object SysfsParsers {
    /** Parses the aggregate "cpu " line of /proc/stat. */
    fun parseCpuTimes(procStat: String): CpuTimes? {
        val line = procStat.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
        val n = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (n.size < 4) return null
        val idle = n[3] + n.getOrElse(4) { 0L }                     // idle + iowait
        return CpuTimes(total = n.take(8).sum(), idle = idle)
    }

    fun loadPercent(prev: CpuTimes, cur: CpuTimes): Double? {
        val dt = cur.total - prev.total
        if (dt <= 0) return null
        val di = cur.idle - prev.idle
        return ((1.0 - di.toDouble() / dt) * 100.0).coerceIn(0.0, 100.0)
    }

    /** Thermal zone values are usually millidegrees; some drivers report degrees. Implausible values are rejected. */
    fun parseTempC(raw: String): Double? {
        val v = raw.trim().toDoubleOrNull() ?: return null
        val c = if (abs(v) >= 1000) v / 1000.0 else v
        return c.takeIf { it in 0.0..125.0 }
    }

    private val socWords = Regex("(^|[^a-z])(cpu|soc|tsens|big|mid|little|cpuss|cluster)")

    fun classifyZone(type: String): ZoneKind {
        val t = type.lowercase()
        return when {
            "batt" in t -> ZoneKind.BATTERY
            "skin" in t -> ZoneKind.SKIN
            "gpu" in t -> ZoneKind.GPU
            socWords.containsMatchIn(t) -> ZoneKind.SOC
            else -> ZoneKind.OTHER
        }
    }
}

/** Reads what the kernel exposes. On many phones most of this is blocked for normal apps; then it says so. */
class SysfsProbe(private val fs: FileAccess) {
    private var prevCpu: CpuTimes? = null

    fun cpuLoad(): Reading {
        val txt = fs.read("/proc/stat")
            ?: return Reading.unavailable("/proc/stat is not readable without elevated access")
        val cur = SysfsParsers.parseCpuTimes(txt) ?: return Reading.unavailable("could not parse /proc/stat")
        val prev = prevCpu
        prevCpu = cur
        if (prev == null) return Reading.unavailable("needs two samples")
        val load = SysfsParsers.loadPercent(prev, cur) ?: return Reading.unavailable("no time elapsed between samples")
        return Reading.measured(load, "/proc/stat")
    }

    fun cpuFreq(): FreqReadings {
        val cpus = fs.list("/sys/devices/system/cpu").filter { Regex("cpu\\d+").matches(it) }
        val ratios = ArrayList<Double>()
        val caps = ArrayList<Double>()
        val perCore = ArrayList<Reading>()
        for (c in cpus.sortedBy { it.removePrefix("cpu").toInt() }) {
            val base = "/sys/devices/system/cpu/$c/cpufreq"
            val max = fs.read("$base/cpuinfo_max_freq")?.toDoubleOrNull() ?: continue
            if (max <= 0) continue
            val cur = fs.read("$base/scaling_cur_freq")?.toDoubleOrNull()
            if (cur != null) { ratios += (cur / max).coerceIn(0.0, 1.0); perCore += Reading.measured(cur / 1000.0, "$c scaling_cur_freq (MHz)") }
            else perCore += Reading.unavailable("$c frequency not readable")
            fs.read("$base/scaling_max_freq")?.toDoubleOrNull()?.let { caps += (it / max).coerceIn(0.0, 1.0) }
        }
        val ratio = if (ratios.isEmpty()) Reading.unavailable("cpufreq files are not readable")
        else Reading.measured(ratios.average(), "scaling_cur_freq / cpuinfo_max_freq, ${ratios.size} cores")
        val cap = if (caps.isEmpty()) Reading.unavailable("cpufreq files are not readable")
        else Reading.measured(caps.average(), "scaling_max_freq / cpuinfo_max_freq, ${caps.size} cores")
        return FreqReadings(ratio, cap, perCore)
    }

    fun temps(): ZoneTemps {
        val zones = fs.list("/sys/class/thermal").filter { it.startsWith("thermal_zone") }
        val best = HashMap<ZoneKind, Pair<Double, String>>()
        for (z in zones) {
            val type = fs.read("/sys/class/thermal/$z/type") ?: continue
            val temp = fs.read("/sys/class/thermal/$z/temp")?.let { SysfsParsers.parseTempC(it) } ?: continue
            val kind = SysfsParsers.classifyZone(type)
            if (kind == ZoneKind.OTHER) continue
            val cur = best[kind]
            if (cur == null || temp > cur.first) best[kind] = temp to type   // the hottest sensor of a kind is the relevant one
        }
        fun r(kind: ZoneKind, label: String) = best[kind]?.let { Reading.measured(it.first, "thermal_zone '${it.second}'") }
            ?: Reading.unavailable("no readable $label thermal zone")
        return ZoneTemps(r(ZoneKind.SOC, "CPU/SoC"), r(ZoneKind.GPU, "GPU"), r(ZoneKind.BATTERY, "battery"), r(ZoneKind.SKIN, "skin"))
    }
}

/** Parser for `dumpsys thermalservice` output (used when Shizuku or adb gives shell access). Tolerant of format drift. */
data class HalTemp(val name: String, val type: Int, val valueC: Double)
data class ThermalDump(val status: Int?, val temps: List<HalTemp>) {
    fun toZoneTemps(): ZoneTemps {
        fun pick(vararg types: Int, label: String): Reading =
            temps.filter { it.type in types }.maxByOrNull { it.valueC }
                ?.let { Reading.measured(it.valueC, "thermalservice '${it.name}'") }
                ?: Reading.unavailable("thermalservice has no $label sensor")
        return ZoneTemps(pick(0, 13, label = "CPU/SoC"), pick(1, label = "GPU"), pick(2, label = "battery"), pick(3, label = "skin"))
    }

    companion object {
        private val tempRe = Regex("""Temperature\{mValue=(-?[\d.]+), mType=(-?\d+), mName=([^,}]+), mStatus=(-?\d+)\}""")
        private val statusRe = Regex("""Thermal Status:\s*(\d+)""")

        fun parse(text: String): ThermalDump {
            val status = statusRe.find(text)?.groupValues?.get(1)?.toIntOrNull()
            val temps = tempRe.findAll(text).mapNotNull { m ->
                val v = m.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
                if (v !in 0.0..125.0) return@mapNotNull null
                HalTemp(m.groupValues[3].trim(), m.groupValues[2].toInt(), v)
            }.toList()
            return ThermalDump(status, temps)
        }
    }
}
