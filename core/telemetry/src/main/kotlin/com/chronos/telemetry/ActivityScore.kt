package com.chronos.telemetry

import java.time.Instant
import java.time.ZoneId

/**
 * An optional, friendly summary of HOW OFTEN someone plays. It is not a skill rating and it never judges: playing a little
 * is "Relaxed", not "low". It stays empty until there is enough history to mean something.
 */
data class ActivityScore(val value: Int?, val label: String, val basis: List<String>)

object ActivityScoreBuilder {
    const val MIN_SESSIONS = 5
    const val MIN_ACTIVE_DAYS = 3

    fun build(sessions: List<SessionReport>, now: Long, zone: ZoneId = ZoneId.systemDefault()): ActivityScore {
        val valid = sessions.filter { it.durationMs >= SessionRules.MIN_RECORD_MS }
        val cutoff = now - 30 * 86_400_000L
        val recent = valid.filter { it.endMs >= cutoff }
        val days = recent.map { Instant.ofEpochMilli(it.startMs).atZone(zone).toLocalDate() }.toSet()
        if (valid.size < MIN_SESSIONS || days.size < MIN_ACTIVE_DAYS) {
            return ActivityScore(null, "Not enough activity yet", listOf(
                "Shown after $MIN_SESSIONS sessions on at least $MIN_ACTIVE_DAYS different days (so far: ${valid.size} sessions, ${days.size} days in the last 30)",
                "It only describes how often you play. It is not a skill rating.",
            ))
        }
        val regularity = (days.size / 15.0).coerceAtMost(1.0)
        val variety = (recent.mapNotNull { it.gameId }.distinct().size / 4.0).coerceAtMost(1.0)
        val depth = ((recent.sumOf { it.durationMs } / recent.size.coerceAtLeast(1)) / (60 * 60_000.0)).coerceAtMost(1.0)
        val value = ((regularity * 0.5 + variety * 0.3 + depth * 0.2) * 100).toInt()
        val label = when { value < 34 -> "Relaxed"; value < 67 -> "Steady"; else -> "Frequent" }
        return ActivityScore(value, label, listOf(
            "Regularity 50%: you played on ${days.size} of the last 30 days (15 days counts as full)",
            "Variety 30%: ${recent.mapNotNull { it.gameId }.distinct().size} different games (4 counts as full)",
            "Session length 20%: average ${recent.sumOf { it.durationMs } / recent.size / 60_000} min (60 min counts as full)",
            "It only describes how often you play. Playing less is not worse.",
        ))
    }
}
