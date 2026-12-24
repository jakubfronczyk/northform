import ActivityKit
import Foundation
import Northform

/// D11: maps the three Kotlin callbacks to ActivityKit. ActivityKit has no Objective-C API, so this is
/// irreducibly Swift — but it decides nothing: every field comes from Kotlin's `LiveActivityContent`.
/// https://developer.apple.com/documentation/activitykit/displaying-live-data-with-live-activities
final class LiveActivityController: NSObject, LiveActivityListener {
    /// What ActivityKit is told, in the order Kotlin said it.
    private enum Pending: Sendable {
        case update(NorthformAttributes.ContentState)
        case end(NorthformAttributes.ContentState)
    }

    private var activity: Activity<NorthformAttributes>?
    /// The one queue in front of `activity`: every update and the end go through it, so they reach ActivityKit in order.
    /// A separate `Task` per call raced: a pause followed at once by a resume could land as resume, then pause.
    private var pending: AsyncStream<Pending>.Continuation?
    private var cancellable: Cancellable?

    func attach() {
        cancellable = LiveActivityBridge.shared.observe(listener: self)
        endOrphans()
    }

    /// A run that died with the process (crash, system kill) leaves its activity on the lock screen, frozen. Only this
    /// process can end it, so every launch sweeps what the previous one left. Kotlin decides nothing here: there is no
    /// run yet to decide with (D9: nothing resumes on its own).
    private func endOrphans() {
        let orphans = Activity<NorthformAttributes>.activities
        guard !orphans.isEmpty else { return }
        Task {
            for orphan in orphans {
                nonisolated(unsafe) let orphan = orphan
                await orphan.end(nil, dismissalPolicy: .immediate)
            }
        }
    }

    func onStart(content: LiveActivityContent) {
        // Must be requested from the foreground (Apple) — Kotlin only calls onStart when a run starts from the screen.
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        if activity != nil { onEnd(content: content) } // one lock screen: a new run replaces a leftover
        do {
            let started = try Activity.request(
                attributes: NorthformAttributes(),
                content: .init(state: Self.state(content), staleDate: nil)
            )
            activity = started
            pending = Self.serve(started)
        } catch {
            // On a free team a provisioning refusal shows up here (Q5). Goes to the app's one log, not a print.
            LiveActivityBridge.shared.log(message: "liveactivity request failed: \(error)")
        }
    }

    func onUpdate(content: LiveActivityContent) {
        guard activity != nil else { return }
        pending?.yield(.update(Self.state(content)))
    }

    func onEnd(content: LiveActivityContent) {
        guard activity != nil else { return }
        pending?.yield(.end(Self.state(content)))
        pending?.finish() // the end is the last element; the worker finishes after it
        pending = nil
        activity = nil
    }

    /// One worker per activity, draining its queue in order. Swift 6 strict concurrency: `Activity` isn't declared
    /// Sendable, although Apple's own samples await it from any task; `nonisolated(unsafe)` records that rather than
    /// inventing an actor the seam doesn't need. Decides nothing: each element is a Kotlin-made state.
    private static func serve(_ started: Activity<NorthformAttributes>) -> AsyncStream<Pending>.Continuation {
        let (stream, continuation) = AsyncStream.makeStream(of: Pending.self)
        nonisolated(unsafe) let activity = started
        Task {
            for await next in stream {
                switch next {
                case .update(let state):
                    await activity.update(.init(state: state, staleDate: nil))
                case .end(let state):
                    // `.immediate`, not `.default`: the default keeps a finished card on the lock screen for up to 4 h; the
                    // summary lives in the app, the lock screen shows only a run that is live (first device test, D79).
                    await activity.end(.init(state: state, staleDate: nil), dismissalPolicy: .immediate)
                }
            }
        }
        return continuation
    }

    /// 1:1 field copy. `KotlinInt?` → `Int?` is a type conversion, not a decision.
    private static func state(_ c: LiveActivityContent) -> NorthformAttributes.ContentState {
        .init(
            startedAt: Date(timeIntervalSince1970: TimeInterval(c.startedAtEpochMs) / 1000),
            totalTimeSec: Int(c.totalTimeSec),
            distanceM: c.distanceM,
            paceSecPerKm: c.paceSecPerKm.map { Int(truncating: $0) },
            hrBpm: c.hrBpm.map { Int(truncating: $0) },
            hrLost: c.hrLost,
            gpsLost: c.gpsLost,
            zoneNumber: c.zoneNumber.map { Int(truncating: $0) },
            zoneName: c.zoneName,
            typeName: c.typeName,
            paused: c.phase == .paused,
            done: c.phase == .done
        )
    }
}
