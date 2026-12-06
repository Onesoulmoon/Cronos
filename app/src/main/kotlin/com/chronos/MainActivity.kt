package com.chronos

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.Toast
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.chronos.telemetry.PaletteMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.chronos.telemetry.ControllerKind
import com.chronos.telemetry.ControllerSkins
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.NavPlacement
import com.chronos.telemetry.StickDir
import com.chronos.telemetry.StickNav
import com.chronos.telemetry.Tier
import com.chronos.telemetry.Tiers
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

enum class Screen(val label: String) { HOME("Home"), LIBRARY("Library"), LIVE("Live"), STATS("Stats"), SETTINGS("Settings") }

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // left-stick navigation: a held stick repeats like a held D-pad
    private val stick = StickNav()
    private val handler = Handler(Looper.getMainLooper())
    private var stickX = 0f
    private var stickY = 0f
    private var stickRunning = false
    private val stickTick = object : Runnable {
        override fun run() {
            val dir = stick.update(stickX, stickY, SystemClock.uptimeMillis())
            if (dir != null) sendDpad(dir)
            if (stickRunning) handler.postDelayed(this, 40)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ChronosRuntime.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.also { it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        }
        hideSystemBars()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { Root(onPlay = ::play, onStop = ::stopSession) }
        }
    }

    override fun onStart() { super.onStart(); ChronosRuntime.setUiVisible(true) }
    override fun onStop() {
        stickRunning = false; handler.removeCallbacks(stickTick); stick.reset()
        ChronosRuntime.setUiVisible(false)
        super.onStop()
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemBars() }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        val isStick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK && event.action == MotionEvent.ACTION_MOVE
        if (isStick && ChronosRuntime.settings.value.stickNavigation) {
            stickX = event.getAxisValue(MotionEvent.AXIS_X)
            stickY = event.getAxisValue(MotionEvent.AXIS_Y)
            val pushed = maxOf(abs(stickX), abs(stickY)) >= 0.55f
            if (pushed && !stickRunning) { stickRunning = true; handler.post(stickTick) }
            else if (!pushed && stickRunning) { stickRunning = false; stick.reset(); handler.removeCallbacks(stickTick) }
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    private fun sendDpad(d: StickDir) {
        val code = when (d) {
            StickDir.UP -> KeyEvent.KEYCODE_DPAD_UP; StickDir.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
            StickDir.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT; StickDir.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        }
        val now = SystemClock.uptimeMillis()
        window.decorView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
        window.decorView.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun play(g: GameEntry) {
        val intent = g.packageName?.let { ChronosRuntime.scanner.launchIntent(it) }
        if (intent == null) { Toast.makeText(this, "Cannot launch: not installed, or no package set", Toast.LENGTH_SHORT).show(); return }
        ChronosRuntime.markLaunched(g.id)
        // another game still recording is finished by startSession; the same game just keeps its recording
        ChronosRuntime.startSession(g)
        MonitorService.start(this)
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun stopSession() {
        ChronosRuntime.stopSession()
        MonitorService.stop(this)
    }
}

private data class Dest(
    val screen: Screen, val detailId: String? = null, val addOpen: Boolean = false, val artGameId: String? = null,
    val collectionEditId: String? = null, val profileOpen: Boolean = false,
) {
    val overlay: Boolean get() = detailId != null || addOpen || artGameId != null || collectionEditId != null || profileOpen
}

/** Eases every main color toward its new value, so changing game (or color mode) shifts the whole interface smoothly. */
@Composable
private fun animatedPalette(t: Palette, ms: Int): Palette {
    val spec = tween<Color>(ms)
    val accent by animateColorAsState(t.accent, spec, label = "accent")
    val secondary by animateColorAsState(t.secondary, spec, label = "secondary")
    val bg by animateColorAsState(t.bg, spec, label = "bg")
    val panel by animateColorAsState(t.panel, spec, label = "panel")
    val panelHi by animateColorAsState(t.panelHi, spec, label = "panelHi")
    val g0 by animateColorAsState(t.gradient[0], spec, label = "g0")
    val g1 by animateColorAsState(t.gradient[1], spec, label = "g1")
    val g2 by animateColorAsState(t.gradient[2], spec, label = "g2")
    val g3 by animateColorAsState(t.gradient[3], spec, label = "g3")
    return t.copy(accent = accent, secondary = secondary, bg = bg, panel = panel, panelHi = panelHi, gradient = listOf(g0, g1, g2, g3), active = accent)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Root(onPlay: (GameEntry) -> Unit, onStop: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val settings by ChronosRuntime.settings.collectAsState()
    val tier by ChronosRuntime.tier.collectAsState()
    val games by ChronosRuntime.games.collectAsState()
    val pads by ChronosRuntime.controllers.collectAsState()
    val notice by ChronosRuntime.notice.collectAsState()
    val tierSettings = Tiers.settings(tier)
    val style = styleFor(settings)

    // reduced motion: the app's own switch, or Android's "remove animations"
    val systemOff = remember { runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false) }
    val motion = Motion(if (settings.reduceMotion || systemOff) 0f else settings.animation.factor * tierSettings.animationScale)
    val haptics = remember(view, settings.haptics) { Haptics(view, settings.haptics) }
    LaunchedEffect(notice) { notice?.let { Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show(); ChronosRuntime.clearNotice() } }

    // The controller family is detected automatically unless the user chose one. Hints appear only with a controller.
    val kind = ControllerKind.parse(settings.controllerOverride) ?: pads.firstOrNull()?.kind ?: ControllerKind.GENERIC
    val skin = ControllerSkins.of(kind, settings.swapConfirm)
    val showHints = pads.isNotEmpty() || settings.hintsAlways

    var screenName by rememberSaveable { mutableStateOf(Screen.HOME.name) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var addOpen by rememberSaveable { mutableStateOf(false) }
    var artGameId by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionEditId by rememberSaveable { mutableStateOf<String?>(null) }
    var profileOpen by rememberSaveable { mutableStateOf(false) }
    val screen = Screen.valueOf(screenName)
    val backdropGame = games.firstOrNull { it.id == (detailId ?: selectedId) }

    // colors: global mode, or this game's own choice; artwork modes read the cover's colors
    val mode = backdropGame?.paletteMode ?: settings.paletteMode
    val artColors by produceState(emptyList<Long>(), backdropGame?.coverFile, backdropGame?.packageName, mode) {
        value = if (mode == PaletteMode.ARTWORK || mode == PaletteMode.AMBIENT) withContext(Dispatchers.IO) { ChronosRuntime.art.paletteColors(backdropGame?.coverFile, backdropGame?.packageName) } else emptyList()
    }
    val palette = animatedPalette(remember(settings, mode, artColors) { paletteFor(settings, mode, artColors) }, motion.ms(450))

    val dest = Dest(screen, detailId, addOpen, artGameId, collectionEditId, profileOpen)
    val goBack: () -> Boolean = {
        when {
            artGameId != null -> { artGameId = null; true }
            collectionEditId != null -> { collectionEditId = null; true }
            addOpen -> { addOpen = false; true }
            profileOpen -> { profileOpen = false; true }
            detailId != null -> { detailId = null; true }
            screen != Screen.HOME -> { screenName = Screen.HOME.name; true }
            else -> false
        }
    }
    fun navigate(s: Screen) { screenName = s.name; detailId = null; addOpen = false; artGameId = null; collectionEditId = null; profileOpen = false }

    val base = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(base.density * settings.uiScale, base.fontScale),
        LocalPalette provides palette, LocalMotion provides motion, LocalTier provides tierSettings, LocalStyle provides style,
        LocalHaptics provides haptics,
        LocalSkin provides (if (showHints) skin else null), LocalConfirmEast provides skin.confirmIsEast,
    ) {
        BackHandler(enabled = dest.overlay || screen != Screen.HOME) { goBack() }
        val backKey = if (skin.confirmIsEast) Key.ButtonA else Key.ButtonB
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                val all = Screen.values()
                when (e.key) {
                    Key.ButtonL1 -> { navigate(all[(screen.ordinal + all.size - 1) % all.size]); true }
                    Key.ButtonR1 -> { navigate(all[(screen.ordinal + 1) % all.size]); true }
                    backKey -> goBack()
                    else -> false
                }
            },
        ) {
            Backdrop(backdropGame)
            val destContent: @Composable (Dest) -> Unit = { d ->
                when {
                    d.artGameId != null -> ArtworkScreen(d.artGameId) { artGameId = null }
                    d.collectionEditId != null -> CollectionEditor(d.collectionEditId) { collectionEditId = null }
                    d.addOpen -> AddGameScreen { addOpen = false }
                    d.profileOpen -> ProfileScreen({ profileOpen = false }, { id -> profileOpen = false; detailId = id })
                    d.detailId != null -> DetailScreen(d.detailId, { detailId = null }, onPlay, { artGameId = it })
                    else -> when (d.screen) {
                        Screen.HOME -> HomeScreen(selectedId, { selectedId = it }, onPlay, { detailId = it.id }, { addOpen = true }, onStop)
                        Screen.LIBRARY -> LibraryScreen({ detailId = it.id }, { addOpen = true }, { collectionEditId = it })
                        Screen.LIVE -> LiveScreen()
                        Screen.STATS -> StatsScreen()
                        Screen.SETTINGS -> SettingsScreen()
                    }
                }
            }
            // Tabs slide and fade; opening a game or a page fades while the cover itself grows (see sharedCover).
            val host: @Composable () -> Unit = {
                SharedTransitionLayout {
                    val shared = this
                    AnimatedContent(
                        targetState = dest,
                        transitionSpec = {
                            val a = initialState; val b = targetState
                            val ms = motion.ms(280)
                            val t: ContentTransform = when {
                                motion.reduced -> EnterTransition.None togetherWith ExitTransition.None
                                a.screen != b.screen && !a.overlay && !b.overlay -> {
                                    val dir = if (b.screen.ordinal > a.screen.ordinal) 1 else -1
                                    (slideInHorizontally(tween(ms)) { dir * it / 10 } + fadeIn(tween(ms))) togetherWith
                                        (slideOutHorizontally(tween(ms)) { -dir * it / 10 } + fadeOut(tween(ms / 2)))
                                }
                                else -> fadeIn(tween(ms, delayMillis = ms / 4)) togetherWith fadeOut(tween(ms / 2))
                            }
                            t
                        },
                        label = "destination",
                    ) { d ->
                        CompositionLocalProvider(LocalSharedScope provides shared, LocalVisScope provides this) { destContent(d) }
                    }
                }
            }
            if (settings.navPlacement == NavPlacement.TOP) {
                Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                    TopBar(screen, ::navigate) { profileOpen = true; detailId = null; addOpen = false }
                    Box(Modifier.weight(1f).fillMaxWidth()) { host() }
                    ControllerHints()
                }
            } else {
                Row(Modifier.fillMaxSize().safeDrawingPadding()) {
                    NavRail(screen, ::navigate) { profileOpen = true; detailId = null; addOpen = false }
                    Column(Modifier.weight(1f)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.End) { StatusRow() }
                        Box(Modifier.weight(1f).fillMaxWidth()) { host() }
                        ControllerHints()
                    }
                }
            }
        }
    }
}

/** Button hints appear only while a controller is connected (or when forced in Settings), drawn for that controller. */
@Composable
private fun ControllerHints() {
    val skin = LocalSkin.current ?: return
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 3.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        PadGlyph(skin.confirm); Body("Select", size = 11, color = LocalPalette.current.dim, modifier = Modifier.padding(start = 5.dp, end = 14.dp))
        PadGlyph(skin.back); Body("Back", size = 11, color = LocalPalette.current.dim, modifier = Modifier.padding(start = 5.dp, end = 14.dp))
        PadGlyph(skin.tabLeft); PadGlyph(skin.tabRight, Modifier.padding(start = 4.dp)); Body("Tabs", size = 11, color = LocalPalette.current.dim, modifier = Modifier.padding(start = 5.dp))
    }
}

@Composable
private fun StatusRow() {
    val p = LocalPalette.current
    val snap by ChronosRuntime.snapshot.collectAsState()
    val tier by ChronosRuntime.tier.collectAsState()
    val clock by produceState("") {
        while (true) { value = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()); delay(20_000) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (tier != Tier.HIGH) Caption("Tier ${tier.label}", color = p.warn)
        snap?.batteryPercent?.takeIf { it.available }?.let { Body("%.0f%%".format(it.value), size = 13, color = p.dim) }
        snap?.let { s -> (if (s.socTempC.available) s.socTempC else s.batteryTempC).takeIf { it.available }?.let { Body("%.0f°C".format(it.value), size = 13, color = p.dim) } }
        Body(clock, size = 18, weight = FontWeight.Light)
    }
}

@Composable
private fun TopBar(screen: Screen, onNav: (Screen) -> Unit, onProfile: () -> Unit) {
    val skin = LocalSkin.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            ProfileChip(onProfile, Modifier.padding(end = 8.dp))
            if (skin != null) PadGlyph(skin.tabLeft, Modifier.padding(end = 6.dp))
            Screen.values().forEach { Pill(it.label, it == screen, { onNav(it) }) }
            if (skin != null) PadGlyph(skin.tabRight, Modifier.padding(start = 6.dp))
        }
        StatusRow()
    }
}

@Composable
private fun NavRail(screen: Screen, onNav: (Screen) -> Unit, onProfile: () -> Unit) {
    Column(Modifier.width(120.dp).padding(start = 14.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ProfileChip(onProfile, Modifier.padding(bottom = 6.dp))
        Screen.values().forEach { Pill(it.label, it == screen, { onNav(it) }, Modifier.fillMaxWidth()) }
    }
}
