package net.ethanaldrich.fruitbasket.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File

/**
 * Installs an APK through a [PackageInstaller] session. Fruit Basket installs only itself; the
 * package name is a parameter so the instrumented test can install a tiny stub instead (an
 * update of the app under test would end the test's own process).
 */
class Installer(context: Context) {
    private val context = context.applicationContext

    sealed interface Status {
        /** Android wants the user to confirm: start this intent from an activity. */
        data class NeedsUser(val intent: Intent) : Status
        data object Success : Status

        /** [code] is a `PackageInstaller.STATUS_FAILURE*`; ABORTED means the user declined. */
        data class Failure(val code: Int, val message: String?) : Status {
            val aborted: Boolean get() = code == PackageInstaller.STATUS_FAILURE_ABORTED
        }
    }

    /**
     * Writes [apk] into a new session for [packageName] and commits it. Blocking (it copies
     * the APK), so call it off the main thread. [onStatus] runs on the main thread: NeedsUser
     * any number of times, then Success or Failure once. Returns the session id.
     *
     * On Android 12+ the session asks for no confirmation; Android skips it for an update when
     * this app installed the current version, which is the case after the first in-app update.
     * The user has always tapped Update first.
     */
    fun install(apk: File, packageName: String, onStatus: (Status) -> Unit): Int {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            setSize(apk.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        val action = "${context.packageName}.INSTALL_STATUS.$id"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                        ?.let { onStatus(Status.NeedsUser(it)) }
                    return
                }
                runCatching { context.unregisterReceiver(this) }
                onStatus(
                    if (status == PackageInstaller.STATUS_SUCCESS) Status.Success
                    else Status.Failure(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)),
                )
            }
        }
        // Not exported: the status arrives through our own PendingIntent, so it's ours.
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 1 shl 16) }
                    session.fsync(out)
                }
                // Mutable so the installer can add the status extras; explicit (setPackage).
                val pending = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(action).setPackage(context.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { installer.abandonSession(id) }
            throw e
        }
        return id
    }
}
