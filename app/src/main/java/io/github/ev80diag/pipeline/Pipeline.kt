package io.github.ev80diag.pipeline

import io.github.ev80diag.DebugLog
import io.github.ev80diag.calc.DriveMetrics
import io.github.ev80diag.calc.LoadChangeTracker
import io.github.ev80diag.can.CanFrame
import io.github.ev80diag.charging.ChargeMetrics
import io.github.ev80diag.data.store.CellBlob
import io.github.ev80diag.data.store.CellSnapshotEntity
import io.github.ev80diag.data.store.MarkEntity
import io.github.ev80diag.data.store.SampleEntity
import io.github.ev80diag.data.store.SessionRepository
import io.github.ev80diag.profile.Recognition
import io.github.ev80diag.profile.VanPrint
import io.github.ev80diag.profile.VanRecognizer
import io.github.ev80diag.recording.PreRollBuffer
import io.github.ev80diag.recording.RawLogWriter
import io.github.ev80diag.session.PowerState
import io.github.ev80diag.session.SessionDetector
import io.github.ev80diag.session.SessionEvent
import io.github.ev80diag.session.SessionType
import io.github.ev80diag.session.VanStateTracker
import io.github.ev80diag.settings.FullCanLogging
import io.github.ev80diag.signals.Decoder
import io.github.ev80diag.transport.AdapterRefusedException
import io.github.ev80diag.transport.CanSource
import io.github.ev80diag.transport.SourceEvent
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlin.coroutines.coroutineContext

/**
 * source thread --> FrameBus --+--> raw consumer    (all frames -> gzip candump, with pre-roll)
 *                              +--> decode consumer (signals, van state, sessions, samples, UI state)
 * The source never waits for a consumer; each consumer has its own buffer and drop counter.
 * One Pipeline outlives reconnects, so a Bluetooth hiccup doesn't split a charge session.
 *
 * [replayMode] is for replaying a log file: the bus blocks the (much faster than real time) source instead of dropping.
 *
 * Van recognition: recording starts on [profileId] (the active van). With [recognize] and more than one van, the first
 * odometer / charge-counter values of each connection decide which van this is ([VanRecognizer]). A clear other van
 * takes over everything recorded since the connection started; an unclear result asks the owner ([chooseProfile]).
 * Until it is settled the app SOC gets no input, so the wrong van's estimate is never touched.
 */
class Pipeline(
    private val sessionsDir: File,
    private val fullCanLogging: () -> FullCanLogging,
    private val repo: SessionRepository,
    profileId: Long,
    private val soc: SocFeed = SocFeed.None,
    private val clock: () -> Long = System::currentTimeMillis,
    private val replayMode: Boolean = false,
    /** False for replays: an old log never switches the van or overwrites its last-seen values. */
    private val recognize: Boolean = true,
) {
    private val _profileId = MutableStateFlow(profileId)
    /** The van this pipeline records into; changes when recognition or the owner picks another one. */
    val profileId: StateFlow<Long> = _profileId

    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state

    @Volatile private var link = LinkStatus.DISCONNECTED
    @Volatile private var adapterName: String? = null
    @Volatile private var adapterKind = "UNKNOWN"
    @Volatile private var fps = 0.0
    /** Whether the most recent source run delivered data (the caller resets its back-off then). */
    @Volatile var lastRunConnected = false
        private set
    private val errorLines = AtomicInteger()
    private val sessionStartedAtMs = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    private sealed interface RawCmd {
        data class Start(val baseName: String, val fromMs: Long) : RawCmd
        /** Close the file once the raw consumer has read every frame up to [afterTs] (it may lag the decoder). */
        data class Stop(val afterTs: Long) : RawCmd
        data object Flush : RawCmd
        data class Mark(val tsMs: Long, val text: String) : RawCmd
        data class ManualStart(val dir: File, val baseName: String) : RawCmd
        data object ManualStop : RawCmd
    }

    private val cmds = Channel<RawCmd>(Channel.UNLIMITED)

    /** Owner input for the decode consumer, so it is ordered with the frames. */
    private sealed interface Ctl {
        data class Choose(val profileId: Long) : Ctl
        data class Mark(val tsMs: Long, val text: String, val photoPath: String? = null, val audioPath: String? = null) : Ctl
        data object MonitorBaseline : Ctl
    }

    /**
     * Not a Channel: the decoder would have to select on it for every frame, and each frame then leaves a cancelled
     * waiter behind that the next (rare) send has to walk past. After an hour connected that took seconds on the main
     * thread (ANR, 2026-11-08). The decoder drains this queue with every frame and every tick; [wake] ends its wait.
     */
    private val ctl = ConcurrentLinkedQueue<Ctl>()
    /** The tick channel of the running pipeline; it is sent to every second anyway, so it never piles up waiters. */
    @Volatile private var wake: SendChannel<Long>? = null

    private fun post(c: Ctl) { ctl.add(c); wake?.trySend(clock()) }

    /** Saves a timestamped note (database, and the open session's marks file when there is a raw log). */
    fun mark(text: String, photoPath: String? = null, audioPath: String? = null) =
        post(Ctl.Mark(clock(), text.replace(Regex("\\s*[\\r\\n]+\\s*"), " ").trim(), photoPath, audioPath))

    /** Raw monitor (Experimental screen): fed in the decode loop only while [monitorActive], so it costs nothing otherwise. */
    @Volatile var monitorActive = false
    private val _monitor = MutableStateFlow<List<MonitorRow>>(emptyList())
    val monitor: StateFlow<List<MonitorRow>> = _monitor
    fun monitorBaseline() = post(Ctl.MonitorBaseline)

    /**
     * Experimental "record all CAN traffic": a raw log of everything from Start to Stop, beside (not instead of) the
     * session logs, in `<sessions>/manual/`. Marks made meanwhile also go to its .marks file. Only while connected.
     */
    private val _manual = MutableStateFlow<ManualRecording?>(null)
    val manual: StateFlow<ManualRecording?> = _manual

    @Synchronized
    fun startManualRecording(): Boolean {
        if (wake == null || _manual.value != null) return false          // not running, or already recording
        val now = clock()
        val base = "ev80_raw_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val dir = File(sessionsDir, MANUAL_DIR)
        if (cmds.trySend(RawCmd.ManualStart(dir, base)).isFailure) return false
        _manual.value = ManualRecording(File(dir, "$base.log.gz"), File(dir, "$base.marks"), now)
        DebugLog.log("manual raw recording started: $base")
        return true
    }

    @Synchronized
    fun stopManualRecording() {
        val m = _manual.value ?: return
        cmds.trySend(RawCmd.ManualStop)
        _manual.value = null
        DebugLog.log("manual raw recording stopped: ${m.logFile.name}")
    }

    /** The owner's answer to [ProfileEvent.Ask], an Undo of [ProfileEvent.Switched], or a tap on another van. */
    fun chooseProfile(id: Long) = post(Ctl.Choose(id))

    /**
     * Runs until [nextSource] returns null. It is called first with [SourceResult.NONE], then after each source
     * run with how that run ended; the caller decides about retries and back-off.
     */
    suspend fun run(nextSource: suspend (SourceResult) -> CanSource?) {
        val bus = FrameBus(blocking = replayMode)
        val cap = if (replayMode) REPLAY_BUFFER else LIVE_BUFFER
        val rawSub = bus.subscribe("raw", cap)
        val decSub = bus.subscribe("decode", cap)
        val ticks = Channel<Long>(Channel.CONFLATED)
        wake = ticks
        // The consumers live in their own scope: cancelling run() (the user taps Disconnect) must not cancel them
        // before they have ended the open session and closed the raw log.
        val consumers = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val rawJob = consumers.launch(Dispatchers.IO) { rawConsumer(rawSub) }
        val decJob = consumers.launch { decodeConsumer(decSub, rawSub, ticks) }
        val evJob = consumers.launch { bus.events.collect { onSourceEvent(it) } }
        val tickJob = consumers.launch { while (isActive) { delay(1_000); ticks.trySend(clock()); cmds.trySend(RawCmd.Flush) } }
        try {
            var last = SourceResult.NONE
            while (true) {
                val src = nextSource(last) ?: break
                adapterName = src.info.name
                adapterKind = src.info.kind.name
                link = LinkStatus.CONNECTING
                lastRunConnected = false
                publishLink()
                bus.onFrame(RUN_START)      // in-band, so the decoder knows exactly where this connection's frames begin
                last = try {
                    src.run(bus)
                    SourceResult.ENDED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AdapterRefusedException) {
                    DebugLog.log("adapter refused: ${e.message}")
                    link = LinkStatus.REFUSED
                    publishLink()
                    SourceResult.REFUSED
                } catch (e: IOException) {
                    DebugLog.log("source failed: ${e.message}")
                    link = LinkStatus.LOST
                    publishLink()
                    SourceResult.FAILED
                } finally {
                    bus.onFrame(RUN_END)
                }
            }
        } finally {
            withContext(NonCancellable) {
                bus.close()
                decJob.join()           // the decode consumer closes the open session when its input ends
                cmds.close()
                rawJob.join()
                tickJob.cancel(); evJob.cancel(); consumers.cancel()
                wake = null
                _manual.value = null           // the raw consumer has closed it
                if (link != LinkStatus.REFUSED) link = LinkStatus.DISCONNECTED
                publishFinal()
            }
        }
    }

    private fun onSourceEvent(e: SourceEvent) {
        when (e) {
            is SourceEvent.ErrorLine -> errorLines.incrementAndGet()
            is SourceEvent.Stats -> { fps = e.framesPerSec; link = LinkStatus.CONNECTED; lastRunConnected = true }
        }
    }

    // ---- raw consumer -------------------------------------------------------------------------

    private suspend fun rawConsumer(sub: Subscription) {
        val preRoll = PreRollBuffer()
        var writer: RawLogWriter? = null
        var manual: RawLogWriter? = null
        var framesOpen = true
        var cmdsOpen = true
        var lastTs = 0L
        var pendingStop: Long? = null
        fun closeIfDue() {
            val p = pendingStop ?: return
            if (lastTs >= p || !framesOpen) { writer?.close(); writer = null; pendingStop = null }
        }
        try {
            while (framesOpen || cmdsOpen) {
                select<Unit> {
                    if (framesOpen) sub.frames.onReceiveCatching { r ->
                        val f = r.getOrNull()
                        if (f == null) framesOpen = false else if (f.id >= 0) { lastTs = f.timestamp; preRoll.add(f); writer?.write(f); manual?.write(f) }
                        closeIfDue()
                    }
                    if (cmdsOpen) cmds.onReceiveCatching { r ->
                        when (val c = r.getOrNull()) {
                            null -> cmdsOpen = false
                            is RawCmd.Start -> {
                                writer?.close()
                                pendingStop = null
                                writer = RawLogWriter(sessionsDir, c.baseName).also { w ->
                                    preRoll.drain().filter { it.timestamp >= c.fromMs }.forEach(w::write)
                                }
                            }
                            is RawCmd.Stop -> { pendingStop = c.afterTs; closeIfDue() }
                            RawCmd.Flush -> if (clock() - lastTs >= SILENCE_FLUSH_MS) { writer?.flush(); manual?.flush() }
                            is RawCmd.Mark -> { writer?.mark(c.tsMs, c.text); manual?.mark(c.tsMs, c.text) }
                            is RawCmd.ManualStart -> { manual?.close(); manual = RawLogWriter(c.dir, c.baseName) }
                            RawCmd.ManualStop -> { manual?.close(); manual = null }
                        }
                    }
                }
            }
        } finally {
            writer?.close()
            manual?.close()
        }
    }

    // ---- decode consumer ----------------------------------------------------------------------

    private suspend fun decodeConsumer(sub: Subscription, raw: Subscription, ticks: Channel<Long>) {
        val decoder = Decoder()
        val tracker = VanStateTracker()
        val detector = SessionDetector()
        val rawMonitor = RawMonitor()
        val latest = HashMap<String, Double>()
        var frames = 0L
        var lastTs = 0L
        var lastPublish = 0L
        var lastSample = 0L

        var openId: Long? = null
        var openType = SessionType.DRIVE
        var openStart = 0L
        var metrics: ChargeMetrics? = null
        var baseName: String? = null
        var framesAtStart = 0L
        var droppedAtStart = 0L
        var drive: DriveMetrics? = null
        var lastDriveSave = 0L
        val load = LoadChangeTracker()
        var power = PowerState.OFF
        var storedCells: Any? = null
        var lastCellsTs = 0L

        // van recognition, per connection: each source run, and frames back after a long gap with no session open
        var newRun = false
        var live = false                        // frames of a running connection are coming in
        var armTs: Long? = null
        var heldSession: Long? = null           // a session of the previous connection, still open across the reconnect
        var heldLastTs = 0L
        val sessionsThisArm = ArrayList<Long>()
        var vans: List<VanPrint> = emptyList()
        var decided = false
        var confirmed = false
        var firstEvidenceTs: Long? = null
        var seenOdo: Double? = null
        var seenCharge: Double? = null
        var lastSeenSave = 0L
        var event: ProfileEvent? = null

        suspend fun apply(events: List<SessionEvent>) {
            for (e in events) when (e) {
                is SessionEvent.Started -> {
                    val id = repo.startSession(_profileId.value, e.type, e.startMs, adapterKind, adapterName)
                    openId = id; openType = e.type; openStart = e.startMs
                    sessionsThisArm += id
                    framesAtStart = frames; droppedAtStart = sub.dropped.get() + raw.dropped.get()
                    metrics = if (e.type.isChargeLike()) ChargeMetrics() else null
                    drive = if (e.type == SessionType.DRIVE) DriveMetrics() else null
                    lastDriveSave = e.startMs
                    baseName = null
                    if (e.type != SessionType.DRIVE || fullCanLogging() == FullCanLogging.ALWAYS) {   // HV on: always
                        val name = "ev80_${sessionStartedAtMs.format(Date(e.startMs))}_${e.type.name.lowercase(Locale.US)}_$id"
                        baseName = name
                        cmds.send(RawCmd.Start(name, e.preRollFromMs))
                        // stored now, so the log stays reachable if the app is killed before the session ends
                        repo.setRawPaths(id, File(sessionsDir, "$name.log.gz").path, File(sessionsDir, "$name.marks").path)
                    }
                    DebugLog.log("session $id started: ${e.type}")
                }
                is SessionEvent.TypeChanged -> {
                    openId?.let { repo.updateType(it, e.type) }
                    // HV on has neither meter: a drive or charge starts its own from here
                    if (e.type == SessionType.DRIVE && drive == null) { drive = DriveMetrics(); lastDriveSave = e.atMs }
                    // standing with HV on is always logged; the drive that follows only if the owner logs drives too
                    if (e.type == SessionType.DRIVE && baseName != null && fullCanLogging() != FullCanLogging.ALWAYS) {
                        cmds.send(RawCmd.Stop(lastTs)); baseName = null
                    }
                    if (e.type.isChargeLike() && metrics == null) metrics = ChargeMetrics()
                    openType = e.type
                }
                is SessionEvent.Ended -> {
                    val id = openId ?: continue
                    val name = baseName
                    // by frame time, not wall time: after a tick-based end the raw file must not wait for the next frame
                    if (name != null) cmds.send(RawCmd.Stop(lastTs))
                    repo.endSession(
                        id, e.endMs, e.outcome, metrics?.chargedKwh,
                        framesTotal = frames - framesAtStart,
                        droppedFrames = sub.dropped.get() + raw.dropped.get() - droppedAtStart,
                    )
                    drive?.snapshot()?.let { d -> repo.setDriveTotals(id, d.km, d.kwh) }
                    DebugLog.log("session $id ended: ${e.outcome}")
                    openId = null; metrics = null; baseName = null; drive = null
                }
            }
        }

        fun publish(now: Long, force: Boolean = false) {
            if (!force && now - lastPublish < PUBLISH_EVERY_MS) return
            lastPublish = now
            if (monitorActive) _monitor.value = rawMonitor.rows(lastTs.takeIf { it > 0 } ?: now)
            else if (_monitor.value.isNotEmpty()) { _monitor.value = emptyList(); rawMonitor.clear() }
            val m = metrics
            _state.value = RecorderState(
                link = link, adapterName = adapterName, framesPerSec = fps,
                van = tracker.onTick(now), decoded = FreshValues.filter(latest, decoder.lastSeen, lastTs),
                cells = decoder.latestCells?.voltages, temps = decoder.latestTemps,
                session = openId?.let { SessionInfo(it, openType, openStart) },
                charge = if (m != null && m.powerKw > 0) ChargeSnapshot(m.powerKw, m.chargedKwh, m.elapsedMs, m.timeToFullMin()) else null,
                droppedByConsumer = mapOf("decode" to sub.dropped.get(), "raw" to raw.dropped.get()),
                errorLines = errorLines.get(), framesTotal = frames, socAppPercent = if (confirmed) soc.socPercent() else null,
                raw = HashMap(decoder.lastRaw),
                drive = drive?.snapshot(), msSinceLoadChange = load.msSinceChange(now),
                profileConfirmed = confirmed, profileEvent = event,
            )
        }

        /** Records into [to] from now; data of the live connection so far goes along (never a replay's, never an older connection's). */
        suspend fun moveTo(to: Long) {
            val from = _profileId.value
            if (to == from) return
            val since = armTs
            if (live && since != null && recognize) {
                // a session the previous connection left open belongs to the previous van: end it there
                if (heldSession != null && openId == heldSession) apply(detector.finish(heldLastTs))
                repo.moveConnectionData(sessionsThisArm.toList(), from, to, since)
            }
            _profileId.value = to
            DebugLog.log("van $from -> $to")
        }

        suspend fun arm(ts: Long) {
            armTs = ts; firstEvidenceTs = null; seenOdo = null; seenCharge = null; lastSeenSave = 0L
            event = null
            heldSession = openId; heldLastTs = lastTs; sessionsThisArm.clear()
            vans = if (recognize) repo.vans() else emptyList()
            decided = vans.size <= 1
            confirmed = decided
            if (confirmed) soc.onProfile(_profileId.value)
            publish(ts, force = true)
        }

        suspend fun decide(now: Long) {
            decided = true
            when (val r = VanRecognizer.recognize(vans, seenOdo, seenCharge)) {
                is Recognition.Match -> {
                    val from = _profileId.value
                    if (r.id != from) {
                        moveTo(r.id)
                        event = ProfileEvent.Switched(from, r.id, r.by, EVENT_SEQ.incrementAndGet())
                        lastSeenSave = now      // first fingerprint save a minute later: an Undo before then leaves no trace
                    }
                    confirmed = true
                    soc.onProfile(r.id)
                }
                is Recognition.Unclear -> event = ProfileEvent.Ask(r.candidates, EVENT_SEQ.incrementAndGet())
                Recognition.NoEvidence -> decided = false
            }
            DebugLog.log("van recognition: odo $seenOdo km, counter $seenCharge kWh -> ${event ?: "van ${_profileId.value}"}")
            publish(now, force = true)
        }

        suspend fun saveLastSeen(now: Long) {
            if (!recognize || !confirmed || (seenOdo == null && seenCharge == null)) return
            lastSeenSave = now
            repo.setLastSeen(_profileId.value, seenOdo, seenCharge, clock())
        }

        suspend fun onCtl(c: Ctl) {
            when (c) {
                is Ctl.Choose -> {
                    if (!recognize) return      // a replay records into the van it started on
                    val wrong = _profileId.value
                    val undo = (event as? ProfileEvent.Switched)?.let { it.to == wrong && it.from == c.profileId } == true
                    moveTo(c.profileId)
                    if (undo) vans.firstOrNull { it.id == wrong }?.let { repo.restoreFingerprint(it) }
                    decided = true; confirmed = true; event = null
                    soc.onProfile(c.profileId, revertCurrent = undo)
                    publish(lastTs, force = true)
                }
                is Ctl.MonitorBaseline -> rawMonitor.setBaseline()
                is Ctl.Mark -> {
                    // a mark is the "before" of whatever the owner does next; with the monitor off there is nothing to keep
                    if (monitorActive) rawMonitor.setBaseline()
                    val m = MarkEntity(profileId = _profileId.value, sessionId = openId, tsMs = c.tsMs, text = c.text,
                        photoPath = c.photoPath, audioPath = c.audioPath)
                    repo.addMark(m)
                    // laptop tools read the .marks file: name the photo and voice note there too
                    cmds.send(RawCmd.Mark(c.tsMs, m.line()))
                }
            }
        }

        suspend fun onTick(now: Long) {
            // While the adapter link is down, silence says nothing about the van: hold the session timers, so a
            // walk out of Bluetooth range doesn't end a charge. After the grace time the van is treated as gone.
            val linkDown = link != LinkStatus.CONNECTED && now - lastTs < LINK_LOSS_GRACE_MS
            // past the grace time with the link still down: the session is closed as "recording lost", not "ended"
            if (link != LinkStatus.CONNECTED && !linkDown) apply(detector.onLinkLost(lastTs))
            if (!linkDown) apply(detector.onState(tracker.onTick(now), now))
            publish(now, force = true)
        }

        var open = true
        while (open) {
            select<Unit> {
                sub.frames.onReceiveCatching { r ->
                    val f = r.getOrNull()
                    if (f == null) { open = false; return@onReceiveCatching }
                    // select prefers the first ready clause, and frames are nearly always ready: take owner input here too
                    while (true) onCtl(ctl.poll() ?: break)
                    if (f.id < 0) { if (f === RUN_START) newRun = true else live = false; return@onReceiveCatching }
                    if (newRun || armTs == null || (openId == null && f.timestamp - lastTs > REARM_GAP_MS)) arm(f.timestamp)
                    newRun = false; live = true
                    frames++; lastTs = f.timestamp
                    if (monitorActive) rawMonitor.onFrame(f.id, f.data, f.timestamp)
                    val decoded = decoder.decode(f)
                    if (decoded.isNotEmpty()) latest.putAll(decoded)
                    decoded["odo_km"]?.takeIf { it > 0 }?.let { seenOdo = it }
                    decoded["charge_counter"]?.takeIf { it > 0 }?.let { seenCharge = it }
                    if (!decided && (seenOdo != null || seenCharge != null)) {
                        val first = firstEvidenceTs ?: f.timestamp.also { firstEvidenceTs = it }
                        if ((seenOdo != null && seenCharge != null) || f.timestamp - first >= EVIDENCE_WAIT_MS) decide(f.timestamp)
                    }
                    if (confirmed && f.timestamp - lastSeenSave >= LAST_SEEN_EVERY_MS) saveLastSeen(f.timestamp)
                    feedDerived(f, decoded, latest, metrics, confirmed)
                    feedDrive(f, decoded, latest, drive, load)
                    val state = tracker.onFrame(f, decoded)
                    if (state.power != power) DebugLog.log("van state $power -> ${state.power}")
                    power = state.power
                    apply(detector.onState(state, f.timestamp))
                    val cells = decoder.latestCells
                    if (cells != null && cells !== storedCells && power != PowerState.OFF) {
                        val charging = power in CHARGING_STATES
                        if (f.timestamp - lastCellsTs >= if (charging) CELLS_CHARGING_MS else CELLS_OTHER_MS) {
                            storedCells = cells; lastCellsTs = f.timestamp
                            repo.addCellSnapshot(CellSnapshotEntity(_profileId.value, f.timestamp, CellBlob.pack(cells.voltages), charging))
                        }
                    }
                    val d = drive
                    val dId = openId
                    if (d != null && dId != null && f.timestamp - lastDriveSave >= DRIVE_SAVE_EVERY_MS) {
                        lastDriveSave = f.timestamp
                        d.snapshot().let { repo.setDriveTotals(dId, it.km, it.kwh) }
                    }
                    val id = openId
                    if (id != null && f.timestamp - lastSample >= SAMPLE_EVERY_MS) {
                        lastSample = f.timestamp
                        repo.addSample(sampleOf(id, f.timestamp, latest, confirmed))
                    }
                    publish(f.timestamp)
                }
                ticks.onReceive { now ->
                    while (true) onCtl(ctl.poll() ?: break)
                    if (lastTs != 0L && !replayMode) onTick(now)
                }
            }
        }
        apply(detector.finish(lastTs, linkLost = !replayMode && link != LinkStatus.CONNECTED))
        saveLastSeen(lastTs)
        publish(lastTs, force = true)
    }

    private fun feedDerived(f: CanFrame, decoded: Map<String, Double>, latest: Map<String, Double>, metrics: ChargeMetrics?,
                            socOn: Boolean) {
        if (f.id == 0x550) {
            val a = decoded["pack_a"] ?: return
            if (socOn) soc.onCurrent(f.timestamp, a.toFloat())
            val v = latest["pack_v"] ?: return
            metrics?.onSample(f.timestamp, v, a, latest["soc_bms"])
        } else if (f.id == 0x530) {
            val mx = decoded["cell_max_mv"] ?: return
            val mn = decoded["cell_min_mv"] ?: return
            if (socOn) soc.onCellExtremes(f.timestamp, mx.toInt(), mn.toInt(), (latest["pack_a"] ?: 0.0).toFloat(), latest["soc_bms"]?.toFloat())
        }
    }

    private fun feedDrive(f: CanFrame, decoded: Map<String, Double>, latest: Map<String, Double>, drive: DriveMetrics?, load: LoadChangeTracker) {
        if (f.id == 0x550) {
            val a = decoded["pack_a"] ?: return
            load.onCurrent(f.timestamp, a)
            val v = latest["pack_v"] ?: return
            drive?.onPack(f.timestamp, v, a)
        } else if (f.id == 0x380) {
            decoded["odo_km"]?.let { drive?.onOdometer(f.timestamp, it) }
        }
    }

    private fun sampleOf(sessionId: Long, ts: Long, v: Map<String, Double>, socOn: Boolean) = SampleEntity(
        sessionId = sessionId, tsMs = ts, packV = v["pack_v"], packA = v["pack_a"], socBms = v["soc_bms"],
        socApp = if (socOn) soc.socPercent()?.toDouble() else null, insulationKOhm = v["insulation_kohm"], tempAvg = v["temp_avg"],
        tempMin = v["temp_min"], tempMax = v["temp_max"], cellMinMv = v["cell_min_mv"], cellMaxMv = v["cell_max_mv"],
        energyKwh = v["energy_kwh"],
    )

    /** Link changes show at once, not only with the next frame or tick (there are none while connecting). */
    private fun publishLink() {
        _state.value = _state.value.copy(link = link, adapterName = adapterName)
    }

    private fun publishFinal() {
        _state.value = _state.value.copy(link = link, session = null, charge = null, framesPerSec = 0.0, profileEvent = null)
    }

    private companion object {
        const val LIVE_BUFFER = 65_536
        const val REPLAY_BUFFER = 4_096
        /** A tick flushes the raw log only when frames have stopped; while they flow, members end every few seconds by themselves. */
        const val SILENCE_FLUSH_MS = 5_000L
        const val MANUAL_DIR = "manual"
        const val PUBLISH_EVERY_MS = 250L
        const val SAMPLE_EVERY_MS = 1_000L
        const val LINK_LOSS_GRACE_MS = 5 * 60_000L
        /** Cell snapshots: one per complete set, at most every 2 s while charging, every 10 s otherwise (spec §7). */
        const val CELLS_CHARGING_MS = 2_000L
        const val CELLS_OTHER_MS = 10_000L
        val CHARGING_STATES = setOf(PowerState.CHARGING_AC, PowerState.CHARGING_DC, PowerState.CHARGE_COMPLETE)
        const val DRIVE_SAVE_EVERY_MS = 60_000L
        /** Frames back after this long with no session open: maybe another van (the adapter moved), recognise again. */
        const val REARM_GAP_MS = 120_000L
        /** After the first odometer or counter value, wait this long for the other one before deciding. */
        const val EVIDENCE_WAIT_MS = 3_000L
        const val LAST_SEEN_EVERY_MS = 60_000L
        /** App-wide, so the UI can tell a new event of a later connection from one it already showed. */
        val EVENT_SEQ = AtomicInteger((System.currentTimeMillis() / 1000 % 1_000_000_000).toInt())   // not 0 again after a restart
        /** Markers the source loop puts on the bus around each connection (never written to the raw log). */
        val RUN_START = CanFrame(-1, ByteArray(0), 0)
        val RUN_END = CanFrame(-2, ByteArray(0), 0)
    }
}

/** A running "record all CAN traffic" log (Experimental screen). */
data class ManualRecording(val logFile: File, val marksFile: File, val startMs: Long)
