package com.jakubfronczyk.northform.ui

import androidx.compose.runtime.Composable
import com.jakubfronczyk.northform.core.RecordingId
import com.jakubfronczyk.northform.core.RecordingType
import com.jakubfronczyk.northform.engine.run.Route
import com.jakubfronczyk.northform.engine.run.RunSessionHandle
import com.jakubfronczyk.northform.ui.run.GateContext

/**
 * What [AppRoot] needs, grouped by the screen or flow that uses it (not by kind), so a new feature adds one group of
 * its own and a change to one screen never touches another's inputs. The composition root builds each group; nothing
 * here decides anything about a recording.
 */

/** The run flow: the full-screen cover over Today, the crash prompt and the Summary of the run that just finished. */
class RunInputs(
    val activeRun: RunSessionHandle?,
    val onClose: () -> Unit,
    val map: @Composable (route: Route) -> Unit,
    /** What the start gate shows and offers (sensor, location, Connect, Open Settings). Required so the root can't forget it; the root adds "Pair a sensor" itself. */
    val gate: GateContext,
    /** The R28 crash prompt while a recording waits for the user's choice: a sheet over Today that cannot be dismissed (Swift D77 restated). */
    val crashPrompt: (@Composable () -> Unit)? = null,
    /** R27: the Summary of the run that just finished; shown over Today while non-null. */
    val summary: (@Composable () -> Unit)? = null,
)

/** Today and History: what they show, and what a tap on a saved recording or the Run or Walk tile does. */
class TodayAndHistoryInputs(
    /** What Today shows (today-screen spec); the root builds it from the saved list and the sensor link. */
    val today: TodayModel,
    /** What History shows under a filter (history-screen spec), from the same saved list as [today]. */
    val history: (HistoryFilter) -> HistoryModel,
    /** History's Retry after a failed read. */
    val retryHistory: () -> Unit,
    /** A saved recording tapped on Today or History: reopened as a review Summary in the [RunInputs.summary] slot. */
    val openRecording: (RecordingId) -> Unit,
    /** The Run or Walk tile: starts a recording of that type. */
    val onStartRun: (RecordingType) -> Unit,
)

/** Settings and the two editors over it. */
class SettingsInputs(
    /** What Settings shows (profile-settings spec). */
    val model: SettingsModel,
    /** Settings' Export backup. */
    val exportBackup: () -> Unit,
    /** Settings' Forget sensor, after its confirm sheet. */
    val forgetSensor: () -> Unit,
    /** The profile editor over Settings (profile-settings/03); `close` after Save or Back. The root supplies the profile. */
    val profileEditor: @Composable (close: () -> Unit) -> Unit,
    /** The zone editor over Settings (profile-settings/04), like [profileEditor]. */
    val zoneEditor: @Composable (close: () -> Unit) -> Unit,
)

/** First-launch setup. */
class SetupInputs(
    /** True while no profile is stored, null until the launch read lands (nothing is shown yet). */
    val needsSetup: Boolean?,
    /** Setup over everything; `finish` after its last step. The composition root supplies the steps' inputs. */
    val content: @Composable (finish: () -> Unit) -> Unit,
)
