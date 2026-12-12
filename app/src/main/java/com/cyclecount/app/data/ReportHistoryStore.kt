package com.cyclecount.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

class ReportHistoryStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSavedLogFolderUri(): Uri? {
        val raw = prefs.getString(KEY_LOG_FOLDER_URI, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveLogFolderUri(uri: Uri) {
        prefs.edit().putString(KEY_LOG_FOLDER_URI, uri.toString()).apply()
    }

    fun clearLogFolderUri() {
        prefs.edit().remove(KEY_LOG_FOLDER_URI).apply()
    }

    fun loadHistory(): List<DumpStateReport> {
        val raw = prefs.getString(KEY_HISTORY_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val matched = mutableListOf<String>()
                    val matchedArr = obj.optJSONArray("matchedLines")
                    if (matchedArr != null) {
                        for (j in 0 until matchedArr.length()) {
                            matched.add(matchedArr.getString(j))
                        }
                    }
                    add(
                        DumpStateReport(
                            batteryHealthPercent = obj.optInt("batteryHealthPercent", -1).takeIf { it >= 0 },
                            healthSourceKey = obj.optString("healthSourceKey", "").takeIf { it.isNotBlank() },
                            cycleCount = obj.optDouble("cycleCount", Double.NaN).takeIf { !it.isNaN() },
                            cycleSourceKey = obj.optString("cycleSourceKey", "").takeIf { it.isNotBlank() },
                            rawBatteryUsages = obj.optLong("rawBatteryUsages", -1L).takeIf { it >= 0L },
                            maxTempCelsius = obj.optDouble("maxTempCelsius", Double.NaN).takeIf { !it.isNaN() },
                            maxCurrentMa = obj.optInt("maxCurrentMa", -1).takeIf { it >= 0 },
                            sourceFileName = obj.optString("sourceFileName", "dumpState"),
                            parsedAtEpochMs = obj.optLong("parsedAtEpochMs", 0L),
                            linesScanned = obj.optInt("linesScanned", 0),
                            matchedLines = matched
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveReport(report: DumpStateReport): List<DumpStateReport> {
        val updated = (listOf(report) + loadHistory())
            .distinctBy { "${it.sourceFileName}:${it.batteryHealthPercent}:${it.rawBatteryUsages}:${it.parsedAtEpochMs}" }
            .take(MAX_HISTORY_ITEMS)

        val array = JSONArray()
        updated.forEach { item ->
            val obj = JSONObject().apply {
                item.batteryHealthPercent?.let { put("batteryHealthPercent", it) }
                item.healthSourceKey?.let { put("healthSourceKey", it) }
                item.cycleCount?.let { put("cycleCount", it) }
                item.cycleSourceKey?.let { put("cycleSourceKey", it) }
                item.rawBatteryUsages?.let { put("rawBatteryUsages", it) }
                item.maxTempCelsius?.let { put("maxTempCelsius", it) }
                item.maxCurrentMa?.let { put("maxCurrentMa", it) }
                put("sourceFileName", item.sourceFileName)
                put("parsedAtEpochMs", item.parsedAtEpochMs)
                put("linesScanned", item.linesScanned)
                put("matchedLines", JSONArray(item.matchedLines))
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_HISTORY_JSON, array.toString()).apply()
        return updated
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY_JSON).apply()
    }

    companion object {
        private const val PREFS_NAME = "cycle_count_prefs"
        private const val KEY_HISTORY_JSON = "report_history_json"
        private const val KEY_LOG_FOLDER_URI = "saved_log_folder_uri"
        private const val MAX_HISTORY_ITEMS = 30
    }
}
