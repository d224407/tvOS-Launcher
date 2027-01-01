package com.techgenius.tvoslauncher.clean

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.execShellSequential
import com.techgenius.tvoslauncher.clean.CleanYourTv.DebloatItem
import com.techgenius.tvoslauncher.clean.CleanYourTv.SpacedRowItem
import com.techgenius.tvoslauncher.present.Model
import com.techgenius.tvoslauncher.settings.dialog
import com.techgenius.tvoslauncher.settings.openSystemLaunchersSubMenu
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.LinkedHashSet
import java.util.Locale
import java.util.regex.Pattern

// ================================================================ Status & Saved Disabled Data

internal fun CleanYourTv.getSavedDisabledPackages(c: Context?): List<String?> {
    val csv = prefs(c!!)!!.getString(KEY_DISABLED_PKGS, "")
    val out = ArrayList<String?>()
    if (csv != null && !csv.isEmpty()) {
        for (p in csv.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            val pt = p.trim({ it <= ' ' })
            if (!pt.isEmpty() && !out.contains(pt)) out.add(pt)
        }
    }
    if (!out.isEmpty()) return out
    // Fallback to backup file in filesDir
    val f = File(c.getFilesDir(), BACKUP_FILENAME)
    if (f.exists()) {
        try {
            BufferedReader(java.io.FileReader(f))
                .use({ br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        val pt = line!!.trim({ it <= ' ' })
                        if (!pt.isEmpty() && !pt.startsWith("#") && !out.contains(pt)) {
                            out.add(pt)
                        }
                    }
                })
        } catch (ignored: Throwable) {}
    }
    return out
}

internal fun CleanYourTv.saveDisabledPackages(
    c: Context?,
    modelSlug: String?,
    newlyDisabled: List<String?>?,
) {
    val merged = LinkedHashSet<String?>(getSavedDisabledPackages(c))
    merged.addAll(newlyDisabled!!)
    val csv = TextUtils.join(",", merged)
    prefs(c!!)!!
        .edit()!!
        .putString(KEY_DISABLED_PKGS, csv)!!
        .putString(KEY_DEBLOAT_DONE_MODEL, if (modelSlug != null) modelSlug else "")!!
        .putLong(KEY_LAST_DEBLOAT_TS, System.currentTimeMillis())!!
        .apply()

    // Also persist to a plain text backup file
    val f = File(c.getFilesDir(), BACKUP_FILENAME)
    try {
        FileOutputStream(f, false)
            .use({ fos ->
                val sb = StringBuilder()
                sb.append("# CleanYourTV disabled packages backup\n")
                sb.append("# Model: ").append(modelSlug).append("\n")
                for (pkg in merged) {
                    sb.append(pkg).append("\n")
                }
                fos.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
                fos.flush()
            })
    } catch (ignored: Throwable) {}
}

internal fun CleanYourTv.clearSavedDisabledPackages(c: Context?) {
    prefs(c!!)!!.edit()!!.remove(KEY_DISABLED_PKGS)!!.remove(KEY_DEBLOAT_DONE_MODEL)!!.apply()
    val f = File(c.getFilesDir(), BACKUP_FILENAME)
    if (f.exists()) {

        f.delete()
    }
}

internal fun CleanYourTv.getSavedDisabledSummary(c: Context?): String? {
    val saved = getSavedDisabledPackages(c)
    if (saved.isEmpty()) {
        return I18n.resourceString(c, R.string.text_none_saved)
    }
    return saved.size.toString() + " " + I18n.resourceString(c, R.string.text_apps_ebb18e)
}

/**
 * Checks whether a package is safe to disable according to cleanyourtv/tools/disable.sh and
 * recovery.py (never disables core system packages, TV input hardware services, or tvOS
 * Launcher).
 */
internal fun CleanYourTv.isSafeToDisable(c: Context?, pkg: String?): Boolean {
    if (pkg == null || pkg.isEmpty()) return false
    if ("android" == pkg) return false
    val cached = SAFE_DISABLE_CACHE.get(pkg)
    if (cached != null) return cached
    if (NEVER_DISABLE_EXACT.contains(pkg) || isCriticalProtectedService(pkg, null)) {
        SAFE_DISABLE_CACHE.put(pkg, false)
        return false
    }
    if (CORE_RE.matcher(pkg).matches() && !CORE_OK.matcher(pkg).matches()) {
        SAFE_DISABLE_CACHE.put(pkg, false)
        return false
    }
    // Protect TV input hardware services (HDMI / tuner inputs)
    try {
        val pm = c!!.getPackageManager()
        if (
            (pm!!.checkPermission("android.permission.TV_INPUT_HARDWARE", pkg) ==
                PackageManager.PERMISSION_GRANTED)
        ) {
            SAFE_DISABLE_CACHE.put(pkg, false)
            return false
        }
    } catch (ignored: Throwable) {}

    SAFE_DISABLE_CACHE.put(pkg, true)
    return true
}

internal fun CleanYourTv.isPackageCurrentlyEnabled(
    pm: PackageManager?,
    pkg: String?,
    ai: ApplicationInfo?,
): Boolean {
    try {
        val state = pm!!.getApplicationEnabledSetting(pkg!!)
        if (
            (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED)
        ) {
            return false
        }
        if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            return true
        }
    } catch (ignored: Throwable) {}

    return ai == null || ai.enabled
}

/**
 * Core system/framework/settings/live-tv tuner packages that may declare a FallbackHome,
 * ResolverActivity, or TV input entry for CATEGORY_HOME, but are NOT actual home launchers and
 * must NEVER be shown in the launcher list.
 */
internal fun CleanYourTv.isExcludedFromLauncherList(pkg: String?, activityName: String?): Boolean {
    if (pkg == null || pkg.isEmpty()) return true
    val lowPkg = pkg.lowercase(Locale.US)
    if (
        ("android" == lowPkg ||
            lowPkg.startsWith("com.android.internal") ||
            lowPkg == "com.android.settings" ||
            lowPkg == "com.android.tv.settings" ||
            lowPkg == "com.android.systemui" ||
            lowPkg == "com.android.provision" ||
            lowPkg == "com.android.managedprovisioning" ||
            lowPkg == "com.android.shell" ||
            lowPkg == "com.android.nfc" ||
            lowPkg == "com.android.bluetooth" ||
            lowPkg == "com.android.vending" ||
            lowPkg == "com.android.tv" ||
            lowPkg == "com.google.android.tv" ||
            lowPkg == "com.google.android.gms" ||
            lowPkg == "com.google.android.gsf" ||
            lowPkg == "com.google.android.onetimeinitializer" ||
            lowPkg == "com.google.android.leanbacklauncher.recommendations" ||
            lowPkg == "com.google.android.tvrecommendations" ||
            lowPkg == "org.droidtv.playtv" ||
            lowPkg == "org.droidtv.channels" ||
            lowPkg == "org.droidtv.tunerservice" ||
            lowPkg == "org.droidtv.settings" ||
            lowPkg == "com.sony.dtv.tvx" ||
            lowPkg == "com.tcl.tv" ||
            lowPkg.startsWith("com.android.cts."))
    ) {
        return true
    }
    if (activityName != null) {
        val lowAct = activityName.lowercase(Locale.US)
        if (
            (lowAct.contains("resolveractivity") ||
                lowAct.contains("fallbackhome") ||
                lowAct.contains("cryptkeeper") ||
                lowAct.contains("provision") ||
                lowAct.contains("playtv") ||
                lowAct.contains("livetv") ||
                lowAct.contains(" uninstaller"))
        ) {
            return true
        }
    }
    return false
}

/**
 * Searches installed packages on the current TV to find all stock/OEM system launchers (Google
 * TV Home, Android TV Home, TCL/Philips/Sony/Xiaomi/Hisense launchers, plus any other installed
 * system CATEGORY_HOME package). For each returned DebloatItem, `checked` is true when the
 * package is currently ENABLED.
 */
internal fun CleanYourTv.getInstalledSystemLaunchers(
    c: Context,
    installedPkgs: Set<String?>?,
    enabledPkgs: Set<String?>?,
): List<DebloatItem?> {
    val pm = c.getPackageManager()
    val savedDisabled = HashSet<String?>(getSavedDisabledPackages(c))
    val found = LinkedHashMap<String?, DebloatItem?>()

    for (launcher in KNOWN_SYSTEM_LAUNCHERS) {
        val pkg = launcher!!.packageName
        val fallbackTitle = launcher.fallbackTitle
        val desc = I18n.resourceString(c, launcher.descriptionResource)
        var isInstalled =
            (installedPkgs != null && installedPkgs.contains(pkg)) ||
                savedDisabled.contains(pkg)
        var pmEnabled: Boolean? = null
        try {
            val ai =
                pm!!.getApplicationInfo(
                    pkg!!,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES or
                        PackageManager.MATCH_DISABLED_COMPONENTS,
                )
            if (ai != null) {
                isInstalled = true
                pmEnabled = isPackageCurrentlyEnabled(pm, pkg, ai)
            }
        } catch (ignored: Throwable) {}

        if (!isInstalled) continue

        val isEnabled: Boolean
        if (enabledPkgs != null && !enabledPkgs.isEmpty()) {
            isEnabled = enabledPkgs.contains(pkg)
        } else if (pmEnabled != null) {
            isEnabled = pmEnabled && !savedDisabled.contains(pkg)
        } else {
            isEnabled = !savedDisabled.contains(pkg)
        }

        var label: String? = resolveAppLabel(pm, pkg)
        if (label == pkg || label == friendlyFallbackName(pkg!!)) {
            label = fallbackTitle
        }
        found.put(pkg, DebloatItem(pkg, label, desc, false, isEnabled))
    }

    // Also scan all installed CATEGORY_HOME system packages dynamically (excluding core
    // Android/Settings/Resolver)
    try {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val flags =
            PackageManager.MATCH_DISABLED_COMPONENTS or
                PackageManager.MATCH_UNINSTALLED_PACKAGES
        val ris = pm!!.queryIntentActivities(homeIntent, flags)
        if (ris != null) {
            for (ri in ris) {
                if (
                    ri == null ||
                        ri.activityInfo == null ||
                        ri.activityInfo!!.packageName == null
                )
                    continue
                val pkg = ri.activityInfo!!.packageName
                val actName = ri.activityInfo!!.name
                if (pkg == c.getPackageName()) continue
                if (found.containsKey(pkg)) continue
                if (isExcludedFromLauncherList(pkg, actName)) continue
                if (!isSafeToDisable(c, pkg)) continue
                val ai = ri.activityInfo!!.applicationInfo
                val isSystem =
                    ai != null &&
                        ((ai.flags and
                            (ApplicationInfo.FLAG_SYSTEM or
                                ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0)
                if (!isSystem) continue
                val isEnabled: Boolean
                if (enabledPkgs != null && !enabledPkgs.isEmpty()) {
                    isEnabled = enabledPkgs.contains(pkg)
                } else {
                    isEnabled =
                        isPackageCurrentlyEnabled(pm, pkg, ai) && !savedDisabled.contains(pkg)
                }
                val label = resolveAppLabel(pm, pkg)
                val desc =
                    I18n.resourceString(
                        c,
                        R.string.text_system_home_launcher_detected_on_this_tv,
                    )
                found.put(pkg, DebloatItem(pkg, label, desc, false, isEnabled))
            }
        }
    } catch (ignored: Throwable) {}

    return ArrayList<DebloatItem?>(found.values)
}

internal fun CleanYourTv.getSystemLaunchersSummary(c: Context?): String? {
    val items = getInstalledSystemLaunchers(c!!, null, null)
    if (items.isEmpty()) {
        return I18n.resourceString(c, R.string.text_none_found)
    }
    var active = 0
    for (it in items) {
        if (it!!.checked) active++
    }
    if (active == 0) {
        return I18n.resourceString(c, R.string.text_all_disabled_s, items.size)
    }
    return I18n.resourceString(c, R.string.text_s_active_s_found, active, items.size)
}

internal fun CleanYourTv.showDisableSystemLaunchersDialog(activity: Activity?, onChanged: Runnable?) {
    if (activity is SettingsActivity) {
        (activity as SettingsActivity).openSystemLaunchersSubMenu()
        return
    }
    val launchers = getInstalledSystemLaunchers(activity!!, null, null)
    if (launchers.isEmpty()) {
        dialog(activity, I18n.resourceString(activity, R.string.text_system_launchers_d659b5))!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    R.string.text_no_stock_android_tv_google_tv_launcher_p,
                )
            )!!
            .setPositiveButton(I18n.resourceString(activity, R.string.text_ok), null)!!
            .show()
        return
    }
    val labels = arrayOfNulls<String?>(launchers.size)
    for (i in launchers.indices) {
        val it = launchers.get(i)
        val state =
            if (it!!.checked)
                I18n.resourceString(activity, R.string.text_enabled_tap_to_disable_046b6f)
            else I18n.resourceString(activity, R.string.text_disabled_tap_to_enable_ad587c)
        labels[i] = it.appLabel + state + "\n" + it.pkg
    }
    GlassChoices(
            activity,
            I18n.resourceString(activity, R.string.text_disable_system_launchers_072c87),
        )
        .setItems(
            labels,
            { d, which ->
                val picked = launchers.get(which)
                toggleSinglePackage(activity, picked!!.pkg, picked.checked, false, onChanged)
            },
        )
        .setPositiveButton(
            I18n.resourceString(activity, R.string.text_disable_all_stock_launchers),
            { d, w ->
                val toDisable = ArrayList<String?>()
                for (it in launchers) {
                    if (it!!.checked) toDisable.add(it.pkg)
                }
                if (!toDisable.isEmpty()) {
                    executeDebloatPackages(
                        activity,
                        I18n.resourceString(activity, R.string.text_system_launchers_83a49b),
                        toDisable,
                        onChanged,
                    )
                }
            },
        )
        .setNegativeButton(I18n.resourceString(activity, R.string.text_close), null)
        .show()
}

internal fun CleanYourTv.enablePackagesList(
    activity: Activity?,
    packagesToEnable: List<String?>?,
    clearRecordOnSuccess: Boolean,
    onChanged: Runnable?,
) {
    enablePackagesBatch(activity, packagesToEnable, clearRecordOnSuccess, onChanged)
}

// ================================================================ UI Flows: View Disabled Apps
// & Restore

internal fun CleanYourTv.showSavedDisabledAppsDialog(activity: Activity?, onChanged: Runnable?) {
    val saved = getSavedDisabledPackages(activity)
    if (saved.isEmpty()) {
        dialog(activity, I18n.resourceString(activity, R.string.text_disabled_apps_record))!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    R.string.message_no_disabled_app_list_has_been_saved_by_cleanyour,
                )
            )!!
            .setPositiveButton(I18n.resourceString(activity, R.string.text_ok), null)!!
            .show()
        return
    }

    val pm = activity!!.getPackageManager()
    val rows = ArrayList<SpacedRowItem?>(saved.size)
    for (i in saved.indices) {
        val pkg = saved.get(i)
        val label = resolveAppLabel(pm, pkg)
        var enabledNow = false
        try {
            val ai = pm!!.getApplicationInfo(pkg!!, 0)
            enabledNow = (ai != null && ai.enabled)
        } catch (ignored: Throwable) {}

        val st =
            if (enabledNow) I18n.resourceString(activity, R.string.text_enabled)
            else I18n.resourceString(activity, R.string.text_disabled_a89c2a)
        rows.add(SpacedRowItem(label + st, pkg, enabledNow))
    }

    val adapter = createSpacedAdapter(activity, rows)
    val dlg =
        dialog(
                activity,
                I18n.resourceString(activity, R.string.cyt_disabled_apps, saved.size),
            )!!
            .setAdapter(
                adapter,
                { d, which ->
                    if (which >= 0 && which < saved.size) {
                        val pkg = saved.get(which)
                        enablePackagesBatch(activity, listOf<String?>(pkg), false, onChanged)
                    }
                },
            )!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_restore_all_9e718c),
                { d, w -> startRestoreFlow(activity, onChanged) },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_close), null)!!
            .create()
    dlg!!.show()
    applyDialogListSpacing(activity, dlg)
}

/**
 * Restore button flow: Uses the saved disabled-app data if available; if not available, falls
 * back to the selected TV model's debloat.txt package list and enables those apps.
 */
internal fun CleanYourTv.startRestoreFlow(activity: Activity?, onChanged: Runnable?) {
    val saved = getSavedDisabledPackages(activity)
    val slug = getSelectedModelSlug(activity)
    val model = findModelBySlug(activity, slug)

    if (!saved.isEmpty()) {
        val msg =
            I18n.resourceString(activity, R.string.cyt_restore_saved_confirmation, saved.size)

        val b =
            dialog(
                    activity,
                    I18n.resourceString(activity, R.string.text_restore_debloated_apps_43153c),
                )!!
                .setMessage(msg)!!
                .setPositiveButton(
                    I18n.resourceString(activity, R.string.cyt_restore_saved, saved.size),
                    { d, w -> enablePackagesBatch(activity, saved, true, onChanged) },
                )!!
                .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)

        if (model != null && !model.packages!!.isEmpty()) {
            b!!.setNeutralButton(
                I18n.resourceString(
                    activity,
                    R.string.cyt_restore_model_list,
                    model.packages.size,
                ),
                { d, w ->
                    val union = LinkedHashSet<String?>(saved)
                    union.addAll(model.packages)
                    enablePackagesBatch(activity, ArrayList<String?>(union), true, onChanged)
                },
            )
        }
        val dlg = b!!.create()
        dlg!!.show()
        styleDialogButtons(activity, dlg)
        return
    }

    // No saved disabled-app data available -> use the selected TV model's debloat.txt list
    if (model == null) {
        val dlg =
            dialog(
                    activity,
                    I18n.resourceString(activity, R.string.text_select_tv_model_first),
                )!!
                .setMessage(
                    I18n.resourceString(
                        activity,
                        R.string.message_no_saved_disabled_app_backup_was_found_and_no_tv,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(activity, R.string.text_choose_tv_model_fcb2e7),
                    { d, w -> showChooseModelFlow(activity, onChanged, false) },
                )!!
                .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
                .create()
        dlg!!.show()
        styleDialogButtons(activity, dlg)
        return
    }

    val dlg =
        dialog(
                activity,
                I18n.resourceString(activity, R.string.text_restore_by_selected_tv_model),
            )!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    if (model.title!!.isEmpty()) R.string.cyt_restore_model_confirmation_empty
                    else R.string.cyt_restore_model_confirmation,
                    model.title,
                    model.packages!!.size,
                )
            )!!
            .setPositiveButton(
                I18n.resourceString(
                    activity,
                    R.string.cyt_restore_package_count,
                    model.packages.size,
                ),
                { d, w -> enablePackagesBatch(activity, model.packages, true, onChanged) },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    styleDialogButtons(activity, dlg)
}

internal fun CleanYourTv.enablePackagesBatch(
    activity: Activity?,
    packagesToEnable: List<String?>?,
    clearRecordOnSuccess: Boolean,
    onChanged: Runnable?,
) {
    if (packagesToEnable == null || packagesToEnable.isEmpty()) return

    val progress =
        dialog(activity, I18n.resourceString(activity, R.string.text_restoring_apps))!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    R.string.cyt_starting_restore,
                    packagesToEnable.size,
                )
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    Thread(
            {
                val installed = fetchInstalledPackages(activity, null, null)
                val commands = ArrayList<String?>()
                for (pkg in packagesToEnable) {
                    if (installed.isEmpty() || installed.contains(pkg)) {
                        commands.add("pm enable --user 0 " + pkg!!)
                    }
                }
                commands.add("sync")

                val connected =
                    LocalAdb.execShellSequential(
                        activity,
                        commands,
                        { idx, total, cmd, output ->
                            if (cmd!!.startsWith("pm enable --user 0 ")) {
                                val pkg =
                                    cmd.substring("pm enable --user 0 ".length)
                                        .trim({ it <= ' ' })
                                activity!!.runOnUiThread({
                                    if (!activity.isFinishing()) {
                                        progress.setMessage(
                                            I18n.resourceString(
                                                activity,
                                                R.string.cyt_enabling_progress,
                                                idx,
                                                Math.max(1, total - 1),
                                                pkg,
                                            )
                                        )
                                    }
                                })
                            }
                        },
                    )

                if (connected) {
                    if (clearRecordOnSuccess) {
                        clearSavedDisabledPackages(activity)
                    } else {
                        val remaining = ArrayList<String?>(getSavedDisabledPackages(activity))
                        remaining.removeAll(packagesToEnable)
                        if (remaining.isEmpty()) {
                            clearSavedDisabledPackages(activity)
                        } else {
                            prefs(activity!!)!!
                                .edit()!!
                                .putString(KEY_DISABLED_PKGS, TextUtils.join(",", remaining))!!
                                .apply()
                        }
                    }
                }

                val enabledCount = Math.max(0, commands.size - 1)
                activity!!.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Throwable) {}

                    if (onChanged != null) onChanged.run()

                    if (!connected) {
                        dialog(
                                activity,
                                I18n.resourceString(
                                    activity,
                                    R.string.text_adb_connection_required,
                                ),
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string
                                        .text_could_not_connect_to_local_adb_on_port_5_ac5816,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_ok),
                                null,
                            )!!
                            .show()
                        return@runOnUiThread
                    }

                    dialog(
                            activity,
                            I18n.resourceString(activity, R.string.text_restore_complete),
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                activity,
                                R.string.cyt_restore_success,
                                enabledCount,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(activity, R.string.text_done),
                            null,
                        )!!
                        .show()
                })
            },
            "cleanyourtv-restore",
        )
        .start()
}
