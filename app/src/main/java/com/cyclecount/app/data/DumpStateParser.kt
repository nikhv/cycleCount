package com.cyclecount.app.data

import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Streaming parser for Samsung SysDump (`dumpState_*`) log files.
 *
 * Extracts `mSavedBatteryAsoc` (battery health %), `mSavedBatteryUsages` (cycle count * 100),
 * and supporting battery telemetry without loading large dump files into memory.
 */
object DumpStateParser {

    private val ASOC_REGEX = Regex("""mSavedBatteryAsoc\s*[:=]\s*\[?(-?\d+)\]?""", RegexOption.IGNORE_CASE)
    private val USAGES_REGEX = Regex("""mSavedBatteryUsages?\s*[:=]\s*\[?(-?\d+)\]?""", RegexOption.IGNORE_CASE)
    private val FALLBACK_CYCLE_REGEX = Regex(
        """\b(mSavedBatteryCycle|mCycleCount|cycle_count|battery_cycle|Cycle count)\s*[:=]\s*\[?(\d+)\]?""",
        RegexOption.IGNORE_CASE
    )
    private val MAX_TEMP_REGEX = Regex("""mSavedBatteryMaxTemp\s*[:=]\s*\[?(-?\d+)\]?""", RegexOption.IGNORE_CASE)
    private val MAX_CURRENT_REGEX = Regex("""mSavedBatteryMaxCurrent\s*[:=]\s*\[?(-?\d+)\]?""", RegexOption.IGNORE_CASE)
    private val FALLBACK_BSOH_REGEX = Regex(
        """\b(mSavedBatteryBsoh|mSavedBsoh|Bsoh|State of health)\s*[:=]\s*\[?(\d+(?:\.\d+)?)\]?""",
        RegexOption.IGNORE_CASE
    )

    fun parseStream(
        inputStream: InputStream,
        fileName: String,
        parsedAtEpochMs: Long = System.currentTimeMillis(),
        onProgress: ((linesScanned: Int) -> Unit)? = null
    ): DumpStateReport {
        val buffered = BufferedInputStream(inputStream, 64 * 1024)
        buffered.mark(4)
        val header = ByteArray(4)
        val read = buffered.read(header)
        buffered.reset()

        if (read >= 2 && header[0] == 0x1F.toByte() && header[1] == 0x8B.toByte()) {
            return GZIPInputStream(buffered).use { gz ->
                parseReader(BufferedReader(InputStreamReader(gz, Charsets.UTF_8), 64 * 1024), fileName, parsedAtEpochMs, onProgress)
            }
        }

        if (read >= 4 &&
            header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
        ) {
            ZipInputStream(buffered).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && isCandidateZipEntry(entry.name)) {
                        val report = parseReader(
                            BufferedReader(InputStreamReader(zip, Charsets.UTF_8), 64 * 1024),
                            "${fileName}/${entry.name}",
                            parsedAtEpochMs,
                            onProgress
                        )
                        if (report.hasBatteryData) {
                            return report
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            return DumpStateReport(
                batteryHealthPercent = null,
                cycleCount = null,
                rawBatteryUsages = null,
                maxTempCelsius = null,
                maxCurrentMa = null,
                sourceFileName = fileName,
                parsedAtEpochMs = parsedAtEpochMs,
                linesScanned = 0
            )
        }

        return BufferedReader(InputStreamReader(buffered, Charsets.UTF_8), 64 * 1024).use { reader ->
            parseReader(reader, fileName, parsedAtEpochMs, onProgress)
        }
    }

    fun parseReader(
        reader: BufferedReader,
        fileName: String,
        parsedAtEpochMs: Long = System.currentTimeMillis(),
        onProgress: ((linesScanned: Int) -> Unit)? = null
    ): DumpStateReport {
        var asoc: Int? = null
        var fallbackBsoh: Int? = null
        var fallbackBsohKey: String? = null
        var rawUsages: Long? = null
        var fallbackCycle: Double? = null
        var fallbackCycleKey: String? = null
        var maxTemp: Double? = null
        var maxCurrent: Int? = null
        var linesScanned = 0
        var inBatteryServiceSection = false
        var batteryServiceLinesRemaining = 0
        val matchedLines = mutableListOf<String>()

        var line: String? = reader.readLine()
        while (line != null) {
            linesScanned++
            if (linesScanned % 10_000 == 0) {
                onProgress?.invoke(linesScanned)
            }

            if (line.contains("DUMP OF SERVICE battery:") || line.contains("Current Battery Service state:")) {
                inBatteryServiceSection = true
                batteryServiceLinesRemaining = 30
                recordMatch(matchedLines, line)
            } else if (inBatteryServiceSection) {
                if (batteryServiceLinesRemaining > 0 && line.isNotBlank()) {
                    recordMatch(matchedLines, line)
                    batteryServiceLinesRemaining--
                } else {
                    inBatteryServiceSection = false
                }
            }

            if (line.contains("mSavedBattery", ignoreCase = true) ||
                line.contains("Bsoh", ignoreCase = true) ||
                line.contains("cycle", ignoreCase = true) ||
                line.contains("State of health", ignoreCase = true)
            ) {
                ASOC_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { value ->
                    if (value in 0..100) {
                        asoc = value
                        recordMatch(matchedLines, line)
                    }
                }

                USAGES_REGEX.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()?.let { value ->
                    if (value >= 0L) {
                        rawUsages = value
                        recordMatch(matchedLines, line)
                    }
                }

                if (rawUsages == null && !line.contains("ACTION_BATTERY_CHANGED", ignoreCase = true)) {
                    FALLBACK_CYCLE_REGEX.find(line)?.let { match ->
                        val key = match.groupValues.getOrNull(1)
                        val value = match.groupValues.getOrNull(2)?.toLongOrNull()
                        if (key != null && value != null && value > 0L) {
                            fallbackCycle = value.toDouble()
                            fallbackCycleKey = key
                            recordMatch(matchedLines, line)
                        }
                    }
                }

                MAX_TEMP_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { value ->
                    if (value > 0) {
                        maxTemp = if (value > 100) value / 10.0 else value.toDouble()
                        recordMatch(matchedLines, line)
                    }
                }

                MAX_CURRENT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { value ->
                    if (value > 0) {
                        // Samsung logs microamps on newer One UI (e.g., 8620000 uA = 8620 mA)
                        maxCurrent = if (value > 50_000) value / 1000 else value
                        recordMatch(matchedLines, line)
                    }
                }

                if (asoc == null) {
                    FALLBACK_BSOH_REGEX.find(line)?.let { match ->
                        val key = match.groupValues.getOrNull(1)
                        val value = match.groupValues.getOrNull(2)?.toDoubleOrNull()?.toInt()
                        if (key != null && value != null && value in 1..100) {
                            fallbackBsoh = value
                            fallbackBsohKey = key
                            recordMatch(matchedLines, line)
                        }
                    }
                }
            }

            line = reader.readLine()
        }

        onProgress?.invoke(linesScanned)

        val resolvedHealth = asoc ?: fallbackBsoh
        val resolvedHealthKey = when {
            asoc != null -> "mSavedBatteryAsoc"
            fallbackBsoh != null -> fallbackBsohKey
            else -> null
        }

        val resolvedCycle = rawUsages?.let { it / 100.0 } ?: fallbackCycle
        val resolvedCycleKey = when {
            rawUsages != null -> "mSavedBatteryUsages"
            fallbackCycle != null -> fallbackCycleKey
            else -> null
        }

        return DumpStateReport(
            batteryHealthPercent = resolvedHealth,
            healthSourceKey = resolvedHealthKey,
            cycleCount = resolvedCycle,
            cycleSourceKey = resolvedCycleKey,
            rawBatteryUsages = rawUsages,
            maxTempCelsius = maxTemp,
            maxCurrentMa = maxCurrent,
            sourceFileName = fileName,
            parsedAtEpochMs = parsedAtEpochMs,
            linesScanned = linesScanned,
            matchedLines = matchedLines
        )
    }

    private fun isCandidateZipEntry(name: String): Boolean {
        val lower = name.lowercase()
        val fileName = lower.substringAfterLast('/')
        return fileName.endsWith(".log") ||
            fileName.endsWith(".txt") ||
            fileName.contains("dumpstate") ||
            fileName.startsWith("bugreport-")
    }

    private fun recordMatch(target: MutableList<String>, rawLine: String) {
        val trimmed = rawLine.trim()
        if (trimmed.isNotEmpty() && target.size < 40 && !target.contains(trimmed)) {
            target.add(trimmed)
        }
    }
}
