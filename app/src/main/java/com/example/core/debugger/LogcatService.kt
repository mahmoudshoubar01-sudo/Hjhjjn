package com.example.core.debugger

import com.example.core.model.LogcatEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicLong

class LogcatService {
    private val counter = AtomicLong(1L)

    suspend fun captureLogs(maxLines: Int = 250): List<LogcatEntry> = withContext(Dispatchers.IO) {
        val entries = mutableListOf<LogcatEntry>()
        var process: Process? = null
        try {
            process = ProcessBuilder("logcat", "-d", "-t", maxLines.toString(), "-v", "threadtime")
                .redirectErrorStream(true)
                .start()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    entries.add(parseLine(line))
                }
            }
            process.waitFor()
        } catch (e: Exception) {
            entries.add(
                LogcatEntry(
                    id = counter.getAndIncrement(),
                    timestamp = "",
                    pid = "-",
                    level = "W",
                    tag = "CodeForge",
                    message = "Unable to capture Logcat: ${e.message}",
                )
            )
        } finally {
            process?.destroy()
        }
        entries.reversed()
    }

    suspend fun clearLogs(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("logcat", "-c").start()
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    private fun parseLine(line: String): LogcatEntry {
        // Example: 12-22 14:20:01.123  4123  4123 E AndroidRuntime: FATAL EXCEPTION
        val regex = Regex("""^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+)\s+(\d+)\s+\d+\s+([VDIWEFA])\s+([^:]+):\s*(.*)$""")
        val m = regex.find(line)
        return if (m != null) {
            val level = m.groupValues[3]
            val msg = m.groupValues[5]
            val isCrash = level == "F" ||
                msg.contains("FATAL EXCEPTION", true) ||
                msg.contains("AndroidRuntime", true) ||
                msg.contains("NullPointerException", true)
            LogcatEntry(
                id = counter.getAndIncrement(),
                timestamp = m.groupValues[1],
                pid = m.groupValues[2],
                level = level,
                tag = m.groupValues[4].trim(),
                message = msg,
                isCrash = isCrash,
            )
        } else {
            LogcatEntry(
                id = counter.getAndIncrement(),
                timestamp = "",
                pid = "-",
                level = "I",
                tag = "raw",
                message = line,
            )
        }
    }
}
