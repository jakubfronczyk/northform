package com.jakubfronczyk.northform.run

import com.jakubfronczyk.northform.core.EventKind
import com.jakubfronczyk.northform.core.Profile
import com.jakubfronczyk.northform.core.RecordingId
import com.jakubfronczyk.northform.core.RecordingState
import com.jakubfronczyk.northform.core.ports.FlushBatch
import com.jakubfronczyk.northform.core.ports.RecordingData
import com.jakubfronczyk.northform.core.ports.RecordingStore

/**
 * A recording a crash left in `active`/`stopping`/`computing`, as found at launch: its stored data,
 * the run rebuilt from it up to the last heartbeat, and the facts the prompt shows. Found and rebuilt
 * only: nothing runs until the user chooses, and the rebuild is the same fold Continue starts from.
 */
class UnfinishedRun(val data: RecordingData, val rebuilt: RunState, val facts: CrashFacts) {
    val id: RecordingId get() = data.recording.id
}

/** Finds and settles the recording a crash left behind: the store calls behind the prompt's answers. */
class CrashRecovery(private val store: RecordingStore) {

    /**
     * Step 4: `store.unfinished()`, then everything the prompt and a Continue need, read once.
     * [profile] is the current one: a resumed run computes with it.
     */
    suspend fun find(profile: Profile): UnfinishedRun? {
        val recording = store.unfinished() ?: return null
        val data = store.load(recording.id) ?: return null
        // The profile stored with the recording's metrics, else the current one. The port hands back no
        // metrics (`RecordingData` has none), so until a later change adds them the current profile is the one reachable branch.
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

    /** What a Continue came to. */
    sealed interface ContinueOutcome {
        /** The store still holds the recording as active: the caller resumes it. */
        data object Resume : ContinueOutcome

        /** The store holds it in another state ([stored]; null when it is gone): it was saved instead and there is nothing to resume. */
        data class SavedInstead(val stored: RecordingState?) : ContinueOutcome
    }

    /**
     * Continue, judged against the store as it is now, not as it was at boot: only a recording still `active` can be
     * resumed. One already stopped (a crash after the stop, or a Save that got halfway) has nothing to resume, so the
     * answer is saved instead.
     */
    suspend fun continueOrSave(run: UnfinishedRun, answer: CrashPrompt.Resolution.Continue): ContinueOutcome {
        val stored = store.load(run.id)?.recording?.state
        if (stored == RecordingState.Active) return ContinueOutcome.Resume
        save(run, CrashPrompt.Resolution.Save(crashMark(answer.at), endAt = run.facts.savedUntil))
        return ContinueOutcome.SavedInstead(stored)
    }

    /**
     * Save: the recording ends at [answer]'s `endAt` (`savedUntil`, never at reopen) and goes to `computing`, where a
     * normally closed run sits too; the summary path picks it up from there. Each attempt re-reads the
     * stored data and does only the steps left, so a retry after a half-done Save never repeats a step.
     *
     * While still `active`, the crash mark is flushed first, with the heartbeat it already has so "saved until" does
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
