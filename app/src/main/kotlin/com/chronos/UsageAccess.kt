package com.chronos

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.chronos.telemetry.UsageEventType
import com.chronos.telemetry.UsageEvt

/** Android's "usage access": lets CRONOS see which app was in front and when, so play time is accurate for games launched from anywhere. */
object UsageAccess {
    @Suppress("DEPRECATION")
    fun hasAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Foreground/background events between [from] and [to]. Android keeps only a few days of these. */
    @Suppress("DEPRECATION")
    fun events(ctx: Context, from: Long, to: Long, packages: Set<String>): List<UsageEvt> {
        if (packages.isEmpty()) return emptyList()
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val q = usm.queryEvents(from, to)
        val e = UsageEvents.Event()
        val out = ArrayList<UsageEvt>()
        while (q.hasNextEvent()) {
            q.getNextEvent(e)
            val pkg = e.packageName ?: continue
            if (pkg !in packages) continue
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> out += UsageEvt(e.timeStamp, pkg, UsageEventType.FOREGROUND)
                UsageEvents.Event.MOVE_TO_BACKGROUND -> out += UsageEvt(e.timeStamp, pkg, UsageEventType.BACKGROUND)
            }
        }
        return out
    }
}
