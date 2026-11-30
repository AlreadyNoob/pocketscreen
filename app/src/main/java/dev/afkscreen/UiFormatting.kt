package dev.afkscreen

internal data class CollapsedLogGroup(val entries: List<LogEntry>) {
    val entry: LogEntry get() = entries.first()
    val count: Int get() = entries.size
}

internal fun collapseConsecutiveLogEntries(entries: List<LogEntry>): List<CollapsedLogGroup> {
    val groups = mutableListOf<MutableList<LogEntry>>()
    entries.forEach { entry ->
        val previous = groups.lastOrNull()?.lastOrNull()
        if (previous != null &&
            previous.source == entry.source &&
            previous.level == entry.level &&
            previous.message == entry.message
        ) {
            groups.last().add(entry)
        } else {
            groups += mutableListOf(entry)
        }
    }
    return groups.map { CollapsedLogGroup(it.toList()) }
}

internal fun formatLogListTime(time: String): String = time.substringBefore('.')

internal fun summarizeLogMessage(message: String, maxLength: Int = 140): String {
    val limit = maxLength.coerceAtLeast(1)
    val firstLine = message.lineSequence().firstOrNull().orEmpty()
        .replace(Regex("\\s*;\\s*"), " · ")
    return if (firstLine.length > limit) {
        firstLine.take(limit - 1).trimEnd() + "…"
    } else {
        firstLine
    }
}

internal fun formatSaverInterval(intervalMs: Int): String {
    val seconds = (intervalMs.coerceAtLeast(0) / 1_000.0).toString().removeSuffix(".0")
    return "$seconds s"
}

internal fun formatLogMessageForDisplay(message: String): String {
    val displayMessage = message
        .replace(" on virtual display ", " on display ")
        .replace("Monitoring virtual display ", "Monitoring display ")
        .replace("Stopped virtual display ", "Stopped display ")
    return if (
        displayMessage.matches(Regex("Started .+ on display \\d+\\.")) ||
        displayMessage.matches(Regex("Monitoring display \\d+\\.")) ||
        displayMessage.matches(Regex("Stopped display \\d+\\."))
    ) {
        displayMessage.dropLast(1)
    } else {
        displayMessage
    }
}
