package com.chronos.telemetry

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MIN = 60_000L
private val g1 = GameEntry("g1", "Dave the Diver", "p.dave", Profile.BALANCED)

private fun s(minutes: Long, start: Long = 0, drain: Double? = null, load: Double? = null, ram: Double? = null, worst: ThermalState = ThermalState.UNKNOWN,
              maxSoc: Double? = null, maxBatt: Double? = null) = SessionReport(
    id = "s$start$minutes$drain", gameName = g1.name, gamePackage = g1.packageName, profile = Profile.BALANCED, startMs = start, endMs = start + minutes * MIN,
    samples = 100, batteryStart = drain?.let { 90.0 }, batteryEnd = drain?.let { 90.0 - it }, avgBatteryTempC = null, maxBatteryTempC = maxBatt, maxSocTempC = maxSoc,
    avgCpuLoad = load, events = emptyList(), worstState = worst, unavailable = emptyList(), gameId = g1.id, avgRamPercent = ram,
)

class DemandFixTest {
    private fun many(n: Int = 3, minutes: Long = 25, drain: Double? = null, load: Double? = null, ram: Double? = null, worst: ThermalState = ThermalState.UNKNOWN) =
        (0 until n).map { s(minutes, it * 100 * MIN, drain = drain, load = load, ram = ram, worst = worst) }

    @Test fun memoryAloneNeverMakesAGameExtreme() {
        // a phone idling at 91% memory use must not be judged on memory alone, however many sessions there are
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(many(ram = 91.0)).level)
        assertEquals(DemandLevel.INSUFFICIENT, DemandIndex.forSessions(many(6, ram = 99.0)).level)
    }

    @Test fun cpuAloneIsCappedAtModerate() {
        assertEquals(DemandLevel.MODERATE, DemandIndex.forSessions(many(load = 95.0)).level)
    }

    @Test fun realEvidenceStillRaisesTheLevel() {
        assertEquals(DemandLevel.HIGH, DemandIndex.forSessions(many(drain = 35.0, load = 90.0, worst = ThermalState.WARNING)).level)
        assertEquals(DemandLevel.EXTREME, DemandIndex.forSessions(many(6, 30, drain = 35.0, load = 90.0, worst = ThermalState.WARNING)).level)
        assertEquals(DemandLevel.LOW, DemandIndex.forSessions(many(drain = 5.0, load = 20.0, ram = 95.0, worst = ThermalState.NORMAL)).level)
    }
}

class GamingProfileTest {
    private fun cool(n: Int = 3) = (0 until n).map { s(50, it * 1_000_000L, drain = 11.0 + it, ram = 60.0, worst = ThermalState.NORMAL, maxSoc = 60.0 + it) }

    @Test fun emptyHistoryIsNeutralNotZero() {
        val p = GamingProfileBuilder.build(emptyList())
        assertEquals(6, p.axes.size); assertTrue(p.axes.all { it.score == null }); assertNull(p.overall); assertEquals(GamingProfileBuilder.NOT_ENOUGH, p.verdict)
    }

    @Test fun oneHeavySessionNeverProducesAScoreOrAJudgement() {
        // the real-world bug: one 20 minute session produced "13 STRUGGLING"
        val p = GamingProfileBuilder.build(listOf(s(20, 0, drain = 10.7, ram = 91.0, worst = ThermalState.WARNING, maxSoc = 88.0)))
        assertNull(p.overall); assertEquals(GamingProfileBuilder.NOT_ENOUGH, p.verdict); assertNull(p.confidence)
        assertTrue(p.basis.any { it.contains("Not shown until") })
        assertNull(GamingProfileBuilder.build(cool(2)).overall)
    }

    @Test fun enoughActivityGivesAScoreWithConfidenceAndBasis() {
        val p = GamingProfileBuilder.build(cool(3))
        assertNotNull(p.overall); assertEquals(Confidence.LOW, p.confidence); assertTrue(p.basis.size >= 3)
        assertTrue(p.axes.first { it.key == "stability" }.score == 100.0)
        assertEquals("VERY COMFORTABLE", GamingProfileBuilder.build(cool(5)).verdict)
    }

    @Test fun heavyUseIsDescribedNeverCalledStruggling() {
        val hot = (0 until 4).map { s(60, it * 5_000_000L, drain = 40.0, ram = 95.0, worst = ThermalState.WARNING, maxSoc = 88.0) }
        val p = GamingProfileBuilder.build(hot)
        assertTrue(p.overall!! < 50.0); assertTrue(p.verdict == "DEMANDING" || p.verdict == "VERY DEMANDING")
        assertTrue(p.axes.first { it.key == "sustained" }.score == 0.0)
        val labels = setOf("VERY COMFORTABLE", "COMFORTABLE", "BALANCED", "DEMANDING", "VERY DEMANDING", GamingProfileBuilder.NOT_ENOUGH)
        assertTrue(p.verdict in labels)
    }

    @Test fun batteryTemperatureUsesItsOwnScale() {
        val p = GamingProfileBuilder.build((0 until 3).map { s(30, it * 1_000_000L, maxBatt = 39.0, drain = 15.0, worst = ThermalState.NORMAL) })
        val t = p.axes.first { it.key == "thermals" }.score!!
        assertTrue(t in 40.0..60.0)    // 39 C on a 33..47 C battery scale
    }
}

class CollectionsTest {
    @Test fun toggleAndRemoval() {
        val c = GameCollection("c1", "Offline", listOf("a")).toggled("b").toggled("a")
        assertEquals(listOf("b"), c.gameIds)
        assertEquals(emptyList(), CollectionOps.withoutGame(listOf(c), "b").single().gameIds)
    }

    @Test fun storeRoundTrip() {
        val f = Files.createTempDirectory("co").toFile().resolve("c.json")
        val all = listOf(GameCollection("1", "Won't destroy my battery \u00e9", listOf("a", "b")), GameCollection("2", "Empty", emptyList()))
        CollectionStore(f).save(all); assertEquals(all, CollectionStore(f).load())
    }
}

class ControllerTest {
    @Test fun detectsFamilies() {
        assertEquals(ControllerKind.PLAYSTATION, ControllerDetect.kindOf(0x054C, 0x0CE6, "Wireless Controller"))
        assertEquals(ControllerKind.XBOX, ControllerDetect.kindOf(0x045E, 0x0B12, "Controller"))
        assertEquals(ControllerKind.NINTENDO, ControllerDetect.kindOf(0x057E, 0x2009, "Pro Controller"))
        assertEquals(ControllerKind.STEAM, ControllerDetect.kindOf(0x28DE, 0x1205, "Steam Deck"))
        assertEquals(ControllerKind.XBOX, ControllerDetect.kindOf(0x2DC8, 1, "8BitDo Xbox Wireless Controller"))
        assertEquals(ControllerKind.GENERIC, ControllerDetect.kindOf(0x1234, 1, "USB Gamepad"))
    }

    @Test fun skinsMatchTheControllerAndSwap() {
        val xbox = ControllerSkins.of(ControllerKind.XBOX, false)
        assertEquals("A", xbox.confirm.label); assertEquals(0xFF7CC243, xbox.confirm.color); assertEquals("B", xbox.back.label); assertTrue(!xbox.confirmIsEast)
        val ps = ControllerSkins.of(ControllerKind.PLAYSTATION, false)
        assertEquals("\u2715", ps.confirm.label); assertEquals("\u25CB", ps.back.label); assertEquals("L1", ps.tabLeft.label)
        val swapped = ControllerSkins.of(ControllerKind.PLAYSTATION, true)
        assertEquals("\u25CB", swapped.confirm.label); assertTrue(swapped.confirmIsEast)
        val nin = ControllerSkins.of(ControllerKind.NINTENDO, false)
        assertTrue(nin.confirmIsEast); assertEquals("A", nin.confirm.label)
        assertEquals("LB", xbox.tabLeft.label)
    }

    @Test fun stickRepeatsLikeAHeldDirection() {
        val n = StickNav()
        assertNull(n.update(0.2f, 0.1f, 0))
        assertEquals(StickDir.RIGHT, n.update(0.9f, 0.1f, 100))
        assertNull(n.update(0.9f, 0.1f, 200))              // still inside the first delay
        assertEquals(StickDir.RIGHT, n.update(0.9f, 0.1f, 500))
        assertNull(n.update(0.9f, 0.1f, 560))
        assertEquals(StickDir.RIGHT, n.update(0.9f, 0.1f, 650))
        assertNull(n.update(0f, 0f, 700))                  // released
        assertEquals(StickDir.DOWN, n.update(0.1f, 0.8f, 720))   // new direction fires at once
        assertEquals(StickDir.UP, n.update(0.0f, -0.9f, 730))
    }
}

class SteamArtTest {
    private val search = """{"total":3,"items":[
        {"type":"app","name":"Hades","id":1145360,"tiny_image":"https://x/t.jpg","price":{"final":2499}},
        {"type":"dlc","name":"Hades Soundtrack","id":1,"tiny_image":null},
        {"type":"app","name":"Hades II","id":1145350}]}"""

    @Test fun parsesSearchAndSkipsNonApps() {
        val c = SteamArt.parseSearch(search)
        assertEquals(listOf("Hades", "Hades II"), c.map { it.name }); assertEquals(1145360L, c[0].appId); assertEquals("https://x/t.jpg", c[0].thumbUrl)
        assertTrue(SteamArt.parseSearch("not json").isEmpty()); assertTrue(SteamArt.parseSearch("{}").isEmpty())
    }

    @Test fun parsesDetails() {
        val json = """{"1145360":{"success":true,"data":{"short_description":"Defy the god of the dead &amp; <b>escape</b>.","developers":["Supergiant Games"],"genres":[{"id":"1","description":"Action"},{"id":"25","description":"Adventure"}]}}}"""
        val m = SteamArt.parseDetails(json, 1145360)!!
        assertEquals("Supergiant Games", m.developer); assertEquals("Action", m.genre); assertEquals("Defy the god of the dead & escape.", m.description)
        assertNull(SteamArt.parseDetails("""{"1":{"success":false}}""", 1)); assertNull(SteamArt.parseDetails("oops", 1))
    }

    @Test fun matchingIsStrictAboutAmbiguity() {
        val c = SteamArt.parseSearch(search)
        assertEquals(1145360L, SteamArt.bestMatch("Hades", c)?.appId)
        assertEquals(1145360L, SteamArt.bestMatch("HADES: Definitive Edition", c)?.appId)
        assertNull(SteamArt.bestMatch("Hollow Knight", c))
        val ambiguous = listOf(ArtCandidate(1, "Dredge", null), ArtCandidate(2, "DREDGE", null))
        assertNull(SteamArt.bestMatch("Dredge", ambiguous))
        assertEquals(1.0, SteamArt.similarity("Dave the Diver", "DAVE THE DIVER"))
        assertTrue(SteamArt.similarity("Dead Cells", "Dead Cell") > 0.85)
    }

    @Test fun urlsAreWellFormed() {
        assertTrue(SteamArt.searchUrl("Dead Cells & more").contains("term=Dead+Cells+%26+more"))
        assertTrue(SteamArt.coverUrls(42).first().endsWith("/42/library_600x900.jpg")); assertTrue(SteamArt.heroUrls(42).first().endsWith("/42/library_hero.jpg"))
    }
}

class SettingsExpansionTest {
    @Test fun newSettingsRoundTripAndClamp() {
        val f = Files.createTempDirectory("se").toFile().resolve("s.json")
        val st = SettingsStore(f)
        val s = AppSettings(
            videoWallpaperFile = "v.mp4", videoPosterFile = "p.jpg", wallpaper = WallpaperMode.VIDEO, musicEnabled = true, musicVolume = 0.8f, musicShuffle = false,
            musicTracks = listOf("a.mp3", "b.flac"), accentArgb = 0xFFB060FF, gradientStartArgb = 0xFF112233, gradientEndArgb = 0xFF445566, backgroundArgb = 0xFF010203, panelArgb = 0xFF202020, paletteMode = PaletteMode.ARTWORK,
            backgroundOpacity = 0.7f, parallax = true, reduceMotion = true, videoMode = VideoMode.CHARGING, haptics = false, playerName = "Ada", avatarFile = "me.jpg", showActivityScore = true, blurDp = 24, panelAlpha = 0.15f, cardRadiusDp = 20, cardSize = CardSize.LARGE,
            carouselSpacingDp = 20, uiScale = 1.1f, font = FontChoice.SERIF, iconShape = IconShape.CIRCLE, navPlacement = NavPlacement.LEFT,
            quickInfo = setOf("today", "battery"), ambient = 2, controllerOverride = "XBOX", swapConfirm = true, stickNavigation = false, hintsAlways = true, onlineArtwork = true,
        )
        st.save(s); assertEquals(s, st.load())
        f.writeText("""[{"blur":999,"panelAlpha":5,"uiScale":0.1,"radius":-3,"ambient":9,"cardSize":"HUGE"}]""")
        val c = st.load()
        assertEquals(40, c.blurDp); assertEquals(0.28f, c.panelAlpha); assertEquals(0.8f, c.uiScale); assertEquals(4, c.cardRadiusDp); assertEquals(2, c.ambient); assertEquals(CardSize.MEDIUM, c.cardSize)
    }

    @Test fun gameKeepsArtworkFields() {
        val f = Files.createTempDirectory("se").toFile().resolve("g.json")
        val g = GameEntry("x", "G", "p", Profile.BALANCED, description = "d", heroFile = "h.jpg", steamAppId = 1145360L, coverFile = "c.jpg")
        GameLibrary(f).save(listOf(g)); assertEquals(g, GameLibrary(f).load().single())
    }
}
