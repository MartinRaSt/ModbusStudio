// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/Logs.kt
package cz.radvansky.modbusstudio.storage

import java.io.File

/** A recorded communication. The device may have been deleted since, its name stays; both are missing for logs older than version 1.8. */
data class LogInfo(val file: String, val deviceId: String?, val deviceName: String, val started: Long, val size: Long = 0)

/** [skipped] older lines were left out. */
class LogText(val lines: List<String>, val skipped: Int)

/** The newest lines without the header; a log of a long run could have more than fits in the memory. */
fun readLog(file: File, max: Int = 20_000): LogText {
    val lines = ArrayDeque<String>()
    var skipped = 0
    file.useLines { all ->
        for (line in all.drop(1)) {
            if (lines.size == max) { lines.removeFirst(); skipped++ }
            lines.addLast(line)
        }
    }
    return LogText(lines, skipped)
}
