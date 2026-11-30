package dev.afkscreen

import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ScheduleAction {
    START,
    STOP,
    DAILY_RESTART,
    MAINTENANCE_START,
    MAINTENANCE_END,
    AUTO_STOP,
}

data class ScheduledTrigger(
    val instantMs: Long,
    val reason: String,
    val action: ScheduleAction = ScheduleAction.STOP,
)

class ScheduleDomain(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val clock: Clock = Clock.system(zoneId),
) {
    fun nextTrigger(schedule: GameSchedule, from: ZonedDateTime = ZonedDateTime.now(clock)): ZonedDateTime? =
        nextTriggerEvent(schedule, from)?.let { ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(it.instantMs), zoneId) }

    fun nextTriggerEvent(schedule: GameSchedule, from: ZonedDateTime = ZonedDateTime.now(clock)): ScheduledTrigger? {
        val now = from.withZoneSameInstant(zoneId)
        val candidates = buildList {
            addDailyCandidate(schedule.startTime, schedule, now, ScheduleAction.START)
            addDailyCandidate(schedule.stopTime, schedule, now, ScheduleAction.STOP)
            addDailyCandidate(schedule.dailyRestartTime, schedule, now, ScheduleAction.DAILY_RESTART)
            addDailyCandidate(schedule.maintenanceStartTime, schedule, now, ScheduleAction.MAINTENANCE_START)
            addDailyCandidate(schedule.maintenanceEndTime, schedule, now, ScheduleAction.MAINTENANCE_END)
            if (schedule.autoStopAfterHours > 0) {
                val autoStop = now.plusHours(schedule.autoStopAfterHours.toLong())
                add(ScheduledTrigger(autoStop.toInstant().toEpochMilli(), "auto-stop", ScheduleAction.AUTO_STOP))
            }
        }
        return candidates.minByOrNull { it.instantMs }
    }

    fun timeUntilNextTriggered(schedule: GameSchedule, from: ZonedDateTime = ZonedDateTime.now(clock)): Long {
        val next = nextTriggerEvent(schedule, from) ?: return Long.MAX_VALUE
        return maxOf(0L, next.instantMs - from.toInstant().toEpochMilli())
    }

    private fun MutableList<ScheduledTrigger>.addDailyCandidate(
        value: String?,
        schedule: GameSchedule,
        from: ZonedDateTime,
        action: ScheduleAction,
    ) {
        if (value.isNullOrBlank()) return
        val time = runCatching { LocalTime.parse(value) }.getOrNull() ?: return
        for (dayOffset in 0..7) {
            val date = from.toLocalDate().plusDays(dayOffset.toLong())
            if (schedule.daysOfWeek.isNotEmpty() && date.dayOfWeek.value !in schedule.daysOfWeek) {
                continue
            }
            val candidate = date.atTime(time).atZone(zoneId)
            if (candidate.isAfter(from)) {
                add(
                    ScheduledTrigger(
                        candidate.toInstant().toEpochMilli(),
                        action.name.lowercase().replace('_', '-'),
                        action,
                    ),
                )
                return
            }
        }
    }

    fun nextDayOfWeekTrigger(dayOfWeek: Int, time: LocalTime, from: ZonedDateTime): ZonedDateTime? {
        if (dayOfWeek !in 1..7) return null
        val start = from.withZoneSameInstant(zoneId)
        for (dayOffset in 0..7) {
            val date = start.toLocalDate().plusDays(dayOffset.toLong())
            if (date.dayOfWeek == DayOfWeek.of(dayOfWeek)) {
                val candidate = date.atTime(time).atZone(zoneId)
                if (candidate.isAfter(start)) return candidate
            }
        }
        return null
    }
}
