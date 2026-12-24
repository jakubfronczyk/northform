package com.jakubfronczyk.northform.engine.profile

import com.jakubfronczyk.northform.core.Profile
import com.jakubfronczyk.northform.core.ports.ProfileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.coroutines.cancellation.CancellationException

/**
 * The runner's profile for this launch (profile-settings spec): the stored one once read, the fallback until one
 * is saved. Reads once at creation; every edit shows at once and is written behind it. Lock-free on the read path
 * (state flows written by compare-and-set), one mutex only around the store *writes*.
 */
@OptIn(ExperimentalAtomicApi::class)
class ProfileHolder(
    private val store: ProfileStore,
    fallback: Profile,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
    /** How long to wait before each retry of a failed write; once the list runs out the error stays for Settings. */
    private val retryAfter: List<Duration> = listOf(2.seconds, 10.seconds, 30.seconds),
) {
    private val _profile = MutableStateFlow(fallback)
    /** The runner's current profile: the stored one once read, the fallback until one is saved. */
    val profile: StateFlow<Profile> = _profile.asStateFlow()

    /** An edit has been made this launch: the launch read must not replace it with the older stored profile. */
    private val edited = AtomicBoolean(false)
    private val retrying = AtomicBoolean(false)

    private val _needsSetup = MutableStateFlow<Boolean?>(null)
    /**
     * first-launch-setup: true while no profile is stored, so the root shows Setup; null until the launch read lands (the
     * root shows nothing rather than flash Today). A read that fails can't tell, and Setup would overwrite a profile that
     * may exist, so the app opens as usual (false).
     */
    val needsSetup: StateFlow<Boolean?> = _needsSetup.asStateFlow()

    private val _saveError = MutableStateFlow<String?>(null)
    /** Why the last profile save failed, for Settings; null once one succeeds. */
    val saveError: StateFlow<String?> = _saveError.asStateFlow()

    /** Profile writes one at a time, each storing the newest edit, so the store ends on the last one whatever the order. */
    private val writes = Mutex()

    /**
     * The launch read of the stored profile, once, started with the holder. Everything that computes with the profile
     * awaits it, so a run started as the app opens still uses the stored one: its metrics keep that profile for good (D24).
     */
    private val read: Deferred<Unit> = scope.async {
        try {
            val stored = store.profile()
            // Each decision and its write is one compare-and-set, so a save landing in between (from the main thread)
            // can't be overwritten: `save` raises `edited` before it writes, and always leaves needsSetup
            // non-null, so a read that answers after it finds the CAS failing (or the flag up) and keeps the save's values.
            if (stored != null) _profile.update { now -> if (edited.load()) now else stored }
            _needsSetup.compareAndSet(null, stored == null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("profile read failed: $e")
            _needsSetup.compareAndSet(null, false)
        }
    }

    /** The current profile, once the launch read is done. */
    suspend fun current(): Profile = read.await().let { _profile.value }

    /**
     * Stores [profile] as the runner's own; every run, Summary and suggestion from now on uses it. Shown at once; the
     * write follows. A failed write is kept in [saveError] for Settings (the edit stays on screen this launch) and
     * retried a few times, so a brief failure at first launch does not send the runner through Setup again.
     */
    fun save(profile: Profile) {
        edited.store(true)
        _profile.value = profile
        _needsSetup.value = false
        scope.launch { if (!write()) retryLater() }
    }

    /** One write of the newest edit, under the writes lock; false when it failed. */
    private suspend fun write(): Boolean = writes.withLock {
        try {
            store.saveProfile(_profile.value) // the newest edit, not necessarily this call's
            _saveError.value = null
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("profile save failed: $e")
            _saveError.value = e.message ?: e.toString()
            false
        }
    }

    /** At most one retry loop at a time; a save made meanwhile is written by the loop, since it writes the newest edit. */
    private fun retryLater() {
        if (!retrying.compareAndSet(false, true)) return
        scope.launch {
            try {
                for (wait in retryAfter) {
                    delay(wait)
                    if (write()) return@launch
                }
            } finally {
                retrying.store(false)
            }
        }
    }
}
