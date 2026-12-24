package com.jakubfronczyk.northform.ui.run

import com.jakubfronczyk.northform.core.RecordingType
import com.jakubfronczyk.northform.engine.run.RunPhase
import com.jakubfronczyk.northform.engine.run.RunSnapshot
import com.jakubfronczyk.northform.ui.SetupPermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Gate artboard's states over the engine/01 readiness fields (R24, E1, E13), option A: Start is
 * enabled only with HR ✓ and GPS ✓, otherwise the label says what is missing and "Start anyway" shows.
 */
class GateModelTest {

    /** The initial snapshot: nothing seen yet (`StartGateTest.indoors_nothing_is_ready`). */
    private val nothingYet = RunSnapshot(RunPhase.Gate, hrLost = true, gpsLost = true)
    private val hrOnly = nothingYet.copy(hrLost = false, hrNow = 74)
    private val gpsOnly = nothingYet.copy(gpsLost = false)
    private val ready = nothingYet.copy(hrLost = false, hrNow = 74, gpsLost = false)

    @Test
    fun waiting_for_gps_with_heart_rate_ready_is_the_artboard_default() {
        val m = GateModel.from(hrOnly)
        assertEquals("Getting ready", m.title)
        assertEquals("Waiting for GPS. Heart rate is ready.", m.subtitle)
        assertEquals(GateModel.HrRow.Ready("74", "Reading from sensor"), m.hr)
        assertFalse(m.gpsReady)
        assertEquals("GPS · finding signal…", m.gpsTitle)
        assertEquals("0 of 3 fixes", m.fixLabel)
        assertEquals("Start · waiting for GPS", m.startLabel)
        assertFalse(m.startEnabled)
        assertTrue(m.showStartAnyway)
        assertNull(m.battery, "no sensor info: the battery row is hidden")
        assertNull(m.warning)
    }

    @Test
    fun gps_ready_but_no_heart_rate_waits_for_the_sensor() {
        val m = GateModel.from(gpsOnly)
        assertEquals(GateModel.HrRow.Waiting, m.hr)
        assertEquals("Waiting for heart rate. GPS is ready.", m.subtitle)
        assertEquals("3 of 3 fixes", m.fixLabel)
        assertEquals("Start · waiting for heart rate", m.startLabel)
        assertFalse(m.startEnabled)
    }

    @Test
    fun nothing_seen_yet_waits_for_both() {
        val m = GateModel.from(nothingYet)
        assertEquals("Waiting for heart rate and GPS.", m.subtitle)
        assertFalse(m.startEnabled)
        assertTrue(m.showStartAnyway)
    }

    @Test
    fun ready_enables_start_and_hides_start_anyway() {
        val m = GateModel.from(ready, GateSensor(connected = true, batteryPercent = 82, paired = true))
        assertEquals("Ready to run", m.title)
        assertEquals("Heart rate and GPS are locked in", m.subtitle)
        assertEquals("GPS", m.gpsTitle)
        assertEquals("Start run", m.startLabel)
        assertTrue(m.startEnabled)
        assertFalse(m.showStartAnyway)
        assertEquals(GateModel.Battery(82, low = false), m.battery)
        assertNull(m.warning)
    }

    @Test
    fun no_sensor_is_a_normal_gps_only_start_not_a_hold() {
        val m = GateModel.from(ready.copy(hrLost = true, hrNow = null), GateSensor(connected = false, batteryPercent = null, paired = true))
        assertEquals("Ready to run", m.title)
        assertEquals("GPS is locked in. No heart-rate sensor, so this is a GPS only run.", m.subtitle)
        assertEquals(GateModel.HrRow.NoSensor(GateModel.SensorAction.Connect), m.hr)
        assertEquals("Start run · GPS only", m.startLabel)
        assertTrue(m.startEnabled)
        assertFalse(m.showStartAnyway)
        assertNull(m.battery)
    }

    @Test
    fun no_sensor_still_waits_for_gps() {
        val m = GateModel.from(ready.copy(hrLost = true, hrNow = null, gpsLost = true), GateSensor(connected = false, batteryPercent = null, paired = true))
        assertEquals("Waiting for GPS.", m.subtitle)
        assertFalse(m.startEnabled)
        assertTrue(m.showStartAnyway)
    }

    @Test
    fun nothing_paired_offers_pairing_not_a_connect_that_has_nothing_to_connect() {
        val m = GateModel.from(ready.copy(hrLost = true, hrNow = null), GateSensor(connected = false, batteryPercent = null, paired = false))
        assertEquals(GateModel.HrRow.NoSensor(GateModel.SensorAction.Pair), m.hr)
        assertEquals("Pair a sensor", GateModel.SensorAction.Pair.label)
        assertTrue(m.startEnabled, "a GPS only run is one tap away")
    }

    @Test
    fun low_battery_warns_below_20_percent_but_does_not_hold_start() {
        val m = GateModel.from(ready, GateSensor(connected = true, batteryPercent = 14, paired = true))
        assertEquals(GateModel.Battery(14, low = true), m.battery)
        assertEquals("Sensor battery 14 % · may not last the run", m.warning)
        assertEquals("GPS is locked in. Sensor battery is low.", m.subtitle)
        assertTrue(m.startEnabled, "E1 warns, it never blocks")
        assertNull(GateModel.from(ready, GateSensor(true, 20, paired = true)).warning, "20 % is not low")
    }

    @Test
    fun a_heart_rate_reading_without_a_number_is_a_dash() {
        assertEquals(GateModel.HrRow.Ready(NO_VALUE, "Reading from sensor"), GateModel.from(ready.copy(hrNow = null)).hr)
    }

    /** today-screen/04: a walk's gate says walk wherever the run's says run, chip included. */
    @Test
    fun a_walk_gate_uses_its_own_noun() {
        val walk = ready.copy(type = RecordingType.Walk)
        val m = GateModel.from(walk)
        assertEquals("Walk", m.typeLabel)
        assertEquals("Ready to walk", m.title)
        assertEquals("Start walk", m.startLabel)
        assertEquals("Start walk · GPS only", GateModel.from(walk, GateSensor(connected = false, batteryPercent = null, paired = true)).startLabel)
        assertEquals("Sensor battery 14 % · may not last the walk", GateModel.from(walk, GateSensor(connected = true, batteryPercent = 14, paired = true)).warning)
        assertEquals("Run", GateModel.from(ready).typeLabel)
    }

    /**
     * run-flow-ui/07: under the GPS row, why no fix can come when iOS says no; Open Settings only where the runner can
     * change it (denied), never for a restriction set by Screen Time or a profile. Asked / allowed / unknown: nothing.
     */
    @Test
    fun the_gps_row_says_why_location_is_off() {
        val denied = GateModel.from(nothingYet, location = SetupPermissions.Location.Denied).location
        assertEquals(GateModel.LocationReason("Location is off for this app. Turn it on in iOS Settings, then come back.", openSettings = true), denied)
        val restricted = GateModel.from(nothingYet, location = SetupPermissions.Location.Restricted).location
        assertEquals(GateModel.LocationReason("Location is restricted on this phone. Screen Time or a device profile blocks it.", openSettings = false), restricted)
        for (fine in listOf(SetupPermissions.Location.Allowed, SetupPermissions.Location.NotAsked, null)) {
            assertNull(GateModel.from(nothingYet, location = fine).location, "nothing to say when location is $fine")
        }
    }

    /** run-flow-ui/07 review: with location blocked the GPS row never says it is finding a signal or needs fixes. */
    @Test
    fun a_blocked_location_turns_the_gps_row_into_the_reason() {
        // (location, title, sub, waiting for fixes): the reason replaces "Needs 3 fixes…"; no spinner, no fix bars.
        val table = listOf(
            Triple(SetupPermissions.Location.Denied, "GPS · location off", "Location is off for this app. Turn it on in iOS Settings, then come back."),
            Triple(SetupPermissions.Location.Restricted, "GPS · location off", "Location is restricted on this phone. Screen Time or a device profile blocks it."),
        )
        for ((location, title, sub) in table) {
            val m = GateModel.from(hrOnly, location = location)
            assertEquals(title, m.gpsTitle, "title when $location")
            assertEquals(sub, m.gpsSub, "sub when $location")
            assertTrue(m.gpsBlocked)
            assertFalse(m.showsFixes, "no fix count while no fix can come")
        }
        val fine = GateModel.from(hrOnly, location = SetupPermissions.Location.Allowed)
        assertEquals("GPS · finding signal…", fine.gpsTitle)
        assertEquals("Needs 3 fixes within 20 m", fine.gpsSub)
        assertFalse(fine.gpsBlocked)
        assertTrue(fine.showsFixes)
    }

    @Test
    fun the_location_reason_holds_nothing_else() {
        // GPS still reads from the snapshot (option A): Start stays held and "Start anyway" stays the runner's call.
        val m = GateModel.from(hrOnly, location = SetupPermissions.Location.Denied)
        assertFalse(m.startEnabled)
        assertTrue(m.showStartAnyway)
        assertEquals("Start · waiting for GPS", m.startLabel)
    }

    /** visual-polish/03: the heart-rate line names the paired sensor; without a name it says "sensor". */
    @Test
    fun the_heart_rate_line_names_the_sensor() {
        assertEquals(GateModel.HrRow.Ready("74", "Reading from Verity Sense"), GateModel.from(ready, GateSensor(connected = true, batteryPercent = 82, paired = true, name = "Verity Sense")).hr)
        assertEquals(GateModel.HrRow.Ready("74", "Reading from sensor"), GateModel.from(ready, GateSensor(connected = true, batteryPercent = 82, paired = true)).hr)
        assertEquals(GateModel.HrRow.Ready("74", "Reading from sensor"), GateModel.from(ready).hr)
    }
}
