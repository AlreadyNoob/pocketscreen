package dev.afkscreen

enum class SaverAppSelectionMode {
    BLACKLIST,
    WHITELIST,
}

data class InstalledApp(
    val packageName: String,
    val label: String,
    val category: InstalledAppCategory,
)

enum class InstalledAppCategory {
    SYSTEM,
    UPDATED_SYSTEM,
    USER,
}

data class SaverProcessSnapshot(
    val backgroundPackages: Set<String>,
    val foregroundPackages: Set<String>,
    val parsedProcessCount: Int,
)

object SaverAppPolicyDomain {
    private val processRecordPattern = Regex("""ProcessRecord\{[^}\n]*?\s\d+:([A-Za-z0-9_.:]+)/""")
    private val processStatePattern = Regex("""(?:mCurProcState|curProcState)=([A-Z_]+|\d+)""")
    private val backgroundProcessStates = setOf(
        "IMPORTANT_BACKGROUND",
        "TRANSIENT_BACKGROUND",
        "BACKUP",
        "SERVICE",
        "RECEIVER",
        "TOP_SLEEPING",
        "HEAVY_WEIGHT",
        "LAST_ACTIVITY",
        "CACHED_ACTIVITY",
        "CACHED_ACTIVITY_CLIENT",
        "CACHED_RECENT",
        "CACHED_EMPTY",
        "NONEXISTENT",
    )

    fun runningProcessSnapshot(
        processDump: String,
        installedPackages: Set<String>,
    ): SaverProcessSnapshot {
        val backgroundPackages = mutableSetOf<String>()
        val foregroundPackages = mutableSetOf<String>()
        var parsedProcessCount = 0
        val records = processRecordPattern.findAll(processDump).toList()
        records.forEachIndexed { index, match ->
            val processName = match.groupValues[1]
            val packageName = installedPackages
                .filter { processName == it || processName.startsWith("$it:") }
                .maxByOrNull { it.length }
                ?: return@forEachIndexed
            val end = records.getOrNull(index + 1)?.range?.first ?: processDump.length
            val block = processDump.substring(match.range.first, end)
            val state = processStatePattern.find(block)?.groupValues?.get(1) ?: return@forEachIndexed
            parsedProcessCount++
            val isBackground = state in backgroundProcessStates ||
                state.toIntOrNull()?.let { it >= 6 } == true
            if (isBackground) backgroundPackages += packageName else foregroundPackages += packageName
        }
        return SaverProcessSnapshot(
            backgroundPackages = backgroundPackages - foregroundPackages,
            foregroundPackages = foregroundPackages,
            parsedProcessCount = parsedProcessCount,
        )
    }

    fun packagesToForceStop(
        installedPackages: Set<String>,
        selectedPackages: Set<String>,
        protectedPackages: Set<String>,
        mode: SaverAppSelectionMode,
        automaticPackages: Set<String> = emptySet(),
    ): Set<String> {
        val selected = selectedPackages.intersect(installedPackages)
        val targets = when (mode) {
            SaverAppSelectionMode.BLACKLIST -> selected
            SaverAppSelectionMode.WHITELIST ->
                if (selected.isEmpty()) emptySet() else installedPackages - selected
        }
        return (targets + automaticPackages.intersect(installedPackages)) - protectedPackages
    }

    fun invertVisibleSelection(
        selectedPackages: Set<String>,
        visiblePackages: Set<String>,
    ): Set<String> = (selectedPackages - visiblePackages) + (visiblePackages - selectedPackages)
}
