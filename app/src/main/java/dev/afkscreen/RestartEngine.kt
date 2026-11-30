package dev.afkscreen

data class RestartObservation(
    val policy: RestartPolicy,
    val ownedByUser: Boolean,
    val isRunning: Boolean,
    val restartCount: Int,
    val maxRestartAttempts: Int,
    val sessionStartedAtMs: Long,
    val lastRestartAtMs: Long? = null,
    val missingSinceAtMs: Long? = null,
    val pauseUntilMs: Long? = null,
)

sealed interface RestartDecision {
    data class Wait(val reason: String, val missingSinceAtMs: Long?) : RestartDecision
    data class Relaunch(val reason: String, val attemptNumber: Int) : RestartDecision
    data class Suppressed(val reason: String) : RestartDecision
    data class AttemptsExhausted(val reason: String) : RestartDecision
    data class ResetAttempts(val reason: String) : RestartDecision
}

class RestartEngine(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun decide(observation: RestartObservation): RestartDecision {
        val now = clock()
        if (observation.isRunning) {
            val lastRestartAt = observation.lastRestartAtMs
            return if (lastRestartAt != null &&
                now - lastRestartAt >= STABLE_RESET_INTERVAL_MS &&
                observation.restartCount > 0
            ) {
                RestartDecision.ResetAttempts("app has remained running for at least 2 minutes")
            } else {
                RestartDecision.Suppressed("app is present on the display")
            }
        }
        if (observation.ownedByUser) {
            return RestartDecision.Suppressed("app was closed or force-stopped by the user")
        }
        if (observation.policy == RestartPolicy.NEVER) {
            return RestartDecision.Suppressed("restart policy is Never")
        }
        if (observation.pauseUntilMs?.let { now < it } == true) {
            return RestartDecision.Wait("manual restart/stop grace is active", observation.missingSinceAtMs)
        }

        val missingSince = observation.missingSinceAtMs ?: now
        if (now - observation.sessionStartedAtMs < STARTUP_GRACE_MS) {
            return RestartDecision.Wait("session startup grace is active", missingSince)
        }
        if (observation.restartCount >= observation.maxRestartAttempts.coerceAtLeast(0)) {
            return RestartDecision.AttemptsExhausted("maximum restart attempts reached")
        }

        val delayIndex = observation.restartCount.coerceIn(0, BACKOFF_DELAYS_MS.lastIndex)
        val backoffMs = BACKOFF_DELAYS_MS[delayIndex]
        val backoffAnchor = observation.lastRestartAtMs ?: missingSince
        if (now - backoffAnchor < backoffMs) {
            return RestartDecision.Wait("waiting for ${backoffMs / 1_000}s restart backoff", missingSince)
        }

        return RestartDecision.Relaunch(
            reason = if (observation.policy == RestartPolicy.ALWAYS) {
                "app is missing and policy is Always"
            } else {
                "app disappeared unexpectedly under On crash policy"
            },
            attemptNumber = observation.restartCount + 1,
        )
    }

    companion object {
        const val STARTUP_GRACE_MS = 30_000L
        const val STABLE_RESET_INTERVAL_MS = 120_000L
        val BACKOFF_DELAYS_MS = listOf(5_000L, 15_000L, 45_000L, 120_000L, 300_000L)
    }
}
