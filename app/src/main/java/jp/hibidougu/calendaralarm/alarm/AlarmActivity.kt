package jp.hibidougu.calendaralarm.alarm

import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jp.hibidougu.calendaralarm.R
import jp.hibidougu.calendaralarm.core.ScheduledAlarm
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmActivity : ComponentActivity() {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )

        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: ""
        val begin = intent.getLongExtra(AlarmScheduler.EXTRA_EVENT_BEGIN, 0L)
        val snoozeRemaining = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_REMAINING, 0)
        val snoozeMinutes = intent.getIntExtra(AlarmScheduler.EXTRA_SNOOZE_MINUTES, 5)

        startSoundAndVibration()

        setContent {
            MaterialTheme {
                AlarmScreen(
                    title = title,
                    beginMillis = begin,
                    snoozeRemaining = snoozeRemaining,
                    onStop = { stopAll(); finish() },
                    onSnooze = {
                        stopAll()
                        val base = ScheduledAlarm(
                            ruleId = intent.getLongExtra("extra_rule_id", 0),
                            ruleName = intent.getStringExtra(AlarmScheduler.EXTRA_RULE_NAME) ?: "",
                            eventId = intent.getLongExtra("extra_event_id", 0),
                            eventTitle = title,
                            eventBeginMillis = begin,
                            fireAtMillis = System.currentTimeMillis(),
                            soundUri = intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI) ?: "",
                            vibrate = intent.getBooleanExtra(AlarmScheduler.EXTRA_VIBRATE, true),
                            snoozeMinutes = snoozeMinutes,
                            snoozeMax = snoozeRemaining
                        )
                        AlarmScheduler.scheduleSnooze(this, base, snoozeRemaining - 1)
                        finish()
                    }
                )
            }
        }
    }

    private fun startSoundAndVibration() {
        val soundUriString = intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI).orEmpty()
        val uri: Uri = if (soundUriString.isNotBlank()) Uri.parse(soundUriString)
        else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        ringtone = RingtoneManager.getRingtone(this, uri)?.apply {
            audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) isLooping = true
            play()
        }
        if (intent.getBooleanExtra(AlarmScheduler.EXTRA_VIBRATE, true)) {
            vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") getSystemService(VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(
                VibrationEffect.createWaveform(longArrayOf(0, 500, 500), 0)
            )
        }
    }

    private fun stopAll() {
        runCatching { ringtone?.stop() }
        runCatching { vibrator?.cancel() }
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }
}

@Composable
private fun AlarmScreen(
    title: String,
    beginMillis: Long,
    snoozeRemaining: Int,
    onStop: () -> Unit,
    onSnooze: () -> Unit
) {
    val timeText = if (beginMillis > 0) {
        SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(beginMillis))
    } else ""
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.alarm_title), fontSize = 20.sp)
        Text(title, fontSize = 32.sp, modifier = Modifier.padding(vertical = 16.dp))
        if (timeText.isNotEmpty()) Text(timeText, fontSize = 18.sp)
        Row(
            modifier = Modifier.padding(top = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Button(onClick = onStop) { Text(stringResource(R.string.stop)) }
            if (snoozeRemaining > 0) {
                OutlinedButton(onClick = onSnooze) { Text(stringResource(R.string.snooze)) }
            }
        }
    }
}
