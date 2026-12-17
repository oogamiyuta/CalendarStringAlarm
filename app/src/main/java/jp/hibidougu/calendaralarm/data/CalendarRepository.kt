package jp.hibidougu.calendaralarm.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import jp.hibidougu.calendaralarm.core.CalendarEventItem

data class CalendarInfo(val id: Long, val name: String, val accountName: String)

object CalendarRepository {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun listCalendars(context: Context): List<CalendarInfo> {
        if (!hasPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME
        )
        val result = mutableListOf<CalendarInfo>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection, null, null, null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    result += CalendarInfo(
                        id = cursor.getLong(0),
                        name = cursor.getString(1) ?: "",
                        accountName = cursor.getString(2) ?: ""
                    )
                }
            }
        }
        return result
    }

    /** Event instances in [fromMillis, toMillis], expanding recurring events. */
    fun listEvents(context: Context, fromMillis: Long, toMillis: Long): List<CalendarEventItem> {
        if (!hasPermission(context)) return emptyList()
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, fromMillis)
        ContentUris.appendId(builder, toMillis)
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY
        )
        val result = mutableListOf<CalendarEventItem>()
        runCatching {
            context.contentResolver.query(builder.build(), projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    result += CalendarEventItem(
                        eventId = cursor.getLong(0),
                        calendarId = cursor.getLong(1),
                        title = cursor.getString(2) ?: "",
                        description = cursor.getString(3) ?: "",
                        location = cursor.getString(4) ?: "",
                        beginMillis = cursor.getLong(5),
                        endMillis = cursor.getLong(6),
                        allDay = cursor.getInt(7) != 0
                    )
                }
            }
        }
        return result
    }
}
