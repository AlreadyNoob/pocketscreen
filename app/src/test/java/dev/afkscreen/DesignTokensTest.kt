package dev.afkscreen

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/** Locks the numeric tokens so spacing and component geometry stay consistent. */
class DesignTokensTest {
    @Test
    fun radiiUseTheSharedScale() {
        assertEquals(8f, AfkRadii.segmentedInner.value, 0f)
        assertEquals(12f, AfkRadii.small.value, 0f)
        assertEquals(16f, AfkRadii.medium.value, 0f)
        assertEquals(20f, AfkRadii.card.value, 0f)
        assertEquals(24f, AfkRadii.large.value, 0f)
        assertEquals(3f, AfkRadii.logLevelTick.value, 0f)
    }

    @Test
    fun spacingUsesAnEightDpGrid() {
        val spacing = listOf(
            AfkSpacing.x1,
            AfkSpacing.x2,
            AfkSpacing.x3,
            AfkSpacing.x4,
            AfkSpacing.x6,
            AfkSpacing.cardInner,
            AfkSpacing.segmentGap,
            AfkSpacing.rowHorizontal,
            AfkSpacing.rowVertical,
            AfkSpacing.logRowVertical,
            AfkSpacing.cardPadding,
            AfkSpacing.tabGap,
            AfkSpacing.bottomListClearance,
        )
        spacing.forEach { assertEquals(0f, it.value % 8f, 0f) }
        assertEquals(8f, AfkSpacing.segmentGap.value, 0f)
        assertEquals(16f, AfkSpacing.cardInner.value, 0f)
        assertEquals(16f, AfkSpacing.rowHorizontal.value, 0f)
        assertEquals(8f, AfkSpacing.rowVertical.value, 0f)
    }

    @Test
    fun interactiveBordersUseAOneDpHairline() {
        assertEquals(1f, AfkBorders.hairlineWidth.value, 0f)
    }

    @Test
    fun darkEvergreenPaletteUsesSemanticAccents() {
        assertEquals(Color(0xFF071A17), AppColors.background)
        assertEquals(Color(0xFF102A25), AppColors.surfaceContainer)
        assertEquals(Color(0xFF193A33), AppColors.surfaceContainerHigh)
        assertEquals(Color(0xFF72E0BE), AppColors.primary)
        assertEquals(Color(0xFFF0F7F4), AppColors.text)
        assertEquals(Color(0xFFB8CCC4), AppColors.secondaryText)
        assertEquals(Color(0xFF72D9A0), AppColors.success)
        assertEquals(Color(0xFFFFD084), AppColors.warning)
        assertEquals(Color(0xFFFF8F85), AppColors.error)
        assertEquals(AppColors.outlineVariant, AppColors.offTrack)
    }

    @Test
    fun lightEvergreenPaletteUsesSemanticAccents() {
        assertEquals(Color(0xFFF3F8F5), AfkLightColors.background)
        assertEquals(Color(0xFF006B54), AfkLightColors.primary)
        assertEquals(Color(0xFF142720), AfkLightColors.text)
        assertEquals(Color(0xFF465C52), AfkLightColors.secondaryText)
        assertEquals(Color(0xFF176A43), AfkLightColors.success)
        assertEquals(Color(0xFF875000), AfkLightColors.warning)
        assertEquals(Color(0xFFB3261E), AfkLightColors.error)
        assertEquals(AfkLightColors.outlineVariant, AfkLightColors.offTrack)
    }

    @Test
    fun accentTextFollowsTheTheme() {
        assertEquals(AfkColorSchemes.dark.secondary, AfkColorSchemes.dark.accentText)
        assertEquals(AfkColorSchemes.light.primary, AfkColorSchemes.light.accentText)
    }

    @Test
    fun sharedTouchTargetsMeetMinimumSize() {
        assertEquals(92f, AfkSizes.previewThumbWidth.value, 0f)
        assertEquals(168f, AfkSizes.previewThumbMaxHeight.value, 0f)
        assertEquals(56f, AfkSizes.fabHeight.value, 0f)
        assertEquals(56f, AfkSizes.listRowMinHeight.value, 0f)
        assertEquals(36f, AfkSizes.sessionAppIcon.value, 0f)
        assertEquals(8f, AfkSizes.headerStatusDot.value, 0f)
    }
}
