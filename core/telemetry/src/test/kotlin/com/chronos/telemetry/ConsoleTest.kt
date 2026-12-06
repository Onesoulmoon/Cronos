package com.chronos.telemetry

import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val UTC = ZoneOffset.UTC
private fun at(m: Int, d: Int, h: Int = 0, min: Int = 0) = LocalDateTime.of(2026, m, d, h, min).toInstant(UTC).toEpochMilli()
private val NOW = at(11, 27, 12)
private const val MIN = 60_000L

private val hades = GameEntry("hades", "Hades", "com.supergiant.hades", Profile.BALANCED, addedMs = at(9, 1))
private val cells = GameEntry("cells", "Dead Cells", "com.playdigious.deadcells", Profile.BALANCED, addedMs = at(9, 1))

private fun sess(
    g: GameEntry, start: Long, minutes: Long, drain: Double? = null, load: Double? = null, ram: Double? = null,
    worst: ThermalState = ThermalState.NORMAL, samples: Int = 100, events: List<ThermalEvent> = emptyList(), maxTemp: Double? = null,
) = SessionReport(
    id = "s$start", gameName = g.name, gamePackage = g.packageName, profile = g.profile, startMs = start, endMs = start + minutes * MIN,
    samples = samples, batteryStart = drain?.let { 90.0 }, batteryEnd = drain?.let { 90.0 - it }, avgBatteryTempC = null,
    maxBatteryTempC = maxTemp, maxSocTempC = null, avgCpuLoad = load, events = events, worstState = worst, unavailable = emptyList(),
    gameId = g.id, avgRamPercent = ram,
)

class StatsTest {
    private val sessions = listOf(
        sess(hades, at(11, 23, 20), 60), sess(hades, at(11, 26, 21), 90), sess(hades, at(11, 27, 10), 30), sess(cells, at(11, 27, 11), 20),
    )

    @Test fun overviewCountsTimeStreaksAndWeek() {
        val o = PlayStats.overview(listOf(hades, cells), sessions, NOW, UTC)
        assertEquals(200 * MIN, o.totalMs); assertEquals(50 * MIN, o.todayMs)
        assertEquals(2, o.currentStreakDays); assertEquals(2, o.bestStreakDays)
        assertEquals(2, o.gamesThisWeek); assertEquals(4, o.sessionsThisWeek)
        assertEquals("hades", o.favoriteGameId); assertEquals(90 * MIN, o.longestSessionMs)
        assertEquals("cells", o.lastPlayedGameId)
    }

    @Test fun emptyHistoryIsSafe() {
        val o = PlayStats.overview(emptyList(), emptyList(), NOW, UTC)
        assertEquals(0, o.sessions); assertEquals(0, o.currentStreakDays); assertNull(o.favoriteGameId)
    }

    @Test fun heatmapSplitsSessionsAcrossMidnight() {
        val grid = PlayStats.heatmap(listOf(sess(hades, at(11, 26, 23, 30), 60)), UTC)
        assertEquals(30 * MIN, grid[3][23])   // Thursday 23:00 hour
        assertEquals(30 * MIN, grid[4][0])    // Friday 00:00 hour
    }

    @Test fun dailyTotalsCoverThirtyDays() {
        val d = PlayStats.daily(sessions, NOW, 30, UTC)
        assertEquals(30, d.size); assertEquals(50 * MIN, d.last().second); assertEquals(90 * MIN, d[d.size - 2].second)
    }

    @Test fun abandonedAndForgottenGames() {
        val old = listOf(sess(cells, at(11, 1, 10), 30))
        assertEquals(listOf(cells), PlayStats.abandonedAfterOne(listOf(hades, cells), old, NOW))
        assertEquals(listOf(hades), PlayStats.notOpenedSince(listOf(hades, cells), listOf(sess(cells, at(11, 20, 10), 30)), NOW, 60))
    }

    @Test fun oldRecordsAreMatchedToGames() {
        val legacy = sess(hades, at(11, 1), 30).copy(gameId = null)
        assertEquals("hades", PlayStats.normalize(listOf(legacy), listOf(hades, cells)).single().gameId)
    }

    @Test fun formatsDurations() { assertEquals("1h 08m", PlayStats.format(68 * MIN)); assertEquals("42m", PlayStats.format(42 * MIN)) }
}

class DemandTest {
    // three 20-minute sessions of the same game: enough evidence for a low-confidence rating
    private fun three(g: GameEntry, drain: Double? = null, load: Double? = null, ram: Double? = null, worst: ThermalState = ThermalState.NORMAL) =
        (0 until 3).map { sess(g, it * 100 * MIN, 20, drain = drain?.times(20.0 / 60.0), load = load, ram = ram, worst = worst) }

    @Test fun noSensorDataMeansNotEnoughData() {
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(emptyList()).level)
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(listOf(sess(hades, 0, 60, samples = 0))).level)
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(listOf(sess(hades, 0, 3))).level)   // under 5 minutes
    }

    @Test fun oneSessionNeverGetsALabel() {
        // the real-world bug: a single 20 minute session at 32%/h battery use was rated EXTREME
        val d = DemandIndex.forSessions(listOf(sess(hades, 0, 20, drain = 10.7, load = 90.0, worst = ThermalState.CONFIRMED_THROTTLING)))
        assertEquals(DemandLevel.INSUFFICIENT, d.level); assertNull(d.confidence)
        assertTrue(d.reasons.any { it.startsWith("Not rated yet") })
        // two sessions are still not enough, and neither is a lot of play in too few sessions
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(three(hades, 35.0, 90.0).take(2)).level)
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(listOf(sess(hades, 0, 200, drain = 60.0), sess(hades, 300 * MIN, 200, drain = 60.0))).level)
        // three very short sessions add up to too little play time
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions((0 until 3).map { sess(hades, it * 100 * MIN, 8, drain = 4.0) }).level)
    }

    @Test fun thinEvidenceCannotBeExtreme() {
        val heavy = DemandIndex.forSessions(three(hades, 35.0, 90.0, 90.0, ThermalState.CONFIRMED_THROTTLING))
        assertEquals(Confidence.LOW, heavy.confidence); assertEquals(DemandLevel.HIGH, heavy.level)
        // with more sessions the same game earns the extreme label
        val more = (0 until 6).map { sess(hades, it * 100 * MIN, 30, drain = 17.5, load = 90.0, ram = 90.0, worst = ThermalState.CONFIRMED_THROTTLING) }
        val d = DemandIndex.forSessions(more)
        assertEquals(Confidence.MEDIUM, d.confidence); assertEquals(DemandLevel.EXTREME, d.level)
    }

    @Test fun oneHotSessionIsAnOutlierNotAPattern() {
        val ok = (0 until 5).map { sess(cells, it * 100 * MIN, 30, drain = 4.0, load = 25.0, worst = ThermalState.NORMAL) }
        val spike = ok.toMutableList().also { it[2] = sess(cells, 200 * MIN, 30, drain = 4.0, load = 25.0, worst = ThermalState.CONFIRMED_THROTTLING) }
        val d = DemandIndex.forSessions(spike)
        assertEquals(DemandLevel.LOW, d.level); assertTrue(d.reasons.any { it.contains("not treated as a pattern") })
    }

    @Test fun typicalBatteryUseIsTheMedianNotTheWorstSession() {
        val rates = listOf(6.0, 6.0, 7.0, 6.5, 40.0)   // % per hour, one wild session
        val ss = rates.mapIndexed { i, r -> sess(cells, i * 100 * MIN, 30, drain = r * 0.5) }
        val d = DemandIndex.forSessions(ss)
        assertEquals(6.5, d.drainPerHour!!, 0.01); assertEquals(40.0, d.peakDrainPerHour!!, 0.01); assertEquals(DemandLevel.LOW, d.level)
    }

    @Test fun calmGameIsLowAndMissingSignalsAreNotCountedAsZero() {
        assertEquals(DemandLevel.LOW, DemandIndex.forSessions(three(cells, 6.0, 30.0, 50.0)).level)
        assertEquals(DemandLevel.HIGH, DemandIndex.forSessions(three(hades, 35.0, 90.0, 90.0, ThermalState.WARNING)).level)
        assertEquals(DemandLevel.HIGH, DemandIndex.forSessions(three(hades, 35.0, null, null, ThermalState.UNKNOWN)).level)   // 3 of 3: unavailable signals do not dilute it
    }

    @Test fun rankingPutsHeavyGamesFirstAndUnknownLast() {
        val r = DemandIndex.rank(listOf(cells, hades), three(hades, 35.0, 90.0, null, ThermalState.WARNING))
        assertEquals("hades", r.first().first.id); assertEquals(DemandLevel.INSUFFICIENT, r.last().second.level)
    }

    @Test fun deviceProfileStabilityAndCharge() {
        val ev = ThermalEvent(at(11, 20, 10), at(11, 20, 10) + 10 * MIN, ThermalState.PROBABLE_THROTTLING, 80.0, "x", 1, emptyList())
        val s = sess(hades, at(11, 20, 10), 60, drain = 20.0, worst = ThermalState.PROBABLE_THROTTLING, events = listOf(ev))
        val p = DeviceInsights.build(listOf(hades), listOf(s), NOW)
        assertEquals(83.3, p.stabilityPercent!!, 0.5); assertEquals(5.0, p.hoursOnFullCharge!!, 0.01)
        assertEquals("Hades", p.hungriestBatteryGame!!.first)
    }

    @Test fun twoHourComfortNeedsALongCalmSession() {
        val calm = sess(hades, at(11, 20, 10), 100, drain = 15.0)
        assertEquals(listOf("Hades"), DeviceInsights.build(listOf(hades, cells), listOf(calm), NOW).comfortableTwoHourGames)
        val hot = sess(cells, at(11, 20, 10), 100, drain = 15.0, worst = ThermalState.WARNING)
        assertTrue(DeviceInsights.build(listOf(cells), listOf(hot), NOW).comfortableTwoHourGames.isEmpty())
    }
}

class UsageSessionsTest {
    private val pk = setOf("com.supergiant.hades")
    private fun fg(t: Long) = UsageEvt(t, "com.supergiant.hades", UsageEventType.FOREGROUND)
    private fun bg(t: Long) = UsageEvt(t, "com.supergiant.hades", UsageEventType.BACKGROUND)

    @Test fun mergesShortGapsAndDropsTinySessions() {
        val ev = listOf(fg(0), bg(10 * MIN), fg(11 * MIN), bg(30 * MIN), fg(90 * MIN), bg(90 * MIN + 20_000),
            UsageEvt(5 * MIN, "com.other", UsageEventType.FOREGROUND))
        val iv = UsageSessions.build(ev, pk, nowMs = 200 * MIN)
        assertEquals(1, iv.size); assertEquals(0L, iv[0].startMs); assertEquals(30 * MIN, iv[0].endMs)
    }

    @Test fun stillOpenSessionIsMarkedOngoing() {
        val iv = UsageSessions.build(listOf(fg(0)), pk, nowMs = 40 * MIN)
        assertTrue(iv.single().ongoing); assertEquals(40 * MIN, iv.single().endMs)
    }

    @Test fun doesNotCountTimeAlreadyRecorded() {
        val iv = listOf(Interval("com.supergiant.hades", 0, 60 * MIN), Interval("com.supergiant.hades", 100 * MIN, 130 * MIN))
        val recorded = sess(hades, 5 * MIN, 50)
        var n = 0
        val out = UsageSessions.newSessions(iv, listOf(hades), listOf(recorded)) { "new${n++}" }
        assertEquals(1, out.size); assertEquals(100 * MIN, out[0].startMs)
        assertEquals(SessionSource.USAGE_STATS, out[0].source); assertEquals("hades", out[0].gameId); assertTrue(!out[0].hasTelemetry)
    }
}

class TiersAndSettingsTest {
    @Test fun autoTierFollowsMemory() {
        val gb = 1_073_741_824L
        assertEquals(Tier.LITE, Tiers.auto(2 * gb, false, 34)); assertEquals(Tier.LITE, Tiers.auto(8 * gb, true, 34))
        assertEquals(Tier.BALANCED, Tiers.auto(4 * gb, false, 34)); assertEquals(Tier.HIGH, Tiers.auto(8 * gb, false, 34))
    }

    @Test fun thermalStressStepsTheTierDown() {
        assertEquals(Tier.BALANCED, Tiers.resolve(TierMode.AUTO, Tier.HIGH, true))
        assertEquals(Tier.HIGH, Tiers.resolve(TierMode.HIGH, Tier.LITE, false))
        assertEquals(Tier.LITE, Tiers.resolve(TierMode.BALANCED, Tier.HIGH, true))
        assertTrue(Tiers.settings(Tier.LITE).pollMs > Tiers.settings(Tier.HIGH).pollMs && !Tiers.settings(Tier.LITE).blur)
    }

    @Test fun settingsRoundTripAndBadValuesFallBack() {
        val f = Files.createTempDirectory("cs").toFile().resolve("settings.json")
        val store = SettingsStore(f)
        assertEquals(AppSettings(), store.load())
        val s = AppSettings(tierMode = TierMode.LITE, accentArgb = 0xFFA07BFF, dim = 0.7f, animation = AnimationLevel.CINEMATIC, wallpaper = WallpaperMode.GRADIENT, customWallpaperFile = "w.jpg", ignoredPackages = setOf("a.b"), lastUsageSyncMs = 5L)
        store.save(s); assertEquals(s, store.load())
        f.writeText("[{\"dim\":9.0,\"tier\":\"NOPE\"}]")
        val bad = store.load(); assertEquals(0.85f, bad.dim); assertEquals(TierMode.AUTO, bad.tierMode)
    }

    @Test fun libraryKeepsRichGameFields() {
        val f = Files.createTempDirectory("cs").toFile().resolve("games.json")
        val g = GameEntry("x", "Game", "p.q", Profile.PERFORMANCE, "n", true, "x.jpg", "Dev", "RPG", listOf("offline"), 9, CompletionStatus.PLAYING, GameSource.MANUAL, 12L, 4)
        GameLibrary(f).save(listOf(g)); assertEquals(g, GameLibrary(f).load().single())
    }
}

class BatteryEstimatorTest {
    private fun s(t: Long, pct: Double, charging: Boolean? = false) = Snapshot.empty(t).copy(batteryPercent = Reading.measured(pct, "t"), charging = charging)

    @Test fun estimatesDrainFromLevelHistory() {
        val r = BatteryEstimator.drainPerHour((0..10).map { s(it * MIN, 80.0 - it * 0.2) })
        assertEquals(Provenance.ESTIMATED, r.provenance); assertEquals(12.0, r.value!!, 0.5)
    }

    @Test fun refusesWhenChargingOrTooShort() {
        assertEquals(Provenance.UNAVAILABLE, BatteryEstimator.drainPerHour((0..10).map { s(it * MIN, 80.0 - it, charging = true) }).provenance)
        assertEquals(Provenance.UNAVAILABLE, BatteryEstimator.drainPerHour((0..2).map { s(it * MIN, 80.0 - it) }).provenance)
        assertNotNull(BatteryEstimator.drainPerHour(emptyList()).source)
    }
}
