package dev.afkscreen

import org.junit.Assert.assertTrue
import org.junit.Test

class GuardThresholdExplanationTest {
    @Test
    fun stopReasonIncludesObservedBatteryConfiguredThresholdAndChargingCondition() {
        val decision = GuardDecisionDomain().decide(
            previousState = GuardState.NORMAL,
            snapshot = GuardSnapshot(batteryPercent = 7, batteryIsCharging = false),
            config = GameGuardSettings(stopBatteryPercent = 10, stopAtLowBattery = true),
        )

        assertTrue(decision.reason.contains("7%"))
        assertTrue(decision.reason.contains("10%"))
        assertTrue(decision.reason.contains("not charging"))
    }
}
