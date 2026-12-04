package dev.afkscreen

import java.util.concurrent.TimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShellCommandRunnerTest {
    @Test
    fun returnsOutputForSuccessfulCommand() {
        assertEquals("done", ShellCommandRunner().run(listOf("sh", "-c", "printf done")))
    }

    @Test
    fun reportsNonzeroExitInsteadOfReturningSuccessShapedOutput() {
        try {
            ShellCommandRunner().run(listOf("sh", "-c", "printf failed; exit 7"))
            fail("Expected a nonzero command exit to fail.")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("exit code 7"))
            assertTrue(error.message.orEmpty().contains("failed"))
        }
    }

    @Test
    fun permitsExpectedNonzeroExitCodes() {
        assertEquals(
            "",
            ShellCommandRunner().run(
                listOf("sh", "-c", "exit 1"),
                acceptedExitCodes = setOf(0, 1),
            ),
        )
    }

    @Test
    fun killsCommandsThatExceedTheirTimeout() {
        try {
            ShellCommandRunner().run(listOf("sleep", "5"), timeoutMs = 100)
            fail("Expected the command to time out.")
        } catch (error: TimeoutException) {
            assertTrue(error.message.orEmpty().contains("timed out"))
        }
    }

    @Test
    fun limitsCapturedOutputWithoutStoppingTheDrain() {
        val output = ShellCommandRunner(outputLimitBytes = 8)
            .run(listOf("sh", "-c", "printf 123456789012345"))
        assertTrue(output.startsWith("12345678"))
        assertTrue(output.endsWith("[output truncated]"))
    }
}
