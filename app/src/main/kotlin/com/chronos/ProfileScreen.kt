package com.chronos

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.ActivityScoreBuilder
import com.chronos.telemetry.PlayStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The player's picture, or the CRONOS mark until they choose one. */
@Composable
fun Avatar(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val s by ChronosRuntime.settings.collectAsState()
    val p = LocalPalette.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, s.avatarFile) {
        value = s.avatarFile?.let { f -> withContext(Dispatchers.IO) { ChronosRuntime.art.load(f, 256)?.asImageBitmap() } }
    }
    Box(modifier.size(size).clip(CircleShape).background(Brush.linearGradient(p.gradient)).border(1.dp, p.line, CircleShape), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, "Your picture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Image(painterResource(R.drawable.cronos_logo), "CRONOS", Modifier.size(size * 0.8f))
    }
}

/** The bar at the top of the launcher: your picture and name. Tap it to open the profile page. */
@Composable
fun ProfileChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val s by ChronosRuntime.settings.collectAsState()
    val haptics = LocalHaptics.current
    Row(
        modifier.clip(RoundedCornerShape(50)).clickable { haptics.tick(); onClick() }.padding(end = 10.dp)
            .semantics { contentDescription = "Profile: ${s.playerName}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Avatar(28.dp)
        Body(s.playerName, size = 13, weight = FontWeight.Medium)
    }
}

@Composable
fun ProfileScreen(onClose: () -> Unit, onOpenGame: (String) -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val s by ChronosRuntime.settings.collectAsState()
    val games by ChronosRuntime.games.collectAsState()
    val sessions by ChronosRuntime.sessions.collectAsState()
    val now = System.currentTimeMillis()
    val overview = remember(games, sessions) { PlayStats.overview(games, sessions, System.currentTimeMillis()) }
    val heat = remember(sessions) { PlayStats.heatmap(sessions) }
    val byId = remember(games) { games.associateBy { it.id } }
    val recent = remember(sessions) { sessions.filter { it.durationMs > 0 }.sortedByDescending { it.endMs }.take(5) }
    val favorites = remember(games) { games.filter { it.favorite } }
    val score = remember(sessions) { ActivityScoreBuilder.build(sessions, System.currentTimeMillis()) }
    var scoreOpen by remember { mutableStateOf(false) }
    var name by remember(s.playerName) { mutableStateOf(s.playerName) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val f = ChronosRuntime.art.import(uri, "avatar", 512)
            if (f != null) { ChronosRuntime.art.delete(s.avatarFile); ChronosRuntime.updateSettings { it.copy(avatarFile = f) } }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(84.dp, Modifier.clickable { pick.launch(arrayOf("image/*")) })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    name, { name = it.take(24) }, singleLine = true, label = { Body("Player name", size = 11) },
                    modifier = Modifier.width(260.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("SAVE NAME", { ChronosRuntime.updateSettings { it.copy(playerName = name.trim().ifBlank { "Player" }) } }, enabled = name.trim() != s.playerName)
                    ActionButton("CHANGE PICTURE", { pick.launch(arrayOf("image/*")) })
                    if (s.avatarFile != null) ActionButton("REMOVE", { ChronosRuntime.art.delete(s.avatarFile); ChronosRuntime.updateSettings { it.copy(avatarFile = null) } }, danger = true)
                }
            }
            Image(painterResource(R.drawable.cronos_logo), "CRONOS", Modifier.size(72.dp))
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Total gaming time", PlayStats.format(overview.totalMs), Modifier.weight(1f), info = "All recorded and imported sessions")
            StatTile("Games in library", "${overview.totalGames}", Modifier.weight(1f))
            StatTile("Most played", overview.favoriteGameId?.let { byId[it]?.name } ?: "None yet", Modifier.weight(1f), info = "The game with the most recorded play time")
            StatTile("Sessions", "${overview.sessions}", Modifier.weight(1f))
        }

        Panel(Modifier.fillMaxWidth()) {
            Caption("Recent sessions")
            if (recent.isEmpty()) Body("No sessions yet", color = p.dim, size = 12, modifier = Modifier.padding(top = 6.dp))
            recent.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { r.gameId?.let(onOpenGame) }.padding(vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Body(r.gameName, size = 13, modifier = Modifier.weight(1f))
                    Body(SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(r.startMs)), size = 12, color = p.dim, modifier = Modifier.padding(end = 14.dp))
                    Body(PlayStats.format(r.durationMs), size = 12, weight = FontWeight.Medium)
                }
            }
        }

        if (favorites.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
            Caption("Favorite games")
            LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(favorites, key = { it.id }) { g ->
                    Column(Modifier.width(84.dp).clickable { onOpenGame(g.id) }) {
                        GameCover(g, Modifier.fillMaxWidth().aspectRatio(0.75f), px = 320)
                        Body(g.name, size = 11, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }

        Panel(Modifier.fillMaxWidth()) {
            Caption("When you play")
            HeatGrid(heat, Modifier.padding(top = 6.dp))
        }

        if (s.showActivityScore) Panel(Modifier.fillMaxWidth().clickable { scoreOpen = !scoreOpen }) {
            Caption("Activity (optional)")
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Body(score.value?.toString() ?: "--", size = 30, weight = FontWeight.Light)
                Body(score.label, size = 13, weight = FontWeight.Medium)
            }
            if (scoreOpen) score.basis.forEach { Body(it, size = 11, color = p.dim, modifier = Modifier.padding(top = 3.dp)) }
        }
        Body(" ", modifier = Modifier.padding(bottom = 12.dp))
    }
}
