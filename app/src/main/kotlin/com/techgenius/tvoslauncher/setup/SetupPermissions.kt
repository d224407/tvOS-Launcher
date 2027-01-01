package com.techgenius.tvoslauncher.setup

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.SetupActivity.Step
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.enableAdbPort
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.grantAllPermissions
import com.techgenius.tvoslauncher.adb.isAdbSettingEnabled
import com.techgenius.tvoslauncher.adb.setAdbMode
import com.techgenius.tvoslauncher.adb.setDefaultLauncherViaAdb
import com.techgenius.tvoslauncher.adb.showPairingDialog
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList

internal fun SetupActivity.homeAndPermissions() {
    if (permMode == 0) {
        title(I18n.resourceString(this@homeAndPermissions, R.string.text_finish_setting_up))
        val s =
            subtitle(
                I18n.resourceString(
                    this@homeAndPermissions,
                    R.string.text_select_a_usage_mode_for_permissions_butt,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
        val l = scrollableList()
        option(
            l!!,
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_mode_secure_auto_setup_close_adb_recomme,
            ),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_grants_write_secure_settings_once_to_sel,
            ),
            false,
            {
                LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_SECURE_CLOSE)
                proceedToEasyAdbOrDirections()
            },
        )
        option(
            l,
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_mode_persistent_adb_setup_keep_adb_open,
            ),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_keeps_network_adb_enabled_for_cleanyourt,
            ),
            false,
            {
                LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                proceedToEasyAdbOrDirections()
            },
        )
        if (AdbWifi.isSupported) {
            option(
                l,
                I18n.resourceString(this@homeAndPermissions, R.string.setup_adb_mode_wifi_title),
                I18n.resourceString(this@homeAndPermissions, R.string.setup_adb_mode_wifi_desc),
                false,
                {
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_WIFI)
                    AdbWifi.showPairingDialog(this, { show(5, 0) })
                },
            )
        }
        option(
            l,
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_mode_manual_setup_without_adb,
            ),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_grant_permissions_one_by_one_manually_th,
            ),
            false,
            {
                permMode = 2
                show(5, 1)
            },
        )
        option(
            l,
            I18n.resourceString(this@homeAndPermissions, R.string.text_continue),
            null,
            false,
            Runnable({ this.next() }),
        )
        dots()
        return
    }

    if (permMode == 1) {
        val secureClose = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
        title(I18n.resourceString(this@homeAndPermissions, R.string.text_enable_adb_debugging))
        val s =
            subtitle(
                I18n.resourceString(
                    this,
                    if (secureClose) R.string.setup_adb_close_steps
                    else R.string.setup_adb_keep_steps,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).width = u(620f)
        (s.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
        val l = scrollableList()
        option(
            l!!,
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_open_developer_options_tv_settings,
            ),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_enable_usb_network_debugging_in_develope,
            ),
            LocalAdb.isAdbSettingEnabled(this),
            {
                val dev =
                    Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                if (!Suggestions.start(this, dev)) {
                    val about = Intent(android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS)
                    if (!Suggestions.start(this, about)) {
                        Suggestions.start(
                            this,
                            Intent(android.provider.Settings.ACTION_SETTINGS),
                        )
                    }
                }
            },
        )
        option(
            l,
            if (secureClose)
                I18n.resourceString(
                    this@homeAndPermissions,
                    R.string.text_grant_permissions_close_adb_now,
                )
            else
                I18n.resourceString(
                    this@homeAndPermissions,
                    R.string.text_grant_permissions_now_keep_adb_open,
                ),
            if (secureClose)
                I18n.resourceString(
                    this@homeAndPermissions,
                    R.string.text_grants_write_secure_settings_closes_port,
                )
            else
                I18n.resourceString(
                    this@homeAndPermissions,
                    R.string.text_uses_local_adb_to_grant_permissions_and,
                ),
            false,
            Runnable({ this.runEasyAdbGrant() }),
        )
        option(
            l,
            I18n.resourceString(this@homeAndPermissions, R.string.text_back_to_usage_mode_selection),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_switch_between_secure_auto_setup_persist,
            ),
            false,
            {
                permMode = 0
                show(5, -1)
            },
        )
        dots()
        return
    }

    // permMode == 2: Manual Setup
    if (!Perms.hasLocation(this) && !askedLocation) {
        askedLocation = true
        handler.postDelayed({ Perms.requestLocation(this) }, 600)
    }
    title(I18n.resourceString(this@homeAndPermissions, R.string.text_finish_setting_up))
    val s =
        subtitle(
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_tvos_launcher_works_best_as_the_home_scr,
            )
        )
    (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
    val l = scrollableList()
    val home = Perms.isDefaultHome(this)
    option(
        l!!,
        I18n.resourceString(
            this@homeAndPermissions,
            R.string.text_make_tvos_launcher_the_home_screen,
        ),
        if (home)
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_the_home_button_opens_tvos_launcher,
            )
        else
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_choose_tvos_launcher_when_asked,
            ),
        home,
        { Perms.requestDefaultHome(this) },
    )
    if (!Perms.hasLocation(this)) {
        option(
            l,
            I18n.resourceString(this@homeAndPermissions, R.string.text_show_the_wi_fi_name),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_in_control_center_needs_location_access,
            ),
            false,
            { Perms.requestLocation(this) },
        )
    }
    if (Perms.listenerSupported(this) && !Perms.hasListener(this)) {
        option(
            l,
            I18n.resourceString(this@homeAndPermissions, R.string.text_continue_watching),
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_remember_what_you_play_in_each_app,
            ),
            false,
            { Perms.requestListener(this) },
        )
    }
    val accOn = ButtonMapper.isServiceEnabled(this)
    option(
        l,
        I18n.resourceString(this@homeAndPermissions, R.string.text_button_mapper_control_panel),
        if (accOn)
            I18n.resourceString(this@homeAndPermissions, R.string.text_active_in_accessibility)
        else
            I18n.resourceString(
                this@homeAndPermissions,
                R.string.text_enable_in_accessibility_so_remapped_butt,
            ),
        accOn,
        {
            val acc = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
            if (!Suggestions.start(this, acc)) {
                Suggestions.start(this, Intent(android.provider.Settings.ACTION_SETTINGS))
            }
        },
    )
    option(
        l,
        I18n.resourceString(this@homeAndPermissions, R.string.text_back_to_usage_mode_selection),
        null,
        false,
        {
            permMode = 0
            show(5, -1)
        },
    )
    option(
        l,
        I18n.resourceString(this@homeAndPermissions, R.string.text_continue),
        null,
        false,
        Runnable({ this.next() }),
    )
    dots()
}

internal fun SetupActivity.executeStep1SetDefaultLauncherViaAdb() {
    val progress =
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(
                I18n.resourceString(this@executeStep1SetDefaultLauncherViaAdb, R.string.text_setting_default_launcher)
            )!!
            .setMessage(
                I18n.resourceString(
                    this@executeStep1SetDefaultLauncherViaAdb,
                    R.string.text_setting_role_home_and_default_home_activ,
                )
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()
    LocalAdb.setDefaultLauncherViaAdb(
        this,
        { success, msg ->
            runOnUiThread({
                if (isFinishing()) return@runOnUiThread
                try {
                    progress.dismiss()
                } catch (ignored: Throwable) {}

                // Refresh current page without skipping so the user can proceed to the next
                // step on this page
                show(index, 0)
                android.widget.Toast.makeText(
                        this,
                        if (success)
                            I18n.resourceString(
                                this@executeStep1SetDefaultLauncherViaAdb,
                                R.string.text_step_1_complete_default_home_launcher_se,
                            )
                        else
                            I18n.resourceString(
                                this@executeStep1SetDefaultLauncherViaAdb,
                                R.string.text_could_not_connect_to_adb_enable_usb_netw,
                            ),
                        android.widget.Toast.LENGTH_LONG,
                    )
                    .show()
            })
        },
    )
}

/**
 * If the user selected Secure ADB Mode on the previous page (or ADB is currently off), prompts
 * them that ADB mode is required for this troubleshooting step and lets them either Enable ADB
 * Now or Skip This Step.
 */
internal fun SetupActivity.runAdbTroubleshootStep(stepAction: Runnable?) {
    val secureModeSelected = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
    val adbOff = !LocalAdb.isAdbSettingEnabled(this) && !LocalAdb.portReachable
    if (secureModeSelected || adbOff) {
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(
                I18n.resourceString(this@runAdbTroubleshootStep, R.string.text_adb_mode_required)
            )!!
            .setMessage(
                I18n.resourceString(
                    this@runAdbTroubleshootStep,
                    R.string.text_you_need_the_adb_mode_enabled_for_this_t,
                )
            )!!
            .setPositiveButton(
                I18n.resourceString(this@runAdbTroubleshootStep, R.string.text_enable_adb_now),
                { d, w ->
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                    val progress =
                        android.app.AlertDialog.Builder(
                                this,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(
                                    this@runAdbTroubleshootStep,
                                    R.string.text_enabling_adb,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@runAdbTroubleshootStep,
                                    R.string.text_turning_on_adb_debugging_for_this_troubl,
                                )
                            )!!
                            .setCancelable(false)!!
                            .create()
                    progress!!.show()
                    LocalAdb.enableAdbPort(
                        this,
                        { success, msg ->
                            runOnUiThread({
                                if (isFinishing()) return@runOnUiThread
                                try {
                                    progress.dismiss()
                                } catch (ignored: Throwable) {}

                                show(index, 0)
                                if (
                                    success ||
                                        LocalAdb.isAdbSettingEnabled(this) ||
                                        LocalAdb.portReachable
                                ) {
                                    stepAction!!.run()
                                } else {
                                    android.app.AlertDialog.Builder(
                                            this,
                                            android.R.style.Theme_DeviceDefault_Dialog_Alert,
                                        )
                                        .setTitle(
                                            I18n.resourceString(
                                                this@runAdbTroubleshootStep,
                                                R.string.text_turn_on_adb_debugging,
                                            )
                                        )!!
                                        .setMessage(
                                            I18n.resourceString(
                                                this@runAdbTroubleshootStep,
                                                R.string
                                                    .text_please_enable_usb_debugging_network_debu,
                                            )
                                        )!!
                                        .setPositiveButton(
                                            I18n.resourceString(
                                                this@runAdbTroubleshootStep,
                                                R.string.text_open_developer_options,
                                            ),
                                            { d2, w2 ->
                                                val dev =
                                                    Intent(
                                                        android.provider.Settings
                                                            .ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                                                    )
                                                if (!Suggestions.start(this, dev)) {
                                                    val about =
                                                        Intent(
                                                            android.provider.Settings
                                                                .ACTION_DEVICE_INFO_SETTINGS
                                                        )
                                                    if (!Suggestions.start(this, about)) {
                                                        Suggestions.start(
                                                            this,
                                                            Intent(
                                                                android.provider.Settings
                                                                    .ACTION_SETTINGS
                                                            ),
                                                        )
                                                    }
                                                }
                                            },
                                        )!!
                                        .setNegativeButton(
                                            I18n.resourceString(
                                                this@runAdbTroubleshootStep,
                                                R.string.text_skip_this_step,
                                            ),
                                            null,
                                        )!!
                                        .show()
                                }
                            })
                        },
                    )
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@runAdbTroubleshootStep, R.string.text_skip_this_step),
                null,
            )!!
            .show()
        return
    }
    stepAction!!.run()
}

internal fun SetupActivity.proceedToEasyAdbOrDirections() {
    if (!LocalAdb.isAdbSettingEnabled(this)) {
        permMode = 1
        show(5, 1)
    } else {
        runEasyAdbGrant()
    }
}

internal fun SetupActivity.runEasyAdbGrant() {
    val closeAfter = LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_SECURE_CLOSE
    val progress =
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(
                if (closeAfter)
                    I18n.resourceString(this@runEasyAdbGrant, R.string.text_secure_setup_adb)
                else I18n.resourceString(this@runEasyAdbGrant, R.string.text_persistent_adb_setup)
            )!!
            .setMessage(
                I18n.resourceString(
                    this@runEasyAdbGrant,
                    R.string.text_granting_permissions_via_local_adb_if_an,
                )
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    LocalAdb.grantAllPermissions(
        this,
        closeAfter,
        { success, msg ->
            runOnUiThread({
                if (isFinishing()) return@runOnUiThread
                try {
                    progress.dismiss()
                } catch (ignored: Exception) {}

                if (success) {
                    if (closeAfter) {
                        android.app.AlertDialog.Builder(
                                this,
                                android.R.style.Theme_DeviceDefault_Dialog_Alert,
                            )
                            .setTitle(
                                I18n.resourceString(
                                    this@runEasyAdbGrant,
                                    R.string.text_permissions_granted_adb_closed,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@runEasyAdbGrant,
                                    R.string
                                        .message_write_secure_settings_and_all_launcher_permissio,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(this@runEasyAdbGrant, R.string.text_continue),
                                { d, w -> next() },
                            )!!
                            .setOnCancelListener({ d -> next() })!!
                            .show()
                    } else {
                        android.widget.Toast.makeText(
                                this,
                                I18n.resourceString(
                                    this@runEasyAdbGrant,
                                    R.string.text_all_permissions_granted_automatically,
                                ),
                                android.widget.Toast.LENGTH_SHORT,
                            )
                            .show()
                        next()
                    }
                } else {
                    permMode = 1
                    show(5, 0)
                    android.app.AlertDialog.Builder(
                            this,
                            android.R.style.Theme_DeviceDefault_Dialog_Alert,
                        )
                        .setTitle(
                            I18n.resourceString(
                                this@runEasyAdbGrant,
                                R.string.text_adb_debugging_needed,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@runEasyAdbGrant,
                                R.string.text_could_not_connect_to_local_adb_on_port_5_1f7e75,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(this@runEasyAdbGrant, R.string.text_ok),
                            null,
                        )!!
                        .setNeutralButton(
                            I18n.resourceString(this@runEasyAdbGrant, R.string.text_manual_setup),
                            { d, w ->
                                permMode = 2
                                show(5, 1)
                            },
                        )!!
                        .show()
                }
            })
        },
    )
}
