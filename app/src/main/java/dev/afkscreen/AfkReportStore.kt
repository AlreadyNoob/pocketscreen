package dev.afkscreen

import android.content.Context
import org.json.JSONObject

object AfkReportStore {
    private const val PREFS = "afk_reports"

    fun begin(context: Context, displayId: Int, startedAt: Long) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val startKey = "started_$displayId"
        if (preferences.getLong(startKey, -1L) != startedAt) {
            preferences.edit()
                .putLong(startKey, startedAt)
                .remove("display_$displayId")
                .apply()
        }
    }

    fun save(context: Context, displayId: Int, report: SessionMetricsDomain.SessionSnapshot) {
        val json = JSONObject()
            .put("uptimeMs", report.uptimeMs)
            .put("restarts", report.restarts)
            .put("crashes", report.crashes)
            .put("longestStableMs", report.longestStableMs)
            .put("guardEvents", report.guardEvents)
            .put("batteryStart", report.batteryStart ?: JSONObject.NULL)
            .put("batteryEnd", report.batteryEnd ?: JSONObject.NULL)
            .put("maxTemperatureC", report.maxTemperatureC ?: JSONObject.NULL)
            .put("networkOutages", report.networkOutages)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("display_$displayId", json.toString())
            .apply()
    }

    fun read(context: Context, displayId: Int): SessionMetricsDomain.SessionSnapshot? =
        runCatching {
            val json = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("display_$displayId", null) ?: return null
            JSONObject(json).let {
                SessionMetricsDomain.SessionSnapshot(
                    uptimeMs = it.optLong("uptimeMs", 0L),
                    restarts = it.optInt("restarts", 0),
                    crashes = it.optInt("crashes", 0),
                    longestStableMs = it.optLong("longestStableMs", 0L),
                    guardEvents = it.optInt("guardEvents", 0),
                    batteryStart = it.optInt("batteryStart", -1).takeIf { value -> value >= 0 },
                    batteryEnd = it.optInt("batteryEnd", -1).takeIf { value -> value >= 0 },
                    maxTemperatureC = it.optDouble("maxTemperatureC", Double.NaN)
                        .takeUnless(Double::isNaN)?.toFloat(),
                    networkOutages = it.optInt("networkOutages", 0),
                )
            }
        }.getOrNull()
}
