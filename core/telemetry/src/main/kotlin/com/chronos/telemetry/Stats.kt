package com.chronos.telemetry

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class GameStat(
    val gameId: String,
    val totalMs: Long,
    val sessions: Int,
    val avgMs: Long,
    val longestMs: Long,
    val firstPlayedMs: Long?,
    val lastPlayedMs: Long?,
)

data class Overview(
    val totalGames: Int,
    val totalMs: Long,
    val sessions: Int,
    val avgSessionMs: Long,
    val longestSessionMs: Long,
    val longestSessionGameId: String?,
    val gamesThisWeek: Int,
    val gamesThisMonth: Int,
    val sessionsThisWeek: Int,
    val sessionsThisMonth: Int,
    val todayMs: Long,
    val weekMs: Long,
    val favoriteGameId: String?,
    val lastPlayedGameId: String?,
    val completed: Int,
    val currentStreakDays: Int,
    val bestStreakDays: Int,
)

/** All play-time statistics. Pure functions over the recorded sessions; nothing is stored twice. */
object PlayStats {
    /** Older records may lack a game id; match them to a library entry by package, then by name. */
    fun normalize(sessions: List<SessionReport>, games: List<GameEntry>): List<SessionReport> = sessions.map { s ->
        if (s.gameId != null && games.any { it.id == s.gameId }) s
        else {
            val g = games.firstOrNull { s.gamePackage != null && it.packageName == s.gamePackage }
                ?: games.firstOrNull { it.name == s.gameName }
            if (g != null) s.copy(gameId = g.id) else s
        }
    }

    fun perGame(sessions: List<SessionReport>): Map<String, GameStat> =
        sessions.filter { it.gameId != null && it.durationMs > 0 }.groupBy { it.gameId!! }.mapValues { (id, list) ->
            val total = list.sumOf { it.durationMs }
            GameStat(id, total, list.size, total / list.size, list.maxOf { it.durationMs }, list.minOf { it.startMs }, list.maxOf { it.endMs })
        }

    fun overview(games: List<GameEntry>, sessions: List<SessionReport>, now: Long, zone: ZoneId = ZoneId.systemDefault()): Overview {
        val valid = sessions.filter { it.durationMs > 0 }
        val per = perGame(valid)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val weekStart = today.minusDays((today.dayOfWeek.value - 1).toLong())   // Monday
        val monthStart = today.withDayOfMonth(1)
        fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val week = valid.filter { !date(it.startMs).isBefore(weekStart) }
        val month = valid.filter { !date(it.startMs).isBefore(monthStart) }
        val longest = valid.maxByOrNull { it.durationMs }

        val days = playedDays(valid, zone)
        var cur = 0
        var d = if (today in days) today else today.minusDays(1)
        while (d in days) { cur++; d = d.minusDays(1) }
        var best = 0; var run = 0; var prev: LocalDate? = null
        for (x in days.sorted()) { run = if (prev != null && x == prev.plusDays(1)) run + 1 else 1; best = maxOf(best, run); prev = x }

        return Overview(
            totalGames = games.size,
            totalMs = valid.sumOf { it.durationMs },
            sessions = valid.size,
            avgSessionMs = if (valid.isEmpty()) 0 else valid.sumOf { it.durationMs } / valid.size,
            longestSessionMs = longest?.durationMs ?: 0,
            longestSessionGameId = longest?.gameId,
            gamesThisWeek = week.mapNotNull { it.gameId }.distinct().size,
            gamesThisMonth = month.mapNotNull { it.gameId }.distinct().size,
            sessionsThisWeek = week.size, sessionsThisMonth = month.size,
            todayMs = valid.filter { date(it.startMs) == today }.sumOf { it.durationMs },
            weekMs = week.sumOf { it.durationMs },
            favoriteGameId = per.maxByOrNull { it.value.totalMs }?.key,
            lastPlayedGameId = per.maxByOrNull { it.value.lastPlayedMs ?: 0 }?.key,
            completed = games.count { it.status == CompletionStatus.COMPLETED },
            currentStreakDays = cur, bestStreakDays = best,
        )
    }

    /** Every local date on which something was played (a session crossing midnight counts for both days). */
    private fun playedDays(sessions: List<SessionReport>, zone: ZoneId): Set<LocalDate> {
        val out = HashSet<LocalDate>()
        for (s in sessions) {
            var d = Instant.ofEpochMilli(s.startMs).atZone(zone).toLocalDate()
            val last = Instant.ofEpochMilli(s.endMs - 1).atZone(zone).toLocalDate()
            while (!d.isAfter(last)) { out += d; d = d.plusDays(1) }
        }
        return out
    }

    private inline fun forEachHour(start: Long, end: Long, zone: ZoneId, f: (ZonedDateTime, Long) -> Unit) {
        var t = start
        while (t < end) {
            val z = Instant.ofEpochMilli(t).atZone(zone)
            val next = z.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
            val seg = minOf(end, next) - t
            if (seg <= 0) break
            f(z, seg)
            t += seg
        }
    }

    /** Milliseconds played per weekday (0 = Monday) and hour of day. */
    fun heatmap(sessions: List<SessionReport>, zone: ZoneId = ZoneId.systemDefault()): Array<LongArray> {
        val grid = Array(7) { LongArray(24) }
        for (s in sessions) if (s.durationMs > 0) forEachHour(s.startMs, s.endMs, zone) { z, ms -> grid[z.dayOfWeek.value - 1][z.hour] += ms }
        return grid
    }

    /** Play time per day for the last [days] days, oldest first, today included. */
    fun daily(sessions: List<SessionReport>, now: Long, days: Int = 30, zone: ZoneId = ZoneId.systemDefault()): List<Pair<LocalDate, Long>> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val totals = HashMap<LocalDate, Long>()
        for (s in sessions) if (s.durationMs > 0) forEachHour(s.startMs, s.endMs, zone) { z, ms -> totals.merge(z.toLocalDate(), ms, Long::plus) }
        return (days - 1 downTo 0).map { today.minusDays(it.toLong()).let { d -> d to (totals[d] ?: 0L) } }
    }

    /** Play time per game over the last [days] days, most played first. */
    fun recentByGame(sessions: List<SessionReport>, now: Long, days: Int = 30): List<Pair<String, Long>> {
        val cutoff = now - days * 86_400_000L
        return sessions.filter { it.gameId != null && it.endMs >= cutoff && it.durationMs > 0 }
            .groupBy { it.gameId!! }.mapValues { (_, l) -> l.sumOf { it.durationMs } }
            .toList().sortedByDescending { it.second }
    }

    /** Games played exactly once and not opened since [idleDays]. */
    fun abandonedAfterOne(games: List<GameEntry>, sessions: List<SessionReport>, now: Long, idleDays: Int = 14): List<GameEntry> {
        val per = perGame(sessions)
        return games.filter { g -> per[g.id]?.let { it.sessions == 1 && now - (it.lastPlayedMs ?: now) > idleDays * 86_400_000L } == true }
    }

    /** Games not opened for [days] days (or never opened, if they were added that long ago). */
    fun notOpenedSince(games: List<GameEntry>, sessions: List<SessionReport>, now: Long, days: Int = 60): List<GameEntry> {
        val per = perGame(sessions)
        val limit = days * 86_400_000L
        return games.filter { g ->
            val last = per[g.id]?.lastPlayedMs
            if (last != null) now - last > limit else g.addedMs > 0 && now - g.addedMs > limit
        }
    }

    fun format(ms: Long): String {
        val totalMin = ms / 60_000
        val h = totalMin / 60; val m = totalMin % 60
        return if (h > 0) "${h}h ${"%02d".format(m)}m" else "${m}m"
    }
}
