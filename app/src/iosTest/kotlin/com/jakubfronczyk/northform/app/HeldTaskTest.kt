package com.jakubfronczyk.northform.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** `HeldTask` against an iOS that expires the task while `begin` is still running. */
class HeldTaskTest {
    private class ExpiresInsideBegin : BackgroundTasks {
        val events = mutableListOf<String>()
        override fun begin(name: String, onExpire: () -> Unit): Long {
            events += "begin $name"
            onExpire() // iOS already out of time: the handler runs before begin has returned its id
            return 7
        }
        override fun end(task: Long) { events += "end $task" }
    }

    @Test
    fun a_task_expired_before_begin_returned_is_still_ended_with_its_real_id_exactly_once() = runTest {
        val tasks = ExpiresInsideBegin()
        val held = tasks.hold("flush")
        assertEquals(listOf("begin flush", "end 7"), tasks.events, "ended with the id begin returned, not 0")

        var ran = false
        held.run { ran = true }
        assertEquals(listOf("begin flush", "end 7"), tasks.events, "running the work afterwards ends nothing twice")
        assertEquals(false, ran, "the work is cancelled: the task is already expired")
    }
}
