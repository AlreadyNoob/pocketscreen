package dev.afkscreen

internal enum class SessionDisplayStatus {
    RUNNING,
    APP_CLOSED,
    DISPLAY_LOST,
}

internal fun formatSessionUptime(minutes: Long): String {
    val safeMinutes = minutes.coerceAtLeast(0)
    return if (safeMinutes < 60) {
        "$safeMinutes min"
    } else {
        "${safeMinutes / 60} h ${safeMinutes % 60} min"
    }
}

internal fun formatAppCount(count: Int): String =
    if (count == 1) "1 app" else "${count.coerceAtLeast(0)} apps"

internal fun hostedAppStateLabel(state: HostedAppState): String = when (state) {
    HostedAppState.RUNNING -> "Running"
    HostedAppState.STOPPED -> "Stopped"
    HostedAppState.CRASHED -> "Crashed"
    HostedAppState.RESTARTING -> "Restarting"
}

internal fun sessionDisplayStatus(
    displayAlive: Boolean,
    appStates: Iterable<HostedAppState>,
): SessionDisplayStatus = when {
    !displayAlive -> SessionDisplayStatus.DISPLAY_LOST
    appStates.any { it == HostedAppState.RUNNING } -> SessionDisplayStatus.RUNNING
    else -> SessionDisplayStatus.APP_CLOSED
}

internal fun SessionDisplayStatus.label(): String = when (this) {
    SessionDisplayStatus.RUNNING -> "Running"
    SessionDisplayStatus.APP_CLOSED -> "App closed"
    SessionDisplayStatus.DISPLAY_LOST -> "Display lost"
}

/** Subtitle under the Sessions title; connection state is carried by the adjacent status dot. */
internal fun sessionsHeaderSubtitle(
    runningCount: Int,
    backendLabel: String,
): String {
    val running = if (runningCount <= 0) "Nothing running" else "$runningCount running"
    return "$running · $backendLabel"
}
