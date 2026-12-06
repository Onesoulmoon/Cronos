package com.chronos

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.ArtCandidate
import kotlinx.coroutines.launch

/** Find a game's cover, background and details online. Opt-in: nothing is sent until the user enables it. */
@Composable
fun ArtworkScreen(gameId: String, onClose: () -> Unit) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    val games by ChronosRuntime.games.collectAsState()
    val settings by ChronosRuntime.settings.collectAsState()
    val game = games.firstOrNull { it.id == gameId }
    if (game == null) { LaunchedEffect(Unit) { onClose() }; return }
    var term by remember { mutableStateOf(game.name) }
    var results by remember { mutableStateOf<List<ArtCandidate>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading("Find artwork", size = 24)
            ActionButton("BACK", onClose)
        }
        if (!settings.onlineArtwork) {
            Panel(Modifier.fillMaxWidth()) {
                Caption("Online lookup is off")
                Body("To find artwork, CRONOS asks Steam's public store pages for a matching title and downloads its cover and background. Only the game name you search for is sent. This is an unofficial use of public pages, so it may stop working. Nothing else leaves your phone.", size = 12, modifier = Modifier.padding(top = 6.dp))
                ActionButton("TURN ON ONLINE ARTWORK", { ChronosRuntime.updateSettings { it.copy(onlineArtwork = true) } }, Modifier.padding(top = 10.dp), primary = true)
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(term, { term = it }, Modifier.weight(1f), singleLine = true, label = { Text("Game title", fontSize = 11.sp) })
            ActionButton(if (busy) "..." else "SEARCH", {
                busy = true; status = null
                scope.launch { results = ChronosRuntime.searchArt(term); busy = false; if (results.isNullOrEmpty()) status = "No results. Check the spelling or the connection." }
            }, primary = true, enabled = !busy && term.isNotBlank())
        }
        status?.let { Body(it, color = p.warn, size = 12) }
        results?.let { list ->
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(list, key = { it.appId }) { c ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Thumb(c.thumbUrl)
                        Body(c.name, Modifier.weight(1f), size = 14)
                        ActionButton("USE THIS", {
                            busy = true
                            scope.launch {
                                val r = ChronosRuntime.applyArt(game.id, c)
                                status = r.message; busy = false
                                if (r.ok) onClose()
                            }
                        }, enabled = !busy)
                    }
                }
            }
        }
    }
}

@Composable
private fun Thumb(url: String?) {
    val bmp by produceState<ImageBitmap?>(null, url) { value = url?.let { ChronosRuntime.thumbnail(it)?.asImageBitmap() } }
    val b = bmp
    if (b != null) Image(b, null, Modifier.size(width = 92.dp, height = 36.dp), contentScale = ContentScale.Crop)
    else androidx.compose.foundation.layout.Box(Modifier.size(width = 92.dp, height = 36.dp))
}
