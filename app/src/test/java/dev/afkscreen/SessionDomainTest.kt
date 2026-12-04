package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDomainTest {
    @Test
    fun watchdogDoesNotTreatBackendFailureAsDisplayLoss() {
        assertEquals(DisplayHealth.ConfirmedAlive, DisplayHealthDomain.classify(Result.success(true)))
        assertEquals(DisplayHealth.ConfirmedMissing, DisplayHealthDomain.classify(Result.success(false)))
        assertTrue(DisplayHealthDomain.classify(Result.failure(IllegalStateException("binder unavailable"))) is DisplayHealth.Unknown)
    }

    @Test
    fun taskParserSkipsMalformedEntriesAndKeepsMultipleTasks() {
        val tasks = SessionDomain.parseDisplayTasks(
            """[{"taskId":11,"packageName":"pkg.one","componentName":"pkg.one/.Main"},{"taskId":12,"packageName":"pkg.one"},{"taskId":-1,"packageName":"invalid"},{"taskId":13}]""",
        )

        assertEquals(listOf(11, 12), tasks.map { it.taskId })
        assertEquals(listOf("pkg.one", "pkg.one"), tasks.map { it.packageName })
    }

    @Test
    fun displayBufferBudgetRejectsOversizedAndOvercommittedDisplays() {
        assertEquals(11_059_200L, SessionDomain.estimatedDisplayBufferBytes(720, 1280))
        assertTrue(SessionDomain.canAllocateDisplayBuffers(0, 720, 1280))
        assertFalse(SessionDomain.canAllocateDisplayBuffers(110L * 1024 * 1024, 1080, 1920))
        assertFalse(SessionDomain.canAllocateDisplayBuffers(0, 4096, 4096))
        assertFalse(SessionDomain.canAllocateDisplayBuffers(-1, 720, 1280))
        assertEquals(Long.MAX_VALUE, SessionDomain.estimatedDisplayBufferBytes(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test
    fun sessionDecodeRemainsCompatibleWithPreviouslyStoredRestartSettings() {
        val saved = SavedSession.decode(
            """{"displayId":7,"width":720,"height":1280,"density":320,"restartCount":2,"apps":[{"packageName":"pkg.one","label":"One","taskId":4,"restartPolicy":"ALWAYS","ownedByUser":false}]}""",
        )

        assertNotNull(saved)
        assertEquals("pkg.one", saved?.apps?.single()?.packageName)
        assertEquals(RestartPolicy.ALWAYS, saved?.apps?.single()?.restartPolicy)
        assertEquals(0, saved?.apps?.single()?.restartCount)
    }

    @Test
    fun atomicSessionMutationPreservesOtherSessionsAndUnreadableEntries() {
        val selected = SavedSession(
            displayId = 7,
            apps = listOf(SavedHostedApp("pkg.one", "One", taskId = 4)),
            width = 720,
            height = 1280,
            density = 320,
            saverEnabled = true,
            originalWidth = 540,
        )
        val other = SavedSession(8, "pkg.two", 720, 1280, 320)
        val unreadable = "corrupted-session-record"
        val entries = setOf(selected.encode(), other.encode(), unreadable)

        val updated = updateSavedSessionEntry(entries, 7) { current ->
            current.copy(apps = current.apps.map { it.copy(ownedByUser = true) })
        }

        assertEquals(3, updated.size)
        assertTrue(unreadable in updated)
        assertEquals(other, updated.mapNotNull(SavedSession::decode).single { it.displayId == 8 })
        val changed = updated.mapNotNull(SavedSession::decode).single { it.displayId == 7 }
        assertTrue(changed.saverEnabled)
        assertEquals(540, changed.originalWidth)
        assertTrue(changed.apps.single().ownedByUser)
    }

    @Test
    fun saverScaleKeepsDensityProportionalAndRoundsDimensionsEven() {
        assertEquals(
            DisplayResolution(540, 960, 240),
            SaverDomain.scaledResolution(720, 1280, 320, 75),
        )
        assertEquals(720.0 / 320.0, 540.0 / 240.0, 0.0001)
        val half = SaverDomain.scaledResolution(720, 1280, 320, 50)
        assertEquals(DisplayResolution(360, 640, 160), half)
        assertEquals(0, half.width % 2)
        assertEquals(0, half.height % 2)
        assertEquals(
            DisplayResolution(320, 568, 142),
            SaverDomain.scaledResolution(720, 1280, 320, 0),
        )
    }

    @Test
    fun saverResolutionRestoresOriginalSizeOnlyWhileViewerIsVisible() {
        val original = DisplayResolution(720, 1280, 320)
        assertEquals(
            DisplayResolution(360, 640, 160),
            SaverDomain.saverResolution(
                original,
                reduceResolution = true,
                viewerVisible = false,
                returnToNormalInViewer = true,
                packageIncompatible = false,
                scalePercent = 50,
            ),
        )
        assertEquals(
            original,
            SaverDomain.saverResolution(
                original,
                reduceResolution = true,
                viewerVisible = true,
                returnToNormalInViewer = true,
                packageIncompatible = false,
                scalePercent = 50,
            ),
        )
        assertEquals(
            DisplayResolution(360, 640, 160),
            SaverDomain.saverResolution(
                original,
                reduceResolution = true,
                viewerVisible = true,
                returnToNormalInViewer = false,
                packageIncompatible = false,
                scalePercent = 50,
            ),
        )
    }

    @Test
    fun manuallyTurningSaverOffAlsoDisablesGuardSaver() {
        assertTrue(SaverDomain.shouldManuallyDisableGuardSaver(requestedEnabled = false, guardSaverEnabled = true))
        assertFalse(SaverDomain.shouldManuallyDisableGuardSaver(requestedEnabled = false, guardSaverEnabled = false))
        assertFalse(SaverDomain.shouldManuallyDisableGuardSaver(requestedEnabled = true, guardSaverEnabled = true))
    }

    @Test
    fun saverIntervalsAndViewerModeAreDeterministic() {
        assertEquals(listOf(500, 1_000, 2_000, 5_000), SaverDomain.outputIntervalsMs)
        assertEquals(2_000, SaverDomain.normalizedInterval(1_600))
        assertEquals(SaverSessionMode.NORMAL, SaverDomain.effectiveMode(false, false))
        assertEquals(SaverSessionMode.SAVER, SaverDomain.effectiveMode(true, false))
        assertEquals(SaverSessionMode.VIEWER_TEMPORARY_NORMAL, SaverDomain.effectiveMode(true, true))
        assertEquals(listOf(15_000L), SaverDomain.safetyCheckDelaysMs(resolutionChanged = true))
        assertEquals(listOf(5_000L, 5_000L), SaverDomain.safetyCheckDelaysMs(resolutionChanged = false))
    }

    @Test
    fun resumedActivityParserRequiresTheExactPackageStateAndDisplay() {
        val dump = """
            ACTIVITY MANAGER ACTIVITIES
            * Hist  #0: ActivityRecord{a u0 pkg.one/.Main t1}
              packageName=pkg.one processName=pkg.one
              state=RESUMED delayedResume=false finishing=false
              mGlobalConfig={display=4}
            * Hist  #0: ActivityRecord{b u0 pkg.two/.Main t2}
              packageName=pkg.two processName=pkg.two
              state=RESUMED delayedResume=false finishing=false
              mGlobalConfig={display=5}
            * Hist  #0: ActivityRecord{c u0 pkg.one.evil/.Main t3}
              packageName=pkg.one.evil processName=pkg.one.evil
              state=RESUMED delayedResume=false finishing=false
              mGlobalConfig={display=4}
            * Hist  #0: ActivityRecord{d u0 pkg.one/.Other t4}
              packageName=pkg.one processName=pkg.one
              state=PAUSED delayedResume=false finishing=false
              mGlobalConfig={display=5}
        """.trimIndent()

        assertTrue(SaverDomain.resumedActivityOnDisplay(dump, "pkg.one", 4) == true)
        assertFalse(SaverDomain.resumedActivityOnDisplay(dump, "pkg.one", 5) == true)
        assertTrue(SaverDomain.resumedActivityOnDisplay("not an activity dump", "pkg.one", 4) == null)
    }

    @Test
    fun resizeIncompatibilityListCanBeUpdatedAndSkipsKnownPackages() {
        val initial = setOf("pkg.one")
        val marked = SaverDomain.resizedPackages(initial, "pkg.two", doesNotLikeResize = true)
        assertFalse(SaverDomain.shouldAttemptResize(marked, "pkg.one"))
        assertTrue(SaverDomain.shouldAttemptResize(marked, "pkg.three"))
        assertFalse(SaverDomain.shouldAttemptResize(marked, "pkg.two"))
        assertFalse(SaverDomain.resizedPackages(marked, "pkg.two", false).contains("pkg.two"))
    }

    @Test
    fun saverStateAndOriginalResolutionRoundTripWhileOldSessionsDefaultToNormal() {
        val saved = SavedSession(
            displayId = 9,
            apps = listOf(SavedHostedApp("pkg.one", "One", 22)),
            width = 540,
            height = 960,
            density = 240,
            saverEnabled = true,
            outputIntervalMs = 2_000,
            originalWidth = 720,
            originalHeight = 1280,
            originalDensity = 320,
        )
        val restored = SavedSession.decode(saved.encode())
        assertEquals(saved, restored)

        val oldFormat = SavedSession.decode(
            """{"displayId":10,"width":720,"height":1280,"density":320,"apps":[{"packageName":"pkg.old"}]}""",
        )
        assertFalse(oldFormat?.saverEnabled == true)
        assertEquals(1_000, oldFormat?.outputIntervalMs)
        assertEquals(RestartPolicy.ON_CRASH, oldFormat?.apps?.single()?.restartPolicy)
        assertEquals(null, oldFormat?.apps?.single()?.launchUri)
        assertEquals(null, oldFormat?.profileId)
    }

    @Test
    fun gameProfileCodecRoundTripsAndDefaultsMissingFields() {
        val profile = GameProfile(
            id = "profile-1",
            name = "Test game",
            packageName = "pkg.game",
            launchUri = "https://example.test/launch",
            saver = GameSaverSettings(enabled = true, outputIntervalMs = 2_000, reduceResolution = true),
            restartPolicy = RestartPolicy.ALWAYS,
            muteAudio = true,
            autoRestoreAfterReboot = true,
            schedule = GameSchedule(
                daysOfWeek = setOf(1, 3, 5),
                dailyRestartTime = "04:30",
            ),
        )

        assertEquals(profile, GameProfileCodec.decode(GameProfileCodec.encode(profile)))

        val oldProfile = GameProfileCodec.decode(
            """{"id":"old","name":"Old profile","packageName":"pkg.old"}""",
        )
        assertEquals(RestartPolicy.ON_CRASH, oldProfile?.restartPolicy)
        assertEquals(5, oldProfile?.maxRestartAttempts)
        assertTrue(oldProfile?.reliabilityBoost == true)
        assertFalse(oldProfile?.muteAudio == true)
        assertFalse(oldProfile?.autoRestoreAfterReboot == true)
        assertEquals(0, oldProfile?.frozenCheckMinutes)
        assertEquals(0, oldProfile?.snapshotIntervalMinutes)
    }

    @Test
    fun sessionRestartMetadataRoundTrips() {
        val saved = SavedSession(
            displayId = 12,
            apps = listOf(
                SavedHostedApp(
                    packageName = "pkg.game",
                    label = "Game",
                    launchUri = "https://example.test/launch",
                    restartPolicy = RestartPolicy.ON_CRASH,
                    profileId = "game-profile",
                    restartCount = 3,
                    lastRestartAt = 123_456L,
                    missingSinceAt = 120_000L,
                    restartGaveUp = true,
                ),
            ),
            width = 540,
            height = 960,
            density = 240,
            profileId = "game-profile",
        )

        assertEquals(saved, SavedSession.decode(saved.encode()))
    }
}
