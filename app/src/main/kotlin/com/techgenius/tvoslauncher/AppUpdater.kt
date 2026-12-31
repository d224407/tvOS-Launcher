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

    private val PREF_NAME = "updates"
    private val KEY_AUTO_UPDATE = "auto_update"
    private val KEY_LATEST_VER = "latest_version"
    private val KEY_LATEST_URL = "latest_apk_url"
    private val KEY_LATEST_CHANGELOG = "latest_changelog"
    private val KEY_LAST_CHECK = "last_check_ms"
    private val KEY_INCOMPATIBLE_VER = "incompatible_sig_version"

    private val ACTION_INSTALL_STATUS = "com.techgenius.tvoslauncher.ACTION_INSTALL_STATUS"

    private val MAIN = Handler(Looper.getMainLooper())
    @Volatile
    var isChecking = false
        private set

    @Volatile
    var isDownloading = false
        private set

    @Volatile
    private var activeUpdateDialogRef: java.lang.ref.WeakReference<android.app.Dialog?>? = null
    @Volatile
    private var activeManualDialogRef: java.lang.ref.WeakReference<android.app.Dialog?>? = null
    @Volatile
    private var activeManualStatusTvRef: java.lang.ref.WeakReference<android.widget.TextView?>? =
        null
    @Volatile private var activeInstallerActivityRef: java.lang.ref.WeakReference<Activity?>? = null
    @Volatile private var activePendingApkFile: File? = null
    @Volatile private var sessionFallbackTriggered = false

    fun interface CheckCallback {
        fun onResult(
            success: Boolean,
            latestVersion: String?,
            downloadUrl: String?,
            updateAvailable: Boolean,
            errorMsg: String?,
        )
    }

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun isAutoUpdateEnabled(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean(KEY_AUTO_UPDATE, true)
    }

    fun setAutoUpdateEnabled(c: Context?, enabled: Boolean) {
        prefs(c!!)!!.edit()!!.putBoolean(KEY_AUTO_UPDATE, enabled)!!.apply()
    }

    fun getCurrentVersion(c: Context?): String {
        if (c == null) return "2.3.0"
        try {
            val pi = c.getPackageManager()!!.getPackageInfo(c.getPackageName(), 0)
            if (pi != null && pi.versionName != null && !pi.versionName!!.isEmpty()) {
                return pi.versionName!!
            }
        } catch (ignored: Throwable) {}

        return "2.3.0"
    }

    fun getCachedLatestVersion(c: Context?): String? {
        return prefs(c!!)!!.getString(KEY_LATEST_VER, "")
    }

    fun getCachedDownloadUrl(c: Context?): String? {
        return prefs(c!!)!!.getString(KEY_LATEST_URL, GITHUB_FALLBACK_APK)
    }

    fun getCachedChangelog(c: Context?): String? {
        return prefs(c!!)!!.getString(KEY_LATEST_CHANGELOG, "")
    }

    fun cleanVersion(v: String?): String {
        if (v == null) return ""
        var s: String? = v.trim({ it <= ' ' })
        while (s!!.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1).trim({ it <= ' ' })
        }
        return s
    }

    /** Returns true if remoteVer is strictly newer than currentVer (e.g. "2.0.4" > "2.0.3"). */
    fun isNewerVersion(currentVer: String?, remoteVer: String?): Boolean {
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

    /** Queries GitHub Releases API for the latest release version and APK download URL. */
    fun checkForUpdates(c: Context?, cb: CheckCallback?) {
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
                                val name = asset.optString("name", "").toLowerCase()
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

    fun getUpdatesFolder(c: Context?): File {
        val primary = File("/storage/emulated/0/Download/tvOSLauncherUpdates")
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
                val sub = File(dl, "tvOSLauncherUpdates")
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
                val sub = File(extCache, "tvOSLauncherUpdates")
                if (!sub.exists()) sub.mkdirs()
                if (sub.exists() && sub.isDirectory() && sub.canWrite()) {
                    return sub
                }
            }
        } catch (ignored: Throwable) {}

        val fallback = File(c!!.getCacheDir(), "tvOSLauncherUpdates")
        if (!fallback.exists()) fallback.mkdirs()
        return fallback
    }

    /**
     * Called on MainActivity startup (first opening after update): checks the installed version and
     * clears `/storage/emulated/0/Download/tvOSLauncherUpdates` if the app was updated or if any
     * downloaded APK is for the current or an older version, leaving zero leftovers.
     */
    fun cleanupUpdatesFolderOnStartup(c: Context?) {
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
                                File("/storage/emulated/0/Download/tvOSLauncherUpdates"),
                                File("/sdcard/Download/tvOSLauncherUpdates"),
                                if (extCache != null) File(extCache, "tvOSLauncherUpdates")
                                else null,
                                File(appCtx.getCacheDir(), "tvOSLauncherUpdates"),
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
                                        name.startsWith("tvOS-Launcher-v") &&
                                        name.endsWith(".apk")
                                ) {
                                    val fileVer =
                                        cleanVersion(
                                            name.substring(
                                                "tvOS-Launcher-v".length,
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
                            File(appCtx.getCacheDir(), "tvos-update.apk").delete()
                        } catch (ignored: Throwable) {}

                        if (extCache != null) {
                            try {
                                File(extCache, "tvos-update.apk").delete()
                            } catch (ignored: Throwable) {}
                        }
                        try {
                            File("/storage/emulated/0/Download/tvos-update.apk").delete()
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

    private fun isValidDownloadedApk(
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

    /**
     * Called on MainActivity startup / network online: if Automatic Updates is ON, checks GitHub in
     * the background and shows the Update Available popup (with Changelog & Install buttons) when a
     * newer release is found.
     */
    fun checkAutoUpdateIfNeeded(activity: Activity?) {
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

    /** Shows interactive update check / prompt from Settings -> Updates. */
    fun manualCheckAndPrompt(activity: Activity?, onUiRefresh: Runnable?) {
        if (activity == null || activity.isFinishing()) return
        if (isChecking || isDownloading) return
        if (onUiRefresh != null) onUiRefresh.run()
        checkForUpdates(
            activity,
            { success, latestVersion, downloadUrl, updateAvailable, errorMsg ->
                if (onUiRefresh != null) onUiRefresh.run()
                if (activity.isFinishing()) return@checkForUpdates
                if (!success) {
                    Toast.makeText(
                            activity,
                            I18n.resourceString(
                                activity,
                                R.string.text_could_not_check_for_updates,
                            ),
                            Toast.LENGTH_SHORT,
                        )!!
                        .show()
                    return@checkForUpdates
                }
                val cur = getCurrentVersion(activity)
                if (updateAvailable) {
                    showUpdateAvailableDialog(
                        activity,
                        latestVersion,
                        downloadUrl,
                        getCachedChangelog(activity),
                        onUiRefresh,
                    )
                } else {
                    Toast.makeText(
                            activity,
                            I18n.resourceString(activity, R.string.message_update_current, cur),
                            Toast.LENGTH_SHORT,
                        )!!
                        .show()
                }
            },
        )
    }

    /**
     * Shows the Update Available popup with 2 buttons:
     * 1) Show Changelog (opens the GitHub Release changelog)
     * 2) Install (selected/focused by default: auto-updates via ADB if ADB is active, or launches
     *    system PackageInstaller if ADB is off)
     */
    fun showUpdateAvailableDialog(
        activity: Activity?,
        latestVersion: String?,
        downloadUrl: String?,
        changelog: String?,
        onUiRefresh: Runnable?,
    ) {
        if (activity == null || activity.isFinishing()) return
        try {
            if (activeUpdateDialogRef != null) {
                val prev = activeUpdateDialogRef!!.get()
                if (prev != null && prev.isShowing()) {
                    prev.dismiss()
                }
            }
        } catch (ignored: Throwable) {}

        val cur = getCurrentVersion(activity)
        val adbMode = LocalAdb.getAdbMode(activity)
        val adbOn =
            if ((adbMode == LocalAdb.ADB_MODE_PERSISTENT || adbMode == LocalAdb.ADB_MODE_WIFI))
                (LocalAdb.isPaired(activity) ||
                    LocalAdb.portReachable ||
                    LocalAdb.isAdbSettingEnabled(activity))
            else (LocalAdb.isPaired(activity) && LocalAdb.portReachable)

        val dlg = android.app.Dialog(activity)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        if (dlg.getWindow() != null) {
            dlg.getWindow()!!.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
        }

        val d = activity.getResources()!!.getDisplayMetrics()!!.density
        val card = android.widget.LinearLayout(activity)
        card.setOrientation(android.widget.LinearLayout.VERTICAL)
        val padH = Math.round(28 * d)
        val padV = Math.round(24 * d)
        card.setPaddingRelative(padH, padV, padH, padV)
        val cardBg = android.graphics.drawable.GradientDrawable()
        cardBg.setColor(-0xde7e5de)
        cardBg.setCornerRadius(22f * d)
        cardBg.setStroke(Math.max(1, Math.round(1.2f * d)), 0x38FFFFFF)
        card.setBackground(cardBg)

        val titleTv = android.widget.TextView(activity)
        titleTv.setText(
            I18n.resourceString(activity, R.string.text_update_available) + " — v" + latestVersion
        )
        titleTv.setTextColor(-0x1)
        titleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
        titleTv.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        )
        card.addView(titleTv)

        val msgTv = android.widget.TextView(activity)
        val modeNote =
            if (adbOn)
                I18n.resourceString(
                    activity,
                    R.string.text_adb_is_active_selecting_install_will_dow,
                )
            else
                I18n.resourceString(activity, R.string.text_adb_is_turned_off_secure_mode_selecting)
        msgTv.setText(
            I18n.resourceString(
                activity,
                R.string.message_update_available_details,
                cur,
                latestVersion,
                modeNote,
            )
        )
        msgTv.setTextColor(-0x33000001)
        msgTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        msgTv.setTypeface(
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        )
        msgTv.setLineSpacing(0f, 1.18f)
        val msgLp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        msgLp.topMargin = Math.round(12 * d)
        msgLp.bottomMargin = Math.round(22 * d)
        card.addView(msgTv, msgLp)

        val btnRow = android.widget.LinearLayout(activity)
        btnRow.setOrientation(android.widget.LinearLayout.HORIZONTAL)
        btnRow.setGravity(android.view.Gravity.END)

        // Button 1: Show Changelog
        val changelogBtn =
            createDialogActionButton(
                activity,
                I18n.resourceString(activity, R.string.text_show_changelog),
                false,
                {
                    dlg.dismiss()
                    showChangelogDialog(
                        activity,
                        latestVersion,
                        downloadUrl,
                        changelog,
                        onUiRefresh,
                    )
                },
            )
        val b1Lp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        b1Lp.setMarginEnd(Math.round(12 * d))
        btnRow.addView(changelogBtn, b1Lp)

        // Button 2: Install (Default Selected / Focused)
        val installBtn =
            createDialogActionButton(
                activity,
                I18n.resourceString(activity, R.string.text_install),
                true,
                {
                    dlg.dismiss()
                    downloadAndInstall(activity, downloadUrl, latestVersion, false, onUiRefresh)
                },
            )
        btnRow.addView(installBtn)

        card.addView(
            btnRow,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val wrapper = android.widget.FrameLayout(activity)
        val cardLp =
            android.widget.FrameLayout.LayoutParams(
                Math.round(520 * d),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        cardLp.gravity = android.view.Gravity.CENTER
        wrapper.addView(card, cardLp)

        dlg.setContentView(wrapper)
        activeUpdateDialogRef = java.lang.ref.WeakReference<Dialog?>(dlg)
        dlg.show()

        // Keep Install button selected by default
        installBtn.post(Runnable({ installBtn.requestFocus() }))
    }

    private fun showChangelogDialog(
        activity: Activity?,
        latestVersion: String?,
        downloadUrl: String?,
        changelog: String?,
        onUiRefresh: Runnable?,
    ) {
        if (activity == null || activity.isFinishing()) return

        val dlg = android.app.Dialog(activity)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        if (dlg.getWindow() != null) {
            dlg.getWindow()!!.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
        }

        val d = activity.getResources()!!.getDisplayMetrics()!!.density
        val card = android.widget.LinearLayout(activity)
        card.setOrientation(android.widget.LinearLayout.VERTICAL)
        val padH = Math.round(26 * d)
        val padV = Math.round(22 * d)
        card.setPaddingRelative(padH, padV, padH, padV)
        val cardBg = android.graphics.drawable.GradientDrawable()
        cardBg.setColor(-0xde7e5de)
        cardBg.setCornerRadius(22f * d)
        cardBg.setStroke(Math.max(1, Math.round(1.2f * d)), 0x38FFFFFF)
        card.setBackground(cardBg)

        val titleTv = android.widget.TextView(activity)
        titleTv.setText(
            I18n.resourceString(activity, R.string.message_update_changelog, latestVersion)
        )
        titleTv.setTextColor(-0x1)
        titleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19f)
        titleTv.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        )
        card.addView(titleTv)

        val scroll = android.widget.ScrollView(activity)
        scroll.setFocusable(true)
        val bodyTv = android.widget.TextView(activity)
        val bodyText =
            if ((changelog != null && !changelog.trim({ it <= ' ' }).isEmpty()))
                changelog.trim({ it <= ' ' })
            else
                I18n.resourceString(
                    activity,
                    R.string.text_no_changelog_text_provided_for_this_rele,
                )
        bodyTv.setText(bodyText)
        bodyTv.setTextColor(-0x22000001)
        bodyTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        bodyTv.setTypeface(
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        )
        bodyTv.setLineSpacing(0f, 1.18f)
        val sPad = Math.round(12 * d)
        bodyTv.setPaddingRelative(sPad, sPad, sPad, sPad)
        scroll.addView(bodyTv)

        val scrollBg = android.graphics.drawable.GradientDrawable()
        scrollBg.setColor(0x18FFFFFF)
        scrollBg.setCornerRadius(12f * d)
        scroll.setBackground(scrollBg)

        val scrollLp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(280 * d),
            )
        scrollLp.topMargin = Math.round(12 * d)
        scrollLp.bottomMargin = Math.round(18 * d)
        card.addView(scroll, scrollLp)

        val btnRow = android.widget.LinearLayout(activity)
        btnRow.setOrientation(android.widget.LinearLayout.HORIZONTAL)
        btnRow.setGravity(android.view.Gravity.END)

        val backBtn =
            createDialogActionButton(
                activity,
                I18n.resourceString(activity, R.string.text_back),
                false,
                {
                    dlg.dismiss()
                    showUpdateAvailableDialog(
                        activity,
                        latestVersion,
                        downloadUrl,
                        changelog,
                        onUiRefresh,
                    )
                },
            )
        val backLp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        backLp.setMarginEnd(Math.round(12 * d))
        btnRow.addView(backBtn, backLp)

        val installBtn =
            createDialogActionButton(
                activity,
                I18n.resourceString(activity, R.string.text_install),
                true,
                {
                    dlg.dismiss()
                    downloadAndInstall(activity, downloadUrl, latestVersion, false, onUiRefresh)
                },
            )
        btnRow.addView(installBtn)

        card.addView(
            btnRow,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val wrapper = android.widget.FrameLayout(activity)
        val screenW = activity.getResources()!!.getDisplayMetrics()!!.widthPixels
        val cardW =
            Math.min(
                Math.round(640 * d),
                Math.max(Math.round(480 * d), screenW - Math.round(64 * d)),
            )
        val cardLp =
            android.widget.FrameLayout.LayoutParams(
                cardW,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        cardLp.gravity = android.view.Gravity.CENTER
        wrapper.addView(card, cardLp)

        dlg.setContentView(wrapper)
        dlg.show()
        installBtn.post(Runnable({ installBtn.requestFocus() }))
    }

    private fun createDialogActionButton(
        c: Context,
        label: String?,
        primary: Boolean,
        onClick: Runnable?,
    ): android.widget.TextView {
        val d = c.getResources()!!.getDisplayMetrics()!!.density
        val btn = android.widget.TextView(c)
        btn.setText(label)
        btn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        btn.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        )
        btn.setGravity(android.view.Gravity.CENTER)
        btn.setPaddingRelative(
            Math.round(22 * d),
            Math.round(11 * d),
            Math.round(22 * d),
            Math.round(11 * d),
        )
        btn.setFocusable(true)
        btn.setClickable(true)

        val applyStyle = Runnable {
            val f = btn.isFocused()
            val bg = android.graphics.drawable.GradientDrawable()
            bg.setCornerRadius(12f * d)
            if (f) {
                bg.setColor(-0x1)
                btn.setTextColor(-0xeeece6)
            } else if (primary) {
                bg.setColor(0x38FFFFFF)
                bg.setStroke(Math.max(1, Math.round(1f * d)), 0x55FFFFFF)
                btn.setTextColor(-0x1)
            } else {
                bg.setColor(0x1FFFFFFF)
                bg.setStroke(Math.max(1, Math.round(1f * d)), 0x33FFFFFF)
                btn.setTextColor(-0x22000001)
            }
            btn.setBackground(bg)
            btn.animate()!!
                .scaleX(if (f) 1.05f else 1f)
                .scaleY(if (f) 1.05f else 1f)
                .setDuration(120)
                .start()
        }
        applyStyle.run()
        btn.setOnFocusChangeListener({ v, hasFocus -> applyStyle.run() })
        btn.setOnClickListener({ v -> if (onClick != null) onClick.run() })
        return btn
    }

    fun downloadAndInstall(
        activity: Activity?,
        apkUrl: String?,
        version: String?,
        autoSilent: Boolean,
        onUiRefresh: Runnable?,
    ) {
        if (activity == null || isDownloading) return
        isDownloading = true
        if (onUiRefresh != null) MAIN.post(onUiRefresh)
        val appCtx = activity.getApplicationContext()
        val cleanVer = cleanVersion(version)

        Thread(
                {
                    var conn: HttpURLConnection? = null
                    val updatesDir = getUpdatesFolder(appCtx)
                    val targetName =
                        "tvOS-Launcher-v" +
                            (if (cleanVer.isEmpty()) "latest" else cleanVer) +
                            ".apk"
                    val apkFile = File(updatesDir, targetName)
                    try {
                        // Remove any other leftover APK files in tvOSLauncherUpdates that don't
                        // match targetName
                        val existingFiles = updatesDir.listFiles()
                        if (existingFiles != null) {
                            for (f in existingFiles) {
                                if (f != null && f.isFile() && targetName != f.getName()) {
                                    try {
                                        f.delete()
                                    } catch (ignored: Throwable) {}
                                }
                            }
                        }

                        // If the update APK for this version was already downloaded and is valid,
                        // reuse it without re-downloading!
                        val alreadyDownloaded = isValidDownloadedApk(appCtx, apkFile, cleanVer)
                        if (!alreadyDownloaded) {
                            if (apkFile.exists()) {
                                try {
                                    apkFile.delete()
                                } catch (ignored: Throwable) {}
                            }
                            MAIN.post({
                                Toast.makeText(
                                        appCtx,
                                        I18n.resourceString(
                                            appCtx,
                                            R.string.message_update_downloading,
                                            version,
                                        ),
                                        Toast.LENGTH_SHORT,
                                    )!!
                                    .show()
                            })

                            val partFile = File(updatesDir, targetName + ".part")
                            if (partFile.exists()) {
                                try {
                                    partFile.delete()
                                } catch (ignored: Throwable) {}
                            }

                            var currentUrl: String? =
                                if ((apkUrl != null && !apkUrl.isEmpty())) apkUrl
                                else GITHUB_FALLBACK_APK
                            for (redirects in 0..5) {
                                conn = URL(currentUrl).openConnection() as HttpURLConnection?
                                conn!!.setInstanceFollowRedirects(true)
                                conn.setConnectTimeout(15000)
                                conn.setReadTimeout(30000)
                                conn.setRequestProperty("User-Agent", "tvOS-Launcher-Updater")
                                val status = conn.getResponseCode()
                                if (
                                    (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                                        status == HttpURLConnection.HTTP_MOVED_PERM ||
                                        status == HttpURLConnection.HTTP_SEE_OTHER ||
                                        status == 307 ||
                                        status == 308)
                                ) {
                                    val loc = conn.getHeaderField("Location")
                                    conn.disconnect()
                                    if (loc == null || loc.isEmpty()) break
                                    currentUrl = loc
                                    continue
                                }
                                break
                            }
                            if (conn == null || conn.getResponseCode() != 200) {
                                throw Exception("Download failed")
                            }
                            conn
                                .getInputStream()!!
                                .use({ `in` ->
                                    FileOutputStream(partFile)
                                        .use({ fos ->
                                            val buf = ByteArray(32768)
                                            var r: Int
                                            while (`in`.read(buf).also { r = it } > 0) {
                                                fos.write(buf, 0, r)
                                            }
                                            fos.flush()
                                        })
                                })
                            if (!partFile.exists() || partFile.length() < 10000) {
                                try {
                                    partFile.delete()
                                } catch (ignored: Throwable) {}

                                throw Exception("Downloaded APK invalid")
                            }
                            if (!partFile.renameTo(apkFile)) {
                                copyFile(partFile, apkFile)
                                try {
                                    partFile.delete()
                                } catch (ignored: Throwable) {}
                            }
                        }

                        if (!apkFile.exists() || apkFile.length() < 10000) {
                            throw Exception("Downloaded APK invalid")
                        }
                        // Make readable for shell/system installer if needed
                        try {
                            updatesDir.setExecutable(true, false)
                            updatesDir.setReadable(true, false)
                            apkFile.setReadable(true, false)
                        } catch (ignored: Throwable) {}

                        // Verify package signature compatibility before attempting to install
                        if (!isSignatureCompatible(appCtx, apkFile)) {
                            isDownloading = false
                            try {
                                if (apkFile.exists()) apkFile.delete()
                            } catch (ignored: Throwable) {}

                            prefs(appCtx!!)!!
                                .edit()!!
                                .putString(KEY_INCOMPATIBLE_VER, version)!!
                                .apply()
                            if (onUiRefresh != null) MAIN.post(onUiRefresh)
                            MAIN.post({
                                if (activity != null && !activity.isFinishing()) {
                                    AlertDialog.Builder(
                                            activity,
                                            android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                        )
                                        .setTitle(
                                            I18n.resourceString(
                                                activity,
                                                R.string.text_update_signature_mismatch,
                                            )
                                        )!!
                                        .setMessage(
                                            I18n.resourceString(
                                                activity,
                                                R.string.message_update_signature_mismatch,
                                                version,
                                            )
                                        )!!
                                        .setPositiveButton(
                                            I18n.resourceString(activity, R.string.text_ok),
                                            null,
                                        )!!
                                        .show()
                                } else {
                                    Toast.makeText(
                                            appCtx,
                                            I18n.resourceString(
                                                appCtx,
                                                R.string
                                                    .text_update_signature_mismatch_cannot_update,
                                            ),
                                            Toast.LENGTH_LONG,
                                        )!!
                                        .show()
                                }
                            })
                            return@Thread
                        }
                        prefs(appCtx!!)!!.edit()!!.remove(KEY_INCOMPATIBLE_VER)!!.apply()

                        // 1. If Persistent ADB Mode or ADB WiFi Mode is selected (or classic ADB is
                        // paired & open), install automatically via LocalAdb
                        val adbMode = LocalAdb.getAdbMode(appCtx)
                        val adbPaired = LocalAdb.isPaired(appCtx)
                        var useAdbInstall = false
                        if (
                            adbMode == LocalAdb.ADB_MODE_PERSISTENT ||
                                adbMode == LocalAdb.ADB_MODE_WIFI
                        ) {
                            useAdbInstall = adbPaired || LocalAdb.isAdbSettingEnabled(appCtx)
                        } else if (adbPaired) {
                            useAdbInstall = LocalAdb.isAdbPortCurrentlyOpen(appCtx)
                        }

                        var adbFailure: LocalAdb.AdbInstallResult? = null
                        if (useAdbInstall) {
                            MAIN.post({
                                Toast.makeText(
                                        appCtx,
                                        I18n.resourceString(
                                            appCtx,
                                            R.string.message_update_installing_adb,
                                            version,
                                        ),
                                        Toast.LENGTH_LONG,
                                    )!!
                                    .show()
                            })
                            val adbRes = LocalAdb.installApkViaAdbDetailed(appCtx, apkFile)
                            if (adbRes.success) {
                                isDownloading = false
                                if (onUiRefresh != null) MAIN.post(onUiRefresh)
                                return@Thread
                            }
                            adbFailure = adbRes
                        }

                        // 2. If ADB is disabled (Secure Mode) or ADB install failed, launch the
                        // manual install fallback flow
                        isDownloading = false
                        if (onUiRefresh != null) MAIN.post(onUiRefresh)
                        val finalAdbFailure = adbFailure
                        val displayVer = if (cleanVer.isEmpty()) version else cleanVer
                        MAIN.post({
                            startManualInstallFallback(
                                activity,
                                apkFile,
                                displayVer,
                                finalAdbFailure,
                            )
                        })
                    } catch (t: Throwable) {
                        isDownloading = false
                        if (onUiRefresh != null) MAIN.post(onUiRefresh)
                        MAIN.post({
                            Toast.makeText(
                                    appCtx,
                                    I18n.resourceString(
                                        appCtx,
                                        R.string.text_update_download_failed,
                                    ),
                                    Toast.LENGTH_SHORT,
                                )!!
                                .show()
                        })
                    } finally {
                        if (conn != null) conn.disconnect()
                    }
                },
                "github-apk-download",
            )
            .start()
    }

    @Throws(Exception::class)
    private fun copyFile(src: File?, dst: File?) {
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

    private fun canRequestPackageInstallsSafe(c: Context?): Boolean {
        if (c == null) return false
        if (Build.VERSION.SDK_INT < 26) return true
        try {
            return c.getPackageManager()!!.canRequestPackageInstalls()
        } catch (ignored: Throwable) {
            return true
        }
    }

    private fun formatFriendlyApkPath(apkFile: File?): String {
        if (apkFile == null) return ""
        val p = apkFile.getAbsolutePath()
        val extPrefix = "/storage/emulated/0/"
        if (p.startsWith(extPrefix)) {
            return p.substring(extPrefix.length)
        }
        return p
    }

    private fun formatAdbFailureMessage(c: Context?, fail: LocalAdb.AdbInstallResult?): String? {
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

    private fun startManualInstallFallback(
        activity: Activity?,
        apkFile: File?,
        version: String?,
        adbFailure: LocalAdb.AdbInstallResult?,
    ) {
        var host = activity
        if (host == null || host.isFinishing() || host.isDestroyed()) {
            val fallbackAct = MainActivity.activeInstance
            if (fallbackAct != null && !fallbackAct.isFinishing() && !fallbackAct.isDestroyed()) {
                host = fallbackAct
            }
        }
        if (host == null || host.isFinishing() || apkFile == null || !apkFile.exists()) return
        val targetActivity = host
        activeInstallerActivityRef = java.lang.ref.WeakReference<Activity?>(targetActivity)
        activePendingApkFile = apkFile
        sessionFallbackTriggered = false

        val canInstall = canRequestPackageInstallsSafe(targetActivity)
        showManualInstallDialog(targetActivity, apkFile, version, adbFailure, canInstall)

        if (canInstall) {
            if (adbFailure != null) {
                Toast.makeText(
                        targetActivity,
                        I18n.resourceString(
                            targetActivity,
                            R.string.text_adb_install_failed_opening_package_insta,
                        ),
                        Toast.LENGTH_SHORT,
                    )!!
                    .show()
            }
            // Auto-launch the system installer on top of the fallback dialog so zero extra clicks
            // are needed
            // when the TV's installer works normally, while keeping the dialog underneath if it
            // cancels or fails.
            MAIN.postDelayed(
                {
                    if (!targetActivity.isFinishing() && apkFile.exists()) {
                        launchSystemInstallerIntent(targetActivity, apkFile, true)
                    }
                },
                220L,
            )
        }
    }

    private fun showManualInstallDialog(
        activity: Activity?,
        apkFile: File?,
        version: String?,
        adbFailure: LocalAdb.AdbInstallResult?,
        initialCanInstall: Boolean,
    ) {
        if (activity == null || activity.isFinishing()) return
        try {
            if (activeManualDialogRef != null) {
                val prev = activeManualDialogRef!!.get()
                if (prev != null && prev.isShowing()) {
                    prev.dismiss()
                }
            }
        } catch (ignored: Throwable) {}

        val dlg = android.app.Dialog(activity)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        if (dlg.getWindow() != null) {
            dlg.getWindow()!!.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            )
        }

        val d = activity.getResources()!!.getDisplayMetrics()!!.density
        val card = android.widget.LinearLayout(activity)
        card.setOrientation(android.widget.LinearLayout.VERTICAL)
        val padH = Math.round(28 * d)
        val padV = Math.round(24 * d)
        card.setPaddingRelative(padH, padV, padH, padV)
        val cardBg = android.graphics.drawable.GradientDrawable()
        cardBg.setColor(-0xde7e5de)
        cardBg.setCornerRadius(22f * d)
        cardBg.setStroke(Math.max(1, Math.round(1.2f * d)), 0x38FFFFFF)
        card.setBackground(cardBg)

        val titleTv = android.widget.TextView(activity)
        titleTv.setText(
            if (adbFailure != null)
                I18n.resourceString(activity, R.string.update_adb_failed_title, version)
            else I18n.resourceString(activity, R.string.update_manual_title, version)
        )
        titleTv.setTextColor(-0x1)
        titleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
        titleTv.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
        )
        card.addView(titleTv)

        val msgTv = android.widget.TextView(activity)
        msgTv.setTextColor(-0x33000001)
        msgTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        msgTv.setTypeface(
            android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        )
        msgTv.setLineSpacing(0f, 1.2f)
        val msgLp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        msgLp.topMargin = Math.round(12 * d)
        msgLp.bottomMargin = Math.round(14 * d)
        card.addView(msgTv, msgLp)

        val statusTv = android.widget.TextView(activity)
        statusTv.setTextColor(-0x2e9a)
        statusTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        statusTv.setTypeface(
            android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        )
        statusTv.setLineSpacing(0f, 1.15f)
        statusTv.setVisibility(android.view.View.GONE)
        val statusLp =
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        statusLp.bottomMargin = Math.round(16 * d)
        card.addView(statusTv, statusLp)
        activeManualStatusTvRef = java.lang.ref.WeakReference<TextView?>(statusTv)

        val btnRow = android.widget.LinearLayout(activity)
        btnRow.setOrientation(android.widget.LinearLayout.HORIZONTAL)
        btnRow.setGravity(android.view.Gravity.END)
        card.addView(
            btnRow,
            android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val friendlyPath = formatFriendlyApkPath(apkFile)
        val lastCanInstall = booleanArrayOf(initialCanInstall)

        val refreshContent = Runnable {
            val canInst = canRequestPackageInstallsSafe(activity)
            val body = StringBuilder()
            if (adbFailure != null) {
                body.append(formatAdbFailureMessage(activity, adbFailure)).append("\n\n")
            }
            if (!canInst) {
                body
                    .append(I18n.resourceString(activity, R.string.update_manual_perm_needed))
                    .append("\n\n")
            }
            body
                .append(
                    I18n.resourceString(activity, R.string.update_manual_saved_apk, friendlyPath)
                )
                .append("\n\n")
                .append(I18n.resourceString(activity, R.string.update_manual_file_hint))
            msgTv.setText(body.toString())

            btnRow.removeAllViews()
            val focusTarget: android.widget.TextView?
            if (!canInst) {
                val closeBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.text_close),
                        false,
                        Runnable({ dlg.dismiss() }),
                    )
                val cLp =
                    android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                cLp.setMarginEnd(Math.round(10 * d))
                btnRow.addView(closeBtn, cLp)

                val tryBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.update_manual_btn_install),
                        false,
                        { launchSystemInstallerIntent(activity, apkFile, true) },
                    )
                val tLp =
                    android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                tLp.setMarginEnd(Math.round(10 * d))
                btnRow.addView(tryBtn, tLp)

                val allowBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.update_manual_btn_allow_unknown),
                        true,
                        { openUnknownAppsSettings(activity) },
                    )
                btnRow.addView(allowBtn)
                focusTarget = allowBtn
            } else {
                val closeBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.text_close),
                        false,
                        Runnable({ dlg.dismiss() }),
                    )
                val cLp =
                    android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                cLp.setMarginEnd(Math.round(10 * d))
                btnRow.addView(closeBtn, cLp)

                val altBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.update_manual_btn_alt_installer),
                        false,
                        {
                            sessionFallbackTriggered = false
                            launchPackageInstallerSessionAsync(activity, apkFile)
                        },
                    )
                val aLp =
                    android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                aLp.setMarginEnd(Math.round(10 * d))
                btnRow.addView(altBtn, aLp)

                val installBtn =
                    createDialogActionButton(
                        activity,
                        I18n.resourceString(activity, R.string.update_manual_btn_install),
                        true,
                        {
                            sessionFallbackTriggered = false
                            launchSystemInstallerIntent(activity, apkFile, true)
                        },
                    )
                btnRow.addView(installBtn)
                focusTarget = installBtn
            }
            focusTarget.post(Runnable({ focusTarget.requestFocus() }))
        }
        refreshContent.run()

        val wrapper = android.widget.FrameLayout(activity)
        val screenW = activity.getResources()!!.getDisplayMetrics()!!.widthPixels
        val cardW =
            Math.min(
                Math.round(640 * d),
                Math.max(Math.round(480 * d), screenW - Math.round(64 * d)),
            )
        val cardLp =
            android.widget.FrameLayout.LayoutParams(
                cardW,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        cardLp.gravity = android.view.Gravity.CENTER
        wrapper.addView(card, cardLp)

        dlg.setContentView(wrapper)
        activeManualDialogRef = java.lang.ref.WeakReference<Dialog?>(dlg)
        dlg.setOnShowListener({ di ->
            try {
                val decor = if (dlg.getWindow() != null) dlg.getWindow()!!.getDecorView() else null
                if (decor != null) {
                    decor
                        .getViewTreeObserver()!!
                        .addOnWindowFocusChangeListener({ hasFocus ->
                            if (!hasFocus || activity.isFinishing() || !dlg.isShowing())
                                return@addOnWindowFocusChangeListener
                            val nowCanInstall = canRequestPackageInstallsSafe(activity)
                            if (!lastCanInstall[0] && nowCanInstall) {
                                lastCanInstall[0] = true
                                refreshContent.run()
                                MAIN.postDelayed(
                                    {
                                        if (!activity.isFinishing() && apkFile!!.exists()) {
                                            launchSystemInstallerIntent(activity, apkFile, true)
                                        }
                                    },
                                    180L,
                                )
                            }
                        })
                }
            } catch (ignored: Throwable) {}
        })
        dlg.show()
    }

    private fun updateManualDialogStatus(c: Context?, errorDetail: String?) {
        if (c == null || errorDetail == null || errorDetail.trim({ it <= ' ' }).isEmpty()) return
        val text =
            I18n.resourceString(
                c,
                R.string.update_manual_installer_failed,
                errorDetail.trim({ it <= ' ' }),
            )
        MAIN.post({
            val tv = if (activeManualStatusTvRef != null) activeManualStatusTvRef!!.get() else null
            val dlg = if (activeManualDialogRef != null) activeManualDialogRef!!.get() else null
            if (tv != null && dlg != null && dlg.isShowing()) {
                tv.setText(text)
                tv.setVisibility(android.view.View.VISIBLE)
            } else {
                Toast.makeText(c.getApplicationContext(), text, Toast.LENGTH_LONG)!!.show()
            }
        })
    }

    private fun openUnknownAppsSettings(activity: Activity?) {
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

    /**
     * Primary manual installer: launches the TV's system PackageInstallerActivity via a read-only
     * [UpdateFileProvider] content:// URI directly from the foreground Activity (never blocked by
     * Android 10–14 Background Activity Launch restrictions). Automatically falls back to
     * [.launchPackageInstallerSessionAsync] if no Activity can handle the intent.
     */
    private fun launchSystemInstallerIntent(
        activity: Activity?,
        apkFile: File?,
        fallbackToSessionOnError: Boolean,
    ) {
        if (activity == null || activity.isFinishing() || apkFile == null || !apkFile.exists())
            return
        val contentUri = UpdateFileProvider.getUriForApk(apkFile)

        // 1. Standard ACTION_VIEW with content:// URI + APK MIME type
        try {
            val viewIntent = Intent(Intent.ACTION_VIEW)
            viewIntent.setDataAndType(contentUri, UpdateFileProvider.APK_MIME)
            viewIntent.setClipData(android.content.ClipData.newRawUri(null, contentUri))
            viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.startActivity(viewIntent)
            return
        } catch (t: Throwable) {
            android.util.Log.w(
                "tvOSLauncher",
                "ACTION_VIEW APK installer failed, trying ACTION_INSTALL_PACKAGE",
                t,
            )
        }

        // 2. ACTION_INSTALL_PACKAGE with content:// URI
        try {
            val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            installIntent.setData(contentUri)
            installIntent.setClipData(android.content.ClipData.newRawUri(null, contentUri))
            installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            installIntent.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            activity.startActivity(installIntent)
            return
        } catch (t: Throwable) {
            android.util.Log.w("tvOSLauncher", "ACTION_INSTALL_PACKAGE failed", t)
        }

        // 3. Android 6 (API 23) file:// fallback
        if (Build.VERSION.SDK_INT < 24) {
            try {
                val legacyIntent = Intent(Intent.ACTION_VIEW)
                legacyIntent.setDataAndType(Uri.fromFile(apkFile), UpdateFileProvider.APK_MIME)
                activity.startActivity(legacyIntent)
                return
            } catch (ignored: Throwable) {}
        }

        if (fallbackToSessionOnError) {
            sessionFallbackTriggered = true
            launchPackageInstallerSessionAsync(activity, apkFile)
        } else {
            updateManualDialogStatus(
                activity,
                I18n.resourceString(activity, R.string.text_could_not_start_installer),
            )
        }
    }

    /**
     * Secondary / alternate manual installer: streams the APK into an Android
     * [PackageInstaller.Session] on a background thread (never blocking UI) and commits it to
     * [InstallStatusReceiver], which launches the user confirmation prompt from the foreground
     * Activity to bypass Android 10–14 BAL limits.
     */
    private fun launchPackageInstallerSessionAsync(activity: Activity?, apkFile: File?) {
        if (activity == null || activity.isFinishing() || apkFile == null || !apkFile.exists())
            return
        if (Build.VERSION.SDK_INT >= 26 && !canRequestPackageInstallsSafe(activity)) {
            openUnknownAppsSettings(activity)
            return
        }
        activeInstallerActivityRef = java.lang.ref.WeakReference<Activity?>(activity)
        activePendingApkFile = apkFile
        val appCtx = activity.getApplicationContext()

        Thread(
                {
                    var session: PackageInstaller.Session? = null
                    var sessionId = -1
                    try {
                        val pi = appCtx!!.getPackageManager()!!.getPackageInstaller()
                        val params =
                            PackageInstaller.SessionParams(
                                PackageInstaller.SessionParams.MODE_FULL_INSTALL
                            )
                        params.setAppPackageName(appCtx.getPackageName())
                        if (Build.VERSION.SDK_INT >= 31) {
                            params.setRequireUserAction(
                                PackageInstaller.SessionParams.USER_ACTION_UNSPECIFIED
                            )
                        }
                        sessionId = pi.createSession(params)
                        session = pi.openSession(sessionId)
                        session
                            .openWrite("tvos-update.apk", 0, apkFile.length())
                            .use({ out ->
                                FileInputStream(apkFile)
                                    .use({ `in` ->
                                        val buf = ByteArray(32768)
                                        var r: Int
                                        while (`in`.read(buf).also { r = it } > 0) {
                                            out.write(buf, 0, r)
                                        }
                                        session.fsync(out)
                                    })
                            })
                        val callbackIntent = Intent(appCtx, InstallStatusReceiver::class.java)
                        callbackIntent.setAction(ACTION_INSTALL_STATUS)
                        var flags = PendingIntent.FLAG_UPDATE_CURRENT
                        if (Build.VERSION.SDK_INT >= 31) {
                            flags = flags or PendingIntent.FLAG_MUTABLE
                        }
                        val piCallback =
                            PendingIntent.getBroadcast(appCtx, sessionId, callbackIntent, flags)
                        session.commit(piCallback!!.getIntentSender())
                    } catch (t: Throwable) {
                        android.util.Log.w("tvOSLauncher", "PackageInstaller session failed", t)
                        if (session != null) {
                            try {
                                session.abandon()
                            } catch (ignored: Throwable) {}
                        }
                        val err =
                            if (t.message != null && !t.message!!.trim({ it <= ' ' }).isEmpty())
                                t.message!!.trim({ it <= ' ' })
                            else t.javaClass.getSimpleName()
                        updateManualDialogStatus(appCtx, err)
                        if (!sessionFallbackTriggered) {
                            sessionFallbackTriggered = true
                            MAIN.post({
                                if (!activity.isFinishing() && apkFile.exists()) {
                                    launchSystemInstallerIntent(activity, apkFile, false)
                                }
                            })
                        }
                    } finally {
                        if (session != null) {
                            try {
                                session.close()
                            } catch (ignored: Throwable) {}
                        }
                    }
                },
                "pkg-installer-session",
            )
            .start()
    }

    /**
     * Checks whether the downloaded APK has a signing certificate compatible with the installed
     * app. Android strictly forbids replacing an installed app with an APK signed with a different
     * key (INSTALL_FAILED_UPDATE_INCOMPATIBLE).
     */
    fun isSignatureCompatible(c: Context?, apk: File?): Boolean {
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

    private fun statusNameForCode(status: Int): String {
        when (status) {
            PackageInstaller.STATUS_FAILURE_BLOCKED -> return "INSTALL_FAILED_BLOCKED"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> return "INSTALL_FAILED_CONFLICT"
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> return "INSTALL_FAILED_INCOMPATIBLE"
            PackageInstaller.STATUS_FAILURE_INVALID -> return "INSTALL_FAILED_INVALID"
            PackageInstaller.STATUS_FAILURE_STORAGE -> return "INSTALL_FAILED_STORAGE"
            else -> return "INSTALL_FAILED (" + status + ")"
        }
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
