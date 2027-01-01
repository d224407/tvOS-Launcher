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
import com.techgenius.tvoslauncher.adb.execShellOutput
import com.techgenius.tvoslauncher.adb.revokeAllPermissions
import com.techgenius.tvoslauncher.adb.setKeepAliveEnabled
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.buildChecklistForModel
import com.techgenius.tvoslauncher.clean.dialog
import com.techgenius.tvoslauncher.clean.enablePackagesList
import com.techgenius.tvoslauncher.clean.executeDebloatPackages
import com.techgenius.tvoslauncher.clean.fetchInstalledPackages
import com.techgenius.tvoslauncher.clean.findModelBySlug
import com.techgenius.tvoslauncher.clean.getAllSystemAppsForManualDebloat
import com.techgenius.tvoslauncher.clean.getInstalledSystemLaunchers
import com.techgenius.tvoslauncher.clean.getSavedDisabledPackages
import com.techgenius.tvoslauncher.clean.getSelectedModelSlug
import com.techgenius.tvoslauncher.clean.isCriticalProtectedService
import com.techgenius.tvoslauncher.clean.labelAndPackageMessage
import com.techgenius.tvoslauncher.clean.resolvePackageLabel
import com.techgenius.tvoslauncher.clean.toggleSinglePackage
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.showUninstallLauncherFlow() {
    val savedDebloated = CleanYourTv.getSavedDisabledPackages(this)
    val sysLaunchers = CleanYourTv.getInstalledSystemLaunchers(this, null, null)
    val toRestore = ArrayList<String?>(savedDebloated)
    for (it in sysLaunchers) {
        if (!toRestore.contains(it!!.pkg)) {
            toRestore.add(it.pkg)
        }
    }

    dialog(I18n.resourceString(this@showUninstallLauncherFlow, R.string.text_uninstall_tvos_launcher))!!
        .setMessage(
            I18n.resourceString(this, R.string.uninstall_restore_permissions_explanation)
        )!!
        .setPositiveButton(
            I18n.resourceString(
                this@showUninstallLauncherFlow,
                R.string.text_restore_apps_launchers_first,
            ),
            { d, w ->
                if (!toRestore.isEmpty()) {
                    CleanYourTv.enablePackagesList(
                        this,
                        toRestore,
                        true,
                        Runnable({ this.revokeAndRedirectToUninstall() }),
                    )
                } else {
                    revokeAndRedirectToUninstall()
                }
            },
        )!!
        .setNeutralButton(
            I18n.resourceString(this@showUninstallLauncherFlow, R.string.text_skip_restore_continue),
            { d, w -> revokeAndRedirectToUninstall() },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@showUninstallLauncherFlow, R.string.text_cancel),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.revokeAndRedirectToUninstall() {
    LocalAdb.setKeepAliveEnabled(this, false)
    val progress =
        dialog(I18n.resourceString(this@revokeAndRedirectToUninstall, R.string.text_preparing_uninstall))!!
            .setMessage(
                I18n.resourceString(
                    this@revokeAndRedirectToUninstall,
                    R.string.text_revoking_all_permissions_and_opening_and,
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

                val pkgUri = android.net.Uri.parse("package:" + getPackageName())
                val uninstall =
                    Intent(Intent.ACTION_DELETE, pkgUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!Suggestions.start(this, uninstall)) {
                    val uninstallAlt =
                        Intent(Intent.ACTION_UNINSTALL_PACKAGE, pkgUri)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (!Suggestions.start(this, uninstallAlt)) {
                        val details =
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (!Suggestions.start(this, details)) {
                            Suggestions.start(
                                this,
                                Intent(Settings.ACTION_APPLICATION_SETTINGS),
                            )
                        }
                    }
                }
            })
        },
    )
}

internal fun SettingsActivity.promptManualDebloatWarning() {
    dialog(I18n.resourceString(this@promptManualDebloatWarning, R.string.text_manual_debloat_warning))!!
        .setMessage(
            I18n.resourceString(
                this@promptManualDebloatWarning,
                R.string.message_warning_manual_debloat_lists_all_system_apps_ins,
            )
        )!!
        .setPositiveButton(
            I18n.resourceString(
                this@promptManualDebloatWarning,
                R.string.text_i_understand_open_manual_debloat,
            ),
            { d, w ->
                cytManualItems = null
                cytManualFilterQuery = ""
                openSubMenu("cyt_manual")
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@promptManualDebloatWarning, R.string.text_cancel),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.subMenuCytDebloat() {
    val slug = CleanYourTv.getSelectedModelSlug(this)
    val model = CleanYourTv.findModelBySlug(this, slug)
    if (model == null) {
        cytAutoContinueToDebloat = true
        activeSubMenu = "cyt_models"
        subMenuCytModels()
        return
    }

    screen!!.heading =
        I18n.resourceString(this@subMenuCytDebloat, R.string.text_debloat_tv_af7d50) +
            model.title!!
    backSubMenuRow()

    if (cytChecklistItems == null || slug != cytChecklistSlug) {
        if (!cytChecklistLoading) {
            cytChecklistLoading = true
            Thread(
                    {
                        val enabled = HashSet<String?>()
                        val disabled = HashSet<String?>()
                        val installed =
                            CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                        val hasSetupwraith =
                            installed.contains("com.google.android.tungsten.setupwraith")
                        val isGoogleTv =
                            hasSetupwraith ||
                                installed.contains("com.google.android.apps.tv.launcherx")
                        var wifiOwned = false
                        if (isGoogleTv) {
                            try {
                                val wifiDump =
                                    LocalAdb.execShellOutput(
                                        this,
                                        "dumpsys wifi | grep -o 'cname=[^ ]*'",
                                    )
                                if (
                                    wifiDump != null &&
                                        wifiDump.contains(
                                            "com.google.android.tungsten.setupwraith"
                                        )
                                ) {
                                    wifiOwned = true
                                }
                            } catch (ignored: Throwable) {}
                        }
                        val built =
                            CleanYourTv.buildChecklistForModel(this, slug, installed, false)
                        val fGoogle = isGoogleTv
                        val fWifi = wifiOwned
                        runOnUiThread({
                            cytChecklistLoading = false
                            cytChecklistSlug = slug
                            cytCachedEnabledPkgs = enabled
                            cytChecklistIsGoogleTv = fGoogle
                            cytChecklistWifiOwnedBySetupwraith = fWifi
                            cytChecklistItems = built
                            if (!isFinishing() && "cyt_debloat" == activeSubMenu) {
                                rebuildMainRows()
                            }
                        })
                    },
                    "cyt-submenu-debloat",
                )
                .start()
        }
        infoNote(
            I18n.resourceString(
                this,
                if (model.title.isEmpty()) R.string.cyt_checking_model_empty
                else R.string.cyt_checking_model,
                model.title,
            )
        )
        return
    }

    if (cytChecklistItems!!.isEmpty()) {
        infoNote(
            I18n.resourceString(
                this,
                if (model.title.isEmpty()) R.string.cyt_no_model_packages_empty
                else R.string.cyt_no_model_packages,
                model.title,
            )
        )
        row(
            I18n.resourceString(
                this@subMenuCytDebloat,
                R.string.text_scan_installed_system_apps_to_find_match,
            ),
            { chev() },
            {
                cytScannedMatches = null
                openSubMenu("cyt_models_scan")
            },
        )
        return
    }

    if (cytChecklistIsGoogleTv) {
        section(
            I18n.resourceString(this@subMenuCytDebloat, R.string.text_google_tv_wi_fi_notice)
        )
        infoNote(
            if (cytChecklistWifiOwnedBySetupwraith)
                I18n.resourceString(
                    this@subMenuCytDebloat,
                    R.string.text_your_wi_fi_network_is_currently_owned_by,
                )
            else
                I18n.resourceString(
                    this@subMenuCytDebloat,
                    R.string.text_on_google_tv_if_you_disable_setupwraith,
                )
        )
        row(
            I18n.resourceString(this@subMenuCytDebloat, R.string.text_open_wi_fi_settings),
            { chev() },
            {
                val wifi = Intent(Settings.ACTION_WIFI_SETTINGS)
                if (!Suggestions.start(this, wifi)) {
                    Suggestions.start(this, Intent(Settings.ACTION_SETTINGS))
                }
            },
        )
    }

    var selectedCount = 0
    for (it in cytChecklistItems!!) {
        if (it!!.checked) selectedCount++
    }
    val finalSelectedCount = selectedCount

    section(I18n.resourceString(this@subMenuCytDebloat, R.string.text_actions))
    row(
        I18n.resourceString(this, R.string.cyt_disable_selected_packages, finalSelectedCount),
        { I18n.resourceString(this@subMenuCytDebloat, R.string.text_run_via_adb) },
        {
            val toDisable = ArrayList<String?>()
            for (it in cytChecklistItems!!) {
                if (it!!.checked) toDisable.add(it.pkg)
            }
            if (toDisable.isEmpty()) {
                showStatusMsg(
                    I18n.resourceString(
                        this@subMenuCytDebloat,
                        R.string.text_select_at_least_one_package_first,
                    )
                )
                return@row
            }
            CleanYourTv.executeDebloatPackages(
                this,
                model.title,
                toDisable,
                {
                    cytChecklistItems = null
                    rebuildMainRows()
                },
            )
        },
    )
    row(
        I18n.resourceString(this@subMenuCytDebloat, R.string.text_select_all_select_none),
        { finalSelectedCount.toString() + " / " + cytChecklistItems!!.size },
        {
            var anyUnchecked = false
            for (it in cytChecklistItems!!) {
                if (!it!!.checked) {
                    anyUnchecked = true
                    break
                }
            }
            for (it in cytChecklistItems!!) {
                it!!.checked = anyUnchecked
            }
            rebuildMainRows()
        },
    )

    section(I18n.resourceString(this, R.string.cyt_packages_on_tv, cytChecklistItems!!.size))
    for (it in cytChecklistItems!!) {
        val item = it
        val alreadyDisabled =
            !cytCachedEnabledPkgs.isEmpty() && !cytCachedEnabledPkgs.contains(item!!.pkg)
        val tag =
            if (alreadyDisabled)
                I18n.resourceString(this@subMenuCytDebloat, R.string.text_already_disabled)
            else
                (if (item!!.optionalChoice)
                    I18n.resourceString(this@subMenuCytDebloat, R.string.text_optional)
                else "")
        val sub =
            item!!.pkg!! +
                (if (item.description!!.isEmpty()) "" else "  •  " + item.description)
        choiceRow(
            item.appLabel!! + tag,
            sub,
            item.checked,
            {
                item.checked = !item.checked
                rebuildMainRows()
            },
        )
    }
}

internal fun SettingsActivity.subMenuCytManualDebloat() {
    screen!!.heading =
        I18n.resourceString(
            this@subMenuCytManualDebloat,
            R.string.text_manual_debloat_all_system_apps_22aced,
        )
    backSubMenuRow()

    // Populate immediately from PackageManager (instant with QUERY_ALL_PACKAGES + cached
    // labels)
    if (cytManualItems == null) {
        cytManualItems =
            CleanYourTv.getAllSystemAppsForManualDebloat(
                this,
                if (cytCachedInstalledPkgs.isEmpty()) null else cytCachedInstalledPkgs,
                if (cytCachedEnabledPkgs.isEmpty()) null else cytCachedEnabledPkgs,
            )
        if (!cytManualLoading) {
            cytManualLoading = true
            Thread(
                    {
                        val enabled = HashSet<String?>()
                        val disabled = HashSet<String?>()
                        val installed =
                            CleanYourTv.fetchInstalledPackages(this, enabled, disabled)
                        val allSys =
                            CleanYourTv.getAllSystemAppsForManualDebloat(
                                this,
                                installed,
                                enabled,
                            )
                        runOnUiThread({
                            cytManualLoading = false
                            cytCachedInstalledPkgs = installed
                            cytCachedEnabledPkgs = enabled
                            cytManualItems = allSys
                            if (!isFinishing() && "cyt_manual" == activeSubMenu) {
                                rebuildMainRows()
                            }
                        })
                    },
                    "cyt-submenu-manual",
                )
                .start()
        }
    }

    row(
        I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_filter_system_apps_b26cf2),
        {
            if (cytManualFilterQuery!!.isEmpty())
                I18n.resourceString(
                    this@subMenuCytManualDebloat,
                    R.string.text_all_s,
                    cytManualItems!!.size,
                )
            else "\"" + cytManualFilterQuery + "\""
        },
        Runnable({ this.promptCytManualFilter() }),
    )
    if (!cytManualFilterQuery!!.isEmpty()) {
        row(
            I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_clear_filter),
            { "" },
            {
                cytManualFilterQuery = ""
                cytManualPage = 0
                rebuildMainRows()
            },
        )
    }

    row(
        I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_refresh_system_app_list),
        { "" },
        {
            cytManualItems = null
            cytManualPage = 0
            rebuildMainRows()
        },
    )

    val q = cytManualFilterQuery!!.trim({ it <= ' ' }).lowercase(java.util.Locale.US)
    val filtered = ArrayList<CleanYourTv.DebloatItem?>()
    for (it in cytManualItems!!) {
        if (
            (q.isEmpty() ||
                it!!.appLabel!!.lowercase(java.util.Locale.US).contains(q) ||
                it.pkg!!.lowercase(java.util.Locale.US).contains(q))
        ) {
            filtered.add(it)
        }
    }

    val total = filtered.size
    val totalPages = Math.max(1, (total + CYT_PAGE_SIZE - 1) / CYT_PAGE_SIZE)
    if (cytManualPage >= totalPages) cytManualPage = totalPages - 1
    if (cytManualPage < 0) cytManualPage = 0
    val start = cytManualPage * CYT_PAGE_SIZE
    val end = Math.min(total, start + CYT_PAGE_SIZE)

    if (totalPages > 1) {
        section(
            I18n.resourceString(
                this,
                R.string.cyt_page_range,
                cytManualPage + 1,
                totalPages,
                start + 1,
                end,
                total,
            )
        )
        if (cytManualPage > 0) {
            row(
                "⬅  " + I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_previous_page),
                { (cytManualPage).toString() + " / " + totalPages },
                {
                    cytManualPage--
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
        if (cytManualPage + 1 < totalPages) {
            row(
                I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_next_page) + "  ➡",
                { (cytManualPage + 2).toString() + " / " + totalPages },
                {
                    cytManualPage++
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
    }

    section(I18n.resourceString(this, R.string.cyt_all_system_apps, total))
    for (i in start until end) {
        val item = filtered.get(i)
        val isCurrentlyEnabled = item!!.checked
        val isCritical = CleanYourTv.isCriticalProtectedService(item.pkg, item.appLabel)
        val statusTag =
            if (isCritical && isCurrentlyEnabled)
                I18n.resourceString(
                    this@subMenuCytManualDebloat,
                    R.string.text_critical_system_service_protected,
                )
            else
                (if (isCurrentlyEnabled)
                    I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_enabled)
                else I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_disabled_31f3e7))
        val sub = item.pkg + "  •  " + item.description
        choiceRow(
            item.appLabel!! + statusTag,
            sub,
            !isCurrentlyEnabled,
            {
                if (isCurrentlyEnabled && isCritical) {
                    dialog(
                            I18n.resourceString(
                                this@subMenuCytManualDebloat,
                                R.string.text_critical_system_service,
                            )
                        )!!
                        .setMessage(
                            CleanYourTv.labelAndPackageMessage(
                                this,
                                R.string.cyt_critical_service_warning,
                                R.string.cyt_critical_service_warning_hebrew_fallback,
                                item.appLabel,
                                item.pkg,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_ok),
                            null,
                        )!!
                        .show()
                } else if (isCurrentlyEnabled && item.optionalChoice) {
                    dialog(
                            I18n.resourceString(
                                this@subMenuCytManualDebloat,
                                R.string.text_core_system_package,
                            )
                        )!!
                        .setMessage(
                            CleanYourTv.labelAndPackageMessage(
                                this,
                                R.string.cyt_core_package_warning,
                                R.string.cyt_core_package_warning_hebrew_fallback,
                                item.appLabel,
                                item.pkg,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(
                                this@subMenuCytManualDebloat,
                                R.string.text_disable_anyway,
                            ),
                            { d, w ->
                                CleanYourTv.toggleSinglePackage(
                                    this,
                                    item.pkg,
                                    true,
                                    true,
                                    {
                                        item.checked = false
                                        cytCachedEnabledPkgs.remove(item.pkg)
                                        rebuildMainRows()
                                    },
                                )
                            },
                        )!!
                        .setNegativeButton(
                            I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_cancel),
                            null,
                        )!!
                        .show()
                } else {
                    CleanYourTv.toggleSinglePackage(
                        this,
                        item.pkg,
                        isCurrentlyEnabled,
                        true,
                        {
                            item.checked = !isCurrentlyEnabled
                            if (item.checked) {
                                cytCachedEnabledPkgs.add(item.pkg)
                            } else {
                                cytCachedEnabledPkgs.remove(item.pkg)
                            }
                            rebuildMainRows()
                        },
                    )
                }
            },
        )
    }

    if (totalPages > 1) {
        section(I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_page_navigation))
        if (cytManualPage + 1 < totalPages) {
            row(
                I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_next_page) + "  ➡",
                {
                    I18n.resourceString(
                        this,
                        R.string.cyt_page_number,
                        cytManualPage + 2,
                        totalPages,
                    )
                },
                {
                    cytManualPage++
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
        if (cytManualPage > 0) {
            row(
                "⬅  " + I18n.resourceString(this@subMenuCytManualDebloat, R.string.text_previous_page),
                {
                    I18n.resourceString(
                        this,
                        R.string.cyt_page_number,
                        cytManualPage,
                        totalPages,
                    )
                },
                {
                    cytManualPage--
                    rebuildMainRows()
                    focusFirstRow()
                },
            )
        }
    }
}

internal fun SettingsActivity.subMenuCytSavedDisabled() {
    screen!!.heading =
        I18n.resourceString(this@subMenuCytSavedDisabled, R.string.text_disabled_apps_backup)
    backSubMenuRow()

    val saved = CleanYourTv.getSavedDisabledPackages(this)
    if (saved.isEmpty()) {
        infoNote(
            I18n.resourceString(
                this@subMenuCytSavedDisabled,
                R.string.text_no_disabled_packages_have_been_recorded,
            )
        )
        return
    }

    section(I18n.resourceString(this@subMenuCytSavedDisabled, R.string.text_actions))
    row(
        I18n.resourceString(this, R.string.cyt_restore_all_saved_packages, saved.size),
        { I18n.resourceString(this@subMenuCytSavedDisabled, R.string.text_restore_all_0aeae4) },
        {
            CleanYourTv.enablePackagesList(
                this,
                saved,
                true,
                Runnable({ this.rebuildMainRows() }),
            )
        },
    )

    section(
        I18n.resourceString(
            this@subMenuCytSavedDisabled,
            R.string.text_saved_disabled_packages_tap_to_re_enable,
        )
    )
    val pm = getPackageManager()
    for (pkg in saved) {
        val p = pkg
        val label = CleanYourTv.resolvePackageLabel(this, p)
        var enabledNow = false
        try {
            val ai = pm!!.getApplicationInfo(p!!, 0)
            enabledNow = (ai != null && ai.enabled)
        } catch (ignored: Throwable) {}

        val st =
            if (enabledNow) I18n.resourceString(this@subMenuCytSavedDisabled, R.string.text_enabled)
            else
                I18n.resourceString(
                    this@subMenuCytSavedDisabled,
                    R.string.text_disabled_tap_to_enable_ad587c,
                )
        choiceRow(
            label!! + st,
            p,
            !enabledNow,
            {
                CleanYourTv.enablePackagesList(
                    this,
                    listOf<String?>(p),
                    false,
                    Runnable({ this.rebuildMainRows() }),
                )
            },
        )
    }
}
