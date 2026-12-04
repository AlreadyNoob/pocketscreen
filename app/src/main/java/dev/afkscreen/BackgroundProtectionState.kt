package dev.afkscreen

private const val DOZE_WHITELIST_KEY = "deviceidle.whitelist"
private const val STANDBY_BUCKET_KEY = "standby.bucket"

private val REQUIRED_APP_OPS = listOf(
    "RUN_ANY_IN_BACKGROUND",
    "RUN_IN_BACKGROUND",
)

data class ReversibleProtectionChange(
    val key: String,
    val before: String? = null,
    val after: String,
)

data class PackageProtectionState(
    val packageName: String,
    val isDozeWhitelisted: Boolean = false,
    val appOps: Map<String, String> = emptyMap(),
    val standbyBucket: String? = null,
)

data class PlannedBackgroundProtection(
    val packageName: String,
    val whitelistEnabled: Boolean,
    val appOps: Map<String, String>,
    val standbyBucket: String?,
    val changes: List<ReversibleProtectionChange>,
)

object BackgroundProtectionDomain {
    private val packageNamePattern = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")

    fun planReliabilityBoost(
        packageName: String,
        current: PackageProtectionState,
        desiredDozeWhitelist: Boolean = true,
        desiredAppOps: Map<String, String> = mapOf(
            "RUN_ANY_IN_BACKGROUND" to "allow",
            "RUN_IN_BACKGROUND" to "allow",
        ),
        desiredStandbyBucket: String? = "active",
    ): PlannedBackgroundProtection {
        require(packageNamePattern.matches(packageName)) {
            "Invalid package name: $packageName"
        }

        val changes = mutableListOf<ReversibleProtectionChange>()

        if (desiredDozeWhitelist && !current.isDozeWhitelisted) {
            changes += ReversibleProtectionChange(
                key = DOZE_WHITELIST_KEY,
                before = null,
                after = "+$packageName",
            )
        }

        REQUIRED_APP_OPS.forEach { opName ->
            val desiredValue = desiredAppOps[opName] ?: "allow"
            val previousValue = current.appOps[opName]
            if (previousValue != desiredValue) {
                changes += ReversibleProtectionChange(
                    key = "appops.$opName",
                    before = previousValue,
                    after = desiredValue,
                )
            }
        }

        if (desiredStandbyBucket != null &&
            current.standbyBucket in setOf("active", "working_set", "frequent", "rare", "restricted", "never") &&
            current.standbyBucket != desiredStandbyBucket
        ) {
            changes += ReversibleProtectionChange(
                key = STANDBY_BUCKET_KEY,
                before = current.standbyBucket,
                after = desiredStandbyBucket,
            )
        }

        return PlannedBackgroundProtection(
            packageName = packageName,
            whitelistEnabled = desiredDozeWhitelist,
            appOps = desiredAppOps,
            standbyBucket = desiredStandbyBucket,
            changes = changes,
        )
    }

    fun revertChanges(appliedChanges: List<ReversibleProtectionChange>): Map<String, String> =
        appliedChanges.associate { change ->
            change.key to (change.before ?: "unset")
        }

    fun summarizeAppliedChanges(appliedChanges: List<ReversibleProtectionChange>): String =
        if (appliedChanges.isEmpty()) {
            "No background-boost changes were required."
        } else {
            appliedChanges.joinToString(separator = "; ") { change ->
                "${change.key}=${change.before ?: "unset"}->${change.after}"
            }
        }

    fun isPackageWhitelisted(output: String, packageName: String): Boolean =
        output.lineSequence().any { line ->
            line.split(Regex("[\\s,]+")).any { token ->
                token.trim().trimStart('+', '-').substringAfterLast(':') == packageName
            }
        }

    fun normalizeStandbyBucket(output: String): String? {
        val knownValues = setOf("active", "working_set", "working set", "frequent", "rare", "restricted", "never")
        val numericValues = setOf("10", "20", "30", "40", "45", "50")
        val value = Regex(
            "(?i)(?:standby\\s+)?bucket\\s*[:=]?\\s*(active|working[_ ]set|frequent|rare|restricted|never|10|20|30|40|45|50)",
        ).find(output)?.groupValues?.get(1)?.lowercase()?.replace(' ', '_')
            ?: output.trim().lowercase().takeIf { it in knownValues || it in numericValues }
            ?: return null
        return when (value) {
            "10" -> "active"
            "20" -> "working_set"
            "30" -> "frequent"
            "40" -> "rare"
            "45" -> "restricted"
            "50" -> "never"
            else -> value
        }
    }
}

object MuteProtectionDomain {
    fun planMute(currentMode: String): ReversibleProtectionChange? =
        if (currentMode.equals("ignore", ignoreCase = true)) {
            null
        } else {
            ReversibleProtectionChange(
                key = "appops.PLAY_AUDIO",
                before = currentMode,
                after = "ignore",
            )
        }

    fun shouldRestore(change: ReversibleProtectionChange, currentMode: String): Boolean =
        change.key == "appops.PLAY_AUDIO" &&
            currentMode.equals(change.after, ignoreCase = true) &&
            change.before != null
}

object AppOpModeDomain {
    private val knownModes = setOf("allow", "ignore", "deny", "foreground", "default")

    fun parse(output: String, operation: String): String? {
        val mode = Regex(
            """(?:^|\n)\s*${Regex.escape(operation)}:\s*([a-z_]+)""",
            RegexOption.IGNORE_CASE,
        ).find(output)?.groupValues?.get(1)
            ?: Regex("""(?:^|\n)\s*Default mode:\s*([a-z_]+)""", RegexOption.IGNORE_CASE)
                .find(output)?.groupValues?.get(1)
            ?: return null
        return mode.lowercase().takeIf { it in knownModes }
    }
}
