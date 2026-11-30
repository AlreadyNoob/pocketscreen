package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionDisplayTextTest {
    @Test
    fun formatsUptimeAtMinuteBoundaries() {
        assertEquals("0 min", formatSessionUptime(0))
        assertEquals("59 min", formatSessionUptime(59))
        assertEquals("1 h 0 min", formatSessionUptime(60))
        assertEquals("1 h 1 min", formatSessionUptime(61))
        assertEquals("0 min", formatSessionUptime(-1))
    }

    @Test
    fun formatsAppCountWithPluralization() {
        assertEquals("0 apps", formatAppCount(0))
        assertEquals("1 app", formatAppCount(1))
        assertEquals("2 apps", formatAppCount(2))
    }

    @Test
    fun labelsEveryHostedAppState() {
        assertEquals("Running", hostedAppStateLabel(HostedAppState.RUNNING))
        assertEquals("Stopped", hostedAppStateLabel(HostedAppState.STOPPED))
        assertEquals("Crashed", hostedAppStateLabel(HostedAppState.CRASHED))
        assertEquals("Restarting", hostedAppStateLabel(HostedAppState.RESTARTING))
    }

    @Test
    fun derivesSessionStatusFromDisplayAndHostedAppState() {
        HostedAppState.values().forEach { state ->
            val aliveStatus = if (state == HostedAppState.RUNNING) {
                SessionDisplayStatus.RUNNING
            } else {
                SessionDisplayStatus.APP_CLOSED
            }
            val statusWhenAlive = sessionDisplayStatus(true, listOf(state))
            assertEquals(aliveStatus, statusWhenAlive)
            assertEquals(
                if (state == HostedAppState.RUNNING) "Running" else "App closed",
                statusWhenAlive.label(),
            )
            val statusWhenLost = sessionDisplayStatus(false, listOf(state))
            assertEquals(
                SessionDisplayStatus.DISPLAY_LOST,
                statusWhenLost,
            )
            assertEquals("Display lost", statusWhenLost.label())
        }
    }

    @Test
    fun buildsTheSessionsHeaderSubtitle() {
        assertEquals("Nothing running · Shizuku", sessionsHeaderSubtitle(0, "Shizuku"))
        assertEquals("1 running · Root", sessionsHeaderSubtitle(1, "Root"))
        assertEquals("2 running · Shizuku", sessionsHeaderSubtitle(2, "Shizuku"))
    }
}
