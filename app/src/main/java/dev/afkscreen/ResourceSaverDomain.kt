package dev.afkscreen

data class ResourceSaverSettings(
    val gameModeEnabled: Boolean = false,
    val downscale: Float = 0.5f,
    val fps: Int = 30,
    val compactionEnabled: Boolean = false,
    val compactionIntervalMinutes: Int = 10,
    val standbyBucketEnabled: Boolean = false,
)

sealed interface ResourceSaverResult {
    data object Applied : ResourceSaverResult
    data object Restored : ResourceSaverResult
    data class Conflicted(val reason: String) : ResourceSaverResult
    data class NotConfirmed(val reason: String) : ResourceSaverResult
    data class Unsupported(val reason: String) : ResourceSaverResult
    data class Failed(val reason: String) : ResourceSaverResult
}

data class ResourceSaverPreviousGameMode(
    val mode: String?,
    val downscale: Float?,
    val fps: Int?,
)

object ResourceSaverDomain {
    val downscaleValues = listOf(0.3f, 0.35f, 0.4f, 0.45f, 0.5f, 0.55f, 0.6f, 0.7f, 0.8f, 0.9f)
    val fpsValues = listOf(30, 45, 60, 90, 120)
    val compactionIntervalsMinutes = listOf(0, 5, 10, 30)

    private val packageNamePattern =
        Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun validatePackageName(packageName: String): Boolean = packageNamePattern.matches(packageName)

    fun normalized(settings: ResourceSaverSettings): ResourceSaverSettings = settings.copy(
        downscale = nearest(settings.downscale, downscaleValues),
        fps = nearest(settings.fps, fpsValues),
        compactionIntervalMinutes = nearest(settings.compactionIntervalMinutes, compactionIntervalsMinutes),
    )

    fun gameModeExtendedCommand(packageName: String, settings: ResourceSaverSettings): List<String> {
        val normalized = normalized(settings)
        return gameModeStateCommand(packageName, "battery", normalized.downscale, normalized.fps)
    }

    fun gameModeStateCommand(
        packageName: String,
        mode: String,
        downscale: Float,
        fps: Int,
    ): List<String> {
        requireValidPackage(packageName)
        require(mode in GAME_MODES) { "Unsupported Game Mode." }
        val normalizedScale = nearest(downscale, downscaleValues)
        val normalizedFps = nearest(fps, fpsValues)
        return listOf(
            "cmd", "game", "set", "--mode", mode,
            "--downscale", normalizedScale.toString(),
            "--fps", normalizedFps.toString(),
            packageName,
        )
    }

    fun gameModeFallbackCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("cmd", "game", "mode", "battery", packageName)
    }

    fun gameModeHelpCommand(): List<String> = listOf("cmd", "game")

    fun commandText(arguments: List<String>): String = arguments.joinToString(" ")

    fun gameModeExtendedCommandText(packageName: String, settings: ResourceSaverSettings): String =
        commandText(gameModeExtendedCommand(packageName, settings))

    fun gameModeStateCommandText(packageName: String, mode: String, downscale: Float, fps: Int): String =
        commandText(gameModeStateCommand(packageName, mode, downscale, fps))

    fun gameModeFallbackCommandText(packageName: String): String =
        commandText(gameModeFallbackCommand(packageName))

    fun activityCompactionCommandText(packageName: String): String =
        commandText(activityCompactionCommand(packageName))

    fun amCompactionCommandText(packageName: String): String =
        commandText(amCompactionCommand(packageName))

    fun standbySetCommandText(packageName: String, bucket: String): String =
        commandText(standbySetCommand(packageName, bucket))

    fun gameModeHelpCommandText(): String = commandText(gameModeHelpCommand())

    fun gameModeReadbackCommandText(packageName: String): String =
        commandText(gameModeReadbackCommand(packageName))

    fun gameModeDumpCommandText(): String = commandText(gameModeDumpCommand())

    fun gameModeResetCommandText(packageName: String): String =
        commandText(gameModeResetCommand(packageName))

    fun standbyReadCommandText(packageName: String): String = commandText(standbyReadCommand(packageName))

    fun gameModeReadbackCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("cmd", "game", "list-configs", packageName)
    }

    fun gameModeDumpCommand(): List<String> = listOf("dumpsys", "game")

    fun gameModeResetCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("cmd", "game", "reset", packageName)
    }

    fun restoreGameModeCommand(packageName: String, previousMode: String?): List<String> {
        requireValidPackage(packageName)
        val mode = previousMode?.lowercase()?.takeIf { it in GAME_MODES }
        return if (mode == null) {
            gameModeResetCommand(packageName)
        } else {
            listOf("cmd", "game", "mode", mode, packageName)
        }
    }

    fun activityCompactionCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("cmd", "activity", "compact", "full", packageName)
    }

    fun amCompactionCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("am", "compact", "full", packageName)
    }

    fun standbyReadCommand(packageName: String): List<String> {
        requireValidPackage(packageName)
        return listOf("am", "get-standby-bucket", packageName)
    }

    fun standbySetCommand(packageName: String, bucket: String): List<String> {
        requireValidPackage(packageName)
        require(bucket in STANDBY_BUCKETS) { "Unsupported standby bucket." }
        return listOf("am", "set-standby-bucket", packageName, bucket)
    }

    fun compactIntervalMs(settings: ResourceSaverSettings): Long =
        normalized(settings).compactionIntervalMinutes * 60_000L

    fun parseGameModeHelp(output: String): Boolean =
        output.contains("--downscale", ignoreCase = true) &&
            output.contains("--fps", ignoreCase = true)

    fun parseGameModeResult(
        packageName: String,
        settings: ResourceSaverSettings,
        readback: String,
    ): ResourceSaverResult = parseGameModeStateResult(
        packageName,
        "battery",
        normalized(settings).downscale,
        normalized(settings).fps,
        readback,
    )

    fun parseGameModeStateResult(
        packageName: String,
        expectedMode: String,
        expectedDownscale: Float,
        expectedFps: Int,
        readback: String,
    ): ResourceSaverResult {
        if (!validatePackageName(packageName)) {
            return ResourceSaverResult.Failed("Invalid package name.")
        }
        val mode = expectedMode.lowercase().takeIf { it in GAME_MODES }
            ?: return ResourceSaverResult.Failed("Invalid Game Mode.")
        val downscale = nearest(expectedDownscale, downscaleValues)
        val fps = nearest(expectedFps, fpsValues)
        val packageBlock = packageBlock(readback, packageName)
            ?: return ResourceSaverResult.NotConfirmed("Android did not report this package's active game mode.")
        val modeConfirmed = Regex("""\bmode\s*[=:]\s*${Regex.escape(mode)}\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn(packageBlock) || Regex(
            """\bgame\s*mode\s*[=:]\s*${Regex.escape(mode)}\b""",
            RegexOption.IGNORE_CASE,
        )
            .containsMatchIn(packageBlock)
        val scale = downscale.toString()
        val scaleConfirmed = Regex(
            """\bdownscale(?:Factor)?\s*[=:]\s*${Regex.escape(scale)}\b""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(packageBlock)
        val fpsConfirmed = Regex(
            """\bfps\s*[=:]\s*${fps}\b""",
            RegexOption.IGNORE_CASE,
        ).containsMatchIn(packageBlock)
        return if (modeConfirmed && scaleConfirmed && fpsConfirmed) {
            ResourceSaverResult.Applied
        } else {
            ResourceSaverResult.NotConfirmed("Requested mode, downscale, and FPS were not all present in Android's readback.")
        }
    }

    fun parseGameModeFallbackResult(packageName: String, readback: String): ResourceSaverResult {
        return when (val modeResult = parseGameModeModeResult(packageName, "battery", readback)) {
            ResourceSaverResult.Applied -> ResourceSaverResult.NotConfirmed(
                "Battery mode is confirmed, but legacy syntax cannot apply the selected downscale and FPS.",
            )
            else -> modeResult
        }
    }

    fun parseGameModeModeResult(
        packageName: String,
        expectedMode: String,
        readback: String,
    ): ResourceSaverResult {
        if (!validatePackageName(packageName)) {
            return ResourceSaverResult.Failed("Invalid package name.")
        }
        val mode = expectedMode.lowercase().takeIf { it in GAME_MODES }
            ?: return ResourceSaverResult.Failed("Invalid Game Mode restore value.")
        val packageBlock = packageBlock(readback, packageName)
            ?: return ResourceSaverResult.NotConfirmed("Android did not report this package's active game mode.")
        val modeConfirmed =
            Regex("""\bmode\s*[=:]\s*${Regex.escape(mode)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(packageBlock) ||
                Regex(
                    """\bgame\s*mode\s*[=:]\s*${Regex.escape(mode)}\b""",
                    RegexOption.IGNORE_CASE,
                ).containsMatchIn(packageBlock)
        return if (modeConfirmed) ResourceSaverResult.Applied
        else ResourceSaverResult.NotConfirmed("Android's readback did not confirm $mode mode.")
    }

    fun parseStandbyResult(readback: String): ResourceSaverResult {
        val bucket = parseStandbyBucket(readback)
            ?: return ResourceSaverResult.NotConfirmed("Android did not report a recognized standby bucket.")
        return if (bucket == "rare") ResourceSaverResult.Applied else {
            ResourceSaverResult.NotConfirmed("Android reports standby bucket $bucket instead of rare.")
        }
    }

    fun parseStandbyBucket(output: String): String? {
        val value = output.trim().lineSequence().firstOrNull()?.trim()?.lowercase()
            ?.removePrefix("bucket:")?.trim()
        return when (value) {
            "10" -> "active"
            "20" -> "working_set"
            "30" -> "frequent"
            "40" -> "rare"
            "45" -> "restricted"
            "50" -> "never"
            else -> value?.takeIf { it in STANDBY_BUCKETS }
        }
    }

    fun parsePreviousGameMode(output: String, packageName: String): String? =
        parsePreviousGameModeState(output, packageName).mode

    fun parsePreviousGameModeState(output: String, packageName: String): ResourceSaverPreviousGameMode {
        if (!validatePackageName(packageName)) return ResourceSaverPreviousGameMode(null, null, null)
        val block = packageBlock(output, packageName)
            ?: return ResourceSaverPreviousGameMode(null, null, null)
        val mode = Regex(
            """(?:game\s*)?mode\s*[=:]\s*(standard|performance|battery)\b""",
            RegexOption.IGNORE_CASE,
        ).find(block)?.groupValues?.get(1)?.lowercase()
        val downscale = Regex(
            """\bdownscale(?:Factor)?\s*[=:]\s*([0-9]+(?:\.[0-9]+)?)\b""",
            RegexOption.IGNORE_CASE,
        ).find(block)?.groupValues?.get(1)?.toFloatOrNull()
            ?.takeIf { it in downscaleValues }
        val fps = Regex("""\bfps\s*[=:]\s*(30|45|60|90|120)\b""", RegexOption.IGNORE_CASE)
            .find(block)?.groupValues?.get(1)?.toIntOrNull()
        return ResourceSaverPreviousGameMode(mode, downscale, fps)
    }

    fun gameModeStateMatches(
        readback: String,
        packageName: String,
        expected: ResourceSaverPreviousGameMode,
    ): Boolean {
        if (expected.mode?.lowercase() !in GAME_MODES) return false
        val actual = parsePreviousGameModeState(readback, packageName)
        return actual.mode == expected.mode?.lowercase() &&
            (expected.downscale == null || actual.downscale == expected.downscale) &&
            (expected.fps == null || actual.fps == expected.fps)
    }

    fun hasRestorableGameMode(previous: ResourceSaverPreviousGameMode): Boolean =
        previous.mode?.lowercase() in GAME_MODES

    fun isKnownStandbyBucket(bucket: String?): Boolean =
        bucket?.lowercase() in STANDBY_BUCKETS

    fun restoreGameModeCommand(packageName: String, previous: ResourceSaverPreviousGameMode): List<String> {
        requireValidPackage(packageName)
        val mode = previous.mode?.lowercase()?.takeIf { it in GAME_MODES }
        if (mode == null) return gameModeResetCommand(packageName)
        val scale = previous.downscale
        val fps = previous.fps
        return if (scale != null && fps != null) {
            gameModeStateCommand(packageName, mode, scale, fps)
        } else {
            listOf("cmd", "game", "mode", mode, packageName)
        }
    }

    fun parseCompactionResult(
        commandSucceeded: Boolean,
        output: String,
    ): ResourceSaverResult = when {
        !commandSucceeded && isUnsupportedOutput(output) ->
            ResourceSaverResult.Unsupported(output.trim().ifBlank { "Compaction is not supported." })
        !commandSucceeded ->
            ResourceSaverResult.Failed(output.trim().ifBlank { "Compaction command failed." })
        isUnsupportedOutput(output) ->
            ResourceSaverResult.Unsupported(output.trim().ifBlank { "Compaction is not supported." })
        else ->
            ResourceSaverResult.NotConfirmed(
                "Command accepted; Android provides no reliable per-app readback to confirm compaction.",
            )
    }

    fun isUnsupportedOutput(output: String): Boolean =
        listOf("unknown command", "unknown option", "not supported", "unsupported", "no such command")
            .any { output.contains(it, ignoreCase = true) }

    fun resultText(result: ResourceSaverResult): String = when (result) {
        ResourceSaverResult.Applied -> "Applied and confirmed"
        ResourceSaverResult.Restored -> "Restored and confirmed"
        is ResourceSaverResult.Conflicted -> "Not restored: ${result.reason}"
        is ResourceSaverResult.NotConfirmed -> "Not confirmed: ${result.reason}"
        is ResourceSaverResult.Unsupported -> "Unsupported: ${result.reason}"
        is ResourceSaverResult.Failed -> "Failed: ${result.reason}"
    }

    private fun packageBlock(output: String, packageName: String): String? {
        val packagePattern = Regex("""(?:^|[\s=:])${Regex.escape(packageName)}(?:$|[\s:,])""")
        val lines = output.lines()
        val lineIndex = lines.indexOfFirst { packagePattern.containsMatchIn(it) }
        if (lineIndex < 0) return null
        val block = lines.drop(lineIndex).take(20)
        val packageHeader = Regex("""^\s*(?:Package|packageName)\b""", RegexOption.IGNORE_CASE)
        val nextSection = block.drop(1).indexOfFirst { line ->
            packageHeader.containsMatchIn(line) ||
                (line.isNotBlank() && !line.first().isWhitespace() && line.trim().endsWith(":"))
        }
        return block.take(if (nextSection >= 0) nextSection + 1 else block.size).joinToString("\n")
    }

    private fun requireValidPackage(packageName: String) {
        require(validatePackageName(packageName)) { "Invalid Android package name." }
    }

    private fun <T> nearest(value: T, allowed: List<T>): T where T : Number {
        val number = value.toDouble()
        return allowed.minBy { kotlin.math.abs(it.toDouble() - number) }
    }

    val GAME_MODES = setOf("standard", "performance", "battery")
    val STANDBY_BUCKETS = setOf("active", "working_set", "frequent", "rare", "restricted", "never")
}
