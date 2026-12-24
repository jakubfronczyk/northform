package com.jakubfronczyk.northform.engine.saved

import com.jakubfronczyk.northform.core.ports.SavedRecording
import com.jakubfronczyk.northform.core.ports.SavedRecordings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The saved list's read rules: only the newest read shows, and a failed read keeps what was there. */
class SavedListModelTest {
    /** Each call to `latest` takes the next scripted answer: wait for its gate, then return or throw. */
    private class ScriptedSaved(private vararg val answers: Pair<CompletableDeferred<Unit>, Boolean>) : SavedRecordings {
        private var call = 0
        override suspend fun latest(n: Int): List<SavedRecording> {
            val (gate, succeeds) = answers[call++]
            gate.await()
            if (!succeeds) error("store unavailable")
            return emptyList()
        }
    }

    private fun open() = CompletableDeferred(Unit)

    @Test
    fun nothing_is_shown_until_the_first_read_answers() = runTest {
        val model = SavedListModel(ScriptedSaved(CompletableDeferred<Unit>() to true), backgroundScope)
        model.refresh()
        advanceUntilIdle()
        assertIs<SavedList.Loading>(model.list.value)
    }

    @Test
    fun a_read_that_succeeds_shows_the_list() = runTest {
        val model = SavedListModel(ScriptedSaved(open() to true), this)
        model.refresh()
        advanceUntilIdle()
        assertIs<SavedList.Loaded>(model.list.value)
    }

    @Test
    fun a_failed_read_says_so_and_is_logged() = runTest {
        val logged = mutableListOf<String>()
        val model = SavedListModel(ScriptedSaved(open() to false), this) { logged += it }
        model.refresh()
        advanceUntilIdle()
        assertIs<SavedList.Failed>(model.list.value)
        assertEquals(1, logged.size)
    }

    @Test
    fun an_older_read_that_answers_late_is_dropped() = runTest {
        val slow = CompletableDeferred<Unit>()
        val model = SavedListModel(ScriptedSaved(slow to true, open() to false), this)
        model.refresh() // read 1: slow, would succeed
        model.refresh() // read 2: answers at once, fails
        advanceUntilIdle()
        slow.complete(Unit)
        advanceUntilIdle()
        assertIs<SavedList.Failed>(model.list.value, "the older read must not overwrite the newer one")
    }
}
