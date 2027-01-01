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
import com.techgenius.tvoslauncher.SettingsActivity.Companion.PROFILES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ROOT
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.closeAdbPort
import com.techgenius.tvoslauncher.adb.enableAdbPort
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.isUsbAdbSettingEnabled
import com.techgenius.tvoslauncher.adb.probePortAsync
import com.techgenius.tvoslauncher.adb.revokeAllPermissions
import com.techgenius.tvoslauncher.adb.setAdbMode
import com.techgenius.tvoslauncher.adb.showPairingDialog
import com.techgenius.tvoslauncher.media.NuvioCloud
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.media.WatchCloud
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.getDockRows
import com.techgenius.tvoslauncher.scene.getDockScalePercent
import com.techgenius.tvoslauncher.scene.setDockScalePercent
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.openSubMenu(id: String?) {
    if (id == null || id.isEmpty()) return
    subMenuStack.add(if (activeSubMenu != null) activeSubMenu else "")
    subMenuParentFocusIdx.add(focusedRowIndex)
    activeSubMenu = id
    inRows = true
    rebuildMainRows()
    focusFirstRow()
}

internal fun SettingsActivity.closeSubMenu(): Boolean {
    if (showingHiddenApps) {
        showingHiddenApps = false
        rebuildMainRows()
        focusFirstRow()
        return true
    }
    if (activeSubMenu != null) {
        var prev: String? = ""
        var parentIdx = 0
        if (!subMenuStack.isEmpty()) {
            prev = subMenuStack.removeAt(subMenuStack.size - 1)
        }
        if (!subMenuParentFocusIdx.isEmpty()) {
            parentIdx = subMenuParentFocusIdx.removeAt(subMenuParentFocusIdx.size - 1)!!
        }
        activeSubMenu = if ((prev == null || prev.isEmpty())) null else prev
        inRows = true
        rebuildMainRows()
        focusRowAtIndex(parentIdx)
        return true
    }
    return false
}

internal fun SettingsActivity.openDefaultHomeSubMenu() {
    openSubMenu("default_home")
}

internal fun SettingsActivity.openSystemLaunchersSubMenu() {
    openSubMenu("cyt_launchers")
}

internal fun SettingsActivity.openButtonKeySubMenu(keyCode: Int) {
    openSubMenu("bm_key:" + keyCode)
}

/**
 * Nuvio forks (other package names, same Nuvio account) the user links to Nuvio's continue
 * watching. The official com.nuvio.* app is built in; nothing else is linked automatically, but
 * apps that look like Nuvio (name or nuvio:// links) are listed first as suggestions.
 */
internal fun SettingsActivity.subMenuNuvioApps() {
    screen!!.heading =
        I18n.resourceString(this@subMenuNuvioApps, R.string.text_apps_using_nuvio)
    backSubMenuRow()
    val pm = getPackageManager()

    // Launchable apps: package -> label.
    val apps = HashMap<String?, String?>()
    for (cat in arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
        var ris: List<ResolveInfo?>?
        try {
            ris = pm!!.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
        } catch (t: Throwable) {
            ris = emptyList<ResolveInfo?>()
        }

        for (ri in ris!!) {
            if (ri!!.activityInfo == null) continue
            val pkg = ri.activityInfo!!.packageName
            if (pkg == null || apps.containsKey(pkg)) continue
            val l =
                if (ri.activityInfo!!.applicationInfo != null)
                    ri.activityInfo!!.applicationInfo!!.loadLabel(pm)
                else null
            apps.put(
                pkg,
                if (l != null && l.length > 0) l.toString().trim({ it <= ' ' }) else pkg,
            )
        }
    }

    // Apps that open nuvio:// links: forks that kept Nuvio's deep links.
    val nuvioLinks = HashSet<String?>()
    try {
        for (ri in
            pm!!.queryIntentActivities(
                Intent(
                    Intent.ACTION_VIEW,
                    android.net.Uri.parse("nuvio://detail/movie/tt0111161"),
                ),
                0,
            )) {
            if (ri!!.activityInfo != null) nuvioLinks.add(ri.activityInfo!!.packageName)
        }
    } catch (ignored: Throwable) {}

    section(I18n.resourceString(this@subMenuNuvioApps, R.string.text_official_app))
    var anyOfficial = false
    for (e in apps.entries) {
        if (!NuvioCloud.isOfficial(e.key)) continue
        anyOfficial = true
        choiceRow(
            e.value,
            I18n.resourceString(this@subMenuNuvioApps, R.string.text_always_on) + " · " + e.key,
            true,
            {},
        )
    }
    if (!anyOfficial) {
        choiceRow(
            "Nuvio",
            I18n.resourceString(this@subMenuNuvioApps, R.string.text_not_installed) +
                " · " +
                NuvioCloud.OFFICIAL_PKG,
            true,
            {},
        )
    }

    // Linked apps that were uninstalled stay listed, so they can be unlinked.
    val linked = NuvioCloud.linkedApps(this)
    val others = HashMap<String?, String?>()
    for (e in apps.entries) {
        val pkg = e.key
        if (
            NuvioCloud.isOfficial(pkg) ||
                pkg!!.startsWith("com.stremio.") ||
                pkg == getPackageName()
        )
            continue
        others.put(pkg, e.value)
    }
    for (pkg in linked) if (!others.containsKey(pkg)) others.put(pkg, pkg)

    // Suggestions first, then A-Z. Not sorted by linked state, so rows don't move when toggled.
    val rows = ArrayList<Array<String?>?>() // {pkg, label, "1" = suggested}
    for (e in others.entries) {
        val pkg = e.key
        val label = e.value
        val suggested =
            (nuvioLinks.contains(pkg) ||
                pkg!!.lowercase(java.util.Locale.ROOT).contains("nuvio") ||
                label!!.lowercase(java.util.Locale.ROOT).contains("nuvio"))
        rows.add(arrayOf<String?>(pkg, label, if (suggested) "1" else "2"))
    }
    Collections.sort<Array<String?>?>(
        rows,
        { a, b ->
            var cmp = a!![2]!!.compareTo(b!![2]!!)
            if (cmp == 0) cmp = a[1]!!.compareTo(b[1]!!, ignoreCase = true)
            if (cmp != 0) cmp else a[0]!!.compareTo(b[0]!!)
        },
    )

    section(I18n.resourceString(this@subMenuNuvioApps, R.string.text_other_apps_5ccac2))
    for (r in rows) {
        val pkg = r!![0]
        val on = linked.contains(pkg)
        val sub =
            ((if (!apps.containsKey(pkg))
                I18n.resourceString(this@subMenuNuvioApps, R.string.text_not_installed) + " · "
            else if (r[2] == "1")
                I18n.resourceString(this@subMenuNuvioApps, R.string.text_suggested) + " · "
            else "") + pkg!!)
        choiceRow(
            r[1],
            sub,
            on,
            {
                NuvioCloud.setLinked(this, pkg, !NuvioCloud.linkedApps(this).contains(pkg))
                rebuildMainRows()
            },
        )
    }
    infoNote(
        I18n.resourceString(
            this@subMenuNuvioApps,
            R.string.text_link_nuvio_forks_like_nuvio_native_legac,
        )
    )
}

internal fun SettingsActivity.promptRenamePerson(p: Profiles.Profile, rowIdx: Int) {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setText(I18n.profileName(this, p.name))
    `in`.setSelection(`in`.getText()!!.length)
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        dialog(I18n.resourceString(this@promptRenamePerson, R.string.text_rename_person))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptRenamePerson, R.string.text_save),
                { d, w ->
                    val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (!n.isEmpty()) {
                        p.name = n
                        Profiles.update(this, p)
                        rebuildMainRows()
                    }
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptRenamePerson, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.promptAddPerson() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(I18n.resourceString(this@promptAddPerson, R.string.text_name))
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        dialog(I18n.resourceString(this@promptAddPerson, R.string.text_add_a_person_f14c89))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptAddPerson, R.string.text_add),
                { d, w ->
                    val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (!n.isEmpty()) {
                        Profiles.add(this, n)
                        selectSection(PROFILES, true, Profiles.list(this).size - 1)
                    }
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptAddPerson, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.showVolumeFixModeSelectorDialog() {
    val curMode = ButtonMapper.getVolumeHoldFixMode(this)
    val opts =
        arrayOf<String?>(
            ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_1) "✓ " else "   ") +
                I18n.resourceString(
                    this@showVolumeFixModeSelectorDialog,
                    R.string.text_mode_1_standard_default_for_most_android,
                )),
            ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_2) "✓ " else "   ") +
                I18n.resourceString(
                    this@showVolumeFixModeSelectorDialog,
                    R.string.text_mode_2_hy320_projector_audioservice_ir_p,
                )),
            ((if (curMode == ButtonMapper.VOLUME_FIX_MODE_3) "✓ " else "   ") +
                I18n.resourceString(
                    this@showVolumeFixModeSelectorDialog,
                    R.string.text_mode_3_onn_tv_box_fast_release_stop_0_ex,
                )),
        )
    GlassChoices(
            this,
            I18n.resourceString(
                this@showVolumeFixModeSelectorDialog,
                R.string.text_volume_button_fix_mode_87cb31,
            ),
        )
        .setItems(
            opts,
            { d, which ->
                val nextMode: Int
                if (which == 2) {
                    nextMode = ButtonMapper.VOLUME_FIX_MODE_3
                } else if (which == 1) {
                    nextMode = ButtonMapper.VOLUME_FIX_MODE_2
                } else {
                    nextMode = ButtonMapper.VOLUME_FIX_MODE_1
                }
                ButtonMapper.setVolumeHoldFixMode(this, nextMode)
                refreshAll()
                if (nextMode == ButtonMapper.VOLUME_FIX_MODE_1) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@showVolumeFixModeSelectorDialog,
                            R.string.text_volume_fix_mode_1_standard_selected,
                        )
                    )
                } else if (nextMode == ButtonMapper.VOLUME_FIX_MODE_2) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@showVolumeFixModeSelectorDialog,
                            R.string.text_volume_fix_mode_2_hy320_projector_select,
                        )
                    )
                } else {
                    showStatusMsg(
                        I18n.resourceString(
                            this@showVolumeFixModeSelectorDialog,
                            R.string.text_volume_fix_mode_3_onn_tv_box_selected,
                        )
                    )
                }
            },
        )
        .setNegativeButton(
            I18n.resourceString(this@showVolumeFixModeSelectorDialog, R.string.text_cancel),
            null,
        )
        .show()
}

/**
 * Signs the dock's continue-watching popup out of Nuvio/Stremio. Only the launcher's session
 * ends; the app itself stays signed in. Signing back in is the QR on the app's dock tile.
 */
internal fun SettingsActivity.confirmWatchSignOut(cloud: WatchCloud) {
    if (!cloud.isSignedIn()) {
        showStatusMsg(
            I18n.resourceString(this, R.string.message_cloud_sign_in_instructions, cloud.name())
        )
        return
    }
    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(
            I18n.resourceString(this, R.string.message_cloud_sign_out_question, cloud.name())
        )!!
        .setMessage(
            I18n.resourceString(this, R.string.message_cloud_sign_out_details, cloud.name())
        )!!
        .setPositiveButton(
            I18n.resourceString(this@confirmWatchSignOut, R.string.text_sign_out),
            { d, w ->
                Thread(
                        {
                            cloud.signOut() // tells the server too, so it can take a moment
                            runOnUiThread({
                                if (isFinishing()) return@runOnUiThread
                                refreshAll()
                                showStatusMsg(
                                    I18n.resourceString(
                                        this@confirmWatchSignOut,
                                        R.string.message_cloud_signed_out,
                                        cloud.name(),
                                    )
                                )
                            })
                        },
                        "watch-sign-out",
                    )
                    .start()
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@confirmWatchSignOut, R.string.text_cancel),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.showAdbModeSelectorDialog() {
    val curMode = LocalAdb.getAdbMode(this)
    val wifiSupported = AdbWifi.isSupported
    val optList = ArrayList<String?>()
    optList.add(
        ((if (curMode == LocalAdb.ADB_MODE_SECURE_CLOSE) "✓ " else "   ") +
            I18n.resourceString(
                this@showAdbModeSelectorDialog,
                R.string.text_secure_mode_grant_write_secure_settings,
            ))
    )
    optList.add(
        ((if (curMode == LocalAdb.ADB_MODE_PERSISTENT) "✓ " else "   ") +
            I18n.resourceString(
                this@showAdbModeSelectorDialog,
                R.string.settings_adb_mode_persistent_port,
            ))
    )
    if (wifiSupported) {
        optList.add(
            ((if (curMode == LocalAdb.ADB_MODE_WIFI) "✓ " else "   ") +
                I18n.resourceString(this@showAdbModeSelectorDialog, R.string.settings_adb_mode_wifi_opt))
        )
    }
    val opts = optList.toTypedArray<String?>()
    GlassChoices(
            this,
            I18n.resourceString(this@showAdbModeSelectorDialog, R.string.text_adb_operating_mode_1c02d4),
        )
        .setItems(
            opts,
            { d, which ->
                if (wifiSupported && which == 2) {
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_WIFI)
                    refreshAll()
                    LocalAdb.probePortAsync(
                        this,
                        { runOnUiThread(Runnable({ this.refreshAll() })) },
                    )
                    AdbWifi.showPairingDialog(
                        this,
                        {
                            LocalAdb.probePortAsync(
                                this,
                                { runOnUiThread(Runnable({ this.refreshAll() })) },
                            )
                            refreshAll()
                        },
                    )
                    return@setItems
                }
                val nextMode =
                    if ((which == 1)) LocalAdb.ADB_MODE_PERSISTENT
                    else LocalAdb.ADB_MODE_SECURE_CLOSE
                if (
                    (nextMode == LocalAdb.ADB_MODE_PERSISTENT &&
                        !LocalAdb.isUsbAdbSettingEnabled(this))
                ) {
                    dialog(
                            I18n.resourceString(
                                this@showAdbModeSelectorDialog,
                                R.string.text_enable_adb_for_persistent_mode,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@showAdbModeSelectorDialog,
                                R.string.text_adb_debugging_is_currently_turned_off_pe,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(
                                this@showAdbModeSelectorDialog,
                                R.string.text_enable_adb_switch,
                            ),
                            { d2, w2 ->
                                val progress =
                                    dialog(
                                            I18n.resourceString(
                                                this@showAdbModeSelectorDialog,
                                                R.string.text_turning_on_adb,
                                            )
                                        )!!
                                        .setMessage(
                                            I18n.resourceString(
                                                this@showAdbModeSelectorDialog,
                                                R.string
                                                    .text_enabling_adb_debugging_and_switching_to,
                                            )
                                        )!!
                                        .setCancelable(false)!!
                                        .create()
                                progress!!.show()
                                LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_PERSISTENT)
                                LocalAdb.enableAdbPort(
                                    this,
                                    { success, msg ->
                                        runOnUiThread({
                                            if (isFinishing()) return@runOnUiThread
                                            try {
                                                progress.dismiss()
                                            } catch (ignored: Throwable) {}

                                            LocalAdb.setAdbMode(
                                                this,
                                                LocalAdb.ADB_MODE_PERSISTENT,
                                            )
                                            refreshAll()
                                            LocalAdb.probePortAsync(
                                                this,
                                                {
                                                    runOnUiThread(
                                                        Runnable({ this.refreshAll() })
                                                    )
                                                },
                                            )
                                            if (list != null) {
                                                list!!.postDelayed(
                                                    Runnable({ this.refreshAll() }),
                                                    500,
                                                )
                                            }
                                            if (success) {
                                                showStatusMsg(
                                                    I18n.resourceString(
                                                        this@showAdbModeSelectorDialog,
                                                        R.string
                                                            .text_adb_enabled_and_switched_to_persistent_a,
                                                    )
                                                )
                                            } else {
                                                dialog(
                                                        I18n.resourceString(
                                                            this@showAdbModeSelectorDialog,
                                                            R.string.text_turn_on_adb_debugging,
                                                        )
                                                    )!!
                                                    .setMessage(
                                                        I18n.resourceString(
                                                            this@showAdbModeSelectorDialog,
                                                            R.string
                                                                .text_open_developer_options_and_turn_on_usb_d_c22f55,
                                                        )
                                                    )!!
                                                    .setPositiveButton(
                                                        I18n.resourceString(
                                                            this@showAdbModeSelectorDialog,
                                                            R.string.text_open_developer_options,
                                                        ),
                                                        { d3, w3 ->
                                                            val dev =
                                                                Intent(
                                                                    Settings
                                                                        .ACTION_APPLICATION_DEVELOPMENT_SETTINGS
                                                                )
                                                            if (!Suggestions.start(this, dev)) {
                                                                val about =
                                                                    Intent(
                                                                        Settings
                                                                            .ACTION_DEVICE_INFO_SETTINGS
                                                                    )
                                                                if (
                                                                    !Suggestions.start(
                                                                        this,
                                                                        about,
                                                                    )
                                                                ) {
                                                                    Suggestions.start(
                                                                        this,
                                                                        Intent(
                                                                            Settings
                                                                                .ACTION_SETTINGS
                                                                        ),
                                                                    )
                                                                }
                                                            }
                                                        },
                                                    )!!
                                                    .setNegativeButton(
                                                        I18n.resourceString(
                                                            this@showAdbModeSelectorDialog,
                                                            R.string.text_cancel,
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
                            I18n.resourceString(this@showAdbModeSelectorDialog, R.string.text_cancel),
                            null,
                        )!!
                        .show()
                    return@setItems
                }
                LocalAdb.setAdbMode(this, nextMode)
                refreshAll()
                if (nextMode == LocalAdb.ADB_MODE_PERSISTENT) {
                    LocalAdb.probePortAsync(
                        this,
                        { runOnUiThread(Runnable({ this.refreshAll() })) },
                    )
                }
                if (nextMode == LocalAdb.ADB_MODE_SECURE_CLOSE) {
                    showStatusMsg(
                        I18n.resourceString(
                            this@showAdbModeSelectorDialog,
                            R.string.text_secure_mode_selected_adb_will_grant_writ,
                        )
                    )
                } else {
                    showStatusMsg(
                        I18n.resourceString(
                            this@showAdbModeSelectorDialog,
                            R.string.text_persistent_adb_mode_selected_port_5555_s,
                        )
                    )
                }
            },
        )
        .setNegativeButton(
            I18n.resourceString(this@showAdbModeSelectorDialog, R.string.text_cancel),
            null,
        )
        .show()
}

internal fun SettingsActivity.confirmCloseAdbPort() {
    dialog(
            I18n.resourceString(
                this@confirmCloseAdbPort,
                R.string.text_close_adb_disable_port_5555,
            )
        )!!
        .setMessage(
            I18n.resourceString(
                this@confirmCloseAdbPort,
                R.string.message_this_runs_settings_put_global_adb_enabled_0_over,
            )
        )!!
        .setPositiveButton(
            I18n.resourceString(this@confirmCloseAdbPort, R.string.text_close_adb_now),
            { d, w ->
                if (LocalAdb.getAdbMode(this) != LocalAdb.ADB_MODE_SECURE_CLOSE) {
                    LocalAdb.setAdbMode(this, LocalAdb.ADB_MODE_SECURE_CLOSE)
                }
                val progress =
                    dialog(
                            I18n.resourceString(
                                this@confirmCloseAdbPort,
                                R.string.text_closing_adb,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@confirmCloseAdbPort,
                                R.string.text_running_settings_put_global_adb_enabled,
                            )
                        )!!
                        .setCancelable(false)!!
                        .create()
                progress!!.show()
                LocalAdb.closeAdbPort(
                    this,
                    { success, msg ->
                        runOnUiThread({
                            if (isFinishing()) return@runOnUiThread
                            try {
                                progress.dismiss()
                            } catch (ignored: Throwable) {}

                            refreshAll()
                            showStatusMsg(msg)
                        })
                    },
                )
            },
        )!!
        .setNeutralButton(
            I18n.resourceString(this@confirmCloseAdbPort, R.string.text_developer_options),
            { d, w ->
                val dev = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                if (!Suggestions.start(this, dev)) {
                    Suggestions.start(this, Intent(Settings.ACTION_SETTINGS))
                }
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@confirmCloseAdbPort, R.string.text_cancel),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.confirmRevokeAllPermissions() {
    dialog(
            I18n.resourceString(
                this@confirmRevokeAllPermissions,
                R.string.text_remove_revoke_all_permissions_0a9dac,
            )
        )!!
        .setMessage(
            I18n.resourceString(
                this@confirmRevokeAllPermissions,
                R.string.text_this_will_disable_keep_alive_and_remove,
            )
        )!!
        .setPositiveButton(
            I18n.resourceString(this@confirmRevokeAllPermissions, R.string.text_revoke_all_permissions),
            { d, w ->
                val progress =
                    dialog(
                            I18n.resourceString(
                                this@confirmRevokeAllPermissions,
                                R.string.text_revoking_permissions,
                            )
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this@confirmRevokeAllPermissions,
                                R.string.text_revoking_all_permissions,
                            )
                        )!!
                        .setCancelable(false)!!
                        .create()
                progress!!.show()
                LocalAdb.revokeAllPermissions(
                    this,
                    { success, msg ->
                        runOnUiThread({
                            if (isFinishing()) return@runOnUiThread
                            try {
                                progress.dismiss()
                            } catch (ignored: Throwable) {}

                            refreshAll()
                            if (list != null) {
                                list!!.postDelayed(Runnable({ this.refreshAll() }), 350)
                                list!!.postDelayed(Runnable({ this.refreshAll() }), 900)
                            }
                            showStatusMsg(msg)
                        })
                    },
                )
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@confirmRevokeAllPermissions, R.string.text_cancel),
            null,
        )!!
        .show()
}

// ================================================================ Native Right-Side Sub-Menus

internal fun SettingsActivity.backSubMenuRow() {
    row(
        (if (I18n.isRtl(this)) "\u2192  " else "\u2190  ") +
            I18n.resourceString(this@backSubMenuRow, R.string.text_back),
        { "" },
        Runnable({ this.closeSubMenu() }),
    )
}

internal fun SettingsActivity.renderSubMenu(subId: String?) {
    if (subId == null) return
    if ("dock_size" == subId) {
        subMenuDockSize()
    } else if ("home_dashboard" == subId) {
        subMenuHomeDashboard()
    } else if ("releases_countries" == subId) {
        subMenuReleasesCountries()
    } else if ("news_country" == subId) {
        subMenuNewsCountry()
    } else if ("prayer_location" == subId) {
        subMenuPrayerLocation()
    } else if ("cp_inputs_mgr" == subId) {
        subMenuControlPanelInputs()
    } else if ("cp_notif_hidden_apps" == subId) {
        subMenuNotificationHiddenApps()
    } else if ("applock_mgr" == subId) {
        subMenuAppLock()
    } else if ("search_apps" == subId) {
        subMenuSearchApps()
    } else if (subId.startsWith("custom_wall:")) {
        subMenuCustomWallpaper(subId.substring("custom_wall:".length))
    } else if ("ambient_themes" == subId) {
        subMenuAmbientThemes()
    } else if ("lock_screen_settings" == subId) {
        subMenuLockScreenSettings()
    } else if ("weather_source" == subId) {
        subMenuWeatherSource()
    } else if ("top_shelf" == subId) {
        subMenuTopShelf()
    } else if ("nuvio_apps" == subId) {
        subMenuNuvioApps()
    } else if (subId.startsWith("profile_actions:")) {
        subMenuProfileActions(subId.substring("profile_actions:".length))
    } else if (subId.startsWith("cp_app:")) {
        subMenuControlPanelApps(subId.substring("cp_app:".length))
    } else if (subId.startsWith("cp_act:")) {
        val rest = subId.substring("cp_act:".length)
        val colon = rest.indexOf(':')
        if (colon > 0) {
            subMenuControlPanelActivities(rest.substring(0, colon), rest.substring(colon + 1))
        }
    } else if (subId.startsWith("bm_key:")) {
        try {
            val code = Integer.parseInt(subId.substring("bm_key:".length))
            subMenuButtonKey(code)
        } catch (ignored: NumberFormatException) {
            closeSubMenu()
        }
    } else if (subId.startsWith("bm_tap:")) {
        val rest = subId.substring("bm_tap:".length)
        val colon = rest.indexOf(':')
        if (colon > 0) {
            try {
                val code = Integer.parseInt(rest.substring(0, colon))
                val tap = Integer.parseInt(rest.substring(colon + 1))
                subMenuButtonTapTarget(code, tap)
            } catch (ignored: NumberFormatException) {
                closeSubMenu()
            }
        }
    } else if ("default_home" == subId) {
        subMenuDefaultHome()
    } else if ("check_permissions" == subId) {
        subMenuCheckPermissions()
    } else if ("cyt_models" == subId) {
        subMenuCytModels()
    } else if ("cyt_models_all" == subId) {
        subMenuCytAllModels()
    } else if ("cyt_models_scan" == subId) {
        subMenuCytScannedModels()
    } else if ("cyt_debloat" == subId) {
        subMenuCytDebloat()
    } else if ("cyt_launchers" == subId) {
        subMenuCytSystemLaunchers()
    } else if ("cyt_manual" == subId) {
        subMenuCytManualDebloat()
    } else if ("cyt_saved" == subId) {
        subMenuCytSavedDisabled()
    } else if ("cyt_restore" == subId) {
        subMenuCytRestore()
    }
}

internal fun SettingsActivity.subMenuDockSize() {
    screen!!.heading = I18n.resourceString(this@subMenuDockSize, R.string.text_dock_size)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuDockSize, R.string.text_dock_scale_50_to_50))
    val curPct = Scenes.getDockScalePercent(this)
    val curRows = Scenes.getDockRows(this)
    val steps = intArrayOf(50, 60, 70, 80, 90, 100, 110, 120, 130, 140, 150)
    for (i in steps.indices) {
        val pct = steps[i]
        val diff = pct - 100
        val maxApps = SceneHome.computeDockMaxApps(this, pct, curRows, true)
        val label: String?
        if (diff == 0) {
            label =
                "100% (" +
                    I18n.resourceString(this@subMenuDockSize, R.string.text_default) +
                    ")"
        } else if (diff > 0) {
            label = pct.toString() + "% (+" + diff + "%)"
        } else {
            label = pct.toString() + "% (" + diff + "%)"
        }
        val capNote = I18n.resourceString(this, R.string.settings_dock_max_apps, maxApps)
        val sub =
            (capNote +
                " · " +
                (if (diff > 0)
                    I18n.resourceString(
                        this@subMenuDockSize,
                        R.string.settings_dock_larger_sub,
                    )
                else
                    (if (diff < 0)
                        I18n.resourceString(
                            this@subMenuDockSize,
                            R.string.text_smaller_more_compact_dock,
                        )
                    else
                        I18n.resourceString(
                            this@subMenuDockSize,
                            R.string.text_standard_apple_tvos_dock_size,
                        ))))
        choiceRow(
            label,
            sub,
            curPct == pct,
            {
                Scenes.setDockScalePercent(this, pct)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(this, R.string.settings_dock_size_set_max, pct, maxApps)
                )
            },
        )
    }
}
