package dev.afkscreen

import kotlin.math.roundToInt

enum class SaverSessionMode {
    NORMAL,
    SAVER,
    VIEWER_TEMPORARY_NORMAL,
}

data class DisplayResolution(val width: Int, val height: Int, val densityDpi: Int)

object SaverDomain {
    val outputIntervalsMs = listOf(500, 1_000, 2_000, 5_000)

    fun normalizedInterval(intervalMs: Int): Int =
        outputIntervalsMs.minBy { kotlin.math.abs(it.toLong() - intervalMs.toLong()) }

    fun effectiveMode(saverEnabled: Boolean, viewerOpen: Boolean): SaverSessionMode = when {
        !saverEnabled -> SaverSessionMode.NORMAL
        viewerOpen -> SaverSessionMode.VIEWER_TEMPORARY_NORMAL
        else -> SaverSessionMode.SAVER
    }

    fun shouldManuallyDisableGuardSaver(requestedEnabled: Boolean, guardSaverEnabled: Boolean): Boolean =
        !requestedEnabled && guardSaverEnabled

    fun safetyCheckDelaysMs(resolutionChanged: Boolean): List<Long> =
        if (resolutionChanged) listOf(15_000L) else listOf(5_000L, 5_000L)

    fun scaledResolution(
        width: Int,
        height: Int,
        densityDpi: Int,
        percent: Int,
    ): DisplayResolution {
        require(width in 320..4096 && height in 320..4096 && densityDpi in 120..640)
        require(percent in setOf(0, 50, 75)) { "Scale must be 50%, 75%, or smallest allowed." }

        val requestedScale = if (percent == 0) {
            minOf(1f, maxOf(320f / width, 320f / height))
        } else {
            percent / 100f
        }
        val maxScale = minOf(4096f / width, 4096f / height, 640f / densityDpi)
        val minScale = maxOf(320f / width, 320f / height, 120f / densityDpi)
        val scale = requestedScale.coerceIn(minScale, maxScale)

        fun evenDimension(value: Int): Int = (value / 2 * 2).coerceIn(320, 4096)
        val scaledWidth = evenDimension((width * scale).roundToInt())
        val scaledHeight = evenDimension((height * scale).roundToInt())
        val scaledDensity = (densityDpi * scale).roundToInt().coerceIn(120, 640)
        return DisplayResolution(scaledWidth, scaledHeight, scaledDensity)
    }

    fun saverResolution(
        original: DisplayResolution,
        reduceResolution: Boolean,
        viewerVisible: Boolean,
        returnToNormalInViewer: Boolean,
        packageIncompatible: Boolean,
        scalePercent: Int,
    ): DisplayResolution = if (
        reduceResolution &&
        !(viewerVisible && returnToNormalInViewer) &&
        !packageIncompatible
    ) {
        scaledResolution(original.width, original.height, original.densityDpi, scalePercent)
    } else {
        original
    }

    fun resizedPackages(
        packages: Set<String>,
        packageName: String,
        doesNotLikeResize: Boolean,
    ): Set<String> = if (doesNotLikeResize) packages + packageName else packages - packageName

    fun shouldAttemptResize(packages: Set<String>, packageName: String): Boolean =
        packageName !in packages

    fun resumedActivityOnDisplay(dumpsys: String, packageName: String, displayId: Int): Boolean? {
        if (!dumpsys.contains("ACTIVITY MANAGER ACTIVITIES")) return null
        val activityBlocks = dumpsys.split(
            Regex("(?m)(?=^\\s*\\* Hist\\s+#\\d+: ActivityRecord)"),
        )
        return activityBlocks.any { block ->
            Regex("(?m)^\\s*packageName=${Regex.escape(packageName)}(?:\\s|$)").containsMatchIn(block) &&
                Regex("(?m)^\\s*state=RESUMED(?:\\s|$)").containsMatchIn(block) &&
                Regex("\\bdisplay=$displayId\\b").containsMatchIn(block)
        }
    }
}
