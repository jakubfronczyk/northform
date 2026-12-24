package com.jakubfronczyk.northform.engine.saved

import com.jakubfronczyk.northform.core.RecordingId
import com.jakubfronczyk.northform.core.ports.SavedRecordings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.coroutines.cancellation.CancellationException

/** The app's one [SavedList]: every saved recording, re-read at launch and whenever a Summary closes. */
@OptIn(ExperimentalAtomicApi::class)
class SavedListModel(
    private val saved: SavedRecordings,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private val _list = MutableStateFlow<SavedList>(SavedList.Loading)
    val list: StateFlow<SavedList> = _list.asStateFlow()

    /** The number of the latest [refresh] read: an older one that answers late is dropped. */
    private val reads = AtomicInt(0)

    /**
     * Re-reads the saved list; a failed read keeps the last one and says so (History's Retry; Today never shows it).
     * Reads can overlap (launch and a quick Save) and finish in any order: each takes a number first, and only the
     * latest one is shown. The decision and the write are one `update {}` (a compare-and-set that retries on the newest
     * list), so a Delete's [remove] landing meanwhile is never overwritten, and a failure keeps the list as it is then.
     * A cancelled read changes nothing.
     */
    fun refresh() {
        val read = reads.incrementAndFetch()
        scope.launch {
            val result = try {
                Result.success(saved.latest(Int.MAX_VALUE))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("saved list read failed: $e")
                Result.failure(e)
            }
            _list.update { now ->
                if (read != reads.load()) now // a newer read owns the list
                else result.fold({ SavedList.Loaded(it) }, { SavedList.Failed(now.recordings) })
            }
        }
    }

    /** Takes [id] off the list at once, so a re-read that fails cannot leave a deleted row to tap. */
    fun remove(id: RecordingId) = _list.update { it.without(id) }
}
