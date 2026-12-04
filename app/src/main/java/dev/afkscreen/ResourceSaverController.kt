package dev.afkscreen

import android.content.Context
import android.os.Build
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ResourceSaverController(
    context: Context,
    private val execute: suspend (List<String>) -> Result<String> = ShizukuBridge::runPackageManagementCommand,
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val log: (String) -> Unit = { ServiceEventLog.append(context, it) },
) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val activePackagesByDisplay = mutableMapOf<Int, MutableSet<String>>()

    suspend fun startSession(displayId: Int, packageName: String, settings: ResourceSaverSettings) {
        if (!ResourceSaverDomain.validatePackageName(packageName)) {
            log("Resource Saver skipped invalid package name on display $displayId.")
            return
        }
        mutex.withLock {
            val activePackages = activePackagesByDisplay.getOrPut(displayId) { mutableSetOf() }
            val normalized = ResourceSaverDomain.normalized(settings)
            if (!normalized.gameModeEnabled && !normalized.standbyBucketEnabled && !normalized.compactionEnabled) {
                activePackages.remove(packageName)
                if (activePackagesByDisplay.values.none { packageName in it }) restore(packageName)
                return@withLock
            }
            if (!activePackages.add(packageName)) return@withLock
            if (normalized.gameModeEnabled) {
                if (sdkInt < Build.VERSION_CODES.S) {
                    applyGameMode(packageName, normalized)
                } else if (capturePreviousGameMode(packageName)) {
                    applyGameMode(packageName, normalized)
                } else {
                    storeStatus(
                        packageName,
                        GAME_MODE,
                        ResourceSaverResult.NotConfirmed(
                            "Previous Game Mode could not be read; no change was made.",
                        ),
                    )
                }
            }
            if (normalized.standbyBucketEnabled) {
                if (sdkInt < Build.VERSION_CODES.P) {
                    applyStandbyBucket(packageName)
                } else if (capturePreviousStandbyBucket(packageName)) {
                    applyStandbyBucket(packageName)
                } else {
                    storeStatus(
                        packageName,
                        STANDBY,
                        ResourceSaverResult.NotConfirmed(
                            "Previous standby bucket could not be read; no change was made.",
                        ),
                    )
                }
            }
            if (normalized.compactionEnabled && sdkInt < Build.VERSION_CODES.R) {
                storeStatus(
                    packageName,
                    COMPACTION,
                    ResourceSaverResult.Unsupported("Unsupported on this Android version."),
                )
            } else if (normalized.compactionEnabled && normalized.compactionIntervalMinutes > 0) {
                val key = lastCompactionKey(packageName)
                if (!preferences.contains(key)) preferences.edit().putLong(key, System.currentTimeMillis()).apply()
                storeStatus(
                    packageName,
                    COMPACTION,
                    ResourceSaverResult.NotConfirmed(
                        "Scheduled every ${normalized.compactionIntervalMinutes} minutes; compaction cannot be read back reliably.",
                    ),
                )
            }
        }
    }

    suspend fun onGameRestarted(packageName: String, settings: ResourceSaverSettings) {
        if (!ResourceSaverDomain.validatePackageName(packageName)) return
        mutex.withLock {
            val normalized = ResourceSaverDomain.normalized(settings)
            if (normalized.gameModeEnabled) {
                if (sdkInt < Build.VERSION_CODES.S || capturePreviousGameMode(packageName)) {
                    applyGameMode(packageName, normalized)
                } else {
                    storeStatus(
                        packageName,
                        GAME_MODE,
                        ResourceSaverResult.NotConfirmed(
                            "Previous Game Mode could not be read; no change was made.",
                        ),
                    )
                }
            }
        }
    }

    suspend fun tickSession(
        displayId: Int,
        packageName: String,
        settings: ResourceSaverSettings,
        saverEnabled: Boolean,
        viewerOpen: Boolean,
        deviceInUse: Boolean,
    ) {
        if (!ResourceSaverDomain.validatePackageName(packageName)) return
        mutex.withLock {
            activePackagesByDisplay.getOrPut(displayId) { mutableSetOf() }.add(packageName)
            val normalized = ResourceSaverDomain.normalized(settings)
            val now = System.currentTimeMillis()
            if (normalized.standbyBucketEnabled &&
                now - maxOf(
                    preferences.getLong(lastStandbyKey(packageName), 0L),
                    preferences.getLong(lastStandbyAttemptKey(packageName), 0L),
                ) >= STANDBY_REAPPLY_INTERVAL_MS
            ) {
                if (sdkInt < Build.VERSION_CODES.P ||
                    capturePreviousStandbyBucket(packageName)
                ) {
                    applyStandbyBucket(packageName)
                }
            }
            val saverMode = SaverDomain.effectiveMode(saverEnabled, viewerOpen)
            val intervalMs = ResourceSaverDomain.compactIntervalMs(normalized)
            if (normalized.compactionEnabled && intervalMs > 0 &&
                saverMode != SaverSessionMode.VIEWER_TEMPORARY_NORMAL &&
                !deviceInUse &&
                now - preferences.getLong(lastCompactionKey(packageName), now) >= intervalMs
            ) {
                compact(packageName)
            }
        }
    }

    suspend fun stopSession(displayId: Int, packageNames: Set<String>) {
        mutex.withLock {
            val trackedPackages = activePackagesByDisplay.remove(displayId).orEmpty()
            val packages = (packageNames + trackedPackages).filter(ResourceSaverDomain::validatePackageName)
            packages.distinct().forEach { packageName ->
                if (activePackagesByDisplay.values.none { packageName in it }) restore(packageName)
            }
        }
    }

    fun status(packageName: String, technique: String): String =
        if (!ResourceSaverDomain.validatePackageName(packageName) || technique !in TECHNIQUES) {
            ""
        } else {
            preferences.getString(statusKey(packageName, technique), "").orEmpty()
        }

    private suspend fun capturePreviousGameMode(packageName: String): Boolean {
        val capturedKey = gameModeCapturedKey(packageName)
        if (preferences.getBoolean(capturedKey, false)) {
            val expected = preferences.getString(expectedGameModeKey(packageName), "")
                ?.takeIf(String::isNotBlank)
                ?.let { mode ->
                    ResourceSaverPreviousGameMode(
                        mode,
                        preferences.getFloat(expectedGameDownscaleKey(packageName), -1f)
                            .takeIf { preferences.contains(expectedGameDownscaleKey(packageName)) },
                        preferences.getInt(expectedGameFpsKey(packageName), -1).takeIf { it > 0 },
                    )
                }
            if (expected == null ||
                !ResourceSaverDomain.gameModeStateMatches(readGameMode(packageName), packageName, expected)
            ) {
                storeStatus(
                    packageName,
                    GAME_MODE,
                    ResourceSaverResult.Conflicted(
                        "The saved Game Mode state no longer matches VScreen's applied value; no change was made.",
                    ),
                )
                return false
            }
            return ResourceSaverDomain.hasRestorableGameMode(
                ResourceSaverPreviousGameMode(
                    mode = preferences.getString(previousGameModeKey(packageName), ""),
                    downscale = preferences.getFloat(previousGameDownscaleKey(packageName), -1f)
                        .takeIf { preferences.contains(previousGameDownscaleKey(packageName)) },
                    fps = preferences.getInt(previousGameFpsKey(packageName), -1).takeIf { it > 0 },
                ),
            )
        }
        val previous = runCommand(ResourceSaverDomain.gameModeDumpCommand())
            .getOrNull()
            ?.let { ResourceSaverDomain.parsePreviousGameModeState(it, packageName) }
        if (previous == null || !ResourceSaverDomain.hasRestorableGameMode(previous)) {
            storeStatus(
                packageName,
                GAME_MODE,
                ResourceSaverResult.NotConfirmed(
                    "Android did not report the previous Game Mode; no change was made.",
                ),
            )
            return false
        }
        val editor = preferences.edit()
            .putBoolean(capturedKey, true)
            .putString(previousGameModeKey(packageName), requireNotNull(previous.mode))
            .putInt(previousGameFpsKey(packageName), previous.fps ?: -1)
        if (previous.downscale != null) {
            editor.putFloat(previousGameDownscaleKey(packageName), previous.downscale)
        } else {
            editor.remove(previousGameDownscaleKey(packageName))
        }
        check(editor.commit()) { "Could not persist the previous Game Mode before changing it." }
        log(
            "Resource Saver captured previous Game Mode for $packageName: " +
                "${previous.mode ?: "unknown"}, downscale=${previous.downscale ?: "unknown"}, fps=${previous.fps ?: "unknown"}.",
        )
        return true
    }

    private suspend fun capturePreviousStandbyBucket(packageName: String): Boolean {
        val capturedKey = standbyCapturedKey(packageName)
        if (preferences.getBoolean(capturedKey, false)) {
            val expected = preferences.getString(expectedStandbyKey(packageName), null)
            val actual = runCommand(ResourceSaverDomain.standbyReadCommand(packageName))
                .getOrNull()?.let(ResourceSaverDomain::parseStandbyBucket)
            if (expected == null || actual != expected) {
                storeStatus(
                    packageName,
                    STANDBY,
                    ResourceSaverResult.Conflicted(
                        "The saved standby bucket no longer matches VScreen's applied value; no change was made.",
                    ),
                )
                return false
            }
            return ResourceSaverDomain.isKnownStandbyBucket(
                preferences.getString(previousStandbyKey(packageName), ""),
            )
        }
        val previousBucket = runCommand(ResourceSaverDomain.standbyReadCommand(packageName))
            .getOrNull()
            ?.let(ResourceSaverDomain::parseStandbyBucket)
        preferences.edit().putLong(lastStandbyAttemptKey(packageName), System.currentTimeMillis()).apply()
        if (!ResourceSaverDomain.isKnownStandbyBucket(previousBucket)) {
            storeStatus(
                packageName,
                STANDBY,
                ResourceSaverResult.NotConfirmed(
                    "Android did not report a recognized previous standby bucket; no change was made.",
                ),
            )
            return false
        }
        val saved = preferences.edit()
            .putBoolean(capturedKey, true)
            .putString(previousStandbyKey(packageName), previousBucket!!)
            .commit()
        check(saved) { "Could not persist the previous standby bucket before changing it." }
        log("Resource Saver captured previous standby bucket for $packageName: ${previousBucket ?: "unknown"}.")
        return true
    }

    private suspend fun applyGameMode(packageName: String, settings: ResourceSaverSettings) {
        if (sdkInt < Build.VERSION_CODES.S) {
            storeStatus(packageName, GAME_MODE, ResourceSaverResult.Unsupported("Unsupported on this Android version."))
            return
        }
        val help = runCommand(ResourceSaverDomain.gameModeHelpCommand())
        val supportsExtended = help.getOrNull()?.let(ResourceSaverDomain::parseGameModeHelp) == true
        val command = if (supportsExtended) {
            ResourceSaverDomain.gameModeExtendedCommand(packageName, settings)
        } else {
            ResourceSaverDomain.gameModeFallbackCommand(packageName)
        }
        persistExpectedGameMode(
            packageName,
            ResourceSaverPreviousGameMode(
                mode = "battery",
                downscale = settings.downscale.takeIf { supportsExtended },
                fps = settings.fps.takeIf { supportsExtended },
            ),
        )
        val applied = runCommand(command)
        if (applied.isFailure && supportsExtended &&
            ResourceSaverDomain.isUnsupportedOutput(applied.exceptionOrNull()?.message.orEmpty())
        ) {
            applyLegacyGameMode(packageName)
            return
        }
        if (applied.isFailure) {
            val output = applied.exceptionOrNull()?.message.orEmpty()
            storeStatus(
                packageName,
                GAME_MODE,
                if (ResourceSaverDomain.isUnsupportedOutput(output)) {
                    ResourceSaverResult.Unsupported(output)
                } else {
                    ResourceSaverResult.Failed(output)
                },
            )
            return
        }
        val readback = readGameMode(packageName)
        storeStatus(
            packageName,
            GAME_MODE,
            if (supportsExtended) {
                ResourceSaverDomain.parseGameModeResult(packageName, settings, readback)
            } else {
                ResourceSaverDomain.parseGameModeFallbackResult(packageName, readback)
            },
        )
    }

    private suspend fun applyLegacyGameMode(packageName: String) {
        persistExpectedGameMode(packageName, ResourceSaverPreviousGameMode("battery", null, null))
        val result = runCommand(ResourceSaverDomain.gameModeFallbackCommand(packageName))
        if (result.isFailure) {
            val output = result.exceptionOrNull()?.message.orEmpty()
            storeStatus(
                packageName,
                GAME_MODE,
                if (ResourceSaverDomain.isUnsupportedOutput(output)) {
                    ResourceSaverResult.Unsupported(output)
                } else {
                    ResourceSaverResult.Failed(output)
                },
            )
            return
        }
        storeStatus(
            packageName,
            GAME_MODE,
            ResourceSaverDomain.parseGameModeFallbackResult(packageName, readGameMode(packageName)),
        )
    }

    private suspend fun readGameMode(packageName: String): String {
        runCommand(ResourceSaverDomain.gameModeReadbackCommand(packageName))
        return runCommand(ResourceSaverDomain.gameModeDumpCommand()).getOrNull().orEmpty()
    }

    private suspend fun applyStandbyBucket(packageName: String) {
        if (sdkInt < Build.VERSION_CODES.P) {
            storeStatus(packageName, STANDBY, ResourceSaverResult.Unsupported("Unsupported on this Android version."))
            return
        }
        check(
            preferences.edit().putString(expectedStandbyKey(packageName), "rare").commit(),
        ) { "Could not persist the intended standby bucket before changing it." }
        val setResult = runCommand(ResourceSaverDomain.standbySetCommand(packageName, "rare"))
        if (setResult.isFailure) {
            val output = setResult.exceptionOrNull()?.message.orEmpty()
            storeStatus(
                packageName,
                STANDBY,
                if (ResourceSaverDomain.isUnsupportedOutput(output)) {
                    ResourceSaverResult.Unsupported(output)
                } else {
                    ResourceSaverResult.Failed(output)
                },
            )
            return
        }
        val readback = runCommand(ResourceSaverDomain.standbyReadCommand(packageName))
        storeStatus(
            packageName,
            STANDBY,
            readback.fold(
                onSuccess = ResourceSaverDomain::parseStandbyResult,
                onFailure = { ResourceSaverResult.Failed(it.message.orEmpty()) },
            ),
        )
        preferences.edit().putLong(lastStandbyKey(packageName), System.currentTimeMillis()).apply()
    }

    private suspend fun compact(packageName: String) {
        if (sdkInt < Build.VERSION_CODES.R) {
            storeStatus(
                packageName,
                COMPACTION,
                ResourceSaverResult.Unsupported("Unsupported on this Android version."),
            )
            return
        }
        val primary = runCommand(ResourceSaverDomain.activityCompactionCommand(packageName))
        val primaryOutput = primary.getOrElse { it.message.orEmpty() }
        val result = if (ResourceSaverDomain.isUnsupportedOutput(primaryOutput)) {
            runCommand(ResourceSaverDomain.amCompactionCommand(packageName))
        } else {
            primary
        }
        val output = result.getOrElse { it.message.orEmpty() }
        storeStatus(
            packageName,
            COMPACTION,
            ResourceSaverDomain.parseCompactionResult(result.isSuccess, output),
        )
        preferences.edit().putLong(lastCompactionKey(packageName), System.currentTimeMillis()).apply()
    }

    private suspend fun restore(packageName: String) {
        if (preferences.getBoolean(gameModeCapturedKey(packageName), false)) {
            val previousMode = preferences.getString(previousGameModeKey(packageName), "")
                ?.takeIf(String::isNotBlank)
            val previous = ResourceSaverPreviousGameMode(
                mode = previousMode,
                downscale = if (preferences.contains(previousGameDownscaleKey(packageName))) {
                    preferences.getFloat(previousGameDownscaleKey(packageName), 0.5f)
                } else {
                    null
                },
                fps = preferences.getInt(previousGameFpsKey(packageName), -1).takeIf { it > 0 },
            )
            val expected = preferences.getString(expectedGameModeKey(packageName), "")
                ?.takeIf(String::isNotBlank)
                ?.let { mode ->
                    ResourceSaverPreviousGameMode(
                        mode,
                        preferences.getFloat(expectedGameDownscaleKey(packageName), -1f)
                            .takeIf { preferences.contains(expectedGameDownscaleKey(packageName)) },
                        preferences.getInt(expectedGameFpsKey(packageName), -1)
                            .takeIf { it > 0 },
                    )
                }
            val readback = readGameMode(packageName)
            val restoreResult = when {
                previous.mode == null -> ResourceSaverResult.NotConfirmed(
                    "The prior Game Mode was not readable; no safe restore value is known.",
                )
                expected == null -> ResourceSaverResult.NotConfirmed(
                    "The intended Game Mode value was not recorded; no restore was attempted.",
                )
                ResourceSaverDomain.gameModeStateMatches(readback, packageName, previous) ->
                    ResourceSaverResult.Restored
                !ResourceSaverDomain.gameModeStateMatches(readback, packageName, expected) ->
                    ResourceSaverResult.Conflicted(
                        "Android's current Game Mode differs from VScreen's applied value; it was preserved.",
                    )
                else -> {
                    val result = runCommand(ResourceSaverDomain.restoreGameModeCommand(packageName, previous))
                    when {
                        result.isFailure -> ResourceSaverResult.Failed(result.exceptionOrNull()?.message.orEmpty())
                        previous.mode == null -> ResourceSaverResult.NotConfirmed(
                            "The prior Game Mode was not readable; no safe restore value is known.",
                        )
                        ResourceSaverDomain.gameModeStateMatches(readGameMode(packageName), packageName, previous) ->
                            ResourceSaverResult.Restored
                        else -> ResourceSaverResult.NotConfirmed(
                            "Android did not confirm the prior Game Mode after restoration.",
                        )
                    }
                }
            }
            storeStatus(packageName, GAME_MODE, restoreResult)
            if (restoreResult is ResourceSaverResult.Restored) {
                preferences.edit()
                    .remove(gameModeCapturedKey(packageName))
                    .remove(previousGameModeKey(packageName))
                    .remove(previousGameDownscaleKey(packageName))
                    .remove(previousGameFpsKey(packageName))
                    .remove(expectedGameModeKey(packageName))
                    .remove(expectedGameDownscaleKey(packageName))
                    .remove(expectedGameFpsKey(packageName))
                    .apply()
            }
        }
        if (preferences.getBoolean(standbyCapturedKey(packageName), false)) {
            val previousBucket = preferences.getString(previousStandbyKey(packageName), "").orEmpty()
            val expectedBucket = preferences.getString(expectedStandbyKey(packageName), null)
            val actualBucket = runCommand(ResourceSaverDomain.standbyReadCommand(packageName))
                .getOrNull()?.let(ResourceSaverDomain::parseStandbyBucket)
            val restoreResult = if (previousBucket !in ResourceSaverDomain.STANDBY_BUCKETS) {
                ResourceSaverResult.NotConfirmed("The previous standby bucket was not readable; no restore value is known.")
            } else if (actualBucket == previousBucket) {
                ResourceSaverResult.Restored
            } else if (expectedBucket == null) {
                ResourceSaverResult.NotConfirmed(
                    "The intended standby bucket was not recorded; no restore was attempted.",
                )
            } else if (actualBucket != expectedBucket) {
                ResourceSaverResult.Conflicted(
                    "Android's current standby bucket differs from VScreen's applied value; it was preserved.",
                )
            } else {
                val commandResult = runCommand(ResourceSaverDomain.standbySetCommand(packageName, previousBucket))
                if (commandResult.isFailure) {
                    ResourceSaverResult.Failed(commandResult.exceptionOrNull()?.message.orEmpty())
                } else {
                    val readback = runCommand(ResourceSaverDomain.standbyReadCommand(packageName))
                    val actual = readback.getOrNull()?.let(ResourceSaverDomain::parseStandbyBucket)
                    if (actual == previousBucket) ResourceSaverResult.Restored
                    else ResourceSaverResult.NotConfirmed(
                        "Android reports ${actual ?: "an unknown bucket"} after restoring $previousBucket.",
                    )
                }
            }
            storeStatus(packageName, STANDBY, restoreResult)
            if (restoreResult is ResourceSaverResult.Restored) {
                preferences.edit()
                    .remove(standbyCapturedKey(packageName))
                    .remove(previousStandbyKey(packageName))
                    .remove(expectedStandbyKey(packageName))
                    .apply()
            }
        }
        preferences.edit()
            .remove(lastCompactionKey(packageName))
            .remove(lastStandbyKey(packageName))
            .remove(lastStandbyAttemptKey(packageName))
            .apply()
    }

    private fun persistExpectedGameMode(
        packageName: String,
        expected: ResourceSaverPreviousGameMode,
    ) {
        val editor = preferences.edit()
            .putString(expectedGameModeKey(packageName), expected.mode.orEmpty())
        if (expected.downscale == null) {
            editor.remove(expectedGameDownscaleKey(packageName))
        } else {
            editor.putFloat(expectedGameDownscaleKey(packageName), expected.downscale)
        }
        if (expected.fps == null) {
            editor.remove(expectedGameFpsKey(packageName))
        } else {
            editor.putInt(expectedGameFpsKey(packageName), expected.fps)
        }
        check(editor.commit()) { "Could not persist the intended Game Mode before changing it." }
    }

    private suspend fun runCommand(arguments: List<String>): Result<String> {
        val text = arguments.joinToString(" ")
        return try {
            execute(arguments).also { result ->
                log("Resource Saver command `$text`: ${result.fold(
                    onSuccess = { it.take(MAX_LOG_OUTPUT).ifBlank { "completed" } },
                    onFailure = { "failed: ${it.message}" },
                )}")
            }
        } catch (error: Exception) {
            log("Resource Saver command `$text` failed: ${error.message}")
            Result.failure(error)
        }
    }

    private fun storeStatus(packageName: String, technique: String, result: ResourceSaverResult) {
        val text = ResourceSaverDomain.resultText(result)
        preferences.edit().putString(statusKey(packageName, technique), text).apply()
        log("Resource Saver $technique for $packageName: $text.")
    }

    private fun statusKey(packageName: String, technique: String) = "status_${packageName}_$technique"
    private fun gameModeCapturedKey(packageName: String) = "game_mode_captured_$packageName"
    private fun previousGameModeKey(packageName: String) = "previous_game_mode_$packageName"
    private fun previousGameDownscaleKey(packageName: String) = "previous_game_downscale_$packageName"
    private fun previousGameFpsKey(packageName: String) = "previous_game_fps_$packageName"
    private fun expectedGameModeKey(packageName: String) = "expected_game_mode_$packageName"
    private fun expectedGameDownscaleKey(packageName: String) = "expected_game_downscale_$packageName"
    private fun expectedGameFpsKey(packageName: String) = "expected_game_fps_$packageName"
    private fun expectedStandbyKey(packageName: String) = "expected_standby_$packageName"
    private fun standbyCapturedKey(packageName: String) = "standby_captured_$packageName"
    private fun previousStandbyKey(packageName: String) = "previous_standby_$packageName"
    private fun lastCompactionKey(packageName: String) = "last_compaction_$packageName"
    private fun lastStandbyKey(packageName: String) = "last_standby_$packageName"
    private fun lastStandbyAttemptKey(packageName: String) = "last_standby_attempt_$packageName"

    private companion object {
        const val PREFERENCES = "resource_saver"
        const val GAME_MODE = "game_mode"
        const val COMPACTION = "compaction"
        const val STANDBY = "standby"
        const val STANDBY_REAPPLY_INTERVAL_MS = 3 * 60_000L
        const val MAX_LOG_OUTPUT = 280
        val TECHNIQUES = setOf(GAME_MODE, COMPACTION, STANDBY)
    }
}
