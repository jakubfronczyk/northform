package com.jakubfronczyk.northform.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** Numbers that should never reach the screen but must not draw as garbage if they do (a clock step, a bad row). */
class RunFormatEdgeTest {
    @Test
    fun a_pace_that_rounds_up_to_an_hour_is_hidden_not_shown_as_60_00() {
        assertEquals("–:––", RunFormat.pace(3599.6))
        assertEquals("59:59", RunFormat.pace(3599.4))
    }

    @Test
    fun a_negative_pace_is_hidden() {
        assertEquals("–:––", RunFormat.pace(-5.0))
    }

    @Test
    fun a_negative_time_reads_as_zero() {
        assertEquals("0:00", RunFormat.time((-5).seconds))
    }

    @Test
    fun a_negative_distance_reads_as_zero() {
        assertEquals("0.00", RunFormat.distance(-50.0))
    }
}
