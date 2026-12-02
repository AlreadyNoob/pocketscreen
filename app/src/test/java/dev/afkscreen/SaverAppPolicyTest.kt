package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class SaverAppPolicyTest {
    @Test
    fun emptySelectionNeverForceStopsApps() {
        assertEquals(
            emptySet<String>(),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("user.app", "system.app"),
                selectedPackages = emptySet(),
                protectedPackages = emptySet(),
                mode = SaverAppSelectionMode.WHITELIST,
            ),
        )
    }

    @Test
    fun whitelistWithOnlyUninstalledSelectionsNeverForceStopsApps() {
        assertEquals(
            emptySet<String>(),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("user.app", "system.app"),
                selectedPackages = setOf("removed.app"),
                protectedPackages = emptySet(),
                mode = SaverAppSelectionMode.WHITELIST,
            ),
        )
    }

    @Test
    fun blacklistTargetsOnlySelectedInstalledPackagesAndExcludesProtectedPackages() {
        assertEquals(
            setOf("user.app"),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("user.app", "system.app", "com.hiderlab.vd"),
                selectedPackages = setOf("user.app", "not.installed", "com.hiderlab.vd"),
                protectedPackages = setOf("com.hiderlab.vd"),
                mode = SaverAppSelectionMode.BLACKLIST,
            ),
        )
    }

    @Test
    fun whitelistTargetsOnlyUnselectedInstalledPackagesAndExcludesProtectedPackages() {
        assertEquals(
            setOf("system.app"),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("user.app", "system.app", "host.app"),
                selectedPackages = setOf("user.app"),
                protectedPackages = setOf("host.app"),
                mode = SaverAppSelectionMode.WHITELIST,
            ),
        )
    }

    @Test
    fun invertSelectionOnlyChangesVisiblePackages() {
        assertEquals(
            setOf("hidden.app", "visible.two"),
            SaverAppPolicyDomain.invertVisibleSelection(
                selectedPackages = setOf("hidden.app", "visible.one"),
                visiblePackages = setOf("visible.one", "visible.two"),
            ),
        )
    }

    @Test
    fun backgroundProcessSnapshotOnlyIncludesBackgroundProcessesAndPrefersForegroundForSharedPackage() {
        val snapshot = SaverAppPolicyDomain.runningProcessSnapshot(
            processDump = """
                ProcessRecord{a 100:com.example.background/u0a10}
                  curProcState=CACHED_EMPTY
                ProcessRecord{b 101:com.example.foreground/u0a11}
                  curProcState=TOP
                ProcessRecord{c 102:com.example.mixed/u0a12}
                  curProcState=TOP
                ProcessRecord{d 103:com.example.mixed:worker/u0a12}
                  curProcState=CACHED_EMPTY
            """.trimIndent(),
            installedPackages = setOf(
                "com.example.background",
                "com.example.foreground",
                "com.example.mixed",
            ),
        )

        assertEquals(setOf("com.example.background"), snapshot.backgroundPackages)
        assertEquals(setOf("com.example.foreground", "com.example.mixed"), snapshot.foregroundPackages)
        assertEquals(4, snapshot.parsedProcessCount)
    }

    @Test
    fun automaticBackgroundPackagesAreAddedAlongsideBlacklistSelection() {
        assertEquals(
            setOf("picked.app", "background.app"),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("picked.app", "background.app", "foreground.app"),
                selectedPackages = setOf("picked.app"),
                protectedPackages = setOf("foreground.app"),
                mode = SaverAppSelectionMode.BLACKLIST,
                automaticPackages = setOf("background.app", "foreground.app", "missing.app"),
            ),
        )
    }

    @Test
    fun automaticModeStillWorksWithAnEmptyWhitelist() {
        assertEquals(
            setOf("background.app"),
            SaverAppPolicyDomain.packagesToForceStop(
                installedPackages = setOf("background.app", "other.app"),
                selectedPackages = emptySet(),
                protectedPackages = setOf("other.app"),
                mode = SaverAppSelectionMode.WHITELIST,
                automaticPackages = setOf("background.app"),
            ),
        )
    }
}
