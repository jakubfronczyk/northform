package com.jakubfronczyk.northform.app

import com.jakubfronczyk.northform.adapters.ble.PeripheralBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** The BLE adapter's peripheral bookkeeping is shared by CoreBluetooth's queue and the sensor's coroutine. */
class PeripheralBookTest {
    private val workers = 8
    private val perWorker = 3000

    @Test
    fun peripherals_remembered_from_many_threads_are_all_found_afterwards() = runBlocking {
        val book = PeripheralBook<String>()
        (0 until workers).map { w ->
            async(Dispatchers.Default) {
                repeat(perWorker) { i ->
                    book.put("w$w-$i", "p$w-$i")
                    book.get("w${(w + 1) % workers}-$i") // reads race with the other workers' writes
                }
            }
        }.awaitAll()
        for (w in 0 until workers) for (i in 0 until perWorker) assertEquals("p$w-$i", book.get("w$w-$i"), "w$w-$i")
    }

    @Test
    fun service_countdowns_from_many_threads_each_reach_zero_exactly_once() = runBlocking {
        val book = PeripheralBook<String>()
        val results = (0 until workers).map { w ->
            async(Dispatchers.Default) {
                var wrong = 0
                repeat(perWorker) { i ->
                    val id = "w$w-$i"
                    book.expectServices(id, 2)
                    if (book.serviceDone(id) != 1) wrong++
                    if (book.serviceDone(id) != 0) wrong++
                }
                wrong
            }
        }.awaitAll()
        assertEquals(0, results.sum())
    }

    @Test
    fun a_finished_countdown_is_cleared_so_an_unexpected_answer_does_not_go_negative() {
        val book = PeripheralBook<String>()
        book.expectServices("a", 1)
        assertEquals(0, book.serviceDone("a"))
        assertEquals(0, book.serviceDone("a"))
    }
}
