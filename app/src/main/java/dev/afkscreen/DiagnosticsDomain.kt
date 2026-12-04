package dev.afkscreen

import java.time.Instant

enum class DiagnosticCategory(
    val title: String,
    val description: String,
    val requiresApp: Boolean = false,
) {
    DEVICE_INFO(
        "Phone & Android",
        "Device, display, battery, thermal, memory, storage, and network information.",
    ),
    BACKEND(
        "Root / Shizuku backend",
        "Backend authorization, service identity, and a temporary display allocation check.",
    ),
    VIRTUAL_DISPLAY(
        "Virtual display & viewer",
        "Live display health and performance, or a temporary display test if none is running.",
    ),
    AFK_SESSION(
        "AFK app session",
        "Launch the selected app in a new virtual display and inspect the running session.",
        requiresApp = true,
    ),
    SAVER(
        "Saver & Resource Saver",
        "Inspect configured saver options and live session state; mutating resource controls are not applied.",
        requiresApp = true,
    ),
    GUARDS(
        "AFK guards & recovery",
        "Inspect battery, thermal, network, restart, and recovery configuration.",
        requiresApp = true,
    ),
    PROFILES(
        "Profiles & schedules",
        "Inspect profile serialization, schedules, auto-stop, reboot restore, snapshots, and frozen checks.",
        requiresApp = true,
    ),
    PERMISSIONS(
        "Permissions & notifications",
        "Check app permissions and power-management access used by session features.",
    ),
    LOGS_STORAGE(
        "Logs & report storage",
        "Verify diagnostic report storage and summarize available app logs.",
    ),
}

enum class DiagnosticStatus {
    PASS,
    FAIL,
    INFO,
    MANUAL,
    UNAVAILABLE,
}

data class DiagnosticCheck(
    val label: String,
    val status: DiagnosticStatus,
    val detail: String,
)

data class DiagnosticReport(
    val category: DiagnosticCategory,
    val timestampMillis: Long,
    val appPackage: String?,
    val checks: List<DiagnosticCheck>,
)

object DiagnosticReportFormatter {
    fun format(report: DiagnosticReport): String = buildString {
        appendLine("VScreen diagnostics")
        appendLine("Category: ${report.category.title}")
        appendLine("Generated: ${Instant.ofEpochMilli(report.timestampMillis)}")
        report.appPackage?.let { appendLine("Selected app: $it") }
        appendLine()
        report.checks.forEach { check ->
            appendLine("[${check.status}] ${check.label}: ${check.detail}")
        }
    }.trimEnd()

    fun fileName(category: DiagnosticCategory, timestampMillis: Long): String =
        "${category.name.lowercase()}_$timestampMillis.txt"
}
