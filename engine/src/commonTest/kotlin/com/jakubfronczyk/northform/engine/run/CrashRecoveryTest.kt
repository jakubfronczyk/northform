package com.jakubfronczyk.northform.engine.run

import com.jakubfronczyk.northform.core.EventKind
import com.jakubfronczyk.northform.core.HrSample
import com.jakubfronczyk.northform.core.Recording
import com.jakubfronczyk.northform.core.RecordingState
import com.jakubfronczyk.northform.core.ports.FlushBatch
import com.jakubfronczyk.northform.engine.store.InMemoryRecordingStore
import com.jakubfronczyk.northform.testing.RunHarness
import com.jakubfronczyk.northform.testing.at
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The store calls behind the R28 prompt: Save is idempotent, one mark, and ends at the last heartbeat (D30, D32). */
class CrashRecoveryTest {
    private val config = RunHarness.config
    private val store = InMemoryRecordingStore()
    private val recovery = CrashRecovery(store)

    /** A run created at 5 s, with HR until 60 s and a heartbeat at 62 s, then "the app died". */
    private suspend fun crashedRun(): UnfinishedRun {
        store.create(Recording(id = config.recordingId, type = config.type, state = RecordingState.Active, startUtc = at(5), tzOffset = config.tzOffset))
        store.flush(FlushBatch(config.recordingId, hr = (6..60).map { HrSample(at(it), 130) }, persistedAt = at(62)))
        return recovery.find(config.profile)!!
    }

    private fun save(run: UnfinishedRun) =
        CrashPrompt.Resolution.Save(crashMark(at(362)), endAt = run.facts.savedUntil)

    @Test
    fun nothing_is_found_when_the_store_holds_no_unfinished_recording() = runTest {
        assertNull(recovery.find(config.profile))
    }

    @Test
    fun find_reports_the_last_heartbeat_as_saved_until() = runTest {
        assertEquals(at(62), crashedRun().facts.savedUntil)
    }

    @Test
    fun save_marks_the_crash_once_stops_at_the_heartbeat_and_goes_to_computing() = runTest {
        val run = crashedRun()
        recovery.save(run, save(run))

        val stored = store.load(run.id)!!
        assertEquals(RecordingState.Computing, stored.recording.state)
        assertEquals(1, stored.events.count { it.kind == EventKind.CrashRecovered })
        assertEquals(at(62), stored.recording.endUtc, "D30: the run ends at the heartbeat, never at reopen")
    }

    @Test
    fun saving_again_after_a_finished_save_repeats_no_step() = runTest {
        val run = crashedRun()
        recovery.save(run, save(run))
        recovery.save(run, save(run))

        val stored = store.load(run.id)!!
        assertEquals(RecordingState.Computing, stored.recording.state)
        assertEquals(1, stored.events.count { it.kind == EventKind.CrashRecovered })
    }

    @Test
    fun a_save_that_died_after_the_stop_only_finishes_the_remaining_step() = runTest {
        val run = crashedRun()
        store.flush(FlushBatch(run.id, events = listOf(crashMark(at(62))), persistedAt = at(62)))
        store.stop(run.id, at(62)) // the first attempt got this far

        recovery.save(run, save(run))

        val stored = store.load(run.id)!!
        assertEquals(RecordingState.Computing, stored.recording.state)
        assertEquals(1, stored.events.count { it.kind == EventKind.CrashRecovered })
    }

    @Test
    fun saving_a_recording_that_is_gone_does_nothing() = runTest {
        val run = crashedRun()
        store.delete(run.id)
        recovery.save(run, save(run))
        assertNull(store.load(run.id))
    }

    @Test
    fun stored_state_is_read_now_not_as_it_was_at_boot() = runTest {
        val run = crashedRun()
        store.stop(run.id, at(62))
        assertEquals(RecordingState.Stopping, recovery.storedState(run))
    }
}
