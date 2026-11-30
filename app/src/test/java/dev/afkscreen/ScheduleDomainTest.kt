package dev.afkscreen

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class ScheduleDomainTest {
    @Test
    fun nextTriggerUsesAllowedWeekdaysAndFindsTheNextOccurrence() {
        val zone = ZoneId.of("UTC")
        val from = ZonedDateTime.parse("2026-11-03T22:00:00Z")
        val next = ScheduleDomain(zone).nextTrigger(
            GameSchedule(startTime = "21:00", daysOfWeek = setOf(3)),
            from,
        )

        assertNotNull(next)
        assertEquals(
            ZonedDateTime.parse("2026-11-04T21:00:00Z").toInstant(),
            next?.toInstant(),
        )
    }

    @Test
    fun daylightSavingGapIsResolvedByTheZoneRules() {
        val zone = ZoneId.of("America/New_York")
        val from = ZonedDateTime.parse("2026-03-07T12:00:00-05:00[America/New_York]")
        val next = ScheduleDomain(zone).nextTrigger(
            GameSchedule(stopTime = "02:30"),
            from,
        )

        assertNotNull(next)
        assertEquals(ZonedDateTime.parse("2026-03-08T03:30:00-04:00[America/New_York]"), next)
    }

    @Test
    fun daylightSavingOverlapUsesTheZoneDefaultOffsetAndReturnsTheAction() {
        val zone = ZoneId.of("America/New_York")
        val from = ZonedDateTime.parse("2026-11-01T00:30:00-04:00[America/New_York]")
        val next = ScheduleDomain(zone).nextTriggerEvent(
            GameSchedule(startTime = "01:30"),
            from,
        )

        assertNotNull(next)
        assertEquals(ScheduleAction.START, next?.action)
        assertEquals(
            ZonedDateTime.parse("2026-11-01T01:30:00-04:00[America/New_York]").toInstant().toEpochMilli(),
            next?.instantMs,
        )
    }

    @Test
    fun scheduledStartIsChosenBeforeLaterWeeklyEvents() {
        val zone = ZoneId.of("UTC")
        val from = ZonedDateTime.parse("2026-11-04T05:00:00Z")
        val next = ScheduleDomain(zone).nextTriggerEvent(
            GameSchedule(
                startTime = "06:00",
                stopTime = "07:00",
                daysOfWeek = setOf(3),
            ),
            from,
        )

        assertNotNull(next)
        assertEquals(ScheduleAction.START, next?.action)
        assertEquals(ZonedDateTime.parse("2026-11-04T06:00:00Z").toInstant().toEpochMilli(), next?.instantMs)
    }
}
