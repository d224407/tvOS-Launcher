package com.techgenius.tvoslauncher

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.update.cleanupUpdatesFolderOnStartup
import com.techgenius.tvoslauncher.update.launchSystemInstallerIntent
import com.techgenius.tvoslauncher.update.statusNameForCode
import com.techgenius.tvoslauncher.update.updateManualDialogStatus
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import org.json.JSONObject

/**
 * Checks GitHub Releases (https://api.github.com/repos/techgenius1/tvOS-Launcher/releases/latest)
 * and downloads/installs the latest APK either automatically or manually from Settings -> Updates.
 */
object AppUpdater {
    val GITHUB_API_LATEST = "https://api.github.com/repos/techgenius1/tvOS-Launcher/releases/latest"
    val GITHUB_FALLBACK_APK =
        "https://github.com/techgenius1/tvOS-Launcher/releases/latest/download/tvos-home.apk"

    internal val PREF_NAME = "updates"
    internal val KEY_AUTO_UPDATE = "auto_update"
    internal val KEY_LATEST_VER = "latest_version"
    internal val KEY_LATEST_URL = "latest_apk_url"
    internal val KEY_LATEST_CHANGELOG = "latest_changelog"
    internal val KEY_LAST_CHECK = "last_check_ms"
    internal val KEY_INCOMPATIBLE_VER = "incompatible_sig_version"

    internal val ACTION_INSTALL_STATUS = "com.techgenius.tvoslauncher.ACTION_INSTALL_STATUS"

    internal val MAIN = Handler(Looper.getMainLooper())
    @Volatile
    var isChecking = false
        internal set

    @Volatile
    var isDownloading = false
        internal set

    @Volatile
    internal var activeUpdateDialogRef: java.lang.ref.WeakReference<android.app.Dialog?>? = null
    @Volatile
    internal var activeManualDialogRef: java.lang.ref.WeakReference<android.app.Dialog?>? = null
    @Volatile
    internal var activeManualStatusTvRef: java.lang.ref.WeakReference<android.widget.TextView?>? =
        null
    @Volatile internal var activeInstallerActivityRef: java.lang.ref.WeakReference<Activity?>? = null
    @Volatile internal var activePendingApkFile: File? = null
    @Volatile internal var sessionFallbackTriggered = false

    fun interface CheckCallback {
        fun onResult(
            success: Boolean,
            latestVersion: String?,
            downloadUrl: String?,
            updateAvailable: Boolean,
            errorMsg: String?,
        )
    }

    /**
     * Receives PackageInstaller status callbacks, launches user confirmation from the live
     * foreground Activity when possible (avoiding Android 10–14 BAL blocks), and automatically
     * falls back to [UpdateFileProvider] intent install on session failure.
     */
    class InstallStatusReceiver : BroadcastReceiver() {
        public override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            if (Intent.ACTION_MY_PACKAGE_REPLACED == intent.getAction()) {
                try {
                    cleanupUpdatesFolderOnStartup(context)
                    PowerService.onBootOrPackageReplaced(context, false)
                    val launch = Intent(context, MainActivity::class.java)
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    context!!.startActivity(launch)
                } catch (ignored: Throwable) {}

                return
            }
            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
            var liveAct: Activity? =
                if (activeInstallerActivityRef != null) activeInstallerActivityRef!!.get() else null
            if (liveAct != null && liveAct.isFinishing()) {
                liveAct = null
            }
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                val confirm = intent.getParcelableExtra<Intent?>(Intent.EXTRA_INTENT)
                var started = false
                if (confirm != null) {
                    // 1. Prefer starting from the live foreground Activity (bypasses Android 10-14
                    // BAL limits)
                    if (liveAct != null) {
                        try {
                            liveAct.startActivity(confirm)
                            started = true
                        } catch (ignored: Throwable) {}
                    }
                    // 2. Fallback to receiver context with NEW_TASK
                    if (!started) {
                        try {
                            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context!!.startActivity(confirm)
                            started = true
                        } catch (t: Throwable) {
                            android.util.Log.w(
                                "tvOSLauncher",
                                "Failed to launch PackageInstaller confirmation",
                                t,
                            )
                        }
                    }
                }
                if (
                    (!started &&
                        liveAct != null &&
                        activePendingApkFile != null &&
                        activePendingApkFile!!.exists() &&
                        !sessionFallbackTriggered)
                ) {
                    sessionFallbackTriggered = true
                    val act = liveAct
                    val apk = activePendingApkFile
                    MAIN.post({ launchSystemInstallerIntent(act, apk, false) })
                }
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                MAIN.post({
                    try {
                        val dlg =
                            if (activeManualDialogRef != null) activeManualDialogRef!!.get()
                            else null
                        if (dlg != null && dlg.isShowing()) dlg.dismiss()
                    } catch (ignored: Throwable) {}

                    Toast.makeText(
                            context!!.getApplicationContext(),
                            I18n.resourceString(context, R.string.text_update_installed),
                            Toast.LENGTH_SHORT,
                        )!!
                        .show()
                })
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                // User pressed Cancel on the system install prompt; keep the fallback dialog ready
                // underneath.
            } else if (status != -1) {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val detail =
                    if ((msg != null && !msg.trim({ it <= ' ' }).isEmpty())) msg.trim({ it <= ' ' })
                    else statusNameForCode(status)
                android.util.Log.w(
                    "tvOSLauncher",
                    "PackageInstaller session error (" + status + "): " + detail,
                )
                updateManualDialogStatus(context, detail)
                if (
                    !sessionFallbackTriggered &&
                        liveAct != null &&
                        activePendingApkFile != null &&
                        activePendingApkFile!!.exists()
                ) {
                    sessionFallbackTriggered = true
                    val act = liveAct
                    val apk = activePendingApkFile
                    MAIN.post({ launchSystemInstallerIntent(act, apk, false) })
                }
            }
        }
    }
}
