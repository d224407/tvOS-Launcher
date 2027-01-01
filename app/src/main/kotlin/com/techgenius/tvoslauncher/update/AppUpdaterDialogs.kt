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
import com.techgenius.tvoslauncher.adb.getAdbMode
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

/** Shows interactive update check / prompt from Settings -> Updates. */
internal fun AppUpdater.manualCheckAndPrompt(activity: Activity?, onUiRefresh: Runnable?) {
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
internal fun AppUpdater.showUpdateAvailableDialog(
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

internal fun AppUpdater.showChangelogDialog(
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

internal fun AppUpdater.createDialogActionButton(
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

internal fun AppUpdater.updateManualDialogStatus(c: Context?, errorDetail: String?) {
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
