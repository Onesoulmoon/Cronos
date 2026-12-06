package com.chronos.telemetry

/**
 * Profiles change how early Chronos warns and what it recommends. Without elevated access an app cannot
 * force CPU/GPU clocks, so a profile never claims to. It tunes alerts and tells you what to change.
 */
enum class Profile(val label: String, val description: String, val thresholdShiftC: Double) {
    BALANCED("BALANCED", "Default alert levels", 0.0),
    BATTERY_SAVER("BATTERY SAVER", "Warns earlier, favors cool and low power", -3.0),
    PERFORMANCE("PERFORMANCE", "Warns later, tolerates more heat", 2.0),
    CUSTOM("CUSTOM", "Your own alert levels", 0.0);

    companion object { fun parse(s: String?): Profile = entries.firstOrNull { it.name == s } ?: BALANCED }
}

data class Thresholds(
    val batteryHighC: Double = 38.0, val batteryWarnC: Double = 42.0,
    val socHighC: Double = 70.0, val socWarnC: Double = 80.0,
    val skinHighC: Double = 40.0, val skinWarnC: Double = 44.0,
    /** Frequency ceiling below this fraction of hardware max, while hot, suggests a thermal cap. */
    val capThrottleRatio: Double = 0.85,
) {
    fun shifted(d: Double) = copy(
        batteryHighC = batteryHighC + d, batteryWarnC = batteryWarnC + d,
        socHighC = socHighC + d, socWarnC = socWarnC + d,
        skinHighC = skinHighC + d, skinWarnC = skinWarnC + d,
    )

    companion object { fun forProfile(p: Profile, custom: Thresholds = Thresholds()): Thresholds =
        if (p == Profile.CUSTOM) custom else Thresholds().shifted(p.thresholdShiftC) }
}
