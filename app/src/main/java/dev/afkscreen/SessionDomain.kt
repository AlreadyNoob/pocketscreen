package dev.afkscreen

import org.json.JSONArray
import org.json.JSONObject

enum class HostedAppState {
    RUNNING,
    STOPPED,
    CRASHED,
    RESTARTING,
}

data class HostedApp(
    val packageName: String,
    val label: String,
    val taskId: Int,
    val state: HostedAppState = HostedAppState.RUNNING,
    val ownedByUser: Boolean = false,
    val launchUri: String? = null,
    val restartPolicy: RestartPolicy = RestartPolicy.ON_CRASH,
    val profileId: String? = null,
    val restartCount: Int = 0,
    val lastRestartAt: Long? = null,
    val missingSinceAt: Long? = null,
    val restartGaveUp: Boolean = false,
    val muted: Boolean = false,
)

data class DisplayTask(
    val taskId: Int,
    val packageName: String,
    val componentName: String,
)

internal fun guardSaverPreferenceKey(displayId: Int): String = "game_afk_guard_saver_$displayId"
internal fun guardSaverManuallyDisabledPreferenceKey(displayId: Int): String =
    "game_afk_guard_saver_manually_disabled_$displayId"

sealed interface DisplayHealth {
    data object ConfirmedAlive : DisplayHealth
    data object ConfirmedMissing : DisplayHealth
    data class Unknown(val reason: String) : DisplayHealth
}

object DisplayHealthDomain {
    fun classify(result: Result<Boolean>): DisplayHealth = result.fold(
        onSuccess = { alive ->
            if (alive) DisplayHealth.ConfirmedAlive else DisplayHealth.ConfirmedMissing
        },
        onFailure = { error ->
            DisplayHealth.Unknown(error.message ?: "Display health could not be queried.")
        },
    )
}

object SessionDomain {
    const val DISPLAY_BUFFER_BUDGET_BYTES = 128L * 1024 * 1024
    const val SINGLE_DISPLAY_BUFFER_LIMIT_BYTES = 64L * 1024 * 1024
    const val DISPLAY_BUFFER_COUNT = 3
    const val DISPLAY_BYTES_PER_PIXEL = 4

    fun estimatedDisplayBufferBytes(width: Int, height: Int): Long {
        if (width !in 1..4096 || height !in 1..4096) return Long.MAX_VALUE
        return width.toLong() * height * DISPLAY_BYTES_PER_PIXEL * DISPLAY_BUFFER_COUNT
    }

    fun canAllocateDisplayBuffers(
        existingBytes: Long,
        width: Int,
        height: Int,
    ): Boolean {
        val requestedBytes = estimatedDisplayBufferBytes(width, height)
        return requestedBytes <= SINGLE_DISPLAY_BUFFER_LIMIT_BYTES &&
            existingBytes >= 0 &&
            existingBytes <= DISPLAY_BUFFER_BUDGET_BYTES - requestedBytes
    }

    fun parseDisplayTasks(json: String): List<DisplayTask> {
        val array = JSONArray(json)
        return buildList(array.length()) {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optInt("taskId", -1)
                val packageName = item.optString("packageName")
                if (id >= 0 && packageName.isNotBlank()) {
                    add(DisplayTask(id, packageName, item.optString("componentName")))
                }
            }
        }
    }

    fun encodeTasks(tasks: List<DisplayTask>): String = JSONArray().apply {
        tasks.forEach { task ->
            put(
                JSONObject()
                    .put("taskId", task.taskId)
                    .put("packageName", task.packageName)
                    .put("componentName", task.componentName),
            )
        }
    }.toString()
}
