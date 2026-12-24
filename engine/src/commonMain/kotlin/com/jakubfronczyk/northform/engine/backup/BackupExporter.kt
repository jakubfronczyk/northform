package com.jakubfronczyk.northform.engine.backup

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/** Where Export backup is (profile-settings/02): the app model holds it, Settings draws it. */
sealed interface ExportState {
    data object Idle : ExportState
    data object Busy : ExportState
    /** Written to Files as [fileName]. */
    data class Saved(val fileName: String) : ExportState
    data class Failed(val reason: String) : ExportState
}

/** Settings' Export backup: runs [write] (which returns the file name) and reports it as an [ExportState]. */
class BackupExporter(
    private val write: suspend () -> String,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    /**
     * Busy while the file is written, then Saved with its name or Failed with why (and can be tapped
     * again). Busy is claimed by compare-and-set, so a second tap meanwhile writes nothing.
     */
    fun start() {
        if (_state.getAndUpdate { now -> if (now == ExportState.Busy) now else ExportState.Busy } == ExportState.Busy) return
        scope.launch {
            _state.value = try {
                ExportState.Saved(write())
            } catch (e: CancellationException) {
                _state.value = ExportState.Idle // never stay Busy: a cancelled write must not block the next tap
                throw e
            } catch (e: Exception) {
                log("export failed: $e")
                ExportState.Failed(e.message ?: e.toString())
            }
        }
    }
}
