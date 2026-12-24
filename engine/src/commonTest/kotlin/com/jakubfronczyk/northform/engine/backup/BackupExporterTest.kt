package com.jakubfronczyk.northform.engine.backup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Export backup: Busy while writing, one write at a time, and a failure can be tried again. */
class BackupExporterTest {
    @Test
    fun a_write_goes_busy_then_saved_with_the_file_name() = runTest {
        val gate = CompletableDeferred<Unit>()
        val exporter = BackupExporter({ gate.await(); "northform-backup.json" }, this)

        exporter.start()
        advanceUntilIdle()
        assertEquals(ExportState.Busy, exporter.state.value)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(ExportState.Saved("northform-backup.json"), exporter.state.value)
    }

    @Test
    fun a_second_tap_while_busy_writes_nothing() = runTest {
        val gate = CompletableDeferred<Unit>()
        var writes = 0
        val exporter = BackupExporter({ writes++; gate.await(); "x.json" }, this)

        exporter.start()
        exporter.start()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, writes)
    }

    @Test
    fun a_failure_is_reported_and_can_be_tried_again() = runTest {
        var fail = true
        val exporter = BackupExporter({ if (fail) error("disk full") else "ok.json" }, this)

        exporter.start()
        advanceUntilIdle()
        assertEquals(ExportState.Failed("disk full"), exporter.state.value)

        fail = false
        exporter.start()
        advanceUntilIdle()
        assertEquals(ExportState.Saved("ok.json"), exporter.state.value)
    }

    @Test
    fun a_cancelled_write_does_not_leave_the_export_stuck_on_busy() = runTest {
        val exportScope = CoroutineScope(coroutineContext + Job())
        val exporter = BackupExporter({ CompletableDeferred<Unit>().await(); "never.json" }, exportScope)

        exporter.start()
        advanceUntilIdle()
        assertEquals(ExportState.Busy, exporter.state.value)

        exportScope.cancel()
        advanceUntilIdle()
        assertEquals(ExportState.Idle, exporter.state.value, "a later tap must be able to start again")
    }
}
