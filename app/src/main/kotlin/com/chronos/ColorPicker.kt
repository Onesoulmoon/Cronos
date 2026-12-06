package com.chronos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chronos.telemetry.GeneratedPalette
import com.chronos.telemetry.PaletteGen
import kotlin.math.abs

private fun argbColor(v: Long) = Color(v.toInt())
fun hexOf(v: Long) = "#%06X".format(v and 0xFFFFFFL)

/** A slider that gives a small tick whenever its value crosses a step, so changes can be felt. */
@Composable
fun TickSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, modifier: Modifier = Modifier, onDone: () -> Unit = {}, steps: Int = 24, bare: Boolean = false) {
    val haptics = LocalHaptics.current
    var lastBucket by remember { mutableStateOf(-1) }
    Slider(
        value, { v ->
            val b = ((v - range.start) / (range.endInclusive - range.start) * steps).toInt()
            if (b != lastBucket) { if (lastBucket != -1) haptics.tick(); lastBucket = b }
            onChange(v)
        },
        modifier, valueRange = range, onValueChangeFinished = onDone,
        colors = if (bare) SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent) else SliderDefaults.colors(),
    )
}

/**
 * A full color picker: a swatch that opens hue, saturation and brightness sliders drawn in their own colors, plus the hex value.
 * [color] null means "automatic": the color is generated from the accent and [onChange] with null returns to that.
 */
@Composable
fun ColorPicker(label: String, color: Long?, auto: Long, onChange: (Long?) -> Unit, allowAuto: Boolean = true) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val shown = color ?: auto
    val hsv = remember(shown) { PaletteGen.toHsv(shown) }
    var h by remember(shown) { mutableStateOf(hsv[0]) }
    var sat by remember(shown) { mutableStateOf(hsv[1]) }
    var v by remember(shown) { mutableStateOf(hsv[2]) }
    fun push(nh: Float = h, ns: Float = sat, nv: Float = v) { h = nh; sat = ns; v = nv; onChange(PaletteGen.fromHsv(nh, ns, nv)) }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { open = !open }.padding(vertical = 4.dp)
                .semantics { contentDescription = "$label ${if (color == null) "automatic" else hexOf(shown)}" },
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            Body(label, size = 12, color = p.dim)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Body(if (color == null) "Auto" else hexOf(shown), size = 12)
                Box(Modifier.size(22.dp).clip(CircleShape).background(argbColor(shown)).border(1.dp, p.line, CircleShape))
            }
        }
        if (open) {
            Column(Modifier.padding(top = 4.dp)) {
                Caption("Hue")
                Box { Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient((0..6).map { argbColor(PaletteGen.fromHsv(it * 60f, 1f, 1f)) })).align(Alignment.Center))
                    TickSlider(h, { push(nh = it) }, 0f..360f, bare = true) }
                Caption("Saturation")
                Box { Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(argbColor(PaletteGen.fromHsv(h, 0f, v)), argbColor(PaletteGen.fromHsv(h, 1f, v))))).align(Alignment.Center))
                    TickSlider(sat, { push(ns = it) }, 0f..1f, bare = true) }
                Caption("Brightness")
                Box { Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Brush.horizontalGradient(listOf(Color.Black, argbColor(PaletteGen.fromHsv(h, sat, 1f))))).align(Alignment.Center))
                    TickSlider(v, { push(nv = it) }, 0f..1f, bare = true) }
                if (allowAuto && color != null) ActionButton("USE AUTOMATIC COLOR", { onChange(null) }, Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** What a palette looks like, before it is applied: its colors, gradient, a sample gauge and the contrast of its accent. */
@Composable
fun PalettePreview(gen: GeneratedPalette, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val contrast = PaletteGen.contrast(gen.accent, gen.background)
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(argbColor(gen.background)).border(1.dp, p.line, RoundedCornerShape(12.dp)).padding(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(gen.accent, gen.secondary, gen.panelTint).forEach { Box(Modifier.size(26.dp).clip(CircleShape).background(argbColor(it)).border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)) }
            Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(Brush.horizontalGradient(gen.gradient.map { argbColor(it) })))
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Knob(0.7f, "70%", "Sample", Modifier.width(78.dp), stops = gen.gradient.map { argbColor(it) })
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    gen.chart.forEach { Box(Modifier.weight(1f).height(18.dp).clip(RoundedCornerShape(3.dp)).background(argbColor(it))) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(argbColor(gen.active)).padding(horizontal = 10.dp, vertical = 3.dp)) { Body("Active", size = 10, color = Color(0xFF05070D), weight = FontWeight.SemiBold) }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(argbColor(gen.inactive)).padding(horizontal = 10.dp, vertical = 3.dp)) { Body("Inactive", size = 10, color = Color.White.copy(alpha = 0.7f)) }
                }
                Body("Accent contrast %.1f : 1%s".format(contrast, if (abs(contrast) >= 4.5) "" else "  (low)"), size = 10, color = p.dim)
            }
        }
    }
}
