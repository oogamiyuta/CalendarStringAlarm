package jp.hibidougu.calendaralarm

import android.app.Application
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.ads.MobileAds
import jp.hibidougu.calendaralarm.alarm.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class ResyncWorker(context: android.content.Context, params: WorkerParameters) :
    Worker(context, params) {
    override fun doWork(): Result {
        var ok = true
        kotlinx.coroutines.runBlocking {
            ok = runCatching { AlarmScheduler.reschedule(applicationContext) }.isSuccess
        }
        return if (ok) Result.success() else Result.retry()
    }
}

class AlarmApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this)

        // Re-schedule when the calendar provider changes while the app process lives.
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching { AlarmScheduler.reschedule(this@AlarmApplication) }
                }
            }
        }
        runCatching {
            contentResolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI, true, observer
            )
        }

        // Periodic resync (calendar sync may happen while the app is dead).
        val request = PeriodicWorkRequestBuilder<ResyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().build())
            .build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "calendar-alarm-resync", ExistingPeriodicWorkPolicy.KEEP, request
        )
    }
}
