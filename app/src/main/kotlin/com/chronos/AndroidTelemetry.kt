package com.chronos

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import com.chronos.telemetry.DeviceExtras
import com.chronos.telemetry.JvmFileAccess
import com.chronos.telemetry.Reading
import com.chronos.telemetry.Snapshot
import com.chronos.telemetry.SysfsProbe

/**
 * Collects one Snapshot. Public Android APIs first, then kernel files (often blocked for normal apps).
 * Anything that cannot be read is reported as UNAVAILABLE with the reason; nothing is guessed.
 */
class AndroidTelemetry(private val ctx: Context) {
    private val probe = SysfsProbe(JvmFileAccess())
    private val power = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val activity = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val battery = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    private val displays = ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

    private var lastHeadroomAt = 0L
    private var lastHeadroom: Reading = Reading.unavailable("not queried yet")

    fun totalRamBytes(): Long = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }.totalMem
    fun isLowRamDevice(): Boolean = activity.isLowRamDevice

    fun sample(now: Long, withExtras: Boolean = true): Snapshot {
        val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val tempTenths = bat?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val plugged = bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) ?: -1

        val batteryPercent = if (level >= 0 && scale > 0) Reading.measured(level * 100.0 / scale, "BatteryManager")
        else Reading.unavailable("BatteryManager returned no level")
        val batteryTemp = if (tempTenths != Int.MIN_VALUE && tempTenths > 0) Reading.measured(tempTenths / 10.0, "BatteryManager (battery sensor, not the CPU)")
        else Reading.unavailable("BatteryManager returned no temperature")

        val status = if (Build.VERSION.SDK_INT >= 29) Reading.measured(power.currentThermalStatus.toDouble(), "PowerManager")
        else Reading.unavailable("needs Android 10 or newer")

        val temps = probe.temps()
        val freq = probe.cpuFreq()
        val load = probe.cpuLoad()

        val mem = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
        val ram = if (mem.totalMem > 0) Reading.measured((mem.totalMem - mem.availMem) * 100.0 / mem.totalMem, "ActivityManager (whole system)")
        else Reading.unavailable("ActivityManager returned no memory info")

        return Snapshot(
            timeMs = now,
            batteryPercent = batteryPercent,
            batteryTempC = batteryTemp,
            socTempC = temps.soc,
            gpuTempC = temps.gpu,
            skinTempC = temps.skin,
            cpuLoadPercent = load,
            cpuFreqRatio = freq.ratio,
            cpuFreqCapRatio = freq.cap,
            gpuLoadPercent = Reading.unavailable("no public API for GPU load; needs elevated access (Shizuku)"),
            ramUsedPercent = ram,
            thermalStatus = status,
            thermalHeadroom = headroom(now),
            charging = if (plugged >= 0) plugged != 0 else null,
            extras = if (withExtras) extras(bat, mem, freq.perCore) else null,
        )
    }

    private fun extras(bat: Intent?, mem: ActivityManager.MemoryInfo, perCore: List<Reading>): DeviceExtras {
        val mv = bat?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1) ?: -1
        val microAmps = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val status = when (bat?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> null
        }
        val health = when (bat?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure reported"
            else -> null
        }
        val display = displays.getDisplay(Display.DEFAULT_DISPLAY)
        return DeviceExtras(
            perCoreFreqMhz = perCore,
            ramTotalMb = Reading.measured(mem.totalMem / 1_048_576.0, "ActivityManager"),
            ramAvailMb = Reading.measured(mem.availMem / 1_048_576.0, "ActivityManager"),
            lowMemory = mem.lowMemory,
            ownRamMb = Reading.measured(Debug.getPss() / 1024.0, "this app's proportional memory"),
            batteryVoltageV = if (mv > 0) Reading.measured(mv / 1000.0, "BatteryManager") else Reading.unavailable("voltage not reported"),
            // Sign and unit handling differ between manufacturers, so only the magnitude is shown.
            batteryCurrentMa = if (microAmps != Int.MIN_VALUE && microAmps != 0) Reading.measured(kotlin.math.abs(microAmps) / 1000.0, "BatteryManager current now (magnitude)")
            else Reading.unavailable("this device does not report battery current"),
            chargingLabel = status,
            healthLabel = health,
            uptimeMs = Reading.measured(SystemClock.elapsedRealtime().toDouble(), "SystemClock"),
            refreshHz = if (display != null) Reading.measured(display.refreshRate.toDouble(), "Display (current mode)") else Reading.unavailable("no display"),
            refreshModesHz = display?.supportedModes?.map { it.refreshRate.toDouble() }?.distinct()?.sorted() ?: emptyList(),
            model = Build.MODEL ?: "",
            androidVersion = "Android ${Build.VERSION.RELEASE}",
        )
    }

    /** The platform rate-limits this call, so it is queried every 5 seconds and the last answer is reused. */
    private fun headroom(now: Long): Reading {
        if (Build.VERSION.SDK_INT < 30) return Reading.unavailable("needs Android 11 or newer")
        if (now - lastHeadroomAt < 5_000) return lastHeadroom
        lastHeadroomAt = now
        val h = power.getThermalHeadroom(10)
        lastHeadroom = if (h.isNaN()) Reading.unavailable("this device does not provide a thermal forecast")
        else Reading.measured(h.toDouble(), "PowerManager forecast, 10 s ahead")
        return lastHeadroom
    }
}
