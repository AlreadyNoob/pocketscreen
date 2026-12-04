package dev.afkscreen

import org.json.JSONArray
import org.json.JSONObject

enum class RestartPolicy {
    NEVER,
    ON_CRASH,
    ALWAYS;

    companion object {
        fun fromStoredValue(value: String?): RestartPolicy =
            entries.firstOrNull {
                it.name.equals(value, ignoreCase = true) ||
                    it.label.equals(value, ignoreCase = true)
            } ?: ON_CRASH
    }

    val label: String
        get() = when (this) {
            NEVER -> "Never"
            ON_CRASH -> "On crash"
            ALWAYS -> "Always"
        }
}

data class GameSaverSettings(
    val enabled: Boolean = false,
    val outputIntervalMs: Int = 1_000,
    val reduceResolution: Boolean = false,
    val resolutionScalePercent: Int = 0,
)

data class GameSchedule(
    val autoStopAfterHours: Int = 0,
    val startTime: String? = null,
    val stopTime: String? = null,
    val daysOfWeek: Set<Int> = emptySet(),
    val dailyRestartTime: String? = null,
    val maintenanceStartTime: String? = null,
    val maintenanceEndTime: String? = null,
)

data class GameGuardSettings(
    val saverBatteryPercent: Int = 25,
    val stopBatteryPercent: Int = 10,
    val stopAtLowBattery: Boolean = true,
    val thermalSaverStatus: Int = 2,
    val stopAtSevereThermal: Boolean = false,
    val offlineAlertSeconds: Int = 30,
    val relaunchAfterOfflineMinutes: Int = 0,
)

data class GameProfile(
    val id: String,
    val name: String,
    val packageName: String,
    val launchUri: String? = null,
    val width: Int = 540,
    val height: Int = 960,
    val densityDpi: Int = 240,
    val saver: GameSaverSettings = GameSaverSettings(),
    val restartPolicy: RestartPolicy = RestartPolicy.ON_CRASH,
    val maxRestartAttempts: Int = 5,
    val muteAudio: Boolean = false,
    val reliabilityBoost: Boolean = true,
    val frozenCheckMinutes: Int = 0,
    val snapshotIntervalMinutes: Int = 0,
    val resourceSaver: ResourceSaverSettings = ResourceSaverSettings(),
    val autoRestoreAfterReboot: Boolean = false,
    val schedule: GameSchedule = GameSchedule(),
    val guards: GameGuardSettings = GameGuardSettings(),
)

object GameProfileCodec {
    fun encode(profile: GameProfile): String =
        JSONObject()
            .put("id", profile.id)
            .put("name", profile.name)
            .put("packageName", profile.packageName)
            .put("launchUri", profile.launchUri ?: JSONObject.NULL)
            .put("width", profile.width)
            .put("height", profile.height)
            .put("densityDpi", profile.densityDpi)
            .put("saver", JSONObject()
                .put("enabled", profile.saver.enabled)
                .put("outputIntervalMs", profile.saver.outputIntervalMs)
                .put("reduceResolution", profile.saver.reduceResolution)
                .put("resolutionScalePercent", profile.saver.resolutionScalePercent))
            .put("restartPolicy", profile.restartPolicy.name)
            .put("maxRestartAttempts", profile.maxRestartAttempts)
            .put("muteAudio", profile.muteAudio)
            .put("reliabilityBoost", profile.reliabilityBoost)
            .put("frozenCheckMinutes", profile.frozenCheckMinutes)
            .put("snapshotIntervalMinutes", profile.snapshotIntervalMinutes)
            .put("resourceSaver", JSONObject()
                .put("gameModeEnabled", profile.resourceSaver.gameModeEnabled)
                .put("downscale", profile.resourceSaver.downscale)
                .put("fps", profile.resourceSaver.fps)
                .put("compactionEnabled", profile.resourceSaver.compactionEnabled)
                .put("compactionIntervalMinutes", profile.resourceSaver.compactionIntervalMinutes)
                .put("standbyBucketEnabled", profile.resourceSaver.standbyBucketEnabled))
            .put("autoRestoreAfterReboot", profile.autoRestoreAfterReboot)
            .put("schedule", JSONObject()
                .put("autoStopAfterHours", profile.schedule.autoStopAfterHours)
                .put("startTime", profile.schedule.startTime ?: JSONObject.NULL)
                .put("stopTime", profile.schedule.stopTime ?: JSONObject.NULL)
                .put("daysOfWeek", JSONArray(profile.schedule.daysOfWeek.sorted()))
                .put("dailyRestartTime", profile.schedule.dailyRestartTime ?: JSONObject.NULL)
                .put("maintenanceStartTime", profile.schedule.maintenanceStartTime ?: JSONObject.NULL)
                .put("maintenanceEndTime", profile.schedule.maintenanceEndTime ?: JSONObject.NULL))
            .put("guards", JSONObject()
                .put("saverBatteryPercent", profile.guards.saverBatteryPercent)
                .put("stopBatteryPercent", profile.guards.stopBatteryPercent)
                .put("stopAtLowBattery", profile.guards.stopAtLowBattery)
                .put("thermalSaverStatus", profile.guards.thermalSaverStatus)
                .put("stopAtSevereThermal", profile.guards.stopAtSevereThermal)
                .put("offlineAlertSeconds", profile.guards.offlineAlertSeconds)
                .put("relaunchAfterOfflineMinutes", profile.guards.relaunchAfterOfflineMinutes))
            .toString()

    fun decode(value: String): GameProfile? = runCatching {
        val json = JSONObject(value)
        val saver = json.optJSONObject("saver") ?: JSONObject()
        val schedule = json.optJSONObject("schedule") ?: JSONObject()
        val guards = json.optJSONObject("guards") ?: JSONObject()
        val resourceSaver = json.optJSONObject("resourceSaver") ?: JSONObject()
        val storedDays = schedule.optJSONArray("daysOfWeek") ?: JSONArray()
        GameProfile(
            id = json.getString("id"),
            name = json.getString("name"),
            packageName = json.getString("packageName"),
            launchUri = json.optNullableString("launchUri"),
            width = json.optInt("width", 540),
            height = json.optInt("height", 960),
            densityDpi = json.optInt("densityDpi", 240),
            saver = GameSaverSettings(
                enabled = saver.optBoolean("enabled", false),
                outputIntervalMs = saver.optInt("outputIntervalMs", 1_000),
                reduceResolution = saver.optBoolean("reduceResolution", false),
                resolutionScalePercent = saver.optInt("resolutionScalePercent", 0),
            ),
            restartPolicy = RestartPolicy.fromStoredValue(json.optString("restartPolicy", null)),
            maxRestartAttempts = json.optInt("maxRestartAttempts", 5),
            muteAudio = json.optBoolean("muteAudio", false),
            reliabilityBoost = json.optBoolean("reliabilityBoost", true),
            frozenCheckMinutes = json.optInt("frozenCheckMinutes", 0),
            snapshotIntervalMinutes = json.optInt("snapshotIntervalMinutes", 0),
            resourceSaver = ResourceSaverDomain.normalized(
                ResourceSaverSettings(
                    gameModeEnabled = resourceSaver.optBoolean("gameModeEnabled", false),
                    downscale = resourceSaver.optDouble("downscale", 0.5).toFloat(),
                    fps = resourceSaver.optInt("fps", 30),
                    compactionEnabled = resourceSaver.optBoolean("compactionEnabled", false),
                    compactionIntervalMinutes = resourceSaver.optInt("compactionIntervalMinutes", 10),
                    standbyBucketEnabled = resourceSaver.optBoolean("standbyBucketEnabled", false),
                ),
            ),
            autoRestoreAfterReboot = json.optBoolean("autoRestoreAfterReboot", false),
            schedule = GameSchedule(
                autoStopAfterHours = schedule.optInt("autoStopAfterHours", 0),
                startTime = schedule.optNullableString("startTime"),
                stopTime = schedule.optNullableString("stopTime"),
                daysOfWeek = buildSet {
                    for (index in 0 until storedDays.length()) {
                        storedDays.optInt(index, -1).takeIf { it in 1..7 }?.let(::add)
                    }
                },
                dailyRestartTime = schedule.optNullableString("dailyRestartTime"),
                maintenanceStartTime = schedule.optNullableString("maintenanceStartTime"),
                maintenanceEndTime = schedule.optNullableString("maintenanceEndTime"),
            ),
            guards = GameGuardSettings(
                saverBatteryPercent = guards.optInt("saverBatteryPercent", 25),
                stopBatteryPercent = guards.optInt("stopBatteryPercent", 10),
                stopAtLowBattery = guards.optBoolean("stopAtLowBattery", true),
                thermalSaverStatus = guards.optInt("thermalSaverStatus", 2),
                stopAtSevereThermal = guards.optBoolean("stopAtSevereThermal", false),
                offlineAlertSeconds = guards.optInt("offlineAlertSeconds", 30),
                relaunchAfterOfflineMinutes = guards.optInt("relaunchAfterOfflineMinutes", 0),
            ),
        )
    }.getOrNull()

    private fun JSONObject.optNullableString(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf(String::isNotBlank)
}
