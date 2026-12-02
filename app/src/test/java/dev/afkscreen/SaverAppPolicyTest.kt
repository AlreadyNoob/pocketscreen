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
}
