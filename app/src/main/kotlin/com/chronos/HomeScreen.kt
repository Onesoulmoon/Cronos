package com.chronos

import android.os.Environment
import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.DemandIndex
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.PlayStats
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    selectedId: String?, onSelect: (String) -> Unit, onPlay: (GameEntry) -> Unit, onDetails: (GameEntry) -> Unit,
    onAdd: () -> Unit, onStopSession: () -> Unit,
) {
    val p = LocalPalette.current
    val tier = LocalTier.current
    val style = LocalStyle.current
    val games by ChronosRuntime.games.collectAsState()
    val sessions by ChronosRuntime.sessions.collectAsState()
    val active by ChronosRuntime.active.collectAsState()
    val newGames by ChronosRuntime.newGames.collectAsState()
    val snap by ChronosRuntime.snapshot.collectAsState()
    val drain by ChronosRuntime.drainPerHour.collectAsState()
    val settings by ChronosRuntime.settings.collectAsState()

    val now = System.currentTimeMillis()
    val per = remember(sessions) { PlayStats.perGame(sessions) }
    val ordered = remember(games, per) {
        games.sortedWith(compareByDescending<GameEntry> { per[it.id]?.lastPlayedMs ?: 0L }.thenByDescending { it.addedMs })
    }
    val selected = ordered.firstOrNull { it.id == selectedId } ?: ordered.firstOrNull()
    LaunchedEffect(selected?.id) { if (selected != null && selected.id != selectedId) onSelect(selected.id) }
    val overview = remember(games, sessions) { PlayStats.overview(games, sessions, System.currentTimeMillis()) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cardH = (maxHeight * 0.33f * style.cardScale).coerceIn(84.dp, 200.dp)
        val cardW = cardH * 0.75f
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
            if (newGames.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Pill("${newGames.size} new game${if (newGames.size == 1) "" else "s"} found: review", false, onAdd)
                }
            }

            // ---- hero: text on the left, quick info on the right -----------------------------------------
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                if (selected == null) {
                    Column(Modifier.weight(1f)) {
                        Heading("Your console is empty")
                        Body("Add the games on this phone and CRONOS will track how you play them.", color = p.dim, modifier = Modifier.padding(top = 8.dp, bottom = 14.dp))
                        ActionButton("ADD GAMES", onAdd, primary = true)
                    }
                } else {
                    val st = per[selected.id]
                    val demand = remember(selected.id, sessions) { DemandIndex.forGame(selected.id, sessions) }
                    val isActive = active?.game?.id == selected.id
                    Column(Modifier.weight(1f)) {
                        val sub = listOfNotNull(selected.genre, selected.developer).joinToString("  |  ")
                        Caption(if (isActive) "Recording session" else sub.ifBlank { if (selected.source.name == "MANUAL") "Added by hand" else "Installed game" })
                        Heading(selected.name, Modifier.padding(top = 2.dp), size = 32)
                        selected.description?.let { Body(it, color = p.dim, size = 12, modifier = Modifier.padding(top = 4.dp).fillMaxWidth(0.95f), ) }
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                            Meta("Time played", PlayStats.format(st?.totalMs ?: 0))
                            Meta("Last played", ago(st?.lastPlayedMs, now))
                            Meta("Sessions", "${st?.sessions ?: 0}")
                            DemandBadge(demand.level, demand.confidence)
                        }
                        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ActionButton("PLAY", { onPlay(selected) }, primary = true, enabled = selected.packageName != null)
                            ActionButton("DETAILS", { onDetails(selected) })
                            if (active != null) ActionButton("STOP SESSION", onStopSession, danger = true)
                        }
                        if (active != null) SessionTimer(active!!.game.name, active!!.startMs)
                    }
                }
                QuickInfo(settings.quickInfo, overview.todayMs, overview.weekMs, snap, drain)
            }

            // ---- carousel ---------------------------------------------------------------------------
            if (selected != null) {
                val listState = rememberLazyListState()
                val index = ordered.indexOfFirst { it.id == selected.id }
                LaunchedEffect(index) { if (index >= 0) listState.animateScrollToItem(index) }
                LazyRow(
                    state = listState, horizontalArrangement = Arrangement.spacedBy(style.spacing),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 8.dp),
                ) {
                    items(ordered, key = { it.id }) { g ->
                        FocusCard(
                            selected = g.id == selected.id,
                            onClick = { if (g.id == selected.id) onDetails(g) else onSelect(g.id) },
                            onFocused = { onSelect(g.id) },
                            modifier = Modifier.width(cardW).height(cardH),
                        ) {
                            GameCover(g, Modifier.fillMaxSize().sharedCover(g.id), px = tier.artworkMaxPx.coerceAtMost(640))
                            if (g.favorite) Box(Modifier.padding(6.dp).size(9.dp).clip(CircleShape).background(p.warn))
                            if (active?.game?.id == g.id) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(9.dp).clip(CircleShape).background(p.bad))
                        }
                    }
                    item {
                        FocusCard(false, onAdd, {}, Modifier.width(cardW).height(cardH)) {
                            Box(Modifier.fillMaxSize().background(p.panel), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Body("+", size = 30, weight = FontWeight.Light)
                                    Caption("Add game")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The small stats panel at the right of the hero. Which lines appear is a setting. */
@Composable
private fun QuickInfo(shown: Set<String>, todayMs: Long, weekMs: Long, snap: com.chronos.telemetry.Snapshot?, drain: com.chronos.telemetry.Reading) {
    if (shown.isEmpty()) return
    val p = LocalPalette.current
    val temp = snap?.let { if (it.socTempC.available) it.socTempC else it.batteryTempC }
    val free = remember { runCatching { StatFs(Environment.getDataDirectory().path).availableBytes }.getOrNull() }
    Panel(Modifier.width(196.dp)) {
        if ("today" in shown) QuickLine("Today", PlayStats.format(todayMs), "week ${PlayStats.format(weekMs)}")
        if ("battery" in shown) QuickLine("Battery", snap?.batteryPercent?.takeIf { it.available }?.let { "%.0f%%".format(it.value) } ?: "N/A", drain.takeIf { it.available }?.let { "~%.0f%%/h".format(it.value) })
        if ("temp" in shown) QuickLine("Temperature", temp?.takeIf { it.available }?.let { "%.1f°C".format(it.value) } ?: "N/A", if (temp != null && temp === snap?.batteryTempC) "battery" else null)
        if ("memory" in shown) QuickLine("Memory", snap?.ramUsedPercent?.takeIf { it.available }?.let { "%.0f%% used".format(it.value) } ?: "N/A", null)
        if ("storage" in shown) QuickLine("Storage", free?.let { "%.0f GB free".format(it / 1_073_741_824.0) } ?: "N/A", null)
    }
}

@Composable
private fun QuickLine(label: String, value: String, note: String?) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column { Caption(label); if (note != null) Body(note, size = 9, color = p.dim) }
        Body(value, size = 14, weight = FontWeight.Light)
    }
}

@Composable
private fun Meta(label: String, value: String) {
    Column {
        Caption(label)
        Body(value, size = 16, weight = FontWeight.Light, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun SessionTimer(name: String, startMs: Long) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startMs) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val secs = ((now - startMs) / 1000).coerceAtLeast(0)
    Body("Recording $name  %d:%02d".format(secs / 60, secs % 60), color = LocalPalette.current.bad, size = 12, modifier = Modifier.padding(top = 8.dp))
}
