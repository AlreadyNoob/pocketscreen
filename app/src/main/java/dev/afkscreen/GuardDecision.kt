package dev.afkscreen

enum class GuardState {
    NORMAL,
    SAFE_SAVER,
    STOPPED,
}

internal fun shouldApplyGuardSaver(
    state: GuardState,
    userSaverEnabled: Boolean,
    manuallyDisabled: Boolean,
): Boolean = state == GuardState.SAFE_SAVER && !userSaverEnabled && !manuallyDisabled

data class GuardSnapshot(
    val batteryPercent: Int? = null,
    val batteryIsCharging: Boolean = false,
    val batteryTemperatureC: Float? = null,
    val thermalStatus: Int? = null,
    val networkAvailable: Boolean? = null,
    val isDisplayHealthy: Boolean = true,
)

data class GuardDecision(
    val state: GuardState,
    val reason: String,
    val shouldAlert: Boolean = false,
    val coolingSinceAtMs: Long? = null,
    val networkOfflineSinceAtMs: Long? = null,
)

class GuardDecisionDomain(
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    fun decide(
        previousState: GuardState,
        snapshot: GuardSnapshot,
        config: GameGuardSettings,
        previousEventAtMs: Long = 0L,
        coolingSinceAtMs: Long? = null,
        networkOfflineSinceAtMs: Long? = null,
    ): GuardDecision {
        val now = clockMs()
        val networkOfflineSince = when (snapshot.networkAvailable) {
            false -> networkOfflineSinceAtMs ?: now
            true -> null
            null -> networkOfflineSinceAtMs
        }
        val offlineAlertSeconds = config.offlineAlertSeconds.coerceAtLeast(1)
        val networkOfflineFor = networkOfflineSince?.let { now - it } ?: 0L
        val networkAlertDue = snapshot.networkAvailable == false &&
            networkOfflineFor >= offlineAlertSeconds * 1_000L &&
            now - previousEventAtMs >= offlineAlertSeconds * 1_000L

        if (previousState == GuardState.STOPPED) {
            return GuardDecision(GuardState.STOPPED, "guard stop already requested")
        }

        val battery = snapshot.batteryPercent?.coerceIn(0, 100)
        val lowBattery = battery != null && battery <= config.stopBatteryPercent && !snapshot.batteryIsCharging
        if (lowBattery && config.stopAtLowBattery) {
            return GuardDecision(
                GuardState.STOPPED,
                "Battery is at $battery%, at or below the configured stop threshold of " +
                    "${config.stopBatteryPercent}% while not charging.",
                shouldAlert = true,
                networkOfflineSinceAtMs = networkOfflineSince,
            )
        }

        val thermalStatus = snapshot.thermalStatus
        val thermalSevere = thermalStatus != null && thermalStatus >= 4
        if (thermalSevere && config.stopAtSevereThermal) {
            return GuardDecision(
                GuardState.STOPPED,
                "thermal status is severe",
                shouldAlert = true,
                networkOfflineSinceAtMs = networkOfflineSince,
            )
        }

        val batterySaver = battery != null && battery <= config.saverBatteryPercent && !snapshot.batteryIsCharging
        val thermalSaver = thermalStatus != null && thermalStatus >= config.thermalSaverStatus
        if (batterySaver || thermalSaver) {
            val reason = when {
                batterySaver && thermalSaver -> "battery and thermal thresholds reached"
                batterySaver -> "battery saver threshold reached"
                else -> "thermal saver threshold reached"
            }
            return GuardDecision(
                GuardState.SAFE_SAVER,
                reason,
                shouldAlert = previousState != GuardState.SAFE_SAVER || networkAlertDue,
                coolingSinceAtMs = null,
                networkOfflineSinceAtMs = networkOfflineSince,
            )
        }

        if (previousState == GuardState.SAFE_SAVER) {
            val temp = snapshot.batteryTemperatureC
            val thermallyCool = thermalStatus != null &&
                thermalStatus < config.thermalSaverStatus &&
                (temp == null || temp <= 42f)
            val coolSince = if (thermallyCool) coolingSinceAtMs ?: now else null
            val batteryRecovered = snapshot.batteryIsCharging ||
                (battery != null && battery > config.saverBatteryPercent + 5)
            val thermalRecovered = thermallyCool && coolSince != null && now - coolSince >= THERMAL_RECOVERY_MS
            if (!batteryRecovered && !thermalRecovered) {
                return GuardDecision(
                    GuardState.SAFE_SAVER,
                    "waiting for guard recovery hysteresis",
                    shouldAlert = networkAlertDue,
                    coolingSinceAtMs = coolSince,
                    networkOfflineSinceAtMs = networkOfflineSince,
                )
            }
        }

        return GuardDecision(
            GuardState.NORMAL,
            if (snapshot.networkAvailable == true && networkOfflineSinceAtMs != null) "network recovered" else "guard conditions clear",
            shouldAlert = networkAlertDue,
            coolingSinceAtMs = null,
            networkOfflineSinceAtMs = networkOfflineSince,
        )
    }

    fun shouldEnterSaver(previousState: GuardState, snapshot: GuardSnapshot, config: GameGuardSettings): Boolean =
        decide(previousState, snapshot, config).state == GuardState.SAFE_SAVER

    fun shouldStop(previousState: GuardState, snapshot: GuardSnapshot, config: GameGuardSettings): Boolean =
        decide(previousState, snapshot, config).state == GuardState.STOPPED

    fun batteryRecoveryWindow(current: Int, previous: Int?): Boolean =
        previous == null || current >= previous + 3

    fun thermalRecoveryWindow(current: Float, previous: Float?): Boolean =
        previous == null || current <= previous - 3f

    fun networkOfflineLongEnough(elapsedMs: Long, thresholdMs: Long = 30_000L): Boolean =
        elapsedMs >= thresholdMs

    fun batteryThresholdCrossed(current: Int, threshold: Int, previous: Int?): Boolean =
        previous == null || (current <= threshold && previous > threshold) || (current > threshold && previous <= threshold)

    fun isGuardForcedSaver(previousState: GuardState, snapshot: GuardSnapshot, config: GameGuardSettings): Boolean =
        previousState == GuardState.SAFE_SAVER &&
            ((snapshot.batteryPercent != null && snapshot.batteryPercent <= config.saverBatteryPercent) ||
                (snapshot.thermalStatus != null && snapshot.thermalStatus >= config.thermalSaverStatus))

    companion object {
        private const val THERMAL_RECOVERY_MS = 5 * 60_000L
    }
}
