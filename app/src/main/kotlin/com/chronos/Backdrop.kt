package com.chronos

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.ThermalState
import com.chronos.telemetry.VideoMode
import com.chronos.telemetry.WallpaperMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Slow zoom that makes a still image feel alive. Only composed when the user and the performance tier allow it. */
@Composable
private fun Breathing(strength: Float, content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "breathing")
    val scale by t.animateFloat(1f, 1f + 0.07f * strength, infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Reverse), label = "scale")
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale }) { content() }
}

/** Phone tilt as -1..1 on each axis, for the optional parallax. Listens only while [enabled] and the backdrop is on screen. */
@Composable
private fun rememberTilt(enabled: Boolean): State<Offset> {
    val ctx = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(enabled) {
        if (!enabled) { tilt.value = Offset.Zero; return@DisposableEffect onDispose { } }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val listener = object : SensorEventListener {
            var fx = 0f; var fy = 0f
            override fun onSensorChanged(e: SensorEvent) {
                // landscape: the phone's long axis is horizontal, so tilting left/right moves the y axis and up/down moves x
                val rot = if (Build.VERSION.SDK_INT >= 30) ctx.display?.rotation ?: 1 else 1
                val sign = if (rot == 3) -1f else 1f
                fx += 0.08f * ((e.values[1] / 9.8f * sign).coerceIn(-1f, 1f) - fx)       // low-pass: slow and smooth, never jittery
                fy += 0.08f * ((e.values[0] / 9.8f * sign).coerceIn(-1f, 1f) - fy)
                tilt.value = Offset(fx, fy)
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }
    return tilt
}

/**
 * The scene behind everything. Cinematic by default: the selected game's artwork, blurred, with a dark overlay and a soft glow in the
 * theme color. Other styles: PS5-like ambient glow, solid, gradient, your own image, or a video. Blur, wallpaper opacity and dimming are
 * separate controls. Video plays only when the tier, the chosen battery mode and the phone's state all allow it.
 */
@Composable
fun Backdrop(game: GameEntry?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val p = LocalPalette.current
    val motion = LocalMotion.current
    val tier = LocalTier.current
    val style = LocalStyle.current
    val s by ChronosRuntime.settings.collectAsState()
    val visible by ChronosRuntime.uiVisible.collectAsState()
    val snap by ChronosRuntime.snapshot.collectAsState()
    val assess by ChronosRuntime.assessment.collectAsState()

    val battery = snap?.batteryPercent?.takeIf { it.available }?.value
    val charging = snap?.charging == true
    val powerSave = (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
    val hot = (assess?.state?.severity ?: 0) >= ThermalState.WARNING.severity
    val videoFile = s.videoWallpaperFile?.takeIf { s.wallpaper == WallpaperMode.VIDEO }
    val videoAllowed = when (s.videoMode) {
        VideoMode.STILL -> false
        VideoMode.CHARGING -> charging
        VideoMode.SMART -> (charging || (!powerSave && (battery == null || battery >= 30))) && !hot
    }
    val videoPlays = videoFile != null && tier.ambientEffects && visible && videoAllowed && !motion.reduced

    val file: String? = when (s.wallpaper) {
        WallpaperMode.GAME_ART -> game?.heroFile ?: game?.coverFile
        WallpaperMode.CUSTOM -> s.customWallpaperFile
        WallpaperMode.VIDEO -> s.videoPosterFile
        else -> null
    }
    val key = file ?: "none:${s.wallpaper.name}"
    val animate = style.ambient > 0 && tier.ambientEffects && !motion.reduced
    val tilt by rememberTilt(s.parallax && !motion.reduced && visible)
    val realBlur = tier.blur && Build.VERSION.SDK_INT >= 31      // Gaussian blur on the GPU (Android 12+); other cases use a pre-softened copy

    Box(modifier.fillMaxSize().background(p.bg)) {
        // wallpaper layer
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = s.backgroundOpacity }) {
            Crossfade(targetState = key, animationSpec = tween(motion.ms(450)), label = "backdrop") { k ->
                val soft = !realBlur && style.blur.value > 0f
                val bmp by produceState<ImageBitmap?>(null, k, soft) {
                    value = if (k.startsWith("none:")) null else withContext(Dispatchers.IO) { ChronosRuntime.art.load(k, if (soft) 80 else tier.artworkMaxPx)?.asImageBitmap() }
                }
                val b = bmp
                if (b != null) {
                    val img: @Composable () -> Unit = {
                        Image(
                            b, null,
                            Modifier.fillMaxSize()
                                .graphicsLayer { if (s.parallax) { translationX = tilt.x * 26f; translationY = tilt.y * 16f; scaleX = 1.08f; scaleY = 1.08f } }
                                .then(if (realBlur && style.blur.value > 0f) Modifier.blur(style.blur) else Modifier),
                            contentScale = ContentScale.Crop, filterQuality = if (soft) FilterQuality.Medium else FilterQuality.Low,
                        )
                    }
                    if (animate) Breathing(style.ambient.toFloat()) { img() } else img()
                } else when (s.wallpaper) {
                    WallpaperMode.GRADIENT -> Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(p.gradient[0].copy(alpha = 0.55f), p.gradient[2].copy(alpha = 0.35f), p.bg))))
                    else -> Unit      // SOLID and AMBIENT: the glow below does the work
                }
            }
            if (videoFile != null && tier.ambientEffects && videoAllowed) {
                val path = ChronosRuntime.art.mediaFile(videoFile).path
                AndroidView(factory = { LoopingVideoView(it) }, update = { it.path = path; it.playing = videoPlays }, modifier = Modifier.fillMaxSize())
            }
        }
        // soft ambient glow in the theme colors (PS5-style when it is the wallpaper itself)
        if (s.wallpaper != WallpaperMode.SOLID && style.ambient > 0) {
            val strength = if (s.wallpaper == WallpaperMode.AMBIENT) 0.42f else 0.20f
            val drift = if (animate) { val t = rememberInfiniteTransition(label = "glow"); t.animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "g").value } else 0.5f
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(listOf(p.accent.copy(alpha = strength), Color.Transparent), center = Offset(300f + 500f * drift, 200f), radius = 1100f),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.radialGradient(listOf(p.secondary.copy(alpha = strength * 0.7f), Color.Transparent), center = Offset(1800f - 500f * drift, 1000f), radius = 1000f),
                ),
            )
        }
        // dim overlay and edge shading, so text always reads
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = s.dim * 0.5f), Color.Black.copy(alpha = (s.dim + 0.4f).coerceAtMost(0.95f))))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
    }
}
