package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardDecisionTest {
    private var nowMs = 0L
    private val domain = GuardDecisionDomain { nowMs }
    private val defaults = GameGuardSettings()

    @Test
    fun manualSaverOffOverridesGuardUntilGuardStateChanges() {
        assertTrue(shouldApplyGuardSaver(GuardState.SAFE_SAVER, userSaverEnabled = false, manuallyDisabled = false))
        assertFalse(shouldApplyGuardSaver(GuardState.SAFE_SAVER, userSaverEnabled = false, manuallyDisabled = true))
        assertFalse(shouldApplyGuardSaver(GuardState.SAFE_SAVER, userSaverEnabled = true, manuallyDisabled = false))
        assertFalse(shouldApplyGuardSaver(GuardState.NORMAL, userSaverEnabled = false, manuallyDisabled = false))
    }

    @Test
    fun batteryThresholdEntersSaverAndHysteresisRequiresRecoveryMargin() {
        val entered = domain.decide(
            GuardState.NORMAL,
            GuardSnapshot(batteryPercent = 25),
            defaults,
        )
        assertEquals(GuardState.SAFE_SAVER, entered.state)
        assertTrue(entered.shouldAlert)

        val stillLow = domain.decide(
            GuardState.SAFE_SAVER,
            GuardSnapshot(batteryPercent = 30),
            defaults,
        )
        assertEquals(GuardState.SAFE_SAVER, stillLow.state)

        val recovered = domain.decide(
            GuardState.SAFE_SAVER,
            GuardSnapshot(batteryPercent = 31),
            defaults,
        )
        assertEquals(GuardState.NORMAL, recovered.state)
    }

    @Test
    fun severeThermalCanStopOnlyWhenConfigured() {
        val snapshot = GuardSnapshot(thermalStatus = 4)
        assertEquals(
            GuardState.SAFE_SAVER,
            domain.decide(GuardState.NORMAL, snapshot, defaults).state,
        )
        assertEquals(
            GuardState.STOPPED,
            domain.decide(
                GuardState.NORMAL,
                snapshot,
                defaults.copy(stopAtSevereThermal = true),
            ).state,
        )
    }

    @Test
    fun networkAlertStillFiresWhileSaverIsForced() {
        val config = defaults.copy(offlineAlertSeconds = 30)
        val offlineSince = 1_000L
        nowMs = 31_000L

        val decision = domain.decide(
            previousState = GuardState.SAFE_SAVER,
            snapshot = GuardSnapshot(batteryPercent = 20, networkAvailable = false),
            config = config,
            networkOfflineSinceAtMs = offlineSince,
        )

        assertEquals(GuardState.SAFE_SAVER, decision.state)
        assertTrue(decision.shouldAlert)
        assertEquals(offlineSince, decision.networkOfflineSinceAtMs)
    }

    @Test
    fun thermalSaverRecoveryRequiresFiveContinuousMinutes() {
        val config = defaults.copy(thermalSaverStatus = 2)
        val snapshot = GuardSnapshot(thermalStatus = 1, batteryTemperatureC = 38f)
        nowMs = 0L
        val cooling = domain.decide(GuardState.SAFE_SAVER, snapshot, config)
        assertEquals(GuardState.SAFE_SAVER, cooling.state)
        assertEquals(0L, cooling.coolingSinceAtMs)

        nowMs = 5 * 60_000L - 1
        assertEquals(
            GuardState.SAFE_SAVER,
            domain.decide(
                GuardState.SAFE_SAVER,
                snapshot,
                config,
                coolingSinceAtMs = cooling.coolingSinceAtMs,
            ).state,
        )

        nowMs++
        assertEquals(
            GuardState.NORMAL,
            domain.decide(
                GuardState.SAFE_SAVER,
                snapshot,
                config,
                coolingSinceAtMs = cooling.coolingSinceAtMs,
            ).state,
        )
    }

    @Test
    fun connectedNetworkClearsOfflineTimer() {
        nowMs = 40_000L
        val decision = domain.decide(
            GuardState.NORMAL,
            GuardSnapshot(networkAvailable = true),
            defaults,
            networkOfflineSinceAtMs = 1_000L,
        )
        assertEquals(null, decision.networkOfflineSinceAtMs)
        assertFalse(decision.shouldAlert)
    }
}
