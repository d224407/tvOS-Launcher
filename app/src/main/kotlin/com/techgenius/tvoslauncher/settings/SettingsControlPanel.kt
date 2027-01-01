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
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.dialog
import com.techgenius.tvoslauncher.clean.prefs
import com.techgenius.tvoslauncher.clean.resolvePackageLabel
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.controlpanel.clearAllCustomActions
import com.techgenius.tvoslauncher.controlpanel.clearCustomAction
import com.techgenius.tvoslauncher.controlpanel.clearHiddenNotificationPackages
import com.techgenius.tvoslauncher.controlpanel.cycleBgMode
import com.techgenius.tvoslauncher.controlpanel.getActionSummary
import com.techgenius.tvoslauncher.controlpanel.getBgModeLabel
import com.techgenius.tvoslauncher.controlpanel.getCustomCls
import com.techgenius.tvoslauncher.controlpanel.getCustomPkg
import com.techgenius.tvoslauncher.controlpanel.getHiddenNotificationPackages
import com.techgenius.tvoslauncher.controlpanel.getItemTitle
import com.techgenius.tvoslauncher.controlpanel.getPowerModeType
import com.techgenius.tvoslauncher.controlpanel.isAmbientLockScreenMode
import com.techgenius.tvoslauncher.controlpanel.isItemEnabled
import com.techgenius.tvoslauncher.controlpanel.isNotificationAppHidden
import com.techgenius.tvoslauncher.controlpanel.setAmbientLockScreenMode
import com.techgenius.tvoslauncher.controlpanel.setCustomAction
import com.techgenius.tvoslauncher.controlpanel.setItemEnabled
import com.techgenius.tvoslauncher.controlpanel.setNotificationAppHidden
import com.techgenius.tvoslauncher.controlpanel.setPowerModeType
import com.techgenius.tvoslauncher.controlpanel.setPowerNativeMenuMode
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.Presenter
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.lockClockPosLabel
import com.techgenius.tvoslauncher.scene.lockIdleLabel
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.setup.chev
import com.techgenius.tvoslauncher.setup.next
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.setup.title
import com.techgenius.tvoslauncher.setup.u
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.backupSettingsToDownload
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.wallpaper.showRestoreSettingsPicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.pageControlPanel() {
    section(I18n.resourceString(this@pageControlPanel, R.string.text_background_mode))
    row(
        I18n.resourceString(this, R.string.text_cp_bg_mode),
        { ControlPanelOverlay.getBgModeLabel(this) },
        {
            ControlPanelOverlay.cycleBgMode(this)
            refreshAll()
        },
    )
    infoNote(
        I18n.resourceString(
            this@pageControlPanel,
            R.string.text_tip_blur_can_t_be_shown_while_a_video_is,
        )
    )

    section(
        I18n.resourceString(this@pageControlPanel, R.string.text_universal_shortcut_actions)
    )
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_wi_fi),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_WIFI) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_WIFI) },
    )
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_bluetooth),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_BLUETOOTH) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_BLUETOOTH) },
    )
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_sound),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_SOUND) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_SOUND) },
    )
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_inputs_control_panel_dock),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_INPUTS) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_INPUTS) },
    )
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_ambient_mode),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_AMBIENT) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_AMBIENT) },
    )
    if (ControlPanelOverlay.isAmbientLockScreenMode(this)) {
        row(
            I18n.resourceString(
                this@pageControlPanel,
                R.string.text_lock_screen_settings_8b5317,
            ),
            { Scenes.lockClockPosLabel(this) + " · " + Scenes.lockIdleLabel(this) },
            { openSubMenu("lock_screen_settings") },
        )
    }
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_power_off),
        { ControlPanelOverlay.getActionSummary(this, ControlPanelOverlay.ACTION_POWER) },
        { openSubMenu("cp_app:" + ControlPanelOverlay.ACTION_POWER) },
    )

    section(
        I18n.resourceString(this@pageControlPanel, R.string.text_control_panel_items_show_hide)
    )
    for (item in ControlPanelOverlay.ALL_CP_ITEMS) {
        val itemKey = item!!.key
        row(
            ControlPanelOverlay.getItemTitle(this, itemKey),
            {
                if (ControlPanelOverlay.isItemEnabled(this, itemKey))
                    I18n.resourceString(this@pageControlPanel, R.string.status_on)
                else I18n.resourceString(this@pageControlPanel, R.string.status_off)
            },
            {
                val next = !ControlPanelOverlay.isItemEnabled(this, itemKey)
                ControlPanelOverlay.setItemEnabled(this, itemKey, next)
                refreshAll()
            },
        )
    }

    row(
        I18n.resourceString(this@pageControlPanel, R.string.settings_notif_hidden_apps),
        {
            val n = ControlPanelOverlay.getHiddenNotificationPackages(this).size
            if (n == 0)
                I18n.resourceString(
                    this@pageControlPanel,
                    R.string.settings_notif_hidden_apps_all_shown,
                )
            else
                I18n.resourceString(
                    this@pageControlPanel,
                    R.string.settings_notif_hidden_apps_count,
                    (n).toString(),
                )
        },
        { openSubMenu("cp_notif_hidden_apps") },
    )

    section(I18n.resourceString(this@pageControlPanel, R.string.text_inputs_app_on_dock))
    row(
        I18n.resourceString(this@pageControlPanel, R.string.text_show_inputs_app_on_dock),
        {
            if (Inputs.showCard(this))
                I18n.resourceString(this@pageControlPanel, R.string.status_on)
            else I18n.resourceString(this@pageControlPanel, R.string.status_off)
        },
        {
            val next = !Inputs.showCard(this)
            Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, next)!!.apply()
            refreshAll()
        },
    )
    twoLineRow(
        I18n.resourceString(this@pageControlPanel, R.string.text_inputs),
        {
            I18n.resourceString(
                this@pageControlPanel,
                R.string.text_hide_inputs_or_change_name_of_hdmi_tv_in,
            )
        },
        { openSubMenu("cp_inputs_mgr") },
    )

    section(I18n.resourceString(this@pageControlPanel, R.string.text_reset_043c3c))
    row(
        I18n.resourceString(
            this@pageControlPanel,
            R.string.text_reset_control_panel_actions_to_default,
        ),
        { "" },
        {
            ControlPanelOverlay.clearAllCustomActions(this)
            ControlPanelOverlay.clearHiddenNotificationPackages(this)
            for (item in ControlPanelOverlay.ALL_CP_ITEMS) {
                ControlPanelOverlay.setItemEnabled(this, item!!.key, true)
            }
            rebuildMainRows()
            showStatusMsg(
                I18n.resourceString(
                    this@pageControlPanel,
                    R.string.text_control_panel_actions_and_items_reset_to,
                )
            )
        },
    )

    infoNote(
        I18n.resourceString(
            this@pageControlPanel,
            R.string.text_each_tv_brand_uses_different_package_and,
        )
    )
}

internal fun SettingsActivity.pageQuickAndHome() {
    section(I18n.resourceString(this@pageQuickAndHome, R.string.text_home_permissions))
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_default_home_screen_57e442),
        {
            if (Perms.isDefaultHome(this))
                I18n.resourceString(this@pageQuickAndHome, R.string.text_active_60b543)
            else I18n.resourceString(this@pageQuickAndHome, R.string.text_set_as_default)
        },
        { Perms.requestDefaultHome(this) },
    )
    row(
        I18n.resourceString(
            this@pageQuickAndHome,
            R.string.text_continue_watching_dnd_permission,
        ),
        {
            if (Perms.hasListener(this))
                I18n.resourceString(this@pageQuickAndHome, R.string.text_allowed)
            else if (Perms.listenerSupported(this))
                I18n.resourceString(this@pageQuickAndHome, R.string.text_allow)
            else I18n.resourceString(this@pageQuickAndHome, R.string.text_not_on_this_tv)
        },
        { Perms.requestListener(this) },
    )
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_navigation_click_sounds),
        {
            if (Clicks.enabled(this))
                I18n.resourceString(this@pageQuickAndHome, R.string.status_on)
            else I18n.resourceString(this@pageQuickAndHome, R.string.status_off)
        },
        { Clicks.setEnabled(this, !Clicks.enabled(this)) },
    )

    section(I18n.resourceString(this@pageQuickAndHome, R.string.text_presentation_system))
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_presentation_mode),
        {
            if (com.techgenius.tvoslauncher.present.Presenter.enabled(this))
                I18n.resourceString(this@pageQuickAndHome, R.string.status_on)
            else I18n.resourceString(this@pageQuickAndHome, R.string.status_off)
        },
        {
            val on = !com.techgenius.tvoslauncher.present.Presenter.enabled(this)
            com.techgenius.tvoslauncher.present.Presenter.set(
                this,
                com.techgenius.tvoslauncher.present.Presenter.KEY_ENABLED,
                on,
            )
        },
    )
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_presentation_address_qr_code),
        {
            if (com.techgenius.tvoslauncher.present.Presenter.enabled(this))
                com.techgenius.tvoslauncher.present.Presenter.address()!!.replace("http://", "")
            else I18n.resourceString(this@pageQuickAndHome, R.string.text_turn_on_first)
        },
        Runnable({ this.showPresentInfo() }),
    )
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_run_first_time_setup_again),
        { chev() },
        {
            getSharedPreferences("setup", android.content.Context.MODE_PRIVATE).edit().putInt("cur_step", 0).apply()
            startActivity(Intent(this, SetupActivity::class.java).putExtra("step", 0))
        },
    )
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_open_android_tv_settings),
        { chev() },
        { Suggestions.start(this, Intent(Settings.ACTION_SETTINGS)) },
    )

    section(I18n.resourceString(this@pageQuickAndHome, R.string.text_backup_restore))
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_backup_settings_to_download),
        { "Download/" + CustomMedia.SETTINGS_BACKUP_FILENAME },
        { CustomMedia.backupSettingsToDownload(this, Runnable({ this.refreshAll() })) },
    )
    row(
        I18n.resourceString(this@pageQuickAndHome, R.string.text_restore_settings_from_folder),
        { I18n.resourceString(this@pageQuickAndHome, R.string.text_choose_folder_840d4f) },
        { CustomMedia.showRestoreSettingsPicker(this, Runnable({ this.refreshAll() })) },
    )
}

internal fun SettingsActivity.subMenuControlPanelInputs() {
    screen!!.heading = I18n.resourceString(this@subMenuControlPanelInputs, R.string.text_inputs)
    backSubMenuRow()
    val allInputs = Inputs.listAllForSettings(this)
    for (`in` in allInputs) {
        val key = Inputs.getInputKey(`in`)
        val origTitle =
            if (`in`!!.origLabel != null && !`in`.origLabel!!.isEmpty()) `in`.origLabel
            else `in`.label
        section(origTitle!!.uppercase(I18n.locale(this)))
        row(
            I18n.resourceString(this@subMenuControlPanelInputs, R.string.text_hide_input),
            {
                if (Inputs.isInputHidden(this, key))
                    I18n.resourceString(this@subMenuControlPanelInputs, R.string.status_on)
                else I18n.resourceString(this@subMenuControlPanelInputs, R.string.status_off)
            },
            {
                val next = !Inputs.isInputHidden(this, key)
                Inputs.setInputHidden(this, key, next)
                refreshAll()
            },
        )
        twoLineRow(
            I18n.resourceString(this@subMenuControlPanelInputs, R.string.text_custom_label),
            {
                val custom = Inputs.getCustomInputLabel(this, key)
                if (custom.isEmpty())
                    I18n.resourceString(
                        this@subMenuControlPanelInputs,
                        R.string.text_change_name_of_input,
                    )
                else
                    custom +
                        "  ·  " +
                        I18n.resourceString(
                            this@subMenuControlPanelInputs,
                            R.string.text_change_name_of_input,
                        )
            },
            { promptCustomInputLabelDialog(`in`) },
        )
    }
}

internal fun SettingsActivity.promptCustomInputLabelDialog(`in`: Inputs.Input?) {
    val key = Inputs.getInputKey(`in`)
    val origTitle =
        if (`in`!!.origLabel != null && !`in`.origLabel!!.isEmpty()) `in`.origLabel
        else `in`.label
    val et = android.widget.EditText(this)
    et.setSingleLine(true)
    et.setHint(origTitle)
    val currentCustom = Inputs.getCustomInputLabel(this, key)
    et.setText(currentCustom)
    et.setSelection(et.getText()!!.length)
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(et)
    val dlg =
        dialog(
                origTitle +
                    " — " +
                    I18n.resourceString(this@promptCustomInputLabelDialog, R.string.text_custom_label)
            )!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptCustomInputLabelDialog, R.string.text_save),
                { d, w ->
                    Inputs.setCustomInputLabel(
                        this,
                        key,
                        et.getText()!!.toString().trim({ it <= ' ' }),
                    )
                    rebuildMainRows()
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(this@promptCustomInputLabelDialog, R.string.text_reset_to_default),
                { d, w ->
                    Inputs.setCustomInputLabel(this, key, "")
                    rebuildMainRows()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptCustomInputLabelDialog, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(et, dlg)
    et.requestFocus()
}

internal fun SettingsActivity.subMenuNotificationHiddenApps() {
    screen!!.heading =
        I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.settings_notif_hidden_apps)
    backSubMenuRow()
    infoNote(
        I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.settings_notif_hidden_apps_info)
    )

    val pm = getPackageManager()
    val activeOrHidden = java.util.LinkedHashMap<String?, String?>()
    activeOrHidden.putAll(MediaWatchService.getActiveNotificationSourceApps(this)!!)
    val hiddenSet = ControlPanelOverlay.getHiddenNotificationPackages(this)
    for (hPkg in hiddenSet) {
        if (hPkg == null || hPkg.isEmpty() || activeOrHidden.containsKey(hPkg)) continue
        var lbl = hPkg
        try {
            val ai = pm!!.getApplicationInfo(hPkg, 0)
            val cs = pm.getApplicationLabel(ai)
            if (cs != null && cs.length > 0) lbl = cs.toString()
        } catch (ignored: Throwable) {}

        activeOrHidden.put(hPkg, lbl)
    }

    if (!activeOrHidden.isEmpty()) {
        val topList =
            ArrayList<MutableMap.MutableEntry<String?, String?>?>(activeOrHidden.entries)
        Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
            topList,
            { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
        )
        section(I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.settings_notif_active_apps))
        for (ent in topList) {
            val pkg = ent!!.key
            row(
                ent.value,
                {
                    if (ControlPanelOverlay.isNotificationAppHidden(this, pkg))
                        I18n.resourceString(
                            this@subMenuNotificationHiddenApps,
                            R.string.settings_notif_status_hidden,
                        )
                    else
                        I18n.resourceString(
                            this@subMenuNotificationHiddenApps,
                            R.string.settings_notif_status_shown,
                        )
                },
                {
                    val nextHidden = !ControlPanelOverlay.isNotificationAppHidden(this, pkg)
                    ControlPanelOverlay.setNotificationAppHidden(this, pkg, nextHidden)
                    refreshAll()
                },
            )
        }
    }

    val installed = java.util.LinkedHashMap<String?, String?>()
    val selfPkg = getPackageName()
    val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
    for (cat in cats) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
        for (ri in pm!!.queryIntentActivities(q, 0)) {
            if (ri == null || ri.activityInfo == null) continue
            val pkg = ri.activityInfo!!.packageName
            if (
                (pkg == null ||
                    selfPkg == pkg ||
                    activeOrHidden.containsKey(pkg) ||
                    installed.containsKey(pkg))
            ) {
                continue
            }
            val cn = android.content.ComponentName(pkg, ri.activityInfo!!.name)
            val defLbl = ri.loadLabel(pm).toString()
            val lbl =
                MainActivity.getCustomAppName(this, cn.flattenToShortString(), pkg, defLbl)
            installed.put(pkg, if ((lbl != null && !lbl.isEmpty())) lbl else pkg)
        }
    }

    if (!installed.isEmpty()) {
        val appList = ArrayList<MutableMap.MutableEntry<String?, String?>?>(installed.entries)
        Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
            appList,
            { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
        )
        section(
            I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.settings_notif_installed_apps)
        )
        for (ent in appList) {
            val pkg = ent!!.key
            row(
                ent.value,
                {
                    if (ControlPanelOverlay.isNotificationAppHidden(this, pkg))
                        I18n.resourceString(
                            this@subMenuNotificationHiddenApps,
                            R.string.settings_notif_status_hidden,
                        )
                    else
                        I18n.resourceString(
                            this@subMenuNotificationHiddenApps,
                            R.string.settings_notif_status_shown,
                        )
                },
                {
                    val nextHidden = !ControlPanelOverlay.isNotificationAppHidden(this, pkg)
                    ControlPanelOverlay.setNotificationAppHidden(this, pkg, nextHidden)
                    refreshAll()
                },
            )
        }
    }

    section(I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.text_reset_043c3c))
    row(
        I18n.resourceString(this@subMenuNotificationHiddenApps, R.string.settings_notif_reset_hidden),
        { "" },
        {
            ControlPanelOverlay.clearHiddenNotificationPackages(this)
            rebuildMainRows()
            showStatusMsg(
                I18n.resourceString(
                    this@subMenuNotificationHiddenApps,
                    R.string.settings_notif_reset_hidden_done,
                )
            )
        },
    )
}

internal fun SettingsActivity.controlPanelActionTitle(actionKey: String?): String? {
    if (ControlPanelOverlay.ACTION_WIFI == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_wi_fi)
    if (ControlPanelOverlay.ACTION_BLUETOOTH == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_bluetooth)
    if (ControlPanelOverlay.ACTION_SOUND == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_sound)
    if (ControlPanelOverlay.ACTION_INPUTS == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_inputs)
    if (ControlPanelOverlay.ACTION_AMBIENT == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_ambient_mode)
    if (ControlPanelOverlay.ACTION_POWER == actionKey)
        return I18n.resourceString(this@controlPanelActionTitle, R.string.text_power_off)
    return actionKey
}

internal fun SettingsActivity.subMenuControlPanelApps(actionKey: String?) {
    val actionTitle = controlPanelActionTitle(actionKey)
    screen!!.heading =
        actionTitle +
            " — " +
            I18n.resourceString(this@subMenuControlPanelApps, R.string.text_choose_action)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuControlPanelApps, R.string.text_target_action_application))

    val curPkg = ControlPanelOverlay.getCustomPkg(this, actionKey)
    val isAmbient = ControlPanelOverlay.ACTION_AMBIENT == actionKey
    val isLockMode = isAmbient && ControlPanelOverlay.isAmbientLockScreenMode(this)
    val isPower = ControlPanelOverlay.ACTION_POWER == actionKey
    val powerMode =
        if (isPower) ControlPanelOverlay.getPowerModeType(this)
        else ControlPanelOverlay.POWER_MODE_DEFAULT
    val isPowerNative = isPower && ControlPanelOverlay.POWER_MODE_NATIVE_MENU == powerMode
    val isPowerReboot = isPower && ControlPanelOverlay.POWER_MODE_REBOOT == powerMode
    val isPowerShutdown = isPower && ControlPanelOverlay.POWER_MODE_SHUTDOWN == powerMode

    val defaultTitle =
        if (isAmbient)
            I18n.resourceString(this@subMenuControlPanelApps, R.string.text_default_ambient_mode)
        else
            (if (isPower)
                I18n.resourceString(this@subMenuControlPanelApps, R.string.text_default_screen_off)
            else I18n.resourceString(this@subMenuControlPanelApps, R.string.text_default_automatic))
    val defaultSubtitle =
        if (isAmbient)
            I18n.resourceString(
                this@subMenuControlPanelApps,
                R.string.text_open_tv_ambient_mode_screensaver_or_buil,
            )
        else
            (if (isPower)
                I18n.resourceString(
                    this@subMenuControlPanelApps,
                    R.string.text_turn_off_screen_put_tv_to_sleep,
                )
            else
                I18n.resourceString(
                    this@subMenuControlPanelApps,
                    R.string.text_use_built_in_android_tv_shortcut,
                ))

    choiceRow(
        "↺  " + defaultTitle,
        defaultSubtitle,
        curPkg!!.isEmpty() &&
            !isLockMode &&
            !isPowerNative &&
            !isPowerReboot &&
            !isPowerShutdown,
        {
            ControlPanelOverlay.clearCustomAction(this, actionKey)
            closeSubMenu()
            showStatusMsg(
                (actionTitle +
                    ": " +
                    (if (isPower)
                        I18n.resourceString(
                            this@subMenuControlPanelApps,
                            R.string.text_default_screen_off,
                        )
                    else
                        I18n.resourceString(
                            this@subMenuControlPanelApps,
                            R.string.text_default_automatic,
                        )))
            )
        },
    )

    if (isAmbient) {
        choiceRow(
            "🔒  " + I18n.resourceString(this@subMenuControlPanelApps, R.string.text_lock_screen),
            I18n.resourceString(
                this@subMenuControlPanelApps,
                R.string.text_show_clock_date_greeting_over_your_chose,
            ),
            isLockMode,
            {
                ControlPanelOverlay.setAmbientLockScreenMode(this, true)
                closeSubMenu()
                showStatusMsg(
                    actionTitle +
                        ": " +
                        I18n.resourceString(this@subMenuControlPanelApps, R.string.text_lock_screen)
                )
            },
        )
    }

    if (isPower) {
        choiceRow(
            "↻  " + I18n.resourceString(this@subMenuControlPanelApps, R.string.cp_power_mode_reboot),
            I18n.resourceString(this@subMenuControlPanelApps, R.string.cp_power_mode_reboot_sub),
            isPowerReboot,
            {
                ControlPanelOverlay.setPowerModeType(
                    this,
                    ControlPanelOverlay.POWER_MODE_REBOOT,
                )
                closeSubMenu()
                showStatusMsg(
                    actionTitle +
                        ": " +
                        I18n.resourceString(
                            this@subMenuControlPanelApps,
                            R.string.cp_power_mode_reboot,
                        )
                )
            },
        )
        choiceRow(
            "⏻  " + I18n.resourceString(this@subMenuControlPanelApps, R.string.cp_power_mode_shutdown),
            I18n.resourceString(this@subMenuControlPanelApps, R.string.cp_power_mode_shutdown_sub),
            isPowerShutdown,
            {
                ControlPanelOverlay.setPowerModeType(
                    this,
                    ControlPanelOverlay.POWER_MODE_SHUTDOWN,
                )
                closeSubMenu()
                showStatusMsg(
                    actionTitle +
                        ": " +
                        I18n.resourceString(
                            this@subMenuControlPanelApps,
                            R.string.cp_power_mode_shutdown,
                        )
                )
            },
        )
        choiceRow(
            "⏻  " +
                I18n.resourceString(
                    this@subMenuControlPanelApps,
                    R.string.text_android_power_menu_shutdown_reboot_stand,
                ),
            I18n.resourceString(
                this@subMenuControlPanelApps,
                R.string.text_show_native_android_shutdown_reboot_and,
            ),
            isPowerNative,
            {
                ControlPanelOverlay.setPowerNativeMenuMode(this, true)
                closeSubMenu()
                showStatusMsg(
                    actionTitle +
                        ": " +
                        I18n.resourceString(
                            this@subMenuControlPanelApps,
                            R.string.text_android_power_menu,
                        )
                )
            },
        )
    }

    val pm = getPackageManager()
    var rawPkgs: List<PackageInfo?>?
    try {
        rawPkgs = pm!!.getInstalledPackages(PackageManager.GET_ACTIVITIES)
    } catch (t: Throwable) {
        rawPkgs = emptyList<PackageInfo?>()
    }

    val entries = ArrayList<Array<String?>?>()
    for (pi in rawPkgs!!) {
        if (pi == null || pi.packageName == null) continue
        var count = if ((pi.activities != null)) pi.activities!!.size else 0
        if (count == 0) {
            val q = Intent().setPackage(pi.packageName)
            val ris = pm!!.queryIntentActivities(q, 0)
            count = if ((ris != null)) ris.size else 0
        }
        if (count == 0) continue
        var label = pi.packageName
        if (pi.applicationInfo != null) {
            val cs = pi.applicationInfo!!.loadLabel(pm)
            if (cs != null && cs.length > 0) label = cs.toString().trim({ it <= ' ' })
        }
        entries.add(arrayOf<String?>(pi.packageName, label))
    }
    Collections.sort<Array<String?>?>(
        entries,
        { a, b ->
            val cmp = a!![1]!!.compareTo(b!![1]!!, ignoreCase = true)
            if (cmp != 0) cmp else a[0]!!.compareTo(b[0]!!, ignoreCase = true)
        },
    )

    for (entry in entries) {
        val pkg = entry!![0]
        val label = entry[1]
        choiceRow(label, pkg, pkg == curPkg, { openSubMenu("cp_act:" + actionKey + ":" + pkg) })
    }
}

internal fun SettingsActivity.subMenuControlPanelActivities(actionKey: String?, pkg: String?) {
    val actionTitle = controlPanelActionTitle(actionKey)
    val appLabel = CleanYourTv.resolvePackageLabel(this, pkg)
    screen!!.heading =
        appLabel +
            " — " +
            I18n.resourceString(this@subMenuControlPanelActivities, R.string.text_choose_activity)
    backSubMenuRow()
    section(
        I18n.resourceString(this@subMenuControlPanelActivities, R.string.text_activities_in) + appLabel!!
    )

    val pm = getPackageManager()
    val actList = ArrayList<ActivityInfo?>()
    val seenNames = HashSet<String?>()
    try {
        val pi = pm!!.getPackageInfo(pkg!!, PackageManager.GET_ACTIVITIES)
        if (pi != null && pi.activities != null) {
            for (ai in pi.activities!!) {
                if (ai != null && ai.name != null && seenNames.add(ai.name)) actList.add(ai)
            }
        }
    } catch (ignored: Throwable) {}

    try {
        val q = Intent().setPackage(pkg)
        val ris = pm!!.queryIntentActivities(q, 0)
        if (ris != null) {
            for (ri in ris) {
                if (
                    ri!!.activityInfo != null &&
                        ri.activityInfo!!.name != null &&
                        seenNames.add(ri.activityInfo!!.name)
                ) {
                    actList.add(ri.activityInfo)
                }
            }
        }
    } catch (ignored: Throwable) {}

    val curPkg = ControlPanelOverlay.getCustomPkg(this, actionKey)
    val curCls = ControlPanelOverlay.getCustomCls(this, actionKey)

    choiceRow(
        "★  " +
            I18n.resourceString(
                this@subMenuControlPanelActivities,
                R.string.text_default_app_launch_main_activity,
            ),
        pkg,
        pkg == curPkg && curCls!!.isEmpty(),
        {
            ControlPanelOverlay.setCustomAction(this, actionKey, pkg, "", appLabel)
            if (ControlPanelOverlay.ACTION_INPUTS == actionKey) {
                Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, true)!!.apply()
            }
            closeSubMenu()
            closeSubMenu()
            showStatusMsg(actionTitle + " → " + appLabel)
        },
    )

    for (ai in actList) {
        val fullCls = ai!!.name
        val shortCls =
            if (fullCls!!.startsWith(pkg!! + ".")) fullCls.substring(pkg.length) else fullCls
        val actCs = ai.loadLabel(pm)
        val actTitle =
            if ((actCs != null && actCs.length > 0)) actCs.toString().trim({ it <= ' ' })
            else ""
        val title =
            if (
                (!actTitle.isEmpty() &&
                    !actTitle.equals(appLabel, ignoreCase = true) &&
                    actTitle != fullCls)
            )
                actTitle
            else shortCls
        val summary = appLabel + " · " + shortCls
        choiceRow(
            title,
            fullCls,
            pkg == curPkg && fullCls == curCls,
            {
                ControlPanelOverlay.setCustomAction(this, actionKey, pkg, fullCls, summary)
                if (ControlPanelOverlay.ACTION_INPUTS == actionKey) {
                    Inputs.prefs(this)!!.edit()!!.putBoolean(Inputs.K_CARD, true)!!.apply()
                }
                closeSubMenu()
                closeSubMenu()
                showStatusMsg(actionTitle + " → " + summary)
            },
        )
    }
}
