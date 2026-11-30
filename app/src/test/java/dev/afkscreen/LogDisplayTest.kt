package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Test

class LogDisplayTest {
    private fun entry(
        key: String,
        message: String,
        source: String = "Session",
        level: LogLevel = LogLevel.INFO,
        time: String = "05:38:37.005",
    ) = LogEntry(key = key, time = time, order = 0, source = source, level = level, message = message)

    @Test
    fun plainLanguageMessages() {
        assertEquals("Started ADNS on display 48", displayLogMessage("Started ADNS on virtual display 48."))
        assertEquals("Stopped display 9", displayLogMessage("Stopped virtual display 9 ."))
        assertEquals("Monitoring display 49", displayLogMessage("Monitoring virtual display 49."))
    }

    @Test
    fun keepsMultiLineMessagesIntact() {
        assertEquals("Crash\nat line 1.", displayLogMessage("Crash\nat line 1."))
    }

    @Test
    fun showsSecondsOnly() {
        assertEquals("05:38:37", logDisplayTime("05:38:37.005"))
        assertEquals("05:38:37", logDisplayTime("05:38:37"))
    }

    @Test
    fun metaLineStartsWithTheLevelForWarningsAndErrors() {
        assertEquals("05:38:37 · session", logMetaLine(entry("a", "x")))
        assertEquals("Error · 05:38:37 · backend", logMetaLine(entry("b", "x", "Backend", LogLevel.ERROR)))
        assertEquals("Warning · 05:38:37 · session", logMetaLine(entry("c", "x", level = LogLevel.WARNING)))
    }

    @Test
    fun groupsOnlyConsecutiveIdenticalMessages() {
        val groups = groupConsecutiveLogEntries(
            listOf(
                entry("1", "Stopped virtual display 9."),
                entry("2", "Stopped virtual display 9."),
                entry("3", "Started Roblox on virtual display 10."),
                entry("4", "Stopped virtual display 9."),
            ),
        )
        assertEquals(listOf(2, 1, 1), groups.map { it.count })
        assertEquals("1", groups.first().first.key)
    }

    @Test
    fun doesNotGroupAcrossSourceOrLevel() {
        val groups = groupConsecutiveLogEntries(
            listOf(
                entry("1", "Task enumeration failed", "Backend", LogLevel.ERROR),
                entry("2", "Task enumeration failed", "Session", LogLevel.ERROR),
                entry("3", "Task enumeration failed", "Session", LogLevel.WARNING),
            ),
        )
        assertEquals(3, groups.size)
    }

    @Test
    fun copyKeepsEveryOriginalLine() {
        val group = LogGroup(
            listOf(
                entry("1", "Stopped virtual display 9.", time = "16:05:05.364"),
                entry("2", "Stopped virtual display 9.", time = "16:05:05.576"),
            ),
        )
        assertEquals(
            "16:05:05.364 Session: Stopped virtual display 9.\n16:05:05.576 Session: Stopped virtual display 9.",
            copyTextForGroup(group),
        )
    }
}
