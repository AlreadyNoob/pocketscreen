package dev.afkscreen

import android.os.Build
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier

internal enum class LogLevel { INFO, WARNING, ERROR }

internal data class LogEntry(
    val key: String,
    val time: String,
    val order: Long,
    val source: String,
    val level: LogLevel,
    val message: String,
)

internal data class DiagnosticRow(val label: String, val value: String, val passed: Boolean)

internal fun diagnosticRows(text: String, shizukuState: ShizukuBridge.State): List<DiagnosticRow> {
    fun value(prefix: String): String? = text.lineSequence()
        .firstOrNull { it.startsWith(prefix, ignoreCase = true) }
        ?.substringAfter(':')
        ?.trim()

    val rootBackend = text.lineSequence().any { it.equals("Root access active", ignoreCase = true) }
    val binder = value("Shizuku binder alive")
    val permission = value("Shizuku permission granted")
    val service = value("Display UserService connected") ?: value("Display service connected")
    val sdk = value("Android SDK")
    val uid = value("Backend uid")
    val identity = value("Identity context package")
    val displayResult = text.lineSequence().firstOrNull { it.startsWith("Display diagnostic ") }
    return listOf(
        DiagnosticRow(
            if (rootBackend) "Root backend" else "Shizuku binder",
            if (rootBackend) "Connected" else binder ?: "Not available",
            rootBackend || binder?.equals("true", true) == true,
        ),
        DiagnosticRow(
            if (rootBackend) "Root authorization" else "Shizuku permission",
            if (rootBackend) "Granted" else permission ?: "Not available",
            rootBackend || permission?.equals("true", true) == true,
        ),
        DiagnosticRow(
            "Display backend",
            service ?: if (shizukuState == ShizukuBridge.State.Ready) "Connected" else "Not connected",
            service?.equals("true", true) == true || shizukuState == ShizukuBridge.State.Ready,
        ),
        DiagnosticRow(
            "Android SDK",
            sdk ?: "${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})",
            sdk != null || Build.VERSION.SDK_INT >= 33,
        ),
        DiagnosticRow(
            "Backend UID",
            uid ?: "Not available",
            uid == "2000" || uid == "0",
        ),
        DiagnosticRow(
            "Identity package",
            identity ?: "Not available",
            identity == "com.android.shell" || identity == "root",
        ),
        DiagnosticRow(
            "Display test",
            displayResult?.substringAfter(':')?.trim() ?: "Not run",
            displayResult?.contains("PASSED", true) == true,
        ),
    )
}

private val logTimePattern = Regex("^(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})\\s+(.*)$")
private val longLogTokenPattern = Regex("\\S{28,}")
private val diagnosticEpochRegex = Regex("(?m)^(\\d{13}) ")

internal fun parseLogTimeline(sessionLog: String, backendLog: String, crashLog: String): List<LogEntry> {
    val entries = mutableListOf<LogEntry>()
    var sequence = 0L

    fun consume(source: String, raw: String) {
        var current: LogEntry? = null
        formatDiagnosticLog(raw).lineSequence().forEach { line ->
            val match = logTimePattern.matchEntire(line)
            if (match != null) {
                current?.let(entries::add)
                val hours = match.groupValues[1].toLong()
                val minutes = match.groupValues[2].toLong()
                val seconds = match.groupValues[3].toLong()
                val millis = match.groupValues[4].toLong()
                val message = match.groupValues[5]
                val level = message.toLogLevel()
                current = LogEntry(
                    key = "$source:$sequence",
                    time = match.groupValues.take(5).drop(1).joinToString(":")
                        .replace(Regex(":(\\d{3})$"), ".$1"),
                    order = ((hours * 60 + minutes) * 60 + seconds) * 1_000 + millis + sequence,
                    source = if (source == "Crash") "Session" else source,
                    level = if (source == "Crash") LogLevel.ERROR else level,
                    message = message,
                )
                sequence++
            } else if (line.isNotBlank()) {
                val previous = current
                if (previous != null) current = previous.copy(message = "${previous.message}\n$line")
                else {
                    current = LogEntry(
                        key = "$source:$sequence",
                        time = "00:00:00.000",
                        order = sequence,
                        source = if (source == "Crash") "Session" else source,
                        level = if (source == "Crash") LogLevel.ERROR else line.toLogLevel(),
                        message = line,
                    )
                    sequence++
                }
            }
        }
        current?.let(entries::add)
    }

    consume("Session", sessionLog)
    consume("Backend", backendLog)
    consume("Crash", crashLog)
    return entries.sortedWith(compareBy<LogEntry> { it.order }.thenBy { it.key })
}

private fun String.toLogLevel(): LogLevel = when {
    contains("error", ignoreCase = true) ||
        contains("exception", ignoreCase = true) ||
        contains("failed", ignoreCase = true) ||
        contains("crash", ignoreCase = true) -> LogLevel.ERROR
    contains("warn", ignoreCase = true) ||
        contains("retry", ignoreCase = true) -> LogLevel.WARNING
    else -> LogLevel.INFO
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun LogTimelineRow(group: LogGroup, onCopy: () -> Unit) {
    val entry = group.first
    var expanded by remember(entry.key) { mutableStateOf(false) }
    val isDiagnostic = entry.message.contains('=') || entry.message.contains(';')
    val message = remember(entry.message) { displayLogMessage(entry.message) }
    val summary = remember(entry.message) {
        message.lineSequence().firstOrNull().orEmpty()
            .replace(Regex("\\s*;\\s*"), " · ")
            .take(180)
    }
    val scheme = MaterialTheme.colorScheme
    val tickColor = when (entry.level) {
        LogLevel.INFO -> AppColors.levelTick
        LogLevel.WARNING -> semanticStatusColor(AppColors.warning, AppColors.warningOnLightSurface)
        LogLevel.ERROR -> scheme.error
    }
    val metaColor = when (entry.level) {
        LogLevel.INFO -> scheme.onSurfaceVariant
        LogLevel.WARNING -> semanticStatusColor(AppColors.warning, AppColors.warningOnLightSurface)
        LogLevel.ERROR -> scheme.error
    }
    Column(
        Modifier.fillMaxWidth().combinedClickable(
            onClick = { if (isDiagnostic) expanded = !expanded },
            onLongClick = onCopy,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = AfkSpacing.x4, vertical = AfkSpacing.logRowVertical),
            horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x1),
        ) {
            Box(
                Modifier.fillMaxHeight()
                    .width(AfkSizes.logLevelTickWidth)
                    .clip(RoundedCornerShape(AfkRadii.logLevelTick))
                    .background(tickColor),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AfkSpacing.x1)) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        if (isDiagnostic && !expanded) summary.withBreakOpportunities() else message.withBreakOpportunities(),
                        Modifier.weight(1f),
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        softWrap = true,
                    )
                    if (group.count > 1) {
                        Box(
                            Modifier.padding(start = AfkSpacing.x2)
                                .clip(RoundedCornerShape(AfkRadii.segmentedInner))
                                .background(scheme.surfaceContainerHigh)
                                .padding(horizontal = AfkSpacing.x1, vertical = AfkSpacing.x1),
                        ) {
                            Text(
                                "×${group.count}",
                                color = scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Text(
                    logMetaLine(entry),
                    color = metaColor,
                    style = AfkType.mono,
                )
                if (isDiagnostic && expanded) {
                    message.split(';', '\n')
                        .map(String::trim)
                        .filter(String::isNotBlank)
                        .forEach { field ->
                            val separator = field.indexOfFirst { it == '=' || it == ':' }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AfkSpacing.x2)) {
                                Text(
                                    if (separator > 0) field.substring(0, separator).trim() else "Detail",
                                    Modifier.width(AfkSizes.diagnosticLabelWidth),
                                    color = scheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    if (separator > 0) field.substring(separator + 1).trim() else field,
                                    Modifier.weight(1f),
                                    style = AfkType.mono,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                        }
                }
            }
        }
        HorizontalDivider(
            thickness = AfkBorders.hairlineWidth,
            color = scheme.outlineVariant,
        )
    }
}

private fun String.withBreakOpportunities(): String =
    longLogTokenPattern.replace(this) { match -> match.value.chunked(18).joinToString("\u200B") }

internal fun ShizukuBridge.State.toDisplayText(): String = when (this) {
    ShizukuBridge.State.Checking -> "Checking connection…"
    ShizukuBridge.State.Unavailable -> "${ShizukuBridge.backendLabel} isn't running. Start it, then reconnect."
    ShizukuBridge.State.PermissionRequired -> "Allow Shizuku to continue."
    ShizukuBridge.State.PermissionDenied -> "Shizuku permission is off. Allow it in Shizuku."
    ShizukuBridge.State.Binding -> "Connecting…"
    ShizukuBridge.State.Ready -> "Connected"
    is ShizukuBridge.State.Error -> "Can't connect to ${ShizukuBridge.backendLabel}. Check it and try again."
}

internal fun formatDiagnosticLog(log: String): String =
    diagnosticEpochRegex.replace(log) { match ->
        val timestamp = match.groupValues[1].toLongOrNull() ?: return@replace match.value
        "${java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date(timestamp))} "
    }
