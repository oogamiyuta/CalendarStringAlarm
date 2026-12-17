package jp.hibidougu.calendaralarm.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class TimeMode { OFFSET, FIXED_TIME }

/** Pure rule model (no Android dependencies) so it is unit-testable. */
data class AlarmRule(
    val id: Long = 0,
    val name: String = "",
    val keyword: String = "",
    val useRegex: Boolean = false,
    val matchTitle: Boolean = true,
    val matchDescription: Boolean = false,
    val matchLocation: Boolean = false,
    val timeMode: TimeMode = TimeMode.OFFSET,
    /** Minutes relative to event start. Negative = before, positive = after. */
    val offsetMinutes: Int = -30,
    /** FIXED_TIME: 0 = same day as event, -1 = day before. */
    val fixedDayOffset: Int = 0,
    val fixedHour: Int = 7,
    val fixedMinute: Int = 0,
    /** Bit mask Mon=1, Tue=2, ... Sun=64. 0 = every day. Matched against event start weekday. */
    val weekdayMask: Int = 0,
    /** Optional filter: only events whose start local time is in [fromHour, toHour). */
    val eventTimeFilterEnabled: Boolean = false,
    val eventStartFromHour: Int = 0,
    val eventStartToHour: Int = 24,
    val soundUri: String = "",
    val vibrate: Boolean = true,
    val snoozeMinutes: Int = 5,
    val snoozeMax: Int = 3,
    val enabled: Boolean = true
)

data class CalendarEventItem(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val description: String,
    val location: String,
    val beginMillis: Long,
    val endMillis: Long,
    val allDay: Boolean = false
)

data class ScheduledAlarm(
    val ruleId: Long,
    val ruleName: String,
    val eventId: Long,
    val eventTitle: String,
    val eventBeginMillis: Long,
    val fireAtMillis: Long,
    val soundUri: String,
    val vibrate: Boolean,
    val snoozeMinutes: Int,
    val snoozeMax: Int
) {
    /** Stable request code for PendingIntent identity. */
    val requestCode: Int get() = (ruleId * 1_000_003L + eventId * 31L + eventBeginMillis / 60_000L).toInt()
}

object RuleMatcher {
    fun isValidRegex(pattern: String): Boolean =
        runCatching { Regex(pattern) }.isSuccess

    fun matches(rule: AlarmRule, event: CalendarEventItem): Boolean {
        if (!rule.enabled || rule.keyword.isBlank()) return false
        val fields = buildList {
            if (rule.matchTitle) add(event.title)
            if (rule.matchDescription) add(event.description)
            if (rule.matchLocation) add(event.location)
        }
        if (fields.isEmpty()) return false
        return if (rule.useRegex) {
            val regex = runCatching { Regex(rule.keyword) }.getOrNull() ?: return false
            fields.any { regex.containsMatchIn(it) }
        } else {
            fields.any { it.contains(rule.keyword, ignoreCase = true) }
        }
    }
}

object AlarmCalculator {

    fun weekdayBit(day: DayOfWeek): Int = 1 shl (day.value - 1) // Mon=1 .. Sun=64

    fun weekdayAllowed(rule: AlarmRule, eventBegin: ZonedDateTime): Boolean =
        rule.weekdayMask == 0 || (rule.weekdayMask and weekdayBit(eventBegin.dayOfWeek)) != 0

    fun eventTimeAllowed(rule: AlarmRule, eventBegin: ZonedDateTime): Boolean {
        if (!rule.eventTimeFilterEnabled) return true
        val hour = eventBegin.hour
        val from = rule.eventStartFromHour.coerceIn(0, 23)
        val to = rule.eventStartToHour.coerceIn(1, 24)
        return if (from <= to) hour in from until to else hour >= from || hour < to
    }

    /** Fire time for one event, or null if filters reject it. */
    fun fireTime(rule: AlarmRule, event: CalendarEventItem, zone: ZoneId): ZonedDateTime? {
        val begin = Instant.ofEpochMilli(event.beginMillis).atZone(zone)
        if (!weekdayAllowed(rule, begin)) return null
        if (!eventTimeAllowed(rule, begin)) return null
        return when (rule.timeMode) {
            TimeMode.OFFSET -> begin.plusMinutes(rule.offsetMinutes.toLong())
            TimeMode.FIXED_TIME -> {
                val date: LocalDate = begin.toLocalDate().plusDays(rule.fixedDayOffset.toLong())
                val time = LocalTime.of(
                    rule.fixedHour.coerceIn(0, 23),
                    rule.fixedMinute.coerceIn(0, 59)
                )
                ZonedDateTime.of(date, time, zone)
            }
        }
    }

    /**
     * All future alarms for the given rules/events, sorted by fire time.
     * Past fire times are dropped. Duplicate (rule,event,begin) pairs collapse.
     */
    fun computeAlarms(
        rules: List<AlarmRule>,
        events: List<CalendarEventItem>,
        nowMillis: Long,
        zone: ZoneId
    ): List<ScheduledAlarm> {
        val result = mutableListOf<ScheduledAlarm>()
        for (rule in rules) {
            if (!rule.enabled) continue
            for (event in events) {
                if (!RuleMatcher.matches(rule, event)) continue
                val fire = fireTime(rule, event, zone) ?: continue
                val fireMillis = fire.toInstant().toEpochMilli()
                if (fireMillis <= nowMillis) continue
                result += ScheduledAlarm(
                    ruleId = rule.id,
                    ruleName = rule.name,
                    eventId = event.eventId,
                    eventTitle = event.title,
                    eventBeginMillis = event.beginMillis,
                    fireAtMillis = fireMillis,
                    soundUri = rule.soundUri,
                    vibrate = rule.vibrate,
                    snoozeMinutes = rule.snoozeMinutes,
                    snoozeMax = rule.snoozeMax
                )
            }
        }
        return result.distinctBy { Triple(it.ruleId, it.eventId, it.eventBeginMillis) }
            .sortedBy { it.fireAtMillis }
    }
}
