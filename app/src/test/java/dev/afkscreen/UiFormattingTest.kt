package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFormattingTest {
    @Test
    fun collapsesOnlyAdjacentIdenticalLogMessages() {
        val entries = listOf(
            logEntry("one", "same"),
            logEntry("two", "same"),
            logEntry("three", "different"),
            logEntry("four", "same"),
        )

        val groups = collapseConsecutiveLogEntries(entries)

        assertEquals(listOf(2, 1, 1), groups.map { it.count })
        assertEquals(listOf("one", "three", "four"), groups.map { it.entry.key })
        assertEquals(entries.take(2), groups.first().entries)
    }

    @Test
    fun keepsDifferentSourcesAndLevelsInSeparateLogGroups() {
        val entries = listOf(
            logEntry("one", "same"),
            logEntry("two", "same", source = "Backend"),
            logEntry("three", "same", level = LogLevel.ERROR),
        )

        assertEquals(listOf(1, 1, 1), collapseConsecutiveLogEntries(entries).map { it.count })
    }

    @Test
    fun removesMillisecondsOnlyFromListTimes() {
        assertEquals("05:38:37", formatLogListTime("05:38:37.912"))
        assertEquals("05:38:37", formatLogListTime("05:38:37"))
    }

    @Test
    fun summarizesLongLogRowsWithoutChangingTheStoredMessage() {
        val message = "Long backend detail ".repeat(20)

        val summary = summarizeLogMessage(message, 40)
        assertTrue(summary.length <= 40)
        assertTrue(summary.endsWith("…"))
        assertEquals("First line", summarizeLogMessage("First line\nSecond line"))
        assertEquals("First · Second", summarizeLogMessage("First; Second"))
    }

    @Test
    fun formatsSaverOutputIntervalsAsSeconds() {
        assertEquals("1 s", formatSaverInterval(1_000))
        assertEquals("0.25 s", formatSaverInterval(250))
        assertEquals("0 s", formatSaverInterval(-1))
    }

    @Test
    fun reformatsDisplayEventsOnlyForPresentation() {
        assertEquals(
            "Started ADNS on display 48",
            formatLogMessageForDisplay("Started ADNS on virtual display 48."),
        )
        assertEquals(
            "Monitoring display 48",
            formatLogMessageForDisplay("Monitoring virtual display 48."),
        )
        assertEquals(
            "Stopped display 48",
            formatLogMessageForDisplay("Stopped virtual display 48."),
        )
        assertEquals(
            "Started ADNS on display 48. Details follow",
            formatLogMessageForDisplay("Started ADNS on virtual display 48. Details follow"),
        )
    }

    private fun logEntry(
        key: String,
        message: String,
        source: String = "Session",
        level: LogLevel = LogLevel.INFO,
    ) = LogEntry(
        key = key,
        time = "05:38:37.000",
        order = key.hashCode().toLong(),
        source = source,
        level = level,
        message = message,
    )
}
