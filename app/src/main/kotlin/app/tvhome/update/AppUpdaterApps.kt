package app.tvhome.update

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
import app.tvhome.AppUpdater
import app.tvhome.R
import app.tvhome.ui.I18n
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import org.json.JSONObject

internal fun AppUpdater.getUpdatesFolder(c: Context?): File {
    val primary = File("/storage/emulated/0/Download/TvHomeUpdates")
    try {
        if (!primary.exists()) primary.mkdirs()
        if (primary.exists() && primary.isDirectory() && primary.canWrite()) {
            return primary
        }
    } catch (ignored: Throwable) {}

    try {
        val dl =
            android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_DOWNLOADS
            )
        if (dl != null) {
            val sub = File(dl, "TvHomeUpdates")
            if (!sub.exists()) sub.mkdirs()
            if (sub.exists() && sub.isDirectory() && sub.canWrite()) {
                return sub
            }
        }
    } catch (ignored: Throwable) {}

    // Fallback before private internal cache: app external cache dir requires NO storage
    // runtime permission on Android 6-10 and remains readable by ADB shell (uid 2000).
    try {
        val extCache = c!!.getExternalCacheDir()
        if (extCache != null) {
            val sub = File(extCache, "TvHomeUpdates")
            if (!sub.exists()) sub.mkdirs()
            if (sub.exists() && sub.isDirectory() && sub.canWrite()) {
                return sub
            }
        }
    } catch (ignored: Throwable) {}

    val fallback = File(c!!.getCacheDir(), "TvHomeUpdates")
    if (!fallback.exists()) fallback.mkdirs()
    return fallback
}

/**
 * Called on MainActivity startup (first opening after update): checks the installed version and
 * clears `/storage/emulated/0/Download/TvHomeUpdates` if the app was updated or if any
 * downloaded APK is for the current or an older version, leaving zero leftovers.
 */
internal fun AppUpdater.cleanupUpdatesFolderOnStartup(c: Context?) {
    if (c == null) return
    val appCtx = c.getApplicationContext()
    Thread(
            {
                try {
                    val curVer = getCurrentVersion(appCtx)
                    val sp = prefs(appCtx!!)
                    val lastCleanedVer = sp!!.getString("last_cleaned_installed_ver", "")
                    val versionChanged = curVer != lastCleanedVer

                    var extCache: File? = null
                    try {
                        extCache = appCtx.getExternalCacheDir()
                    } catch (ignored: Throwable) {}

                    val dirs =
                        arrayOf<File?>(
                            File("/storage/emulated/0/Download/TvHomeUpdates"),
                            File("/sdcard/Download/TvHomeUpdates"),
                            if (extCache != null) File(extCache, "TvHomeUpdates")
                            else null,
                            File(appCtx.getCacheDir(), "TvHomeUpdates"),
                        )
                    for (dir in dirs) {
                        if (dir == null || !dir.exists() || !dir.isDirectory()) continue
                        val files = dir.listFiles()
                        if (files == null) continue
                        for (f in files) {
                            if (f == null || !f.isFile()) continue
                            val name = f.getName()
                            var shouldDelete =
                                versionChanged ||
                                    name.endsWith(".part") ||
                                    name.endsWith(".tmp")
                            if (
                                !shouldDelete &&
                                    name.startsWith("TvHome-v") &&
                                    name.endsWith(".apk")
                            ) {
                                val fileVer =
                                    cleanVersion(
                                        name.substring(
                                            "TvHome-v".length,
                                            name.length - 4,
                                        )
                                    )
                                if (!isNewerVersion(curVer, fileVer)) {
                                    shouldDelete = true
                                }
                            }
                            if (shouldDelete) {
                                try {
                                    f.delete()
                                } catch (ignored: Throwable) {}
                            }
                        }
                    }
                    // Also remove legacy temporary files if present
                    try {
                        File(appCtx.getCacheDir(), "tvhome-update.apk").delete()
                    } catch (ignored: Throwable) {}

                    if (extCache != null) {
                        try {
                            File(extCache, "tvhome-update.apk").delete()
                        } catch (ignored: Throwable) {}
                    }
                    try {
                        File("/storage/emulated/0/Download/tvhome-update.apk").delete()
                    } catch (ignored: Throwable) {}

                    if (versionChanged) {
                        sp.edit()!!.putString("last_cleaned_installed_ver", curVer)!!.apply()
                    }
                } catch (ignored: Throwable) {}
            },
            "updater-cleanup",
        )
        .start()
}

internal fun AppUpdater.openUnknownAppsSettings(activity: Activity?) {
    if (activity == null || activity.isFinishing()) return
    val candidates =
        arrayOf<Intent?>(
            if (Build.VERSION.SDK_INT >= 26)
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()!!),
                )
            else null,
            if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
            else null,
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + activity.getPackageName()!!),
            ),
        )
    for (intent in candidates) {
        if (intent == null) continue
        try {
            activity.startActivity(intent)
            return
        } catch (ignored: Throwable) {}
    }
    Toast.makeText(
            activity,
            I18n.resourceString(
                activity,
                R.string.text_please_allow_install_unknown_apps_for_tv,
            ),
            Toast.LENGTH_LONG,
        )!!
        .show()
}
