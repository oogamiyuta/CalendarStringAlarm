package jp.hibidougu.calendaralarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import jp.hibidougu.calendaralarm.core.AlarmCalculator
import jp.hibidougu.calendaralarm.core.ScheduledAlarm
import jp.hibidougu.calendaralarm.data.AlarmDatabase
import jp.hibidougu.calendaralarm.data.CalendarRepository
import jp.hibidougu.calendaralarm.data.Prefs
import java.time.ZoneId

object AlarmScheduler {

    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_RULE_NAME = "extra_rule_name"
    const val EXTRA_EVENT_BEGIN = "extra_event_begin"
    const val EXTRA_SOUND_URI = "extra_sound_uri"
    const val EXTRA_VIBRATE = "extra_vibrate"
    const val EXTRA_SNOOZE_MINUTES = "extra_snooze_minutes"
    const val EXTRA_SNOOZE_REMAINING = "extra_snooze_remaining"

    private const val LOOKAHEAD_DAYS = 30L
    private const val MAX_ALARMS = 200

    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java)
        return am?.canScheduleExactAlarms() == true
    }

    /** Recompute alarms from rules + calendar and (re)schedule them. Returns the list. */
    suspend fun reschedule(context: Context): List<ScheduledAlarm> {
        val prefs = Prefs(context)
        val rules = AlarmDatabase.get(context).ruleDao().getAll().map { it.toRule() }
        val now = System.currentTimeMillis()
        val disabled = prefs.disabledCalendarIds
        val events = CalendarRepository.listEvents(
            context, now - 2 * 24 * 3600_000L, now + LOOKAHEAD_DAYS * 24 * 3600_000L
        ).filter { it.calendarId !in disabled }
        val alarms = AlarmCalculator.computeAlarms(rules, events, now, ZoneId.systemDefault())
            .take(MAX_ALARMS)

        val am = context.getSystemService(AlarmManager::class.java) ?: return alarms
        // Cancel previously scheduled alarms that are no longer needed.
        val newCodes = alarms.map { it.requestCode }.toSet()
        for (code in prefs.scheduledRequestCodes) {
            if (code !in newCodes) {
                pendingIntent(context, code, null)?.let { am.cancel(it) }
            }
        }
        for (alarm in alarms) {
            scheduleOne(context, am, alarm.requestCode, alarm.fireAtMillis, alarm, alarm.snoozeMax)
        }
        prefs.scheduledRequestCodes = newCodes
        return alarms
    }

    fun scheduleSnooze(context: Context, base: ScheduledAlarm, remaining: Int) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val fireAt = System.currentTimeMillis() + base.snoozeMinutes * 60_000L
        val code = base.requestCode + 777_000 + remaining
        scheduleOne(context, am, code, fireAt, base, remaining)
    }

    private fun scheduleOne(
        context: Context,
        am: AlarmManager,
        requestCode: Int,
        fireAtMillis: Long,
        alarm: ScheduledAlarm,
        snoozeRemaining: Int
    ) {
        val pi = pendingIntent(context, requestCode, alarm, snoozeRemaining) ?: return
        runCatching {
            if (canScheduleExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAtMillis, pi)
            } else {
                // Fallback: inexact alarm. UI guides the user to the exact-alarm setting.
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAtMillis, pi)
            }
        }
    }

    private fun pendingIntent(
        context: Context,
        requestCode: Int,
        alarm: ScheduledAlarm?,
        snoozeRemaining: Int = 0
    ): PendingIntent? {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            if (alarm != null) {
                putExtra(EXTRA_TITLE, alarm.eventTitle)
                putExtra(EXTRA_RULE_NAME, alarm.ruleName)
                putExtra(EXTRA_EVENT_BEGIN, alarm.eventBeginMillis)
                putExtra(EXTRA_SOUND_URI, alarm.soundUri)
                putExtra(EXTRA_VIBRATE, alarm.vibrate)
                putExtra(EXTRA_SNOOZE_MINUTES, alarm.snoozeMinutes)
                putExtra(EXTRA_SNOOZE_REMAINING, snoozeRemaining)
                putExtra("extra_rule_id", alarm.ruleId)
                putExtra("extra_event_id", alarm.eventId)
            }
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(context, requestCode, intent, flags)
    }
}
