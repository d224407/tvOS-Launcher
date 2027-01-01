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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.enableAdbPort
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.grantAllPermissions
import com.techgenius.tvoslauncher.adb.isAdbSettingEnabled
import com.techgenius.tvoslauncher.adb.showPairingDialog
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.permissionsSummaryCount(): String {
    var granted = 0
    val total = 4
    if (Perms.isDefaultHome(this)) granted++
    if (ButtonMapper.isServiceEnabled(this)) granted++
    if (Perms.hasListener(this)) granted++
    if (Perms.hasLocation(this)) granted++
    return granted.toString() +
        " / " +
        total +
        " " +
        I18n.resourceString(this@permissionsSummaryCount, R.string.text_active_42209d)
}

internal fun SettingsActivity.toggleAdbPort() {
    val adbOn = LocalAdb.isAdbSettingEnabled(this) || LocalAdb.portReachable
    if (adbOn) {
        confirmCloseAdbPort()
    } else {
        val progress =
            dialog(I18n.resourceString(this@toggleAdbPort, R.string.text_turning_on_adb))!!
                .setMessage(
                    I18n.resourceString(
                        this@toggleAdbPort,
                        R.string.text_enabling_adb_debugging,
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

                    refreshAll()
                    if (list != null) {
                        list!!.postDelayed(Runnable({ this.refreshAll() }), 500)
                    }
                    if (success) {
                        showStatusMsg(
                            I18n.resourceString(
                                this@toggleAdbPort,
                                R.string.text_adb_debugging_enabled,
                            )
                        )
                    } else {
                        dialog(
                                I18n.resourceString(
                                    this@toggleAdbPort,
                                    R.string.text_turn_on_adb_debugging,
                                )
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    this@toggleAdbPort,
                                    R.string
                                        .text_open_developer_options_and_turn_on_usb_d_9d4f5e,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(
                                    this@toggleAdbPort,
                                    R.string.text_open_developer_options,
                                ),
                                { d, w ->
                                    val dev =
                                        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                    if (!Suggestions.start(this, dev)) {
                                        val about = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                                        if (!Suggestions.start(this, about)) {
                                            Suggestions.start(
                                                this,
                                                Intent(Settings.ACTION_SETTINGS),
                                            )
                                        }
                                    }
                                },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(
                                    this@toggleAdbPort,
                                    R.string.text_cancel,
                                ),
                                null,
                            )!!
                            .show()
                    }
                })
            },
        )
    }
}

internal fun SettingsActivity.pairOrRepairAdb() {
    if (LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_WIFI) {
        AdbWifi.showPairingDialog(this, Runnable({ this.refreshAll() }))
        return
    }
    val progress =
        dialog(I18n.resourceString(this@pairOrRepairAdb, R.string.text_pair_repair_adb))!!
            .setMessage(
                I18n.resourceString(
                    this@pairOrRepairAdb,
                    R.string.text_connecting_to_local_adb_on_port_5555_and,
                )
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    LocalAdb.grantAllPermissions(
        this,
        { success, msg ->
            runOnUiThread({
                if (isFinishing()) return@runOnUiThread
                try {
                    progress.dismiss()
                } catch (ignored: Exception) {}

                refreshAll()
                if (list != null) {
                    list!!.postDelayed(Runnable({ this.refreshAll() }), 350)
                    list!!.postDelayed(Runnable({ this.refreshAll() }), 900)
                }
                if (success) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@pairOrRepairAdb,
                            R.string.text_adb_paired_and_all_permissions_granted,
                        )
                    )
                } else {
                    dialog(
                            I18n.resourceString(
                                this@pairOrRepairAdb,
                                R.string.text_adb_debugging_needed,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@pairOrRepairAdb,
                                R.string.text_could_not_connect_to_local_adb_on_port_5_2d1be7,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(
                                this@pairOrRepairAdb,
                                R.string.text_open_developer_options,
                            ),
                            { d, w ->
                                val dev =
                                    Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                                if (!Suggestions.start(this, dev)) {
                                    val about = Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                                    if (!Suggestions.start(this, about)) {
                                        Suggestions.start(
                                            this,
                                            Intent(Settings.ACTION_SETTINGS),
                                        )
                                    }
                                }
                            },
                        )!!
                        .setNegativeButton(
                            I18n.resourceString(this@pairOrRepairAdb, R.string.text_cancel),
                            null,
                        )!!
                        .show()
                }
            })
        },
    )
}
