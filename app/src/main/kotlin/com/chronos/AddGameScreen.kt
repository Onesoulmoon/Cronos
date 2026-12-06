package com.chronos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class AddMode { MENU, SCAN, MANUAL }

/** One obvious way to add games: scan the phone, or add one by hand. */
@Composable
fun AddGameScreen(onClose: () -> Unit) {
    val p = LocalPalette.current
    var mode by remember { mutableStateOf(AddMode.MENU) }
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Heading("Add game", size = 26)
            ActionButton(if (mode == AddMode.MENU) "CLOSE" else "BACK", { if (mode == AddMode.MENU) onClose() else mode = AddMode.MENU })
        }
        when (mode) {
            AddMode.MENU -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                FocusCard(false, { mode = AddMode.SCAN }, {}, Modifier.weight(1f).height(130.dp)) {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                        Heading("Scan my device", size = 20)
                        Body("Find games installed on this phone and add the ones you choose.", color = p.dim, size = 12, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                FocusCard(false, { mode = AddMode.MANUAL }, {}, Modifier.weight(1f).height(130.dp)) {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.Center) {
                        Heading("Add manually", size = 20)
                        Body("Create an entry yourself: a name and, if it is installed, its app.", color = p.dim, size = 12, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            AddMode.SCAN -> ScanPanel(onClose)
            AddMode.MANUAL -> ManualPanel(onClose)
        }
    }
}

private fun asGame(c: AppCandidate) = GameEntry(c.packageName, c.label, c.packageName, Profile.BALANCED)

@Composable
private fun ScanPanel(onClose: () -> Unit) {
    val p = LocalPalette.current
    val games by ChronosRuntime.games.collectAsState()
    val known = remember(games) { games.mapNotNull { it.packageName }.toSet() }
    val found by produceState<List<AppCandidate>?>(null) { value = withContext(Dispatchers.IO) { ChronosRuntime.scanner.scan() } }
    val cands = found?.filter { it.packageName !in known }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var showOthers by remember { mutableStateOf(false) }
    LaunchedEffect(cands?.size) { cands?.let { c -> chosen = c.filter { it.isGame }.map { it.packageName }.toSet() } }

    if (cands == null) { Body("Scanning...", color = p.dim); return }
    val detected = cands.filter { it.isGame }
    val others = cands.filter { !it.isGame }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("ADD SELECTED (${chosen.size})", {
            ChronosRuntime.addInstalled(cands.filter { it.packageName in chosen }); onClose()
        }, primary = true, enabled = chosen.isNotEmpty())
        if (detected.isNotEmpty()) ActionButton("IGNORE UNCHECKED GAMES", {
            detected.filter { it.packageName !in chosen }.forEach { ChronosRuntime.ignore(it.packageName) }
        })
        ActionButton(if (showOthers) "HIDE OTHER APPS" else "SHOW OTHER APPS (${others.size})", { showOthers = !showOthers })
    }
    Body("Android marks many games as games, but not all. Apps that are not marked are under other apps: tick any that are games.", color = p.dim, size = 10)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item { Caption("Detected as games (${detected.size})") }
        items(detected, key = { it.packageName }) { c -> CandidateRow(c, c.packageName in chosen) { on -> chosen = if (on) chosen + c.packageName else chosen - c.packageName } }
        if (showOthers) {
            item { Caption("Other apps (${others.size})", Modifier.padding(top = 10.dp)) }
            items(others, key = { it.packageName }) { c -> CandidateRow(c, c.packageName in chosen) { on -> chosen = if (on) chosen + c.packageName else chosen - c.packageName } }
        }
    }
}

@Composable
private fun CandidateRow(c: AppCandidate, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Checkbox(checked, onChange)
        GameCover(asGame(c), Modifier.size(38.dp), px = 96)
        Column(Modifier.weight(1f)) {
            Body(c.label, size = 13)
            Caption(c.packageName)
        }
    }
}

@Composable
private fun ManualPanel(onClose: () -> Unit) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var pick by remember { mutableStateOf(false) }
    val apps by produceState<List<AppCandidate>>(emptyList(), pick) { if (pick) value = withContext(Dispatchers.IO) { ChronosRuntime.scanner.scan() } }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text("Name", fontSize = 11.sp) })
        OutlinedTextField(genre, { genre = it }, Modifier.weight(1f), singleLine = true, label = { Text("Genre (optional)", fontSize = 11.sp) })
    }
    OutlinedTextField(pkg, { pkg = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Package name (optional, needed to launch)", fontSize = 11.sp) })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(if (pick) "HIDE APP LIST" else "PICK AN INSTALLED APP", { pick = !pick })
        ActionButton("ADD GAME", { ChronosRuntime.addManual(name, pkg, genre); onClose() }, primary = true, enabled = name.isNotBlank())
    }
    if (pick) LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(apps, key = { it.packageName }) { c ->
            Row(Modifier.fillMaxWidth().clickable { name = c.label; pkg = c.packageName; pick = false }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GameCover(asGame(c), Modifier.size(34.dp), px = 96)
                Body(c.label, size = 13)
            }
        }
    } else Body("Tip: use SCAN MY DEVICE for installed games. Manual entries are for anything else.", color = p.dim, size = 10)
}
