package dev.afkscreen

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.sessionDataStore by preferencesDataStore(name = "active_sessions")

internal fun updateSavedSessionEntry(
    entries: Set<String>,
    displayId: Int,
    transform: (SavedSession) -> SavedSession,
): Set<String> {
    val updated = entries.toMutableSet()
    val existing = entries.firstNotNullOfOrNull { encoded ->
        SavedSession.decode(encoded)?.takeIf { it.displayId == displayId }?.let { encoded to it }
    } ?: return entries
    updated.remove(existing.first)
    updated += transform(existing.second).encode()
    return updated
}

data class SavedHostedApp(
    val packageName: String,
    val label: String,
    val taskId: Int = -1,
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

data class SavedSession(
    val displayId: Int,
    val apps: List<SavedHostedApp>,
    val width: Int,
    val height: Int,
    val density: Int,
    val startedAt: Long = System.currentTimeMillis(),
    val saverEnabled: Boolean = false,
    val outputIntervalMs: Int = 1_000,
    val originalWidth: Int? = null,
    val originalHeight: Int? = null,
    val originalDensity: Int? = null,
    val profileId: String? = null,
) {
    constructor(
        displayId: Int,
        packageName: String,
        width: Int,
        height: Int,
        density: Int,
    ) : this(displayId, listOf(SavedHostedApp(packageName, packageName)), width, height, density)

    val packageName: String get() = apps.firstOrNull()?.packageName.orEmpty()

    fun encode(): String = JSONObject()
        .put("displayId", displayId)
        .put("width", width)
        .put("height", height)
        .put("density", density)
        .put("startedAt", startedAt)
        .put("saverEnabled", saverEnabled)
        .put("outputIntervalMs", outputIntervalMs)
        .put("originalWidth", originalWidth ?: JSONObject.NULL)
        .put("originalHeight", originalHeight ?: JSONObject.NULL)
        .put("originalDensity", originalDensity ?: JSONObject.NULL)
        .put("profileId", profileId ?: JSONObject.NULL)
        .put(
            "apps",
            JSONArray().apply {
                apps.forEach { app ->
                    put(
                        JSONObject()
                            .put("packageName", app.packageName)
                            .put("label", app.label)
                            .put("taskId", app.taskId)
                            .put("ownedByUser", app.ownedByUser)
                            .put("launchUri", app.launchUri ?: JSONObject.NULL)
                            .put("restartPolicy", app.restartPolicy.name)
                            .put("profileId", app.profileId ?: JSONObject.NULL)
                            .put("restartCount", app.restartCount)
                            .put("lastRestartAt", app.lastRestartAt ?: JSONObject.NULL)
                            .put("missingSinceAt", app.missingSinceAt ?: JSONObject.NULL)
                            .put("restartGaveUp", app.restartGaveUp)
                            .put("muted", app.muted),
                    )
                }
            },
        )
        .toString()

    companion object {
        fun decode(value: String): SavedSession? {
            return runCatching {
                if (!value.startsWith("{")) {
                    val fields = value.split(",")
                    if (fields.size != 5) return null
                    return SavedSession(
                        fields[0].toInt(),
                        fields[1],
                        fields[2].toInt(),
                        fields[3].toInt(),
                        fields[4].toInt(),
                    )
                }
                val json = JSONObject(value)
                val apps = json.optJSONArray("apps") ?: JSONArray()
                SavedSession(
                    displayId = json.getInt("displayId"),
                    apps = List(apps.length()) { index ->
                        val app = apps.getJSONObject(index)
                        SavedHostedApp(
                            packageName = app.getString("packageName"),
                            label = app.optString("label", app.getString("packageName")),
                            taskId = app.optInt("taskId", -1),
                            ownedByUser = app.optBoolean("ownedByUser", false),
                            launchUri = app.optNullableString("launchUri"),
                            restartPolicy = RestartPolicy.fromStoredValue(
                                app.optString("restartPolicy", null),
                            ),
                            profileId = app.optNullableString("profileId"),
                            restartCount = app.optInt("restartCount", 0),
                            lastRestartAt = app.optLongOrNull("lastRestartAt"),
                            missingSinceAt = app.optLongOrNull("missingSinceAt"),
                            restartGaveUp = app.optBoolean("restartGaveUp", false),
                            muted = app.optBoolean("muted", false),
                        )
                    },
                    width = json.getInt("width"),
                    height = json.getInt("height"),
                    density = json.getInt("density"),
                    startedAt = json.optLong("startedAt", System.currentTimeMillis()),
                    saverEnabled = json.optBoolean("saverEnabled", false),
                    outputIntervalMs = SaverDomain.normalizedInterval(json.optInt("outputIntervalMs", 1_000)),
                    originalWidth = json.optIntOrNull("originalWidth"),
                    originalHeight = json.optIntOrNull("originalHeight"),
                    originalDensity = json.optIntOrNull("originalDensity"),
                    profileId = json.optNullableString("profileId"),
                )
            }.getOrNull()
        }

        private fun JSONObject.optIntOrNull(name: String): Int? =
            if (isNull(name)) null else optInt(name).takeIf { it > 0 }

        private fun JSONObject.optLongOrNull(name: String): Long? =
            if (isNull(name)) null else optLong(name).takeIf { it > 0L }

        private fun JSONObject.optNullableString(name: String): String? =
            if (isNull(name)) null else optString(name).takeIf(String::isNotBlank)
    }
}

object SessionStore {
    private val sessionsKey = stringSetPreferencesKey("sessions")
    private val profilesKey = stringSetPreferencesKey("game_profiles")
    private val appLaunchLinksKey = stringSetPreferencesKey("app_launch_links")

    suspend fun saveAppLaunchLink(context: Context, packageName: String, launchUri: String?) {
        require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name: $packageName" }
        val validatedUri = if (launchUri.isNullOrBlank()) {
            null
        } else {
            when (val result = LaunchLinkDomain.validate(launchUri)) {
                is LaunchLinkValidation.Valid -> result.uri
                is LaunchLinkValidation.Invalid -> throw IllegalArgumentException(result.reason)
            }
        }
        context.sessionDataStore.edit { preferences ->
            val entries = preferences[appLaunchLinksKey].orEmpty().filterNot {
                runCatching { JSONObject(it).getString("packageName") == packageName }.getOrDefault(false)
            }.toMutableSet()
            if (validatedUri != null) {
                entries += JSONObject()
                    .put("packageName", packageName)
                    .put("launchUri", validatedUri)
                    .toString()
            }
            preferences[appLaunchLinksKey] = entries
        }
    }

    suspend fun readAppLaunchLink(context: Context, packageName: String): String? =
        context.sessionDataStore.data.first()[appLaunchLinksKey].orEmpty()
            .asSequence()
            .mapNotNull { encoded -> runCatching { JSONObject(encoded) }.getOrNull() }
            .firstOrNull { it.optString("packageName") == packageName }
            ?.optString("launchUri")
            ?.takeIf(String::isNotBlank)

    suspend fun updateAppLaunchUri(context: Context, packageName: String, launchUri: String?) {
        context.sessionDataStore.edit { preferences ->
            preferences[sessionsKey] = preferences[sessionsKey].orEmpty().mapTo(mutableSetOf()) { encoded ->
                val session = SavedSession.decode(encoded)
                if (session == null || session.apps.none { it.packageName == packageName }) {
                    encoded
                } else {
                    session.copy(
                        apps = session.apps.map { app ->
                            if (app.packageName == packageName) app.copy(launchUri = launchUri) else app
                        },
                    ).encode()
                }
            }
        }
    }

    suspend fun saveProfile(context: Context, profile: GameProfile) {
        context.sessionDataStore.edit { preferences ->
            val entries = preferences[profilesKey].orEmpty().filterNot {
                GameProfileCodec.decode(it)?.id == profile.id
            }.toMutableSet()
            entries += GameProfileCodec.encode(profile)
            preferences[profilesKey] = entries
        }
    }

    suspend fun removeProfile(context: Context, profileId: String) {
        context.sessionDataStore.edit { preferences ->
            preferences[profilesKey] = preferences[profilesKey].orEmpty().filterNot {
                GameProfileCodec.decode(it)?.id == profileId
            }.toSet()
        }
        SessionAutoStopScheduler.cancelProfile(context, profileId)
    }

    suspend fun readProfiles(context: Context): List<GameProfile> =
        context.sessionDataStore.data.first()[profilesKey].orEmpty().mapNotNull(GameProfileCodec::decode)

    suspend fun save(context: Context, session: SavedSession) {
        context.sessionDataStore.edit { preferences ->
            val entries = preferences[sessionsKey].orEmpty().filterNot {
                SavedSession.decode(it)?.displayId == session.displayId
            }.toMutableSet()
            entries += session.encode()
            preferences[sessionsKey] = entries
        }
    }

    suspend fun remove(context: Context, displayId: Int) {
        context.sessionDataStore.edit { preferences ->
            preferences[sessionsKey] = preferences[sessionsKey].orEmpty().filterNot {
                SavedSession.decode(it)?.displayId == displayId
            }.toSet()
        }
    }

    suspend fun markTaskStopped(context: Context, displayId: Int, task: DisplayTask) {
        updateSession(context, displayId) { saved ->
            saved.copy(
                apps = saved.apps.map { app ->
                    if (app.packageName == task.packageName &&
                        (app.taskId == task.taskId || app.taskId < 0)
                    ) {
                        app.copy(taskId = -1, ownedByUser = true)
                    } else {
                        app
                    }
                },
            )
        }
    }

    suspend fun markPackageStopped(context: Context, displayId: Int, packageName: String) {
        updateSession(context, displayId) { saved ->
            saved.copy(
                apps = saved.apps.map { app ->
                    if (app.packageName == packageName) app.copy(taskId = -1, ownedByUser = true) else app
                },
            )
        }
    }

    suspend fun markPackageRunning(context: Context, displayId: Int, packageName: String) {
        updateSession(context, displayId) { saved ->
            saved.copy(
                apps = saved.apps.map { app ->
                    if (app.packageName == packageName) {
                        app.copy(
                            taskId = -1,
                            ownedByUser = false,
                            restartCount = 0,
                            lastRestartAt = null,
                            missingSinceAt = null,
                            restartGaveUp = false,
                        )
                    } else {
                        app
                    }
                },
            )
        }
    }

    private suspend fun updateSession(
        context: Context,
        displayId: Int,
        transform: (SavedSession) -> SavedSession,
    ) {
        context.sessionDataStore.edit { preferences ->
            preferences[sessionsKey] = updateSavedSessionEntry(
                preferences[sessionsKey].orEmpty(),
                displayId,
                transform,
            )
        }
    }

    suspend fun read(context: Context): List<SavedSession> =
        context.sessionDataStore.data.first()[sessionsKey].orEmpty().mapNotNull(SavedSession::decode)
}
