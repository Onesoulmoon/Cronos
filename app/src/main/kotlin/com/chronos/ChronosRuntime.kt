package com.chronos

import android.content.Context
import com.chronos.telemetry.AppSettings
import com.chronos.telemetry.ArtCandidate
import com.chronos.telemetry.CollectionOps
import com.chronos.telemetry.CollectionStore
import com.chronos.telemetry.ControllerInfo
import com.chronos.telemetry.GameCollection
import com.chronos.telemetry.SteamArt
import com.chronos.telemetry.WallpaperMode
import com.chronos.telemetry.Assessment
import com.chronos.telemetry.BatteryEstimator
import com.chronos.telemetry.GameEntry
import com.chronos.telemetry.GameLibrary
import com.chronos.telemetry.GameSource
import com.chronos.telemetry.PlayStats
import com.chronos.telemetry.Profile
import com.chronos.telemetry.Reading
import com.chronos.telemetry.SessionHistory
import com.chronos.telemetry.SessionRecorder
import com.chronos.telemetry.SessionReport
import com.chronos.telemetry.SessionRules
import com.chronos.telemetry.SessionSource
import com.chronos.telemetry.SettingsStore
import com.chronos.telemetry.Snapshot
import com.chronos.telemetry.ThermalMonitor
import com.chronos.telemetry.ThermalState
import com.chronos.telemetry.Thresholds
import com.chronos.telemetry.Tier
import com.chronos.telemetry.TierSettings
import com.chronos.telemetry.Tiers
import com.chronos.telemetry.UsageSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class ActiveSession(val game: GameEntry, val startMs: Long)

/**
 * Process-wide owner of sampling, thermal monitoring, the library and recording.
 * It does as little as possible: no sampling unless the launcher is visible or a session is being recorded,
 * and slower sampling on weaker phones or when the phone is hot.
 */
object ChronosRuntime {
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var initialized = false

    private lateinit var app: Context
    private lateinit var telemetry: AndroidTelemetry
    private lateinit var gameLibrary: GameLibrary
    private lateinit var sessionHistory: SessionHistory
    private lateinit var settingsStore: SettingsStore
    lateinit var art: ArtStore
        private set
    lateinit var scanner: GameScanner
        private set
    private lateinit var fetcher: ArtworkFetcher
    private lateinit var music: MusicPlayer
    private lateinit var collectionStore: CollectionStore
    private lateinit var controllerMonitor: ControllerMonitor

    private val monitor = ThermalMonitor()
    private var recorder: SessionRecorder? = null
    private var visibleNow = false
    private var liveProfile = Profile.BALANCED
    private var autoTier = Tier.BALANCED
    private var returnJob: Job? = null
    private var lastUsageCheckMs = 0L

    private val _snapshot = MutableStateFlow<Snapshot?>(null)
    private val _assessment = MutableStateFlow<Assessment?>(null)
    private val _history = MutableStateFlow<List<Snapshot>>(emptyList())
    private val _drain = MutableStateFlow<Reading>(Reading.unavailable("needs a few minutes of readings"))
    private val _active = MutableStateFlow<ActiveSession?>(null)
    private val _games = MutableStateFlow<List<GameEntry>>(emptyList())
    private val _sessions = MutableStateFlow<List<SessionReport>>(emptyList())
    private val _settings = MutableStateFlow(AppSettings())
    private val _tier = MutableStateFlow(Tier.BALANCED)
    private val _usageAccess = MutableStateFlow(false)
    private val _newGames = MutableStateFlow<List<AppCandidate>>(emptyList())
    private val _profile = MutableStateFlow(Profile.BALANCED)
    private val _collections = MutableStateFlow<List<GameCollection>>(emptyList())
    private val _uiVisible = MutableStateFlow(false)
    private val _notice = MutableStateFlow<String?>(null)

    val snapshot: StateFlow<Snapshot?> = _snapshot.asStateFlow()
    val assessment: StateFlow<Assessment?> = _assessment.asStateFlow()
    val history: StateFlow<List<Snapshot>> = _history.asStateFlow()
    val drainPerHour: StateFlow<Reading> = _drain.asStateFlow()
    val active: StateFlow<ActiveSession?> = _active.asStateFlow()
    val games: StateFlow<List<GameEntry>> = _games.asStateFlow()
    val sessions: StateFlow<List<SessionReport>> = _sessions.asStateFlow()
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()
    val tier: StateFlow<Tier> = _tier.asStateFlow()
    val usageAccess: StateFlow<Boolean> = _usageAccess.asStateFlow()
    /** Games found on the device that are not in the library yet. */
    val newGames: StateFlow<List<AppCandidate>> = _newGames.asStateFlow()
    val profile: StateFlow<Profile> = _profile.asStateFlow()
    val collections: StateFlow<List<GameCollection>> = _collections.asStateFlow()
    /** True while the launcher is on screen. Video wallpaper and music follow this. */
    val uiVisible: StateFlow<Boolean> = _uiVisible.asStateFlow()
    /** A one-off message for the user (for example "Launch under 30 seconds discarded"). The UI shows it and then clears it. */
    val notice: StateFlow<String?> = _notice.asStateFlow()
    fun clearNotice() { _notice.value = null }
    /** Connected game controllers, updated as they are plugged in or paired. */
    val controllers: StateFlow<List<ControllerInfo>> get() = controllerMonitor.devices

    val tierSettings: TierSettings get() = Tiers.settings(_tier.value)

    fun init(context: Context) {
        synchronized(lock) { initOnce(context) }
        refreshAccess()
        refreshNewGames()
        syncUsage()
    }

    private fun initOnce(context: Context) {
        if (initialized) return
        app = context.applicationContext
        val dir = File(app.filesDir, "chronos").apply { mkdirs() }
        telemetry = AndroidTelemetry(app)
        art = ArtStore(app)
        scanner = GameScanner(app)
        fetcher = ArtworkFetcher()
        music = MusicPlayer(app)
        controllerMonitor = ControllerMonitor(app)
        collectionStore = CollectionStore(File(dir, "collections.json"))
        _collections.value = collectionStore.load()
        gameLibrary = GameLibrary(File(dir, "games.json"))
        sessionHistory = SessionHistory(File(dir, "sessions.json"))
        settingsStore = SettingsStore(File(dir, "settings.json"))
        _settings.value = settingsStore.load()
        _games.value = gameLibrary.load()
        _sessions.value = PlayStats.normalize(sessionHistory.load(), _games.value)
        autoTier = Tiers.auto(telemetry.totalRamBytes(), telemetry.isLowRamDevice(), android.os.Build.VERSION.SDK_INT)
        _tier.value = Tiers.resolve(_settings.value.tierMode, autoTier, false)
        initialized = true
    }

    // ---- sampling ------------------------------------------------------------------------------

    fun setUiVisible(visible: Boolean) {
        visibleNow = visible
        _uiVisible.value = visible
        if (initialized) updateMusic()
        if (visible && initialized) { refreshAccess(); syncUsage() }
        if (visible) armReturnWatch() else { returnJob?.cancel(); returnJob = null }
        update()
    }

    /**
     * Ends a recording on its own when the game has been closed. With usage access Android tells us exactly when the game left the
     * screen (see [syncUsage]). Without it, the launcher coming back to the front and staying there is the signal: a game cannot be
     * in front while CRONOS is. The session ends at the moment CRONOS came back, not when the check ran.
     */
    private fun armReturnWatch() {
        returnJob?.cancel(); returnJob = null
        val act = _active.value ?: return
        val since = System.currentTimeMillis()
        returnJob = scope.launch {
            delay(SessionRules.RETURN_GRACE_MS)
            val still = visibleNow && _active.value?.let { it.startMs == act.startMs && it.game.id == act.game.id } == true
            if (still) { stopSession(since); MonitorService.stop(app) }
        }
    }

    /** Called by the service when it starts or stops. */
    fun onServiceStateChanged() { update(); if (initialized) updateMusic() }

    private fun update() {
        synchronized(lock) {
            val needed = visibleNow || _active.value != null
            if (needed && job?.isActive != true) job = scope.launch { while (isActive) { tick(); delay(pollMs()) } }
            if (!needed) { job?.cancel(); job = null }
        }
    }

    /** Hidden with a session running means a game is in front: sample as rarely as is useful. */
    private fun pollMs(): Long = if (visibleNow) tierSettings.pollMs else 5_000L

    private fun tick() {
        synchronized(lock) { tickLocked() }
    }

    private fun tickLocked() {
        if (!initialized) return
        val nowMs = System.currentTimeMillis()
        if (_active.value != null && nowMs - lastUsageCheckMs > 10_000L) { lastUsageCheckMs = nowMs; syncUsage() }
        val s = telemetry.sample(System.currentTimeMillis(), withExtras = visibleNow)
        val out = monitor.feed(s)
        recorder?.onSample(s, out)

        val stress = out.assessment.state.severity >= ThermalState.WARNING.severity
        _tier.value = Tiers.resolve(_settings.value.tierMode, autoTier, stress)

        _snapshot.value = s
        _assessment.value = out.assessment
        if (visibleNow) {
            val recent = monitor.recent()
            _history.value = recent.takeLast(tierSettings.graphPoints)
            _drain.value = BatteryEstimator.drainPerHour(recent)
        }
    }

    // ---- settings and profile --------------------------------------------------------------------

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        synchronized(lock) {
            _settings.value = change(_settings.value)
            settingsStore.save(_settings.value)
            _tier.value = Tiers.resolve(_settings.value.tierMode, autoTier, false)
        }
        updateMusic()
    }

    fun setProfile(p: Profile) {
        synchronized(lock) {
            liveProfile = p
            if (_active.value == null) applyProfile(p)
        }
    }

    private fun applyProfile(p: Profile) {
        _profile.value = p
        monitor.configure(p, Thresholds.forProfile(p))
    }

    // ---- library -------------------------------------------------------------------------------

    fun refreshAccess() { _usageAccess.value = initialized && UsageAccess.hasAccess(app) }

    fun refreshNewGames() {
        if (!initialized) return
        scope.launch(Dispatchers.IO) {
            val known = _games.value.mapNotNull { it.packageName }.toSet()
            val ignored = _settings.value.ignoredPackages
            _newGames.value = scanner.scan().filter { it.isGame && it.packageName !in known && it.packageName !in ignored }
        }
    }

    fun ignore(packageName: String) {
        updateSettings { it.copy(ignoredPackages = it.ignoredPackages + packageName) }
        _newGames.value = _newGames.value.filter { it.packageName != packageName }
    }

    fun addInstalled(candidates: List<AppCandidate>) {
        synchronized(lock) {
            val known = _games.value.mapNotNull { it.packageName }.toSet()
            val now = System.currentTimeMillis()
            val add = candidates.filter { it.packageName !in known }.map {
                GameEntry(UUID.randomUUID().toString(), it.label, it.packageName, Profile.BALANCED, addedMs = now, source = GameSource.INSTALLED)
            }
            if (add.isEmpty()) return
            _games.value = _games.value + add
            gameLibrary.save(_games.value)
            _sessions.value = PlayStats.normalize(_sessions.value, _games.value)
        }
        _newGames.value = _newGames.value.filter { c -> candidates.none { it.packageName == c.packageName } }
        syncUsage()
    }

    fun addGame(name: String, packageName: String?, profile: Profile = Profile.BALANCED, genre: String? = null): String? {
        if (name.isBlank()) return null
        val id = UUID.randomUUID().toString()
        synchronized(lock) {
            _games.value = _games.value + GameEntry(
                id, name.trim(), packageName?.trim()?.ifBlank { null }, profile, genre = genre?.trim()?.ifBlank { null },
                addedMs = System.currentTimeMillis(), source = GameSource.MANUAL,
            )
            gameLibrary.save(_games.value)
            _sessions.value = PlayStats.normalize(_sessions.value, _games.value)
        }
        return id
    }

    fun addManual(name: String, packageName: String?, genre: String?): String? =
        addGame(name, packageName, Profile.BALANCED, genre)

    fun setGameProfile(id: String, profile: Profile) {
        updateGame(id) { it.copy(profile = profile) }
    }

    fun updateGame(id: String, change: (GameEntry) -> GameEntry) {
        synchronized(lock) {
            _games.value = _games.value.map { if (it.id == id) change(it) else it }
            gameLibrary.save(_games.value)
        }
    }

    /** Removes the game from the library. Its recorded sessions stay in the history. */
    fun removeGame(id: String) {
        synchronized(lock) {
            _games.value.firstOrNull { it.id == id }?.let { art.delete(it.coverFile); art.delete(it.heroFile) }
            _games.value = _games.value.filter { it.id != id }
            gameLibrary.save(_games.value)
            _collections.value = CollectionOps.withoutGame(_collections.value, id)
            collectionStore.save(_collections.value)
        }
    }

    // ---- sessions ------------------------------------------------------------------------------

    fun markLaunched(gameId: String) = updateGame(gameId) { it.copy(launchCount = it.launchCount + 1) }

    /** Starts recording [game]. A recording of another game still running is finished first (and saved or discarded by the usual rules). */
    fun startSession(game: GameEntry) {
        val current = _active.value
        if (current != null) {
            if (current.game.id == game.id) return
            stopSession()
        }
        synchronized(lock) {
            val now = System.currentTimeMillis()
            applyProfile(game.profile)
            recorder = SessionRecorder(game, game.profile, now, UUID.randomUUID().toString())
            _active.value = ActiveSession(game, now)
        }
        update()
        updateMusic()
        if (visibleNow) armReturnWatch()      // if the game never opens, CRONOS is still in front and the empty recording is dropped
    }

    /**
     * Ends the recording. [endMs] lets the caller use the moment the game really closed when it is known.
     * A recording shorter than [SessionRules.MIN_RECORD_MS] (a mis-tap, a crash on launch) is discarded, not saved.
     */
    fun stopSession(endMs: Long? = null): SessionReport? {
        val report = synchronized(lock) {
            val r = recorder
            val act = _active.value
            if (r == null || act == null) null else {
                val end = endMs ?: System.currentTimeMillis()
                val rep = r.finish(end, monitor.finish(end))
                recorder = null
                _active.value = null
                applyProfile(liveProfile)
                if (SessionRules.keep(act.startMs, end)) {
                    sessionHistory.append(rep)
                    _sessions.value = PlayStats.normalize(sessionHistory.load(), _games.value)
                    rep
                } else {
                    _notice.value = "Launch under ${SessionRules.MIN_RECORD_MS / 1000} seconds: not recorded"
                    null
                }
            }
        }
        returnJob?.cancel(); returnJob = null
        update()
        updateMusic()
        return report
    }

    fun addManualSession(game: GameEntry, startMs: Long, minutes: Long) {
        if (minutes <= 0) return
        synchronized(lock) {
            val rep = SessionReport.external(game, startMs, startMs + minutes * 60_000L, SessionSource.MANUAL, UUID.randomUUID().toString())
            sessionHistory.append(rep)
            _sessions.value = PlayStats.normalize(sessionHistory.load(), _games.value)
        }
    }

    fun deleteSession(id: String) {
        synchronized(lock) {
            sessionHistory.delete(id)
            _sessions.value = PlayStats.normalize(sessionHistory.load(), _games.value)
        }
    }

    // ---- usage history ---------------------------------------------------------------------------

    /**
     * Imports play sessions from Android's usage history (only with usage access) and closes a recording whose
     * game has been closed for a while. Overlap with sessions already recorded is never counted twice.
     */
    fun syncUsage() {
        if (!initialized || !_usageAccess.value) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                val games = _games.value
                val packages = games.mapNotNull { it.packageName }.toSet()
                if (packages.isEmpty()) return@runCatching
                val from = maxOf(_settings.value.lastUsageSyncMs - 10 * 60_000L, now - 7 * 86_400_000L)
                val intervals = UsageSessions.build(UsageAccess.events(app, from, now, packages), packages, now)

                val act = _active.value
                if (act?.game?.packageName != null) {
                    val last = intervals.filter { it.packageName == act.game.packageName && it.endMs >= act.startMs }.maxByOrNull { it.endMs }
                    if (last != null && !last.ongoing && now - last.endMs > 20_000L) {
                        stopSession(last.endMs)
                        MonitorService.stop(app)
                    }
                }
                val activeNow = _active.value
                val usable = intervals.filter { iv -> !(activeNow?.game?.packageName == iv.packageName && iv.endMs >= activeNow.startMs - 60_000L) }
                val fresh = UsageSessions.newSessions(usable, games, _sessions.value) { UUID.randomUUID().toString() }
                synchronized(lock) {
                    sessionHistory.appendAll(fresh)
                    _sessions.value = PlayStats.normalize(sessionHistory.load(), _games.value)
                }
                if (now - _settings.value.lastUsageSyncMs > 60_000L) updateSettings { it.copy(lastUsageSyncMs = now) }
            }
        }
    }

    // ---- collections -----------------------------------------------------------------------------

    fun saveCollection(id: String?, name: String, gameIds: List<String>): String {
        val cid = id ?: UUID.randomUUID().toString()
        synchronized(lock) {
            val c = GameCollection(cid, name.trim().ifBlank { "Collection" }, gameIds.distinct())
            _collections.value = if (_collections.value.any { it.id == cid }) _collections.value.map { if (it.id == cid) c else it } else _collections.value + c
            collectionStore.save(_collections.value)
        }
        return cid
    }

    fun deleteCollection(id: String) {
        synchronized(lock) {
            _collections.value = _collections.value.filter { it.id != id }
            collectionStore.save(_collections.value)
        }
    }

    fun toggleInCollection(collectionId: String, gameId: String) {
        synchronized(lock) {
            _collections.value = _collections.value.map { if (it.id == collectionId) it.toggled(gameId) else it }
            collectionStore.save(_collections.value)
        }
    }

    // ---- online artwork (optional, opt-in) --------------------------------------------------------

    data class ArtOutcome(val ok: Boolean, val message: String)
    data class AutoFetchReport(val applied: List<String>, val needsChoice: List<String>, val failed: List<String>)

    suspend fun thumbnail(url: String): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        fetcher.get(url, 500_000)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    suspend fun searchArt(term: String): List<ArtCandidate> = withContext(Dispatchers.IO) { fetcher.search(term.trim()) }

    /** Downloads the chosen entry's cover, wide background and details, and attaches them to the game. */
    suspend fun applyArt(gameId: String, c: ArtCandidate): ArtOutcome = withContext(Dispatchers.IO) {
        val game = _games.value.firstOrNull { it.id == gameId } ?: return@withContext ArtOutcome(false, "Game not found")
        val cover = fetcher.firstImage(SteamArt.coverUrls(c.appId))
        val hero = fetcher.firstImage(SteamArt.heroUrls(c.appId))
        val meta = fetcher.details(c.appId)
        if (cover == null && hero == null) return@withContext ArtOutcome(false, "No artwork could be downloaded. Check the connection.")
        val coverFile = cover?.let { art.saveBytes("${game.id}-cover", it) }
        val heroFile = hero?.let { art.saveBytes("${game.id}-hero", it) }
        updateGame(gameId) {
            if (coverFile != null) art.delete(it.coverFile)
            if (heroFile != null) art.delete(it.heroFile)
            it.copy(
                coverFile = coverFile ?: it.coverFile, heroFile = heroFile ?: it.heroFile, steamAppId = c.appId,
                developer = it.developer ?: meta?.developer, genre = it.genre ?: meta?.genre, description = it.description ?: meta?.description,
            )
        }
        ArtOutcome(true, "Artwork added from \"${c.name}\"")
    }

    /** Fills in artwork for games without any, using only matches that are clearly the same title. The rest are listed for the user to pick. */
    suspend fun autoFetchMissing(onProgress: (String) -> Unit): AutoFetchReport = withContext(Dispatchers.IO) {
        val applied = ArrayList<String>(); val choice = ArrayList<String>(); val failed = ArrayList<String>()
        for (g in _games.value.filter { it.coverFile == null && it.steamAppId == null }) {
            onProgress(g.name)
            val results = fetcher.search(g.name)
            if (results.isEmpty()) { failed += g.name; continue }
            val match = SteamArt.bestMatch(g.name, results)
            if (match == null) { choice += g.name; continue }
            if (applyArt(g.id, match).ok) applied += g.name else failed += g.name
            kotlinx.coroutines.delay(400)           // be polite to the server
        }
        AutoFetchReport(applied, choice, failed)
    }

    // ---- wallpaper video and music ----------------------------------------------------------------

    /** Returns an error message, or null on success. */
    suspend fun setVideoWallpaper(uri: android.net.Uri): String? = withContext(Dispatchers.IO) {
        val name = art.importMedia(uri, "wallpaper", "mp4", 300L * 1024 * 1024) ?: return@withContext "That video could not be imported (over 300 MB, or unreadable)."
        val poster = art.makePoster(name)
        val old = _settings.value
        art.deleteMedia(old.videoWallpaperFile); art.delete(old.videoPosterFile)
        updateSettings { it.copy(videoWallpaperFile = name, videoPosterFile = poster, wallpaper = WallpaperMode.VIDEO) }
        null
    }

    suspend fun addMusic(uris: List<android.net.Uri>, nameOf: (android.net.Uri) -> String) = withContext(Dispatchers.IO) {
        val added = uris.mapNotNull { u ->
            val full = nameOf(u)
            val ext = full.substringAfterLast('.', "mp3").take(5).ifBlank { "mp3" }
            val base = full.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "_").take(24).ifBlank { "track" }
            art.importMedia(u, base, ext, 80L * 1024 * 1024)
        }
        if (added.isNotEmpty()) updateSettings { it.copy(musicTracks = it.musicTracks + added) }
    }

    fun removeMusic(name: String) {
        art.deleteMedia(name)
        updateSettings { it.copy(musicTracks = it.musicTracks - name) }
    }

    /** Music plays only while the launcher is on screen and no game is being recorded. */
    private fun updateMusic() {
        if (!initialized) return
        val s = _settings.value
        val should = s.musicEnabled && s.musicTracks.isNotEmpty() && visibleNow && _active.value == null
        if (should) music.play(s.musicTracks.map { art.mediaFile(it) }.filter { it.exists() }, s.musicVolume, s.musicShuffle) else music.stop()
    }
}
