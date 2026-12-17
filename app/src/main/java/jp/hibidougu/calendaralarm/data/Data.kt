package jp.hibidougu.calendaralarm.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import jp.hibidougu.calendaralarm.core.AlarmRule
import jp.hibidougu.calendaralarm.core.TimeMode
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String = "",
    val keyword: String = "",
    val useRegex: Boolean = false,
    val matchTitle: Boolean = true,
    val matchDescription: Boolean = false,
    val matchLocation: Boolean = false,
    val timeMode: String = TimeMode.OFFSET.name,
    val offsetMinutes: Int = -30,
    val fixedDayOffset: Int = 0,
    val fixedHour: Int = 7,
    val fixedMinute: Int = 0,
    val weekdayMask: Int = 0,
    val eventTimeFilterEnabled: Boolean = false,
    val eventStartFromHour: Int = 0,
    val eventStartToHour: Int = 24,
    val soundUri: String = "",
    val vibrate: Boolean = true,
    val snoozeMinutes: Int = 5,
    val snoozeMax: Int = 3,
    val enabled: Boolean = true
) {
    fun toRule(): AlarmRule = AlarmRule(
        id, name, keyword, useRegex, matchTitle, matchDescription, matchLocation,
        runCatching { TimeMode.valueOf(timeMode) }.getOrDefault(TimeMode.OFFSET),
        offsetMinutes, fixedDayOffset, fixedHour, fixedMinute, weekdayMask,
        eventTimeFilterEnabled, eventStartFromHour, eventStartToHour,
        soundUri, vibrate, snoozeMinutes, snoozeMax, enabled
    )

    companion object {
        fun from(rule: AlarmRule): RuleEntity = RuleEntity(
            rule.id, rule.name, rule.keyword, rule.useRegex, rule.matchTitle,
            rule.matchDescription, rule.matchLocation, rule.timeMode.name,
            rule.offsetMinutes, rule.fixedDayOffset, rule.fixedHour, rule.fixedMinute,
            rule.weekdayMask, rule.eventTimeFilterEnabled, rule.eventStartFromHour,
            rule.eventStartToHour, rule.soundUri, rule.vibrate, rule.snoozeMinutes,
            rule.snoozeMax, rule.enabled
        )
    }
}

@Dao
interface RuleDao {
    @Query("SELECT * FROM rules ORDER BY id")
    fun observeAll(): Flow<List<RuleEntity>>

    @Query("SELECT * FROM rules ORDER BY id")
    suspend fun getAll(): List<RuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: RuleEntity): Long

    @Update
    suspend fun update(rule: RuleEntity)

    @Delete
    suspend fun delete(rule: RuleEntity)
}

@Database(entities = [RuleEntity::class], version = 1, exportSchema = false)
abstract class AlarmDatabase : RoomDatabase() {
    abstract fun ruleDao(): RuleDao

    companion object {
        @Volatile private var instance: AlarmDatabase? = null
        fun get(context: Context): AlarmDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext, AlarmDatabase::class.java, "calendar-alarm.db"
                ).build().also { instance = it }
            }
    }
}

/** Small preferences: disabled calendars, ad frequency, update-check throttle, Pro flag. */
class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("calendar_alarm_prefs", Context.MODE_PRIVATE)

    var disabledCalendarIds: Set<Long>
        get() = prefs.getStringSet(KEY_DISABLED_CALS, emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(value) = prefs.edit().putStringSet(KEY_DISABLED_CALS, value.map { it.toString() }.toSet()).apply()

    /** Future Pro (ad removal) flag. Billing is out of scope for the MVP. */
    var isPro: Boolean
        get() = prefs.getBoolean(KEY_PRO, false)
        set(value) = prefs.edit().putBoolean(KEY_PRO, value).apply()

    var firstLaunchDay: Long
        get() = prefs.getLong(KEY_FIRST_DAY, 0L)
        set(value) = prefs.edit().putLong(KEY_FIRST_DAY, value).apply()

    var interstitialDay: Long
        get() = prefs.getLong(KEY_AD_DAY, 0L)
        set(value) = prefs.edit().putLong(KEY_AD_DAY, value).apply()

    var interstitialCountToday: Int
        get() = prefs.getInt(KEY_AD_COUNT, 0)
        set(value) = prefs.edit().putInt(KEY_AD_COUNT, value).apply()

    var lastUpdateCheckMillis: Long
        get() = prefs.getLong(KEY_UPDATE_CHECK, 0L)
        set(value) = prefs.edit().putLong(KEY_UPDATE_CHECK, value).apply()

    var scheduledRequestCodes: Set<Int>
        get() = prefs.getStringSet(KEY_SCHEDULED, emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
        set(value) = prefs.edit().putStringSet(KEY_SCHEDULED, value.map { it.toString() }.toSet()).apply()

    companion object {
        private const val KEY_DISABLED_CALS = "disabled_calendars"
        private const val KEY_PRO = "is_pro"
        private const val KEY_FIRST_DAY = "first_launch_day"
        private const val KEY_AD_DAY = "interstitial_day"
        private const val KEY_AD_COUNT = "interstitial_count"
        private const val KEY_UPDATE_CHECK = "last_update_check"
        private const val KEY_SCHEDULED = "scheduled_request_codes"
    }
}
