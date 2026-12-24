package com.jakubfronczyk.northform.engine.sensor

import com.jakubfronczyk.northform.core.DisconnectReason
import com.jakubfronczyk.northform.core.SensorId
import com.jakubfronczyk.northform.core.SensorState
import com.jakubfronczyk.northform.core.gatt.Gatt
import com.jakubfronczyk.northform.core.ports.BleEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Scripted inputs → expected commands. Pure, runs on the JVM; this is where the reconnect policy is proven. */
class SensorLinkTest {
    private val t0 = Instant.fromEpochSeconds(1_800_000_000)
    private val sensor = SensorId("3F2504E0-4F89-11D3-9A0C-0305E82C3301")
    private val ready = BleEvent.Ready(sensor, listOf(
        BleEvent.Characteristic(Gatt.heartRateService, Gatt.heartRateMeasurement, notify = true, read = false),
        BleEvent.Characteristic(Gatt.batteryService, Gatt.batteryLevel, notify = false, read = true),
    ))

    private fun run(vararg inputs: SensorLink.Input): Pair<SensorLink.State, List<SensorLink.Command>> {
        var s = SensorLink.State()
        val all = mutableListOf<SensorLink.Command>()
        for (i in inputs) { val r = SensorLink.reduce(s, i); s = r.state; all += r.commands }
        return s to all
    }

    @Test
    fun connect_reports_connecting_and_issues_connect() {
        val (s, c) = run(SensorLink.Input.Connect(sensor, t0))
        assertEquals(sensor, s.wanted)
        assertEquals(sensor, s.paired, "paired at the moment of choosing")
        assertEquals(listOf(SensorLink.Command.Report(SensorState.Connecting, t0), SensorLink.Command.Connect(sensor)), c)
    }

    @Test
    fun connected_then_ready_discovers_reads_battery_and_firmware_and_reports_connected() {
        val (s, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0 + 1.seconds),
            SensorLink.Input.Ble(ready, t0 + 2.seconds),
        )
        assertTrue(s.ready)
        assertTrue(SensorLink.Command.Discover(sensor, Gatt.servicesUsed) in c)
        assertTrue(SensorLink.Command.Read(sensor, Gatt.batteryLevel) in c)
        assertTrue(SensorLink.Command.Read(sensor, Gatt.firmwareRevision) in c)
        assertTrue(SensorLink.Command.Report(SensorState.Connected(null), t0 + 2.seconds) in c)
        // No listener yet → HR notify stays off (restoration rule D9 step 4 relies on this too).
        assertTrue(c.none { it is SensorLink.Command.SetNotify && it.characteristic == Gatt.heartRateMeasurement })
    }

    @Test
    fun hr_notify_follows_listener_count() {
        val (_, on) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(ready, t0),
            SensorLink.Input.Listeners(1, t0),
        )
        assertTrue(SensorLink.Command.SetNotify(sensor, Gatt.heartRateMeasurement, true) in on)
        val (_, off) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(ready, t0),
            SensorLink.Input.Listeners(1, t0),
            SensorLink.Input.Listeners(0, t0),
        )
        assertTrue(SensorLink.Command.SetNotify(sensor, Gatt.heartRateMeasurement, false) in off)
    }

    @Test
    fun hr_value_emits_sample_and_drops_zero() {
        val base = arrayOf(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(ready, t0),
        )
        val (_, c) = run(*base, SensorLink.Input.Ble(BleEvent.Value(sensor, Gatt.heartRateMeasurement, byteArrayOf(0x00, 72)), t0 + 3.seconds))
        assertTrue(c.any { it is SensorLink.Command.Emit && it.sample.bpm == 72 && it.sample.t == t0 + 3.seconds })
        val (_, zero) = run(*base, SensorLink.Input.Ble(BleEvent.Value(sensor, Gatt.heartRateMeasurement, byteArrayOf(0x00, 0)), t0))
        assertTrue(zero.none { it is SensorLink.Command.Emit })
    }

    @Test
    fun drop_with_system_reconnect_reports_lost_then_connecting_and_does_not_reconnect_itself() {
        val (s, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(BleEvent.Disconnected(sensor, isReconnecting = true, message = null), t0 + 60.seconds),
        )
        val reports = c.filterIsInstance<SensorLink.Command.Report>().map { it.state }
        assertEquals(listOf(SensorState.Connecting, SensorState.Disconnected(DisconnectReason.Lost), SensorState.Connecting), reports)
        assertEquals(1, c.count { it is SensorLink.Command.Connect }) // only the original connect
        assertEquals(null, s.connected)
    }

    @Test
    fun final_disconnect_reissues_a_pending_connect() {
        val (_, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(BleEvent.Disconnected(sensor, isReconnecting = false, message = null), t0 + 60.seconds),
        )
        assertEquals(2, c.count { it is SensorLink.Command.Connect })
    }

    @Test
    fun failed_connect_backs_off_2_4_8_16_30_seconds() {
        var s = SensorLink.State()
        var t = t0
        var cmds: List<SensorLink.Command>
        SensorLink.reduce(s, SensorLink.Input.Connect(sensor, t)).also { s = it.state }
        val gaps = mutableListOf<Long>()
        repeat(5) {
            SensorLink.reduce(s, SensorLink.Input.Ble(BleEvent.FailedToConnect(sensor, null), t)).also { s = it.state }
            val failedAt = t
            do {
                t += 1.seconds
                val r = SensorLink.reduce(s, SensorLink.Input.Tick(t)); s = r.state; cmds = r.commands
            } while (cmds.none { it is SensorLink.Command.Connect })
            gaps += (t - failedAt).inWholeSeconds
        }
        assertEquals(listOf(2L, 4L, 8L, 16L, 30L), gaps)
    }

    @Test
    fun connect_timeout_after_15s_surfaces_but_link_keeps_wanting() {
        val (s, c) = run(SensorLink.Input.Connect(sensor, t0), SensorLink.Input.Tick(t0 + 15.seconds))
        assertTrue(SensorLink.Command.ConnectTimedOut(sensor) in c)
        assertEquals(sensor, s.wanted)
    }

    @Test
    fun bluetooth_off_is_not_a_drop_and_power_on_reconnects() {
        val (_, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(BleEvent.PowerOff, t0 + 10.seconds),
            SensorLink.Input.Ble(BleEvent.PowerOn, t0 + 20.seconds),
        )
        val reports = c.filterIsInstance<SensorLink.Command.Report>().map { it.state }
        assertTrue(SensorState.BluetoothOff in reports)
        assertTrue(reports.none { it == SensorState.Disconnected(DisconnectReason.Lost) })
        assertEquals(2, c.count { it is SensorLink.Command.Connect })
    }

    @Test
    fun restored_peripheral_is_adopted_without_turning_hr_on() {
        val (s, c) = run(
            SensorLink.Input.Ble(BleEvent.Restored(listOf(BleEvent.RestoredPeripheral(sensor, "Polar Sense ABC", connected = true))), t0),
            SensorLink.Input.Ble(ready, t0 + 1.seconds),
        )
        assertEquals(sensor, s.wanted)
        assertEquals(sensor, s.connected)
        assertTrue(SensorLink.Command.Discover(sensor, Gatt.servicesUsed) in c)
        assertTrue(c.none { it is SensorLink.Command.SetNotify && it.characteristic == Gatt.heartRateMeasurement })
    }

    @Test
    fun search_waits_for_powered_on_then_scans_hrs_and_stops_when_released() {
        // Asked before the radio reported poweredOn: no scan yet (CoreBluetooth would ignore it as API misuse).
        val (waiting, c1) = run(SensorLink.Input.Search(on = true, at = t0))
        assertTrue(waiting.scanWanted)
        assertTrue(c1.none { it is SensorLink.Command.Scan })
        // poweredOn arrives → scan starts with the HRS filter.
        val (scanning, c2) = run(SensorLink.Input.Search(on = true, at = t0), SensorLink.Input.Ble(BleEvent.PowerOn, t0 + 1.seconds))
        assertTrue(scanning.scanning)
        assertTrue(SensorLink.Command.Scan(listOf(Gatt.heartRateService)) in c2)
        // Collector leaves → stop.
        val (_, c3) = run(
            SensorLink.Input.Search(on = true, at = t0),
            SensorLink.Input.Ble(BleEvent.PowerOn, t0),
            SensorLink.Input.Search(on = false, at = t0 + 2.seconds),
        )
        assertEquals(1, c3.count { it == SensorLink.Command.StopScan })
        // Connecting stops the scan too.
        val (afterConnect, _) = run(
            SensorLink.Input.Ble(BleEvent.PowerOn, t0),
            SensorLink.Input.Search(on = true, at = t0),
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0 + 1.seconds),
        )
        assertEquals(false, afterConnect.scanning)
    }

    @Test
    fun raw_central_state_is_recorded_without_any_command() {
        val (s, c) = run(SensorLink.Input.Ble(BleEvent.CentralState(2), t0))
        assertEquals(2, s.centralState)
        assertTrue(c.isEmpty())
    }

    @Test
    fun battery_without_notify_is_polled_every_5_minutes() {
        val (_, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Ble(ready, t0),
            SensorLink.Input.Tick(t0 + 299.seconds),
            SensorLink.Input.Tick(t0 + 300.seconds),
        )
        assertEquals(2, c.count { it == SensorLink.Command.Read(sensor, Gatt.batteryLevel) }) // on ready + at 300 s
    }

    // ── SU3 pairing rules (adapters/01) ──────────────────────────────────────────────────────

    private val stranger = SensorId("9B2E0B20-7E0A-4C5B-8A2E-0D3B2C4F5A61")

    @Test
    fun connect_remembers_the_sensor_once_and_the_pairing_survives_disconnect() {
        val (s, c) = run(
            SensorLink.Input.Ble(BleEvent.Discovered(sensor, "Polar Sense ABC123", -60), t0),
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Disconnect(t0 + 5.seconds),
            SensorLink.Input.Connect(sensor, t0 + 6.seconds),
        )
        assertEquals(sensor, s.paired)
        assertEquals("Polar Sense ABC123", s.knownNames[sensor], "with the advertised name, kept through the disconnect")
    }

    @Test
    fun a_connect_that_times_out_still_leaves_the_sensor_paired() {
        val (s, c) = run(
            SensorLink.Input.Ble(BleEvent.PowerOn, t0),
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Tick(t0 + SensorLink.connectTimeout),
        )
        assertTrue(SensorLink.Command.ConnectTimedOut(sensor) in c)
        assertEquals(sensor, s.paired)
        assertEquals(sensor, s.wanted, "the link keeps trying")
    }

    @Test
    fun forget_disconnects_and_drops_the_pairing() {
        val (s, c) = run(
            SensorLink.Input.Connect(sensor, t0),
            SensorLink.Input.Ble(BleEvent.Connected(sensor), t0),
            SensorLink.Input.Forget(t0 + 5.seconds),
        )
        assertNull(s.paired)
        assertNull(s.wanted)
        assertEquals(listOf(SensorLink.Command.CancelConnect(sensor), SensorLink.Command.Report(SensorState.Disconnected(DisconnectReason.User), t0 + 5.seconds)), c.takeLast(2))
    }

    @Test
    fun only_polar_adverts_are_discovered_unless_the_sensor_is_the_wanted_one() {
        val (_, c) = run(
            SensorLink.Input.Ble(BleEvent.Discovered(stranger, "Garmin HRM", -60), t0),
            SensorLink.Input.Ble(BleEvent.Discovered(stranger, null, -60), t0),
            SensorLink.Input.Ble(BleEvent.Discovered(sensor, "Polar Sense ABC123", -62), t0),
        )
        assertEquals(listOf(SensorLink.Command.Discovered(sensor, "Polar Sense ABC123", -62)), c)
        val (_, wanted) = run(
            SensorLink.Input.Connect(stranger, t0),
            SensorLink.Input.Ble(BleEvent.Discovered(stranger, null, -60), t0),
        )
        assertTrue(SensorLink.Command.Discovered(stranger, null, -60) in wanted, "the id we asked for passes without a name: $wanted")
    }

    @Test
    fun firmware_below_2_1_0_is_too_old() {
        for (old in listOf("2.0.4", "1.9.9", "2.0", "2.0.99")) assertTrue(SensorLink.firmwareTooOld(old), old)
        for (ok in listOf("2.1.0", "2.1.1", "2.2.1", "2.10.0", "3.0.0", "", "beta", "2.x")) assertFalse(SensorLink.firmwareTooOld(ok), ok)
    }

    // ── discovery that never finishes ───────────────────────────────────────────────────────

    private val connectedNotReady = arrayOf(
        SensorLink.Input.Connect(sensor, t0),
        SensorLink.Input.Ble(BleEvent.Connected(sensor), t0 + 1.seconds),
    )

    @Test
    fun a_connected_sensor_whose_discovery_never_answers_is_cancelled_so_the_drop_path_reconnects() {
        val (s, _) = run(*connectedNotReady)
        val early = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 1.seconds + SensorLink.discoveryTimeout - 1.seconds))
        assertTrue(early.commands.isEmpty(), "not yet")
        val late = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 1.seconds + SensorLink.discoveryTimeout))
        assertEquals(listOf(SensorLink.Command.CancelConnect(sensor)), late.commands)
    }

    @Test
    fun the_cancel_comes_back_as_a_final_disconnect_and_the_link_reconnects_as_for_any_drop() {
        val (s, _) = run(*connectedNotReady)
        val timedOut = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 1.seconds + SensorLink.discoveryTimeout))
        val back = SensorLink.reduce(
            timedOut.state,
            SensorLink.Input.Ble(BleEvent.Disconnected(sensor, isReconnecting = false, message = null), t0 + 12.seconds),
        )
        assertTrue(SensorLink.Command.Connect(sensor) in back.commands)
        assertTrue(SensorLink.Command.Report(SensorState.Disconnected(DisconnectReason.Lost), t0 + 12.seconds) in back.commands)
    }

    @Test
    fun a_sensor_that_finishes_discovery_in_time_is_never_cancelled() {
        val (s, _) = run(*connectedNotReady, SensorLink.Input.Ble(ready, t0 + 3.seconds))
        val later = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 60.seconds))
        assertTrue(later.commands.none { it is SensorLink.Command.CancelConnect })
    }

    @Test
    fun a_ready_without_the_heart_rate_characteristic_does_not_count_as_ready() {
        val noHr = BleEvent.Ready(sensor, listOf(BleEvent.Characteristic(Gatt.batteryService, Gatt.batteryLevel, notify = false, read = true)))
        val (s, c) = run(*connectedNotReady, SensorLink.Input.Ble(noHr, t0 + 2.seconds))
        assertFalse(s.ready)
        assertTrue(c.none { it is SensorLink.Command.Report && it.state is SensorState.Connected })
        val late = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 1.seconds + SensorLink.discoveryTimeout))
        assertEquals(listOf(SensorLink.Command.CancelConnect(sensor)), late.commands, "so the discovery is tried again")
    }

    @Test
    fun the_timeout_repeats_if_the_cancel_is_not_answered() {
        val (s, _) = run(*connectedNotReady)
        val first = SensorLink.reduce(s, SensorLink.Input.Tick(t0 + 11.seconds))
        val soon = SensorLink.reduce(first.state, SensorLink.Input.Tick(t0 + 12.seconds))
        assertTrue(soon.commands.isEmpty(), "one cancel per timeout, not one per tick")
        val again = SensorLink.reduce(first.state, SensorLink.Input.Tick(t0 + 11.seconds + SensorLink.discoveryTimeout))
        assertEquals(listOf(SensorLink.Command.CancelConnect(sensor)), again.commands)
    }
}
