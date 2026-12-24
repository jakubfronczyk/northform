package com.jakubfronczyk.northform.engine.profile

import com.jakubfronczyk.northform.core.Profile
import com.jakubfronczyk.northform.core.ports.ProfileStore
import com.jakubfronczyk.northform.testing.RunHarness
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The launch read against edits made while it was still in flight, and the order of the writes. */
class ProfileHolderTest {
    private val fallback = RunHarness.config.profile
    private val stored = fallback.copy(hrMax = 190)
    private val edited = fallback.copy(hrMax = 175)

    /** A store whose read waits for the test, so a save can land first. */
    private class GatedStore(private val onDisk: Profile?) : ProfileStore {
        val readMayAnswer = CompletableDeferred<Unit>()
        val writes = mutableListOf<Profile>()
        var failReads = false
        var failWrites = false
        override suspend fun profile(): Profile? {
            readMayAnswer.await()
            if (failReads) error("disk gone")
            return onDisk
        }
        override suspend fun saveProfile(profile: Profile) {
            if (failWrites) error("disk full")
            writes += profile
        }
    }

    @Test
    fun the_stored_profile_replaces_the_fallback_once_read() = runTest {
        val store = GatedStore(stored).also { it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        assertEquals(stored, holder.current())
        assertEquals(false, holder.needsSetup.value)
    }

    @Test
    fun no_stored_profile_means_setup_is_needed() = runTest {
        val store = GatedStore(null).also { it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        assertEquals(fallback, holder.current())
        assertEquals(true, holder.needsSetup.value)
    }

    @Test
    fun a_save_made_before_the_read_answers_is_not_overwritten_by_the_older_stored_profile() = runTest {
        val store = GatedStore(stored)
        val holder = ProfileHolder(store, fallback, this)
        holder.save(edited)
        store.readMayAnswer.complete(Unit)
        advanceUntilIdle()

        assertEquals(edited, holder.current())
        assertEquals(false, holder.needsSetup.value, "a save settles Setup even before the read lands")
        assertEquals(listOf(edited), store.writes)
    }

    @Test
    fun a_failed_read_opens_the_app_as_usual_rather_than_forcing_setup() = runTest {
        val store = GatedStore(null).also { it.failReads = true; it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        assertEquals(fallback, holder.current())
        assertEquals(false, holder.needsSetup.value)
    }

    @Test
    fun writes_land_in_order_and_the_store_ends_on_the_last_edit() = runTest {
        val store = GatedStore(stored).also { it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        holder.current()
        holder.save(fallback.copy(hrMax = 170))
        holder.save(fallback.copy(hrMax = 171))
        holder.save(edited)
        advanceUntilIdle()

        assertEquals(175, store.writes.last().hrMax)
    }

    @Test
    fun a_failed_write_is_reported_and_the_edit_stays_on_screen_until_one_succeeds() = runTest {
        val store = GatedStore(stored).also { it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        holder.current()

        store.failWrites = true
        holder.save(edited)
        advanceUntilIdle()
        assertEquals(edited, holder.profile.value)
        assertTrue(holder.saveError.value != null)

        store.failWrites = false
        holder.save(edited)
        advanceUntilIdle()
        assertNull(holder.saveError.value)
    }

    @Test
    fun a_write_that_failed_is_retried_so_a_brief_failure_does_not_lose_the_profile() = runTest {
        val store = GatedStore(null).also { it.readMayAnswer.complete(Unit) }
        val holder = ProfileHolder(store, fallback, this)
        holder.current()

        store.failWrites = true
        holder.save(edited)
        runCurrent()
        assertTrue(holder.saveError.value != null && store.writes.isEmpty())

        store.failWrites = false // the disk recovers
        advanceUntilIdle()
        assertEquals(listOf(edited), store.writes, "the edit reaches the store without another save")
        assertNull(holder.saveError.value)
    }
}
