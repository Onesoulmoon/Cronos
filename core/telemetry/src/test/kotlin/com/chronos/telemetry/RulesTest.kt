package com.chronos.telemetry

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val M = 60_000L
private fun rep(id: String, game: String, start: Long, minutes: Long) = SessionReport(
    id, game, "p.$game", Profile.BALANCED, start, start + minutes * M, 0, null, null, null, null, null, null, emptyList(), ThermalState.UNKNOWN, emptyList(), game, SessionSource.MANUAL,
)

class SessionRulesTest {
    @Test fun launchesUnderThirtySecondsAreDiscarded() {
        assertTrue(!SessionRules.keep(0, 29_999)); assertTrue(SessionRules.keep(0, 30_000)); assertTrue(SessionRules.keep(0, 20 * M))
    }
}

class PaletteGenTest {
    @Test fun oneAccentGeneratesACompletePalette() {
        val p = PaletteGen.fromAccent(0xFF3D8BFF)
        assertTrue(p.gradient.size >= 3); assertTrue(p.chart.size >= 5); assertEquals(p.accent, p.active)
        assertTrue(PaletteGen.luminance(p.background) < 0.03)                      // dark enough for the interface
        assertTrue(PaletteGen.contrast(p.accent, p.background) >= 4.5)             // accent stays readable on the background
        assertTrue(PaletteGen.contrast(p.inactive, p.background) >= 1.2 && p.inactive != p.active)
    }

    @Test fun badAccentsAreMadeLegible() {
        for (c in listOf(0xFF000000L, 0xFFFFFFFFL, 0xFF101010L, 0xFF220000L)) assertTrue(PaletteGen.contrast(PaletteGen.fromAccent(c).accent, PaletteGen.fromAccent(c).background) >= 4.5)
    }

    @Test fun hsvRoundTripAndInterpolation() {
        val c = 0xFF3D8BFFL; val h = PaletteGen.toHsv(c); val back = PaletteGen.fromHsv(h[0], h[1], h[2])
        assertEquals(c, back, "round trip")
        val stops = listOf(0xFF000000L, 0xFFFF0000L, 0xFFFFFFFFL)
        assertEquals(stops.first(), PaletteGen.sample(stops, 0f)); assertEquals(stops.last(), PaletteGen.sample(stops, 1f)); assertEquals(0xFFFF0000L, PaletteGen.sample(stops, 0.5f))
        // smooth: monotone steps, no jumps
        var prev = -1.0
        for (i in 0..20) { val l = PaletteGen.luminance(PaletteGen.sample(listOf(0xFF000000L, 0xFFFFFFFFL), i / 20f)); assertTrue(l >= prev); prev = l }
    }

    @Test fun artworkModePicksTheLivelyColorNotTheMurk() {
        val dull = 0xFF1A1A1AL; val white = 0xFFF8F8F8L; val red = 0xFFC83C3CL
        assertEquals(red, PaletteGen.accentFromArtwork(listOf(dull, white, red)))
        assertNull(PaletteGen.accentFromArtwork(emptyList()))
        assertEquals(PaletteGen.neutral(), PaletteGen.forMode(PaletteMode.NEUTRAL, red, listOf(red)))
        assertEquals(PaletteGen.fromAccent(red).accent, PaletteGen.forMode(PaletteMode.ARTWORK, 0xFF3D8BFFL, listOf(dull, red)).accent)
        assertEquals(PaletteGen.fromAccent(0xFF3D8BFFL).accent, PaletteGen.forMode(PaletteMode.ARTWORK, 0xFF3D8BFFL, emptyList()).accent)   // no artwork: falls back to manual
    }
}

class SettingsMigrationTest {
    @Test fun oldPresetAndHueSettingsKeepTheirLook() {
        val f = java.nio.file.Files.createTempDirectory("sm").toFile().resolve("s.json")
        val st = SettingsStore(f)
        f.writeText("""[{"accent":"VIOLET"}]""")
        assertEquals(0xFFA07BFFL, st.load().accentArgb)
        f.writeText("""[{"accent":"VIOLET","accentHue":120}]""")
        val g = st.load().accentArgb; assertEquals(PaletteGen.fromHsv(120f, 0.62f, 1f), g)
        f.writeText("""[{"accentArgb":4282223615}]"""); assertEquals(0xFF3D8BFFL, st.load().accentArgb)
        f.writeText("[{}]"); assertEquals(PaletteMode.MANUAL, st.load().paletteMode)
    }

    @Test fun gamePaletteChoiceIsSaved() {
        val f = java.nio.file.Files.createTempDirectory("sm").toFile().resolve("g.json")
        val g = GameEntry("x", "G", "p", Profile.BALANCED, paletteMode = PaletteMode.ARTWORK)
        GameLibrary(f).save(listOf(g, g.copy(id = "y", paletteMode = null)))
        assertEquals(listOf(PaletteMode.ARTWORK, null), GameLibrary(f).load().map { it.paletteMode })
    }
}

class ActivityScoreTest {
    private val day = 86_400_000L
    private val now = 40 * day

    @Test fun needsRealActivityBeforeAnyNumber() {
        val few = ActivityScoreBuilder.build((0 until 4).map { rep("a$it", "g", now - it * day, 30) }, now, ZoneOffset.UTC)
        assertNull(few.value); assertEquals("Not enough activity yet", few.label)
        val oneDay = ActivityScoreBuilder.build((0 until 8).map { rep("b$it", "g", now - it * 30 * M, 20) }, now, ZoneOffset.UTC)
        assertNull(oneDay.value)
        val tooShort = ActivityScoreBuilder.build((0 until 8).map { rep("c$it", "g", now - it * day, 0) }, now, ZoneOffset.UTC)
        assertNull(tooShort.value)
    }

    @Test fun casualPlayIsRelaxedNotLow() {
        val casual = ActivityScoreBuilder.build((0 until 5).map { rep("d$it", "g", now - it * 3 * day, 25) }, now, ZoneOffset.UTC)
        assertNotNull(casual.value); assertEquals("Relaxed", casual.label)
        assertTrue(casual.basis.any { it.contains("Playing less is not worse") })
        val busy = ActivityScoreBuilder.build((0 until 20).map { rep("e$it", "g${it % 5}", now - it * day, 90) }, now, ZoneOffset.UTC)
        assertEquals("Frequent", busy.label)
    }
}
