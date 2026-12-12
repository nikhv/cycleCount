package com.cyclecount.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DumpStateParserTest {

    @Test
    fun `parses standard Samsung dumpState battery metrics`() {
        val sample = """
            DUMP OF SERVICE battery:
            Current Battery Service state:
              AC powered: false
              USB powered: true
              mSavedBatteryAsoc: 88
              mSavedBatteryMaxTemp: 432
              mSavedBatteryMaxCurrent: 5400
              mSavedBatteryUsages: 46200
              level: 74
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_S911B_20261212.log"
        )

        assertTrue(report.hasBatteryData)
        assertEquals(88, report.batteryHealthPercent)
        assertEquals(462.0, report.cycleCount!!, 0.001)
        assertEquals(46200L, report.rawBatteryUsages)
        assertEquals(43.2, report.maxTempCelsius!!, 0.01)
        assertEquals(5400, report.maxCurrentMa)
        assertEquals(9, report.linesScanned)
        assertTrue(report.matchedLines.size >= 4)
        assertEquals("mSavedBatteryAsoc", report.healthSourceKey)
        assertEquals("mSavedBatteryUsages", report.cycleSourceKey)
    }

    @Test
    fun `parses fractional cycle count like 33248 as 332_48`() {
        val sample = """
            mSavedBatteryAsoc=93
            mSavedBatteryUsages=33248
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_S928B.txt"
        )

        assertEquals(93, report.batteryHealthPercent)
        assertEquals(332.48, report.cycleCount!!, 0.001)
    }

    @Test
    fun `parses gzipped dumpState stream`() {
        val sample = "mSavedBatteryAsoc: 91\nmSavedBatteryUsages: 21550\n"
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(sample.toByteArray()) }

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(baos.toByteArray()),
            "dumpState_S911B.log.gz"
        )

        assertEquals(91, report.batteryHealthPercent)
        assertEquals(215.50, report.cycleCount!!, 0.001)
    }

    @Test
    fun `parses zipped dumpState archive`() {
        val sample = "mSavedBatteryAsoc: 85\nmSavedBatteryUsages: 51025\n"
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("dumpState_S911B.log"))
            zip.write(sample.toByteArray())
            zip.closeEntry()
        }

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(baos.toByteArray()),
            "dumpState_S911B.zip"
        )

        assertEquals(85, report.batteryHealthPercent)
        assertEquals(510.25, report.cycleCount!!, 0.001)
    }

    @Test
    fun `parses Galaxy Tab Bsoh and microamp max current when usages missing`() {
        val sample = """
            mSavedBatteryMaxTemp: 414
            mSavedBatteryMaxCurrent: 8620000
            mSavedBatteryBsoh: 98
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_X510XXSGEZI3_202612130023.log"
        )

        assertTrue(report.hasBatteryData)
        assertEquals(98, report.batteryHealthPercent)
        assertEquals("mSavedBatteryBsoh", report.healthSourceKey)
        assertNull(report.cycleCount)
        assertNull(report.cycleSourceKey)
        assertEquals(41.4, report.maxTempCelsius!!, 0.01)
        assertEquals(8620, report.maxCurrentMa)
    }

    @Test
    fun `parses singular mSavedBatteryUsage`() {
        val sample = """
            mSavedBatteryAsoc: 95
            mSavedBatteryUsage: 11870
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_S928B.log"
        )

        assertEquals(95, report.batteryHealthPercent)
        assertEquals(118.70, report.cycleCount!!, 0.001)
        assertEquals("mSavedBatteryUsages", report.cycleSourceKey)
    }

    @Test
    fun `parses Pixel bugreport zip with Cycle count and State of health`() {
        val sample = """
            DUMP OF SERVICE battery:
              level: 82
              Cycle count: 142
              State of health: 96
        """.trimIndent()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("bugreport-husky-2026-12-13.txt"))
            zip.write(sample.toByteArray())
            zip.closeEntry()
        }

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(baos.toByteArray()),
            "bugreport-husky-2026-12-13.zip"
        )

        assertTrue(report.hasBatteryData)
        assertEquals(96, report.batteryHealthPercent)
        assertEquals("State of health", report.healthSourceKey)
        assertEquals(142.0, report.cycleCount!!, 0.001)
        assertEquals("Cycle count", report.cycleSourceKey)
    }

    @Test
    fun `parses bracketed Samsung SM-X510 Android 16 dumpsys values`() {
        val sample = """
            Current Battery Service state:
              FEATURE_SAVE_BATTERY_CYCLE: true
              battery FirstUseDate: [20250208]
              mSavedBatteryAsoc: [93]
              mSavedBatteryUsage: [18996]
              Sending ACTION_BATTERY_CHANGED: level:99, cycle_count:0, cc:10019370
            BatteryInfoBackUp
              mSavedBatteryMaxTemp: 414
              mSavedBatteryMaxCurrent: 8620000
              mSavedBatteryBsoh: 98
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_X510XXSGEZI3_202612130023.log"
        )

        assertTrue(report.hasBatteryData)
        assertEquals(93, report.batteryHealthPercent)
        assertEquals("mSavedBatteryAsoc", report.healthSourceKey)
        assertEquals(189.96, report.cycleCount!!, 0.001)
        assertEquals("mSavedBatteryUsages", report.cycleSourceKey)
        assertEquals(18996L, report.rawBatteryUsages)
        assertEquals(41.4, report.maxTempCelsius!!, 0.01)
        assertEquals(8620, report.maxCurrentMa)
    }

    @Test
    fun `matches mSavedBattery keys case-insensitively`() {
        val sample = """
            msavedbatteryasoc: [91]
            msavedbatteryusage: [24500]
            msavedbatterymaxtemp: 390
            msavedbatterymaxcurrent: 4500
        """.trimIndent()

        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "dumpState_lowercase.log"
        )

        assertTrue(report.hasBatteryData)
        assertEquals(91, report.batteryHealthPercent)
        assertEquals(245.0, report.cycleCount!!, 0.001)
        assertEquals(39.0, report.maxTempCelsius!!, 0.01)
        assertEquals(4500, report.maxCurrentMa)
    }

    @Test
    fun `returns empty report when no battery keys present`() {
        val sample = "some unrelated logcat line\nanother line\n"
        val report = DumpStateParser.parseStream(
            ByteArrayInputStream(sample.toByteArray()),
            "random.log"
        )

        assertFalse(report.hasBatteryData)
        assertNull(report.batteryHealthPercent)
        assertNull(report.cycleCount)
    }
}
