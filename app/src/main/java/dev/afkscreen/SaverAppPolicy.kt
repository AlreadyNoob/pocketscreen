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

object SaverAppPolicyDomain {
    fun packagesToForceStop(
        installedPackages: Set<String>,
        selectedPackages: Set<String>,
        protectedPackages: Set<String>,
        mode: SaverAppSelectionMode,
    ): Set<String> {
        val selected = selectedPackages.intersect(installedPackages)
        if (selected.isEmpty()) return emptySet()
        val targets = when (mode) {
            SaverAppSelectionMode.BLACKLIST -> selected
            SaverAppSelectionMode.WHITELIST -> installedPackages - selected
        }
        return targets - protectedPackages
    }

    fun invertVisibleSelection(
        selectedPackages: Set<String>,
        visiblePackages: Set<String>,
    ): Set<String> = (selectedPackages - visiblePackages) + (visiblePackages - selectedPackages)
}
