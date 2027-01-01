package com.techgenius.tvoslauncher.update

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
import com.techgenius.tvoslauncher.AppUpdater
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.ui.I18n
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import org.json.JSONObject

internal fun AppUpdater.prefs(c: Context): SharedPreferences? {
    return c.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
}

internal fun AppUpdater.getCurrentVersion(c: Context?): String {
    if (c == null) return "2.3.0"
    try {
        val pi = c.getPackageManager()!!.getPackageInfo(c.getPackageName(), 0)
        if (pi != null && pi.versionName != null && !pi.versionName!!.isEmpty()) {
            return pi.versionName!!
        }
    } catch (ignored: Throwable) {}

    return "2.3.0"
}

internal fun AppUpdater.getCachedLatestVersion(c: Context?): String? {
    return prefs(c!!)!!.getString(KEY_LATEST_VER, "")
}

internal fun AppUpdater.getCachedChangelog(c: Context?): String? {
    return prefs(c!!)!!.getString(KEY_LATEST_CHANGELOG, "")
}

internal fun AppUpdater.cleanVersion(v: String?): String {
    if (v == null) return ""
    var s: String? = v.trim({ it <= ' ' })
    while (s!!.startsWith("v") || s.startsWith("V")) {
        s = s.substring(1).trim({ it <= ' ' })
    }
    return s
}

/** Returns true if remoteVer is strictly newer than currentVer (e.g. "2.0.4" > "2.0.3"). */
internal fun AppUpdater.isNewerVersion(currentVer: String?, remoteVer: String?): Boolean {
    val c = cleanVersion(currentVer)
    val r = cleanVersion(remoteVer)
    if (r.isEmpty()) return false
    if (c.isEmpty()) return true
    if (c == r) return false
    val cp = c.split(("[^0-9]+").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()
    val rp = r.split(("[^0-9]+").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()
    val len = Math.max(cp.size, rp.size)
    for (i in 0 until len) {
        var cv = 0
        var rv = 0
        try {
            if (i < cp.size && !cp[i].isEmpty()) cv = Integer.parseInt(cp[i])
        } catch (ignored: NumberFormatException) {}

        try {
            if (i < rp.size && !rp[i].isEmpty()) rv = Integer.parseInt(rp[i])
        } catch (ignored: NumberFormatException) {}

        if (rv > cv) return true
        if (rv < cv) return false
    }
    return false
}

@Throws(Exception::class)
internal fun AppUpdater.copyFile(src: File?, dst: File?) {
    FileInputStream(src)
        .use({ fis ->
            FileOutputStream(dst)
                .use({ fos ->
                    val buf = ByteArray(32768)
                    var r: Int
                    while (fis.read(buf).also { r = it } > 0) {
                        fos.write(buf, 0, r)
                    }
                    fos.flush()
                })
        })
}

internal fun AppUpdater.formatFriendlyApkPath(apkFile: File?): String {
    if (apkFile == null) return ""
    val p = apkFile.getAbsolutePath()
    val extPrefix = "/storage/emulated/0/"
    if (p.startsWith(extPrefix)) {
        return p.substring(extPrefix.length)
    }
    return p
}

/**
 * Checks whether the downloaded APK has a signing certificate compatible with the installed
 * app. Android strictly forbids replacing an installed app with an APK signed with a different
 * key (INSTALL_FAILED_UPDATE_INCOMPATIBLE).
 */
internal fun AppUpdater.isSignatureCompatible(c: Context?, apk: File?): Boolean {
    if (c == null || apk == null || !apk.exists()) return true
    try {
        val pm = c.getPackageManager()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val curPi =
                pm!!.getPackageInfo(
                    c.getPackageName(),
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
                )
            val arcPi =
                pm.getPackageArchiveInfo(
                    apk.getAbsolutePath(),
                    android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES,
                )
            if (
                curPi != null &&
                    curPi.signingInfo != null &&
                    arcPi != null &&
                    arcPi.signingInfo != null
            ) {
                val curSigs =
                    if (curPi.signingInfo!!.hasMultipleSigners())
                        curPi.signingInfo!!.getApkContentsSigners()
                    else curPi.signingInfo!!.getSigningCertificateHistory()
                val arcSigs =
                    if (arcPi.signingInfo!!.hasMultipleSigners())
                        arcPi.signingInfo!!.getApkContentsSigners()
                    else arcPi.signingInfo!!.getSigningCertificateHistory()
                if (
                    curSigs != null && arcSigs != null && curSigs.size > 0 && arcSigs.size > 0
                ) {
                    for (cs in curSigs) {
                        for (`as` in arcSigs) {
                            if (cs == `as`) return true
                        }
                    }
                    return false
                }
            }
        }
        // Fallback for API < 28 or if signingInfo was not populated
        val curPiLegacy =
            pm!!.getPackageInfo(
                c.getPackageName(),
                android.content.pm.PackageManager.GET_SIGNATURES,
            )
        val arcPiLegacy =
            pm.getPackageArchiveInfo(
                apk.getAbsolutePath(),
                android.content.pm.PackageManager.GET_SIGNATURES,
            )
        if (
            (curPiLegacy != null &&
                curPiLegacy.signatures != null &&
                arcPiLegacy != null &&
                arcPiLegacy.signatures != null)
        ) {
            if (curPiLegacy.signatures!!.size > 0 && arcPiLegacy.signatures!!.size > 0) {
                for (cs in curPiLegacy.signatures!!) {
                    for (`as` in arcPiLegacy.signatures!!) {
                        if (cs == `as`) return true
                    }
                }
                return false
            }
        }
    } catch (t: Throwable) {
        return true
    }

    return true
}

internal fun AppUpdater.statusNameForCode(status: Int): String {
    when (status) {
        PackageInstaller.STATUS_FAILURE_BLOCKED -> return "INSTALL_FAILED_BLOCKED"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> return "INSTALL_FAILED_CONFLICT"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> return "INSTALL_FAILED_INCOMPATIBLE"
        PackageInstaller.STATUS_FAILURE_INVALID -> return "INSTALL_FAILED_INVALID"
        PackageInstaller.STATUS_FAILURE_STORAGE -> return "INSTALL_FAILED_STORAGE"
        else -> return "INSTALL_FAILED (" + status + ")"
    }
}

internal fun AppUpdater.getCachedDownloadUrl(c: Context?): String? {
    return prefs(c!!)!!.getString(KEY_LATEST_URL, GITHUB_FALLBACK_APK)
}

internal fun AppUpdater.isValidDownloadedApk(
    c: Context?,
    apkFile: File?,
    expectedVersion: String?,
): Boolean {
    if (c == null || apkFile == null || !apkFile.exists() || apkFile.length() < 100000) {
        return false
    }
    try {
        val pi = c.getPackageManager()!!.getPackageArchiveInfo(apkFile.getAbsolutePath(), 0)
        if (pi == null || c.getPackageName() != pi.packageName) {
            return false
        }
        if (expectedVersion != null && !expectedVersion.isEmpty() && pi.versionName != null) {
            return cleanVersion(expectedVersion) == cleanVersion(pi.versionName)
        }
        return true
    } catch (t: Throwable) {
        return false
    }
}

internal fun AppUpdater.formatAdbFailureMessage(c: Context?, fail: LocalAdb.AdbInstallResult?): String? {
    if (fail == null) return ""
    if (LocalAdb.AdbInstallResult.CODE_PORT_CLOSED == fail.code) {
        return I18n.resourceString(c, R.string.update_adb_fail_port_closed)
    }
    if (LocalAdb.AdbInstallResult.CODE_AUTH_REQUIRED == fail.code) {
        return I18n.resourceString(c, R.string.update_adb_fail_auth_required)
    }
    if (LocalAdb.AdbInstallResult.CODE_WIFI_UNAVAILABLE == fail.code) {
        return I18n.resourceString(c, R.string.update_adb_fail_wifi_unavailable)
    }
    if (LocalAdb.AdbInstallResult.CODE_BLOCKED == fail.code) {
        return I18n.resourceString(
            c,
            R.string.update_adb_fail_blocked,
            if (fail.detail!!.isEmpty()) "INSTALL_FAILED_USER_RESTRICTED" else fail.detail,
        )
    }
    return I18n.resourceString(
        c,
        R.string.update_adb_fail_generic,
        if (fail.detail!!.isEmpty()) "ADB error" else fail.detail,
    )
}
