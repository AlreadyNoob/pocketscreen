package dev.afkscreen

/** Consecutive identical log lines shown as one row with a "×N" badge. */
internal data class LogGroup(val entries: List<LogEntry>) {
    val first: LogEntry get() = entries.first()
    val count: Int get() = entries.size
}

/** Plain-language log text for the list: no "virtual", no trailing period on one-line messages. */
internal fun displayLogMessage(message: String): String {
    val plain = message.replace("virtual display", "display", ignoreCase = true)
    return if ('\n' in plain) plain else plain.trimEnd().removeSuffix(".").trimEnd()
}

/** "05:38:37.005" becomes "05:38:37". Copy and share keep the full timestamp. */
internal fun logDisplayTime(time: String): String = time.substringBefore('.')

internal fun logLevelWord(level: LogLevel): String = when (level) {
    LogLevel.INFO -> "Info"
    LogLevel.WARNING -> "Warning"
    LogLevel.ERROR -> "Error"
}

/** Meta line under a message. Warnings and errors start with the level word so colour is never the only cue. */
internal fun logMetaLine(entry: LogEntry): String {
    val base = "${logDisplayTime(entry.time)} · ${entry.source.lowercase()}"
    return if (entry.level == LogLevel.INFO) base else "${logLevelWord(entry.level)} · $base"
}

internal fun groupConsecutiveLogEntries(entries: List<LogEntry>): List<LogGroup> {
    val groups = mutableListOf<MutableList<LogEntry>>()
    entries.forEach { entry ->
        val current = groups.lastOrNull()
        val previous = current?.last()
        val same = previous != null &&
            previous.source == entry.source &&
            previous.level == entry.level &&
            displayLogMessage(previous.message) == displayLogMessage(entry.message)
        if (same) current!!.add(entry) else groups.add(mutableListOf(entry))
    }
    return groups.map { LogGroup(it.toList()) }
}

/** Every original line, full timestamps, for the clipboard. */
internal fun copyTextForGroup(group: LogGroup): String =
    group.entries.joinToString("\n") { "${it.time} ${it.source}: ${it.message}" }
