package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameAfkDomainTest {
    @Test
    fun restartEngineAppliesStartupGraceAndBackoffSequence() {
        var now = 29_999L
        val engine = RestartEngine { now }
        val initial = RestartObservation(
            policy = RestartPolicy.ON_CRASH,
            ownedByUser = false,
            isRunning = false,
            restartCount = 0,
            maxRestartAttempts = 5,
            sessionStartedAtMs = 0,
            missingSinceAtMs = 30_000,
        )

        assertTrue(engine.decide(initial) is RestartDecision.Wait)
        now = 34_999
        assertTrue(engine.decide(initial) is RestartDecision.Wait)
        now = 35_000
        assertEquals(1, (engine.decide(initial) as RestartDecision.Relaunch).attemptNumber)

        val afterFirstAttempt = initial.copy(restartCount = 1, lastRestartAtMs = now)
        now += 14_999
        assertTrue(engine.decide(afterFirstAttempt) is RestartDecision.Wait)
        now += 1
        assertEquals(2, (engine.decide(afterFirstAttempt) as RestartDecision.Relaunch).attemptNumber)

        val afterSecondAttempt = initial.copy(restartCount = 2, lastRestartAtMs = now)
        now += 44_999
        assertTrue(engine.decide(afterSecondAttempt) is RestartDecision.Wait)
        now += 1
        assertEquals(3, (engine.decide(afterSecondAttempt) as RestartDecision.Relaunch).attemptNumber)

        val afterThirdAttempt = initial.copy(restartCount = 3, lastRestartAtMs = now)
        now += 119_999
        assertTrue(engine.decide(afterThirdAttempt) is RestartDecision.Wait)
        now += 1
        assertEquals(4, (engine.decide(afterThirdAttempt) as RestartDecision.Relaunch).attemptNumber)

        val afterFourthAttempt = initial.copy(restartCount = 4, lastRestartAtMs = now)
        now += 299_999
        assertTrue(engine.decide(afterFourthAttempt) is RestartDecision.Wait)
        now += 1
        assertEquals(5, (engine.decide(afterFourthAttempt) as RestartDecision.Relaunch).attemptNumber)
    }

    @Test
    fun restartEngineHonorsPolicyOwnershipLimitsAndManualPause() {
        var now = 100_000L
        val engine = RestartEngine { now }
        fun observation(
            policy: RestartPolicy = RestartPolicy.ON_CRASH,
            ownedByUser: Boolean = false,
            restartCount: Int = 0,
            maxAttempts: Int = 5,
            pauseUntil: Long? = null,
        ) = RestartObservation(
            policy = policy,
            ownedByUser = ownedByUser,
            isRunning = false,
            restartCount = restartCount,
            maxRestartAttempts = maxAttempts,
            sessionStartedAtMs = 0,
            missingSinceAtMs = 0,
            pauseUntilMs = pauseUntil,
        )

        assertTrue(engine.decide(observation(policy = RestartPolicy.NEVER)) is RestartDecision.Suppressed)
        assertTrue(engine.decide(observation(ownedByUser = true)) is RestartDecision.Suppressed)
        assertTrue(engine.decide(observation(pauseUntil = now + 1)) is RestartDecision.Wait)
        assertTrue(engine.decide(observation(restartCount = 5)) is RestartDecision.AttemptsExhausted)
        assertTrue(engine.decide(observation(maxAttempts = 0)) is RestartDecision.AttemptsExhausted)
    }

    @Test
    fun restartAttemptsResetAfterTwoStableMinutes() {
        var now = 119_999L
        val engine = RestartEngine { now }
        val observation = RestartObservation(
            policy = RestartPolicy.ON_CRASH,
            ownedByUser = false,
            isRunning = true,
            restartCount = 2,
            maxRestartAttempts = 5,
            sessionStartedAtMs = 0,
            lastRestartAtMs = 0,
        )

        assertTrue(engine.decide(observation) is RestartDecision.Suppressed)
        now += 1
        assertTrue(engine.decide(observation) is RestartDecision.ResetAttempts)
    }

    @Test
    fun launchLinkValidationAllowsWebAndCustomSchemesButRejectsIntentUris() {
        assertEquals(
            LaunchLinkValidation.Valid("https://example.test/launch"),
            LaunchLinkDomain.validate("https://example.test/launch"),
        )
        assertEquals(
            LaunchLinkValidation.Valid("game-launch://open?id=4"),
            LaunchLinkDomain.validate("game-launch://open?id=4"),
        )
        assertTrue(LaunchLinkDomain.validate("intent://open#Intent;scheme=game;end") is LaunchLinkValidation.Invalid)
        assertTrue(LaunchLinkDomain.validate("https:///missing-host") is LaunchLinkValidation.Invalid)
        assertTrue(LaunchLinkDomain.validate("not a uri") is LaunchLinkValidation.Invalid)
    }

    @Test
    fun packageNameValidationRequiresDotSeparatedAndroidIdentifiers() {
        assertTrue(LaunchLinkDomain.validatePackageName("com.example.game_2"))
        assertFalse(LaunchLinkDomain.validatePackageName("com..game"))
        assertFalse(LaunchLinkDomain.validatePackageName("not-a-package"))
        assertFalse(LaunchLinkDomain.validatePackageName("com.example;quit"))
    }
}
