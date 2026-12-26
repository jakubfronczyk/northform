# Northform

A training app built around a heart-rate sensor and the phone's GPS. It records runs and walks first;
gym and custom training come after them. One word,
one meaning: the words the code and docs use, defined once here. Why the system is shaped the way it
is lives in `docs/adr/`.

## Language

### Recording

**Recording**:
One recorded activity, from Start to save, of any type. The umbrella word.
_Avoid_: activity, session, workout; "run" when a walk is meant too

**Run**:
A recording of type run. The only type that gets a run tag.
_Avoid_: using it for a walk. The code's `Run*` names (`RunReducer`, `RunState`, `RunSummary`) are
older and cover any recording.

**Walk**:
A recording of type walk. Recorded the same way as a run, with no run tag.

**Run tag**:
The kind of training a run was: Easy, Long, Tempo or Intervals. Suggested from zones and time,
editable by the user.
_Avoid_: run type, workout type

**RPE**:
Rate of perceived exertion, 0–10, entered by the user after a recording.

### Lifecycle

**Gate**:
The screen before Start that waits until HR and GPS are both ready. The user may start anyway.
_Avoid_: pre-run check, start gate

**Countdown**:
The 5 s between pressing Start and the recording beginning.

**Pause**:
A stretch of a recording that does not count toward active time, pace or splits. Manual when the user
pauses; automatic for a crash gap.

**Moving time**:
The recording's active time (total minus pauses) as the summary shows it.
_Avoid_: elapsed, running time

**Hold-to-stop**:
The press-and-hold that ends a recording. Its moment is the recording's end time.
_Avoid_: finish, end button

**Cool-down**:
The 60 s of heart rate kept after hold-to-stop to measure HR recovery. The user may skip it.

**Computing**:
A finished recording whose summary the user has not confirmed yet. Found at launch, it reopens the
summary, never the crash prompt.
_Avoid_: unsaved, draft

**Summary**:
The screen after a recording that shows its numbers, where the user saves or deletes it.
_Avoid_: results, recap

**Saved**:
A recording the user confirmed on its summary, with its metrics, shown in History.

**Today**:
The home screen: the sensor, the Run and Walk starts, the latest saved recording and the two
before it. Only saved recordings appear on it.
_Avoid_: home, dashboard

**History**:
Every saved recording, newest first.
_Avoid_: log, feed

**Day**:
The calendar day a recording belongs to: the day it started, in the time zone it was recorded in, even when
it ends after midnight.
_Avoid_: date (alone), end day

### Signals and loss

**Split**:
One kilometre of a recording, marked when it is completed.
_Avoid_: lap

**Current pace**:
Pace over a short window of recent distance; hidden when paused or not moving. Displayed rounded to
5 s/km.
_Avoid_: shown pace, instant pace

**Split pace**:
Pace of the kilometre in progress.

**Average pace**:
Active time divided by distance for the whole recording, pauses left out.

**HR lost**:
No heart-rate sample for 5 s, whatever the cause. What the runner sees. It ends with the first
sample that would have prevented it; a late sample taken earlier than that is kept but does not end it.
_Avoid_: sensor lost

**Sensor gap**:
A stretch of HR lost long enough to break the summary's heart-rate line, labelled with its length.

**GPS lost**:
No location fix for 10 s, or a fix less accurate than 50 m. Silence after a fix that iOS marked
stationary is not GPS lost. It ends like HR lost: only with a fix that would have prevented it.

**Late sample**:
A heart-rate sample or fix delivered after its own timestamp, for example one iOS held while the phone
was locked. It is judged by the time it was taken, never by when it arrived.

**Drop**:
The Bluetooth link to the sensor lost without the user asking. Counted in the reliability log.
_Avoid_: sensor lost, disconnect

**Reconnect**:
The Bluetooth link coming back after a drop or after Bluetooth off.

**Bluetooth off**:
The phone's Bluetooth radio switched off while the recording needed the sensor. Counted apart from
drops.

**Crash**:
The app stopping mid-recording without hold-to-stop, found when it reopens. Every crash leaves a mark
on the recording.

**Last save**:
The most recent moment the recording was written to storage, about every 5 s. A crashed recording
ends here.
_Avoid_: heartbeat

**Crash gap**:
The time between the last save and the user choosing Continue. Stored as a pause.

**Data quality**:
The summary's one-line account of a recording's drops, HR-lost time, GPS losses and crashes.

**Reliability log**:
Per recording: drops, reconnects and how long they took, HR-lost and GPS-lost time, Bluetooth-off
count, crashes.

### Heart

**Profile**:
The user's resting HR, HRmax, sex and zone bounds that heart metrics are computed with. A saved
recording keeps the profile it was computed with.

**HRmax**:
The user's maximum heart rate. The app may suggest a new one when a recording goes higher.

**Resting HR**:
The user's heart rate at rest; the floor of the heart-rate reserve.

**Heart-rate reserve**:
HRmax minus resting HR. Zones and TRIMP are fractions of it.
_Avoid_: HRR when writing for users

**Zone**:
One of six heart-rate bands, Z0–Z5, named Rest, Very light, Light, Moderate, Hard, Maximum. Bounded
by fractions of the heart-rate reserve.
_Avoid_: Easy/Tempo as zone names (those are run tags)

**Time in zone**:
How long a recording spent in each zone.

**TRIMP**:
Training load of one recording: time weighted by how hard the heart worked (Banister).
_Avoid_: load score, effort score

**HR recovery**:
Heart rate at hold-to-stop minus heart rate 60 s later. Absent if the cool-down was skipped.

### Architecture

**Swift seam**:
The only Swift in the app: a fixed, small set of files that call into Kotlin and contain no
decisions.
_Avoid_: native layer, bridge

**Live Activity**:
The lock-screen card that follows a recording while it runs: time, distance, pace, HR and zone. It is
removed the moment the recording ends.
_Avoid_: widget, notification

**Fixture**:
A recording captured from a real run or walk, kept as a file, with the totals it must produce.

**Replay**:
Feeding a fixture through the app in place of the live sensor and GPS, so a recording can be
reproduced without a phone.
_Avoid_: simulation, mock run

**Frozen contract**:
An interface or format other parts depend on that changes only by a recorded decision: the ports,
the fixture format, the recording reducer's inputs, effects and phases.

### Tooling and process

Words used while building, not in the product. Define a new one here the first time it is used.

**Reducer**:
A pure function `(state, input) → (new state, effects)` with no clock, I/O or threads. It decides
everything about a recording; the platform only carries out the effects (things to do, like save or
vibrate).

**Port**:
An interface a domain module or the core defines (sensor, location, store, clock). Each platform plugs
in the real implementation; tests plug in fakes or replay.

**Feature**:
A user-facing area of the app: run, gym, diet. Not a Gradle module: it is implemented by a domain
module (for run, `:engine`), its screens and the adapters behind its ports.

**Domain module**:
A pure Kotlin module (`commonMain` only: no platform API, no I/O, no clock or dispatcher baked in)
holding a feature's rules and the ports it owns. It depends on `:core` only.

**Adapter module**:
A module that implements ports for a store or a platform (`:persistence`, `:adapters`). It may depend
on a domain module for a port that module owns; a domain module never depends on an adapter module.

**Shell**:
`:composeApp` and `:app`: the screens' host and the composition root. `:app` is the only module that
sees every feature.

**Shared kernel**:
`:core`: the model and ports shared across features. Run's own parts that live there stay by history; a new
type goes in only once two features use it.

**Gym session**:
One visit to train with weights, from starting it to finishing it. Not "workout".
_Avoid_: workout

**Gradle**:
The build tool: compiles the Kotlin modules and runs the tests. `just` recipes call it.

**Gradle daemon**:
A background Java process Gradle keeps alive so the next build starts fast. It holds memory until
stopped with `./gradlew --stop`.

**Simulator**:
The fake iPhone on the Mac that runs the iOS tests. Shut down with `xcrun simctl shutdown all`.

**Red-first test**:
A test written before the fix and seen failing, which proves it catches the bug it is for.

**Pin**:
A test that fixes an exact result (such as the hash of the real-recording pace ticks), so any
change in behaviour shows up as a failure.

**Seam check**:
`tools/check-seam.sh`: fails when the Swift seam grows logic or touches APIs reserved for Kotlin.

**Unified log**:
The iOS system log (`os_log`). In debug builds every line is also written to `Logs/app.log` on the
phone, and `just logs` pulls it with the runs and crash reports.

**Squash merge**:
Merging a PR as one commit on `main`, however many commits the branch had.

**Debug build**:
The build run from Xcode during development. It writes the log file and each run's recording; a
release build writes neither.
