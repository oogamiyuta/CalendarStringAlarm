package jp.hibidougu.calendaralarm

import jp.hibidougu.calendaralarm.core.AlarmCalculator
import jp.hibidougu.calendaralarm.core.AlarmRule
import jp.hibidougu.calendaralarm.core.CalendarEventItem
import jp.hibidougu.calendaralarm.core.RuleMatcher
import jp.hibidougu.calendaralarm.core.TimeMode
import jp.hibidougu.calendaralarm.core.VersionCompare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CoreTest {

    private val zone: ZoneId = ZoneId.of("Asia/Tokyo")

    private fun millis(text: String): Long =
        LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun event(
        title: String = "夜勤シフト",
        begin: String = "2026-12-20T22:00",
        description: String = "",
        location: String = "",
        id: Long = 1
    ) = CalendarEventItem(id, 1, title, description, location, millis(begin), millis(begin) + 3600_000)

    @Test
    fun substringMatchTitle() {
        val rule = AlarmRule(keyword = "夜勤")
        assertTrue(RuleMatcher.matches(rule, event()))
        assertFalse(RuleMatcher.matches(rule, event(title = "会議")))
    }

    @Test
    fun matchFieldsRespected() {
        val rule = AlarmRule(keyword = "大阪", matchTitle = false, matchLocation = true)
        assertTrue(RuleMatcher.matches(rule, event(location = "大阪駅")))
        assertFalse(RuleMatcher.matches(rule, event(title = "大阪出張")))
    }

    @Test
    fun regexMatchAndInvalidRegex() {
        val rule = AlarmRule(keyword = "^(夜勤|当直)", useRegex = true)
        assertTrue(RuleMatcher.matches(rule, event()))
        assertFalse(RuleMatcher.matches(rule.copy(keyword = "("), event()))
        assertFalse(RuleMatcher.isValidRegex("("))
    }

    @Test
    fun disabledOrBlankRuleNeverMatches() {
        assertFalse(RuleMatcher.matches(AlarmRule(keyword = "夜勤", enabled = false), event()))
        assertFalse(RuleMatcher.matches(AlarmRule(keyword = " "), event()))
    }

    @Test
    fun offsetBeforeAndAfter() {
        val before = AlarmRule(keyword = "夜勤", offsetMinutes = -30)
        assertEquals(
            millis("2026-12-20T21:30"),
            AlarmCalculator.fireTime(before, event(), zone)!!.toInstant().toEpochMilli()
        )
        val after = AlarmRule(keyword = "夜勤", offsetMinutes = 15)
        assertEquals(
            millis("2026-12-20T22:15"),
            AlarmCalculator.fireTime(after, event(), zone)!!.toInstant().toEpochMilli()
        )
    }

    @Test
    fun fixedTimeSameDay() {
        val rule = AlarmRule(
            keyword = "夜勤", timeMode = TimeMode.FIXED_TIME,
            fixedDayOffset = 0, fixedHour = 18, fixedMinute = 45
        )
        assertEquals(
            millis("2026-12-20T18:45"),
            AlarmCalculator.fireTime(rule, event(), zone)!!.toInstant().toEpochMilli()
        )
    }

    @Test
    fun fixedTimeDayBefore() {
        val rule = AlarmRule(
            keyword = "夜勤", timeMode = TimeMode.FIXED_TIME,
            fixedDayOffset = -1, fixedHour = 21, fixedMinute = 0
        )
        // Event on 2026-12-20 -> fires 2026-12-19 21:00 (e.g. night-before preparation).
        assertEquals(
            millis("2026-12-19T21:00"),
            AlarmCalculator.fireTime(rule, event(), zone)!!.toInstant().toEpochMilli()
        )
    }

    @Test
    fun weekdayFilter() {
        // 2026-12-20 is a Sunday. Sunday bit = 64, Monday bit = 1.
        val sundayOnly = AlarmRule(keyword = "夜勤", weekdayMask = 64)
        val mondayOnly = AlarmRule(keyword = "夜勤", weekdayMask = 1)
        assertTrue(AlarmCalculator.fireTime(sundayOnly, event(), zone) != null)
        assertTrue(AlarmCalculator.fireTime(mondayOnly, event(), zone) == null)
    }

    @Test
    fun eventTimeFilter() {
        val nightOnly = AlarmRule(
            keyword = "夜勤", eventTimeFilterEnabled = true,
            eventStartFromHour = 18, eventStartToHour = 24
        )
        assertTrue(AlarmCalculator.fireTime(nightOnly, event(), zone) != null)
        assertTrue(
            AlarmCalculator.fireTime(
                nightOnly, event(begin = "2026-12-20T09:00"), zone
            ) == null
        )
        // Wrap-around range (22:00-06:00).
        val wrap = nightOnly.copy(eventStartFromHour = 22, eventStartToHour = 6)
        assertTrue(AlarmCalculator.fireTime(wrap, event(), zone) != null)
        assertTrue(
            AlarmCalculator.fireTime(wrap, event(begin = "2026-12-20T03:00"), zone) != null
        )
        assertTrue(
            AlarmCalculator.fireTime(wrap, event(begin = "2026-12-20T12:00"), zone) == null
        )
    }

    @Test
    fun computeAlarmsDropsPastAndSorts() {
        val rule = AlarmRule(id = 1, name = "夜勤", keyword = "夜勤", offsetMinutes = -30)
        val events = listOf(
            event(id = 2, begin = "2026-12-21T22:00"),
            event(id = 1, begin = "2026-12-20T22:00"),
            event(id = 3, begin = "2026-12-19T22:00")
        )
        val alarms = AlarmCalculator.computeAlarms(
            listOf(rule), events, millis("2026-12-20T00:00"), zone
        )
        assertEquals(2, alarms.size)
        assertEquals(millis("2026-12-20T21:30"), alarms[0].fireAtMillis)
        assertEquals(millis("2026-12-21T21:30"), alarms[1].fireAtMillis)
    }

    @Test
    fun versionCompare() {
        assertTrue(VersionCompare.isNewer("v0.2.0", "0.1.0"))
        assertTrue(VersionCompare.isNewer("1.0.1", "1.0"))
        assertFalse(VersionCompare.isNewer("v0.1.0", "0.1.0"))
        assertFalse(VersionCompare.isNewer("0.0.9", "0.1.0"))
        assertEquals(0, VersionCompare.compare("v1.2", "1.2.0"))
    }
}
