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
import com.techgenius.tvoslauncher.SettingsActivity.Companion.CYT_PAGE_SIZE
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.setDefaultLauncherViaAdb
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.dialog
import com.techgenius.tvoslauncher.clean.fetchInstalledPackages
import com.techgenius.tvoslauncher.clean.findHardwareMatches
import com.techgenius.tvoslauncher.clean.findPackageSimilarityMatches
import com.techgenius.tvoslauncher.clean.getSelectedModelSlug
import com.techgenius.tvoslauncher.clean.getSystemLaunchersSummary
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.subMenuProfileActions(profileId: String?) {
    var found: Profiles.Profile? = null
    var idx = 0
    val all = Profiles.list(this)
    for (i in all.indices) {
        if (all.get(i)!!.id == profileId) {
            found = all.get(i)
            idx = i
            break
        }
    }
    if (found == null) {
        closeSubMenu()
        return
    }
    val p = found
    val rowIdx = idx
    val dispName = I18n.profileName(this, p.name)
    screen!!.heading = dispName
    backSubMenuRow()
    section(dispName)
    row(
        Profiles.switchLabel(this, dispName),
        {
            if (Profiles.current(this)!!.id == p.id)
                I18n.resourceString(this@subMenuProfileActions, R.string.text_active_60b543)
            else chev()
        },
        {
            PinLock.guardProfileSwitch(
                this,
                p,
                false,
                {
                    Profiles.setCurrent(this, p.id)
                    closeSubMenu()
                },
            )
        },
    )
    row(
        I18n.resourceString(this@subMenuProfileActions, R.string.text_rename_e8372b),
        { chev() },
        { promptRenamePerson(p, rowIdx) },
    )
    if (!PinLock.hasProfilePin(this, p.id)) {
        row(
            I18n.resourceString(this@subMenuProfileActions, R.string.profile_pin_set),
            { I18n.resourceString(this@subMenuProfileActions, R.string.status_off) },
            {
                PinLock.promptSetPin(
                    this,
                    I18n.resourceString(
                        this@subMenuProfileActions,
                        R.string.profile_pin_set_title,
                        dispName,
                    ),
                    { pin ->
                        PinLock.setProfilePin(this, p.id, pin)
                        rebuildMainRows()
                        showStatusMsg(
                            I18n.resourceString(
                                this@subMenuProfileActions,
                                R.string.profile_pin_saved,
                            )
                        )
                    },
                )
            },
        )
    } else {
        row(
            I18n.resourceString(this@subMenuProfileActions, R.string.profile_pin_change),
            { I18n.resourceString(this@subMenuProfileActions, R.string.status_on) },
            {
                PinLock.promptVerifyPin(
                    this,
                    dispName,
                    I18n.resourceString(this@subMenuProfileActions, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                    {
                        PinLock.promptSetPin(
                            this,
                            I18n.resourceString(
                                this@subMenuProfileActions,
                                R.string.profile_pin_change,
                            ),
                            { newPin ->
                                PinLock.setProfilePin(this, p.id, newPin)
                                showStatusMsg(
                                    I18n.resourceString(
                                        this@subMenuProfileActions,
                                        R.string.profile_pin_saved,
                                    )
                                )
                            },
                        )
                    },
                )
            },
        )
        row(
            I18n.resourceString(this@subMenuProfileActions, R.string.profile_pin_remove),
            { "" },
            {
                PinLock.promptVerifyPin(
                    this,
                    dispName,
                    I18n.resourceString(this@subMenuProfileActions, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                    {
                        PinLock.clearProfilePin(this, p.id)
                        rebuildMainRows()
                        showStatusMsg(
                            I18n.resourceString(
                                this@subMenuProfileActions,
                                R.string.profile_pin_removed,
                            )
                        )
                    },
                )
            },
        )
    }
    if (all.size > 1) {
        row(
            I18n.resourceString(this@subMenuProfileActions, R.string.text_remove_person),
            { "" },
            {
                val doDel = Runnable {
                    Profiles.delete(this, p.id)
                    closeSubMenu()
                }
                if (PinLock.hasProfilePin(this, p.id)) {
                    PinLock.promptVerifyPin(
                        this,
                        dispName,
                        I18n.resourceString(
                            this@subMenuProfileActions,
                            R.string.pin_enter_current_sub,
                        ),
                        { pin -> PinLock.verifyProfilePin(this, p.id, pin) },
                        doDel,
                    )
                } else {
                    doDel.run()
                }
            },
        )
    }
}

internal fun SettingsActivity.subMenuButtonKey(keyCode: Int) {
    val keyName = ButtonMapper.keyLabel(this, keyCode)
    screen!!.heading = keyName!!
    backSubMenuRow()
    section(
        keyName + " — " + I18n.resourceString(this@subMenuButtonKey, R.string.text_tap_actions)
    )

    val taps =
        intArrayOf(ButtonMapper.TAP_SINGLE, ButtonMapper.TAP_DOUBLE, ButtonMapper.TAP_TRIPLE)
    for (tap in taps) {
        val t = tap
        row(
            ButtonMapper.tapTypeLabel(this, t),
            { ButtonMapper.targetLabel(this, ButtonMapper.getTarget(this, keyCode, t)) },
            { openSubMenu("bm_tap:" + keyCode + ":" + t) },
        )
    }

    if (ButtonMapper.hasAnyMapping(this, keyCode)) {
        section(I18n.resourceString(this@subMenuButtonKey, R.string.text_remove_7e2800))
        row(
            "🗑  " +
                I18n.resourceString(this@subMenuButtonKey, R.string.text_remove_button_remap),
            { "" },
            {
                ButtonMapper.removeMapping(this, keyCode)
                closeSubMenu()
                showStatusMsg(ButtonMapper.removedMappingMessage(this, keyName))
            },
        )
    }
}

internal fun SettingsActivity.subMenuButtonTapTarget(keyCode: Int, tapCount: Int) {
    val keyName = ButtonMapper.keyLabel(this, keyCode)
    val tapName = ButtonMapper.tapTypeLabel(this, tapCount)
    val current = ButtonMapper.getTarget(this, keyCode, tapCount)
    screen!!.heading = keyName + " · " + tapName
    backSubMenuRow()

    section(I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_built_in_actions))
    choiceRow(
        "🚫  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_none_no_action),
        null,
        current.isEmpty(),
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, "")
            closeSubMenu()
        },
    )
    choiceRow(
        "🎛  " +
            I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_control_panel_overlay),
        null,
        ButtonMapper.TARGET_CONTROL_PANEL == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_CONTROL_PANEL)
            closeSubMenu()
        },
    )
    choiceRow(
        "🗂  " +
            I18n.resourceString(
                this@subMenuButtonTapTarget,
                R.string.text_recent_apps_switcher_overlay,
            ),
        null,
        ButtonMapper.TARGET_RECENT_APPS == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_RECENT_APPS)
            closeSubMenu()
        },
    )
    choiceRow(
        "📺  " + I18n.resourceString(this, R.string.text_bm_inputs_overlay),
        I18n.resourceString(
            this@subMenuButtonTapTarget,
            R.string.text_switch_tv_hdmi_inputs_on_screen_even_if,
        ),
        ButtonMapper.TARGET_INPUTS_OVERLAY == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_INPUTS_OVERLAY)
            closeSubMenu()
        },
    )
    choiceRow(
        "⊞  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.bm_open_all_apps),
        null,
        ButtonMapper.TARGET_ALL_APPS == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_ALL_APPS)
            closeSubMenu()
        },
    )
    choiceRow(
        "🌙  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_ambient_mode_standby),
        null,
        ButtonMapper.TARGET_AMBIENT == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_AMBIENT)
            closeSubMenu()
        },
    )
    choiceRow(
        "🔒  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_lock_screen),
        null,
        ButtonMapper.TARGET_LOCK_SCREEN == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_LOCK_SCREEN)
            closeSubMenu()
        },
    )
    choiceRow(
        "⏻  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_power_off_screen_off),
        null,
        ButtonMapper.TARGET_POWER_OFF == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_POWER_OFF)
            closeSubMenu()
        },
    )
    choiceRow(
        "↻  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.bm_reboot_device),
        null,
        ButtonMapper.TARGET_REBOOT == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_REBOOT)
            closeSubMenu()
        },
    )
    choiceRow(
        "⏻  " + I18n.resourceString(this@subMenuButtonTapTarget, R.string.bm_power_off_shutdown),
        null,
        ButtonMapper.TARGET_SHUTDOWN == current,
        {
            ButtonMapper.setTarget(this, keyCode, tapCount, ButtonMapper.TARGET_SHUTDOWN)
            closeSubMenu()
        },
    )
    choiceRow(
        "⌨  " +
            I18n.resourceString(
                this@subMenuButtonTapTarget,
                R.string.text_send_key_code_remote_media_system,
            ),
        if (current.startsWith(ButtonMapper.TARGET_KEYCODE_PREFIX))
            ButtonMapper.targetLabel(this, current)
        else
            I18n.resourceString(
                this@subMenuButtonTapTarget,
                R.string.text_send_any_android_keyevent_keycode_withou,
            ),
        current.startsWith(ButtonMapper.TARGET_KEYCODE_PREFIX),
        {
            ButtonMapper.showSendKeyCodePickerDialog(
                this,
                keyCode,
                tapCount,
                Runnable({ this.closeSubMenu() }),
            )
        },
    )

    section(I18n.resourceString(this@subMenuButtonTapTarget, R.string.text_installed_apps))
    val pm = getPackageManager()
    val seenPkgs = HashSet<String?>()
    val appPairs = ArrayList<Array<String?>?>()
    val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
    for (cat in cats) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
        for (ri in pm!!.queryIntentActivities(q, 0)) {
            if (ri!!.activityInfo == null) continue
            val pkg = ri.activityInfo!!.packageName
            if (pkg == getPackageName() || seenPkgs.contains(pkg)) continue
            seenPkgs.add(pkg)
            val appLabel = ri.loadLabel(pm).toString()
            appPairs.add(
                arrayOf<String?>(appLabel, ButtonMapper.TARGET_APP_PREFIX + pkg!!, pkg)
            )
        }
    }
    Collections.sort<Array<String?>?>(
        appPairs,
        { x, y -> x!![0]!!.compareTo(y!![0]!!, ignoreCase = true) },
    )
    for (pair in appPairs) {
        val appLabel = pair!![0]
        val targetVal = pair[1]
        val pkg = pair[2]
        choiceRow(
            appLabel,
            pkg,
            targetVal == current,
            {
                ButtonMapper.setTarget(this, keyCode, tapCount, targetVal)
                closeSubMenu()
            },
        )
    }
}

internal fun SettingsActivity.subMenuDefaultHome() {
    screen!!.heading =
        I18n.resourceString(this@subMenuDefaultHome, R.string.text_default_home_screen_57e442)
    backSubMenuRow()
    section(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_default_launcher_setup_tcl_philips_googl,
        )
    )

    twoLineRow(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_1_set_tvos_launcher_as_default_via_local,
        ),
        {
            if (Perms.isDefaultHome(this))
                I18n.resourceString(this@subMenuDefaultHome, R.string.text_active_60b543)
            else
                I18n.resourceString(
                    this@subMenuDefaultHome,
                    R.string.text_run_role_home_set_home_activity,
                )
        },
        {
            val progress =
                dialog(
                        I18n.resourceString(
                            this@subMenuDefaultHome,
                            R.string.text_setting_default_launcher,
                        )
                    )!!
                    .setMessage(
                        I18n.resourceString(
                            this@subMenuDefaultHome,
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

                        refreshAll()
                        showStatusMsg(msg)
                    })
                },
            )
        },
    )

    twoLineRow(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_2_disable_system_launchers_google_tv_and,
        ),
        { CleanYourTv.getSystemLaunchersSummary(this) },
        { openSubMenu("cyt_launchers") },
    )

    twoLineRow(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_3_fix_home_button_via_accessibility_butt,
        ),
        {
            if (ButtonMapper.isHomeFixEnabled(this))
                I18n.resourceString(
                    this@subMenuDefaultHome,
                    R.string.text_on_pressing_home_launches_tvos_launcher,
                )
            else
                I18n.resourceString(
                    this@subMenuDefaultHome,
                    R.string.text_off_tap_to_enable_home_button_remap,
                )
        },
        {
            val next = !ButtonMapper.isHomeFixEnabled(this)
            ButtonMapper.setHomeFixEnabled(this, next)
            rebuildMainRows()
            showStatusMsg(
                if (next)
                    I18n.resourceString(
                        this@subMenuDefaultHome,
                        R.string.text_home_button_fix_enabled_5232e5,
                    )
                else
                    I18n.resourceString(
                        this@subMenuDefaultHome,
                        R.string.text_home_button_fix_disabled,
                    )
            )
        },
    )

    twoLineRow(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_4_open_android_system_home_settings,
        ),
        {
            I18n.resourceString(
                this@subMenuDefaultHome,
                R.string.text_open_system_selector_if_supported_by_tv,
            )
        },
        { Perms.openSystemHomeSettingsUi(this) },
    )

    infoNote(
        I18n.resourceString(
            this@subMenuDefaultHome,
            R.string.text_on_tcl_and_philips_android_11_12_tvs_the,
        )
    )
}

internal fun SettingsActivity.subMenuCheckPermissions() {
    screen!!.heading =
        I18n.resourceString(this@subMenuCheckPermissions, R.string.text_check_permissions)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuCheckPermissions, R.string.text_permission_status))

    row(
        I18n.resourceString(
            this@subMenuCheckPermissions,
            R.string.text_grant_all_permissions_via_local_adb,
        ),
        { I18n.resourceString(this@subMenuCheckPermissions, R.string.text_grant_all) },
        Runnable({ this.pairOrRepairAdb() }),
    )

    row(
        I18n.resourceString(this@subMenuCheckPermissions, R.string.text_default_home_screen_3e8523),
        {
            if (Perms.isDefaultHome(this))
                "✓  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_active_60b543)
            else "✗  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_not_set)
        },
        { openSubMenu("default_home") },
    )

    row(
        I18n.resourceString(
            this@subMenuCheckPermissions,
            R.string.text_button_mapper_control_panel_accessibilit,
        ),
        {
            if (ButtonMapper.isServiceEnabled(this))
                "✓  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_active_60b543)
            else
                "✗  " +
                    I18n.resourceString(this@subMenuCheckPermissions, R.string.text_disabled_62ff42)
        },
        {
            val acc = Perms.accessibilityScreen(this)
            if (acc == null || !Suggestions.start(this, acc)) {
                pairOrRepairAdb()
            }
        },
    )

    row(
        I18n.resourceString(
            this@subMenuCheckPermissions,
            R.string.text_continue_watching_dnd_notification_acces,
        ),
        {
            if (Perms.hasListener(this))
                "✓  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_allowed)
            else "✗  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_not_allowed)
        },
        { Perms.requestListener(this) },
    )

    row(
        I18n.resourceString(this@subMenuCheckPermissions, R.string.text_wi_fi_name_location),
        {
            if (Perms.hasLocation(this))
                "✓  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_allowed)
            else "✗  " + I18n.resourceString(this@subMenuCheckPermissions, R.string.text_not_allowed)
        },
        { Perms.requestLocation(this) },
    )
}

// ---------------- CleanYourTV Native Right-Side Sub-Menus ----------------

internal fun SettingsActivity.subMenuCytModels() {
    val modelCount = CleanYourTv.loadIndex(this).size
    val hw = CleanYourTv.findHardwareMatches(this)
    screen!!.heading =
        I18n.resourceString(this@subMenuCytModels, R.string.text_choose_tv_model_eb4b40)
    backSubMenuRow()

    section(I18n.resourceString(this@subMenuCytModels, R.string.text_actions))
    twoLineRow(
        I18n.resourceString(
            this@subMenuCytModels,
            R.string.text_scan_installed_system_apps_via_adb,
        ),
        {
            I18n.resourceString(
                this@subMenuCytModels,
                R.string.text_pull_full_app_list_from_adb_and_match_mo_795599,
            )
        },
        {
            cytScannedMatches = null
            openSubMenu("cyt_models_scan")
        },
    )
    twoLineRow(
        I18n.resourceString(
            this@subMenuCytModels,
            R.string.message_browse_search_all_1_s_tv_models,
            modelCount,
        ),
        {
            I18n.resourceString(
                this@subMenuCytModels,
                R.string.text_view_or_filter_the_complete_list_of_supp,
            )
        },
        {
            cytModelFilterQuery = ""
            openSubMenu("cyt_models_all")
        },
    )

    val currentSlug = CleanYourTv.getSelectedModelSlug(this)
    section(
        I18n.resourceString(this@subMenuCytModels, R.string.text_matching_models_for) +
            hw.deviceDescription!!
    )
    if (hw.candidates!!.isEmpty()) {
        infoNote(
            I18n.resourceString(
                this,
                if (hw.deviceDescription.isEmpty()) R.string.cyt_no_direct_model_empty
                else R.string.cyt_no_direct_model,
                hw.deviceDescription,
            )
        )
    } else {
        for (m in hw.candidates) {
            val entry = m!!.entry
            val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
            choiceRow(
                entry.title,
                "[" + entry.slug + "]  •  " + m.reason,
                isCurrent,
                { selectCytModelAndProceed(entry) },
            )
        }
    }
}

internal fun SettingsActivity.subMenuCytScannedModels() {
    val modelCount = CleanYourTv.loadIndex(this).size
    screen!!.heading =
        I18n.resourceString(
            this@subMenuCytScannedModels,
            R.string.text_models_by_system_app_similarity,
        )
    backSubMenuRow()

    if (cytScannedMatches == null) {
        if (!cytScanningApps) {
            cytScanningApps = true
            Thread(
                    {
                        val installed = CleanYourTv.fetchInstalledPackages(this, null, null)
                        val matches = CleanYourTv.findPackageSimilarityMatches(this, installed)
                        runOnUiThread({
                            cytScanningApps = false
                            cytScannedCount = installed.size
                            cytScannedMatches = matches
                            if (!isFinishing() && "cyt_models_scan" == activeSubMenu) {
                                rebuildMainRows()
                            }
                        })
                    },
                    "cyt-submenu-scan",
                )
                .start()
        }
        infoNote(
            I18n.resourceString(
                this@subMenuCytScannedModels,
                R.string.message_scanning_installed_system_packages_over_adb_and,
                modelCount,
            )
        )
        return
    }

    section(I18n.resourceString(this, R.string.cyt_closest_matches_scanned, cytScannedCount))
    val currentSlug = CleanYourTv.getSelectedModelSlug(this)
    for (m in cytScannedMatches!!) {
        val entry = m!!.entry
        val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
        choiceRow(
            entry.title,
            "[" + entry.slug + "]  •  " + m.reason,
            isCurrent,
            { selectCytModelAndProceed(entry) },
        )
    }
}

internal fun SettingsActivity.subMenuCytAllModels() {
    val modelCount = CleanYourTv.loadIndex(this).size
    screen!!.heading =
        I18n.resourceString(
            this@subMenuCytAllModels,
            R.string.message_all_1_s_tv_models,
            modelCount,
        )
    backSubMenuRow()

    row(
        I18n.resourceString(
            this@subMenuCytAllModels,
            R.string.text_search_filter_by_brand_or_model,
        ),
        {
            if (cytModelFilterQuery!!.isEmpty())
                I18n.resourceString(this, R.string.cyt_all_count, modelCount)
            else "\"" + cytModelFilterQuery + "\""
        },
        Runnable({ this.promptCytModelFilter() }),
    )
    if (!cytModelFilterQuery!!.isEmpty()) {
        row(
            I18n.resourceString(this@subMenuCytAllModels, R.string.text_clear_filter_show_all),
            { "" },
            {
                cytModelFilterQuery = ""
                cytAllModelsPage = 0
                rebuildMainRows()
            },
        )
    } else {
        section(I18n.resourceString(this@subMenuCytAllModels, R.string.text_quick_brand_filters))
        val brands =
            arrayOf<Array<String?>?>(
                arrayOf<String?>("TCL / FFALCON / Thomson", "tcl"),
                arrayOf<String?>("Philips / TPVision", "philips"),
                arrayOf<String?>("Sony Bravia", "sony"),
                arrayOf<String?>("Xiaomi / Mi TV / Redmi", "xiaomi"),
                arrayOf<String?>("Hisense / Toshiba", "hisense"),
                arrayOf<String?>("Skyworth / Coocaa / Strong", "skyworth"),
            )
        for (b in brands) {
            val bLabel = b!![0]
            val bQuery = b[1]
            row(
                "🏷  " + bLabel!!,
                { I18n.resourceString(this@subMenuCytAllModels, R.string.text_filter_bf262c) },
                {
                    cytModelFilterQuery = bQuery
                    cytAllModelsPage = 0
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
    }

    val all = CleanYourTv.loadIndex(this)
    val q = cytModelFilterQuery!!.trim({ it <= ' ' }).lowercase(java.util.Locale.US)
    val filtered = ArrayList<CleanYourTv.ModelEntry?>()
    for (m in all) {
        if (
            (q.isEmpty() ||
                m!!.slug!!.lowercase(java.util.Locale.US).contains(q) ||
                m.title!!.lowercase(java.util.Locale.US).contains(q) ||
                m.headerMeta!!.lowercase(java.util.Locale.US).contains(q))
        ) {
            filtered.add(m)
        }
    }

    val total = filtered.size
    val totalPages = Math.max(1, (total + CYT_PAGE_SIZE - 1) / CYT_PAGE_SIZE)
    if (cytAllModelsPage >= totalPages) cytAllModelsPage = totalPages - 1
    if (cytAllModelsPage < 0) cytAllModelsPage = 0
    val start = cytAllModelsPage * CYT_PAGE_SIZE
    val end = Math.min(total, start + CYT_PAGE_SIZE)

    if (totalPages > 1) {
        section(
            I18n.resourceString(
                this,
                R.string.cyt_page_range,
                cytAllModelsPage + 1,
                totalPages,
                start + 1,
                end,
                total,
            )
        )
        if (cytAllModelsPage > 0) {
            row(
                "⬅  " + I18n.resourceString(this@subMenuCytAllModels, R.string.text_previous_page),
                { (cytAllModelsPage).toString() + " / " + totalPages },
                {
                    cytAllModelsPage--
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
        if (cytAllModelsPage + 1 < totalPages) {
            row(
                I18n.resourceString(this@subMenuCytAllModels, R.string.text_next_page) + "  ➡",
                { (cytAllModelsPage + 2).toString() + " / " + totalPages },
                {
                    cytAllModelsPage++
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
    }

    val currentSlug = CleanYourTv.getSelectedModelSlug(this)
    section(I18n.resourceString(this, R.string.cyt_models_count, total))
    for (i in start until end) {
        val entry = filtered.get(i)
        val isCurrent = entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
        choiceRow(
            entry.title,
            "[" +
                entry.slug +
                "]  •  " +
                entry.packages!!.size +
                " " +
                I18n.resourceString(this@subMenuCytAllModels, R.string.text_packages),
            isCurrent,
            { selectCytModelAndProceed(entry) },
        )
    }

    if (totalPages > 1) {
        section(I18n.resourceString(this@subMenuCytAllModels, R.string.text_page_navigation))
        if (cytAllModelsPage + 1 < totalPages) {
            row(
                I18n.resourceString(this@subMenuCytAllModels, R.string.text_next_page) + "  ➡",
                {
                    I18n.resourceString(
                        this,
                        R.string.cyt_page_number,
                        cytAllModelsPage + 2,
                        totalPages,
                    )
                },
                {
                    cytAllModelsPage++
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
        if (cytAllModelsPage > 0) {
            row(
                "⬅  " + I18n.resourceString(this@subMenuCytAllModels, R.string.text_previous_page),
                {
                    I18n.resourceString(
                        this,
                        R.string.cyt_page_number,
                        cytAllModelsPage,
                        totalPages,
                    )
                },
                {
                    cytAllModelsPage--
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
    }
}

internal fun SettingsActivity.promptCytModelFilter() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(
        I18n.resourceString(
            this@promptCytModelFilter,
            R.string.text_e_g_tcl_philips_sony_hisense_xiaomi,
        )
    )
    `in`.setText(cytModelFilterQuery)
    `in`.setSelection(`in`.getText()!!.length)
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        dialog(I18n.resourceString(this@promptCytModelFilter, R.string.text_filter_tv_models))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@promptCytModelFilter, R.string.text_filter_b3bfd1),
                { d, w ->
                    cytModelFilterQuery = `in`.getText()!!.toString().trim({ it <= ' ' })
                    cytAllModelsPage = 0
                    rebuildMainRows()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptCytModelFilter, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}
