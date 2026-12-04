package dev.afkscreen

import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorContrastTest {
    @Test
    fun allSemanticTextPairsMeetAccessibleContrast() {
        val failures = allThemeContrastPairs()
            .filterNot {
                it.first.contains("outline", ignoreCase = true) ||
                    it.first.contains("border", ignoreCase = true)
            }
            .mapNotNull { (name, foreground, background) ->
                val ratio = contrastRatio(foreground, background)
                if (ratio < 4.5) "$name: ${"%.2f".format(ratio)}:1" else null
            }

        assertTrue("Text contrast below 4.5:1:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun interactiveOutlinePairsMeetThreeToOneContrast() {
        val failures = allThemeContrastPairs()
            .filter { it.first.contains("outline", ignoreCase = true) }
            .mapNotNull { (name, foreground, background) ->
                val ratio = contrastRatio(foreground, background)
                if (ratio < 3.0) "$name: ${"%.2f".format(ratio)}:1" else null
            }

        assertTrue("Control contrast below 3:1:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun statusIndicatorsMeetThreeToOneContrast() {
        val failures = allThemeControlContrastPairs()
            .mapNotNull { (name, foreground, background) ->
                val ratio = contrastRatio(foreground, background)
                if (ratio < 3.0) "$name: ${"%.2f".format(ratio)}:1" else null
            }

        assertTrue("Status/control contrast below 3:1:\n${failures.joinToString("\n")}", failures.isEmpty())
    }

    @Test
    fun selectedAndPressedStateLayersStayVisible() {
        val failures = listOf(
            Triple("dark selected label", AppColors.accentText, AppColors.surfaceContainerHigh),
            Triple(
                "dark pressed label",
                AppColors.text,
                AppColors.pressedStateLayer.compositeOver(AppColors.surfaceContainer),
            ),
            Triple("light selected label", AfkLightColors.accentText, AfkLightColors.surfaceContainerHigh),
            Triple(
                "light pressed label",
                AfkLightColors.text,
                AfkLightColors.pressedStateLayer.compositeOver(AfkLightColors.surfaceContainer),
            ),
        ).mapNotNull { (name, foreground, background) ->
            val ratio = contrastRatio(foreground, background)
            if (ratio < 4.5) "$name: ${"%.2f".format(ratio)}:1" else null
        }

        assertTrue("Interactive text contrast below 4.5:1:\n${failures.joinToString("\n")}", failures.isEmpty())
    }
}
