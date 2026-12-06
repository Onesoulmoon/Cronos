package com.chronos

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.chronos.telemetry.Confidence
import com.chronos.telemetry.PlayStats
import com.chronos.telemetry.ButtonGlyph
import com.chronos.telemetry.DemandLevel
import com.chronos.telemetry.IconShape
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.Provenance
import com.chronos.telemetry.Reading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The controller's confirm button activates the focused control (south button, or east on Nintendo-style layouts). */
@Composable
fun Modifier.confirmOnA(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val east = LocalConfirmEast.current
    val confirm = if (east) Key.ButtonB else Key.ButtonA
    return this.onPreviewKeyEvent { e ->
        if (enabled && e.key == confirm) { if (e.type == KeyEventType.KeyUp) onClick(); true } else false
    }
}

// ---- text ----------------------------------------------------------------------------------------

@Composable
fun Caption(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.dim) {
    Text(text.uppercase(), modifier, color = color, style = TextStyle(fontSize = 10.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Medium, fontFamily = LocalStyle.current.font))
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.text, size: Int = 13, weight: FontWeight = FontWeight.Normal, align: TextAlign? = null) {
    Text(text, modifier, color = color, style = TextStyle(fontSize = size.sp, fontWeight = weight, fontFamily = LocalStyle.current.font), textAlign = align)
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, size: Int = 34) {
    Text(text, modifier, color = LocalPalette.current.text, maxLines = 2, style = TextStyle(fontSize = size.sp, fontWeight = FontWeight.Light, letterSpacing = 0.2.sp, fontFamily = LocalStyle.current.font))
}

// ---- surfaces and controls ---------------------------------------------------------------------------

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(LocalStyle.current.radius + 2.dp)
    Column(modifier.clip(shape).background(p.panel).border(1.dp, p.line, shape).padding(14.dp), content = content)
}

@Composable
fun Pill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val haptics = LocalHaptics.current
    val tap = { haptics.tick(); onClick() }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape)
            .background(if (selected) p.panelHi else Color.Transparent)
            .border(if (focused) 2.dp else 1.dp, if (focused) p.text else if (selected) p.line else Color.Transparent, shape)
            .confirmOnA(true, tap).clickable(onClick = tap).padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Body(text, color = if (selected) p.text else p.dim, size = 13, weight = if (selected) FontWeight.Medium else FontWeight.Normal)
    }
}

@Composable
fun ActionButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, danger: Boolean = false) {
    val p = LocalPalette.current
    val haptics = LocalHaptics.current
    val tap = { haptics.confirm(); onClick() }
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val bg = when { !enabled -> p.panel; danger -> p.bad.copy(alpha = 0.25f); primary -> p.accent; else -> p.panelHi }
    val fg = when { !enabled -> p.dim; primary -> Color(0xFF05070D); danger -> p.bad; else -> p.text }
    Box(
        modifier.onFocusChanged { focused = it.isFocused }.clip(shape).background(bg)
            .border(if (focused) 2.dp else 1.dp, if (focused) p.text else p.line, shape)
            .confirmOnA(enabled, tap).clickable(enabled = enabled, onClick = tap).padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { Body(text.uppercase(), color = fg, size = 12, weight = FontWeight.SemiBold) }
}

/** A card that grows when selected or focused (touch, D-pad or controller). */
@Composable
fun FocusCard(selected: Boolean, onClick: () -> Unit, onFocused: () -> Unit, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val p = LocalPalette.current
    val motion = LocalMotion.current
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (selected || focused) 1.1f else 1f, tween(motion.ms(160)), label = "cardScale")
    val shape = RoundedCornerShape(LocalStyle.current.radius)
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .border(if (focused || selected) 2.dp else 0.dp, if (focused) p.text else p.accent.copy(alpha = 0.8f), shape)
            .clip(shape).confirmOnA(true, onClick).clickable(onClick = onClick),
    ) { content() }
}

// ---- game artwork ---------------------------------------------------------------------------------------

private class CoverData(val bitmap: ImageBitmap, val isCover: Boolean, val tint: Int?)

/** Cover art if there is one, otherwise the app's icon on a background tinted from that icon. Never needs the internet. */
@Composable
fun GameCover(game: GameEntry?, modifier: Modifier = Modifier, px: Int = 480) {
    val art = remember { ChronosRuntime.art }
    val style = LocalStyle.current
    val loaded by produceState<CoverData?>(null, game?.coverFile, game?.packageName, px) {
        value = withContext(Dispatchers.IO) {
            val tint = art.dominantColor(game?.coverFile, game?.packageName)
            val cover = game?.coverFile?.let { art.load(it, px) }
            if (cover != null) CoverData(cover.asImageBitmap(), true, tint)
            else game?.packageName?.let { art.icon(it, 192) }?.let { CoverData(it.asImageBitmap(), false, tint) }
        }
    }
    val hue = (((game?.name ?: "?").hashCode() and 0x7fffffff) % 360).toFloat()
    val tint = loaded?.tint?.let { Color(it) }
    val top = tint?.let { lerp(it, Color.White, 0.05f) } ?: Color.hsv(hue, 0.5f, 0.55f)
    val bottom = tint?.let { lerp(it, Color.Black, 0.6f) } ?: Color.hsv(hue, 0.55f, 0.25f)
    Box(modifier.clip(RoundedCornerShape(style.radius)).background(Brush.verticalGradient(listOf(top, bottom))), contentAlignment = Alignment.Center) {
        val l = loaded
        when {
            l != null && l.isCover -> Image(l.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            l != null -> {
                val shape = when (style.iconShape) {
                    IconShape.ORIGINAL -> RoundedCornerShape(0.dp)
                    IconShape.CIRCLE -> CircleShape
                    IconShape.ROUNDED -> RoundedCornerShape(22)
                }
                Image(l.bitmap, null, Modifier.fillMaxWidth(0.56f).aspectRatio(1f).clip(shape))
            }
            game != null -> Text(game.name.take(2).uppercase(), color = Color.White.copy(alpha = 0.85f), style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Light))
        }
    }
}

// ---- data display ----------------------------------------------------------------------------------------------

@Composable
fun ProvTag(p: Provenance) {
    val pal = LocalPalette.current
    val color = when (p) { Provenance.MEASURED -> pal.good; Provenance.ESTIMATED -> pal.warn; Provenance.UNAVAILABLE -> pal.dim }
    Text(p.name, color = color, style = TextStyle(fontSize = 8.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium))
}

/** One reading with its label, value and provenance. Tap the row to see where the value comes from. */
@Composable
fun MetricRow(label: String, r: Reading, text: String? = null, decimals: Int = 1, unit: String = "", scale: Double = 1.0) {
    val pal = LocalPalette.current
    val v = r.value
    val shown = text ?: if (v != null && r.available) "%.${decimals}f".format(v * scale) + unit else "N/A"
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 4.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label $shown, ${r.provenance.name.lowercase()}" },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Body(label, color = pal.dim, size = 12)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Body(shown, size = 14, weight = FontWeight.Medium)
                ProvTag(r.provenance)
            }
        }
        if (open) Body(r.source, color = pal.dim, size = 11, modifier = Modifier.padding(top = 2.dp))
    }
}

/** A single number. [sub] is data shown under it; [info] is the explanation, revealed by tapping the tile. */
@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, info: String? = null) {
    var open by remember { mutableStateOf(false) }
    Panel(modifier.then(if (info != null) Modifier.clickable { open = !open } else Modifier)) {
        Caption(label)
        Body(value, size = 22, weight = FontWeight.Light, modifier = Modifier.padding(top = 4.dp))
        if (sub != null) Body(sub, color = LocalPalette.current.dim, size = 10)
        if (open && info != null) Body(info, color = LocalPalette.current.dim, size = 10, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The demand label of a game, with the confidence behind it. Never shown as a bare verdict on thin evidence. */
@Composable
fun DemandBadge(level: DemandLevel, confidence: Confidence? = null) {
    val p = LocalPalette.current
    val c = when (level) {
        DemandLevel.INSUFFICIENT -> p.dim; DemandLevel.LOW -> p.good; DemandLevel.MODERATE -> p.accent
        DemandLevel.HIGH -> p.warn; DemandLevel.EXTREME -> p.bad
    }
    val text = if (confidence != null && level != DemandLevel.INSUFFICIENT) "${level.label}  ·  ${confidence.label}" else level.label
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.18f)).border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp).semantics { contentDescription = text },
    ) {
        Text(text, color = c, style = TextStyle(fontSize = 10.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium))
    }
}

// ---- charts ----------------------------------------------------------------------------------------------------------

fun sampleStops(stops: List<Color>, t: Float): Color {
    if (stops.isEmpty()) return Color.White
    if (stops.size == 1) return stops[0]
    val x = t.coerceIn(0f, 1f) * (stops.size - 1)
    val i = x.toInt().coerceAtMost(stops.size - 2)
    val f = x - i
    return lerp(stops[i], stops[i + 1], f * f * (3f - 2f * f))       // smoothstep between stops, so the colors blend rather than band
}

private fun smoothStops(stops: List<Color>, n: Int = 16): Array<Pair<Float, Color>> =
    Array(n) { k -> (0.75f * k / (n - 1)) to sampleStops(stops, k / (n - 1f)) } + arrayOf(1f to stops.last())

/** Animates a list of numbers toward a new target (growing in the first time). With reduced motion it jumps straight there. */
@Composable
fun rememberAnimatedList(target: List<Double>): List<Double> {
    val motion = LocalMotion.current
    var from by remember { mutableStateOf(List(target.size) { 0.0 }) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(if (motion.reduced) 1f else 0f) }
    LaunchedEffect(target) {
        if (motion.reduced) { from = target; to = target; progress.snapTo(1f); return@LaunchedEffect }
        val p = progress.value.toDouble()
        from = target.indices.map { i -> val a = from.getOrElse(i) { 0.0 }; val b = to.getOrElse(i) { 0.0 }; a + (b - a) * p }
        to = target
        progress.snapTo(0f)
        progress.animateTo(1f, tween(motion.ms(450)))
    }
    val p = progress.value.toDouble()
    return target.indices.map { i -> val a = from.getOrElse(i) { 0.0 }; val b = to.getOrElse(i) { target[i] }; a + (b - a) * p }
}

private fun curve(pts: List<Offset>): Path {
    val path = Path()
    if (pts.isEmpty()) return path
    path.moveTo(pts[0].x, pts[0].y)
    for (i in 1 until pts.size) { val a = pts[i - 1]; val b = pts[i]; val mx = (a.x + b.x) / 2f; path.cubicTo(mx, a.y, mx, b.y, b.x, b.y) }
    return path
}

/**
 * A smooth, multi-color line (cool at the bottom, warm at the top) with a soft glow and fill. Min, latest and max are written out
 * underneath, and the whole chart has a spoken summary, so the colors are never the only way to read it.
 */
@Composable
fun LineGraph(
    values: List<Double?>, modifier: Modifier = Modifier, color: Color? = null, min: Double? = null, max: Double? = null,
    unit: String = "", decimals: Int = 0, label: String = "",
) {
    val pal = LocalPalette.current
    val present = values.filterNotNull()
    val lo = min ?: present.minOrNull() ?: 0.0
    val hi = (max ?: present.maxOrNull() ?: 1.0).let { if (it - lo < 1.0) lo + 1.0 else it }
    fun fmt(v: Double) = "%.${decimals}f".format(v) + unit
    val spoken = if (present.isEmpty()) "$label: no data" else "$label: now ${fmt(present.last())}, lowest ${fmt(present.min())}, highest ${fmt(present.max())}"
    Column(modifier.fillMaxWidth().semantics { contentDescription = spoken }) {
        Canvas(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(10.dp)).background(pal.panel)) {
            val w = size.width; val h = size.height
            drawLine(Color.White.copy(alpha = 0.07f), Offset(0f, 0.5f), Offset(w, 0.5f), strokeWidth = 1f)     // subtle inner highlight
            val n = (values.size - 1).coerceAtLeast(1)
            fun x(i: Int) = w * i / n
            fun y(v: Double) = h - (((v - lo) / (hi - lo)).coerceIn(0.0, 1.0) * (h - 14f) + 7f).toFloat()
            val segments = ArrayList<MutableList<Pair<Int, Double>>>()
            values.forEachIndexed { i, v ->
                if (v == null) return@forEachIndexed
                val last = segments.lastOrNull()
                if (last != null && i - last.last().first <= 3) last += i to v else segments += mutableListOf(i to v)    // a gap in the data stays a gap
            }
            val line: Brush = color?.let { SolidColor(it) } ?: Brush.verticalGradient(pal.gradient.reversed(), startY = 0f, endY = h)
            val fill = Brush.verticalGradient(listOf((color ?: pal.gradient.last()).copy(alpha = 0.22f), Color.Transparent))
            for (seg in segments) {
                if (seg.size < 2) { seg.firstOrNull()?.let { drawCircle(color ?: pal.accent, 3f, Offset(x(it.first), y(it.second))) }; continue }
                val pts = seg.map { Offset(x(it.first), y(it.second)) }
                val path = curve(pts)
                val area = Path().apply { addPath(path); lineTo(pts.last().x, h); lineTo(pts.first().x, h); close() }
                drawPath(area, fill)
                drawPath(path, line, alpha = 0.16f, style = Stroke(9f, cap = StrokeCap.Round, join = StrokeJoin.Round))     // restrained glow
                drawPath(path, line, style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            val end = values.indexOfLast { it != null }
            if (end >= 0) {
                val f = ((values[end]!! - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f)
                drawCircle(color ?: pal.gradientAt(f), 5f, Offset(x(end), y(values[end]!!)))
                drawCircle(Color.White.copy(alpha = 0.85f), 5f, Offset(x(end), y(values[end]!!)), style = Stroke(1.5f))
            }
        }
        if (present.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Body("min ${fmt(present.min())}", size = 10, color = pal.dim)
            Body("now ${fmt(present.last())}", size = 11, weight = FontWeight.Medium)
            Body("max ${fmt(present.max())}", size = 10, color = pal.dim)
        }
    }
}

/** Bars colored by height (multi-stop), growing in when data changes. Tap a bar to read its exact value. */
@Composable
fun BarChart(values: List<Pair<String, Double>>, modifier: Modifier = Modifier, format: (Double) -> String = { "%.1f".format(it) }, label: String = "") {
    val pal = LocalPalette.current
    val haptics = LocalHaptics.current
    val shown = rememberAnimatedList(values.map { it.second })
    var sel by remember(values.size) { mutableStateOf<Int?>(null) }
    val maxV = (values.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(0.0001)
    val total = values.sumOf { it.second }
    val peak = values.maxByOrNull { it.second }
    val spoken = "$label: total ${format(total)}" + (peak?.takeIf { it.second > 0 }?.let { ", highest ${format(it.second)} on ${it.first}" } ?: "")
    Column(modifier.fillMaxWidth().semantics { contentDescription = spoken }) {
        Canvas(
            Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(10.dp)).background(pal.panel)
                .pointerInput(values.size) {
                    detectTapGestures { off ->
                        if (values.isNotEmpty()) {
                            val i = (off.x / size.width * values.size).toInt().coerceIn(0, values.size - 1)
                            sel = if (sel == i) null else i; haptics.tick()
                        }
                    }
                },
        ) {
            if (values.isEmpty()) return@Canvas
            val gap = 3f
            val bw = (size.width - gap * (values.size + 1)) / values.size
            val usable = size.height - 14f
            shown.forEachIndexed { i, v ->
                val bh = ((v / maxV) * usable).toFloat().let { if (v > 0) it.coerceAtLeast(3f) else 0f }
                val x = gap + i * (bw + gap)
                if (bh <= 0f) { drawRect(pal.line, Offset(x, size.height - 5f), Size(bw, 1.5f)); return@forEachIndexed }
                val top = size.height - 4f - bh
                val brush = Brush.verticalGradient(listOf(pal.gradientAt((v / maxV).toFloat()), pal.gradient.first()), startY = top, endY = size.height - 4f)
                drawRoundRect(brush, Offset(x, top), Size(bw, bh), CornerRadius(3f, 3f))
                drawLine(Color.White.copy(alpha = 0.18f), Offset(x + 1f, top + 0.75f), Offset(x + bw - 1f, top + 0.75f), strokeWidth = 1.5f)   // inner highlight
                if (sel == i) drawRoundRect(pal.text, Offset(x - 1f, top - 1f), Size(bw + 2f, bh + 2f), CornerRadius(3f, 3f), style = Stroke(2f))
            }
        }
        val s = sel
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            if (s != null && s < values.size) { Body(values[s].first, size = 10, color = pal.dim); Body(format(values[s].second), size = 11, weight = FontWeight.Medium) }
            else { Body("highest ${format(values.maxOfOrNull { it.second } ?: 0.0)}", size = 10, color = pal.dim); Body("total ${format(total)}", size = 11, weight = FontWeight.Medium) }
        }
    }
}

/** Weekday by hour grid, colored along the theme gradient. Tap a cell for the exact time played; the legend shows the scale in numbers. */
@Composable
fun HeatGrid(grid: Array<LongArray>, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    val haptics = LocalHaptics.current
    val maxV = grid.maxOf { row -> row.maxOrNull() ?: 0L }.coerceAtLeast(1L)
    val flat = remember(grid.contentDeepHashCode()) { grid.flatMap { r -> r.map { it.toDouble() } } }
    val shown = rememberAnimatedList(flat)
    var sel by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val busiest = (0 until 7).flatMap { d -> (0 until 24).map { h -> Triple(d, h, grid[d][h]) } }.maxByOrNull { it.third }
    val spoken = if (busiest == null || busiest.third == 0L) "Play times: nothing recorded" else "Play times: busiest ${days[busiest.first]} at ${busiest.second}:00, ${PlayStats.format(busiest.third)}"
    Column(modifier.fillMaxWidth().semantics { contentDescription = spoken }) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.height(96.dp).width(16.dp), verticalArrangement = Arrangement.SpaceEvenly) {
                "MTWTFSS".forEach { Body(it.toString(), size = 8, color = pal.dim) }
            }
            Canvas(
                Modifier.weight(1f).height(96.dp).pointerInput(Unit) {
                    detectTapGestures { off ->
                        val h = (off.x / size.width * 24).toInt().coerceIn(0, 23); val d = (off.y / size.height * 7).toInt().coerceIn(0, 6)
                        sel = if (sel == d to h) null else d to h; haptics.tick()
                    }
                },
            ) {
                val cw = size.width / 24f; val ch = size.height / 7f
                for (d in 0 until 7) for (h in 0 until 24) {
                    val a = (shown.getOrElse(d * 24 + h) { 0.0 } / maxV).toFloat()
                    val tl = Offset(h * cw + 1f, d * ch + 1f); val sz = Size(cw - 2f, ch - 2f)
                    drawRoundRect(if (a > 0.001f) pal.gradientAt(a).copy(alpha = 0.35f + 0.65f * a) else pal.panel, tl, sz, CornerRadius(2f, 2f))
                    if (sel == d to h) drawRoundRect(pal.text, tl, sz, CornerRadius(2f, 2f), style = Stroke(2f))
                }
            }
        }
        val s = sel
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (s != null) Body("${days[s.first]} %02d:00".format(s.second), size = 10, color = pal.dim) else Body("0h to 23h", size = 10, color = pal.dim)
            if (s != null) Body(if (grid[s.first][s.second] > 0) PlayStats.format(grid[s.first][s.second]) else "none", size = 11, weight = FontWeight.Medium)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Body("0", size = 10, color = pal.dim)
                Box(Modifier.width(70.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(pal.gradient)))
                Body(PlayStats.format(maxV), size = 10, color = pal.dim)
            }
        }
    }
}

@Composable
fun Gauge(fraction: Float?, value: String, label: String, modifier: Modifier = Modifier, size: Dp = 120.dp) {
    Knob(fraction, value, label, modifier.height(size))
}

fun ago(ms: Long?, now: Long): String {
    if (ms == null) return "Never"
    val days = ((now - ms) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Today"; days == 1 -> "Yesterday"; days < 30 -> "$days days ago"
        days < 365 -> "${days / 30} months ago"; else -> "Over a year ago"
    }
}

// ---- knobs, radar and controller glyphs -------------------------------------------------------------------------

/** Green through yellow to red, for values where high means hot or busy. */
fun heat(f: Float): Color = sampleStops(KnobColors.heat, f)

/** Multi-stop gradients for the gauges, low to high. */
object KnobColors {
    val cool = listOf(Color(0xFF2FD7FF), Color(0xFF35E2D0), Color(0xFF3BF08E), Color(0xFFB5F54A))
    val lime = listOf(Color(0xFF3BE59A), Color(0xFF8DF03B), Color(0xFFD9FF4A), Color(0xFFFFE066))
    val violet = listOf(Color(0xFF47C8FF), Color(0xFF7C8CFF), Color(0xFFB06CFF), Color(0xFFFF6CC8))
    val amber = listOf(Color(0xFFFFE066), Color(0xFFFFC93C), Color(0xFFFF8A3D), Color(0xFFFF5470))
    val green = listOf(Color(0xFF35E58A), Color(0xFF7BF06B), Color(0xFFC8F04A), Color(0xFFFFD84A))
    val heat = listOf(Color(0xFF35E58A), Color(0xFFB5E84A), Color(0xFFFFC93C), Color(0xFFFF5470))
}

/**
 * A gauge drawn only as a gradient: no track, no pointer. The filled arc blends through several colors along the scale, with a faint
 * glow and a soft highlight on the face. The number is always written in the middle (color is never the only signal), the gauge has a
 * spoken description, and tapping it shows where the value comes from. Shows N/A when the phone does not provide the value.
 */
@Composable
fun Knob(
    fraction: Float?, value: String, label: String, modifier: Modifier = Modifier,
    stops: List<Color>? = null, prov: Provenance? = null, source: String? = null,
) {
    val p = LocalPalette.current
    val motion = LocalMotion.current
    val colors = stops ?: p.gradient
    val target = fraction?.coerceIn(0f, 1f)
    val frac by animateFloatAsState(target ?: 0f, tween(motion.ms(500)), label = "knob")
    val smooth = remember(colors) { smoothStops(colors) }
    var open by remember { mutableStateOf(false) }
    val spoken = "$label $value" + (prov?.let { ", ${it.name.lowercase()}" } ?: "")
    Column(
        modifier.semantics(mergeDescendants = true) { contentDescription = spoken }.clip(RoundedCornerShape(12.dp))
            .then(if (source != null) Modifier.clickable { open = !open } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth(0.86f).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = size.minDimension * 0.095f
                val r = size.minDimension / 2f
                val rr = r - stroke
                val tl = Offset(size.width / 2f - rr, size.height / 2f - rr)
                val arc = Size(rr * 2f, rr * 2f)
                val c = Offset(size.width / 2f, size.height / 2f)
                if (target != null && frac > 0.004f) {
                    val brush = Brush.sweepGradient(*smooth, center = c)
                    rotate(135f, c) {
                        drawArc(brush, 0f, 270f * frac, false, tl, arc, alpha = 0.16f, style = Stroke(stroke * 1.5f))     // restrained outer glow
                        drawArc(brush, 0f, 270f * frac, false, tl, arc, style = Stroke(stroke))
                    }
                    fun cap(deg: Float, color: Color) {      // round ends, each in its own gradient color (a round Stroke cap would reuse the wrong one)
                        val a = Math.toRadians(deg.toDouble())
                        drawCircle(color, stroke / 2f, Offset(c.x + kotlin.math.cos(a).toFloat() * rr, c.y + kotlin.math.sin(a).toFloat() * rr))
                    }
                    cap(135f, sampleStops(colors, 0f)); cap(135f + 270f * frac, sampleStops(colors, frac))
                }
                drawCircle(Color(0xFF15171B), radius = r * 0.70f, center = c)
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.10f), Color.Transparent), center = c - Offset(r * 0.18f, r * 0.24f), radius = r * 0.62f),
                    radius = r * 0.70f, center = c,                                                                          // soft highlight on the face
                )
                drawCircle(Color.White.copy(alpha = 0.10f), radius = r * 0.70f, center = c, style = Stroke(1.5f))
            }
            Body(value, size = 14, weight = FontWeight.Medium, color = if (target != null) p.text else p.dim, align = TextAlign.Center)
        }
        Body(label, size = 12, weight = FontWeight.SemiBold, align = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        if (prov != null) ProvTag(prov)
        if (open && source != null) Body(source, size = 10, color = p.dim, align = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
    }
}

/** A controller button drawn as it appears on the pad: round for face buttons, a pill for shoulder buttons. */
@Composable
fun PadGlyph(g: ButtonGlyph, modifier: Modifier = Modifier) {
    val c = Color(g.color)
    val wide = g.label.length > 1
    val shape = if (wide) RoundedCornerShape(9.dp) else CircleShape
    Box(
        modifier.size(if (wide) 30.dp else 22.dp, 22.dp).clip(shape).background(c.copy(alpha = 0.16f)).border(1.5.dp, c, shape),
        contentAlignment = Alignment.Center,
    ) { Text(g.label, color = c, style = TextStyle(fontSize = if (wide) 9.sp else 12.sp, fontWeight = FontWeight.Bold)) }
}

/** Filled polygon over rings. Values are 0..1; a missing value draws at the centre. */
@Composable
fun RadarChart(values: List<Float?>, modifier: Modifier = Modifier, size: Dp = 150.dp) {
    val p = LocalPalette.current
    Canvas(modifier.size(size)) {
        val n = values.size
        if (n < 3) return@Canvas
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = this.size.minDimension / 2f * 0.92f
        fun point(i: Int, f: Float): Offset {
            val a = Math.toRadians(-90.0 + i * 360.0 / n)
            return Offset(c.x + kotlin.math.cos(a).toFloat() * radius * f, c.y + kotlin.math.sin(a).toFloat() * radius * f)
        }
        for (ring in listOf(0.33f, 0.66f, 1f)) {
            val path = Path()
            for (i in 0 until n) { val q = point(i, ring); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }
            path.close()
            drawPath(path, p.line, style = Stroke(1.5f))
        }
        for (i in 0 until n) drawLine(p.line, c, point(i, 1f), strokeWidth = 1f)
        val poly = Path()
        for (i in 0 until n) { val q = point(i, (values[i] ?: 0f).coerceIn(0f, 1f)); if (i == 0) poly.moveTo(q.x, q.y) else poly.lineTo(q.x, q.y) }
        poly.close()
        drawPath(poly, p.accent.copy(alpha = 0.30f))
        drawPath(poly, p.accent, style = Stroke(3f))
        for (i in 0 until n) if (values[i] != null) drawCircle(p.accent, 4f, point(i, values[i]!!.coerceIn(0f, 1f)))
    }
}

/** A horizontal bar whose fill runs from red (low) to green (high). */
@Composable
fun ScoreBar(fraction: Float?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.panel)) {
        if (fraction != null) Box(
            Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp))
                .background(Brush.horizontalGradient(listOf(heat(1f - fraction.coerceIn(0f, 1f)).copy(alpha = 0.9f), heat(0f)))),
        )
    }
}
