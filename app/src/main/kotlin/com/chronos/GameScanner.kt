package com.chronos

import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.storage.StorageManager

data class AppCandidate(val packageName: String, val label: String, val isGame: Boolean)

/**
 * Finds launchable apps. Android labels many games (category or flag) but not all, so candidates that are not
 * labelled as games are returned too and the user decides. No broad package-visibility permission is needed.
 */
class GameScanner(private val ctx: Context) {
    private val pm = ctx.packageManager

    @Suppress("DEPRECATION")
    fun scan(): List<AppCandidate> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).mapNotNull { ri ->
            val ai = ri.activityInfo?.applicationInfo ?: return@mapNotNull null
            if (ai.packageName == ctx.packageName) return@mapNotNull null
            val game = ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0
            AppCandidate(ai.packageName, ri.loadLabel(pm).toString(), game)
        }.distinctBy { it.packageName }
            .sortedWith(compareByDescending<AppCandidate> { it.isGame }.thenBy { it.label.lowercase() })
    }

    /** The app's current name as Android shows it. */
    fun labelOf(packageName: String): String? = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString() }.getOrNull()

    fun launchIntent(packageName: String): Intent? = pm.getLaunchIntentForPackage(packageName)
    fun isInstalled(packageName: String): Boolean = launchIntent(packageName) != null

    /** Installed size. Android only allows this with usage access, so it is often unavailable. */
    fun sizeBytes(packageName: String): Long? = runCatching {
        val s = ctx.getSystemService(StorageStatsManager::class.java)
            .queryStatsForPackage(StorageManager.UUID_DEFAULT, packageName, Process.myUserHandle())
        s.appBytes + s.dataBytes + s.cacheBytes
    }.getOrNull()
}
