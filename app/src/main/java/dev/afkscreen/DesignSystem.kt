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
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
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
    val x1 = 4.dp
    val x2 = 8.dp
    val x3 = 12.dp
    val x4 = 16.dp
    val x6 = 24.dp
    val screenHorizontal = x4
    val sectionHorizontal = x4
    val cardInner = 12.dp
    val listGap = x3
    val segmentGap = 2.dp
    val rowHorizontal = 14.dp
    val rowVertical = 10.dp
    val logRowVertical = 9.dp
    val cardPadding = 14.dp
    val tabGap = 22.dp
    val bottomListClearance = 88.dp
}

object AfkRadii {
    /** Inner corners of segmented rows and small badges. */
    val segmentedInner = 6.dp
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
    val loadingLineHeight = 12.dp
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
    val fabHeight = 52.dp
    val buttonVisualHeight = 44.dp
    val headerStatusDot = 7.dp
    val searchFieldHeight = 44.dp
    val latestPillHeight = 36.dp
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
    const val hairlineAlpha = 0.08f
    const val innerDividerAlpha = 0.07f
    const val logDividerAlpha = 0.06f
    const val previewAlpha = 0.10f
    const val floatingPillAlpha = 0.10f
    val hairlineWidth = 1.dp
}

object AfkElevation {
    val flat = 0.dp
}

data class AppearanceSettings(
    val mode: AppThemeMode = AppThemeMode.DARK,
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
    val windowBackground = when {
        dark && appearance.pureBlack -> android.graphics.Color.BLACK
        appearance.dynamicColor && android.os.Build.VERSION.SDK_INT >= 31 -> {
            val colors = if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
            colors.background.toArgb()
        }
        dark -> AppColors.background.toArgb()
        else -> AfkColorSchemes.light.background.toArgb()
    }
    window.setBackgroundDrawable(ColorDrawable(windowBackground))
}

object AppColors {
    val background = Color(0xFF0B0C0E)
    val surface = Color(0xFF14171A)
    val surfaceContainerLow = Color(0xFF111417)
    val surfaceContainer = Color(0xFF14171A)
    val surfaceContainerHigh = Color(0xFF232830)
    val surfaceContainerHighest = Color(0xFF2A2F36)
    val primary = Color(0xFF3570D8)
    val onPrimary = Color.White
    val primaryContainer = Color(0xFF1B2A43)
    val onPrimaryContainer = Color(0xFF9DBDF5)
    val accent = Color(0xFF7DA7F0)
    val accentText = Color(0xFF7DA7F0)
    val accentTonalContent = Color(0xFF9DBDF5)
    val accentTonalFill = primary.copy(alpha = 0.22f)
    val secondaryContainer = Color(0xFF1D2B43)
    val onSecondaryContainer = Color(0xFF9DBDF5)
    val text = Color(0xFFE8EAED)
    val secondaryText = Color(0xFF9AA0A8)
    val icon = Color(0xFFC3C8CF)
    val outline = Color(0xFF9AA0A8)
    val outlineVariant = Color(0xFF737C86)
    val success = Color(0xFF4CC38A)
    val successLight = Color(0xFF276B43)
    val warning = Color(0xFFE2A93B)
    val warningLight = Color(0xFF805400)
    val error = Color(0xFFF2766F)
    val errorContainer = Color(0xFF3B2425)
    val neutral = Color(0xFF9AA0A8)
    val levelTick = Color(0xFF2F343B)
    val offTrack = Color(0xFF2A2F36)
    val accentTonal = Color(0xFF9DBDF5)
    val stateLayer = Color(0x333570D8)
}

object AfkLightColors {
    val accentText = Color(0xFF315FA9)
    val accentTonalContent = Color(0xFF254E91)
    val accentTonalFill = Color(0x38315FA9)
    val success = Color(0xFF276B43)
    val warning = Color(0xFF805400)
    val error = Color(0xFFB3261E)
}

object AfkColorSchemes {
    val dark = darkColorScheme(
        primary = AppColors.primary,
        onPrimary = AppColors.onPrimary,
        primaryContainer = AppColors.primaryContainer,
        onPrimaryContainer = AppColors.onPrimaryContainer,
        inversePrimary = Color(0xFF315FA9),
        secondary = AppColors.accent,
        onSecondary = AppColors.background,
        secondaryContainer = AppColors.secondaryContainer,
        onSecondaryContainer = AppColors.onSecondaryContainer,
        tertiary = AppColors.secondaryText,
        onTertiary = AppColors.background,
        tertiaryContainer = Color(0xFF232830),
        onTertiaryContainer = AppColors.text,
        background = AppColors.background,
        onBackground = AppColors.text,
        surface = AppColors.surface,
        onSurface = AppColors.text,
        surfaceVariant = AppColors.surfaceContainerHigh,
        onSurfaceVariant = AppColors.secondaryText,
        inverseSurface = Color(0xFFE8EAED),
        inverseOnSurface = Color(0xFF25282B),
        error = AppColors.error,
        onError = Color(0xFF3B1010),
        errorContainer = AppColors.errorContainer,
        onErrorContainer = Color(0xFFFFDAD6),
        outline = AppColors.outline,
        outlineVariant = AppColors.outlineVariant,
        scrim = Color.Black,
        surfaceBright = Color(0xFF2A2F36),
        surfaceDim = AppColors.background,
        surfaceContainer = AppColors.surfaceContainer,
        surfaceContainerHigh = AppColors.surfaceContainerHigh,
        surfaceContainerHighest = AppColors.surfaceContainerHighest,
        surfaceContainerLow = AppColors.surfaceContainerLow,
        surfaceContainerLowest = Color(0xFF08090B),
        surfaceTint = AppColors.primary,
    )

    val pureBlack = dark.copy(
        background = Color.Black,
        surface = Color(0xFF0A0B0D),
        surfaceDim = Color.Black,
        surfaceBright = Color(0xFF2A2F36),
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = Color(0xFF090A0C),
        surfaceContainer = Color(0xFF111417),
        surfaceContainerHigh = Color(0xFF1D2126),
        surfaceContainerHighest = Color(0xFF272C33),
        surfaceVariant = Color(0xFF1D2126),
    )

    val light = lightColorScheme(
        primary = Color(0xFF315FA9),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE6F6),
        onPrimaryContainer = Color(0xFF172D4B),
        inversePrimary = Color(0xFFB7CEFA),
        secondary = Color(0xFF466084),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFDDE7F4),
        onSecondaryContainer = Color(0xFF1B2C43),
        tertiary = Color(0xFF4D627E),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFE1E8F0),
        onTertiaryContainer = Color(0xFF24364C),
        background = Color(0xFFF4F2EE),
        onBackground = Color(0xFF25282B),
        surface = Color(0xFFFBFAF7),
        onSurface = Color(0xFF25282B),
        surfaceVariant = Color(0xFFE9E6E0),
        onSurfaceVariant = Color(0xFF51565D),
        inverseSurface = Color(0xFF303741),
        inverseOnSurface = Color(0xFFF2F4F6),
        error = Color(0xFFB3261E),
        onError = Color.White,
        errorContainer = Color(0xFFF7E2DF),
        onErrorContainer = Color(0xFF4A1A16),
        outline = Color(0xFF62666B),
        outlineVariant = Color(0xFF777C82),
        scrim = Color.Black,
        surfaceBright = Color(0xFFFBFAF7),
        surfaceDim = Color(0xFFE0DDD7),
        surfaceContainer = Color(0xFFF0EEE9),
        surfaceContainerHigh = Color(0xFFEAE7E1),
        surfaceContainerHighest = Color(0xFFE3E0DA),
        surfaceContainerLow = Color(0xFFF6F4EF),
        surfaceContainerLowest = Color(0xFFFFFEFB),
        surfaceTint = Color(0xFF315FA9),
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
    val context = LocalContext.current
    val dark = when (appearance.mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> systemDark
    }
    val baseColors = if (appearance.dynamicColor && android.os.Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) {
        AfkColorSchemes.dark
    } else {
        AfkColorSchemes.light
    }
    val colors = if (dark && appearance.pureBlack) {
        baseColors.copy(
            background = Color.Black,
            surface = Color(0xFF0A0A0A),
            surfaceDim = Color.Black,
            surfaceBright = AfkColorSchemes.pureBlack.surfaceBright,
            surfaceContainerLowest = AfkColorSchemes.pureBlack.surfaceContainerLowest,
            surfaceContainerLow = AfkColorSchemes.pureBlack.surfaceContainerLow,
            surfaceContainer = AfkColorSchemes.pureBlack.surfaceContainer,
            surfaceContainerHigh = AfkColorSchemes.pureBlack.surfaceContainerHigh,
            surfaceContainerHighest = AfkColorSchemes.pureBlack.surfaceContainerHighest,
            surfaceVariant = AfkColorSchemes.pureBlack.surfaceVariant,
        )
    } else {
        baseColors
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
        "pure black" to AfkColorSchemes.pureBlack,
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
            "success status" to if (name == "light") AfkLightColors.success else AppColors.success,
            "warning status" to if (name == "light") AfkLightColors.warning else AppColors.warning,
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
    }
}

fun allThemeControlContrastPairs(): List<Triple<String, Color, Color>> = buildList {
    val schemes = listOf(
        "dark" to AfkColorSchemes.dark,
        "pure black" to AfkColorSchemes.pureBlack,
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
        ).forEach { (label, foreground) ->
            backgrounds.forEach { background ->
                add(Triple("$name $label on ${background.value.toULong().toString(16)}", foreground, background))
            }
        }
    }
}
