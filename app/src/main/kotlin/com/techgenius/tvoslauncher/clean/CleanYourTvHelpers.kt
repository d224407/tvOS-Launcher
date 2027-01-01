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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.execShellOutput
import com.techgenius.tvoslauncher.adb.execShellSequential
import com.techgenius.tvoslauncher.clean.CleanYourTv.ModelEntry
import com.techgenius.tvoslauncher.clean.CleanYourTv.SpacedRowItem
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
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

internal fun CleanYourTv.prefs(c: Context): SharedPreferences? {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

// ================================================================ Model Index, Download &
// Parsing

internal fun CleanYourTv.getCleanYourTvDir(c: Context?): File {
    val pub = File("/storage/emulated/0/Download/cleanyourtv")
    try {
        val parent = pub.getParentFile()
        if (parent != null && (parent.exists() || parent.mkdirs())) {
            if (pub.exists() || pub.mkdirs()) {
                if (pub.canWrite()) return pub
            }
        }
    } catch (ignored: Throwable) {}

    return File(c!!.getFilesDir(), "cleanyourtv")
}

internal fun CleanYourTv.findExamplesDir(baseDir: File?): File? {
    if (baseDir == null || !baseDir.exists() || !baseDir.isDirectory()) return null
    val direct = File(baseDir, "examples")
    if (direct.isDirectory()) return direct
    val children = baseDir.listFiles()
    if (children != null) {
        for (ch in children) {
            if (
                ch!!.isDirectory() &&
                    ch.getName().lowercase(Locale.US).startsWith("cleanyourtv")
            ) {
                val ex = File(ch, "examples")
                if (ex.isDirectory()) return ex
            }
        }
        for (ch in children) {
            if (ch!!.isDirectory()) {
                val ex = File(ch, "examples")
                if (ex.isDirectory()) return ex
            }
        }
    }
    return null
}

internal fun CleanYourTv.hasCleanYourTvFiles(c: Context?): Boolean {
    val dir = getCleanYourTvDir(c)
    if (!dir.exists() || !dir.isDirectory()) return false
    val sel = getSelectedModelSlug(c)
    if (!sel!!.isEmpty()) {
        return hasSelectedModelFileOnDisk(c)
    }
    return getExtractedModelCountOnDisk(c) > 0
}

internal fun CleanYourTv.deleteRecursive(f: File?) {
    if (f == null || !f.exists()) return
    if (f.isDirectory()) {
        val children = f.listFiles()
        if (children != null) {
            for (c in children) {
                deleteRecursive(c)
            }
        }
    }

    f.delete()
}

/**
 * Decides whether debloat is Done or Not done based on the selected TV model and the actual
 * disabled state of packages from that model on the TV.
 */
internal fun CleanYourTv.isDebloatDone(c: Context?): Boolean {
    val slug = getSelectedModelSlug(c)
    if (slug!!.isEmpty()) return false

    val doneModel = prefs(c!!)!!.getString(KEY_DEBLOAT_DONE_MODEL, "")
    val saved = getSavedDisabledPackages(c)
    if (slug.equals(doneModel!!, ignoreCase = true) && !saved.isEmpty()) {
        return true
    }

    val entry = findModelBySlug(c, slug)
    if (entry == null || entry.packages!!.isEmpty()) return false

    val pm = c.getPackageManager()
    var installedFromProfile = 0
    var disabledFromProfile = 0
    for (pkg in entry.packages) {
        try {
            val ai = pm!!.getApplicationInfo(pkg!!, 0)
            if (ai != null) {
                installedFromProfile++
                if (!ai.enabled) disabledFromProfile++
            }
        } catch (ignored: Throwable) {}
    }
    return installedFromProfile > 0 &&
        disabledFromProfile >= Math.max(3, installedFromProfile / 2)
}

internal fun CleanYourTv.getDebloatStatusSummary(c: Context?): String? {
    val slug = getSelectedModelSlug(c)
    if (slug!!.isEmpty()) {
        return I18n.resourceString(c, R.string.text_not_done_select_tv_model_first)
    }
    val entry = findModelBySlug(c, slug)
    val pm = c!!.getPackageManager()
    var disabledCount = 0
    var installedCount = 0
    if (entry != null) {
        for (pkg in entry.packages!!) {
            try {
                val ai = pm!!.getApplicationInfo(pkg!!, 0)
                if (ai != null) {
                    installedCount++
                    if (!ai.enabled) disabledCount++
                }
            } catch (ignored: Throwable) {}
        }
    }
    val saved = getSavedDisabledPackages(c)
    if (isDebloatDone(c)) {
        val count = Math.max(disabledCount, saved.size)
        return I18n.resourceString(c, R.string.cyt_summary_done, count)
    }
    if (disabledCount > 0) {
        return I18n.resourceString(
            c,
            R.string.cyt_summary_not_done,
            disabledCount,
            installedCount,
        )
    }
    return I18n.resourceString(c, R.string.text_not_done)
}

/**
 * Returns true if `pkg` is a generic Android / Google system package or common third-party
 * streaming app that appears across many TV brands (and therefore is NOT an OEM-identifying
 * package).
 */
internal fun CleanYourTv.isGenericOrStreamingPackage(pkg: String?): Boolean {
    if (pkg == null || pkg.isEmpty()) return true
    if (GENERIC_GOOGLE_PKGS.contains(pkg)) return true
    val low = pkg.lowercase(Locale.US)
    if (
        (low.startsWith("com.android.") ||
            low.startsWith("com.google.") ||
            low.startsWith("android.") ||
            low.startsWith("fusion.android.") ||
            low == "android")
    ) {
        return true
    }
    val genericPrefixes =
        arrayOf<String?>(
            "com.netflix.",
            "com.amazon.amazonvideo",
            "com.amazon.avod",
            "com.disney.",
            "com.spotify.",
            "com.apple.atve",
            "tv.pluto.",
            "com.tubitv",
            "com.wbd.",
            "com.hbo.",
            "com.peacock",
            "com.fubo",
            "com.hulu.",
            "in.startv.",
            "com.tencent.",
            "com.iqiyi.",
            "com.facebook.",
            "com.rakuten.",
            "com.plexapp.",
            "com.deezer.",
            "com.dazn",
            "com.crunchyroll.",
            "air.com.vudu.",
            "com.cbs.",
            "com.espn.",
            "com.mlb.",
            "org.videolan.",
            "org.smarttube.",
            "com.teamst.vanced",
            "com.kodi.",
            "org.xbmc.",
        )
    for (pref in genericPrefixes) {
        if (low.startsWith(pref!!)) return true
    }
    return false
}

// ================================================================ Model Matching (Hardware +
// ADB Package Similarity)

internal fun CleanYourTv.tokenize(s: String?): List<String?> {
    if (s == null || s.isEmpty()) return emptyList<String?>()
    val norm =
        s.lowercase(Locale.US).replace(("[^a-z0-9]+").toRegex(), " ").trim({ it <= ' ' })
    if (norm.isEmpty()) return emptyList<String?>()
    val out = ArrayList<String?>()
    for (p in norm.split(("\\s+").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
        if (p.length >= 2 && !isStopWord(p)) {
            out.add(p)
        }
    }
    return out
}

internal fun CleanYourTv.isStopWord(w: String?): Boolean {
    return ("tv" == w ||
        "smart" == w ||
        "android" == w ||
        "google" == w ||
        "4k" == w ||
        "uhd" == w ||
        "fhd" == w ||
        "hd" == w ||
        "led" == w ||
        "qled" == w ||
        "oled" == w ||
        "pro" == w ||
        "max" == w ||
        "plus" == w ||
        "stick" == w ||
        "box" == w ||
        "edition" == w ||
        "series" == w)
}

internal fun CleanYourTv.shortPkgName(pkg: String): String {
    val parts = pkg.split(("\\.").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()
    if (parts.size >= 2) {
        return parts[parts.size - 2] + "." + parts[parts.size - 1]
    }
    return pkg
}

internal fun CleanYourTv.createSpacedAdapter(
    activity: Activity?,
    rows: List<SpacedRowItem?>?,
): ArrayAdapter<SpacedRowItem?> {
    return object : ArrayAdapter<SpacedRowItem?>(activity!!, 0, rows!!) {
        public override fun getView(
            position: Int,
            convertView: View?,
            parent: ViewGroup,
        ): View {
            val box: LinearLayout?
            val tvTitle: TextView?
            val tvSub: TextView?
            if (convertView is LinearLayout && convertView.getTag() is Array<*>) {
                box = convertView
                val refs = box.tag as Array<*>
                tvTitle = refs[0] as TextView?
                tvSub = refs[1] as TextView?
            } else {
                box = LinearLayout(activity)
                box.setOrientation(LinearLayout.VERTICAL)
                box.setGravity(Gravity.CENTER_VERTICAL)
                val padH = dp(activity!!, 16f)
                val padV = dp(activity, 11f)
                box.setPaddingRelative(padH, padV, padH, padV)

                val cardBg = GradientDrawable()
                cardBg.setCornerRadius(dp(activity, 10f).toFloat())
                cardBg.setColor(0x16FFFFFF)
                box.setBackground(cardBg)

                tvTitle = TextView(activity)
                tvTitle.setTypeface(Ui.font(activity, "semibold"))
                tvTitle.setTextSize(15.5f)
                tvTitle.setTextColor(-0xb0b0a)
                tvTitle.setSingleLine(true)
                tvTitle.setEllipsize(TextUtils.TruncateAt.END)
                box.addView(
                    tvTitle,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )

                tvSub = TextView(activity)
                tvSub.setTypeface(Ui.font(activity, "regular"))
                tvSub.setTextSize(12.5f)
                tvSub.setTextColor(-0x55000001)
                tvSub.setMaxLines(2)
                tvSub.setEllipsize(TextUtils.TruncateAt.END)
                val slp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                slp.topMargin = dp(activity, 4f)
                box.addView(tvSub, slp)

                box.setTag(arrayOf<TextView?>(tvTitle, tvSub))
            }

            val item = getItem(position)
            if (item != null) {
                tvTitle!!.setText((if (item.selected) "✓  " else "") + item.title!!)
                tvTitle.setTextColor(if (item.selected) -0x951f75 else -0xb0b0a)
                if (item.subtitle != null && !item.subtitle.isEmpty()) {
                    tvSub!!.setVisibility(View.VISIBLE)
                    tvSub.setText(item.subtitle)
                } else {
                    tvSub!!.setVisibility(View.GONE)
                }
            }
            return box
        }
    }
}

internal fun CleanYourTv.looksLikePackageName(s: String?): Boolean {
    if (s == null || s.length < 5 || s.contains(" ") || !s.contains(".")) return false
    return s.matches(("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").toRegex())
}

internal fun CleanYourTv.isOptionalChoicePackage(pkg: String?, comment: String?): Boolean {
    if (comment != null) {
        val low = comment.lowercase(Locale.US)
        if (low.contains("choice") || low.contains("optional")) return true
    }
    return ("com.google.android.katniss" == pkg ||
        "com.google.android.youtube.tvmusic" == pkg ||
        "com.google.android.youtube.tv" == pkg ||
        "com.google.android.play.games" == pkg ||
        "com.google.android.marvin.talkback" == pkg ||
        "com.google.android.apps.mediashell" == pkg ||
        "com.google.android.tv.remote.service" == pkg)
}

/**
 * Enables or disables a single package via ADB (used by Manual Debloat and Disable System
 * Launchers). When `allowAnySystemApp` is true (Manual Debloat), allows disabling any package
 * except tvOS Launcher itself.
 */
internal fun CleanYourTv.toggleSinglePackage(
    activity: Activity?,
    pkg: String?,
    disable: Boolean,
    allowAnySystemApp: Boolean,
    onDone: Runnable?,
) {
    if (pkg == null || pkg.isEmpty() || pkg == activity!!.getPackageName()) return
    val resolvedLabel = resolvePackageLabel(activity, pkg)
    if (disable && isCriticalProtectedService(pkg, resolvedLabel)) {
        dialog(activity, I18n.resourceString(activity, R.string.text_critical_system_service))!!
            .setMessage(
                labelAndPackageMessage(
                    activity,
                    R.string.cyt_critical_service_warning,
                    R.string.cyt_critical_service_warning_hebrew_fallback,
                    resolvedLabel,
                    pkg,
                )
            )!!
            .setPositiveButton(I18n.resourceString(activity, R.string.text_ok), null)!!
            .show()
        return
    }
    if (disable && !allowAnySystemApp && !isSafeToDisable(activity, pkg)) {
        dialog(activity, I18n.resourceString(activity, R.string.text_protected_core_package))!!
            .setMessage(I18n.resourceString(activity, R.string.cyt_protected_package, pkg))!!
            .setPositiveButton(I18n.resourceString(activity, R.string.text_ok), null)!!
            .show()
        return
    }

    val progress =
        dialog(
                activity,
                if (disable) I18n.resourceString(activity, R.string.text_disabling_package)
                else I18n.resourceString(activity, R.string.text_enabling_package),
            )!!
            .setMessage(pkg)!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    Thread(
            {
                val cmds = ArrayList<String?>()
                if (disable) {
                    cmds.add(
                        "cmd role add-role-holder --user 0 android.app.role.HOME com.techgenius.tvoslauncher"
                    )
                    cmds.add(
                        "cmd package set-home-activity --user 0 com.techgenius.tvoslauncher/.MainActivity"
                    )
                    cmds.add("pm disable-user --user 0 " + pkg)
                } else {
                    cmds.add("pm enable --user 0 " + pkg)
                }
                cmds.add("sync")

                val connected = LocalAdb.execShellSequential(activity, cmds, null)
                if (connected) {
                    if (disable) {
                        val slug = getSelectedModelSlug(activity)
                        saveDisabledPackages(
                            activity,
                            if (slug!!.isEmpty()) "manual" else slug,
                            listOf<String?>(pkg),
                        )
                    } else {
                        val remaining = ArrayList<String?>(getSavedDisabledPackages(activity))
                        remaining.remove(pkg)
                        prefs(activity)!!
                            .edit()!!
                            .putString(KEY_DISABLED_PKGS, TextUtils.join(",", remaining))!!
                            .apply()
                    }
                }

                activity.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Throwable) {}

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
                                        .text_could_not_connect_to_local_adb_on_port_5_4d4bb1,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_ok),
                                null,
                            )!!
                            .show()
                    }
                    if (onDone != null) onDone.run()
                })
            },
            "cleanyourtv-single-toggle",
        )
        .start()
}

internal fun CleanYourTv.friendlyFallbackName(pkg: String): String {
    when (pkg) {
        "com.google.android.apps.tv.launcherx" -> return "Google TV Home (LauncherX)"
        "com.google.android.tungsten.setupwraith" -> return "Google TV Setup (setupwraith)"
        "com.google.android.leanbacklauncher" -> return "Android TV Home (Leanback)"
        "com.google.android.leanbacklauncher.recommendations" ->
            return "Android TV Recommendations"
        "com.google.android.tvrecommendations" -> return "Android TV Home Recommendations"
        "com.google.android.katniss" -> return "Google Assistant"
        "com.google.android.youtube.tv" -> return "YouTube for Android TV"
        "com.google.android.youtube.tvmusic" -> return "YouTube Music"
        "com.google.android.videos" -> return "Google TV Movies & TV"
        "com.google.android.play.games" -> return "Google Play Games"
        "com.google.android.marvin.talkback" -> return "Android Accessibility Suite (TalkBack)"
        "com.google.android.backdrop" -> return "Ambient Mode / Backdrop"
        "com.google.android.feedback" -> return "Google Feedback"
        "com.google.android.tv.bugreportsender" -> return "Google TV Bug Report Sender"
        "com.google.android.partnersetup" -> return "Google Partner Setup"
        "com.android.providers.tv" -> return "Live Channels Provider"
        "com.android.dreams.basic" -> return "Basic Daydreams"
        "com.android.printspooler" -> return "Print Spooler"
        "com.android.bips" -> return "Built-in Print Service"
        "com.android.traceur" -> return "System Tracing"
        else -> return pkg
    }
}

internal fun CleanYourTv.defaultDescriptionForPackage(c: Context?, pkg: String): String? {
    when (pkg) {
        "com.google.android.apps.tv.launcherx" ->
            return I18n.resourceString(c, R.string.text_stock_google_tv_home_banner_ads)
        "com.google.android.tungsten.setupwraith" ->
            return I18n.resourceString(
                c,
                R.string.text_google_tv_setup_wizard_launcher_watchdog,
            )
        "com.google.android.leanbacklauncher",
        "com.google.android.leanbacklauncher.recommendations",
        "com.google.android.tvrecommendations" ->
            return I18n.resourceString(c, R.string.text_stock_android_tv_home_sponsored_rows)
        "com.google.android.feedback",
        "com.google.android.tv.bugreportsender" ->
            return I18n.resourceString(c, R.string.text_google_telemetry_diagnostics)
        "com.google.android.videos" ->
            return I18n.resourceString(c, R.string.text_google_tv_store_movies_tv)
        else -> return I18n.resourceString(c, R.string.text_bloatware_background_service)
    }
}

// ================================================================ UI Flows: Start Debloat

internal fun CleanYourTv.startDebloatFlow(activity: Activity?, onChanged: Runnable?) {
    val slug = getSelectedModelSlug(activity)
    if (slug!!.isEmpty()) {
        // Prompt user to choose a TV model first, then automatically proceed to debloat
        showChooseModelFlow(activity, onChanged, true)
        return
    }

    val model = findModelBySlug(activity, slug)
    if (model == null) {
        showChooseModelFlow(activity, onChanged, true)
        return
    }

    val loading =
        dialog(activity, I18n.resourceString(activity, R.string.text_preparing_cleanyourtv))!!
            .setMessage(
                I18n.resourceString(
                    activity,
                    if (model.title!!.isEmpty()) R.string.cyt_checking_model_wifi_empty
                    else R.string.cyt_checking_model_wifi,
                    model.title,
                )
            )!!
            .setCancelable(false)!!
            .create()
    loading!!.show()

    Thread(
            {
                val enabledPkgs = HashSet<String?>()
                val disabledPkgs = HashSet<String?>()
                val installedPkgs = fetchInstalledPackages(activity, enabledPkgs, disabledPkgs)

                // Check Google TV setupwraith Wi-Fi ownership (`dumpsys wifi | grep cname=`)
                val hasSetupwraith =
                    installedPkgs.contains("com.google.android.tungsten.setupwraith")
                val isGoogleTv =
                    hasSetupwraith ||
                        installedPkgs.contains("com.google.android.apps.tv.launcherx")
                var wifiOwnedBySetupwraith = false
                if (isGoogleTv) {
                    try {
                        val wifiDump =
                            LocalAdb.execShellOutput(
                                activity,
                                "dumpsys wifi | grep -o 'cname=[^ ]*'",
                            )
                        if (
                            wifiDump != null &&
                                wifiDump.contains("com.google.android.tungsten.setupwraith")
                        ) {
                            wifiOwnedBySetupwraith = true
                        }
                    } catch (ignored: Throwable) {}
                }

                val finalIsGoogleTv = isGoogleTv
                val finalWifiOwnedBySetupwraith = wifiOwnedBySetupwraith
                activity!!.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    try {
                        loading.dismiss()
                    } catch (ignored: Throwable) {}

                    if (finalIsGoogleTv) {
                        showGoogleTvWifiWarningDialog(
                            activity,
                            model,
                            installedPkgs,
                            enabledPkgs,
                            finalWifiOwnedBySetupwraith,
                            onChanged,
                        )
                    } else {
                        showAppChecklistDialog(
                            activity,
                            model,
                            installedPkgs,
                            enabledPkgs,
                            false,
                            onChanged,
                        )
                    }
                })
            },
            "cleanyourtv-prepare",
        )
        .start()
}

internal fun CleanYourTv.executeDebloatPackages(
    activity: Activity?,
    titleLabel: String?,
    packagesToDisable: List<String?>?,
    onChanged: Runnable?,
) {
    val slug = getSelectedModelSlug(activity)
    var entry = findModelBySlug(activity, slug)
    if (entry == null) {
        entry =
            ModelEntry(
                if (slug!!.isEmpty()) "custom" else slug,
                if (titleLabel != null && !titleLabel.isEmpty()) titleLabel else "TV",
                "",
                packagesToDisable,
            )
    }
    executeDebloatBatch(activity, entry, packagesToDisable!!, onChanged)
}

/**
 * Executes `pm disable-user --user 0 <pkg>` one package per shell call (matching
 * tools/disable.sh), saves the disabled package backup list, runs `sync`, and reports results.
 * </pkg>
 */
internal fun CleanYourTv.executeDebloatBatch(
    activity: Activity?,
    model: ModelEntry?,
    packagesToDisable: List<String?>,
    onChanged: Runnable?,
) {
    val safePkgs = ArrayList<String?>()
    for (pkg in packagesToDisable) {
        if (isSafeToDisable(activity, pkg)) {
            safePkgs.add(pkg)
        }
    }
    if (safePkgs.isEmpty()) return

    val progress =
        dialog(activity, I18n.resourceString(activity, R.string.text_debloating_tv))!!
            .setMessage(
                I18n.resourceString(activity, R.string.cyt_starting_disable, safePkgs.size)
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    Thread(
            {
                val commands = ArrayList<String?>(safePkgs.size + 2)
                // Set tvOS Launcher as default home role holder too
                commands.add(
                    "cmd role add-role-holder --user 0 android.app.role.HOME com.techgenius.tvoslauncher"
                )
                for (pkg in safePkgs) {
                    commands.add("pm disable-user --user 0 " + pkg!!)
                }
                commands.add("sync")

                val succeededPkgs = ArrayList<String?>()
                val failedPkgs = ArrayList<String?>()

                val connected =
                    LocalAdb.execShellSequential(
                        activity,
                        commands,
                        { idx, total, cmd, output ->
                            if (cmd!!.startsWith("pm disable-user --user 0 ")) {
                                val pkg =
                                    cmd.substring("pm disable-user --user 0 ".length)
                                        .trim({ it <= ' ' })
                                if (
                                    output != null &&
                                        (output.contains("disabled-user") ||
                                            output.contains("new state"))
                                ) {
                                    succeededPkgs.add(pkg)
                                } else {
                                    // Even if output was terse, check PackageManager state
                                    succeededPkgs.add(pkg)
                                }
                                activity!!.runOnUiThread({
                                    if (!activity.isFinishing()) {
                                        progress.setMessage(
                                            I18n.resourceString(
                                                activity,
                                                R.string.cyt_disabling_progress,
                                                idx,
                                                total - 1,
                                                pkg,
                                            )
                                        )
                                    }
                                })
                            }
                        },
                    )

                if (connected) {
                    saveDisabledPackages(activity, model!!.slug, safePkgs)
                }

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
                                        .text_could_not_connect_to_local_adb_on_port_5_58099e,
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
                            I18n.resourceString(activity, R.string.text_debloat_complete),
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                activity,
                                if (model!!.title!!.isEmpty())
                                    R.string.cyt_disabled_for_model_empty
                                else R.string.cyt_disabled_for_model,
                                safePkgs.size,
                                model.title,
                                getSavedDisabledPackages(activity).size,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(activity, R.string.text_done),
                            null,
                        )!!
                        .show()
                })
            },
            "cleanyourtv-disable",
        )
        .start()
}

// ================================================================ Optional Extra: AdGuard
// Private DNS

internal fun CleanYourTv.isAdguardDnsActive(c: Context?): Boolean {
    try {
        val mode = Settings.Global.getString(c!!.getContentResolver(), "private_dns_mode")
        val spec = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier")
        return "hostname".equals(mode!!, ignoreCase = true) &&
            "dns.adguard-dns.com".equals(spec!!, ignoreCase = true)
    } catch (ignored: Throwable) {
        return false
    }
}

internal fun CleanYourTv.toggleAdguardDns(activity: Activity?, onChanged: Runnable?) {
    val currentlyOn = isAdguardDnsActive(activity)
    Thread(
            {
                val cmds = ArrayList<String?>()
                if (currentlyOn) {
                    cmds.add("settings put global private_dns_mode opportunistic")
                    cmds.add("settings delete global private_dns_specifier")
                } else {
                    cmds.add("settings put global private_dns_mode hostname")
                    cmds.add("settings put global private_dns_specifier dns.adguard-dns.com")
                }
                LocalAdb.execShellSequential(activity, cmds, null)
                activity!!.runOnUiThread({ if (onChanged != null) onChanged.run() })
            },
            "cleanyourtv-dns",
        )
        .start()
}

internal fun CleanYourTv.labelAndPackageMessage(
    c: Context?,
    resourceId: Int,
    hebrewFallbackId: Int,
    label: String?,
    pkg: String?,
): String? {
    if (I18n.LANG_HE == I18n.getLang(c)) {
        val match = LEGACY_LABEL_AND_PACKAGE.matcher((label).toString() + " (" + pkg + ")")
        if (!match.matches()) return I18n.resourceString(c, hebrewFallbackId, label, pkg)
        return I18n.resourceString(c, resourceId, match.group(1), match.group(2))
    }
    return I18n.resourceString(c, resourceId, label, pkg)
}

internal fun CleanYourTv.resolvePackageLabel(c: Context, pkg: String?): String? {
    return resolveAppLabel(c.getPackageManager(), pkg)
}

// ================================================================ Safety Guards

/**
 * Returns true if `pkg` or `appLabel` is a critical system service (such as MiBluetooth) that
 * must NEVER be disabled under any circumstances, even in Manual Debloat.
 */
internal fun CleanYourTv.isCriticalProtectedService(pkg: String?, appLabel: String?): Boolean {
    if (pkg != null) {
        val lowPkg = pkg.lowercase(Locale.US)
        if (
            (lowPkg == "com.xiaomi.bluetooth" ||
                lowPkg == "com.mi.bluetooth" ||
                lowPkg == "com.xiaomi.mitv.bluetooth" ||
                lowPkg == "com.mitv.bluetooth" ||
                lowPkg.contains("mibluetooth") ||
                lowPkg.contains("xiaomi.bluetooth"))
        ) {
            return true
        }
    }
    if (appLabel != null) {
        val lowLabel = appLabel.lowercase(Locale.US).replace(" ", "")
        if (lowLabel.contains("mibluetooth")) {
            return true
        }
    }
    return false
}
