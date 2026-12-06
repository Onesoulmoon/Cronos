package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.DemandIndex
import com.chronos.telemetry.DeviceInsights
import com.chronos.telemetry.GamingProfileBuilder
import com.chronos.telemetry.PlayStats

@Composable
fun StatsScreen() {
    val p = LocalPalette.current
    val games by ChronosRuntime.games.collectAsState()
    val sessions by ChronosRuntime.sessions.collectAsState()
    val now = System.currentTimeMillis()
    val names = remember(games) { games.associate { it.id to it.name } }

    val overview = remember(games, sessions) { PlayStats.overview(games, sessions, System.currentTimeMillis()) }
    val heat = remember(sessions) { PlayStats.heatmap(sessions) }
    val daily = remember(sessions) { PlayStats.daily(sessions, System.currentTimeMillis(), 30) }
    val recent = remember(sessions) { PlayStats.recentByGame(sessions, System.currentTimeMillis(), 30).take(6) }
    val rank = remember(games, sessions) { DemandIndex.rank(games, sessions) }
    val device = remember(games, sessions) { DeviceInsights.build(games, sessions, System.currentTimeMillis()) }
    val abandoned = remember(games, sessions) { PlayStats.abandonedAfterOne(games, sessions, System.currentTimeMillis()) }
    val forgotten = remember(games, sessions) { PlayStats.notOpenedSince(games, sessions, System.currentTimeMillis()) }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("Your gaming profile", size = 24)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Games", "${overview.totalGames}", Modifier.weight(1f))
            StatTile("Total time", PlayStats.format(overview.totalMs), Modifier.weight(1f))
            StatTile("Avg session", PlayStats.format(overview.avgSessionMs), Modifier.weight(1f))
            StatTile("Longest", PlayStats.format(overview.longestSessionMs), Modifier.weight(1f), sub = overview.longestSessionGameId?.let { names[it] })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("This week", "${overview.gamesThisWeek} games", Modifier.weight(1f), sub = "${overview.sessionsThisWeek} sessions, ${PlayStats.format(overview.weekMs)}")
            StatTile("This month", "${overview.gamesThisMonth} games", Modifier.weight(1f), sub = "${overview.sessionsThisMonth} sessions")
            StatTile("Streak", "${overview.currentStreakDays} days", Modifier.weight(1f), sub = "best ${overview.bestStreakDays}", info = "Days in a row with any play")
            StatTile("Completed", "${overview.completed}", Modifier.weight(1f), info = "Games you marked as completed")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Favorite", overview.favoriteGameId?.let { names[it] } ?: "None yet", Modifier.weight(1f), info = "The game with the most play time")
            StatTile("Last played", overview.lastPlayedGameId?.let { names[it] } ?: "None yet", Modifier.weight(1f))
            StatTile("Today", PlayStats.format(overview.todayMs), Modifier.weight(1f))
            StatTile("Sessions", "${overview.sessions}", Modifier.weight(1f), info = "All recorded and imported sessions")
        }

        Heading("Activity", size = 20, modifier = Modifier.padding(top = 8.dp))
        Panel(Modifier.fillMaxWidth()) {
            Caption("Hours per day, last 30 days")
            BarChart(daily.map { it.first.toString() to it.second / 3_600_000.0 }, Modifier.padding(top = 6.dp), format = { "%.1f h".format(it) }, label = "Hours per day, last 30 days")
        }
        Panel(Modifier.fillMaxWidth()) {
            Caption("When you play")
            HeatGrid(heat, Modifier.padding(top = 6.dp))
        }
        Panel(Modifier.fillMaxWidth()) {
            Caption("Most played, last 30 days")
            if (recent.isEmpty()) Body("No play recorded in the last 30 days.", color = p.dim, size = 12)
            val top = recent.firstOrNull()?.second ?: 1L
            recent.forEach { (id, ms) ->
                Column(Modifier.padding(top = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Body(names[id] ?: "Removed game", size = 12); Body(PlayStats.format(ms), size = 12, color = p.dim) }
                    Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.panel)) {
                        Box(Modifier.fillMaxWidth((ms.toFloat() / top).coerceIn(0.02f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.accent))
                    }
                }
            }
        }

        Heading("Demand on your phone", size = 20, modifier = Modifier.padding(top = 8.dp))
        Panel(Modifier.fillMaxWidth()) {
            Caption("Games ranked by measured demand")
            if (games.isEmpty()) Body("Add games first.", color = p.dim, size = 12)
            rank.forEach { (g, d) ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Body(g.name, size = 13)
                        Body(
                            if (d.level == com.chronos.telemetry.DemandLevel.INSUFFICIENT) com.chronos.telemetry.Evidence.progress(d.sessionsUsed, d.minutesUsed * 60_000L)
                            else d.drainPerHour?.let { "typically ~%.0f%% battery/h".format(it) } ?: "no battery data",
                            size = 10, color = p.dim,
                        )
                    }
                    DemandBadge(d.level, d.confidence)
                }
            }
                    }
        val profile = remember(sessions) { GamingProfileBuilder.build(sessions) }
        var basisOpen by remember { mutableStateOf(false) }
        var openAxis by remember { mutableStateOf<String?>(null) }
        Panel(Modifier.fillMaxWidth()) {
            Caption("How comfortably your phone runs your games")
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                RadarChart(profile.axes.map { a -> a.score?.let { (it / 100.0).toFloat() } }, size = 150.dp)
                Column(Modifier.weight(1f)) {
                    Row(Modifier.clickable { basisOpen = !basisOpen }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Body(profile.overall?.let { "%.0f".format(it) } ?: "--", size = 34, weight = FontWeight.Light)
                        Column {
                            val vc = when (profile.verdict) { "VERY COMFORTABLE", "COMFORTABLE" -> p.good; "BALANCED" -> p.accent; "DEMANDING", "VERY DEMANDING" -> p.warn; else -> p.dim }
                            Body(profile.verdict, size = 13, weight = FontWeight.Medium, color = vc)
                            Body(profile.confidence?.label ?: com.chronos.telemetry.Evidence.progress(profile.sessions, profile.axes.size.let { _ -> sessions.filter { it.hasTelemetry && it.durationMs >= com.chronos.telemetry.Evidence.MIN_SESSION_MS }.sumOf { it.durationMs } }), size = 10, color = p.dim)
                        }
                    }
                    if (basisOpen) profile.basis.forEach { Body(it, size = 11, color = p.dim, modifier = Modifier.padding(top = 3.dp)) }
                    profile.axes.forEach { a ->
                        Column(Modifier.padding(top = 6.dp).clickable { openAxis = if (openAxis == a.key) null else a.key }) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Body(a.label, size = 12)
                                Body(a.score?.let { "%.0f".format(it) } ?: "N/A", size = 12, color = p.dim)
                            }
                            ScoreBar(a.score?.let { (it / 100.0).toFloat() })
                            if (openAxis == a.key) Body(a.detail, size = 11, color = p.dim)
                        }
                    }
                }
            }
        }
        if (device.sessionsAnalyzed > 0) Panel(Modifier.fillMaxWidth()) {
            Caption("Highlights")
            ProfileLine("Gets hottest", device.hottestGame?.let { "${it.first} (%.1f°C)".format(it.second) })
            ProfileLine("Uses the most battery", device.hungriestBatteryGame?.let { "${it.first} (~%.0f%%/h)".format(it.second) })
            ProfileLine("Uses the most memory", device.mostRamGame?.let { "${it.first} (%.0f%%)".format(it.second) })
            ProfileLine("Playtime per full charge", device.hoursOnFullCharge?.let { "~%.1f h".format(it) })
            ProfileLine("Comfortable for 2 hours", device.comfortableTwoHourGames.joinToString().ifBlank { null })
            device.vsPreviousMonth.forEach { Body(it, size = 11, color = p.dim, modifier = Modifier.padding(top = 4.dp)) }
        }

        if (abandoned.isNotEmpty() || forgotten.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
            Caption("Worth a look")
            if (abandoned.isNotEmpty()) Body("Played once, then left: ${abandoned.joinToString { it.name }}", size = 12, modifier = Modifier.padding(top = 6.dp))
            if (forgotten.isNotEmpty()) Body("Not opened for over 2 months: ${forgotten.joinToString { it.name }}", size = 12, modifier = Modifier.padding(top = 6.dp))
        }
        Body(" ", modifier = Modifier.padding(bottom = 12.dp))
    }
}

@Composable
private fun ProfileLine(label: String, value: String?) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Body(label, size = 12, color = LocalPalette.current.dim)
        Body(value ?: "Not enough data", size = 12)
    }
}
