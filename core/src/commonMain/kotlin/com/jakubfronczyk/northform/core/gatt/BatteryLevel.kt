package com.jakubfronczyk.northform.core.gatt

/**
 * Battery Level characteristic (0x2A19): one uint8, 0–100 %. Read is mandatory, Notify optional
 * (Battery Service 1.1, table 3.1: https://www.bluetooth.com/specifications/specs/battery-service-1-1/).
 * Whether the Verity Sense offers Notify is still to be checked on the sensor; if not, `SensorLink` polls.
 */
object BatteryLevel {
    fun parse(bytes: ByteArray): Int? {
        if (bytes.isEmpty()) return null
        val level = bytes[0].toInt() and 0xFF
        return level.takeIf { it in 0..100 }
    }
}

/** Device Information strings (0x2A26 firmware) are UTF-8, no framing. */
object DeviceInformation {
    fun parseString(bytes: ByteArray): String = bytes.decodeToString().trimEnd('\u0000')
}
