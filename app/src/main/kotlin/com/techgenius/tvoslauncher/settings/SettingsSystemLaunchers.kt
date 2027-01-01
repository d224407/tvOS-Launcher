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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.dialog
import com.techgenius.tvoslauncher.clean.enablePackagesList
import com.techgenius.tvoslauncher.clean.executeDebloatPackages
import com.techgenius.tvoslauncher.clean.fetchInstalledPackages
import com.techgenius.tvoslauncher.clean.findModelBySlug
import com.techgenius.tvoslauncher.clean.getInstalledSystemLaunchers
import com.techgenius.tvoslauncher.clean.getSavedDisabledPackages
import com.techgenius.tvoslauncher.clean.getSelectedModelSlug
import com.techgenius.tvoslauncher.clean.toggleSinglePackage
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.byId
import com.techgenius.tvoslauncher.scene.cycleLockClockPos
import com.techgenius.tvoslauncher.scene.cycleLockIdleMinutes
import com.techgenius.tvoslauncher.scene.cycleStaySeconds
import com.techgenius.tvoslauncher.scene.getStaySeconds
import com.techgenius.tvoslauncher.scene.lockClockPosLabel
import com.techgenius.tvoslauncher.scene.lockIdleLabel
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.subMenuCytSystemLaunchers() {
    screen!!.heading =
        I18n.resourceString(
            this@subMenuCytSystemLaunchers,
            R.string.text_disable_system_launchers_13dcb9,
        )
    backSubMenuRow()

    if (!cytLaunchersSyncedAdb) {
        cytLaunchersSyncedAdb = true
        Thread(
                {
                    val enabled = HashSet<String?>()
                    val disabled = HashSet<String?>()
                    val installed = CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                    runOnUiThread({
                        cytCachedInstalledPkgs = installed
                        cytCachedEnabledPkgs = enabled
                        if (!isFinishing() && "cyt_launchers" == activeSubMenu) {
                            rebuildMainRows()
                        }
                    })
                },
                "cyt-sync-launchers",
            )
            .start()
    }

    val launchers =
        CleanYourTv.getInstalledSystemLaunchers(
            this,
            if (cytCachedInstalledPkgs.isEmpty()) null else cytCachedInstalledPkgs,
            if (cytCachedEnabledPkgs.isEmpty()) null else cytCachedEnabledPkgs,
        )
    if (launchers.isEmpty()) {
        infoNote(
            I18n.resourceString(
                this@subMenuCytSystemLaunchers,
                R.string.text_no_stock_android_tv_google_tv_oem_launch,
            )
        )
        return
    }

    section(I18n.resourceString(this@subMenuCytSystemLaunchers, R.string.text_one_tap_actions))
    twoLineRow(
        I18n.resourceString(
            this@subMenuCytSystemLaunchers,
            R.string.text_disable_all_stock_launchers_set_tvos_lau,
        ),
        { I18n.resourceString(this@subMenuCytSystemLaunchers, R.string.text_disable_all) },
        {
            val toDisable = ArrayList<String?>()
            for (it in launchers) {
                toDisable.add(it!!.pkg)
            }
            CleanYourTv.executeDebloatPackages(
                this,
                I18n.resourceString(
                    this@subMenuCytSystemLaunchers,
                    R.string.text_system_launchers_d659b5,
                ),
                toDisable,
                {
                    cytLaunchersSyncedAdb = false
                    rebuildMainRows()
                },
            )
        },
    )
    twoLineRow(
        I18n.resourceString(this@subMenuCytSystemLaunchers, R.string.text_re_enable_all_stock_launchers),
        { I18n.resourceString(this@subMenuCytSystemLaunchers, R.string.text_enable_all) },
        {
            val toEnable = ArrayList<String?>()
            for (it in launchers) {
                toEnable.add(it!!.pkg)
            }
            CleanYourTv.enablePackagesList(
                this,
                toEnable,
                false,
                {
                    cytLaunchersSyncedAdb = false
                    rebuildMainRows()
                },
            )
        },
    )

    section(
        I18n.resourceString(
            this@subMenuCytSystemLaunchers,
            R.string.text_installed_system_launchers_on_this_tv_s,
            launchers.size,
        )
    )
    for (it in launchers) {
        val item = it
        val isEnabled = item!!.checked
        val badge =
            if (isEnabled)
                I18n.resourceString(
                    this@subMenuCytSystemLaunchers,
                    R.string.text_enabled_tap_to_disable_fff589,
                )
            else
                I18n.resourceString(
                    this@subMenuCytSystemLaunchers,
                    R.string.text_disabled_tap_to_enable_85233e,
                )
        choiceRow(
            item.appLabel!! + badge,
            item.pkg + "  •  " + item.description,
            !isEnabled,
            {
                CleanYourTv.toggleSinglePackage(
                    this,
                    item.pkg,
                    isEnabled,
                    false,
                    {
                        cytLaunchersSyncedAdb = false
                        rebuildMainRows()
                    },
                )
            },
        )
    }

    infoNote(
        I18n.resourceString(
            this@subMenuCytSystemLaunchers,
            R.string.text_checked_items_are_currently_disabled_dis,
        )
    )
}

internal fun SettingsActivity.promptCytManualFilter() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(
        I18n.resourceString(this@promptCytManualFilter, R.string.text_app_name_or_package_name)
    )
    `in`.setText(cytManualFilterQuery)
    `in`.setSelection(`in`.getText()!!.length)
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        dialog(
                I18n.resourceString(
                    this@promptCytManualFilter,
                    R.string.text_filter_system_apps_f2c530,
                )
            )!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptCytManualFilter, R.string.text_filter_b3bfd1),
                { d, w ->
                    cytManualFilterQuery = `in`.getText()!!.toString().trim({ it <= ' ' })
                    cytManualPage = 0
                    rebuildMainRows()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptCytManualFilter, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.subMenuCytRestore() {
    screen!!.heading =
        I18n.resourceString(this@subMenuCytRestore, R.string.text_restore_debloated_apps_2f2301)
    backSubMenuRow()

    val saved = CleanYourTv.getSavedDisabledPackages(this)
    val slug = CleanYourTv.getSelectedModelSlug(this)
    val model = CleanYourTv.findModelBySlug(this, slug)

    section(I18n.resourceString(this@subMenuCytRestore, R.string.text_restore_options))
    if (!saved.isEmpty()) {
        twoLineRow(
            I18n.resourceString(this, R.string.cyt_restore_saved_disabled_apps, saved.size),
            {
                I18n.resourceString(
                    this@subMenuCytRestore,
                    R.string.text_re_enable_all_packages_disabled_by_clean,
                )
            },
            {
                CleanYourTv.enablePackagesList(
                    this,
                    saved,
                    true,
                    Runnable({ this.rebuildMainRows() }),
                )
            },
        )
    }
    if (model != null && !model.packages!!.isEmpty()) {
        twoLineRow(
            I18n.resourceString(
                this,
                if (model.title!!.isEmpty()) R.string.cyt_restore_selected_model_empty
                else R.string.cyt_restore_selected_model,
                model.title,
                model.packages.size,
            ),
            {
                I18n.resourceString(
                    this,
                    if (model.slug!!.isEmpty()) R.string.cyt_reenable_model_packages_empty
                    else R.string.cyt_reenable_model_packages,
                    model.slug,
                )
            },
            {
                CleanYourTv.enablePackagesList(
                    this,
                    model.packages,
                    true,
                    Runnable({ this.rebuildMainRows() }),
                )
            },
        )
    }
    if (saved.isEmpty() && model == null) {
        infoNote(
            I18n.resourceString(
                this@subMenuCytRestore,
                R.string.text_no_saved_disabled_app_backup_was_found_a,
            )
        )
        row(
            I18n.resourceString(this@subMenuCytRestore, R.string.text_choose_tv_model_6fead7),
            { chev() },
            {
                cytAutoContinueToDebloat = false
                openSubMenu("cyt_models")
            },
        )
    }
}

internal fun SettingsActivity.subMenuLockScreenSettings() {
    screen!!.heading =
        I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_lock_screen_settings_d4db1f)
    backSubMenuRow()

    section(I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_lock_screen_options))
    row(
        I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_clock_position),
        { Scenes.lockClockPosLabel(this) },
        {
            Scenes.cycleLockClockPos(this)
            refreshAll()
        },
    )
    clockColorRow()
    row(
        I18n.resourceString(
            this@subMenuLockScreenSettings,
            R.string.text_auto_launch_lock_screen_when_idle,
        ),
        { Scenes.lockIdleLabel(this) },
        {
            Scenes.cycleLockIdleMinutes(this)
            refreshAll()
        },
    )
    row(
        I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_each_wallpaper_stays),
        {
            Scenes.getStaySeconds(this).toString() +
                I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_seconds_ee379b)
        },
        {
            Scenes.cycleStaySeconds(this)
            refreshAll()
        },
    )
    row(
        I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_preview_lock_screen_now),
        { chev() },
        { MainActivity.triggerLockScreen(this) },
    )

    section(I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_night_scenes_b6104d))
    for (spec in Scenes.ALL) {
        lockSceneCheckRow(spec!!.id, spec.title(this), spec.bgAsset)
    }

    section(I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_classic_wallpapers))
    for (i in Scenes.CLASSIC_PHOTOS.indices) {
        val photoFile = Scenes.CLASSIC_PHOTOS[i]!!.id
        val id = "photo:" + photoFile!!
        val label = Scenes.CLASSIC_PHOTOS[i]!!.title(this)
        lockSceneCheckRow(id, label, "backgrounds/" + photoFile)
    }
    val gradIds = arrayOf<String?>("aurora", "midnight", "sunset", "ocean", "graphite")
    for (gid in gradIds) {
        val gspec = Scenes.byId(gid)
        lockSceneCheckRow(gid, gspec!!.title(this), null)
    }

    section(I18n.resourceString(this@subMenuLockScreenSettings, R.string.text_custom_folder_shuffle))
    wallpaperQualityRow()
    lockCustomImageRow()
    lockFolderShuffleRow()

    infoNote(
        I18n.resourceString(
            this@subMenuLockScreenSettings,
            R.string.text_on_the_lock_screen_only_clock_date_and_g,
        )
    )
}

internal fun SettingsActivity.dialog(title: String?): AlertDialog.Builder? {
    return AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(title)
}
