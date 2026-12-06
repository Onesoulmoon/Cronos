package com.chronos.telemetry

enum class ControllerKind(val label: String) {
    XBOX("Xbox"), PLAYSTATION("PlayStation"), NINTENDO("Nintendo"), STEAM("Steam"), GENERIC("Generic");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } }
}

data class ControllerInfo(val deviceId: Int, val name: String, val vendorId: Int, val productId: Int, val kind: ControllerKind)

object ControllerDetect {
    /** Works out the controller family from USB ids, with the device name as a fallback. */
    fun kindOf(vendorId: Int, productId: Int, name: String): ControllerKind {
        val n = name.lowercase()
        return when {
            vendorId == 0x054C -> ControllerKind.PLAYSTATION
            vendorId == 0x045E -> ControllerKind.XBOX
            vendorId == 0x057E -> ControllerKind.NINTENDO
            vendorId == 0x28DE -> ControllerKind.STEAM
            "xbox" in n || "x-box" in n -> ControllerKind.XBOX
            "dualsense" in n || "dualshock" in n || "playstation" in n || "ps4" in n || "ps5" in n || "ps3" in n -> ControllerKind.PLAYSTATION
            "nintendo" in n || "pro controller" in n || "joy-con" in n || "switch" in n -> ControllerKind.NINTENDO
            "steam" in n -> ControllerKind.STEAM
            else -> ControllerKind.GENERIC
        }
    }
}

/** A button as it is printed on the controller, with the color used for it. */
data class ButtonGlyph(val label: String, val color: Long)

data class ControllerSkin(
    val kind: ControllerKind,
    val confirm: ButtonGlyph,
    val back: ButtonGlyph,
    val options: ButtonGlyph,
    val tabLeft: ButtonGlyph,
    val tabRight: ButtonGlyph,
    /** True when Android reports the confirm button as BUTTON_B (the physically eastern button). */
    val confirmIsEast: Boolean,
)

object ControllerSkins {
    private const val NEUTRAL = 0xFFC3CAD6

    /**
     * Android names buttons by position: A is the south button, B the east one. Xbox, PlayStation and most pads confirm
     * with the south button; Nintendo pads confirm with the east one. [swapConfirm] flips this for people who prefer it.
     */
    fun of(kind: ControllerKind, swapConfirm: Boolean): ControllerSkin {
        val east = (kind == ControllerKind.NINTENDO) != swapConfirm
        return when (kind) {
            ControllerKind.XBOX -> ControllerSkin(kind,
                confirm = ButtonGlyph(if (east) "B" else "A", if (east) 0xFFE84B3C else 0xFF7CC243),
                back = ButtonGlyph(if (east) "A" else "B", if (east) 0xFF7CC243 else 0xFFE84B3C),
                options = ButtonGlyph("Y", 0xFFF5C518), tabLeft = ButtonGlyph("LB", NEUTRAL), tabRight = ButtonGlyph("RB", NEUTRAL), confirmIsEast = east)
            ControllerKind.PLAYSTATION -> ControllerSkin(kind,
                confirm = ButtonGlyph(if (east) "\u25CB" else "\u2715", if (east) 0xFFE8505B else 0xFF6FA8FF),
                back = ButtonGlyph(if (east) "\u2715" else "\u25CB", if (east) 0xFF6FA8FF else 0xFFE8505B),
                options = ButtonGlyph("\u25B3", 0xFF3DC9A0), tabLeft = ButtonGlyph("L1", NEUTRAL), tabRight = ButtonGlyph("R1", NEUTRAL), confirmIsEast = east)
            ControllerKind.NINTENDO -> ControllerSkin(kind,
                confirm = ButtonGlyph(if (east) "A" else "B", NEUTRAL), back = ButtonGlyph(if (east) "B" else "A", NEUTRAL),
                options = ButtonGlyph("X", NEUTRAL), tabLeft = ButtonGlyph("L", NEUTRAL), tabRight = ButtonGlyph("R", NEUTRAL), confirmIsEast = east)
            ControllerKind.STEAM, ControllerKind.GENERIC -> ControllerSkin(kind,
                confirm = ButtonGlyph(if (east) "B" else "A", NEUTRAL), back = ButtonGlyph(if (east) "A" else "B", NEUTRAL),
                options = ButtonGlyph("Y", NEUTRAL), tabLeft = ButtonGlyph("L1", NEUTRAL), tabRight = ButtonGlyph("R1", NEUTRAL), confirmIsEast = east)
        }
    }
}

enum class StickDir { UP, DOWN, LEFT, RIGHT }

/** Turns an analog stick into menu moves with an initial delay and then a steady repeat, like holding a D-pad. */
class StickNav(private val deadzone: Float = 0.55f, private val firstDelayMs: Long = 380, private val repeatMs: Long = 140) {
    private var held: StickDir? = null
    private var nextAt = 0L

    /** Returns the direction to move now, or null. Call on every stick update. */
    fun update(x: Float, y: Float, nowMs: Long): StickDir? {
        val ax = kotlin.math.abs(x); val ay = kotlin.math.abs(y)
        if (maxOf(ax, ay) < deadzone) { held = null; return null }
        val dir = if (ax >= ay) (if (x > 0) StickDir.RIGHT else StickDir.LEFT) else (if (y > 0) StickDir.DOWN else StickDir.UP)
        if (dir != held) { held = dir; nextAt = nowMs + firstDelayMs; return dir }
        if (nowMs >= nextAt) { nextAt = nowMs + repeatMs; return dir }
        return null
    }

    fun reset() { held = null }
}
