package com.chronos

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.CompletionStatus
import com.chronos.telemetry.DemandIndex
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.PlayStats
import com.chronos.telemetry.SessionReport
import com.chronos.telemetry.SessionSource
import com.chronos.telemetry.ThermalState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class DetailTab(val label: String) {
    OVERVIEW("Overview"), PERFORMANCE("Performance"), ACTIVITY("Activity"), CUSTOMIZE("Customize"), OPTIONS("Options")
}

private fun clock(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))
private fun day(ms: Long) = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
fun DetailScreen(gameId: String, onClose: () -> Unit, onPlay: (GameEntry) -> Unit, onFindArt: (String) -> Unit) {
    val p = LocalPalette.current
    val games by ChronosRuntime.games.collectAsState()
    val sessions by ChronosRuntime.sessions.collectAsState()
    val active by ChronosRuntime.active.collectAsState()
    val game = games.firstOrNull { it.id == gameId }
    if (game == null) { LaunchedEffect(Unit) { onClose() }; return }
    var tabName by rememberSaveable { mutableStateOf(DetailTab.OVERVIEW.name) }
    val tab = DetailTab.valueOf(tabName)
    val mine = remember(sessions, game.id) { sessions.filter { it.gameId == game.id } }

    Row(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(150.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GameCover(game, Modifier.fillMaxWidth().aspectRatio(0.75f).sharedCover(game.id), px = 640)
            ActionButton("PLAY", { onPlay(game) }, Modifier.fillMaxWidth(), primary = true, enabled = game.packageName != null)
            ActionButton(if (game.favorite) "FAVORITE" else "ADD FAVORITE", { ChronosRuntime.updateGame(game.id) { it.copy(favorite = !it.favorite) } }, Modifier.fillMaxWidth())
            ActionButton("BACK", onClose, Modifier.fillMaxWidth())
        }
        Column(Modifier.weight(1f)) {
            Caption("${game.source.name.lowercase()}  |  ${game.status.label}")
            Heading(game.name, size = 30)
            LazyRow(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(DetailTab.values().toList()) { t -> Pill(t.label, t == tab, { tabName = t.name }) }
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (tab) {
                    DetailTab.OVERVIEW -> OverviewTab(game, mine)
                    DetailTab.PERFORMANCE -> PerformanceTab(game, mine)
                    DetailTab.ACTIVITY -> ActivityTab(game, mine)
                    DetailTab.CUSTOMIZE -> CustomizeTab(game, onFindArt)
                    DetailTab.OPTIONS -> OptionsTab(game, onClose, onPlay)
                }
            }
        }
    }
}

@Composable
private fun OverviewTab(game: GameEntry, mine: List<SessionReport>) {
    val p = LocalPalette.current
    val st = remember(mine) { PlayStats.perGame(mine)[game.id] }
    val now = System.currentTimeMillis()
    val size by produceState<String?>(null, game.packageName) {
        value = withContext(Dispatchers.IO) {
            val pkg = game.packageName ?: return@withContext "N/A"
            ChronosRuntime.scanner.sizeBytes(pkg)?.let { "%.2f GB".format(it / 1_073_741_824.0) } ?: "N/A"
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Playtime", PlayStats.format(st?.totalMs ?: 0), Modifier.weight(1f))
        StatTile("Sessions", "${st?.sessions ?: 0}", Modifier.weight(1f))
        StatTile("Avg session", PlayStats.format(st?.avgMs ?: 0), Modifier.weight(1f))
        StatTile("Longest", PlayStats.format(st?.longestMs ?: 0), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Last played", ago(st?.lastPlayedMs, now), Modifier.weight(1f))
        StatTile("Launches", "${game.launchCount}", Modifier.weight(1f), info = "Launches started from CRONOS")
        StatTile("Install size", size ?: "...", Modifier.weight(1f), info = if (size == "N/A") "Needs usage access" else null)
        StatTile("Rating", game.rating?.let { "$it / 10" } ?: "Not rated", Modifier.weight(1f))
    }
    game.description?.let { d -> Panel(Modifier.fillMaxWidth()) { Caption("About"); Body(d, size = 12, modifier = Modifier.padding(top = 4.dp)) } }
    Panel(Modifier.fillMaxWidth()) {
        Info("Developer", game.developer ?: "Not set"); Info("Genre", game.genre ?: "Not set")
        Info("Package", game.packageName ?: "None"); Info("Alert profile", game.profile.label)
        Info("Tags", if (game.tags.isEmpty()) "None" else game.tags.joinToString())
        if (game.notes.isNotBlank()) Info("Notes", game.notes)
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Body(label, color = LocalPalette.current.dim, size = 12)
        Body(value, size = 12)
    }
}

@Composable
private fun PerformanceTab(game: GameEntry, mine: List<SessionReport>) {
    val p = LocalPalette.current
    val demand = remember(mine) { DemandIndex.forSessions(mine) }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Resource demand on this phone")
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DemandBadge(demand.level, demand.confidence)
            Body("${demand.sessionsUsed} sessions, ${demand.minutesUsed} min analysed", color = p.dim, size = 12)
        }
        demand.reasons.forEach { Body("- $it", size = 12) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatTile("Battery per hour", demand.drainPerHour?.let { "%.0f%%".format(it) } ?: "N/A", Modifier.weight(1f), sub = demand.peakDrainPerHour?.let { "typical, peak %.0f%%".format(it) }, info = "Median of your recorded sessions, estimated from the battery level")
        StatTile("Peak temperature", demand.maxTempC?.let { "%.1f°C".format(it) } ?: "N/A", Modifier.weight(1f))
        StatTile("Avg CPU load", demand.avgCpu?.let { "%.0f%%".format(it) } ?: "N/A", Modifier.weight(1f))
        StatTile("Avg memory use", demand.avgRam?.let { "%.0f%%".format(it) } ?: "N/A", Modifier.weight(1f), info = "Whole phone: Android does not let apps read another app's memory")
    }
    val long = mine.filter { it.hasTelemetry && it.durationMs >= 90 * 60_000L }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Comfortable for two hours?")
        Body(
            when {
                long.any { it.worstState.severity in 0 until ThermalState.WARNING.severity } -> "Yes. A recorded session of ${PlayStats.format(long.first { it.worstState.severity in 0 until ThermalState.WARNING.severity }.durationMs)} stayed below the warning level."
                long.isNotEmpty() -> "Not comfortably. Long sessions reached a thermal warning or worse."
                else -> "Not enough data. No recorded session of 90 minutes or more with sensor data."
            },
            size = 13, modifier = Modifier.padding(top = 4.dp),
        )
    }
    val tele = mine.filter { it.hasTelemetry }.sortedByDescending { it.startMs }.take(6)
    if (tele.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
        Caption("Session comparison")
        tele.forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Body(day(s.startMs), size = 12, color = p.dim)
                Body(PlayStats.format(s.durationMs), size = 12)
                Body(s.batteryDrain?.let { "-%.0f%%".format(it) } ?: "battery N/A", size = 12)
                Body((s.maxSocTempC ?: s.maxBatteryTempC)?.let { "%.1f°C".format(it) } ?: "temp N/A", size = 12)
                Body(s.worstState.label, size = 11, color = stateColor(s.worstState))
            }
        }
    }
}

@Composable
private fun ActivityTab(game: GameEntry, mine: List<SessionReport>) {
    val p = LocalPalette.current
    val now = System.currentTimeMillis()
    val list = remember(mine) { mine.sortedByDescending { it.startMs } }
    list.firstOrNull()?.let { s ->
        Panel(Modifier.fillMaxWidth()) {
            Caption("Last session")
            Body("${clock(s.startMs)}  ${game.name} launched", size = 12, modifier = Modifier.padding(top = 4.dp))
            s.batteryStart?.let { Body("${clock(s.startMs)}  battery ${"%.0f".format(it)}%", size = 12, color = p.dim) }
            Body("${clock(s.endMs)}  session ended${s.batteryEnd?.let { ", battery ${"%.0f".format(it)}%" } ?: ""}", size = 12)
            Body("Total ${PlayStats.format(s.durationMs)}", size = 12, weight = FontWeight.Medium)
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Playtime, last 14 days")
        val daily = remember(mine) { PlayStats.daily(mine, System.currentTimeMillis(), 14) }
        BarChart(daily.map { it.first.toString() to it.second / 3_600_000.0 }, Modifier.padding(top = 6.dp), format = { "%.1f h".format(it) }, label = "Hours per day")
    }
    AddSession(game)
    Panel(Modifier.fillMaxWidth()) {
        Caption("Sessions (${list.size})")
        if (list.isEmpty()) Body("Nothing recorded yet.", color = p.dim, size = 12)
        list.take(40).forEach { s ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Body("${day(s.startMs)}  ${PlayStats.format(s.durationMs)}", size = 12)
                    Caption(when (s.source) { SessionSource.CRONOS -> "Recorded by CRONOS"; SessionSource.USAGE_STATS -> "From Android usage history"; SessionSource.MANUAL -> "Added by hand" })
                }
                ActionButton("DELETE", { ChronosRuntime.deleteSession(s.id) }, danger = true)
            }
        }
    }
}

@Composable
private fun AddSession(game: GameEntry) {
    var minutes by remember { mutableStateOf(60) }
    var daysAgo by remember { mutableStateOf(0) }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Add a missing session")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ActionButton("-10", { minutes = (minutes - 10).coerceAtLeast(10) })
            Body("$minutes min", size = 13)
            ActionButton("+10", { minutes += 10 })
            Body(if (daysAgo == 0) "today" else "$daysAgo days ago", size = 13, modifier = Modifier.padding(start = 10.dp))
            ActionButton("EARLIER", { daysAgo += 1 })
            ActionButton("LATER", { daysAgo = (daysAgo - 1).coerceAtLeast(0) })
            ActionButton("ADD", {
                val start = System.currentTimeMillis() - daysAgo * 86_400_000L - minutes * 60_000L
                ChronosRuntime.addManualSession(game, start, minutes.toLong())
            }, primary = true)
        }
    }
}

@Composable
private fun CustomizeTab(game: GameEntry, onFindArt: (String) -> Unit) {
    val collections by ChronosRuntime.collections.collectAsState()
    val scope = rememberCoroutineScope()
    var name by remember(game.id) { mutableStateOf(game.name) }
    var tags by remember(game.id) { mutableStateOf(game.tags.joinToString(", ")) }
    var notes by remember(game.id) { mutableStateOf(game.notes) }
    var genre by remember(game.id) { mutableStateOf(game.genre ?: "") }
    var developer by remember(game.id) { mutableStateOf(game.developer ?: "") }

    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val file = ChronosRuntime.art.import(uri, game.id)
            if (file != null) {
                ChronosRuntime.art.delete(game.coverFile)
                ChronosRuntime.updateGame(game.id) { it.copy(coverFile = file) }
            }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Artwork")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("FIND ONLINE", { onFindArt(game.id) }, primary = true)
            ActionButton("CHOOSE COVER", { pickCover.launch(arrayOf("image/*")) })
            if (game.coverFile != null) ActionButton("REMOVE COVER", {
                ChronosRuntime.art.delete(game.coverFile)
                ChronosRuntime.updateGame(game.id) { it.copy(coverFile = null) }
            })
        }
    }
    GameColorsPanel(game)
    Panel(Modifier.fillMaxWidth()) {
        Caption("Collections")
        if (collections.isEmpty()) Body("None yet", color = LocalPalette.current.dim, size = 11, modifier = Modifier.padding(top = 4.dp))
        LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(collections, key = { it.id }) { c -> Pill(c.name, c.contains(game.id), { ChronosRuntime.toggleInCollection(c.id, game.id) }) }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Details")
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, label = { Text("Name", fontSize = 11.sp) })
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(genre, { genre = it }, Modifier.weight(1f), singleLine = true, label = { Text("Genre", fontSize = 11.sp) })
            OutlinedTextField(developer, { developer = it }, Modifier.weight(1f), singleLine = true, label = { Text("Developer", fontSize = 11.sp) })
        }
        OutlinedTextField(tags, { tags = it }, Modifier.fillMaxWidth().padding(top = 6.dp), singleLine = true, label = { Text("Tags, separated by commas", fontSize = 11.sp) })
        OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth().padding(top = 6.dp), label = { Text("Personal notes", fontSize = 11.sp) })
        ActionButton("SAVE DETAILS", {
            ChronosRuntime.updateGame(game.id) {
                it.copy(
                    name = name.trim().ifBlank { it.name }, genre = genre.trim().ifBlank { null }, developer = developer.trim().ifBlank { null },
                    tags = tags.split(',').map { t -> t.trim() }.filter { t -> t.isNotEmpty() }, notes = notes,
                )
            }
        }, Modifier.padding(top = 8.dp), primary = true)
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Progress")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ActionButton(game.status.label.uppercase(), {
                val all = CompletionStatus.values()
                ChronosRuntime.updateGame(game.id) { it.copy(status = all[(it.status.ordinal + 1) % all.size]) }
            })
            ActionButton("-", { ChronosRuntime.updateGame(game.id) { it.copy(rating = ((it.rating ?: 5) - 1).coerceAtLeast(1)) } })
            Body(game.rating?.let { "$it / 10" } ?: "Not rated", size = 13)
            ActionButton("+", { ChronosRuntime.updateGame(game.id) { it.copy(rating = ((it.rating ?: 5) + 1).coerceAtMost(10)) } })
            ActionButton("PROFILE: ${game.profile.label}", { ChronosRuntime.updateGame(game.id) { it.copy(profile = nextProfile(it.profile)) } })
        }
    }
}

@Composable
private fun OptionsTab(game: GameEntry, onClose: () -> Unit, onPlay: (GameEntry) -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val pkg = game.packageName
    val installed = remember(pkg) { pkg != null && ChronosRuntime.scanner.isInstalled(pkg) }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Game options")
        Body(if (pkg == null) "No package set: this entry cannot be launched." else if (installed) "Installed: $pkg" else "Not found on this device: $pkg", color = if (installed) p.dim else p.warn, size = 11, modifier = Modifier.padding(vertical = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("LAUNCH", { onPlay(game) }, primary = true, enabled = installed)
            ActionButton("APP INFO", {
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, enabled = installed)
            ActionButton("UNINSTALL", {
                ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, enabled = installed, danger = true)
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Library")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("REFRESH NAME", {
                pkg?.let { ChronosRuntime.scanner.labelOf(it) }?.let { label -> ChronosRuntime.updateGame(game.id) { it.copy(name = label) } }
            }, enabled = installed)
            if (!confirm) ActionButton("REMOVE FROM LIBRARY", { confirm = true }, danger = true)
            else {
                ActionButton("CONFIRM REMOVE", { ChronosRuntime.removeGame(game.id); onClose() }, danger = true)
                ActionButton("CANCEL", { confirm = false })
            }
        }
        Body("Removing keeps the game installed and keeps its session history.", color = p.dim, size = 10, modifier = Modifier.padding(top = 4.dp))
    }
}

/** Per-game color mode with a preview: nothing changes until APPLY. "Follow global" removes this game's override. */
@Composable
private fun GameColorsPanel(game: GameEntry) {
    val settings by ChronosRuntime.settings.collectAsState()
    var pending by remember(game.id, game.paletteMode) { mutableStateOf(game.paletteMode) }
    val art by produceState(emptyList<Long>(), game.coverFile, game.packageName) {
        value = withContext(Dispatchers.IO) { ChronosRuntime.art.paletteColors(game.coverFile, game.packageName) }
    }
    val effective = pending ?: settings.paletteMode
    Panel(Modifier.fillMaxWidth()) {
        Caption("Colors for this game")
        LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Pill("Follow global", pending == null, { pending = null }) }
            items(com.chronos.telemetry.PaletteMode.values().toList()) { m -> Pill(m.label, pending == m, { pending = m }) }
        }
        Body(effective.hint, color = LocalPalette.current.dim, size = 11, modifier = Modifier.padding(top = 4.dp))
        PalettePreview(com.chronos.telemetry.PaletteGen.forMode(effective, settings.accentArgb, art), Modifier.padding(top = 8.dp))
        ActionButton("APPLY", { ChronosRuntime.updateGame(game.id) { it.copy(paletteMode = pending) } }, Modifier.padding(top = 8.dp), primary = true, enabled = pending != game.paletteMode)
    }
}
