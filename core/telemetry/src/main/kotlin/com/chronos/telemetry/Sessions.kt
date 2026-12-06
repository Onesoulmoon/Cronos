package com.chronos.telemetry

import java.io.File

enum class GameSource { INSTALLED, MANUAL }
enum class CompletionStatus(val label: String) {
    NOT_STARTED("Not started"), PLAYING("Playing"), COMPLETED("Completed"), ABANDONED("Abandoned");
    companion object { fun parse(s: String?) = entries.firstOrNull { it.name == s } ?: NOT_STARTED }
}
enum class SessionSource { CRONOS, USAGE_STATS, MANUAL }

/** Rules for which recordings are kept. */
object SessionRules {
    /** A launch shorter than this (a crash, a mis-tap, a quick peek) is discarded instead of saved. */
    const val MIN_RECORD_MS = 30_000L
    /** How long CRONOS must stay in front, with a game recording, before it decides the game has been closed (no usage access needed). */
    const val RETURN_GRACE_MS = 12_000L
    fun keep(startMs: Long, endMs: Long) = endMs - startMs >= MIN_RECORD_MS
}

data class GameEntry(
    val id: String,
    val name: String,
    val packageName: String?,
    val profile: Profile,
    val notes: String = "",
    val favorite: Boolean = false,
    /** File name inside the covers folder, or null to use the app icon. */
    val coverFile: String? = null,
    val developer: String? = null,
    val genre: String? = null,
    val tags: List<String> = emptyList(),
    val rating: Int? = null,
    val status: CompletionStatus = CompletionStatus.NOT_STARTED,
    val source: GameSource = GameSource.INSTALLED,
    val addedMs: Long = 0L,
    val launchCount: Int = 0,
    val description: String? = null,
    /** Wide artwork used as the background when this game is selected. */
    val heroFile: String? = null,
    val steamAppId: Long? = null,
    /** Per-game color mode, or null to follow the global one. */
    val paletteMode: PaletteMode? = null,
)

data class SessionReport(
    val id: String,
    val gameName: String,
    val gamePackage: String?,
    val profile: Profile,
    val startMs: Long,
    val endMs: Long,
    val samples: Int,
    val batteryStart: Double?,
    val batteryEnd: Double?,
    val avgBatteryTempC: Double?,
    val maxBatteryTempC: Double?,
    val maxSocTempC: Double?,
    val avgCpuLoad: Double?,
    val events: List<ThermalEvent>,
    val worstState: ThermalState,
    /** Metrics that produced no data during the whole session. Shown in the report so gaps are never hidden. */
    val unavailable: List<String>,
    val gameId: String? = null,
    val source: SessionSource = SessionSource.CRONOS,
    val avgRamPercent: Double? = null,
    val maxRamPercent: Double? = null,
) {
    val durationMs: Long get() = endMs - startMs
    val batteryDrain: Double? get() = if (batteryStart != null && batteryEnd != null) batteryStart - batteryEnd else null
    /** True when sensors were sampled during this session (not an imported or manual one). */
    val hasTelemetry: Boolean get() = samples > 0

    companion object {
        /** A session without sensor data: imported from Android usage history, or added by hand. */
        fun external(game: GameEntry, startMs: Long, endMs: Long, source: SessionSource, id: String) = SessionReport(
            id, game.name, game.packageName, game.profile, startMs, endMs, 0, null, null, null, null, null, null,
            emptyList(), ThermalState.UNKNOWN, listOf("all telemetry"), game.id, source,
        )
    }
}

class SessionRecorder(private val game: GameEntry, private val profile: Profile, private val startMs: Long, private val id: String) {
    private var samples = 0
    private var batteryStart: Double? = null
    private var batteryEnd: Double? = null
    private val battTemps = Stat(); private val socTemps = Stat(); private val load = Stat(); private val gpuLoad = Stat()
    private val skin = Stat(); private val gpuTemp = Stat(); private val freq = Stat(); private val status = Stat(); private val ram = Stat()
    private val events = ArrayList<ThermalEvent>()
    private var worst = ThermalState.UNKNOWN

    private class Stat {
        var n = 0; var sum = 0.0; var max = Double.NEGATIVE_INFINITY
        fun add(r: Reading) { val v = r.value ?: return; if (!r.available) return; n++; sum += v; if (v > max) max = v }
        val avg: Double? get() = if (n == 0) null else sum / n
        val maxOrNull: Double? get() = if (n == 0) null else max
    }

    fun onSample(s: Snapshot, out: MonitorOutput) {
        samples++
        s.batteryPercent.takeIf { it.available }?.value?.let { if (batteryStart == null) batteryStart = it; batteryEnd = it }
        battTemps.add(s.batteryTempC); socTemps.add(s.socTempC); load.add(s.cpuLoadPercent); gpuLoad.add(s.gpuLoadPercent)
        skin.add(s.skinTempC); gpuTemp.add(s.gpuTempC); freq.add(s.cpuFreqRatio); status.add(s.thermalStatus); ram.add(s.ramUsedPercent)
        if (out.assessment.state.severity > worst.severity) worst = out.assessment.state
        out.closed?.let { events += it }
    }

    fun finish(endMs: Long, openEvent: ThermalEvent?): SessionReport {
        openEvent?.let { events += it }
        val missing = buildList {
            if (battTemps.n == 0) add("battery temperature")
            if (socTemps.n == 0) add("CPU/SoC temperature")
            if (load.n == 0) add("CPU load")
            if (gpuLoad.n == 0) add("GPU load")
            if (freq.n == 0) add("CPU frequency")
            if (status.n == 0) add("Android thermal status")
        }
        return SessionReport(
            id, game.name, game.packageName, profile, startMs, endMs, samples,
            batteryStart, batteryEnd, battTemps.avg, battTemps.maxOrNull, socTemps.maxOrNull, load.avg,
            events.toList(), worst, missing, game.id, SessionSource.CRONOS, ram.avg, ram.maxOrNull,
        )
    }
}

object SessionCompare {
    /** Plain-language comparison of two sessions, usually the same game under different profiles. */
    fun summarize(a: SessionReport, b: SessionReport): List<String> {
        fun mins(r: SessionReport) = r.durationMs / 60_000.0
        fun per30(r: SessionReport, x: Double?) = if (x == null || mins(r) < 1.0) null else x * 30.0 / mins(r)
        val out = ArrayList<String>()
        out += "A: ${a.profile.label}, %.0f min  |  B: ${b.profile.label}, %.0f min".format(mins(a), mins(b))
        val da = per30(a, a.batteryDrain); val db = per30(b, b.batteryDrain)
        if (da != null && db != null) out += "Battery use per 30 min: A %.1f%%, B %.1f%%".format(da, db)
        else out += "Battery use: not comparable (session too short or battery level unavailable)"
        if (a.maxBatteryTempC != null && b.maxBatteryTempC != null)
            out += "Peak battery temperature: A %.1f°C, B %.1f°C".format(a.maxBatteryTempC, b.maxBatteryTempC)
        if (a.maxSocTempC != null && b.maxSocTempC != null)
            out += "Peak CPU/SoC temperature: A %.1f°C, B %.1f°C".format(a.maxSocTempC, b.maxSocTempC)
        out += "Thermal events: A ${a.events.size}, B ${b.events.size}"
        out += "Worst state: A ${a.worstState.label}, B ${b.worstState.label}"
        return out
    }
}

// ---- persistence -------------------------------------------------------------------------------

internal fun writeAtomically(file: File, text: String) {
    file.parentFile?.mkdirs()
    val tmp = File(file.path + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(file)) { file.writeText(text); tmp.delete() }
}

internal fun readList(file: File): List<Map<String, Any?>> {
    if (!file.exists()) return emptyList()
    return runCatching {
        @Suppress("UNCHECKED_CAST")
        (MiniJson.parse(file.readText()) as? List<Map<String, Any?>>) ?: emptyList()
    }.getOrElse {
        file.renameTo(File(file.path + ".corrupt"))   // keep the damaged file for inspection, start clean
        emptyList()
    }
}

internal fun Map<String, Any?>.str(k: String) = this[k] as? String
internal fun Map<String, Any?>.num(k: String) = (this[k] as? Number)?.toDouble()
internal fun Map<String, Any?>.lng(k: String) = (this[k] as? Number)?.toLong()
internal fun Map<String, Any?>.bool(k: String) = this[k] as? Boolean

class GameLibrary(private val file: File) {
    @Suppress("UNCHECKED_CAST")
    fun load(): List<GameEntry> = readList(file).mapNotNull { m ->
        GameEntry(
            id = m.str("id") ?: return@mapNotNull null, name = m.str("name") ?: return@mapNotNull null,
            packageName = m.str("package"), profile = Profile.parse(m.str("profile")), notes = m.str("notes") ?: "",
            favorite = m.bool("favorite") ?: false, coverFile = m.str("cover"), developer = m.str("developer"), genre = m.str("genre"),
            tags = (m["tags"] as? List<String>) ?: emptyList(), rating = m.lng("rating")?.toInt(),
            status = CompletionStatus.parse(m.str("status")),
            source = if (m.str("source") == "MANUAL") GameSource.MANUAL else GameSource.INSTALLED,
            addedMs = m.lng("added") ?: 0L, launchCount = (m.lng("launches") ?: 0L).toInt(),
            description = m.str("description"), heroFile = m.str("hero"), steamAppId = m.lng("steamId"),
            paletteMode = m.str("palette")?.let { PaletteMode.parse(it) },
        )
    }

    fun save(games: List<GameEntry>) = writeAtomically(file, MiniJson.write(games.map {
        mapOf(
            "id" to it.id, "name" to it.name, "package" to it.packageName, "profile" to it.profile.name, "notes" to it.notes,
            "favorite" to it.favorite, "cover" to it.coverFile, "developer" to it.developer, "genre" to it.genre, "tags" to it.tags,
            "rating" to it.rating, "status" to it.status.name, "source" to it.source.name, "added" to it.addedMs, "launches" to it.launchCount,
            "description" to it.description, "hero" to it.heroFile, "steamId" to it.steamAppId, "palette" to it.paletteMode?.name,
        )
    }))
}

class SessionHistory(private val file: File, private val keep: Int = 2000) {
    fun load(): List<SessionReport> = readList(file).mapNotNull { runCatching { decode(it) }.getOrNull() }

    fun save(all: List<SessionReport>) = writeAtomically(file, MiniJson.write(all.takeLast(keep).map { encode(it) }))
    fun append(r: SessionReport) = save(load() + r)
    fun appendAll(rs: List<SessionReport>) { if (rs.isNotEmpty()) save(load() + rs) }
    fun delete(id: String) = save(load().filter { it.id != id })

    private fun encode(r: SessionReport): Map<String, Any?> = mapOf(
        "id" to r.id, "game" to r.gameName, "package" to r.gamePackage, "profile" to r.profile.name,
        "start" to r.startMs, "end" to r.endMs, "samples" to r.samples,
        "battStart" to r.batteryStart, "battEnd" to r.batteryEnd, "avgBattTemp" to r.avgBatteryTempC,
        "maxBattTemp" to r.maxBatteryTempC, "maxSocTemp" to r.maxSocTempC, "avgLoad" to r.avgCpuLoad,
        "worst" to r.worstState.name, "unavailable" to r.unavailable,
        "gameId" to r.gameId, "source" to r.source.name, "avgRam" to r.avgRamPercent, "maxRam" to r.maxRamPercent,
        "events" to r.events.map {
            mapOf("start" to it.startMs, "end" to it.endMs, "worst" to it.worst.name, "peak" to it.peakTempC,
                "peakSource" to it.peakTempSource, "peakStatus" to it.peakStatus, "evidence" to it.evidence)
        },
    )

    @Suppress("UNCHECKED_CAST")
    private fun decode(m: Map<String, Any?>): SessionReport = SessionReport(
        id = m.str("id")!!, gameName = m.str("game") ?: "?", gamePackage = m.str("package"),
        profile = Profile.parse(m.str("profile")), startMs = m.lng("start")!!, endMs = m.lng("end")!!,
        samples = (m.lng("samples") ?: 0L).toInt(),
        batteryStart = m.num("battStart"), batteryEnd = m.num("battEnd"), avgBatteryTempC = m.num("avgBattTemp"),
        maxBatteryTempC = m.num("maxBattTemp"), maxSocTempC = m.num("maxSocTemp"), avgCpuLoad = m.num("avgLoad"),
        events = (m["events"] as? List<Map<String, Any?>> ?: emptyList()).map { e ->
            ThermalEvent(e.lng("start")!!, e.lng("end"), ThermalState.entries.firstOrNull { it.name == e.str("worst") } ?: ThermalState.WARNING,
                e.num("peak"), e.str("peakSource"), e.lng("peakStatus")?.toInt(), (e["evidence"] as? List<String>) ?: emptyList())
        },
        worstState = ThermalState.entries.firstOrNull { it.name == m.str("worst") } ?: ThermalState.UNKNOWN,
        unavailable = (m["unavailable"] as? List<String>) ?: emptyList(),
        gameId = m.str("gameId"),
        source = SessionSource.entries.firstOrNull { it.name == m.str("source") } ?: SessionSource.CRONOS,
        avgRamPercent = m.num("avgRam"), maxRamPercent = m.num("maxRam"),
    )
}
