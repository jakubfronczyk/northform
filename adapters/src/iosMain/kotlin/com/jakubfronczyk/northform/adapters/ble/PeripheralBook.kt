package com.jakubfronczyk.northform.adapters.ble

import platform.Foundation.NSLock

/**
 * What the BLE adapter remembers about peripherals, safe to touch from any thread. CoreBluetooth calls the delegate
 * on its own serial queue while commands arrive from the sensor's coroutine; two plain `HashMap`s shared between those
 * threads were a data race. One lock guards both maps, so each step below is atomic. Generic only so a test can use
 * strings instead of `CBPeripheral`s.
 */
class PeripheralBook<P : Any> {
    private val lock = NSLock()
    private val known = HashMap<String, P>()
    private val pending = HashMap<String, Int>()

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }

    /** CoreBluetooth requires a strong reference to every peripheral you use: kept by identifier UUID string. */
    fun get(id: String): P? = locked { known[id] }

    fun put(id: String, peripheral: P) = locked { known[id] = peripheral }

    /** Characteristic discovery began for [count] services of [id]; `Ready` fires when they have all answered. */
    fun expectServices(id: String, count: Int) = locked { pending[id] = count }

    /** One service answered. Returns how many are still outstanding; at zero the entry is cleared. */
    fun serviceDone(id: String): Int = locked {
        val left = (pending[id] ?: 1) - 1
        if (left > 0) pending[id] = left else pending.remove(id)
        maxOf(left, 0)
    }
}
