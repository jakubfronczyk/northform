package com.jakubfronczyk.northform.adapters.liveactivity

import com.jakubfronczyk.northform.engine.run.LiveActivityContent
import com.jakubfronczyk.northform.engine.run.LiveActivityEvent

/**
 * The Live Activity crossing (D11): a hand-written callback, not a Flow. Kotlin `Flow` exports to
 * Swift as an opaque, generic-erased interface (https://kotlinlang.org/docs/native-objc-interop.html),
 * so a typed listener is the dependency-free way across. Swift's `LiveActivityController` implements
 * `LiveActivityListener` and maps the three calls to ActivityKit `request / update / end` — ActivityKit
 * has no Obj-C API, which is the whole reason this file has a Swift counterpart.
 *
 * The content is copied field by field into `NorthformAttributes.ContentState` (`iosApp/Widget`): a field renamed here
 * (D38: `splitPaceSecPerKm` → `paceSecPerKm`, the shown current pace) is renamed there in the same commit.
 */
interface LiveActivityListener {
    fun onStart(content: LiveActivityContent)
    fun onUpdate(content: LiveActivityContent)
    fun onEnd(content: LiveActivityContent)
}

fun interface Cancellable {
    fun cancel()
}

object LiveActivityBridge {
    private var listener: LiveActivityListener? = null

    /** Swift registers right after `boot()` returns. One listener: there is one lock screen. */
    fun observe(listener: LiveActivityListener): Cancellable {
        this.listener = listener
        return Cancellable { if (this.listener === listener) this.listener = null }
    }

    /** Where Swift's lines go: the app's one logger, set at boot, so there is no second log to read. */
    var logSink: (String) -> Unit = {}

    /** Swift reports here instead of printing (an ActivityKit refusal, for one). */
    fun log(message: String) = logSink(message)

    /** The run's feed (`ActiveRun`, through `AppDeps.liveActivity`) hands each `LiveActivityFeed` event here. */
    fun publish(event: LiveActivityEvent) {
        when (event) {
            is LiveActivityEvent.Start -> listener?.onStart(event.content)
            is LiveActivityEvent.Update -> listener?.onUpdate(event.content)
            is LiveActivityEvent.End -> listener?.onEnd(event.content)
        }
    }
}
