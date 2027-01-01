package com.techgenius.tvoslauncher.settings

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.AppUpdater
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SettingsActivity.Companion.APPS
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.update.checkAutoUpdateIfNeeded
import com.techgenius.tvoslauncher.update.checkForUpdates
import com.techgenius.tvoslauncher.update.getCachedChangelog
import com.techgenius.tvoslauncher.update.getCachedLatestVersion
import com.techgenius.tvoslauncher.update.getCurrentVersion
import com.techgenius.tvoslauncher.update.isAutoUpdateEnabled
import com.techgenius.tvoslauncher.update.manualCheckAndPrompt
import com.techgenius.tvoslauncher.update.setAutoUpdateEnabled
import com.techgenius.tvoslauncher.update.showUpdateAvailableDialog
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.updateSidebarStyles() {
    for (entry in sideRowViews.entries) {
        entry.value!!.active = entry.key == currentSection
    }
}

internal fun SettingsActivity.updateSidebarTranslations() {
    screen!!.title = I18n.resourceString(this, R.string.text_home_settings_2f49b8)
    for (entry in sideRowViews.entries) {
        val label = sectionTitle(entry.key!!)
        entry.value!!.caption = label!!
        entry.value!!.setContentDescription(label)
    }
}

internal fun SettingsActivity.updateHintText(movableRow: Boolean) {
    if (screen == null) return
    if (liftedSceneId != null) {
        screen!!.hint =
            I18n.resourceString(
                this@updateHintText,
                R.string.text_up_and_down_to_move_ok_when_done,
            )
    } else if (!inRows) {
        screen!!.hint =
            I18n.resourceString(
                this@updateHintText,
                R.string.text_up_and_down_to_browse_ok_to_change_back,
            )
    } else if (APPS == currentSection && showingHiddenApps) {
        screen!!.hint =
            I18n.resourceString(
                this@updateHintText,
                R.string.text_ok_to_open_hold_ok_to_restore_back_to_go,
            )
    } else if (movableRow) {
        screen!!.hint =
            I18n.resourceString(
                this@updateHintText,
                R.string.text_ok_to_change_hold_ok_to_move_back_to_go,
            )
    } else {
        screen!!.hint =
            I18n.resourceString(
                this@updateHintText,
                R.string.text_ok_to_change_back_to_go_back,
            )
    }
}

internal fun SettingsActivity.pageUpdates() {
    section(I18n.resourceString(this@pageUpdates, R.string.text_updates_22906d))
    row(
        I18n.resourceString(this@pageUpdates, R.string.text_automatic_updates),
        {
            if (AppUpdater.isAutoUpdateEnabled(this))
                I18n.resourceString(this@pageUpdates, R.string.status_on)
            else I18n.resourceString(this@pageUpdates, R.string.status_off)
        },
        {
            val next = !AppUpdater.isAutoUpdateEnabled(this)
            AppUpdater.setAutoUpdateEnabled(this, next)
            refreshAll()
            showStatusMsg(
                if (next)
                    I18n.resourceString(
                        this@pageUpdates,
                        R.string.text_automatic_updates_enabled,
                    )
                else
                    I18n.resourceString(
                        this@pageUpdates,
                        R.string.text_automatic_updates_disabled,
                    )
            )
            if (next) {
                AppUpdater.checkAutoUpdateIfNeeded(this)
            }
        },
    )
    row(
        I18n.resourceString(this@pageUpdates, R.string.text_check_for_updates),
        { I18n.resourceString(this@pageUpdates, R.string.text_check_now) },
        { AppUpdater.manualCheckAndPrompt(this, Runnable({ this.refreshAll() })) },
    )

    section(I18n.resourceString(this@pageUpdates, R.string.text_version_info))
    infoRow(
        I18n.resourceString(this@pageUpdates, R.string.text_current_version),
        "v" + AppUpdater.getCurrentVersion(this),
        null,
    )
    infoRowDynamic(
        I18n.resourceString(this@pageUpdates, R.string.text_github_release_latest_version),
        {
            val latest = AppUpdater.getCachedLatestVersion(this)
            if (latest != null && !latest.isEmpty()) {
                return@infoRowDynamic "v" + latest
            }
            if (checkingLatestRelease)
                I18n.resourceString(this@pageUpdates, R.string.text_checking)
            else I18n.resourceString(this@pageUpdates, R.string.text_tap_check_for_updates)
        },
        null,
    )

    infoNote(
        I18n.resourceString(
            this@pageUpdates,
            R.string.text_checks_github_releases_techgenius1_tvos,
        )
    )

    if (!checkingLatestRelease) {
        checkingLatestRelease = true
        refreshAll()
        AppUpdater.checkForUpdates(
            this,
            { success, latestVersion, downloadUrl, updateAvailable, errorMsg ->
                checkingLatestRelease = false
                if (!isFinishing()) {
                    refreshAll()
                    if (success && updateAvailable) {
                        AppUpdater.showUpdateAvailableDialog(
                            this,
                            latestVersion,
                            downloadUrl,
                            AppUpdater.getCachedChangelog(this),
                            Runnable({ this.refreshAll() }),
                        )
                    }
                }
            },
        )
    }
}
