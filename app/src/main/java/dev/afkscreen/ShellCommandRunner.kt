package dev.afkscreen

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal class ShellCommandRunner(
    private val outputLimitBytes: Int = DEFAULT_OUTPUT_LIMIT_BYTES,
) {
    init {
        require(outputLimitBytes > 0)
    }

    fun run(
        command: List<String>,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        acceptedExitCodes: Set<Int> = setOf(0),
    ): String {
        require(command.isNotEmpty() && command.none(String::isBlank)) { "Command must not be empty." }
        require(timeoutMs > 0) { "Timeout must be positive." }
        require(acceptedExitCodes.isNotEmpty()) { "At least one exit code must be accepted." }

        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = LimitedOutputStream(outputLimitBytes)
        val outputThread = Thread({
            process.inputStream.use { it.copyTo(output) }
        }, "AFKScreen-shell-output").apply {
            isDaemon = true
            start()
        }

        if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
            outputThread.join(1_000)
            throw TimeoutException(
                "Command timed out after ${timeoutMs}ms: ${output.text()}",
            )
        }
        outputThread.join(1_000)
        val result = output.text()
        val exitCode = process.exitValue()
        check(exitCode in acceptedExitCodes) {
            "Command failed with exit code $exitCode: $result"
        }
        return result
    }

    private class LimitedOutputStream(private val limit: Int) : OutputStream() {
        private val buffer = ByteArrayOutputStream(limit)
        private var truncated = false

        @Synchronized
        override fun write(value: Int) {
            if (buffer.size() < limit) {
                buffer.write(value)
            } else {
                truncated = true
            }
        }

        @Synchronized
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            val remaining = limit - buffer.size()
            if (remaining > 0) buffer.write(bytes, offset, minOf(length, remaining))
            if (length > remaining) truncated = true
        }

        @Synchronized
        fun text(): String {
            val suffix = if (truncated) "\n[output truncated]" else ""
            return buffer.toString(Charsets.UTF_8.name()).trim() + suffix
        }
    }

    private companion object {
        const val DEFAULT_TIMEOUT_MS = 30_000L
        const val DEFAULT_OUTPUT_LIMIT_BYTES = 256 * 1024
    }
}
