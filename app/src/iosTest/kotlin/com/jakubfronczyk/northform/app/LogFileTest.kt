package com.jakubfronczyk.northform.app

import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class LogFileTest {
    @Test
    fun appended_lines_land_in_the_log_file_in_order() {
        LogFile.append("run", "first line")
        LogFile.append("polar", "second line")
        val text = NSString.stringWithContentsOfFile(Documents.logPath(), NSUTF8StringEncoding, null) ?: ""
        val a = text.indexOf("[run] first line")
        val b = text.indexOf("[polar] second line")
        assertTrue(a >= 0 && b > a, "both lines, oldest first, got: $text")
    }
}
