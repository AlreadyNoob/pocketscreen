package dev.afkscreen

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

object GameAfkPackageStateStore {
    private const val PREFS = "game_afk_package_state"
    private const val BOOST_KEY = "reliability_changes"
    private const val MUTE_KEY = "mute_original_modes"
    private const val PREEXISTING_MUTE = "__preexisting_ignore__"
    private const val TAG = "AFKScreen.PackageState"
    private val appOps = listOf("RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND")

    suspend fun applyReliabilityBoost(context: Context, packageName: String): Result<Unit> =
        runCatching {
            require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name." }
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (readChanges(preferences.getString(BOOST_KEY, null))[packageName] != null) {
                reapplyStandbyBucket(context, packageName)
                return@runCatching
            }
            val current = readProtectionState(packageName)
            val plan = BackgroundProtectionDomain.planReliabilityBoost(packageName, current)
            saveChanges(preferences, packageName, plan.changes)
            try {
                for (change in plan.changes) {
                    runProtectionChange(packageName, change, apply = true)
                    check(readCurrentChangeValue(packageName, change) == change.after) {
                        "Android did not apply ${change.key}=${change.after}."
                    }
                }
                ServiceEventLog.append(
                    context,
                    "Reliability boost applied for $packageName: ${BackgroundProtectionDomain.summarizeAppliedChanges(plan.changes)}",
                )
            } catch (error: Exception) {
                ServiceEventLog.append(context, "Reliability boost partially failed for $packageName: ${error.message}")
                restoreChanges(context, packageName, plan.changes)
                throw error
            }
        }.onFailure {
            Log.e(TAG, "Could not apply reliability boost for $packageName", it)
            ServiceEventLog.append(context, "Could not apply reliability boost for $packageName: ${it.message}")
        }

    suspend fun restoreReliabilityBoost(context: Context, packageName: String): Result<Unit> =
        runCatching {
            require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name." }
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val changes = readChanges(preferences.getString(BOOST_KEY, null))[packageName].orEmpty()
            restoreChanges(context, packageName, changes)
        }.onFailure {
            Log.e(TAG, "Could not restore reliability boost for $packageName", it)
            ServiceEventLog.append(context, "Could not restore reliability boost for $packageName: ${it.message}")
        }

    suspend fun setMuted(context: Context, packageName: String, muted: Boolean): Result<Unit> =
        runCatching {
            require(LaunchLinkDomain.validatePackageName(packageName)) { "Invalid Android package name." }
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val muteModes = readStringMap(preferences.getString(MUTE_KEY, null))
            val previousMode = muteModes[packageName]
            if (muted) {
                if (previousMode != null) return@runCatching
                val oldMode = readAppOp(packageName, "PLAY_AUDIO")
                val plan = MuteProtectionDomain.planMute(oldMode)
                if (plan == null) {
                    preferences.edit()
                        .putString(MUTE_KEY, JSONObject(muteModes).put(packageName, PREEXISTING_MUTE).toString())
                        .apply()
                    return@runCatching
                }
                preferences.edit()
                    .putString(MUTE_KEY, JSONObject(muteModes).put(packageName, plan.before).toString())
                    .apply()
                ShizukuBridge.runPackageManagementCommand(
                    listOf("cmd", "appops", "set", packageName, "PLAY_AUDIO", "ignore"),
                ).getOrThrow()
                val actual = readAppOp(packageName, "PLAY_AUDIO")
                check(actual.equals(plan.after, ignoreCase = true)) {
                    "Android did not apply PLAY_AUDIO=${plan.after} (reported $actual)."
                }
                ServiceEventLog.append(
                    context,
                    "Muted $packageName with PLAY_AUDIO app-op; this also affects the app on the main display.",
                )
            } else {
                if (previousMode == null) return@runCatching
                if (previousMode == PREEXISTING_MUTE) {
                    preferences.edit()
                        .putString(MUTE_KEY, JSONObject(muteModes).remove(packageName).toString())
                        .apply()
                    ServiceEventLog.append(context, "Kept pre-existing PLAY_AUDIO mute for $packageName.")
                    return@runCatching
                }
                val actual = readAppOp(packageName, "PLAY_AUDIO")
                val restore = MuteProtectionDomain.shouldRestore(
                    ReversibleProtectionChange("appops.PLAY_AUDIO", previousMode, "ignore"),
                    actual,
                )
                if (restore) {
                    ShizukuBridge.runPackageManagementCommand(
                        listOf("cmd", "appops", "set", packageName, "PLAY_AUDIO", previousMode),
                    ).getOrThrow()
                    check(readAppOp(packageName, "PLAY_AUDIO") == previousMode) {
                        "Android did not restore PLAY_AUDIO=$previousMode."
                    }
                }
                preferences.edit().putString(MUTE_KEY, JSONObject(muteModes).remove(packageName).toString()).apply()
                ServiceEventLog.append(context, "Restored PLAY_AUDIO for $packageName.")
            }
        }.onFailure {
            Log.e(TAG, "Could not update mute state for $packageName", it)
            ServiceEventLog.append(context, "Could not update mute state for $packageName: ${it.message}")
        }

    fun isMuted(context: Context, packageName: String): Boolean =
        readStringMap(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(MUTE_KEY, null))
            .containsKey(packageName)

    suspend fun restoreOrphanedPackages(context: Context, activePackages: Set<String>) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val boosted = readChanges(preferences.getString(BOOST_KEY, null)).keys
        val muted = readStringMap(preferences.getString(MUTE_KEY, null)).keys
        (boosted + muted).filterNot { it in activePackages }.forEach { packageName ->
            if (packageName in muted) setMuted(context, packageName, false)
            if (packageName in boosted) restoreReliabilityBoost(context, packageName)
        }
    }

    private suspend fun readProtectionState(packageName: String): PackageProtectionState {
        val whitelistOutput = ShizukuBridge.runPackageManagementCommand(
            listOf("cmd", "deviceidle", "whitelist"),
        ).getOrThrow()
        val whitelisted = BackgroundProtectionDomain.isPackageWhitelisted(whitelistOutput, packageName)
        val modes = appOps.associateWith { readAppOp(packageName, it) }
        val bucketOutput = ShizukuBridge.runPackageManagementCommand(
            listOf("am", "get-standby-bucket", packageName),
        ).getOrThrow()
        val bucket = BackgroundProtectionDomain.normalizeStandbyBucket(bucketOutput) ?: "unknown"
        return PackageProtectionState(packageName, whitelisted, modes, bucket)
    }

    private suspend fun readAppOp(packageName: String, op: String): String {
        val output = ShizukuBridge.runPackageManagementCommand(
            listOf("cmd", "appops", "get", packageName, op),
        ).getOrThrow()
        val match = Regex("""(?:^|\n)\s*${Regex.escape(op)}:\s*([a-z_]+)""", RegexOption.IGNORE_CASE)
            .find(output)
        return match?.groupValues?.get(1)?.lowercase()
            ?: output.substringAfterLast(':', "default").trim().lowercase().takeIf { it.matches(Regex("[a-z_]+")) }
            ?: "default"
    }

    private suspend fun reapplyStandbyBucket(context: Context, packageName: String) {
        val currentOutput = ShizukuBridge.runPackageManagementCommand(
            listOf("am", "get-standby-bucket", packageName),
        ).getOrThrow()
        val current = BackgroundProtectionDomain.normalizeStandbyBucket(currentOutput)
        if (current != "active") {
            ShizukuBridge.runPackageManagementCommand(
                listOf("am", "set-standby-bucket", packageName, "active"),
            ).getOrThrow()
            check(
                BackgroundProtectionDomain.normalizeStandbyBucket(
                    ShizukuBridge.runPackageManagementCommand(
                        listOf("am", "get-standby-bucket", packageName),
                    ).getOrThrow(),
                ) == "active",
            ) { "Android did not apply the active standby bucket." }
            ServiceEventLog.append(context, "Re-applied active standby bucket for $packageName.")
        }
    }

    private suspend fun readCurrentChangeValue(
        packageName: String,
        change: ReversibleProtectionChange,
    ): String = when (change.key) {
        "deviceidle.whitelist" -> {
            val output = ShizukuBridge.runPackageManagementCommand(
                listOf("cmd", "deviceidle", "whitelist"),
            ).getOrThrow()
            if (BackgroundProtectionDomain.isPackageWhitelisted(output, packageName)) {
                "+$packageName"
            } else {
                "-$packageName"
            }
        }
        "standby.bucket" -> BackgroundProtectionDomain.normalizeStandbyBucket(
            ShizukuBridge.runPackageManagementCommand(
                listOf("am", "get-standby-bucket", packageName),
            ).getOrThrow(),
        ) ?: "unknown"
        else -> readAppOp(packageName, change.key.removePrefix("appops."))
    }

    private suspend fun runProtectionChange(
        packageName: String,
        change: ReversibleProtectionChange,
        apply: Boolean,
    ) {
        when (change.key) {
            "deviceidle.whitelist" -> ShizukuBridge.runPackageManagementCommand(
                listOf("cmd", "deviceidle", "whitelist", (if (apply) "+" else "-") + packageName),
            ).getOrThrow()
            "standby.bucket" -> ShizukuBridge.runPackageManagementCommand(
                listOf(
                    "am",
                    "set-standby-bucket",
                    packageName,
                    if (apply) change.after else change.before ?: "active",
                ),
            ).getOrThrow()
            else -> {
                val op = change.key.removePrefix("appops.")
                val value = if (apply) change.after else change.before ?: "default"
                ShizukuBridge.runPackageManagementCommand(
                    listOf("cmd", "appops", "set", packageName, op, value),
                ).getOrThrow()
            }
        }
    }

    private suspend fun restoreChanges(
        context: Context,
        packageName: String,
        changes: List<ReversibleProtectionChange>,
    ) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val remaining = mutableListOf<ReversibleProtectionChange>()
        changes.asReversed().forEach { change ->
            try {
                val current = readCurrentChangeValue(packageName, change)
                if (current == change.after) {
                    runProtectionChange(packageName, change, apply = false)
                } else {
                    ServiceEventLog.append(context, "Skipped restoring ${change.key} for $packageName because it changed externally.")
                }
            } catch (error: Exception) {
                remaining += change
                ServiceEventLog.append(context, "Could not restore ${change.key} for $packageName: ${error.message}")
            }
        }
        val all = readChanges(preferences.getString(BOOST_KEY, null)).toMutableMap()
        if (remaining.isEmpty()) all.remove(packageName) else all[packageName] = remaining
        preferences.edit().putString(BOOST_KEY, encodeChanges(all)).apply()
    }

    private fun saveChanges(
        preferences: android.content.SharedPreferences,
        packageName: String,
        changes: List<ReversibleProtectionChange>,
    ) {
        val all = readChanges(preferences.getString(BOOST_KEY, null)).toMutableMap()
        all[packageName] = changes
        preferences.edit().putString(BOOST_KEY, encodeChanges(all)).apply()
    }

    private fun encodeChanges(changes: Map<String, List<ReversibleProtectionChange>>): String =
        JSONObject().apply {
            changes.forEach { (packageName, items) ->
                put(packageName, JSONArray().apply {
                    items.forEach { change ->
                        put(JSONObject()
                            .put("key", change.key)
                            .put("before", change.before ?: JSONObject.NULL)
                            .put("after", change.after))
                    }
                })
            }
        }.toString()

    private fun readChanges(value: String?): Map<String, List<ReversibleProtectionChange>> {
        val json = runCatching { JSONObject(value.orEmpty()) }.getOrNull() ?: return emptyMap()
        return buildMap {
            json.keys().forEach { packageName ->
                val items = json.optJSONArray(packageName) ?: return@forEach
                put(packageName, List(items.length()) { index ->
                    val item = items.getJSONObject(index)
                    ReversibleProtectionChange(
                        item.getString("key"),
                        item.optString("before").takeUnless { item.isNull("before") || it.isBlank() },
                        item.getString("after"),
                    )
                })
            }
        }
    }

    private fun readStringMap(value: String?): Map<String, String> {
        val json = runCatching { JSONObject(value.orEmpty()) }.getOrNull() ?: return emptyMap()
        return buildMap {
            json.keys().forEach { key -> json.optString(key).takeIf(String::isNotBlank)?.let { put(key, it) } }
        }
    }
}
