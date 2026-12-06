package com.chronos.telemetry

data class ThermalEvent(
    val startMs: Long,
    val endMs: Long?,
    val worst: ThermalState,
    val peakTempC: Double?,
    val peakTempSource: String?,
    val peakStatus: Int?,
    val evidence: List<String>,
)

data class MonitorOutput(val assessment: Assessment, val opened: ThermalEvent?, val closed: ThermalEvent?)

/**
 * Feeds snapshots through the analyzer, debounces state changes (so one noisy sample does not flip the display)
 * and records thermal events: a stretch of time at WARNING or worse.
 */
class ThermalMonitor(
    private var thresholds: Thresholds = Thresholds(),
    private var profile: Profile = Profile.BALANCED,
    private val maxHistory: Int = 600,
    private val worsenAfter: Int = 3,
    private val recoverAfter: Int = 5,
) {
    private val history = ArrayDeque<Snapshot>()
    private var current: ThermalState? = null
    private var candidate: ThermalState? = null
    private var candidateCount = 0
    private var open: ThermalEvent? = null

    val activeEvent: ThermalEvent? get() = open
    fun recent(): List<Snapshot> = history.toList()

    fun configure(profile: Profile, thresholds: Thresholds) {
        this.profile = profile
        this.thresholds = thresholds
    }

    fun feed(s: Snapshot): MonitorOutput {
        history.addLast(s)
        while (history.size > maxHistory) history.removeFirst()
        val raw = ThermalAnalyzer.assess(history.toList(), thresholds, profile)

        val cur = current
        if (cur == null) {
            current = raw.state                      // first sample is accepted immediately
        } else if (raw.state == cur) {
            candidate = null; candidateCount = 0
        } else {
            if (candidate != raw.state) { candidate = raw.state; candidateCount = 1 } else candidateCount++
            val need = if (raw.state.severity > cur.severity) worsenAfter else recoverAfter
            if (candidateCount >= need) { current = raw.state; candidate = null; candidateCount = 0 }
        }
        val shown = current!!
        val assessment = raw.copy(state = shown)

        var opened: ThermalEvent? = null
        var closed: ThermalEvent? = null
        val ev = open
        if (shown.severity >= ThermalState.WARNING.severity) {
            val (peak, src) = peakTemp(s)
            val status = s.thermalStatus.takeIf { it.available }?.value?.toInt()
            if (ev == null) {
                open = ThermalEvent(s.timeMs, null, shown, peak, src, status, assessment.evidence)
                opened = open
            } else {
                val betterPeak = if (peak != null && (ev.peakTempC == null || peak > ev.peakTempC)) peak to src else ev.peakTempC to ev.peakTempSource
                open = ev.copy(
                    worst = if (shown.severity > ev.worst.severity) shown else ev.worst,
                    peakTempC = betterPeak.first, peakTempSource = betterPeak.second,
                    peakStatus = listOfNotNull(ev.peakStatus, status).maxOrNull(),
                    evidence = (ev.evidence + assessment.evidence).distinct().take(12),
                )
            }
        } else if (ev != null) {
            closed = ev.copy(endMs = s.timeMs)
            open = null
        }
        return MonitorOutput(assessment, opened, closed)
    }

    /** Closes an open event at session end. */
    fun finish(timeMs: Long): ThermalEvent? = open?.copy(endMs = timeMs).also { open = null }

    private fun peakTemp(s: Snapshot): Pair<Double?, String?> =
        listOf(s.socTempC, s.gpuTempC, s.skinTempC, s.batteryTempC)
            .filter { it.available }.maxByOrNull { it.value!! }?.let { it.value to it.source } ?: (null to null)
}
