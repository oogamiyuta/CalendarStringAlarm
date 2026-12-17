package jp.hibidougu.calendaralarm.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import jp.hibidougu.calendaralarm.BuildConfig
import jp.hibidougu.calendaralarm.core.VersionCompare
import jp.hibidougu.calendaralarm.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val version: String,
    val notes: String,
    val releaseUrl: String,
    val apkUrl: String?
)

sealed interface UpdateResult {
    data object UpToDate : UpdateResult
    data class Available(val info: UpdateInfo) : UpdateResult
    data class Failed(val message: String) : UpdateResult
}

/**
 * In-app update checker/downloader backed by GitHub Releases.
 * Enabled only in the github flavor (BuildConfig.UPDATE_CHECK_ENABLED);
 * the play flavor disables it so Play distribution stays policy-clean.
 * Install itself always goes through the system installer confirmation.
 */
object UpdateManager {

    // Public repository: oogamiyuta/CalendarStringAlarm
    private const val REPO = "oogamiyuta/CalendarStringAlarm"
    private const val CHECK_INTERVAL_MILLIS = 24 * 3600_000L

    val enabled: Boolean get() = BuildConfig.UPDATE_CHECK_ENABLED

    private fun prefs(context: Context) =
        context.getSharedPreferences("update_prefs", Context.MODE_PRIVATE)

    fun isAutoCheckEnabled(context: Context): Boolean =
        prefs(context).getBoolean("auto_check", true)

    fun setAutoCheckEnabled(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("auto_check", value).apply()

    fun isAutoDownloadEnabled(context: Context): Boolean =
        prefs(context).getBoolean("auto_download", false)

    fun setAutoDownloadEnabled(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("auto_download", value).apply()

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun unknownSourcesSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        )

    /**
     * Checks the latest GitHub release. Automatic checks are throttled to
     * about once a day and fail silently (returns Failed, caller ignores).
     */
    suspend fun check(context: Context, manual: Boolean): UpdateResult {
        if (!enabled) return UpdateResult.UpToDate
        val p = Prefs(context)
        val now = System.currentTimeMillis()
        if (!manual && now - p.lastUpdateCheckMillis < CHECK_INTERVAL_MILLIS) {
            return UpdateResult.UpToDate
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val json = fetchJson("https://api.github.com/repos/$REPO/releases/latest")
                p.lastUpdateCheckMillis = now
                val tag = json.optString("tag_name")
                val notes = json.optString("body")
                val releaseUrl = json.optString("html_url")
                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url")
                            break
                        }
                    }
                }
                if (tag.isNotBlank() && VersionCompare.isNewer(tag, BuildConfig.VERSION_NAME)) {
                    UpdateResult.Available(UpdateInfo(tag, notes, releaseUrl, apkUrl))
                } else {
                    UpdateResult.UpToDate
                }
            }.getOrElse { e -> UpdateResult.Failed(e.message ?: "update check failed") }
        }
    }

    /** Downloads the APK into cache. Returns the file, or throws with a user-facing message. */
    suspend fun downloadApk(context: Context, info: UpdateInfo): File {
        val url = info.apkUrl ?: throw IllegalStateException("No APK asset in this release")
        return withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val file = File(dir, "calendar-alarm-${info.version}.apk")
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "CalendarStringAlarm/${BuildConfig.VERSION_NAME}")
            }
            try {
                if (connection.responseCode !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP ${connection.responseCode})")
                }
                connection.inputStream.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            } finally {
                connection.disconnect()
            }
            if (file.length() == 0L) throw IllegalStateException("Downloaded file is empty")
            file
        }
    }

    /**
     * Hands the APK to the system installer. Android shows its own confirmation;
     * signature mismatch or other install errors are reported by the system UI.
     */
    fun installIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun fetchJson(urlString: String): JSONObject {
        val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "CalendarStringAlarm/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }
}
