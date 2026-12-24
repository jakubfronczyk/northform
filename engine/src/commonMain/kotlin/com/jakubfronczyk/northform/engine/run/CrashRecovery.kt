package com.jakubfronczyk.northform.engine.run

import com.jakubfronczyk.northform.core.EventKind
import com.jakubfronczyk.northform.core.Profile
import com.jakubfronczyk.northform.core.RecordingId
import com.jakubfronczyk.northform.core.RecordingState
import com.jakubfronczyk.northform.core.ports.FlushBatch
import com.jakubfronczyk.northform.core.ports.RecordingData
import com.jakubfronczyk.northform.core.ports.RecordingStore

/**
 * A recording a crash left in `active`/`stopping`/`computing` (R28), as found at launch: its stored data,
 * the run rebuilt from it up to the last heartbeat, and the facts the prompt shows. Found and rebuilt
 * only: nothing runs until the user chooses (D9), and the rebuild is the same fold Continue starts from.
 */
class UnfinishedRun(val data: RecordingData, val rebuilt: RunState, val facts: CrashFacts) {
    val id: RecordingId get() = data.recording.id
}

/** Finds and settles the recording a crash left behind: the store calls behind the R28 prompt's answers. */
class CrashRecovery(private val store: RecordingStore) {

    /**
     * D9 step 4: `store.unfinished()`, then everything the prompt and a Continue need, read once.
     * [profile] is the current one: a resumed run computes with it (D33).
     */
    suspend fun find(profile: Profile): UnfinishedRun? {
        val recording = store.unfinished() ?: return null
        val data = store.load(recording.id) ?: return null
        // D24: the profile stored with the recording's metrics, else the current one. The port hands back no
        // metrics (`RecordingData` has none), so until a D# adds them the current profile is the one reachable branch.
        val config = RunConfig(recording.id, recording.type, profile, recording.tzOffset)
        val rebuilt = RunReducer.rebuild(config, data)
        val savedUntil = data.lastPersistedAt ?: recording.startUtc
        val snapshot = rebuilt.snapshot
        val facts = CrashFacts(
            state = recording.state, startedAt = recording.startUtc, tzOffset = recording.tzOffset,
            distance = snapshot.distance, totalTime = snapshot.totalTime,
            savedUntil = savedUntil,
        )
        return UnfinishedRun(data, rebuilt, facts)
    }

    /** The recording's state as the store holds it now — not as it was at boot. */
    suspend fun storedState(run: UnfinishedRun): RecordingState? = store.load(run.id)?.recording?.state

    /**
     * Save: the recording ends at [answer]'s `endAt` (`savedUntil`, D30: never at reopen) and goes to `computing`, where a
     * normally closed run sits too; the summary path picks it up from there. Each attempt re-reads the
     * stored data and does only the steps left, so a retry after a half-done Save never repeats a step.
     *
     * D32: while still `active`, the crash mark is flushed first, with the heartbeat it already has so "saved until" does
     * not move. It is stamped no earlier than that heartbeat (a wall clock moved backwards still lands it at or after it),
     * so a mark at or after `savedUntil` can only be this Save's own (a resumed run's mark is followed by its first flush's
     * later heartbeat): a retry finds it and skips it.
     */
    suspend fun save(run: UnfinishedRun, answer: CrashPrompt.Resolution.Save) {
        val data = store.load(run.id) ?: return // gone: nothing left to save
        val stored = data.recording.state
        if (stored == RecordingState.Active) {
            val savedUntil = answer.endAt
            val marked = data.events.any { it.kind == EventKind.CrashRecovered && it.t >= savedUntil }
            if (!marked) {
                val mark = crashMark(maxOf(answer.mark.t, savedUntil))
                store.flush(FlushBatch(run.id, events = listOf(mark), persistedAt = savedUntil))
            }
            store.stop(run.id, savedUntil)
        }
        if (stored == RecordingState.Active || stored == RecordingState.Stopping) store.beginComputing(run.id)
    }

    suspend fun delete(run: UnfinishedRun) = store.delete(run.id)
}
