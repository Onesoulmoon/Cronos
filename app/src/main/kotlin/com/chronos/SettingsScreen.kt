package com.chronos

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.PaletteGen
import com.chronos.telemetry.PaletteMode
import com.chronos.telemetry.VideoMode
import com.chronos.telemetry.AnimationLevel
import com.chronos.telemetry.CardSize
import com.chronos.telemetry.ControllerKind
import com.chronos.telemetry.ControllerSkins
import com.chronos.telemetry.FontChoice
import com.chronos.telemetry.IconShape
import com.chronos.telemetry.NavPlacement
import com.chronos.telemetry.QuickInfo
import com.chronos.telemetry.TierMode
import com.chronos.telemetry.WallpaperMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class SettingsTab(val label: String) {
    PERFORMANCE("Performance"), LOOK("Look"), WALLPAPER("Wallpaper"), MUSIC("Music"), CONTROLLER("Controller"), DATA("Data")
}

private fun displayName(ctx: Context, uri: Uri): String =
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (i >= 0 && c.moveToFirst()) c.getString(i) else null
    } ?: "track.mp3"

@Composable
private fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, text: (Float) -> String, onDone: (Float) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Body(label, size = 12, color = LocalPalette.current.dim); Body(text(local), size = 12) }
        TickSlider(local, { local = it }, range, Modifier.fillMaxWidth(), onDone = { onDone(local) })
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, desc: String? = null, onChange: (Boolean) -> Unit) {
    var info by remember { mutableStateOf(false) }
    val haptics = LocalHaptics.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { haptics.tick(); onChange(!checked) }.padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Body(label, size = 13)
                if (desc != null) Body("?", size = 12, color = LocalPalette.current.dim, modifier = Modifier.clickable { info = !info }.padding(horizontal = 10.dp, vertical = 2.dp))
            }
            Switch(checked, { haptics.tick(); onChange(it) })
        }
        if (info && desc != null) Body(desc, size = 11, color = LocalPalette.current.dim, modifier = Modifier.padding(bottom = 4.dp))
    }
}

@Composable
fun SettingsScreen() {
    var tabName by rememberSaveable { mutableStateOf(SettingsTab.PERFORMANCE.name) }
    val tab = SettingsTab.valueOf(tabName)
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(SettingsTab.values().toList()) { t -> Pill(t.label, t == tab, { tabName = t.name }) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (tab) {
                SettingsTab.PERFORMANCE -> PerformanceTab()
                SettingsTab.LOOK -> LookTab()
                SettingsTab.WALLPAPER -> WallpaperTab()
                SettingsTab.MUSIC -> MusicTab()
                SettingsTab.CONTROLLER -> ControllerTab()
                SettingsTab.DATA -> DataTab()
            }
            Body(" ", modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun PerformanceTab() {
    val p = LocalPalette.current
    val s by ChronosRuntime.settings.collectAsState()
    val tier by ChronosRuntime.tier.collectAsState()
    Panel(Modifier.fillMaxWidth()) {
        Caption("Performance tier")
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TierMode.values().forEach { m -> Pill(m.label, m == s.tierMode, { ChronosRuntime.updateSettings { it.copy(tierMode = m) } }) }
        }
        MetricRow("Running now", com.chronos.telemetry.Reading.measured(0.0, "AUTO picks from this phone's memory and steps down while the phone is hot, so CRONOS never competes with a game. PREMIUM: blur, video wallpaper, ambient motion, full animation, 1 s updates. BALANCED: no blur or video, lighter animation, 2 s. LITE: no blur, video, ambient motion or animation, 5 s, smaller artwork."), text = tier.label)
    }
}

@Composable
private fun LookTab() {
    val s by ChronosRuntime.settings.collectAsState()
    fun upd(change: (com.chronos.telemetry.AppSettings) -> com.chronos.telemetry.AppSettings) = ChronosRuntime.updateSettings(change)
    ColorsPanel()
    Panel(Modifier.fillMaxWidth()) {
        Caption("Surfaces")
        SettingSlider("Panel opacity (higher = more solid)", s.panelAlpha, 0.03f..0.28f, { "%.0f%%".format(it * 100 / 0.28f) }) { v -> upd { it.copy(panelAlpha = v) } }
        SettingSlider("Background opacity", s.backgroundOpacity, 0.3f..1f, { "%.0f%%".format(it * 100) }) { v -> upd { it.copy(backgroundOpacity = v) } }
        SettingSlider("Dim overlay", s.dim, 0.2f..0.85f, { "%.0f%%".format(it * 100) }) { v -> upd { it.copy(dim = v) } }
        SettingSlider("Blur intensity", s.blurDp.toFloat(), 0f..40f, { "%.0f".format(it) }) { v -> upd { it.copy(blurDp = v.toInt()) } }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Layout")
        SettingSlider("Card corner radius", s.cardRadiusDp.toFloat(), 4f..32f, { "%.0f".format(it) }) { v -> upd { it.copy(cardRadiusDp = v.toInt()) } }
        SettingSlider("Carousel and grid spacing", s.carouselSpacingDp.toFloat(), 4f..32f, { "%.0f".format(it) }) { v -> upd { it.copy(carouselSpacingDp = v.toInt()) } }
        SettingSlider("Interface scale", s.uiScale, 0.8f..1.4f, { "%.0f%%".format(it * 100) }) { v -> upd { it.copy(uiScale = v) } }
        Caption("Card size", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { CardSize.values().forEach { c -> Pill(c.label, c == s.cardSize, { upd { it.copy(cardSize = c) } }) } }
        Caption("Navigation", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { NavPlacement.values().forEach { n -> Pill(n.label, n == s.navPlacement, { upd { it.copy(navPlacement = n) } }) } }
        Caption("Home info panel", Modifier.padding(top = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(QuickInfo.all) { k -> Pill(k.replaceFirstChar { it.uppercase() }, k in s.quickInfo, { upd { it.copy(quickInfo = if (k in it.quickInfo) it.quickInfo - k else it.quickInfo + k) } }) }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Text, icons and motion")
        Caption("Font", Modifier.padding(top = 6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(FontChoice.values().toList()) { f -> Pill(f.label, f == s.font, { upd { it.copy(font = f) } }) } }
        Caption("Icon style (games without a cover)", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { IconShape.values().forEach { i -> Pill(i.label, i == s.iconShape, { upd { it.copy(iconShape = i) } }) } }
        Caption("Animation speed", Modifier.padding(top = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(AnimationLevel.values().toList()) { a -> Pill(a.label, a == s.animation, { upd { it.copy(animation = a) } }) } }
        Caption("Ambient background motion", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("Off", "Subtle", "Strong").forEachIndexed { i, l -> Pill(l, s.ambient == i, { upd { it.copy(ambient = i) } }) } }
        ToggleRow("Reduce motion", s.reduceMotion, "Turns off transitions, animated charts, background drift and parallax. Android's own \"remove animations\" setting is respected too.") { on -> upd { it.copy(reduceMotion = on) } }
        ToggleRow("Haptic feedback", s.haptics, "A small vibration when you choose, switch or drag a value") { on -> upd { it.copy(haptics = on) } }
        ToggleRow("Show activity score on the profile", s.showActivityScore, "Optional. Describes how often you play, never how well") { on -> upd { it.copy(showActivityScore = on) } }
    }
}

@Composable
private fun WallpaperTab() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by ChronosRuntime.settings.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val f = ChronosRuntime.art.import(uri, "wallpaper")
            if (f != null) {
                ChronosRuntime.art.delete(s.customWallpaperFile)
                ChronosRuntime.updateSettings { it.copy(customWallpaperFile = f, wallpaper = WallpaperMode.CUSTOM) }
            }
        }
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { busy = true; message = "Importing video..."; scope.launch { message = ChronosRuntime.setVideoWallpaper(uri) ?: "Video wallpaper set."; busy = false } }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Wallpaper")
        LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(WallpaperMode.values().toList()) { w -> Pill(w.label, w == s.wallpaper, { ChronosRuntime.updateSettings { it.copy(wallpaper = w) } }) }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton("CHOOSE IMAGE", { pickImage.launch(arrayOf("image/*")) })
            ActionButton("CHOOSE VIDEO", { pickVideo.launch(arrayOf("video/*")) }, enabled = !busy)
            if (s.videoWallpaperFile != null) ActionButton("REMOVE VIDEO", {
                ChronosRuntime.art.deleteMedia(s.videoWallpaperFile); ChronosRuntime.art.delete(s.videoPosterFile)
                ChronosRuntime.updateSettings { it.copy(videoWallpaperFile = null, videoPosterFile = null, wallpaper = if (it.wallpaper == WallpaperMode.VIDEO) WallpaperMode.GAME_ART else it.wallpaper) }
            }, danger = true)
        }
        message?.let { Body(it, color = p.warn, size = 11, modifier = Modifier.padding(top = 6.dp)) }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Motion")
        ToggleRow("Parallax", s.parallax, "The background shifts very slightly as you tilt the phone") { on -> ChronosRuntime.updateSettings { it.copy(parallax = on) } }
        Caption("Video wallpaper", Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { VideoMode.values().forEach { m -> Pill(m.label, m == s.videoMode, { ChronosRuntime.updateSettings { it.copy(videoMode = m) } }) } }
        Body(s.videoMode.hint, size = 11, color = p.dim, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun MusicTab() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by ChronosRuntime.settings.collectAsState()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch { ChronosRuntime.addMusic(uris) { displayName(ctx, it) } }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Background music")
        ToggleRow("Play my music in the launcher", s.musicEnabled, "Plays your imported tracks while CRONOS is on screen") { on -> ChronosRuntime.updateSettings { it.copy(musicEnabled = on) } }
        ToggleRow("Shuffle", s.musicShuffle) { on -> ChronosRuntime.updateSettings { it.copy(musicShuffle = on) } }
        SettingSlider("Volume", s.musicVolume, 0f..1f, { "%.0f%%".format(it * 100) }) { v -> ChronosRuntime.updateSettings { it.copy(musicVolume = v) } }
        ActionButton("ADD TRACKS", { pick.launch(arrayOf("audio/*")) }, Modifier.padding(top = 8.dp))
        Body("Music stops when you start a game and when CRONOS leaves the screen. It never starts if another app is already playing audio. Tracks are copied into the app (80 MB each at most).", color = p.dim, size = 10, modifier = Modifier.padding(top = 6.dp))
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Tracks (${s.musicTracks.size})")
        if (s.musicTracks.isEmpty()) Body("No tracks yet.", color = p.dim, size = 12, modifier = Modifier.padding(top = 4.dp))
        s.musicTracks.forEach { t ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Body(t.substringBeforeLast('-'), Modifier.weight(1f), size = 12)
                ActionButton("REMOVE", { ChronosRuntime.removeMusic(t) }, danger = true)
            }
        }
    }
}

@Composable
private fun ControllerTab() {
    val p = LocalPalette.current
    val s by ChronosRuntime.settings.collectAsState()
    val pads by ChronosRuntime.controllers.collectAsState()
    val kind = ControllerKind.parse(s.controllerOverride) ?: pads.firstOrNull()?.kind ?: ControllerKind.GENERIC
    val skin = ControllerSkins.of(kind, s.swapConfirm)
    Panel(Modifier.fillMaxWidth()) {
        Caption("Connected controllers")
        if (pads.isEmpty()) Body("None detected. Pair one by Bluetooth or plug one in: hints and button colors appear automatically.", color = p.dim, size = 12, modifier = Modifier.padding(top = 4.dp))
        pads.forEach { d -> Body("${d.name}  (${d.kind.label})", size = 13, modifier = Modifier.padding(top = 4.dp)) }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Controller type")
        LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            item { Pill("Auto-detect", s.controllerOverride == null, { ChronosRuntime.updateSettings { it.copy(controllerOverride = null) } }) }
            items(ControllerKind.values().toList()) { k -> Pill(k.label, s.controllerOverride == k.name, { ChronosRuntime.updateSettings { it.copy(controllerOverride = k.name) } }) }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Caption("Preview")
            PadGlyph(skin.confirm); Body("Select", size = 12)
            PadGlyph(skin.back); Body("Back", size = 12)
            PadGlyph(skin.options); Body("Options", size = 12)
            PadGlyph(skin.tabLeft); PadGlyph(skin.tabRight); Body("Tabs", size = 12)
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Behavior")
        ToggleRow("Swap select and back", s.swapConfirm, "For people who prefer the east button to select") { on -> ChronosRuntime.updateSettings { it.copy(swapConfirm = on) } }
        ToggleRow("Navigate with the left stick", s.stickNavigation, "Moves focus like the D-pad") { on -> ChronosRuntime.updateSettings { it.copy(stickNavigation = on) } }
        ToggleRow("Always show button hints", s.hintsAlways, "By default hints appear only while a controller is connected") { on -> ChronosRuntime.updateSettings { it.copy(hintsAlways = on) } }
    }
}

@Composable
private fun DataTab() {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by ChronosRuntime.settings.collectAsState()
    val usage by ChronosRuntime.usageAccess.collectAsState()
    var progress by remember { mutableStateOf<String?>(null) }
    var report by remember { mutableStateOf<ChronosRuntime.AutoFetchReport?>(null) }

    Panel(Modifier.fillMaxWidth()) {
        Caption("Play time tracking")
        Body(if (usage) "Usage access is ON. CRONOS can see when your games are open, even when you start them elsewhere." else "Usage access is OFF. Only sessions started from CRONOS are timed.", size = 12, modifier = Modifier.padding(top = 6.dp))
        ActionButton(if (usage) "OPEN USAGE ACCESS SETTINGS" else "TURN ON USAGE ACCESS", { ctx.startActivity(UsageAccess.settingsIntent()); ChronosRuntime.refreshAccess() }, Modifier.padding(top = 8.dp), primary = !usage)
    }
    Panel(Modifier.fillMaxWidth()) {
        Caption("Online artwork")
        ToggleRow("Allow online artwork lookup", s.onlineArtwork, "Sends only a game's title to Steam's public store pages and downloads its cover and background") { on -> ChronosRuntime.updateSettings { it.copy(onlineArtwork = on) } }
        if (s.onlineArtwork) {
            ActionButton(if (progress != null) "WORKING..." else "FETCH ARTWORK FOR GAMES WITHOUT ONE", {
                progress = "Starting..."; report = null
                scope.launch { report = ChronosRuntime.autoFetchMissing { progress = "Looking up $it" }; progress = null }
            }, Modifier.padding(top = 8.dp), enabled = progress == null)
            progress?.let { Body(it, color = p.dim, size = 11, modifier = Modifier.padding(top = 4.dp)) }
            report?.let { r ->
                Body("Added artwork for ${r.applied.size} games.", size = 12, modifier = Modifier.padding(top = 6.dp))
                if (r.needsChoice.isNotEmpty()) Body("Needs your choice (open the game, Customize, Find online): ${r.needsChoice.joinToString()}", color = p.warn, size = 11)
                if (r.failed.isNotEmpty()) Body("Nothing found for: ${r.failed.joinToString()}", color = p.dim, size = 11)
            }
        }
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.cronos_logo), "CRONOS", Modifier.size(56.dp))
            Column {
                Body("CRONOS", size = 16, weight = androidx.compose.ui.text.font.FontWeight.Medium)
                Body("Everything stays on this phone. No account needed.", size = 12, color = p.dim)
            }
        }
        MetricRow("Where readings come from", com.chronos.telemetry.Reading.measured(0.0, "Readings are labelled MEASURED, ESTIMATED or UNAVAILABLE. If your phone does not expose something, CRONOS says so instead of inventing it. The internet is used only for the optional artwork lookup."), text = "Tap for details")
    }
}

@Composable
private fun ColorsPanel() {
    val s by ChronosRuntime.settings.collectAsState()
    val games by ChronosRuntime.games.collectAsState()
    fun upd(change: (com.chronos.telemetry.AppSettings) -> com.chronos.telemetry.AppSettings) = ChronosRuntime.updateSettings(change)
    // the preview uses the game currently selected on Home, so "Artwork" shows real colors before it is applied
    val sample = games.firstOrNull()
    val art by androidx.compose.runtime.produceState(emptyList<Long>(), sample?.coverFile, sample?.packageName) {
        value = kotlinx.coroutines.withContext(Dispatchers.IO) { ChronosRuntime.art.paletteColors(sample?.coverFile, sample?.packageName) }
    }
    val auto = PaletteGen.fromAccent(s.accentArgb)
    Panel(Modifier.fillMaxWidth()) {
        Caption("Colors")
        Caption("Source of colors", Modifier.padding(top = 6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(PaletteMode.values().toList()) { m -> Pill(m.label, m == s.paletteMode, { upd { it.copy(paletteMode = m) } }) }
        }
        Body(s.paletteMode.hint + if (s.paletteMode == PaletteMode.ARTWORK || s.paletteMode == PaletteMode.AMBIENT) ". A game can override this on its Customize tab." else "", size = 11, color = LocalPalette.current.dim, modifier = Modifier.padding(top = 4.dp))
        PalettePreview(PaletteGen.forMode(s.paletteMode, s.accentArgb, art), Modifier.padding(top = 8.dp))
        if (s.paletteMode == PaletteMode.MANUAL) {
            ColorPicker("Accent", s.accentArgb, s.accentArgb, { c -> if (c != null) upd { it.copy(accentArgb = c) } }, allowAuto = false)
            ColorPicker("Gradient start", s.gradientStartArgb, auto.gradient.first(), { c -> upd { it.copy(gradientStartArgb = c) } })
            ColorPicker("Gradient end", s.gradientEndArgb, auto.gradient.last(), { c -> upd { it.copy(gradientEndArgb = c) } })
            ColorPicker("Background", s.backgroundArgb, auto.background, { c -> upd { it.copy(backgroundArgb = c) } })
            ColorPicker("Panels", s.panelArgb, auto.panelTint, { c -> upd { it.copy(panelArgb = c) } })
        }
    }
}
