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
import com.techgenius.tvoslauncher.AppUpdater.InstallStatusReceiver
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.UpdateFileProvider
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.installApkViaAdbDetailed
import com.techgenius.tvoslauncher.adb.isAdbPortCurrentlyOpen
import com.techgenius.tvoslauncher.adb.isAdbSettingEnabled
import com.techgenius.tvoslauncher.adb.isPaired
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

internal fun AppUpdater.downloadAndInstall(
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

internal fun AppUpdater.canRequestPackageInstallsSafe(c: Context?): Boolean {
    if (c == null) return false
    if (Build.VERSION.SDK_INT < 26) return true
    try {
        return c.getPackageManager()!!.canRequestPackageInstalls()
    } catch (ignored: Throwable) {
        return true
    }
}

internal fun AppUpdater.startManualInstallFallback(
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

internal fun AppUpdater.showManualInstallDialog(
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

/**
 * Primary manual installer: launches the TV's system PackageInstallerActivity via a read-only
 * [UpdateFileProvider] content:// URI directly from the foreground Activity (never blocked by
 * Android 10–14 Background Activity Launch restrictions). Automatically falls back to
 * [.launchPackageInstallerSessionAsync] if no Activity can handle the intent.
 */
internal fun AppUpdater.launchSystemInstallerIntent(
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
internal fun AppUpdater.launchPackageInstallerSessionAsync(activity: Activity?, apkFile: File?) {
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
