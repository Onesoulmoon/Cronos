package com.chronos.telemetry

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun m(v: Double?, src: String = "test") = if (v == null) Reading.unavailable("none") else Reading.measured(v, src)

private fun snap(
    t: Long, batt: Double? = null, soc: Double? = null, load: Double? = null, freq: Double? = null, cap: Double? = null,
    status: Int? = null, headroom: Double? = null, battPct: Double? = null, charging: Boolean? = null,
) = Snapshot(
    t, m(battPct), m(batt), m(soc), m(null), m(null), m(load), m(freq), m(cap), m(null), m(null),
    m(status?.toDouble()), m(headroom), charging,
)

class FakeFs(private val files: Map<String, String>) : FileAccess {
    override fun read(path: String) = files[path]
    override fun list(path: String): List<String> {
        val p = path.trimEnd('/') + "/"
        return files.keys.filter { it.startsWith(p) }.map { it.removePrefix(p).substringBefore('/') }.distinct().sorted()
    }
}

class SysfsTest {
    private val fs = FakeFs(mapOf(
        "/sys/class/thermal/thermal_zone0/type" to "BIG", "/sys/class/thermal/thermal_zone0/temp" to "72500",
        "/sys/class/thermal/thermal_zone1/type" to "LITTLE", "/sys/class/thermal/thermal_zone1/temp" to "55000",
        "/sys/class/thermal/thermal_zone2/type" to "battery", "/sys/class/thermal/thermal_zone2/temp" to "37400",
        "/sys/class/thermal/thermal_zone3/type" to "quiet_therm", "/sys/class/thermal/thermal_zone3/temp" to "41000",
        "/sys/class/thermal/thermal_zone4/type" to "gpu_cluster", "/sys/class/thermal/thermal_zone4/temp" to "-5",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq" to "1000000",
        "/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq" to "2000000",
        "/sys/devices/system/cpu/cpu0/cpufreq/scaling_max_freq" to "1500000",
        "/sys/devices/system/cpu/cpu1/cpufreq/scaling_cur_freq" to "2000000",
        "/sys/devices/system/cpu/cpu1/cpufreq/cpuinfo_max_freq" to "2000000",
        "/sys/devices/system/cpu/cpu1/cpufreq/scaling_max_freq" to "2000000",
        "/sys/devices/system/cpu/cpufreq/policy0" to "x",
    ))

    @Test fun picksHottestZonePerKind() {
        val t = SysfsProbe(fs).temps()
        assertEquals(72.5, t.soc.value); assertTrue(t.soc.source.contains("BIG"))
        assertEquals(37.4, t.battery.value)
        assertEquals(Provenance.UNAVAILABLE, t.gpu.provenance)   // -5 is implausible, so rejected
        assertEquals(Provenance.UNAVAILABLE, t.skin.provenance)  // "quiet_therm" is not claimed to be skin
    }

    @Test fun frequencyRatios() {
        val f = SysfsProbe(fs).cpuFreq()
        assertEquals(0.75, f.ratio.value); assertEquals(0.875, f.cap.value)
    }

    @Test fun unreadableFilesAreUnavailableNotZero() {
        val p = SysfsProbe(FakeFs(emptyMap()))
        assertEquals(Provenance.UNAVAILABLE, p.cpuLoad().provenance)
        assertEquals(Provenance.UNAVAILABLE, p.cpuFreq().ratio.provenance)
        assertEquals(Provenance.UNAVAILABLE, p.temps().soc.provenance)
    }

    @Test fun cpuLoadNeedsTwoSamples() {
        val files = HashMap<String, String>()
        files["/proc/stat"] = "cpu  100 0 100 800 0 0 0 0\ncpu0 1 1 1 1"
        val p = SysfsProbe(object : FileAccess { override fun read(path: String) = files[path]; override fun list(path: String) = emptyList<String>() })
        assertEquals(Provenance.UNAVAILABLE, p.cpuLoad().provenance)
        files["/proc/stat"] = "cpu  200 0 200 900 0 0 0 0"
        val r = p.cpuLoad()
        assertEquals(66.66, r.value!!, 0.1)   // 200 busy of 300 elapsed
    }

    @Test fun parsesThermalServiceDump() {
        val dump = """
            Thermal Status: 2
            Current temperatures from HAL:
              Temperature{mValue=36.6, mType=2, mName=battery, mStatus=0}
              Temperature{mValue=71.2, mType=0, mName=BIG, mStatus=0}
              Temperature{mValue=-99.0, mType=3, mName=bogus, mStatus=0}
        """.trimIndent()
        val d = ThermalDump.parse(dump)
        assertEquals(2, d.status); assertEquals(2, d.temps.size)
        assertEquals(71.2, d.toZoneTemps().soc.value); assertEquals(36.6, d.toZoneTemps().battery.value)
    }
}

class AnalyzerTest {
    private val th = Thresholds()
    private fun state(vararg s: Snapshot) = ThermalAnalyzer.assess(s.toList(), th)

    @Test fun androidStatusIsConfirmedThrottling() {
        val a = state(snap(0, batt = 36.0, status = 2))
        assertEquals(ThermalState.CONFIRMED_THROTTLING, a.state)
        assertTrue(a.evidence.any { it.contains("MODERATE") })
    }

    @Test fun hotWithoutThrottlingIsNotCalledThrottling() {
        assertEquals(ThermalState.HIGH_TEMP, state(snap(0, soc = 74.0, status = 0)).state)
        assertEquals(ThermalState.WARNING, state(snap(0, soc = 82.0, status = 0)).state)
    }

    @Test fun lowFrequencyCapWhileHotIsProbableThrottling() {
        assertEquals(ThermalState.PROBABLE_THROTTLING, state(snap(0, soc = 75.0, cap = 0.6)).state)
        // same cap while cool: not thermal, only mentioned
        val cool = state(snap(0, soc = 45.0, cap = 0.6))
        assertEquals(ThermalState.NORMAL, cool.state)
        assertTrue(cool.evidence.any { it.contains("cause unknown") })
    }

    @Test fun headroomForecastIsProbableNotConfirmed() {
        assertEquals(ThermalState.PROBABLE_THROTTLING, state(snap(0, batt = 36.0, headroom = 1.1)).state)
    }

    @Test fun noDataMeansUnknownNeverNormal() {
        assertEquals(ThermalState.UNKNOWN, state(snap(0)).state)
        assertEquals(ThermalState.NORMAL, state(snap(0, status = 0)).state)
    }

    @Test fun trendAndEstimateAreLabelledEstimated() {
        val hist = (0..8).map { snap(it * 10_000L, soc = 60.0 + it * 1.0) }   // +6 C/min
        val a = ThermalAnalyzer.assess(hist, th)
        assertEquals(6.0, a.trendCPerMin!!, 0.2)
        assertEquals(Provenance.ESTIMATED, a.minutesToWarning.provenance)
        assertEquals((80 - 68) / 6.0, a.minutesToWarning.value!!, 0.5)
    }

    @Test fun profilesShiftThresholds() {
        val saver = Thresholds.forProfile(Profile.BATTERY_SAVER)
        assertEquals(ThermalState.HIGH_TEMP, ThermalAnalyzer.assess(listOf(snap(0, soc = 68.0, status = 0)), saver).state)
        assertEquals(ThermalState.NORMAL, ThermalAnalyzer.assess(listOf(snap(0, soc = 68.0, status = 0)), Thresholds.forProfile(Profile.BALANCED)).state)
    }
}

class MonitorTest {
    @Test fun debouncesAndRecordsEvents() {
        val mon = ThermalMonitor(Thresholds(), Profile.BALANCED)
        var t = 0L
        fun feed(soc: Double, status: Int = 0) = mon.feed(snap(t, soc = soc, status = status, batt = 35.0)).also { t += 1000 }
        assertEquals(ThermalState.NORMAL, feed(50.0).assessment.state)
        // one hot spike does not flip the display
        assertEquals(ThermalState.NORMAL, feed(85.0).assessment.state)
        assertEquals(ThermalState.NORMAL, feed(50.0).assessment.state)
        // sustained heat does, and opens an event on the third sample
        feed(85.0); feed(85.0)
        val third = feed(85.0)
        assertEquals(ThermalState.WARNING, third.assessment.state)
        assertNotNull(third.opened); assertNotNull(mon.activeEvent)
        // recovery needs 5 calm samples
        var closed: ThermalEvent? = null
        repeat(5) { closed = feed(50.0).closed ?: closed }
        assertNotNull(closed)
        assertEquals(85.0, closed!!.peakTempC)
        assertNull(mon.activeEvent)
    }

    @Test fun finishClosesOpenEvent() {
        val mon = ThermalMonitor()
        repeat(4) { mon.feed(snap(it * 1000L, soc = 90.0, status = 0)) }
        assertNotNull(mon.activeEvent)
        val ev = mon.finish(9999)
        assertEquals(9999L, ev!!.endMs)
    }
}

class SessionTest {
    private val game = GameEntry("g1", "Hades", "com.supergiant.hades", Profile.BALANCED)

    private fun run(profile: Profile, hot: Boolean): SessionReport {
        val rec = SessionRecorder(game, profile, 0L, "s-${profile.name}")
        val mon = ThermalMonitor()
        for (i in 0 until 12) {
            val s = snap(i * 60_000L, batt = if (hot) 41.0 else 35.0, soc = if (hot) 85.0 else 55.0, status = 0, battPct = 90.0 - i * (if (hot) 2.0 else 1.0))
            rec.onSample(s, mon.feed(s))
        }
        return rec.finish(12 * 60_000L, mon.finish(12 * 60_000L))
    }

    @Test fun reportTellsTheTruthIncludingGaps() {
        val r = run(Profile.BALANCED, hot = true)
        assertEquals(12, r.samples); assertEquals(85.0, r.maxSocTempC); assertEquals(41.0, r.maxBatteryTempC)
        assertTrue(r.events.isNotEmpty()); assertEquals(ThermalState.WARNING, r.worstState)
        assertTrue("CPU load" in r.unavailable && "GPU load" in r.unavailable)
        assertTrue("battery temperature" !in r.unavailable)
        assertEquals(22.0, r.batteryDrain)
    }

    @Test fun compareSessions() {
        val lines = SessionCompare.summarize(run(Profile.PERFORMANCE, true), run(Profile.BATTERY_SAVER, false))
        assertTrue(lines.any { it.startsWith("Battery use per 30 min") })
        assertTrue(lines.any { it.contains("Thermal events: A 1, B 0") })
    }

    @Test fun storesRoundTripAndSurviveCorruption() {
        val dir = Files.createTempDirectory("chronos").toFile()
        val games = GameLibrary(dir.resolve("games.json"))
        games.save(listOf(game, GameEntry("g2", "Dead \"Cells\" \u00e9\u4f60", null, Profile.PERFORMANCE, "note\nline2")))
        assertEquals(2, games.load().size); assertEquals("Dead \"Cells\" \u00e9\u4f60", games.load()[1].name)

        val hist = SessionHistory(dir.resolve("sessions.json"))
        val r = run(Profile.BALANCED, hot = true)
        hist.append(r)
        val back = hist.load().single()
        assertEquals(r.copy(events = emptyList()).copy(events = back.events), back.copy(events = back.events))
        assertEquals(r.events.size, back.events.size); assertEquals(r.unavailable, back.unavailable)
        hist.delete(r.id); assertTrue(hist.load().isEmpty())

        dir.resolve("games.json").writeText("{not json")
        assertTrue(games.load().isEmpty())                       // corrupt file does not crash
        assertTrue(dir.resolve("games.json.corrupt").exists())   // and is kept for inspection
    }
}

class MiniJsonTest {
    @Test fun roundTrip() {
        val v = mapOf("a" to listOf(1L, 2.5, null, true), "s" to "q\"\\\n\t\u0001é\uD83D\uDE00", "n" to mapOf<String, Any?>())
        assertEquals(v, MiniJson.parse(MiniJson.write(v)))
    }

    @Test fun rejectsBadInput() {
        for (bad in listOf("{", "[1,]", "{\"a\" 1}", "tru", "\"abc", "[1] x")) assertFailsWith<IllegalArgumentException>(bad) { MiniJson.parse(bad) }
    }
}
