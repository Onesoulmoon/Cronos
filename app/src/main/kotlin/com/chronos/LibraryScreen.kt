package com.chronos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.DemandIndex
import com.chronos.telemetry.DemandLevel
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.PlayStats

private val builtIns = listOf("all" to "All", "recent" to "Recent", "most" to "Most played", "fav" to "Favorites", "heavy" to "Heavy", "light" to "Lightweight", "az" to "A to Z")

@Composable
fun LibraryScreen(onOpen: (GameEntry) -> Unit, onAdd: () -> Unit, onEditCollection: (String) -> Unit) {
    val p = LocalPalette.current
    val tier = LocalTier.current
    val style = LocalStyle.current
    val games by ChronosRuntime.games.collectAsState()
    val sessions by ChronosRuntime.sessions.collectAsState()
    val collections by ChronosRuntime.collections.collectAsState()
    var filter by rememberSaveable { mutableStateOf("all") }
    val gridState = rememberLazyGridState()
    LaunchedEffect(filter) { gridState.scrollToItem(0) }

    val per = remember(sessions) { PlayStats.perGame(sessions) }
    val demand = remember(games, sessions) { DemandIndex.rank(games, sessions).associate { it.first.id to it.second.level } }
    val collection = collections.firstOrNull { "c:${it.id}" == filter }
    val list = remember(games, per, demand, filter, collection) {
        when {
            collection != null -> games.filter { collection.contains(it.id) }
            filter == "recent" -> games.sortedByDescending { per[it.id]?.lastPlayedMs ?: 0L }
            filter == "most" -> games.sortedByDescending { per[it.id]?.totalMs ?: 0L }
            filter == "fav" -> games.filter { it.favorite }
            filter == "heavy" -> games.filter { demand[it.id] == DemandLevel.HIGH || demand[it.id] == DemandLevel.EXTREME }
            filter == "light" -> games.filter { demand[it.id] == DemandLevel.LOW }
            filter == "az" -> games.sortedBy { it.name.lowercase() }
            else -> games
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(builtIns) { (key, label) -> Pill(label, filter == key, { filter = key }) }
                items(collections, key = { it.id }) { c -> Pill(c.name, filter == "c:${c.id}", { filter = "c:${c.id}" }) }
                item { Pill("+ Collection", false, { onEditCollection("new") }) }
            }
            if (collection != null) ActionButton("EDIT", { onEditCollection(collection.id) })
            ActionButton("+ ADD GAME", onAdd, primary = true)
        }
        Caption(
            if (collection != null) "${collection.name}: ${list.size} games" else "${list.size} of ${games.size} games",
            Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
        if ((filter == "heavy" || filter == "light") && list.isEmpty())
            Body("Heavy and lightweight are measured on this phone. They appear after sessions with sensor data are recorded.", color = p.dim, size = 12)
        if (collection != null && list.isEmpty()) Body("Empty collection. Use EDIT to add games.", color = p.dim, size = 12)
        if (games.isEmpty()) Body("No games yet. Use + ADD GAME.", color = p.dim)

        LazyVerticalGrid(
            GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), state = gridState,
            contentPadding = PaddingValues(top = 10.dp, bottom = 16.dp, start = 6.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(style.spacing), verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(list, key = { it.id }) { g ->
                Column {
                    FocusCard(false, { onOpen(g) }, {}, Modifier.fillMaxWidth().aspectRatio(0.75f)) {
                        GameCover(g, Modifier.fillMaxSize(), px = tier.artworkMaxPx.coerceAtMost(480))
                    }
                    Body(g.name, Modifier.padding(top = 8.dp), size = 12, weight = FontWeight.Medium)
                    Caption(PlayStats.format(per[g.id]?.totalMs ?: 0))
                }
            }
        }
    }
}

/** Create, rename or delete a collection and choose its games. */
@Composable
fun CollectionEditor(collectionId: String, onClose: () -> Unit) {
    val p = LocalPalette.current
    val games by ChronosRuntime.games.collectAsState()
    val collections by ChronosRuntime.collections.collectAsState()
    val existing = collections.firstOrNull { it.id == collectionId }
    var name by remember(collectionId) { mutableStateOf(existing?.name ?: "") }
    var chosen by remember(collectionId) { mutableStateOf(existing?.gameIds?.toSet() ?: emptySet()) }
    val sorted = remember(games) { games.sortedBy { it.name.lowercase() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading(if (existing == null) "New collection" else "Edit collection", size = 24)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (existing != null) ActionButton("DELETE", { ChronosRuntime.deleteCollection(existing.id); onClose() }, danger = true)
                ActionButton("CANCEL", onClose)
                ActionButton("SAVE", { ChronosRuntime.saveCollection(existing?.id, name, sorted.filter { it.id in chosen }.map { it.id }); onClose() }, primary = true, enabled = name.isNotBlank())
            }
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name, for example: Games that won't destroy my battery", fontSize = 11.sp) })
        Caption("${chosen.size} selected")
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(sorted, key = { it.id }) { g ->
                val on = g.id in chosen
                Row(Modifier.fillMaxWidth().clickable { chosen = if (on) chosen - g.id else chosen + g.id }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(on, { chosen = if (it) chosen + g.id else chosen - g.id })
                    GameCover(g, Modifier.size(34.dp), px = 96)
                    Body(g.name, size = 13)
                }
            }
        }
    }
}
