package dev.afkscreen

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class AppThemeMode { DARK, LIGHT, SYSTEM }

object AfkSpacing {
    val x1 = 8.dp
    val x2 = 8.dp
    val x3 = 16.dp
    val x4 = 16.dp
    val x6 = 24.dp
    val screenHorizontal = x4
    val sectionHorizontal = x4
    val cardInner = 16.dp
    val listGap = x3
    val segmentGap = 8.dp
    val rowHorizontal = 16.dp
    val rowVertical = 8.dp
    val logRowVertical = 8.dp
    val cardPadding = 16.dp
    val tabGap = 24.dp
    val bottomListClearance = 88.dp
}

object AfkRadii {
    /** Inner corners of segmented rows and small badges. */
    val segmentedInner = 8.dp
    /** Buttons, pills, preview frame, app icons, menus. */
    val small = 12.dp
    /** Search field, FAB, banners. */
    val medium = 16.dp
    /** Session card and the outer corners of segmented groups. */
    val card = 20.dp
    /** Dialogs and bottom sheets. */
    val large = 24.dp
    val logLevelTick = 3.dp
}

object AfkSizes {
    val buttonHeight = 48.dp
    val icon = 20.dp
    val appIcon = 40.dp
    val sessionAppIcon = 36.dp
    val statusDot = 8.dp
    val previewLiveDot = 6.dp
    val loadingLineHeight = 8.dp
    val listRowMinHeight = 56.dp
    val bannerMinHeight = 56.dp
    val previewThumbWidth = 92.dp
    val previewThumbMaxHeight = 168.dp
    val previewMaxHeight = 300.dp
    val previewExpandedHeight = 320.dp
    val previewPlaceholderIcon = 28.dp
    val previewBadgeInset = AfkSpacing.x2
    val dialogListMaxHeight = 440.dp
    val newSessionSheetMaxHeight = 720.dp
    val viewerTasksListHeight = 360.dp
    val viewerAppsListHeight = 340.dp
    val historyGridCellWidth = 104.dp
    val historyGridMaxHeight = 480.dp
    val historyThumbnailHeight = 100.dp
    val historyPreviewMaxHeight = 640.dp
    val diagnosticLabelWidth = 112.dp
    val logLevelTickWidth = 3.dp
    val logLevelTickHeight = 28.dp
    val fabHeight = 56.dp
    val buttonVisualHeight = 48.dp
    val headerStatusDot = 8.dp
    val searchFieldHeight = 48.dp
    val latestPillHeight = 40.dp
    val chevron = 18.dp
    val navIcon = 22.dp
    val toolbarIcon = 20.dp
}

object AfkMotion {
    const val pressMillis = 120
    const val layoutMillis = 200
    const val screenMillis = 280
}

object AfkBorders {
    val hairlineWidth = 1.dp
}

object AfkElevation {
    val flat = 0.dp
}

data class AppearanceSettings(
    val mode: AppThemeMode = AppThemeMode.DARK,
    // Retained for reading/writing existing preferences; canonical palettes ignore these options.
    val pureBlack: Boolean = false,
    val dynamicColor: Boolean = false,
)

fun Context.readAppearanceSettings(): AppearanceSettings {
    val preferences = getSharedPreferences("afkscreen_settings", Context.MODE_PRIVATE)
    return AppearanceSettings(
        mode = runCatching {
            AppThemeMode.valueOf(preferences.getString("theme_mode", "DARK").orEmpty())
        }.getOrDefault(AppThemeMode.DARK),
        pureBlack = preferences.getBoolean("pure_black", false),
        dynamicColor = preferences.getBoolean("dynamic_color", false),
    )
}

fun ComponentActivity.enableAfkEdgeToEdge(appearance: AppearanceSettings) {
    val dark = when (appearance.mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }
    enableEdgeToEdge(
        statusBarStyle = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        },
        navigationBarStyle = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        },
    )
    val windowBackground = if (dark) AppColors.background.toArgb() else AfkColorSchemes.light.background.toArgb()
    window.setBackgroundDrawable(ColorDrawable(windowBackground))
}

object AppColors {
    val background = Color(0xFF071A17)
    val surface = Color(0xFF0D2420)
    val surfaceContainerLow = Color(0xFF0A201B)
    val surfaceContainer = Color(0xFF102A25)
    val surfaceContainerHigh = Color(0xFF193A33)
    val surfaceContainerHighest = Color(0xFF22463E)
    val primary = Color(0xFF72E0BE)
    val onPrimary = Color(0xFF06352B)
    val primaryContainer = Color(0xFF16483B)
    val onPrimaryContainer = Color(0xFFC1F6E3)
    val accent = primary
    val accentText = primary
    val accentTonalContent = Color(0xFFC1F6E3)
    val accentTonalFill = Color(0xFF17493B)
    val secondary = accent
    val onSecondary = background
    val secondaryContainer = Color(0xFF1C4137)
    val onSecondaryContainer = Color(0xFFD1F8EA)
    val text = Color(0xFFF0F7F4)
    val secondaryText = Color(0xFFB8CCC4)
    val icon = Color(0xFFC2D3CC)
    val tertiary = icon
    val onTertiary = background
    val tertiaryContainer = surfaceContainerHigh
    val onTertiaryContainer = text
    val outline = Color(0xFFA1B9AE)
    val outlineVariant = Color(0xFF82998F)
    val success = Color(0xFF72D9A0)
    val successOnLightSurface = Color(0xFF176A43)
    val warning = Color(0xFFFFD084)
    val warningOnLightSurface = Color(0xFF875000)
    val error = Color(0xFFFF8F85)
    val errorContainer = Color(0xFF552D2B)
    val onErrorContainer = Color(0xFFFFDAD6)
    val onError = Color(0xFF4A0E0A)
    val inversePrimary = Color(0xFF006B54)
    val inverseSurface = Color(0xFFE0EEE8)
    val inverseOnSurface = Color(0xFF182C25)
    val surfaceBright = surfaceContainerHighest
    val surfaceDim = background
    val surfaceContainerLowest = background
    val scrim = Color(0xFF000000)
    val neutral = secondaryText
    val levelTick = outlineVariant
    val offTrack = outlineVariant
    val accentTonal = accentTonalContent
    val disabledContent = secondaryText
    val focus = primary
    val loading = primary
    val pressedStateLayer = Color(0x3372E0BE)
    val previewScrim = Color(0xE6071A17)
    val onPreviewScrim = text
}

object AfkLightColors {
    val background = Color(0xFFF3F8F5)
    val surface = Color(0xFFFCFEFD)
    val surfaceContainerLow = Color(0xFFF7FBF9)
    val surfaceContainer = Color(0xFFEEF5F1)
    val surfaceContainerHigh = Color(0xFFE4EEE8)
    val surfaceContainerHighest = Color(0xFFD8E8E0)
    val primary = Color(0xFF006B54)
    val onPrimary = Color(0xFFFFFFFF)
    val primaryContainer = Color(0xFFC8EEDD)
    val onPrimaryContainer = Color(0xFF063B2D)
    val inversePrimary = AppColors.primary
    val secondary = Color(0xFF12624D)
    val onSecondary = Color(0xFFFFFFFF)
    val accentText = primary
    val accentTonalContent = Color(0xFF063B2D)
    val accentTonalFill = Color(0xFFD7F2E6)
    val secondaryContainer = Color(0xFFD7F2E6)
    val onSecondaryContainer = Color(0xFF103D30)
    val tertiary = Color(0xFF49675C)
    val onTertiary = Color(0xFFFFFFFF)
    val tertiaryContainer = Color(0xFFE5EEE9)
    val onTertiaryContainer = Color(0xFF1E3B30)
    val text = Color(0xFF142720)
    val secondaryText = Color(0xFF465C52)
    val icon = Color(0xFF334A40)
    val outline = Color(0xFF627A6E)
    val outlineVariant = Color(0xFF6E877B)
    val success = Color(0xFF176A43)
    val warning = Color(0xFF875000)
    val error = Color(0xFFB3261E)
    val errorContainer = Color(0xFFFBE2DF)
    val onErrorContainer = Color(0xFF5A1612)
    val onError = onPrimary
    val inverseSurface = Color(0xFF1D342B)
    val inverseOnSurface = Color(0xFFEAF4EE)
    val surfaceBright = surface
    val surfaceDim = Color(0xFFE0EAE4)
    val surfaceContainerLowest = Color(0xFFFFFFFF)
    val scrim = Color(0xFF000000)
    val neutral = secondaryText
    val levelTick = outlineVariant
    val offTrack = outlineVariant
    val disabledContent = secondaryText
    val focus = primary
    val loading = primary
    val pressedStateLayer = Color(0x33006B54)
    val previewScrim = Color(0xE6071A17)
    val onPreviewScrim = AppColors.onPreviewScrim
}

object AfkColorSchemes {
    val dark = darkColorScheme(
        primary = AppColors.primary,
        onPrimary = AppColors.onPrimary,
        primaryContainer = AppColors.primaryContainer,
        onPrimaryContainer = AppColors.onPrimaryContainer,
        inversePrimary = AppColors.inversePrimary,
        secondary = AppColors.secondary,
        onSecondary = AppColors.onSecondary,
        secondaryContainer = AppColors.secondaryContainer,
        onSecondaryContainer = AppColors.onSecondaryContainer,
        tertiary = AppColors.tertiary,
        onTertiary = AppColors.onTertiary,
        tertiaryContainer = AppColors.tertiaryContainer,
        onTertiaryContainer = AppColors.onTertiaryContainer,
        background = AppColors.background,
        onBackground = AppColors.text,
        surface = AppColors.surface,
        onSurface = AppColors.text,
        surfaceVariant = AppColors.surfaceContainerHigh,
        onSurfaceVariant = AppColors.secondaryText,
        inverseSurface = AppColors.inverseSurface,
        inverseOnSurface = AppColors.inverseOnSurface,
        error = AppColors.error,
        onError = AppColors.onError,
        errorContainer = AppColors.errorContainer,
        onErrorContainer = AppColors.onErrorContainer,
        outline = AppColors.outline,
        outlineVariant = AppColors.outlineVariant,
        scrim = AppColors.scrim,
        surfaceBright = AppColors.surfaceBright,
        surfaceDim = AppColors.surfaceDim,
        surfaceContainer = AppColors.surfaceContainer,
        surfaceContainerHigh = AppColors.surfaceContainerHigh,
        surfaceContainerHighest = AppColors.surfaceContainerHighest,
        surfaceContainerLow = AppColors.surfaceContainerLow,
        surfaceContainerLowest = AppColors.surfaceContainerLowest,
        surfaceTint = AppColors.primary,
    )

    val light = lightColorScheme(
        primary = AfkLightColors.primary,
        onPrimary = AfkLightColors.onPrimary,
        primaryContainer = AfkLightColors.primaryContainer,
        onPrimaryContainer = AfkLightColors.onPrimaryContainer,
        inversePrimary = AfkLightColors.inversePrimary,
        secondary = AfkLightColors.secondary,
        onSecondary = AfkLightColors.onSecondary,
        secondaryContainer = AfkLightColors.secondaryContainer,
        onSecondaryContainer = AfkLightColors.onSecondaryContainer,
        tertiary = AfkLightColors.tertiary,
        onTertiary = AfkLightColors.onTertiary,
        tertiaryContainer = AfkLightColors.tertiaryContainer,
        onTertiaryContainer = AfkLightColors.onTertiaryContainer,
        background = AfkLightColors.background,
        onBackground = AfkLightColors.text,
        surface = AfkLightColors.surface,
        onSurface = AfkLightColors.text,
        surfaceVariant = AfkLightColors.surfaceContainerHigh,
        onSurfaceVariant = AfkLightColors.secondaryText,
        inverseSurface = AfkLightColors.inverseSurface,
        inverseOnSurface = AfkLightColors.inverseOnSurface,
        error = AfkLightColors.error,
        onError = AfkLightColors.onError,
        errorContainer = AfkLightColors.errorContainer,
        onErrorContainer = AfkLightColors.onErrorContainer,
        outline = AfkLightColors.outline,
        outlineVariant = AfkLightColors.outlineVariant,
        scrim = AfkLightColors.scrim,
        surfaceBright = AfkLightColors.surfaceBright,
        surfaceDim = AfkLightColors.surfaceDim,
        surfaceContainer = AfkLightColors.surfaceContainer,
        surfaceContainerHigh = AfkLightColors.surfaceContainerHigh,
        surfaceContainerHighest = AfkLightColors.surfaceContainerHighest,
        surfaceContainerLow = AfkLightColors.surfaceContainerLow,
        surfaceContainerLowest = AfkLightColors.surfaceContainerLowest,
        surfaceTint = AfkLightColors.primary,
    )
}

/** Accent used for text actions, selected navigation items and selected tabs. */
val ColorScheme.accentText: Color
    get() = if (background.luminance() < 0.5f) secondary else primary

val ColorScheme.accentTonalContent: Color
    get() = if (background.luminance() < 0.5f) AppColors.accentTonalContent else AfkLightColors.accentTonalContent

val ColorScheme.accentTonalFill: Color
    get() = if (background.luminance() < 0.5f) {
        AppColors.accentTonalFill
    } else {
        AfkLightColors.accentTonalFill
    }

val ColorScheme.disabledContent: Color
    get() = if (background.luminance() < 0.5f) AppColors.disabledContent else AfkLightColors.disabledContent

val ColorScheme.offTrack: Color
    get() = if (background.luminance() < 0.5f) AppColors.offTrack else AfkLightColors.offTrack

object AfkType {
    val secondary = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )

    /** Package names, display ids, sizes, dpi, log times: tabular monospace. */
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontFeatureSettings = "tnum",
        fontSize = 12.sp,
        lineHeight = 17.sp,
    )
}

private val AfkTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 57.sp,
        lineHeight = 64.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = (-0.25).sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 45.sp,
        lineHeight = 52.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.sp,
        fontFeatureSettings = "tnum",
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.15.sp,
        fontFeatureSettings = "tnum",
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.2.sp,
        fontFeatureSettings = "tnum",
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.1.sp,
        fontFeatureSettings = "tnum",
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.25.sp,
        fontFeatureSettings = "tnum",
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp,
        fontFeatureSettings = "tnum",
    ),
)

@Composable
fun AFKScreenTheme(
    appearance: AppearanceSettings,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (appearance.mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val colors = if (dark) {
        AfkColorSchemes.dark
    } else {
        AfkColorSchemes.light
    }
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(AfkRadii.small),
            small = RoundedCornerShape(AfkRadii.small),
            medium = RoundedCornerShape(AfkRadii.medium),
            large = RoundedCornerShape(AfkRadii.card),
            extraLarge = RoundedCornerShape(AfkRadii.large),
        ),
        typography = AfkTypography,
        content = content,
    )
}

fun contrastRatio(foreground: Color, background: Color): Double {
    fun luminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }
    val first = luminance(foreground)
    val second = luminance(background)
    return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
}

fun allThemeContrastPairs(): List<Triple<String, Color, Color>> = buildList {
    val schemes = listOf(
        "dark" to AfkColorSchemes.dark,
        "light" to AfkColorSchemes.light,
    )
    schemes.forEach { (name, scheme) ->
        val backgrounds = listOf(
            scheme.background,
            scheme.surface,
            scheme.surfaceDim,
            scheme.surfaceBright,
            scheme.surfaceContainerLowest,
            scheme.surfaceContainerLow,
            scheme.surfaceContainer,
            scheme.surfaceContainerHigh,
            scheme.surfaceContainerHighest,
        ).distinct()
        val foregrounds = listOf(
            "body" to scheme.onSurface,
            "secondary text" to scheme.onSurfaceVariant,
            "tertiary" to scheme.tertiary,
            "error" to scheme.error,
            "accent text" to scheme.accentText,
            "disabled text" to scheme.disabledContent,
            "focus text" to if (name == "light") AfkLightColors.focus else AppColors.focus,
            "loading text" to if (name == "light") AfkLightColors.loading else AppColors.loading,
            "success status text" to if (name == "light") AfkLightColors.success else AppColors.success,
            "warning status text" to if (name == "light") AfkLightColors.warning else AppColors.warning,
        )
        foregrounds.forEach { (label, foreground) ->
            backgrounds.forEach { background ->
                add(Triple("$name $label on ${background.value.toULong().toString(16)}", foreground, background))
            }
        }
        val tonalContent = if (name == "light") {
            AfkLightColors.accentTonalContent
        } else {
            AppColors.accentTonalContent
        }
        val tonalFill = if (name == "light") AfkLightColors.accentTonalFill else AppColors.accentTonalFill
        add(
            Triple(
                "$name accent tonal content",
                tonalContent,
                tonalFill.compositeOver(scheme.surfaceContainer),
            ),
        )
        val previewScrim = if (name == "light") AfkLightColors.previewScrim else AppColors.previewScrim
        val previewText = if (name == "light") AfkLightColors.onPreviewScrim else AppColors.onPreviewScrim
        add(Triple("$name preview badge", previewText, previewScrim.compositeOver(Color.White)))
        if (name == "light") {
            add(Triple("light success text fallback", AppColors.successOnLightSurface, scheme.surfaceContainer))
            add(Triple("light warning text fallback", AppColors.warningOnLightSurface, scheme.surfaceContainer))
        }

        listOf(
            Triple("primary", scheme.onPrimary, scheme.primary),
            Triple("secondary", scheme.onSecondary, scheme.secondary),
            Triple("tertiary", scheme.onTertiary, scheme.tertiary),
            Triple("error", scheme.onError, scheme.error),
            Triple("inverse surface", scheme.inverseOnSurface, scheme.inverseSurface),
            Triple("primary container", scheme.onPrimaryContainer, scheme.primaryContainer),
            Triple("secondary container", scheme.onSecondaryContainer, scheme.secondaryContainer),
            Triple("tertiary container", scheme.onTertiaryContainer, scheme.tertiaryContainer),
            Triple("error container", scheme.onErrorContainer, scheme.errorContainer),
        ).forEach { (label, foreground, background) ->
            add(Triple("$name on $label", foreground, background))
        }
        backgrounds.forEach { background ->
            add(Triple("$name outline", scheme.outline, background))
            add(Triple("$name outline variant", scheme.outlineVariant, background))
        }
        add(
            Triple(
                "$name preview badge",
                if (name == "light") AfkLightColors.onPreviewScrim else AppColors.onPreviewScrim,
                (if (name == "light") AfkLightColors.previewScrim else AppColors.previewScrim)
                    .compositeOver(Color.White),
            ),
        )
    }
}

fun allThemeControlContrastPairs(): List<Triple<String, Color, Color>> = buildList {
    val schemes = listOf(
        "dark" to AfkColorSchemes.dark,
        "light" to AfkColorSchemes.light,
    )
    schemes.forEach { (name, scheme) ->
        val backgrounds = listOf(
            scheme.background,
            scheme.surface,
            scheme.surfaceContainer,
            scheme.surfaceContainerHigh,
            scheme.surfaceContainerHighest,
        ).distinct()
        val accentText = if (name == "light") AfkLightColors.accentText else AppColors.accentText
        val success = if (name == "light") AfkLightColors.success else AppColors.success
        val warning = if (name == "light") AfkLightColors.warning else AppColors.warning
        listOf(
            "accent indicator" to accentText,
            "success status indicator" to success,
            "warning status indicator" to warning,
            "error status indicator" to scheme.error,
            "focus indicator" to if (name == "light") AfkLightColors.focus else AppColors.focus,
            "loading indicator" to if (name == "light") AfkLightColors.loading else AppColors.loading,
            "unchecked switch track" to if (name == "light") AfkLightColors.offTrack else AppColors.offTrack,
        ).forEach { (label, foreground) ->
            backgrounds.forEach { background ->
                add(Triple("$name $label on ${background.value.toULong().toString(16)}", foreground, background))
            }
        }
        add(Triple("$name disabled control", scheme.disabledContent, scheme.surfaceContainerHigh))
        if (name == "light") {
            add(Triple("light success text fallback", AppColors.successOnLightSurface, scheme.surfaceContainer))
            add(Triple("light warning text fallback", AppColors.warningOnLightSurface, scheme.surfaceContainer))
        }
    }
}
