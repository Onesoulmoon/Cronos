package com.chronos.telemetry

enum class UsageEventType { FOREGROUND, BACKGROUND }
data class UsageEvt(val timeMs: Long, val packageName: String, val type: UsageEventType)
data class Interval(val packageName: String, val startMs: Long, val endMs: Long, val ongoing: Boolean = false)

/** Turns Android usage events (which app was in front, and when) into play sessions. */
object UsageSessions {
    fun build(
        events: List<UsageEvt>, packages: Set<String>, nowMs: Long,
        mergeGapMs: Long = 2 * 60_000L, minMs: Long = 60_000L,
    ): List<Interval> {
        val open = HashMap<String, Long>()
        val raw = HashMap<String, MutableList<Interval>>()
        for (e in events.filter { it.packageName in packages }.sortedBy { it.timeMs }) {
            when (e.type) {
                UsageEventType.FOREGROUND -> if (e.packageName !in open) open[e.packageName] = e.timeMs
                UsageEventType.BACKGROUND -> open.remove(e.packageName)?.let { s ->
                    if (e.timeMs > s) raw.getOrPut(e.packageName) { ArrayList() } += Interval(e.packageName, s, e.timeMs)
                }
            }
        }
        for ((pkg, start) in open) raw.getOrPut(pkg) { ArrayList() } += Interval(pkg, start, nowMs, ongoing = true)

        val out = ArrayList<Interval>()
        for ((pkg, list) in raw) {
            var cur: Interval? = null
            for (i in list.sortedBy { it.startMs }) {
                val c = cur
                cur = if (c != null && i.startMs - c.endMs <= mergeGapMs) c.copy(endMs = maxOf(c.endMs, i.endMs), ongoing = i.ongoing)
                else { if (c != null) out += c; i }
            }
            cur?.let { out += it }
        }
        return out.filter { it.endMs - it.startMs >= minMs }.sortedBy { it.startMs }
    }

    /** Drops intervals already covered by a recorded session of the same game, so nothing is counted twice. */
    fun newSessions(intervals: List<Interval>, games: List<GameEntry>, existing: List<SessionReport>, idFactory: () -> String): List<SessionReport> {
        val byPkg = games.filter { it.packageName != null }.associateBy { it.packageName!! }
        return intervals.filter { !it.ongoing }.mapNotNull { iv ->
            val game = byPkg[iv.packageName] ?: return@mapNotNull null
            val len = iv.endMs - iv.startMs
            val covered = existing.filter { it.gameId == game.id }.sumOf { (minOf(it.endMs, iv.endMs) - maxOf(it.startMs, iv.startMs)).coerceAtLeast(0) }
            if (covered * 2 >= len) null else SessionReport.external(game, iv.startMs, iv.endMs, SessionSource.USAGE_STATS, idFactory())
        }
    }
}
