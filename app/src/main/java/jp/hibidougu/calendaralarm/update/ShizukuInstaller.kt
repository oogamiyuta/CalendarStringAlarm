package jp.hibidougu.calendaralarm.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.IBinder
import android.widget.Toast
import jp.hibidougu.calendaralarm.BuildConfig
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.File

enum class ShizukuStatus { NOT_INSTALLED, NOT_RUNNING, PERMISSION_REQUIRED, READY, DISABLED }

/**
 * Optional silent install via Shizuku (shell/root identity).
 * If Shizuku is absent, not running, or permission is denied, callers fall
 * back to the normal system installer confirmation screen.
 * Disabled in the play flavor together with the update checker.
 */
object ShizukuInstaller {

    const val ACTION_INSTALL_RESULT = "jp.hibidougu.calendaralarm.INSTALL_RESULT"
    private const val REQUEST_CODE = 1001
    private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    fun isEnabledSetting(context: Context): Boolean =
        context.getSharedPreferences("update_prefs", Context.MODE_PRIVATE)
            .getBoolean("shizuku_auto_install", false)

    fun setEnabledSetting(context: Context, value: Boolean) =
        context.getSharedPreferences("update_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("shizuku_auto_install", value).apply()

    fun status(context: Context): ShizukuStatus {
        if (!BuildConfig.UPDATE_CHECK_ENABLED) return ShizukuStatus.DISABLED
        val installed = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        }.isSuccess
        if (!installed) return ShizukuStatus.NOT_INSTALLED
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            return ShizukuStatus.NOT_RUNNING
        }
        return if (runCatching { Shizuku.checkSelfPermission() }.getOrNull() ==
            PackageManager.PERMISSION_GRANTED
        ) ShizukuStatus.READY else ShizukuStatus.PERMISSION_REQUIRED
    }

    fun requestPermission() {
        runCatching {
            if (Shizuku.pingBinder() &&
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
            ) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
        }
    }

    /**
     * Silently installs [apkFile] through a Shizuku-wrapped PackageInstaller.
     * Returns true if the session was committed; the result arrives via
     * [InstallResultReceiver]. Any failure returns false for fallback.
     */
    fun installSilently(context: Context, apkFile: File): Boolean {
        if (status(context) != ShizukuStatus.READY) return false
        return runCatching {
            val installer = privilegedPackageInstaller(context) ?: return false
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL
            ).apply { setAppPackageName(context.packageName) }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apkFile.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apkFile.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val resultIntent = Intent(ACTION_INSTALL_RESULT).setPackage(context.packageName)
                val pending = PendingIntent.getBroadcast(
                    context, sessionId, resultIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Builds a PackageInstaller whose underlying IPackageInstaller binder is
     * wrapped by Shizuku, so calls run with shell/root identity.
     * Uses reflection only (no hidden-API compile dependency); returns null
     * on any failure so the caller can fall back.
     */
    private fun privilegedPackageInstaller(context: Context): PackageInstaller? {
        // Obtain the "package" system service binder and wrap it.
        val packageBinder: IBinder = SystemServiceHelper.getSystemService("package")
            ?: return null
        val wrappedPackageBinder = ShizukuBinderWrapper(packageBinder)

        // IPackageManager.Stub.asInterface(wrapped) via reflection.
        val ipmClass = Class.forName("android.content.pm.IPackageManager\$Stub")
        val ipm = ipmClass.getMethod("asInterface", IBinder::class.java)
            .invoke(null, wrappedPackageBinder) ?: return null

        // IPackageManager.getPackageInstaller() -> IPackageInstaller binder.
        val installerBinder = ipm.javaClass.getMethod("getPackageInstaller")
            .invoke(ipm) as? IBinder ?: return null
        val wrappedInstallerBinder = ShizukuBinderWrapper(installerBinder)

        val ipiClass = Class.forName("android.content.pm.IPackageInstaller\$Stub")
        val ipi = ipiClass.getMethod("asInterface", IBinder::class.java)
            .invoke(null, wrappedInstallerBinder) ?: return null

        // new PackageInstaller(IPackageInstaller, String installerPackageName, int userId)
        val ipiInterface = Class.forName("android.content.pm.IPackageInstaller")
        val constructor = PackageInstaller::class.java.getDeclaredConstructor(
            ipiInterface, String::class.java, Int::class.javaPrimitiveType
        )
        constructor.isAccessible = true
        return constructor.newInstance(ipi, context.packageName, 0) as PackageInstaller
    }
}

/** Receives PackageInstaller session results (incl. signature mismatch errors). */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val text = when (status) {
            PackageInstaller.STATUS_SUCCESS -> "Update installed."
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // System needs user action; launch its confirmation intent.
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }
                }
                return
            }
            else -> "Install failed ($status): ${message ?: "unknown error"}"
        }
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }
}
