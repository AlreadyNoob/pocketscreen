package dev.afkscreen

import kotlin.math.max

class SessionMetricsDomain {
    data class SessionSnapshot(
        val uptimeMs: Long = 0L,
        val restarts: Int = 0,
        val crashes: Int = 0,
        val longestStableMs: Long = 0L,
        val guardEvents: Int = 0,
        val batteryStart: Int? = null,
        val batteryEnd: Int? = null,
        val maxTemperatureC: Float? = null,
        val networkOutages: Int = 0,
    )

    fun summarize(
        prior: SessionSnapshot,
        currentUptimeMs: Long,
        restartDelta: Int = 0,
        crashDelta: Int = 0,
        guardEventDelta: Int = 0,
        batteryStart: Int? = prior.batteryStart,
        batteryEnd: Int? = prior.batteryEnd,
        maxTemperatureC: Float? = prior.maxTemperatureC,
        networkOutageDelta: Int = 0,
        longestStableMs: Long = prior.longestStableMs,
    ): SessionSnapshot = prior.copy(
        uptimeMs = max(prior.uptimeMs, currentUptimeMs),
        restarts = prior.restarts + restartDelta,
        crashes = prior.crashes + crashDelta,
        guardEvents = prior.guardEvents + guardEventDelta,
        batteryStart = batteryStart ?: prior.batteryStart,
        batteryEnd = batteryEnd ?: prior.batteryEnd,
        maxTemperatureC = maxTemperatureC?.let { max(prior.maxTemperatureC ?: 0f, it) } ?: prior.maxTemperatureC,
        networkOutages = prior.networkOutages + networkOutageDelta,
        longestStableMs = max(prior.longestStableMs, longestStableMs),
    )
}
