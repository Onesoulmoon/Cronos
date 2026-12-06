package com.chronos.telemetry

enum class DemandLevel(val label: String) {
    INSUFFICIENT("NOT ENOUGH DATA"), LOW("LOW DEMAND"), MODERATE("MODERATE"), HIGH("HIGH DEMAND"), EXTREME("EXTREME")
}

enum class Confidence(val label: String) { LOW("Low confidence"), MEDIUM("Medium confidence"), HIGH("High confidence") }

/**
 * How much recorded evidence CRONOS needs before it puts a label on a game or on the phone.
 * One long session is an anecdote, not a pattern, so nothing is judged until several sessions agree.
 */
object Evidence {
    /** A session shorter than this is not used for any rating. */
    const val MIN_SESSION_MS = 5 * 60_000L
    const val MIN_SESSIONS = 3
    const val MIN_TOTAL_MS = 60 * 60_000L

    /** Null means "not enough data yet". */
    fun confidence(sessions: Int, totalMs: Long): Confidence? = when {
        sessions < MIN_SESSIONS || totalMs < MIN_TOTAL_MS -> null
        sessions >= 8 && totalMs >= 4 * 3_600_000L -> Confidence.HIGH
        sessions >= 5 && totalMs >= 2 * 3_600_000L -> Confidence.MEDIUM
        else -> Confidence.LOW
    }

    fun progress(sessions: Int, totalMs: Long) =
        "$sessions of ${MIN_SESSIONS} sessions, ${totalMs / 60_000} of ${MIN_TOTAL_MS / 60_000} min"
}

data class Demand(
    val level: DemandLevel,
    val sessionsUsed: Int,
    val minutesUsed: Long,
    /** One line per signal that was used, so the label can be checked against the evidence. */
    val reasons: List<String>,
    val drainPerHour: Double?,
    val avgCpu: Double?,
    val avgRam: Double?,
    val worstState: ThermalState?,
    val maxTempC: Double?,
    /** Null until there is enough data to judge. */
    val confidence: Confidence? = null,
    /** Highest battery use per hour seen in any single session, shown next to the typical (median) value. */
    val peakDrainPerHour: Double? = null,
    val peakRam: Double? = null,
)

/**
 * Classifies how demanding a game is on THIS phone, from recorded sessions only.
 * - needs at least [Evidence.MIN_SESSIONS] sessions and [Evidence.MIN_TOTAL_MS] of play with sensor data;
 * - typical use (median battery drain, average load, average memory) is scored separately from peaks (thermal events);
 * - a peak counts only when it recurs, so one hot afternoon cannot label a game;
 * - EXTREME needs medium confidence or better;
 * - signals the phone cannot provide are left out, never counted as zero.
 */
object DemandIndex {
    const val MIN_SESSION_MS = Evidence.MIN_SESSION_MS

    private fun median(v: List<Double>): Double {
        val s = v.sorted(); val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2.0
    }

    fun forSessions(all: List<SessionReport>): Demand {
        val used = all.filter { it.hasTelemetry && it.durationMs >= MIN_SESSION_MS }
        val totalMs = used.sumOf { it.durationMs }
        val conf = Evidence.confidence(used.size, totalMs)

        fun weighted(pick: (SessionReport) -> Double?): Double? {
            val parts = used.mapNotNull { s -> pick(s)?.let { it to s.durationMs } }
            if (parts.isEmpty()) return null
            return parts.sumOf { it.first * it.second } / parts.sumOf { it.second }
        }
        // typical battery use: the median session, so one odd session cannot move it
        val rates = used.filter { (it.batteryDrain ?: -1.0) >= 0 && it.durationMs >= 10 * 60_000L }
            .map { it.batteryDrain!! * 3_600_000.0 / it.durationMs }
        val drain = if (rates.size >= 2 || (rates.size == 1 && used.size == 1)) median(rates) else null
        val cpu = weighted { it.avgCpuLoad }
        val ram = weighted { it.avgRamPercent }
        val peakRam = used.mapNotNull { it.maxRamPercent }.maxOrNull()
        val states = used.map { it.worstState }.filter { it != ThermalState.UNKNOWN }
        val worst = states.maxByOrNull { it.severity }
        val temp = used.mapNotNull { it.maxSocTempC ?: it.maxBatteryTempC }.maxOrNull()
        val throttled = states.count { it.severity >= ThermalState.PROBABLE_THROTTLING.severity }
        val warm = states.count { it.severity >= ThermalState.WARNING.severity }

        val reasons = ArrayList<String>()
        if (conf == null) {
            reasons += "Not rated yet: needs ${Evidence.MIN_SESSIONS}+ sessions of ${Evidence.MIN_SESSION_MS / 60_000}+ min and ${Evidence.MIN_TOTAL_MS / 60_000}+ min in total, with sensor data"
            reasons += "So far: " + Evidence.progress(used.size, totalMs)
            return Demand(DemandLevel.INSUFFICIENT, used.size, totalMs / 60_000, reasons, drain, cpu, ram, worst, temp, null, rates.maxOrNull(), peakRam)
        }

        var points = 0; var max = 0
        // typical use
        if (drain != null) {
            points += when { drain >= 30 -> 3; drain >= 20 -> 2; drain >= 10 -> 1; else -> 0 }; max += 3
            reasons += "Typical battery use about %.0f%% per hour".format(drain)
        }
        if (cpu != null) {
            points += when { cpu >= 75 -> 2; cpu >= 50 -> 1; else -> 0 }; max += 2
            reasons += "Average CPU load %.0f%%".format(cpu)
        }
        // whole-phone memory is high on most phones even when idle: a small extra signal, never enough alone
        if (ram != null) {
            points += if (ram >= 92) 1 else 0; max += 1
            reasons += "Average system memory use %.0f%% while playing (whole phone)".format(ram)
        }
        // peaks count only when they recur
        if (worst != null) {
            val p = when {
                throttled >= 2 -> 4
                warm >= 2 -> 3
                throttled == 1 || warm == 1 -> 1
                worst == ThermalState.HIGH_TEMP && states.count { it == ThermalState.HIGH_TEMP } >= 2 -> 1
                else -> 0
            }
            points += p; max += 4
            reasons += when {
                throttled >= 2 -> "Throttling in $throttled of ${states.size} sessions"
                warm >= 2 -> "Thermal warnings in $warm of ${states.size} sessions"
                throttled == 1 || warm == 1 -> "One thermal spike in ${states.size} sessions: not treated as a pattern"
                else -> "No recurring thermal problems"
            }
        }
        if (temp != null) reasons += "Hottest reading %.1f°C".format(temp)
        if (peakRam != null && ram != null && peakRam - ram > 4) reasons += "Memory peaked at %.0f%%".format(peakRam)

        val strong = worst != null || drain != null
        val judgeable = strong || cpu != null
        val ratio = if (max == 0) 0.0 else points.toDouble() / max
        var level = when {
            !judgeable -> DemandLevel.INSUFFICIENT
            ratio >= 0.75 -> DemandLevel.EXTREME
            ratio >= 0.5 -> DemandLevel.HIGH
            ratio >= 0.25 -> DemandLevel.MODERATE
            else -> DemandLevel.LOW
        }
        if (!strong && level.ordinal > DemandLevel.MODERATE.ordinal) level = DemandLevel.MODERATE      // CPU alone caps at moderate
        if (conf == Confidence.LOW && level == DemandLevel.EXTREME) {                                   // no extreme labels on thin evidence
            level = DemandLevel.HIGH
            reasons += "Capped at HIGH until there are more sessions"
        }
        if (!judgeable) reasons += "Memory alone is not enough to judge a game: waiting for battery, temperature or CPU data"
        return Demand(level, used.size, totalMs / 60_000, reasons, drain, cpu, ram, worst, temp, conf, rates.maxOrNull(), peakRam)
    }

    fun forGame(gameId: String, sessions: List<SessionReport>) = forSessions(sessions.filter { it.gameId == gameId })

    /** Games from most to least demanding. Games without enough data come last. */
    fun rank(games: List<GameEntry>, sessions: List<SessionReport>): List<Pair<GameEntry, Demand>> =
        games.map { it to forGame(it.id, sessions) }
            .sortedWith(compareByDescending<Pair<GameEntry, Demand>> { it.second.level.ordinal.takeIf { o -> o > 0 } ?: -1 }
                .thenByDescending { it.second.drainPerHour ?: 0.0 })
}

data class DeviceGamingProfile(
    val sessionsAnalyzed: Int,
    /** Share of recorded play time spent without throttling, 0..100. Null when no session had thermal data. */
    val stabilityPercent: Double?,
    val avgDrainPerHour: Double?,
    val hoursOnFullCharge: Double?,
    val avgRamPercent: Double?,
    val hottestGame: Pair<String, Double>?,
    val hungriestBatteryGame: Pair<String, Double>?,
    val mostRamGame: Pair<String, Double>?,
    val comfortableTwoHourGames: List<String>,
    val vsPreviousMonth: List<String>,
)

object DeviceInsights {
    fun build(games: List<GameEntry>, sessions: List<SessionReport>, now: Long): DeviceGamingProfile {
        val tele = sessions.filter { it.hasTelemetry && it.durationMs >= DemandIndex.MIN_SESSION_MS }
        val thermal = tele.filter { it.worstState != ThermalState.UNKNOWN }
        val total = thermal.sumOf { it.durationMs }
        val throttled = thermal.sumOf { s -> s.events.filter { it.worst.severity >= ThermalState.PROBABLE_THROTTLING.severity }.sumOf { (it.endMs ?: s.endMs) - it.startMs } }
        val stability = if (total > 0) (1.0 - throttled.toDouble() / total).coerceIn(0.0, 1.0) * 100 else null

        val demands = games.map { it to DemandIndex.forGame(it.id, tele) }
        fun best(pick: (Demand) -> Double?) = demands.mapNotNull { (g, d) -> pick(d)?.let { g.name to it } }.maxByOrNull { it.second }
        val allDrain = DemandIndex.forSessions(tele).drainPerHour
        val comfortable = games.filter { g ->
            tele.any { it.gameId == g.id && it.durationMs >= 90 * 60_000L && it.worstState.severity in 0 until ThermalState.WARNING.severity }
        }.map { it.name }

        return DeviceGamingProfile(
            sessionsAnalyzed = tele.size, stabilityPercent = stability, avgDrainPerHour = allDrain,
            hoursOnFullCharge = allDrain?.takeIf { it > 0 }?.let { 100.0 / it },
            avgRamPercent = DemandIndex.forSessions(tele).avgRam,
            hottestGame = best { it.maxTempC }, hungriestBatteryGame = best { it.drainPerHour }, mostRamGame = best { it.avgRam },
            comfortableTwoHourGames = comfortable, vsPreviousMonth = compareMonths(tele, now),
        )
    }

    private fun compareMonths(tele: List<SessionReport>, now: Long): List<String> {
        val day = 86_400_000L
        val recent = tele.filter { it.endMs >= now - 30 * day }
        val before = tele.filter { it.endMs < now - 30 * day && it.endMs >= now - 60 * day }
        if (recent.size < 3 || before.size < 3) return listOf("Needs at least 3 sessions in each of the last two months to compare")
        val out = ArrayList<String>()
        val dr = DemandIndex.forSessions(recent).drainPerHour; val db = DemandIndex.forSessions(before).drainPerHour
        if (dr != null && db != null) out += "Battery use: %.0f%%/h now, %.0f%%/h the month before".format(dr, db)
        val tr = recent.mapNotNull { it.maxSocTempC ?: it.maxBatteryTempC }.average().takeIf { !it.isNaN() }
        val tb = before.mapNotNull { it.maxSocTempC ?: it.maxBatteryTempC }.average().takeIf { !it.isNaN() }
        if (tr != null && tb != null) out += "Average peak temperature: %.1f°C now, %.1f°C the month before".format(tr, tb)
        return out.ifEmpty { listOf("Not enough comparable data") }
    }
}

/** One axis of the phone's gaming profile. Null score means the phone has not produced enough data for it yet. */
data class ProfileAxis(val key: String, val label: String, val score: Double?, val detail: String)

/**
 * How comfortably THIS PHONE runs the games recorded so far. It describes the phone and the games, never the player:
 * heavy games are not "bad play", and a lack of data is never scored as a low result.
 */
data class GamingProfile(
    val axes: List<ProfileAxis>,
    /** Null (neutral "not enough data" state) until [Evidence] is met and at least three axes have data. */
    val overall: Double?,
    val verdict: String,
    val sessions: Int,
    val confidence: Confidence? = null,
    /** Plain-language basis, shown when the score is tapped. */
    val basis: List<String> = emptyList(),
)

object GamingProfileBuilder {
    const val NOT_ENOUGH = "NOT ENOUGH DATA YET"
    private fun clamp01(x: Double) = x.coerceIn(0.0, 1.0)

    fun build(sessions: List<SessionReport>): GamingProfile {
        val tele = sessions.filter { it.hasTelemetry && it.durationMs >= Evidence.MIN_SESSION_MS }
        val totalMs = tele.sumOf { it.durationMs }
        val conf = Evidence.confidence(tele.size, totalMs)
        val axes = ArrayList<ProfileAxis>()

        // 1. Stability: share of play time without throttling
        val thermal = tele.filter { it.worstState != ThermalState.UNKNOWN }
        val total = thermal.sumOf { it.durationMs }
        val throttled = thermal.sumOf { s -> s.events.filter { it.worst.severity >= ThermalState.PROBABLE_THROTTLING.severity }.sumOf { (it.endMs ?: s.endMs) - it.startMs } }
        axes += if (total > 0) {
            val pct = (1.0 - throttled.toDouble() / total).coerceIn(0.0, 1.0) * 100
            ProfileAxis("stability", "Stability", pct, "%.0f%% of play time without throttling".format(pct))
        } else ProfileAxis("stability", "Stability", null, "No thermal data recorded yet")

        // 2. Thermals: how far peak temperatures stay from uncomfortable levels (scale depends on the sensor)
        val temps = tele.mapNotNull { s ->
            s.maxSocTempC?.let { 1.0 - clamp01((it - 55.0) / 35.0) to it }
                ?: s.maxBatteryTempC?.let { 1.0 - clamp01((it - 33.0) / 14.0) to it }
        }
        axes += if (temps.isNotEmpty()) {
            val sc = temps.map { it.first }.average() * 100
            ProfileAxis("thermals", "Thermals", sc, "Average peak %.1f°C".format(temps.map { it.second }.average()))
        } else ProfileAxis("thermals", "Thermals", null, "No temperature recorded yet")

        // 3. Memory headroom (whole phone)
        val demand = DemandIndex.forSessions(tele)
        axes += demand.avgRam?.let {
            ProfileAxis("memory", "Memory", clamp01((100 - it) / 40.0) * 100, "%.0f%% of the phone's memory free while playing".format(100 - it))
        } ?: ProfileAxis("memory", "Memory", null, "No memory data yet")

        // 4. Endurance: playtime per full charge (typical session, not the worst one)
        val hours = demand.drainPerHour?.takeIf { it > 0 }?.let { 100.0 / it }
        axes += if (hours != null) ProfileAxis("endurance", "Endurance", clamp01((hours - 2.0) / 5.0) * 100, "About %.1f h of play per full charge".format(hours))
        else ProfileAxis("endurance", "Endurance", null, "Needs sessions of 10+ minutes unplugged")

        // 5. Sustained performance: long sessions that stayed below the warning level
        val long = tele.filter { it.durationMs >= 30 * 60_000L && it.worstState != ThermalState.UNKNOWN }
        axes += if (long.isNotEmpty()) {
            val ok = long.count { it.worstState.severity < ThermalState.WARNING.severity }
            ProfileAxis("sustained", "Sustained", ok * 100.0 / long.size, "$ok of ${long.size} sessions over 30 min stayed cool")
        } else ProfileAxis("sustained", "Sustained", null, "No recorded session over 30 minutes")

        // 6. Consistency: how similar battery use is from session to session
        val rates = tele.filter { (it.batteryDrain ?: -1.0) >= 0 && it.durationMs >= 10 * 60_000L }.map { it.batteryDrain!! * 3_600_000.0 / it.durationMs }
        axes += if (rates.size >= 3 && rates.average() > 0) {
            val mean = rates.average()
            val cv = kotlin.math.sqrt(rates.sumOf { (it - mean) * (it - mean) } / rates.size) / mean
            ProfileAxis("consistency", "Consistency", (1.0 - clamp01(cv / 0.6)) * 100, "Battery use varies %.0f%% between sessions".format(cv * 100))
        } else ProfileAxis("consistency", "Consistency", null, "Needs 3 sessions with battery data")

        val have = axes.mapNotNull { it.score }
        val ready = conf != null && have.size >= 3
        val overall = if (ready) have.average() else null
        val verdict = when {
            overall == null -> NOT_ENOUGH
            overall >= 80 -> "VERY COMFORTABLE"; overall >= 65 -> "COMFORTABLE"; overall >= 50 -> "BALANCED"; overall >= 35 -> "DEMANDING"
            else -> "VERY DEMANDING"
        }
        val basis = buildList {
            add("Average of ${have.size} measured areas, each scored 0 to 100. Areas with no data are left out, not counted as zero.")
            add("Based on ${tele.size} sessions and ${totalMs / 60_000} min of recorded play" + (conf?.let { " (${it.label.lowercase()})" } ?: ""))
            add("It describes how hard your games work this phone. It says nothing about how well you play.")
            if (conf == null) add("Not shown until there are ${Evidence.MIN_SESSIONS} sessions and ${Evidence.MIN_TOTAL_MS / 60_000} minutes with sensor data (so far: ${Evidence.progress(tele.size, totalMs)})")
        }
        return GamingProfile(axes, overall, verdict, tele.size, conf, basis)
    }
}
