package dev.afkscreen

enum class AfkAlertType {
    APP_CRASHED,
    RESTART_GAVE_UP,
    DISPLAY_LOST,
    FROZEN_SCREEN,
    GUARD_ACTION,
}

data class AfkAlertEvent(
    val type: AfkAlertType,
    val displayId: Int = -1,
    val packageName: String? = null,
    val title: String,
    val message: String,
)

class GameAfkAlertRateLimiter(
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val lastSentAtMs = mutableMapOf<String, Long>()

    @Synchronized
    fun shouldEmit(event: AfkAlertEvent, rateLimitMs: Long = 60_000L): Boolean {
        val key = keyFor(event)
        val now = nowMs()
        val lastSentAt = lastSentAtMs[key]
        if (lastSentAt != null && now - lastSentAt < rateLimitMs) {
            return false
        }
        lastSentAtMs[key] = now
        return true
    }

    fun keyFor(event: AfkAlertEvent): String =
        "${event.type.name}:${event.displayId}:${event.packageName ?: "all"}"
}
