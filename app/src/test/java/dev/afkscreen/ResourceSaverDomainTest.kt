package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResourceSaverDomainTest {
    @Test
    fun validatesPackageNamesBeforeBuildingCommands() {
        assertTrue(ResourceSaverDomain.validatePackageName("com.roblox.client"))
        assertTrue(ResourceSaverDomain.validatePackageName("a.b_c.Game2"))
        assertFalse(ResourceSaverDomain.validatePackageName("a.b; rm -rf /"))
        assertFalse(ResourceSaverDomain.validatePackageName("com..game"))
        assertFalse(ResourceSaverDomain.validatePackageName("2com.game"))
        assertFalse(ResourceSaverDomain.validatePackageName("com.game "))

        assertTrue(runCatching {
            ResourceSaverDomain.gameModeFallbackCommand("a.b; rm -rf /")
        }.isFailure)
    }

    @Test
    fun buildsExactCommandsForAllTechniquesAndFallbacks() {
        val settings = ResourceSaverSettings(downscale = 0.5f, fps = 30)
        assertEquals(
            "cmd game set --mode battery --downscale 0.5 --fps 30 com.roblox.client",
            ResourceSaverDomain.gameModeExtendedCommandText("com.roblox.client", settings),
        )
        assertEquals(
            listOf("cmd", "game", "set", "--mode", "performance", "--downscale", "0.7", "--fps", "60", "com.roblox.client"),
            ResourceSaverDomain.gameModeStateCommand("com.roblox.client", "performance", 0.7f, 60),
        )
        assertEquals(
            "cmd game mode battery com.roblox.client",
            ResourceSaverDomain.gameModeFallbackCommandText("com.roblox.client"),
        )
        assertEquals(
            listOf("cmd", "game", "list-configs", "com.roblox.client"),
            ResourceSaverDomain.gameModeReadbackCommand("com.roblox.client"),
        )
        assertEquals(
            "cmd activity compact full com.roblox.client",
            ResourceSaverDomain.activityCompactionCommandText("com.roblox.client"),
        )
        assertEquals(
            "am compact full com.roblox.client",
            ResourceSaverDomain.amCompactionCommandText("com.roblox.client"),
        )
        assertEquals(
            "am set-standby-bucket com.roblox.client rare",
            ResourceSaverDomain.standbySetCommandText("com.roblox.client", "rare"),
        )
    }

    @Test
    fun coercesUnknownSettingsToNearestSupportedValues() {
        assertEquals(
            ResourceSaverSettings(downscale = 0.5f, fps = 60, compactionIntervalMinutes = 5),
            ResourceSaverDomain.normalized(
                ResourceSaverSettings(downscale = 0.52f, fps = 61, compactionIntervalMinutes = 7),
            ),
        )
        assertEquals(
            listOf(0.3f, 0.35f, 0.4f, 0.45f, 0.5f, 0.55f, 0.6f, 0.7f, 0.8f, 0.9f),
            ResourceSaverDomain.downscaleValues,
        )
        assertEquals(listOf(30, 45, 60, 90, 120), ResourceSaverDomain.fpsValues)
    }

    @Test
    fun parsesHelpAndRequiresReadbackToConfirmGameMode() {
        assertTrue(ResourceSaverDomain.parseGameModeHelp("Usage: set --mode MODE --downscale SCALE --fps FPS"))
        assertFalse(ResourceSaverDomain.parseGameModeHelp("Usage: mode [standard|battery] PACKAGE"))

        val settings = ResourceSaverSettings(downscale = 0.5f, fps = 30)
        val active = """
            Package: com.roblox.client
              mode=battery
              downscale=0.5
              fps=30
            Package: com.other.game
              mode=standard
              downscale=1.0
              fps=60
        """.trimIndent()
        assertEquals(
            ResourceSaverResult.Applied,
            ResourceSaverDomain.parseGameModeResult("com.roblox.client", settings, active),
        )
        assertTrue(
            ResourceSaverDomain.parseGameModeResult(
                "com.roblox.client",
                settings,
                active.replace("downscale=0.5", "downscale=1.0"),
            ) is ResourceSaverResult.NotConfirmed,
        )
        val fallbackResult = ResourceSaverDomain.parseGameModeFallbackResult(
                "com.roblox.client",
                "Package: com.roblox.client\n  mode=battery",
            )
        assertTrue(fallbackResult is ResourceSaverResult.NotConfirmed)
        assertTrue((fallbackResult as ResourceSaverResult.NotConfirmed).reason.contains("Battery mode is confirmed"))
        assertTrue(
            ResourceSaverDomain.parseGameModeResult("com.roblox.client", settings, "No active game mode")
                is ResourceSaverResult.NotConfirmed,
        )
    }

    @Test
    fun parsesStandbyAndCompactionResultsWithoutOverstatingSuccess() {
        assertEquals("rare", ResourceSaverDomain.parseStandbyBucket("40"))
        assertEquals("frequent", ResourceSaverDomain.parseStandbyBucket("frequent"))
        assertEquals(ResourceSaverResult.Applied, ResourceSaverDomain.parseStandbyResult("rare"))
        assertTrue(ResourceSaverDomain.parseStandbyResult("30") is ResourceSaverResult.NotConfirmed)
        assertTrue(
            ResourceSaverDomain.parseCompactionResult(true, "Compaction requested")
                is ResourceSaverResult.NotConfirmed,
        )
        assertTrue(
            ResourceSaverDomain.parseCompactionResult(false, "Unknown command: compact")
                is ResourceSaverResult.Unsupported,
        )
    }

    @Test
    fun buildsRestoreCommandsFromCapturedStateOrResetsWhenUnknown() {
        assertEquals(
            listOf("cmd", "game", "mode", "performance", "com.roblox.client"),
            ResourceSaverDomain.restoreGameModeCommand("com.roblox.client", "performance"),
        )
        assertEquals(
            listOf("cmd", "game", "reset", "com.roblox.client"),
            ResourceSaverDomain.restoreGameModeCommand("com.roblox.client", null),
        )
        assertEquals(
            listOf("cmd", "game", "set", "--mode", "performance", "--downscale", "0.7", "--fps", "60", "com.roblox.client"),
            ResourceSaverDomain.restoreGameModeCommand(
                "com.roblox.client",
                ResourceSaverPreviousGameMode("performance", 0.7f, 60),
            ),
        )
        assertEquals(
            ResourceSaverPreviousGameMode("performance", 0.7f, 60),
            ResourceSaverDomain.parsePreviousGameModeState(
                "Package: com.roblox.client\n  mode=performance\n  downscale=0.7\n  fps=60",
                "com.roblox.client",
            ),
        )
        assertEquals("rare", ResourceSaverDomain.parseStandbyBucket("40"))
        assertEquals(
            listOf("am", "set-standby-bucket", "com.roblox.client", "working_set"),
            ResourceSaverDomain.standbySetCommand("com.roblox.client", "working_set"),
        )
    }

    @Test
    fun baselineCaptureRequiresARecognizedRestorableValue() {
        assertTrue(
            ResourceSaverDomain.hasRestorableGameMode(
                ResourceSaverPreviousGameMode("performance", null, null),
            ),
        )
        assertFalse(
            ResourceSaverDomain.hasRestorableGameMode(
                ResourceSaverPreviousGameMode(null, 0.5f, 30),
            ),
        )
        assertTrue(ResourceSaverDomain.isKnownStandbyBucket("working_set"))
        assertFalse(ResourceSaverDomain.isKnownStandbyBucket(null))
        assertFalse(ResourceSaverDomain.isKnownStandbyBucket("unavailable"))
    }

    @Test
    fun gameModeStateComparisonOnlyAcceptsTheRecordedAppliedValue() {
        val readback = "Package: com.example.game\n  mode=battery\n  downscale=0.5\n  fps=30"
        val expected = ResourceSaverPreviousGameMode("battery", 0.5f, 30)

        assertTrue(ResourceSaverDomain.gameModeStateMatches(readback, "com.example.game", expected))
        assertFalse(
            ResourceSaverDomain.gameModeStateMatches(
                readback.replace("fps=30", "fps=60"),
                "com.example.game",
                expected,
            ),
        )
        assertFalse(
            ResourceSaverDomain.gameModeStateMatches(
                readback,
                "com.example.game",
                ResourceSaverPreviousGameMode(null, null, null),
            ),
        )
    }

    @Test
    fun oldProfilesLoadWithResourceSaverDefaults() {
        val profile = GameProfileCodec.decode(
            """{"id":"old","name":"Old profile","packageName":"com.example.game"}""",
        )
        assertEquals(ResourceSaverSettings(), profile?.resourceSaver)
    }

    @Test
    fun profileCodecRoundTripsResourceSaverSettings() {
        val profile = GameProfile(
            id = "resource-profile",
            name = "Game",
            packageName = "com.example.game",
            resourceSaver = ResourceSaverSettings(
                gameModeEnabled = true,
                downscale = 0.7f,
                fps = 60,
                compactionEnabled = true,
                compactionIntervalMinutes = 30,
                standbyBucketEnabled = true,
            ),
        )
        assertEquals(profile, GameProfileCodec.decode(GameProfileCodec.encode(profile)))
    }
}
