package dev.afkscreen

import java.net.URI

sealed interface LaunchLinkValidation {
    data class Valid(val uri: String) : LaunchLinkValidation
    data class Invalid(val reason: String) : LaunchLinkValidation
}

object LaunchLinkDomain {
    private val schemePattern = Regex("[A-Za-z][A-Za-z0-9+.-]*")
    private val packageNamePattern = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")

    fun validatePackageName(packageName: String): Boolean =
        packageNamePattern.matches(packageName)

    fun validate(value: String): LaunchLinkValidation {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return LaunchLinkValidation.Invalid("Launch link is empty.")
        if (trimmed != value) return LaunchLinkValidation.Invalid("Launch link cannot start or end with whitespace.")
        if (value.contains("#Intent;", ignoreCase = true)) {
            return LaunchLinkValidation.Invalid("Intent links and embedded extras are not supported.")
        }
        val uri = try {
            URI(value)
        } catch (_: Exception) {
            return LaunchLinkValidation.Invalid("Launch link is not a valid URI.")
        }
        val scheme = uri.scheme ?: return LaunchLinkValidation.Invalid("Launch link must include a URI scheme.")
        if (!schemePattern.matches(scheme)) {
            return LaunchLinkValidation.Invalid("Launch link has an invalid URI scheme.")
        }
        when (scheme.lowercase()) {
            "intent" -> return LaunchLinkValidation.Invalid("Intent links and embedded extras are not supported.")
            "file", "content", "javascript", "data" ->
                return LaunchLinkValidation.Invalid("The $scheme scheme is not supported for app launch links.")
            "http", "https" -> if (uri.host.isNullOrBlank()) {
                return LaunchLinkValidation.Invalid("HTTP launch links must include a host.")
            }
        }
        return LaunchLinkValidation.Valid(uri.toASCIIString())
    }
}
