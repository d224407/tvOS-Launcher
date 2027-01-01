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
import com.techgenius.tvoslauncher.clean.CleanYourTv.DebloatItem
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

internal fun CleanYourTv.resolveAppLabel(pm: PackageManager?, pkg: String?): String {
    if (pkg == null || pkg.isEmpty()) return ""
    val cached = APP_LABEL_CACHE.get(pkg)
    if (cached != null) return cached
    var resolved: String? = null
    try {
        val ai =
            pm!!.getApplicationInfo(
                pkg,
                PackageManager.MATCH_UNINSTALLED_PACKAGES or
                    PackageManager.MATCH_DISABLED_COMPONENTS,
            )
        if (ai != null) {
            val cs = ai.loadLabel(pm)
            if (cs != null && cs.length > 0) {
                val s = cs.toString().trim({ it <= ' ' })
                if (!s.isEmpty() && s != pkg) {
                    resolved = s
                }
            }
        }
    } catch (ignored: Throwable) {}

    if (resolved == null || resolved.isEmpty()) {
        resolved = friendlyFallbackName(pkg)
    }
    APP_LABEL_CACHE.put(pkg, resolved)
    return resolved
}

/**
 * Returns all system apps installed on the TV for the Manual Debloat menu. In the returned
 * list, `checked` is true when the package is currently ENABLED.
 */
internal fun CleanYourTv.getAllSystemAppsForManualDebloat(
    c: Context,
    installedPkgs: Set<String?>?,
    enabledPkgs: Set<String?>?,
): List<DebloatItem?> {
    val pm = c.getPackageManager()
    val savedDisabled = HashSet<String?>(getSavedDisabledPackages(c))
    val map = LinkedHashMap<String?, DebloatItem?>()

    try {
        val flags =
            PackageManager.MATCH_UNINSTALLED_PACKAGES or
                PackageManager.MATCH_DISABLED_COMPONENTS
        val pis = pm!!.getInstalledPackages(flags)
        if (pis != null) {
            for (pi in pis) {
                if (pi == null || pi.packageName == null) continue
                val pkg = pi.packageName
                if (pkg == c.getPackageName() || "android" == pkg) continue
                val ai = pi.applicationInfo
                if (ai == null) continue
                val isSystem =
                    (ai.flags and
                        (ApplicationInfo.FLAG_SYSTEM or
                            ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                if (!isSystem) continue
                val isEnabled =
                    if ((enabledPkgs != null && !enabledPkgs.isEmpty()))
                        enabledPkgs.contains(pkg)
                    else
                        (isPackageCurrentlyEnabled(pm, pkg, ai) && !savedDisabled.contains(pkg))
                val label = resolveAppLabel(pm, pkg)
                val isCritical = isCriticalProtectedService(pkg, label)
                val coreWarning = isCritical || !isSafeToDisable(c, pkg)
                val desc =
                    if (isCritical)
                        I18n.resourceString(
                            c,
                            R.string.text_critical_system_service_protected_cannot,
                        )
                    else
                        (if (coreWarning)
                            I18n.resourceString(
                                c,
                                R.string.text_core_system_package_disabling_may_affect,
                            )
                        else defaultDescriptionForPackage(c, pkg))
                map.put(pkg, DebloatItem(pkg, label, desc, coreWarning, isEnabled))
            }
        }
    } catch (ignored: Throwable) {}

    if (installedPkgs != null) {
        for (pkg in installedPkgs) {
            if (
                pkg == null ||
                    pkg.isEmpty() ||
                    pkg == c.getPackageName() ||
                    "android" == pkg ||
                    map.containsKey(pkg)
            )
                continue
            try {
                val ai =
                    pm!!.getApplicationInfo(
                        pkg,
                        PackageManager.MATCH_UNINSTALLED_PACKAGES or
                            PackageManager.MATCH_DISABLED_COMPONENTS,
                    )
                if (
                    ai != null &&
                        (ai.flags and
                            (ApplicationInfo.FLAG_SYSTEM or
                                ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0
                ) {
                    continue
                }
            } catch (ignored: Throwable) {}

            val isEnabled =
                if ((enabledPkgs != null && !enabledPkgs.isEmpty())) enabledPkgs.contains(pkg)
                else !savedDisabled.contains(pkg)
            val label = resolveAppLabel(pm, pkg)
            val isCritical = isCriticalProtectedService(pkg, label)
            val coreWarning = isCritical || !isSafeToDisable(c, pkg)
            val desc =
                if (isCritical)
                    I18n.resourceString(
                        c,
                        R.string.text_critical_system_service_protected_cannot,
                    )
                else
                    (if (coreWarning)
                        I18n.resourceString(
                            c,
                            R.string.text_core_system_package_disabling_may_affect,
                        )
                    else defaultDescriptionForPackage(c, pkg))
            map.put(pkg, DebloatItem(pkg, label, desc, coreWarning, isEnabled))
        }
    }

    val out = ArrayList<DebloatItem?>(map.values)
    Collections.sort<DebloatItem?>(
        out,
        { a, b ->
            val cmp = a!!.appLabel!!.compareTo(b!!.appLabel!!, ignoreCase = true)
            if (cmp != 0) cmp else a.pkg!!.compareTo(b.pkg!!, ignoreCase = true)
        },
    )
    return out
}
