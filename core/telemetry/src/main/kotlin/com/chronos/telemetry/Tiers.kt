package com.chronos.telemetry

enum class TierMode(val label: String) { AUTO("AUTO"), HIGH("HIGH"), BALANCED("BALANCED"), LITE("LITE") }
enum class Tier(val label: String) { HIGH("PREMIUM"), BALANCED("BALANCED"), LITE("LITE") }

data class TierSettings(
    val blur: Boolean,
    /** Multiplier for animation durations. 0 turns animations off. */
    val animationScale: Float,
    val pollMs: Long,
    val ambientEffects: Boolean,
    /** Longest side, in pixels, that artwork is decoded to. */
    val artworkMaxPx: Int,
    val graphPoints: Int,
)

/** CRONOS adapts its own cost to the phone, so it never competes with the games it launches. */
object Tiers {
    fun auto(totalRamBytes: Long, lowRamDevice: Boolean, sdk: Int): Tier {
        val gb = totalRamBytes / 1_073_741_824.0
        return when {
            lowRamDevice || gb < 3.0 || sdk < 26 -> Tier.LITE
            gb < 6.0 -> Tier.BALANCED
            else -> Tier.HIGH
        }
    }

    /** Thermal stress lowers the tier by one step, so the launcher backs off while the phone is hot. */
    fun resolve(mode: TierMode, auto: Tier, thermalStress: Boolean): Tier {
        val base = when (mode) { TierMode.AUTO -> auto; TierMode.HIGH -> Tier.HIGH; TierMode.BALANCED -> Tier.BALANCED; TierMode.LITE -> Tier.LITE }
        if (!thermalStress) return base
        return when (base) { Tier.HIGH -> Tier.BALANCED; Tier.BALANCED -> Tier.LITE; Tier.LITE -> Tier.LITE }
    }

    fun settings(t: Tier): TierSettings = when (t) {
        Tier.HIGH -> TierSettings(blur = true, animationScale = 1f, pollMs = 1000, ambientEffects = true, artworkMaxPx = 1280, graphPoints = 120)
        Tier.BALANCED -> TierSettings(blur = false, animationScale = 0.7f, pollMs = 2000, ambientEffects = false, artworkMaxPx = 720, graphPoints = 60)
        Tier.LITE -> TierSettings(blur = false, animationScale = 0f, pollMs = 5000, ambientEffects = false, artworkMaxPx = 480, graphPoints = 30)
    }
}
