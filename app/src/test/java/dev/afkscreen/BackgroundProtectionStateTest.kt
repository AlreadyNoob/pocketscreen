package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundProtectionStateTest {
    private val packageName = "com.example.game"

    @Test
    fun boostPlanChangesOnlyValuesThatWereNotAlreadyEnabled() {
        val plan = BackgroundProtectionDomain.planReliabilityBoost(
            packageName,
            PackageProtectionState(
                packageName = packageName,
                isDozeWhitelisted = true,
                appOps = mapOf(
                    "RUN_ANY_IN_BACKGROUND" to "allow",
                    "RUN_IN_BACKGROUND" to "ignore",
                ),
                standbyBucket = "active",
            ),
        )

        assertEquals(1, plan.changes.size)
        assertEquals("appops.RUN_IN_BACKGROUND", plan.changes.single().key)
        assertEquals("ignore", plan.changes.single().before)
        assertEquals("allow", plan.changes.single().after)
    }

    @Test
    fun preexistingWhitelistAndAppOpsAreNotScheduledForReversion() {
        val plan = BackgroundProtectionDomain.planReliabilityBoost(
            packageName,
            PackageProtectionState(
                packageName = packageName,
                isDozeWhitelisted = true,
                appOps = mapOf(
                    "RUN_ANY_IN_BACKGROUND" to "allow",
                    "RUN_IN_BACKGROUND" to "allow",
                ),
                standbyBucket = "working_set",
            ),
        )

        assertFalse(plan.changes.any { it.key == "deviceidle.whitelist" })
        assertFalse(plan.changes.any { it.key.startsWith("appops.") })
        assertEquals("working_set", plan.changes.single().before)
        assertEquals("active", plan.changes.single().after)
        assertEquals(mapOf("standby.bucket" to "working_set"), BackgroundProtectionDomain.revertChanges(plan.changes))
    }

    @Test
    fun packageWhitelistOutputUsesExactTokens() {
        val output = """
            System whitelist:
            com.example.game.extra
            User whitelist:
            +com.example.game
            user:com.example.other
        """.trimIndent()

        assertTrue(BackgroundProtectionDomain.isPackageWhitelisted(output, packageName))
        assertFalse(BackgroundProtectionDomain.isPackageWhitelisted(output, "com.example.game.ex"))
    }

    @Test
    fun standbyBucketOutputAcceptsLabelsAndPlatformValues() {
        assertEquals("working_set", BackgroundProtectionDomain.normalizeStandbyBucket("Standby bucket: working set"))
        assertEquals("restricted", BackgroundProtectionDomain.normalizeStandbyBucket("45"))
        assertNull(BackgroundProtectionDomain.normalizeStandbyBucket("could not read bucket"))
    }

    @Test
    fun muteRestorationOnlyRevertsTheModeItChanged() {
        val plan = MuteProtectionDomain.planMute("default")
        assertEquals("default", plan?.before)
        assertTrue(plan?.let { MuteProtectionDomain.shouldRestore(it, "ignore") } == true)
        assertFalse(plan?.let { MuteProtectionDomain.shouldRestore(it, "allow") } == true)
        assertNull(MuteProtectionDomain.planMute("ignore"))
    }

    @Test
    fun appOpReadbackRequiresARecognizedMode() {
        assertEquals(
            "allow",
            AppOpModeDomain.parse("PLAY_AUDIO: allow; time=+2s\nDefault mode: allow", "PLAY_AUDIO"),
        )
        assertEquals(
            "ignore",
            AppOpModeDomain.parse("No operations.\nDefault mode: ignore", "PLAY_AUDIO"),
        )
        assertNull(AppOpModeDomain.parse("No operations.", "PLAY_AUDIO"))
        assertNull(AppOpModeDomain.parse("PLAY_AUDIO: unexpected", "PLAY_AUDIO"))
    }

    @Test
    fun malformedPersistedPackageStateFailsInsteadOfBecomingAnEmptyMap() {
        assertTrue(GameAfkPackageStateStore.readChanges(null).isEmpty())
        assertTrue(GameAfkPackageStateStore.readStringMap("").isEmpty())

        val corruptChanges = runCatching {
            GameAfkPackageStateStore.readChanges("""{"com.example.game":[{"key":"appops.RUN_IN_BACKGROUND"}]}""")
        }.exceptionOrNull()
        assertTrue(corruptChanges is IllegalStateException)
        assertTrue(corruptChanges?.message.orEmpty().contains("original record was preserved"))

        val corruptMuteState = runCatching {
            GameAfkPackageStateStore.readStringMap("{broken")
        }.exceptionOrNull()
        assertTrue(corruptMuteState is IllegalStateException)
        assertTrue(corruptMuteState?.message.orEmpty().contains("original record was preserved"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun boostPlanRejectsMalformedPackageNames() {
        BackgroundProtectionDomain.planReliabilityBoost(
            "com..example",
            PackageProtectionState("com..example"),
        )
    }
}
