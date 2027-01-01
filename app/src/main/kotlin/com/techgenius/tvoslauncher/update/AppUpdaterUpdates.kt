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
import com.techgenius.tvoslauncher.AppUpdater.CheckCallback
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import org.json.JSONObject

internal fun AppUpdater.isAutoUpdateEnabled(c: Context?): Boolean {
    return prefs(c!!)!!.getBoolean(KEY_AUTO_UPDATE, true)
}

internal fun AppUpdater.setAutoUpdateEnabled(c: Context?, enabled: Boolean) {
    prefs(c!!)!!.edit()!!.putBoolean(KEY_AUTO_UPDATE, enabled)!!.apply()
}

/** Queries GitHub Releases API for the latest release version and APK download URL. */
internal fun AppUpdater.checkForUpdates(c: Context?, cb: CheckCallback?) {
    if (c == null) return
    val appCtx = c.getApplicationContext()
    isChecking = true
    Thread(
            {
                var conn: HttpURLConnection? = null
                try {
                    val url = URL(GITHUB_API_LATEST)
                    conn = url.openConnection() as HttpURLConnection?
                    conn!!.setRequestMethod("GET")
                    conn.setConnectTimeout(10000)
                    conn.setReadTimeout(10000)
                    conn.setRequestProperty("Accept", "application/vnd.github+json")
                    conn.setRequestProperty("User-Agent", "tvOS-Launcher-Updater")

                    val code = conn.getResponseCode()
                    if (code != 200) {
                        throw Exception("HTTP " + code)
                    }
                    val sb = StringBuilder()
                    BufferedReader(
                            InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                        )
                        .use({ br ->
                            var line: String?
                            while (br.readLine().also { line = it } != null) {
                                sb.append(line).append('\n')
                            }
                        })
                    val json = JSONObject(sb.toString())
                    var tag: String? = json.optString("tag_name", "").trim({ it <= ' ' })
                    if (tag!!.isEmpty()) {
                        tag = json.optString("name", "").trim({ it <= ' ' })
                    }
                    val cleanTag = cleanVersion(tag)
                    val changelog = json.optString("body", "").trim({ it <= ' ' })
                    var apkUrl: String? = GITHUB_FALLBACK_APK
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i)
                            if (asset == null) continue
                            val name = asset.optString("name", "").lowercase()
                            val dl = asset.optString("browser_download_url", "")
                            if (name.endsWith(".apk") && !dl.isEmpty()) {
                                apkUrl = dl
                                break
                            }
                        }
                    }
                    prefs(appCtx!!)!!
                        .edit()!!
                        .putString(KEY_LATEST_VER, cleanTag)!!
                        .putString(KEY_LATEST_URL, apkUrl)!!
                        .putString(KEY_LATEST_CHANGELOG, changelog)!!
                        .putLong(KEY_LAST_CHECK, System.currentTimeMillis())!!
                        .apply()
                    val finalVer = cleanTag
                    val finalUrl = apkUrl
                    val newer = isNewerVersion(getCurrentVersion(appCtx), cleanTag)
                    isChecking = false
                    if (cb != null) {
                        MAIN.post({ cb.onResult(true, finalVer, finalUrl, newer, null) })
                    }
                } catch (t: Throwable) {
                    isChecking = false
                    val err = if (t.message != null) t.message else "Network error"
                    if (cb != null) {
                        MAIN.post({
                            cb.onResult(
                                false,
                                getCachedLatestVersion(appCtx),
                                getCachedDownloadUrl(appCtx),
                                false,
                                err,
                            )
                        })
                    }
                } finally {
                    if (conn != null) conn.disconnect()
                }
            },
            "github-update-check",
        )
        .start()
}

/**
 * Called on MainActivity startup / network online: if Automatic Updates is ON, checks GitHub in
 * the background and shows the Update Available popup (with Changelog & Install buttons) when a
 * newer release is found.
 */
internal fun AppUpdater.checkAutoUpdateIfNeeded(activity: Activity?) {
    if (activity == null || activity.isFinishing()) return
    cleanupUpdatesFolderOnStartup(activity)
    if (!isAutoUpdateEnabled(activity)) return
    if (isChecking || isDownloading) return
    val last = prefs(activity)!!.getLong(KEY_LAST_CHECK, 0L)
    val now = System.currentTimeMillis()
    // Throttle automatic background checks to once every 15 minutes
    if (now - last < 15 * 60 * 1000L) return

    checkForUpdates(
        activity,
        { success, latestVersion, downloadUrl, updateAvailable, errorMsg ->
            if (success && updateAvailable && !activity.isFinishing()) {
                val incomp = prefs(activity)!!.getString(KEY_INCOMPATIBLE_VER, "")
                if (latestVersion != null && latestVersion == incomp) {
                    // Suppress automatic popup if this exact version was previously confirmed
                    // incompatible
                    return@checkForUpdates
                }
                showUpdateAvailableDialog(
                    activity,
                    latestVersion,
                    downloadUrl,
                    getCachedChangelog(activity),
                    null,
                )
            }
        },
    )
}
