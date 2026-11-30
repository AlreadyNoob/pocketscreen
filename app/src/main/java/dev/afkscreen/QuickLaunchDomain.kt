package dev.afkscreen

import java.util.Locale

object QuickLaunchDomain {
    fun sanitizeAppLabel(label: String): String = label.trim().ifBlank { "App" }

    fun foregroundLaunchKey(packageName: String): String = packageName.lowercase(Locale.US)

    fun isLikelyForegroundApp(packageName: String): Boolean =
        packageName.matches(Regex("^[a-zA-Z0-9_.]+$"))

    fun quickLaunchTitle(appLabel: String): String = "Launch ${sanitizeAppLabel(appLabel)}"
}
