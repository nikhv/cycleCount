package com.cyclecount.app.data

data class DumpStateReport(
    val batteryHealthPercent: Int?,
    val healthSourceKey: String? = null,
    val cycleCount: Double?,
    val cycleSourceKey: String? = null,
    val rawBatteryUsages: Long?,
    val maxTempCelsius: Double?,
    val maxCurrentMa: Int?,
    val sourceFileName: String,
    val parsedAtEpochMs: Long,
    val linesScanned: Int,
    val matchedLines: List<String> = emptyList()
) {
    val hasBatteryData: Boolean
        get() = batteryHealthPercent != null || cycleCount != null
}

data class LiveBatteryInfo(
    val levelPercent: Int,
    val temperatureCelsius: Double,
    val voltageMv: Int,
    val statusLabel: String,
    val healthLabel: String,
    val technology: String,
    val nativeCycleCount: Int?,
    val chargeCounterMah: Int?,
    val deviceModel: String,
    val manufacturer: String,
    val androidVersion: String,
    val isSamsung: Boolean,
    val isPixel: Boolean
)
