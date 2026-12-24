package com.jakubfronczyk.northform.app

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDate
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSISO8601DateFormatter
import platform.Foundation.NSLock
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.closeFile
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.fileHandleForWritingAtPath
import platform.Foundation.seekToEndOfFile
import platform.Foundation.writeData

/**
 * Debug builds: every log line is also appended to `Documents/Logs/app.log` (visible in Files, pulled by
 * `just logs`). The unified log keeps only a short window on the phone and needs root to collect; this file does not.
 * One lock, because loggers are called from the main thread, the BLE queue and coroutines alike.
 */
@OptIn(ExperimentalForeignApi::class)
object LogFile {
    private val lock = NSLock()
    private val clock = NSISO8601DateFormatter()
    private const val MAX_BYTES = 5_000_000L

    fun append(category: String, message: String) {
        val path = Documents.logPath()
        lock.lock()
        try {
            val line = "${clock.stringFromDate(NSDate())} [$category] $message\n" // inside the lock: lines are stamped in the order they are written
            val fm = NSFileManager.defaultManager
            val size = (fm.attributesOfItemAtPath(path, error = null)?.get("NSFileSize") as? Number)?.toLong() ?: -1L
            if (size > MAX_BYTES) fm.removeItemAtPath(path, error = null) // one rotation: keep the file small, start again
            if (!fm.fileExistsAtPath(path)) fm.createFileAtPath(path, contents = null, attributes = null)
            val handle = NSFileHandle.fileHandleForWritingAtPath(path) ?: return
            handle.seekToEndOfFile()
            (NSString.create(string = line) as NSString).dataUsingEncoding(NSUTF8StringEncoding)?.let { handle.writeData(it) }
            handle.closeFile()
        } finally {
            lock.unlock()
        }
    }
}
