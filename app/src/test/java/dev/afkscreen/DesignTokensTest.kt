package dev.afkscreen

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Locks the numeric design tokens so the visual system cannot drift silently.
 * Values mirror afk-screen-redesign-mockup.png (1 px = 1 dp).
 */
class DesignTokensTest {
    @Test
    fun radiiUseTheFourTierScale() {
        assertEquals(6f, AfkRadii.segmentedInner.value, 0f)
        assertEquals(12f, AfkRadii.small.value, 0f)
        assertEquals(16f, AfkRadii.medium.value, 0f)
        assertEquals(20f, AfkRadii.card.value, 0f)
        assertEquals(24f, AfkRadii.large.value, 0f)
        assertEquals(3f, AfkRadii.logLevelTick.value, 0f)
    }

    @Test
    fun segmentedRowsUseTwoDpGap() {
        assertEquals(2f, AfkSpacing.segmentGap.value, 0f)
        assertEquals(12f, AfkSpacing.cardInner.value, 0f)
        assertEquals(14f, AfkSpacing.rowHorizontal.value, 0f)
        assertEquals(10f, AfkSpacing.rowVertical.value, 0f)
    }

    @Test
    fun hairlineAlphasMatchTheMockup() {
        assertEquals(0.08f, AfkBorders.hairlineAlpha, 0f)
        assertEquals(0.07f, AfkBorders.innerDividerAlpha, 0f)
        assertEquals(0.06f, AfkBorders.logDividerAlpha, 0f)
        assertEquals(0.10f, AfkBorders.previewAlpha, 0f)
        assertEquals(0.10f, AfkBorders.floatingPillAlpha, 0f)
    }

    @Test
    fun darkPaletteMatchesTheMockup() {
        assertEquals(Color(0xFF0B0C0E), AppColors.background)
        assertEquals(Color(0xFF14171A), AppColors.surfaceContainer)
        assertEquals(Color(0xFF232830), AppColors.surfaceContainerHigh)
        assertEquals(Color(0xFF3570D8), AppColors.primary)
        assertEquals(Color(0xFF7DA7F0), AppColors.accent)
        assertEquals(Color(0xFF7DA7F0), AppColors.accentText)
        assertEquals(Color(0xFF9DBDF5), AppColors.accentTonalContent)
        assertEquals(0.22f, AppColors.accentTonalFill.alpha, 0.002f)
        assertEquals(Color(0xFF9DBDF5), AppColors.accentTonal)
        assertEquals(Color(0xFF4CC38A), AppColors.success)
        assertEquals(Color(0xFFE2A93B), AppColors.warning)
        assertEquals(Color(0xFFF2766F), AppColors.error)
        assertEquals(Color(0xFF2F343B), AppColors.levelTick)
    }

    @Test
    fun accentTextFollowsTheTheme() {
        assertEquals(AfkColorSchemes.dark.secondary, AfkColorSchemes.dark.accentText)
        assertEquals(AfkColorSchemes.light.primary, AfkColorSchemes.light.accentText)
    }

    @Test
    fun sizesMatchTheMockup() {
        assertEquals(92f, AfkSizes.previewThumbWidth.value, 0f)
        assertEquals(168f, AfkSizes.previewThumbMaxHeight.value, 0f)
        assertEquals(52f, AfkSizes.fabHeight.value, 0f)
        assertEquals(56f, AfkSizes.listRowMinHeight.value, 0f)
        assertEquals(36f, AfkSizes.sessionAppIcon.value, 0f)
        assertEquals(7f, AfkSizes.headerStatusDot.value, 0f)
    }
}
