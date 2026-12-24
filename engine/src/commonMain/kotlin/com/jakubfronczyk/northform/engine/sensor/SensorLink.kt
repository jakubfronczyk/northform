package com.jakubfronczyk.northform.engine.sensor

import com.jakubfronczyk.northform.core.DisconnectReason
import com.jakubfronczyk.northform.core.HrSample
import com.jakubfronczyk.northform.core.SensorId
import com.jakubfronczyk.northform.core.SensorState
import com.jakubfronczyk.northform.core.gatt.BatteryLevel
import com.jakubfronczyk.northform.core.gatt.DeviceInformation
import com.jakubfronczyk.northform.core.gatt.Gatt
import com.jakubfronczyk.northform.core.gatt.HeartRateMeasurement
import com.jakubfronczyk.northform.core.ports.BleEvent
import com.jakubfronczyk.northform.core.ports.GattUuid
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The sensor link state machine (D8): the brain behind the `BleCentral` hands. Pure — a function
 * from (state, input) to (state, commands); no coroutines, no clock reads, no platform. Ported from
 * the Swift build's Polar sensor with the radio decisions that used to live inside Polar's SDK
 * added: scan/connect, discovery, reconnect policy, backoff, restoration.
 *
 * Invariants:
 *  - HR-lost is NOT decided here: the run reducer sees sample gaps (5 s rule). This machine only
 *    says whether the link is up and forwards every non-zero sample.
 *  - Bluetooth off is not a drop (reported as [SensorState.BluetoothOff], no reconnect attempt;
 *    PowerOn re-arms).
 *  - A final disconnect while still wanted ⇒ re-issue connect immediately (an iOS pending connect
 *    waits for the peripheral); a failed connect ⇒ backoff 2·4·8·16·30 s.
 *  - Connected but not ready after [discoveryTimeout] (discovery failed or came back without the heart-rate
 *    characteristic) ⇒ cancel the connection; the final disconnect that follows reconnects it like any drop.
 */
object SensorLink {

    val connectTimeout: Duration = 15.seconds
    /** A connected sensor that has not finished discovery by now is cancelled and reconnected like any other drop. */
    val discoveryTimeout: Duration = 10.seconds
    val backoffSteps: List<Duration> = listOf(2, 4, 8, 16, 30).map { it.seconds }
    val batteryPoll: Duration = 300.seconds
    /** SU3/E16: older firmware records nothing without the phone; live runs still work. */
    const val minimumFirmware = "2.1.0"

    data class State(
        val wanted: SensorId? = null,
        /**
         * The sensor the user chose (SU3, D52: one paired sensor). Set by `Connect`, kept through
         * `Disconnect`, drops and a connect timeout; cleared only by `Forget`. The app seeds it from
         * what it stored, persists every change of it and reconnects it at launch.
         */
        val paired: SensorId? = null,
        /** Advertised names ("Polar Sense ABC123"): seeded with the stored pairing's, then every one seen. */
        val knownNames: Map<SensorId, String> = emptyMap(),
        val connected: SensorId? = null,
        val ready: Boolean = false,
        /** When the connected sensor started discovery; null once it is ready or the link dropped. Drives [discoveryTimeout]. */
        val discoveringSince: Instant? = null,
        val powered: Boolean = true,
        /** Raw platform state code, diagnostics only (CoreBluetooth: 5 = poweredOn). null until the first callback. */
        val centralState: Int? = null,
        /** True only after the platform reported poweredOn; scanning before that is an API misuse CoreBluetooth ignores. */
        val centralReady: Boolean = false,
        /** The UI asked to search; honoured as soon as the central is ready. */
        val scanWanted: Boolean = false,
        val scanning: Boolean = false,
        val battery: Int? = null,
        val batteryNotifies: Boolean = false,
        val firmware: String? = null,
        val listeners: Int = 0,
        val hrNotifying: Boolean = false,
        /** Index into [backoffSteps]; reset on connect. */
        val attempt: Int = 0,
        val connectRequestedAt: Instant? = null,
        val lastBatteryReadAt: Instant? = null,
        val reported: SensorState = SensorState.Disconnected(DisconnectReason.User),
    )

    sealed interface Input {
        data class Ble(val event: BleEvent, val at: Instant) : Input
        data class Connect(val id: SensorId, val at: Instant) : Input
        data class Disconnect(val at: Instant) : Input
        /** SU3 "forget": disconnect and stop remembering the sensor. */
        data class Forget(val at: Instant) : Input
        /** `search()` collectors came (on) or went (off). Scanning starts only once the central is powered on. */
        data class Search(val on: Boolean, val at: Instant) : Input
        /** Collectors of `heartRate()` came or went. */
        data class Listeners(val count: Int, val at: Instant) : Input
        /** A 1 Hz heartbeat; drives the connect timeout, backoff and battery polling. */
        data class Tick(val at: Instant) : Input
    }

    sealed interface Command {
        data class Scan(val services: List<GattUuid>) : Command
        data object StopScan : Command
        data class Connect(val id: SensorId) : Command
        data class CancelConnect(val id: SensorId) : Command
        data class Discover(val id: SensorId, val services: List<GattUuid>) : Command
        data class SetNotify(val id: SensorId, val characteristic: GattUuid, val on: Boolean) : Command
        data class Read(val id: SensorId, val characteristic: GattUuid) : Command
        data class Report(val state: SensorState, val at: Instant) : Command
        data class Emit(val sample: HrSample) : Command
        data class Discovered(val id: SensorId, val name: String?, val rssi: Int) : Command
        /** The connect attempt timed out (15 s); `connect()` callers throw. */
        data class ConnectTimedOut(val id: SensorId) : Command
        data object Unauthorized : Command
    }

    /**
     * E16: `true` when `version` sorts below [minimumFirmware] numerically ("2.0.4" < "2.1.0", "2.10.0" ≥).
     * A version that does not parse (empty, text) is not called old: no warning on unknown.
     */
    fun firmwareTooOld(version: String): Boolean {
        val parsed = version.trim().split('.').map { it.toIntOrNull() ?: return false }
        if (parsed.isEmpty()) return false
        val min = minimumFirmware.split('.').map { it.toInt() }
        for (i in 0 until maxOf(parsed.size, min.size)) {
            val a = parsed.getOrElse(i) { 0 }
            val b = min.getOrElse(i) { 0 }
            if (a != b) return a < b
        }
        return false
    }

    /** SU3: Polar only. The advertised name carries the model ("Polar Sense ABC123", "Polar H10 …"). */
    fun isPolar(name: String?): Boolean = name?.trimStart()?.startsWith("Polar", ignoreCase = true) == true

    data class Result(val state: State, val commands: List<Command>)

    fun reduce(s: State, input: Input): Result = when (input) {
        is Input.Connect -> connect(s, input.id, input.at)
        is Input.Disconnect -> disconnect(s, input.at)
        is Input.Forget -> forget(s, input.at)
        is Input.Search -> search(s, input.on)
        is Input.Listeners -> reconcileNotify(s.copy(listeners = input.count))
        is Input.Tick -> tick(s, input.at)
        is Input.Ble -> ble(s, input.event, input.at)
    }

    // ── user intents ────────────────────────────────────────────────────────────────────────

    private fun connect(s: State, id: SensorId, at: Instant): Result {
        if (s.connected == id) return Result(s, emptyList())
        val next = s.copy(wanted = id, paired = id, attempt = 0, connectRequestedAt = at)
        // Paired at the moment of choosing, so a first connect that times out still leaves the
        // sensor paired (the link keeps trying; the next launch reconnects it).
        val cmds = buildList {
            if (s.powered) add(report(SensorState.Connecting, at))
            // The transport decides scan-vs-direct: `isKnown` is answered by the adapter when it
            // executes Connect (iOS: retrievePeripherals(withIdentifiers:) → connect; else scan).
            add(Command.Connect(id))
        }
        return Result(next.reported(cmds), cmds)
    }

    private fun disconnect(s: State, at: Instant): Result {
        val id = s.wanted ?: s.connected ?: return Result(s, emptyList())
        val cmds = listOf(
            Command.StopScan,
            Command.CancelConnect(id),
            report(SensorState.Disconnected(DisconnectReason.User), at),
        )
        val reset = State(
            paired = s.paired, knownNames = s.knownNames, powered = s.powered, centralState = s.centralState, centralReady = s.centralReady,
            scanWanted = s.scanWanted, scanning = false, listeners = s.listeners,
        )
        return Result(reset.reported(cmds), cmds)
    }

    /** Forget = disconnect (if linked) + drop the pairing, also when nothing was linked. */
    private fun forget(s: State, at: Instant): Result {
        val (afterDisconnect, cmds) = disconnect(s, at)
        return Result(afterDisconnect.copy(paired = null), cmds)
    }

    /** Scan exactly when someone wants it AND the central is powered on; otherwise remember the wish. */
    private fun search(s: State, on: Boolean): Result {
        val next = s.copy(scanWanted = on)
        return when {
            on && s.centralReady && !s.scanning -> Result(next.copy(scanning = true), listOf(Command.Scan(listOf(Gatt.heartRateService))))
            !on && s.scanning -> Result(next.copy(scanning = false), listOf(Command.StopScan))
            else -> Result(next, emptyList())
        }
    }

    // ── radio events ────────────────────────────────────────────────────────────────────────

    private fun ble(s: State, e: BleEvent, at: Instant): Result = when (e) {
        is BleEvent.CentralState -> Result(s.copy(centralState = e.code), emptyList())
        BleEvent.PowerOn -> {
            val next = s.copy(powered = true, centralReady = true)
            val cmds = buildList {
                when {
                    s.connected != null -> add(report(SensorState.Connected(s.battery), at))
                    s.wanted != null -> { add(report(SensorState.Connecting, at)); add(Command.Connect(s.wanted)) }
                    else -> add(report(SensorState.Disconnected(DisconnectReason.User), at))
                }
                // A search asked for before the radio was ready starts now.
                if (s.scanWanted && !s.scanning) add(Command.Scan(listOf(Gatt.heartRateService)))
            }
            val rearmed = if (s.connected == null && s.wanted != null) next.copy(attempt = 0, connectRequestedAt = at) else next
            Result(rearmed.copy(scanning = s.scanning || s.scanWanted).reported(cmds), cmds)
        }
        BleEvent.PowerOff -> {
            val cmds = listOf(report(SensorState.BluetoothOff, at))
            Result(s.dropped().copy(powered = false, centralReady = false, scanning = false).reported(cmds), cmds)
        }
        BleEvent.Unauthorized -> {
            val cmds = listOf(report(SensorState.Unauthorized, at), Command.Unauthorized)
            Result(s.dropped().copy(centralReady = false, scanning = false).reported(cmds), cmds)
        }
        is BleEvent.Restored -> {
            // D9 step 4: adopt the peripheral iOS handed back; do NOT turn HR on until a listener appears.
            val p = e.peripherals.firstOrNull()
            if (p == null || s.wanted != null) Result(s, emptyList())
            else {
                val next = s.named(p.id, p.name).copy(wanted = p.id, connected = p.id.takeIf { p.connected }, discoveringSince = at.takeIf { p.connected }, connectRequestedAt = at)
                val cmds = if (p.connected) listOf(report(SensorState.Connecting, at), Command.Discover(p.id, Gatt.servicesUsed))
                           else listOf(report(SensorState.Connecting, at), Command.Connect(p.id))
                Result(next.reported(cmds), cmds)
            }
        }
        is BleEvent.Discovered ->
            // Polar-only scan (SU3): the 0x180D filter is the radio's, the name prefix is ours. The sensor
            // we want or already paired always passes (its advert may carry no name on some stacks).
            if (isPolar(e.name) || e.id == s.wanted || e.id == s.paired) Result(s.named(e.id, e.name), listOf(Command.Discovered(e.id, e.name, e.rssi)))
            else Result(s, emptyList())
        is BleEvent.Connected -> {
            if (e.id != s.wanted) Result(s, emptyList())
            else Result(
                s.copy(connected = e.id, attempt = 0, connectRequestedAt = null, ready = false, discoveringSince = at, scanning = false),
                listOf(Command.StopScan, Command.Discover(e.id, Gatt.servicesUsed)),
            )
        }
        is BleEvent.FailedToConnect -> {
            if (e.id != s.wanted) Result(s, emptyList())
            else Result(s.copy(attempt = minOf(s.attempt + 1, backoffSteps.size), connectRequestedAt = at), emptyList())
            // The retry fires from `tick` once backoffSteps[attempt] has elapsed since connectRequestedAt.
        }
        is BleEvent.Disconnected -> {
            if (e.id != s.connected && e.id != s.wanted) Result(s, emptyList())
            else {
                val lost = s.wanted == e.id
                val cmds = buildList {
                    if (s.powered) add(report(if (lost) SensorState.Disconnected(DisconnectReason.Lost) else SensorState.Disconnected(DisconnectReason.User), at))
                    if (lost && s.powered) {
                        add(report(SensorState.Connecting, at))
                        // isReconnecting = true → the system re-links (CBConnectPeripheralOptionEnableAutoReconnect).
                        // false → a final disconnect: re-issue a pending connect ourselves.
                        if (!e.isReconnecting) add(Command.Connect(e.id))
                    }
                }
                Result(s.dropped().copy(connectRequestedAt = at).reported(cmds), cmds)
            }
        }
        is BleEvent.Ready -> {
            // A Ready without the heart-rate characteristic (a failed or partial discovery) is not ready: the
            // discovery timeout cancels and retries it, instead of reporting Connected with no heart rate behind it.
            if (e.id != s.connected || e.characteristics.none { it.uuid == Gatt.heartRateMeasurement }) Result(s, emptyList())
            else {
                val battNotify = e.characteristics.any { it.uuid == Gatt.batteryLevel && it.notify }
                val next = s.copy(ready = true, discoveringSince = null, batteryNotifies = battNotify, lastBatteryReadAt = at)
                val cmds = buildList {
                    add(Command.Read(e.id, Gatt.batteryLevel))
                    add(Command.Read(e.id, Gatt.firmwareRevision))
                    if (battNotify) add(Command.SetNotify(e.id, Gatt.batteryLevel, true))
                    add(report(SensorState.Connected(s.battery), at))
                }
                reconcileNotify(next.reported(cmds), cmds)
            }
        }
        is BleEvent.Value -> value(s, e, at)
        is BleEvent.ReadFailed -> Result(s, emptyList())
    }

    private fun value(s: State, e: BleEvent.Value, at: Instant): Result = when {
        e.id != s.connected -> Result(s, emptyList())
        e.characteristic == Gatt.heartRateMeasurement -> {
            val m = HeartRateMeasurement.parse(e.bytes)
            // 0 = "no reading" on Polar devices; <30/>230 is the run reducer's rule (D119), not ours.
            if (m == null || m.bpm == 0) Result(s, emptyList())
            else Result(s, listOf(Command.Emit(HrSample(at, m.bpm))))
        }
        e.characteristic == Gatt.batteryLevel -> {
            val level = BatteryLevel.parse(e.bytes)
            if (level == null || level == s.battery) Result(s.copy(lastBatteryReadAt = at), emptyList())
            else {
                val cmds = listOf(report(SensorState.Connected(level), at))
                Result(s.copy(battery = level, lastBatteryReadAt = at).reported(cmds), cmds)
            }
        }
        e.characteristic == Gatt.firmwareRevision -> Result(s.copy(firmware = DeviceInformation.parseString(e.bytes)), emptyList())
        else -> Result(s, emptyList())
    }

    // ── time ────────────────────────────────────────────────────────────────────────────────

    private fun tick(s: State, at: Instant): Result {
        val wanted = s.wanted ?: return Result(s, emptyList())
        val cmds = mutableListOf<Command>()
        var next = s
        if (s.connected == null && s.powered) {
            val since = s.connectRequestedAt?.let { at - it }
            if (since != null) {
                // First attempt: the 15 s connect timeout surfaces to `connect()` callers. The link keeps trying.
                if (s.attempt == 0 && since >= connectTimeout) {
                    cmds += Command.ConnectTimedOut(wanted)
                    next = next.copy(connectRequestedAt = at, attempt = 1)
                } else if (s.attempt > 0 && since >= backoffSteps[minOf(s.attempt, backoffSteps.size) - 1]) {
                    cmds += Command.Connect(wanted)
                    next = next.copy(connectRequestedAt = at)
                }
            }
        }
        val discovering = s.discoveringSince
        if (s.connected != null && !s.ready && discovering != null && at - discovering >= discoveryTimeout) {
            // Discovery never finished (a failed or partial one). Cancelling comes back as a final disconnect of a
            // wanted sensor, which the drop path above already turns into a reconnect; re-armed in case it does not.
            cmds += Command.CancelConnect(s.connected)
            next = next.copy(discoveringSince = at)
        }
        if (s.connected != null && s.ready && !s.batteryNotifies) {
            val last = s.lastBatteryReadAt
            if (last == null || at - last >= batteryPoll) {
                cmds += Command.Read(s.connected, Gatt.batteryLevel)
                next = next.copy(lastBatteryReadAt = at)
            }
        }
        return Result(next, cmds)
    }

    // ── helpers ─────────────────────────────────────────────────────────────────────────────

    /** HR notify runs exactly when someone listens and the link is ready (the Swift `reconcileStreaming`). */
    private fun reconcileNotify(s: State, prefix: List<Command> = emptyList()): Result {
        val id = s.connected
        val shouldRun = s.listeners > 0 && id != null && s.ready
        return when {
            shouldRun && !s.hrNotifying && id != null ->
                Result(s.copy(hrNotifying = true), prefix + Command.SetNotify(id, Gatt.heartRateMeasurement, true))
            !shouldRun && s.hrNotifying && id != null ->
                Result(s.copy(hrNotifying = false), prefix + Command.SetNotify(id, Gatt.heartRateMeasurement, false))
            else -> Result(s, prefix)
        }
    }

    private fun State.dropped() = copy(connected = null, ready = false, discoveringSince = null, hrNotifying = false, batteryNotifies = false)

    private fun State.named(id: SensorId, name: String?) = if (name == null) this else copy(knownNames = knownNames + (id to name))

    private fun report(state: SensorState, at: Instant) = Command.Report(state, at)

    /** Remember the last reported state so repeats can be collapsed by the sensor (D100: same state twice = one change). */
    private fun State.reported(cmds: List<Command>): State =
        cmds.filterIsInstance<Command.Report>().lastOrNull()?.let { copy(reported = it.state) } ?: this
}
