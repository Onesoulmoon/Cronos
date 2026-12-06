package com.chronos.telemetry

import java.io.File

/** The four fixed presets were removed. This only maps an old saved preset to its accent color, once, when settings load. */
internal fun legacyAccent(name: String?): Long? = when (name) {
    "NEON_BLUE" -> 0xFF3D8BFFL; "MIDNIGHT" -> 0xFFB4BCC9L; "VIOLET" -> 0xFFA07BFFL; "GLASS" -> 0xFF7FD6FFL; else -> null
}

enum class VideoMode(val label: String, val hint: String) {
    SMART("Smart", "Pauses on battery saver, low battery or a hot phone"),
    CHARGING("Only while charging", "Still image on battery"),
    STILL("Still image", "Never plays video");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: SMART }
}

enum class AnimationLevel(val label: String, val factor: Float) {
    REDUCED("Reduced", 0f), STANDARD("Standard", 1f), SMOOTH("Smooth", 1.4f), CINEMATIC("Cinematic", 2f);
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: STANDARD }
}
enum class WallpaperMode(val label: String) {
    GAME_ART("Game artwork"), AMBIENT("Ambient glow"), SOLID("Solid"), GRADIENT("Gradient"), CUSTOM("Image"), VIDEO("Video");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: GAME_ART }
}

enum class CardSize(val label: String, val scale: Float) { SMALL("Small", 0.85f), MEDIUM("Medium", 1f), LARGE("Large", 1.2f);
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: MEDIUM } }
enum class FontChoice(val label: String) { DEFAULT("Default"), SANS("Sans"), SERIF("Serif"), MONO("Mono"), CURSIVE("Script");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: DEFAULT } }
enum class IconShape(val label: String) { ORIGINAL("Original"), CIRCLE("Circle"), ROUNDED("Rounded");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: ORIGINAL } }
enum class NavPlacement(val label: String) { TOP("Top"), LEFT("Left");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: TOP } }

/** Names of the quick-info tiles on the home screen. */
object QuickInfo { val all = listOf("today", "battery", "temp", "memory", "storage") }

data class AppSettings(
    val tierMode: TierMode = TierMode.AUTO,
    /** Colors. With [paletteMode] MANUAL these are used as chosen; other modes generate them. Null overrides are generated from the accent. */
    val accentArgb: Long = 0xFF3D8BFF,
    val gradientStartArgb: Long? = null,
    val gradientEndArgb: Long? = null,
    val backgroundArgb: Long? = null,
    val panelArgb: Long? = null,
    val paletteMode: PaletteMode = PaletteMode.MANUAL,
    /** How dark the background is drawn over artwork, 0.2 to 0.85. */
    val dim: Float = 0.5f,
    val animation: AnimationLevel = AnimationLevel.STANDARD,
    val wallpaper: WallpaperMode = WallpaperMode.GAME_ART,
    val customWallpaperFile: String? = null,
    val ignoredPackages: Set<String> = emptySet(),
    val lastUsageSyncMs: Long = 0L,
    // wallpaper and music (files live in the app's own storage)
    val videoWallpaperFile: String? = null,
    val videoPosterFile: String? = null,
    val musicEnabled: Boolean = false,
    val musicVolume: Float = 0.4f,
    val musicShuffle: Boolean = true,
    val musicTracks: List<String> = emptyList(),
    // appearance
    /** Opacity of the wallpaper itself, 0.3 to 1. */
    val backgroundOpacity: Float = 1f,
    val parallax: Boolean = false,
    /** Turns off every non-essential animation (transitions, breathing, parallax, animated charts). */
    val reduceMotion: Boolean = false,
    val videoMode: VideoMode = VideoMode.SMART,
    val haptics: Boolean = true,
    val playerName: String = "Player",
    val avatarFile: String? = null,
    /** The optional activity score on the profile page. Off by default. */
    val showActivityScore: Boolean = false,
    val blurDp: Int = 18,
    /** Panel transparency: opacity of the white wash behind panels, 0.03 to 0.28. */
    val panelAlpha: Float = 0.07f,
    val cardRadiusDp: Int = 14,
    val cardSize: CardSize = CardSize.MEDIUM,
    val carouselSpacingDp: Int = 14,
    val uiScale: Float = 1f,
    val font: FontChoice = FontChoice.DEFAULT,
    val iconShape: IconShape = IconShape.ORIGINAL,
    val navPlacement: NavPlacement = NavPlacement.TOP,
    val quickInfo: Set<String> = QuickInfo.all.toSet(),
    /** 0 off, 1 subtle, 2 strong. Only applies on tiers that allow ambient effects. */
    val ambient: Int = 1,
    // controller
    /** ControllerKind name to force, or null to detect automatically. */
    val controllerOverride: String? = null,
    val swapConfirm: Boolean = false,
    val stickNavigation: Boolean = true,
    val hintsAlways: Boolean = false,
    // online
    val onlineArtwork: Boolean = false,
)

class SettingsStore(private val file: File) {
    @Suppress("UNCHECKED_CAST")
    fun load(): AppSettings {
        val m = readList(file).firstOrNull() ?: return AppSettings()
        return AppSettings(
            tierMode = TierMode.entries.firstOrNull { it.name == m.str("tier") } ?: TierMode.AUTO,
            accentArgb = m.lng("accentArgb")?.let { 0xFF000000L or (it and 0xFFFFFFL) }
                ?: m.num("accentHue")?.let { PaletteGen.fromHsv(it.toFloat(), 0.62f, 1f) }
                ?: legacyAccent(m.str("accent")) ?: 0xFF3D8BFFL,
            gradientStartArgb = m.lng("gradStart"), gradientEndArgb = m.lng("gradEnd"),
            backgroundArgb = m.lng("bgArgb"), panelArgb = m.lng("panelArgb"),
            paletteMode = PaletteMode.parse(m.str("paletteMode")),
            dim = (m.num("dim") ?: 0.5).toFloat().coerceIn(0.2f, 0.85f),
            animation = AnimationLevel.parse(m.str("animation")),
            wallpaper = WallpaperMode.parse(m.str("wallpaper")),
            customWallpaperFile = m.str("customWallpaper"),
            ignoredPackages = ((m["ignored"] as? List<String>) ?: emptyList()).toSet(),
            lastUsageSyncMs = m.lng("usageSync") ?: 0L,
            videoWallpaperFile = m.str("videoFile"), videoPosterFile = m.str("videoPoster"),
            musicEnabled = m.bool("musicOn") ?: false, musicVolume = (m.num("musicVol") ?: 0.4).toFloat().coerceIn(0f, 1f),
            musicShuffle = m.bool("musicShuffle") ?: true, musicTracks = (m["musicTracks"] as? List<String>) ?: emptyList(),
            backgroundOpacity = (m.num("bgOpacity") ?: 1.0).toFloat().coerceIn(0.3f, 1f),
            parallax = m.bool("parallax") ?: false, reduceMotion = m.bool("reduceMotion") ?: false,
            videoMode = VideoMode.parse(m.str("videoMode")), haptics = m.bool("haptics") ?: true,
            playerName = (m.str("playerName") ?: "Player").take(24).ifBlank { "Player" }, avatarFile = m.str("avatar"),
            showActivityScore = m.bool("activityScore") ?: false,
            blurDp = (m.lng("blur") ?: 18L).toInt().coerceIn(0, 40),
            panelAlpha = (m.num("panelAlpha") ?: 0.07).toFloat().coerceIn(0.03f, 0.28f),
            cardRadiusDp = (m.lng("radius") ?: 14L).toInt().coerceIn(4, 32),
            cardSize = CardSize.parse(m.str("cardSize")),
            carouselSpacingDp = (m.lng("spacing") ?: 14L).toInt().coerceIn(4, 32),
            uiScale = (m.num("uiScale") ?: 1.0).toFloat().coerceIn(0.8f, 1.4f),
            font = FontChoice.parse(m.str("font")), iconShape = IconShape.parse(m.str("iconShape")),
            navPlacement = NavPlacement.parse(m.str("nav")),
            quickInfo = ((m["quickInfo"] as? List<String>) ?: QuickInfo.all).toSet(),
            ambient = (m.lng("ambient") ?: 1L).toInt().coerceIn(0, 2),
            controllerOverride = m.str("controller"), swapConfirm = m.bool("swapConfirm") ?: false,
            stickNavigation = m.bool("stickNav") ?: true, hintsAlways = m.bool("hintsAlways") ?: false,
            onlineArtwork = m.bool("online") ?: false,
        )
    }

    fun save(s: AppSettings) = writeAtomically(file, MiniJson.write(listOf(mapOf(
        "tier" to s.tierMode.name, "accentArgb" to s.accentArgb, "gradStart" to s.gradientStartArgb, "gradEnd" to s.gradientEndArgb,
        "bgArgb" to s.backgroundArgb, "panelArgb" to s.panelArgb, "paletteMode" to s.paletteMode.name, "dim" to s.dim, "animation" to s.animation.name,
        "wallpaper" to s.wallpaper.name, "customWallpaper" to s.customWallpaperFile,
        "ignored" to s.ignoredPackages.toList(), "usageSync" to s.lastUsageSyncMs,
        "videoFile" to s.videoWallpaperFile, "videoPoster" to s.videoPosterFile, "musicOn" to s.musicEnabled,
        "musicVol" to s.musicVolume, "musicShuffle" to s.musicShuffle, "musicTracks" to s.musicTracks,
        "bgOpacity" to s.backgroundOpacity, "parallax" to s.parallax, "reduceMotion" to s.reduceMotion, "videoMode" to s.videoMode.name,
        "haptics" to s.haptics, "playerName" to s.playerName, "avatar" to s.avatarFile, "activityScore" to s.showActivityScore, "blur" to s.blurDp, "panelAlpha" to s.panelAlpha, "radius" to s.cardRadiusDp,
        "cardSize" to s.cardSize.name, "spacing" to s.carouselSpacingDp, "uiScale" to s.uiScale, "font" to s.font.name,
        "iconShape" to s.iconShape.name, "nav" to s.navPlacement.name, "quickInfo" to s.quickInfo.toList(), "ambient" to s.ambient,
        "controller" to s.controllerOverride, "swapConfirm" to s.swapConfirm, "stickNav" to s.stickNavigation,
        "hintsAlways" to s.hintsAlways, "online" to s.onlineArtwork,
    ))))
}
