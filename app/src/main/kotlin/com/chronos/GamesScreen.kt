package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.Profile

@Composable
fun GamesScreen(onLaunch: (GameEntry) -> Unit) {
    val games by ChronosRuntime.games.collectAsState()
    var name by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var profile by remember { mutableStateOf(Profile.BALANCED) }

    Column(Modifier.fillMaxSize().background(Ink).padding(14.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle("ADD GAME")
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Name", fontFamily = Mono, fontSize = 12.sp) })
        OutlinedTextField(
            pkg, { pkg = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Package name (optional, needed to launch)", fontFamily = Mono, fontSize = 12.sp) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ profile = nextProfile(profile) }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Panel, contentColor = Accent)) {
                Text("PROFILE: ${profile.label}", fontFamily = Mono, fontSize = 11.sp)
            }
            Button({ ChronosRuntime.addGame(name, pkg, profile); name = ""; pkg = "" }, Modifier.weight(1f), enabled = name.isNotBlank()) {
                Text("ADD", fontFamily = Mono)
            }
        }
        Text(profile.description, color = Dim, fontFamily = Mono, fontSize = 11.sp)

        SectionTitle("LIBRARY (${games.size})")
        if (games.isEmpty()) Text("Empty.", color = Dim, fontFamily = Mono, fontSize = 12.sp)
        games.forEach { g ->
            Card {
                Text(g.name, color = Text1, fontFamily = Mono, fontSize = 14.sp)
                Text(g.packageName ?: "no package set", color = Dim, fontFamily = Mono, fontSize = 10.sp)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button({ ChronosRuntime.setGameProfile(g.id, nextProfile(g.profile)) }, Modifier.weight(2f), colors = ButtonDefaults.buttonColors(containerColor = PanelHi, contentColor = Accent)) {
                        Text(g.profile.label, fontFamily = Mono, fontSize = 10.sp)
                    }
                    Button({ onLaunch(g) }, Modifier.weight(1.2f), enabled = g.packageName != null, colors = ButtonDefaults.buttonColors(containerColor = PanelHi, contentColor = Good)) {
                        Text("LAUNCH", fontFamily = Mono, fontSize = 10.sp)
                    }
                    Button({ ChronosRuntime.removeGame(g.id) }, Modifier.weight(1.2f), colors = ButtonDefaults.buttonColors(containerColor = PanelHi, contentColor = Bad)) {
                        Text("DELETE", fontFamily = Mono, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}
