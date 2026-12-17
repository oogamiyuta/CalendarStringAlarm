package jp.hibidougu.calendaralarm

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import jp.hibidougu.calendaralarm.ads.BannerAd
import jp.hibidougu.calendaralarm.ads.InterstitialManager
import jp.hibidougu.calendaralarm.alarm.AlarmScheduler
import jp.hibidougu.calendaralarm.core.AlarmRule
import jp.hibidougu.calendaralarm.core.RuleMatcher
import jp.hibidougu.calendaralarm.core.ScheduledAlarm
import jp.hibidougu.calendaralarm.core.TimeMode
import jp.hibidougu.calendaralarm.data.AlarmDatabase
import jp.hibidougu.calendaralarm.data.CalendarRepository
import jp.hibidougu.calendaralarm.data.Prefs
import jp.hibidougu.calendaralarm.data.RuleDao
import jp.hibidougu.calendaralarm.data.RuleEntity
import jp.hibidougu.calendaralarm.update.UpdateInfo
import jp.hibidougu.calendaralarm.update.UpdateManager
import jp.hibidougu.calendaralarm.update.ShizukuInstaller
import jp.hibidougu.calendaralarm.update.ShizukuStatus
import jp.hibidougu.calendaralarm.update.UpdateResult
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var dao: RuleDao

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dao = AlarmDatabase.get(this).ruleDao()
        requestUmpConsent()
        InterstitialManager.preload(this)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFFE07A3F),
                    background = Color(0xFFFFF8F0),
                    surface = Color(0xFFFFF8F0)
                )
            ) {
                AppScreen(dao, this)
            }
        }
    }

    /** UMP consent flow (EEA etc.). Ads load regardless of the outcome handling here. */
    private fun requestUmpConsent() {
        val params = ConsentRequestParameters.Builder().build()
        val consentInfo: ConsentInformation =
            UserMessagingPlatform.getConsentInformation(this)
        consentInfo.requestConsentInfoUpdate(this, params, {
            UserMessagingPlatform.loadAndShowConsentFormIfRequired(this) { }
        }, { })
    }

    fun reschedule() {
        lifecycleScope.launch { runCatching { AlarmScheduler.reschedule(this@MainActivity) } }
    }
}

private enum class TabKind { RULES, UPCOMING, CALENDARS, SETTINGS }


/** Downloads the update APK and installs it: Shizuku silent install if enabled
 *  and ready, otherwise the normal system installer confirmation. */
private fun downloadAndInstall(
    activity: MainActivity,
    info: UpdateInfo,
    onMessage: (String) -> Unit
) {
    activity.lifecycleScope.launch {
        runCatching {
            val file = UpdateManager.downloadApk(activity, info)
            val silent = ShizukuInstaller.isEnabledSetting(activity) &&
                ShizukuInstaller.installSilently(activity, file)
            if (!silent) {
                activity.startActivity(UpdateManager.installIntent(activity, file))
            }
        }.onFailure { onMessage("Update failed: ${it.message}") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScreen(dao: RuleDao, activity: MainActivity) {
    val context = LocalContext.current
    val rules by dao.observeAll().collectAsState(initial = emptyList())
    var tab by remember { mutableStateOf(TabKind.RULES) }
    var editing by remember { mutableStateOf<AlarmRule?>(null) }
    var creating by remember { mutableStateOf(false) }
    var hasCalendarPermission by remember {
        mutableStateOf(CalendarRepository.hasPermission(context))
    }
    var upcoming by remember { mutableStateOf<List<ScheduledAlarm>>(emptyList()) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCalendarPermission = result[Manifest.permission.READ_CALENDAR] == true ||
            CalendarRepository.hasPermission(context)
        if (hasCalendarPermission) activity.reschedule()
    }

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (!CalendarRepository.hasPermission(context)) needed += Manifest.permission.READ_CALENDAR
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) permissionLauncher.launch(needed.toTypedArray())
        upcoming = runCatching { AlarmScheduler.reschedule(context) }.getOrDefault(emptyList())
        // Automatic update check (github flavor only, throttled, silent on failure).
        if (UpdateManager.enabled && UpdateManager.isAutoCheckEnabled(context)) {
            when (val result = UpdateManager.check(context, manual = false)) {
                is UpdateResult.Available -> {
                    updateInfo = result.info
                    if (UpdateManager.isAutoDownloadEnabled(context) &&
                        UpdateManager.canInstallPackages(context)
                    ) {
                        downloadAndInstall(activity, result.info) { updateMessage = it }
                    }
                }
                else -> Unit
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
        floatingActionButton = {
            if (tab == TabKind.RULES && editing == null && !creating) {
                FloatingActionButton(onClick = { creating = true }) {
                    Text(stringResource(R.string.add_rule))
                }
            }
        },
        bottomBar = { if (!Prefs(context).isPro) BannerAd() }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (!hasCalendarPermission) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.need_calendar_permission), Modifier.weight(1f))
                    Button(onClick = {
                        permissionLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR))
                    }) { Text(stringResource(R.string.grant_permission)) }
                }
            }
            if (!AlarmScheduler.canScheduleExact(context)) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.exact_alarm_needed), Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }
                    }) { Text(stringResource(R.string.open_settings)) }
                }
            }

            when {
                creating || editing != null -> {
                    RuleEditScreen(
                        initial = editing ?: AlarmRule(),
                        onCancel = { creating = false; editing = null },
                        onSave = { rule ->
                            activity.lifecycleScope.launch {
                                if (rule.id == 0L) dao.insert(RuleEntity.from(rule))
                                else dao.update(RuleEntity.from(rule))
                                upcoming = AlarmScheduler.reschedule(context)
                            }
                            creating = false; editing = null
                            InterstitialManager.maybeShowOnRuleSaved(activity)
                        },
                        onDelete = editing?.let { target ->
                            {
                                activity.lifecycleScope.launch {
                                    dao.delete(RuleEntity.from(target))
                                    upcoming = AlarmScheduler.reschedule(context)
                                }
                                editing = null
                            }
                        }
                    )
                }
                else -> {
                    TabRow(selectedTabIndex = tab.ordinal) {
                        Tab(tab == TabKind.RULES, { tab = TabKind.RULES },
                            text = { Text(stringResource(R.string.tab_rules)) })
                        Tab(tab == TabKind.UPCOMING, { tab = TabKind.UPCOMING },
                            text = { Text(stringResource(R.string.tab_upcoming)) })
                        Tab(tab == TabKind.CALENDARS, { tab = TabKind.CALENDARS },
                            text = { Text(stringResource(R.string.tab_calendars)) })
                        Tab(tab == TabKind.SETTINGS, { tab = TabKind.SETTINGS },
                            text = { Text(stringResource(R.string.tab_settings)) })
                    }
                    when (tab) {
                        TabKind.RULES -> RulesList(rules.map { it.toRule() }) { editing = it }
                        TabKind.UPCOMING -> UpcomingList(upcoming)
                        TabKind.CALENDARS -> CalendarsList(activity)
                        TabKind.SETTINGS -> SettingsList(
                            activity = activity,
                            onUpdateFound = { updateInfo = it },
                            onMessage = { updateMessage = it }
                        )
                    }
                }
            }
        }
    }

    updateInfo?.let { info ->
        AlertDialog(
            onDismissRequest = { updateInfo = null },
            title = { Text("Update ${info.version}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (info.notes.isNotBlank()) Text(info.notes)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val target = info
                    updateInfo = null
                    if (ShizukuInstaller.isEnabledSetting(context) &&
                        ShizukuInstaller.status(context) == ShizukuStatus.READY
                    ) {
                        downloadAndInstall(activity, target) { updateMessage = it }
                    } else if (!UpdateManager.canInstallPackages(context)) {
                        runCatching {
                            context.startActivity(
                                UpdateManager.unknownSourcesSettingsIntent(context)
                            )
                        }
                        updateMessage =
                            "Allow installs from this app, then try the update again."
                    } else {
                        downloadAndInstall(activity, target) { updateMessage = it }
                    }
                }) { Text("Download & install") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl))
                            )
                        }
                        updateInfo = null
                    }) { Text("Release page") }
                    TextButton(onClick = { updateInfo = null }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            }
        )
    }
    updateMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { updateMessage = null },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { updateMessage = null }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun RulesList(rules: List<AlarmRule>, onEdit: (AlarmRule) -> Unit) {
    if (rules.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.no_rules))
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(rules) { rule ->
            Column(
                Modifier.fillMaxWidth().clickable { onEdit(rule) }.padding(16.dp)
            ) {
                Text(rule.name.ifBlank { rule.keyword })
                Text(
                    when (rule.timeMode) {
                        TimeMode.OFFSET -> "${rule.keyword} / ${rule.offsetMinutes} min"
                        TimeMode.FIXED_TIME ->
                            "${rule.keyword} / ${if (rule.fixedDayOffset == 0) "same day" else "day before"}" +
                                " %02d:%02d".format(rule.fixedHour, rule.fixedMinute)
                    }
                )
            }
        }
    }
}

@Composable
private fun UpcomingList(upcoming: List<ScheduledAlarm>) {
    if (upcoming.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.no_upcoming))
        }
        return
    }
    val format = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()) }
    LazyColumn(Modifier.fillMaxSize()) {
        items(upcoming) { alarm ->
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("${format.format(Date(alarm.fireAtMillis))}  ${alarm.eventTitle}")
                Text("${alarm.ruleName} / event ${format.format(Date(alarm.eventBeginMillis))}")
            }
        }
    }
}

@Composable
private fun CalendarsList(activity: MainActivity) {
    val context = LocalContext.current
    val calendars = remember { CalendarRepository.listCalendars(context) }
    var disabled by remember { mutableStateOf(Prefs(context).disabledCalendarIds) }
    LazyColumn(Modifier.fillMaxSize()) {
        items(calendars) { calendar ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(calendar.name)
                    Text(calendar.accountName)
                }
                Switch(
                    checked = calendar.id !in disabled,
                    onCheckedChange = { checked ->
                        disabled = if (checked) disabled - calendar.id else disabled + calendar.id
                        Prefs(context).disabledCalendarIds = disabled
                        activity.reschedule()
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingsList(
    activity: MainActivity,
    onUpdateFound: (UpdateInfo) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var autoCheck by remember { mutableStateOf(UpdateManager.isAutoCheckEnabled(context)) }
    var autoDownload by remember { mutableStateOf(UpdateManager.isAutoDownloadEnabled(context)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.settings_privacy))
        Text(stringResource(R.string.settings_ads))
        Text("Version ${BuildConfig.VERSION_NAME}")
        if (UpdateManager.enabled) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto update check", Modifier.weight(1f))
                Switch(autoCheck, {
                    autoCheck = it
                    UpdateManager.setAutoCheckEnabled(context, it)
                })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Auto download update", Modifier.weight(1f))
                Switch(autoDownload, {
                    autoDownload = it
                    UpdateManager.setAutoDownloadEnabled(context, it)
                })
            }
            var shizukuEnabled by remember {
                mutableStateOf(ShizukuInstaller.isEnabledSetting(context))
            }
            var shizukuStatus by remember { mutableStateOf(ShizukuInstaller.status(context)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Shizuku silent auto-install", Modifier.weight(1f))
                Switch(shizukuEnabled, {
                    shizukuEnabled = it
                    ShizukuInstaller.setEnabledSetting(context, it)
                    if (it) ShizukuInstaller.requestPermission()
                    shizukuStatus = ShizukuInstaller.status(context)
                })
            }
            Text(
                "Shizuku: " + when (shizukuStatus) {
                    ShizukuStatus.NOT_INSTALLED -> "not installed"
                    ShizukuStatus.NOT_RUNNING -> "not running"
                    ShizukuStatus.PERMISSION_REQUIRED -> "permission required"
                    ShizukuStatus.READY -> "ready"
                    ShizukuStatus.DISABLED -> "disabled in this build"
                }
            )
            if (shizukuStatus == ShizukuStatus.PERMISSION_REQUIRED) {
                OutlinedButton(onClick = {
                    ShizukuInstaller.requestPermission()
                    shizukuStatus = ShizukuInstaller.status(context)
                }) { Text("Request Shizuku permission") }
            }
            OutlinedButton(onClick = {
                activity.lifecycleScope.launch {
                    when (val result = UpdateManager.check(context, manual = true)) {
                        is UpdateResult.Available -> onUpdateFound(result.info)
                        UpdateResult.UpToDate -> onMessage("You are up to date.")
                        is UpdateResult.Failed -> onMessage("Update check failed: ${result.message}")
                    }
                }
            }) { Text("Check for updates") }
            if (!UpdateManager.canInstallPackages(context)) {
                OutlinedButton(onClick = {
                    runCatching {
                        context.startActivity(UpdateManager.unknownSourcesSettingsIntent(context))
                    }
                }) { Text("Allow installs from this app") }
            }
        }
    }
}

@Composable
private fun RuleEditScreen(
    initial: AlarmRule,
    onCancel: () -> Unit,
    onSave: (AlarmRule) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial.name) }
    var keyword by remember { mutableStateOf(initial.keyword) }
    var useRegex by remember { mutableStateOf(initial.useRegex) }
    var matchTitle by remember { mutableStateOf(initial.matchTitle) }
    var matchDescription by remember { mutableStateOf(initial.matchDescription) }
    var matchLocation by remember { mutableStateOf(initial.matchLocation) }
    var timeMode by remember { mutableStateOf(initial.timeMode) }
    var offsetText by remember { mutableStateOf(initial.offsetMinutes.toString()) }
    var fixedDayOffset by remember { mutableStateOf(initial.fixedDayOffset) }
    var fixedHourText by remember { mutableStateOf(initial.fixedHour.toString()) }
    var fixedMinuteText by remember { mutableStateOf(initial.fixedMinute.toString()) }
    var weekdayMask by remember { mutableStateOf(initial.weekdayMask) }
    var timeFilter by remember { mutableStateOf(initial.eventTimeFilterEnabled) }
    var fromHourText by remember { mutableStateOf(initial.eventStartFromHour.toString()) }
    var toHourText by remember { mutableStateOf(initial.eventStartToHour.toString()) }
    var soundUri by remember { mutableStateOf(initial.soundUri) }
    var vibrate by remember { mutableStateOf(initial.vibrate) }
    var snoozeMinutesText by remember { mutableStateOf(initial.snoozeMinutes.toString()) }
    var snoozeMaxText by remember { mutableStateOf(initial.snoozeMax.toString()) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var error by remember { mutableStateOf<String?>(null) }
    val keywordRequired = stringResource(R.string.keyword_required)
    val invalidRegex = stringResource(R.string.invalid_regex)

    val soundPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            soundUri = uri?.toString() ?: ""
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            if (initial.id == 0L) stringResource(R.string.add_rule)
            else stringResource(R.string.edit_rule)
        )
        OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.rule_name)) },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(keyword, { keyword = it }, label = { Text(stringResource(R.string.keyword)) },
            modifier = Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(useRegex, { useRegex = it })
            Text(stringResource(R.string.use_regex))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(matchTitle, { matchTitle = !matchTitle },
                label = { Text(stringResource(R.string.match_title)) })
            FilterChip(matchDescription, { matchDescription = !matchDescription },
                label = { Text(stringResource(R.string.match_description)) })
            FilterChip(matchLocation, { matchLocation = !matchLocation },
                label = { Text(stringResource(R.string.match_location)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(timeMode == TimeMode.OFFSET, { timeMode = TimeMode.OFFSET },
                label = { Text(stringResource(R.string.time_mode_offset)) })
            FilterChip(timeMode == TimeMode.FIXED_TIME, { timeMode = TimeMode.FIXED_TIME },
                label = { Text(stringResource(R.string.time_mode_fixed)) })
        }
        if (timeMode == TimeMode.OFFSET) {
            OutlinedTextField(offsetText, { offsetText = it },
                label = { Text(stringResource(R.string.offset_minutes)) },
                modifier = Modifier.fillMaxWidth())
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(fixedDayOffset == 0, { fixedDayOffset = 0 },
                    label = { Text(stringResource(R.string.fixed_day_same)) })
                FilterChip(fixedDayOffset == -1, { fixedDayOffset = -1 },
                    label = { Text(stringResource(R.string.fixed_day_before)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fixedHourText, { fixedHourText = it },
                    label = { Text(stringResource(R.string.fixed_hour)) }, modifier = Modifier.weight(1f))
                OutlinedTextField(fixedMinuteText, { fixedMinuteText = it },
                    label = { Text(stringResource(R.string.fixed_minute)) }, modifier = Modifier.weight(1f))
            }
        }
        Text(stringResource(R.string.weekdays))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
            labels.forEachIndexed { index, label ->
                val bit = 1 shl index
                FilterChip(
                    selected = (weekdayMask and bit) != 0,
                    onClick = {
                        weekdayMask = if ((weekdayMask and bit) != 0) weekdayMask and bit.inv()
                        else weekdayMask or bit
                    },
                    label = { Text(label) }
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(timeFilter, { timeFilter = it })
            Text(stringResource(R.string.event_time_filter))
        }
        if (timeFilter) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fromHourText, { fromHourText = it },
                    label = { Text(stringResource(R.string.from_hour)) }, modifier = Modifier.weight(1f))
                OutlinedTextField(toHourText, { toHourText = it },
                    label = { Text(stringResource(R.string.to_hour)) }, modifier = Modifier.weight(1f))
            }
        }
        OutlinedButton(onClick = {
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                if (soundUri.isNotBlank()) {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(soundUri))
                }
            }
            soundPicker.launch(intent)
        }) {
            Text(
                stringResource(R.string.pick_sound) + ": " +
                    if (soundUri.isBlank()) stringResource(R.string.sound_default) else soundUri
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(vibrate, { vibrate = it })
            Text(stringResource(R.string.vibrate))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(snoozeMinutesText, { snoozeMinutesText = it },
                label = { Text(stringResource(R.string.snooze_minutes)) }, modifier = Modifier.weight(1f))
            OutlinedTextField(snoozeMaxText, { snoozeMaxText = it },
                label = { Text(stringResource(R.string.snooze_max)) }, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.enabled), Modifier.weight(1f))
            Switch(enabled, { enabled = it })
        }
        error?.let { Text(it, color = Color.Red) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                when {
                    keyword.isBlank() -> error = keywordRequired
                    useRegex && !RuleMatcher.isValidRegex(keyword) -> error = invalidRegex
                    else -> onSave(
                        initial.copy(
                            name = name, keyword = keyword, useRegex = useRegex,
                            matchTitle = matchTitle, matchDescription = matchDescription,
                            matchLocation = matchLocation, timeMode = timeMode,
                            offsetMinutes = offsetText.toIntOrNull() ?: -30,
                            fixedDayOffset = fixedDayOffset,
                            fixedHour = (fixedHourText.toIntOrNull() ?: 7).coerceIn(0, 23),
                            fixedMinute = (fixedMinuteText.toIntOrNull() ?: 0).coerceIn(0, 59),
                            weekdayMask = weekdayMask,
                            eventTimeFilterEnabled = timeFilter,
                            eventStartFromHour = (fromHourText.toIntOrNull() ?: 0).coerceIn(0, 23),
                            eventStartToHour = (toHourText.toIntOrNull() ?: 24).coerceIn(1, 24),
                            soundUri = soundUri, vibrate = vibrate,
                            snoozeMinutes = (snoozeMinutesText.toIntOrNull() ?: 5).coerceAtLeast(1),
                            snoozeMax = (snoozeMaxText.toIntOrNull() ?: 3).coerceAtLeast(0),
                            enabled = enabled
                        )
                    )
                }
            }) { Text(stringResource(R.string.save)) }
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            if (onDelete != null) {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
        // Keep context referenced for future per-rule actions.
        Box { Text("", color = Color.Transparent) }
        @Suppress("UNUSED_EXPRESSION") context
    }
}
