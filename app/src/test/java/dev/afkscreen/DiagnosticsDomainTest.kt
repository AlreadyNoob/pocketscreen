package dev.afkscreen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsDomainTest {
    @Test
    fun categoriesAreSeparateAndAfkSessionRequiresAnApp() {
        assertTrue(DiagnosticCategory.AFK_SESSION.requiresApp)
        assertTrue(DiagnosticCategory.SAVER.requiresApp)
        assertTrue(DiagnosticCategory.DEVICE_INFO.requiresApp.not())
    }

    @Test
    fun reportFormattingKeepsCheckStatusAndCategoryVisible() {
        val report = DiagnosticReport(
            category = DiagnosticCategory.AFK_SESSION,
            timestampMillis = 1_700_000_000_000,
            appPackage = "com.example.game",
            checks = listOf(
                DiagnosticCheck("Display alive", DiagnosticStatus.PASS, "display 12"),
                DiagnosticCheck("Screen-Off gesture", DiagnosticStatus.MANUAL, "Try it in the viewer."),
            ),
        )

        val output = DiagnosticReportFormatter.format(report)

        assertTrue(output.contains("Category: AFK app session"))
        assertTrue(output.contains("Selected app: com.example.game"))
        assertTrue(output.contains("[PASS] Display alive: display 12"))
        assertTrue(output.contains("[MANUAL] Screen-Off gesture: Try it in the viewer."))
    }

    @Test
    fun reportFileNamesAreCategorySpecific() {
        assertEquals(
            "afk_session_1700000000000.txt",
            DiagnosticReportFormatter.fileName(DiagnosticCategory.AFK_SESSION, 1_700_000_000_000),
        )
    }
}
