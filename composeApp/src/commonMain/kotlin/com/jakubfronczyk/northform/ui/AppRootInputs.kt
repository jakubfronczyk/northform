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
    /** The crash prompt while a recording waits for the user's choice: a sheet over Today that cannot be dismissed. */
    val crashPrompt: (@Composable () -> Unit)? = null,
    /** The Summary of the run that just finished; shown over Today while non-null. */
    val summary: (@Composable () -> Unit)? = null,
)

/** Today: what it shows and what its Run and Walk tiles and its recent recordings do. */
class TodayInputs(
    /** What Today shows (today-screen spec); the root builds it from the saved list and the sensor link. */
    val model: TodayModel,
    /** The Run or Walk tile: starts a recording of that type. */
    val onStartRecording: (RecordingType) -> Unit,
    /** A saved recording tapped on Today: reopened as a review Summary in the [RunInputs.summary] slot. */
    val openRecording: (RecordingId) -> Unit,
)

/** History: what it shows under a filter, and what its Retry and a tapped recording do. */
class HistoryInputs(
    /** What History shows under a filter (history-screen spec), from the same saved list as Today. */
    val model: (HistoryFilter) -> HistoryModel,
    /** Retry after a failed read. */
    val retry: () -> Unit,
    /** A saved recording tapped in History: reopened as a review Summary in the [RunInputs.summary] slot. */
    val openRecording: (RecordingId) -> Unit,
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
