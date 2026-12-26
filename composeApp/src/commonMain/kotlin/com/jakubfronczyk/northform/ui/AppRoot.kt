package com.jakubfronczyk.northform.ui

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.jakubfronczyk.northform.ui.run.RunFlow
import com.jakubfronczyk.northform.ui.theme.Theme

/**
 * Navigation: Today is the root; the run flow is a
 * full-screen cover without swipe dismiss (a `when` on `activeRun`); the Sensor screen is a sheet with
 * Close. The composition root supplies the session, the map and the sensor screen; nothing here decides
 * anything about a run.
 */
@Composable
fun AppRoot(
    run: RunInputs,
    today: TodayInputs,
    history: HistoryInputs,
    settings: SettingsInputs,
    setup: SetupInputs,
    sensorScreen: @Composable (close: () -> Unit) -> Unit,
) {
    val activeRun = run.activeRun
    val summary = run.summary
    val needsSetup = setup.needsSetup
    var showSensor by remember { mutableStateOf(false) }
    // History sits under the Summary in the order below, so Back on a reopened Summary falls through to it. Its
    // scroll position lives here, not in the screen, to survive that trip; a fresh one each time History opens.
    var showHistory by remember { mutableStateOf(false) }
    // Settings sits under the Summary too: a Summary found at launch shows over it and returns to it.
    var showSettings by remember { mutableStateOf(false) }
    var showProfileEditor by remember { mutableStateOf(false) }
    var showZoneEditor by remember { mutableStateOf(false) }
    var historyList by remember { mutableStateOf(LazyListState()) }
    var historyFilter by remember { mutableStateOf(HistoryFilter()) }
    // Setup, once started, stays up to its last step: step 1 saves the profile (so it is no longer *needed*), steps 2–4 follow.
    var inSetup by remember { mutableStateOf(false) }
    LaunchedEffect(needsSetup) { if (needsSetup == true) inSetup = true }
    // No rubber-band overscroll: dragging past the top would pull a screen away and show the empty background behind it.
    CompositionLocalProvider(LocalOverscrollFactory provides null) {
        Box(Modifier.fillMaxSize().background(Theme.bg).clearFocusOnTap()) {
            when {
                needsSetup == null -> Unit // the launch read hasn't landed: never a flash of Today before Setup
                inSetup || needsSetup == true -> setup.content { inSetup = false }
                // The Sensor sheet first: the gate's "Pair a sensor" opens it over a run still at the gate, and Close returns there.
                showSensor -> sensorScreen { showSensor = false }
                activeRun != null -> RunFlow(
                    activeRun, onClose = run.onClose, map = run.map, gate = run.gate.copy(pairSensor = { showSensor = true }),
                )
                summary != null -> summary()
                showProfileEditor -> settings.profileEditor { showProfileEditor = false }
                showZoneEditor -> settings.zoneEditor { showZoneEditor = false }
                showSettings -> SettingsScreen(
                    settings.model, back = { showSettings = false }, editProfile = { showProfileEditor = true }, editZones = { showZoneEditor = true }, export = settings.exportBackup, forgetSensor = settings.forgetSensor,
                )
                showHistory -> HistoryScreen(history.model(historyFilter), onFilter = { historyFilter = it }, back = { showHistory = false }, retry = history.retry, openRecording = history.openRecording, listState = historyList)
                else -> {
                    TodayScreen(today.model, start = today.onStartRecording, openSensor = { showSensor = true }, openRecording = today.openRecording, openHistory = { historyList = LazyListState(); historyFilter = HistoryFilter(); showHistory = true }, openSettings = { showSettings = true })
                    run.crashPrompt?.invoke()
                }
            }
        }
    }
}
