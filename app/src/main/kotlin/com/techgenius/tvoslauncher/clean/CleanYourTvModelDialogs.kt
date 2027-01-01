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
import com.techgenius.tvoslauncher.clean.CleanYourTv.ModelEntry
import com.techgenius.tvoslauncher.clean.CleanYourTv.SpacedRowItem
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

internal fun CleanYourTv.showBrowseAllModelsDialog(
    activity: Activity?,
    initialQuery: String?,
    onChanged: Runnable?,
    autoContinueToDebloat: Boolean,
) {
    val all = loadIndex(activity)
    val currentSlug = getSelectedModelSlug(activity)

    val q =
        if (initialQuery != null) initialQuery.trim({ it <= ' ' }).lowercase(Locale.US)
        else ""
    val filtered = ArrayList<ModelEntry?>()
    for (m in all) {
        if (
            (q.isEmpty() ||
                m!!.slug!!.lowercase(Locale.US).contains(q) ||
                m.title!!.lowercase(Locale.US).contains(q) ||
                m.headerMeta!!.lowercase(Locale.US).contains(q))
        ) {
            filtered.add(m)
        }
    }

    val rows = ArrayList<SpacedRowItem?>(filtered.size)
    for (i in filtered.indices) {
        val m = filtered.get(i)
        val isCurrent = m!!.slug!!.equals(currentSlug!!, ignoreCase = true)
        val sub =
            "[" +
                m.slug +
                "]  •  " +
                m.packages!!.size +
                " " +
                I18n.resourceString(activity, R.string.text_packages)
        rows.add(SpacedRowItem(m.title, sub, isCurrent))
    }

    val title =
        if (q.isEmpty())
            I18n.resourceString(activity, R.string.cyt_all_tv_models, filtered.size)
        else
            I18n.resourceString(
                activity,
                R.string.cyt_model_search,
                initialQuery,
                filtered.size,
            )

    val adapter = createSpacedAdapter(activity, rows)
    val dlg =
        dialog(activity, title)!!
            .setAdapter(
                adapter,
                { d, which ->
                    if (which >= 0 && which < filtered.size) {
                        val picked = filtered.get(which)
                        setSelectedModel(activity, picked)
                        if (onChanged != null) onChanged.run()
                        if (autoContinueToDebloat) {
                            startDebloatFlow(activity, onChanged)
                        }
                    }
                },
            )!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_search_def46e),
                { d, w ->
                    promptFilterQuery(activity, initialQuery, onChanged, autoContinueToDebloat)
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(activity, R.string.text_scan_apps_adb),
                { d, w ->
                    runAdbPackageSimilarityScan(
                        activity,
                        Build.MODEL,
                        onChanged,
                        autoContinueToDebloat,
                    )
                },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    applyDialogListSpacing(activity, dlg)
}

// ================================================================ Parsing debloat.txt &
// Building Interactive Checklist

/**
 * Parses `assets/cleanyourtv/examples/<slug>/debloat.txt` and builds the interactive checklist
 * of packages present on this TV, including both default bloat/telemetry packages and optional
 * user-choice packages (Assistant, YouTube Music, Play Games, TalkBack, Chromecast, Stock
 * Launcher, etc.). </slug>
 */
internal fun CleanYourTv.resolveDebloatFileForModel(c: Context?, slug: String?): File? {
    val baseDir = getCleanYourTvDir(c)
    val rootDeb = File(baseDir, "debloat.txt")
    if (rootDeb.isFile()) return rootDeb
    if (slug != null && !slug.isEmpty()) {
        val subDeb = File(File(baseDir, slug), "debloat.txt")
        if (subDeb.isFile()) return subDeb
        val ex = findExamplesDir(baseDir)
        if (ex != null) {
            val exDeb = File(File(ex, slug), "debloat.txt")
            if (exDeb.isFile()) return exDeb
        }
    }
    return null
}

internal fun CleanYourTv.buildChecklistForModel(
    c: Context?,
    slug: String?,
    installedPkgs: Set<String?>?,
    skipSetupwraithAndLauncher: Boolean,
): List<DebloatItem?> {
    val activePkgComments = LinkedHashMap<String?, String?>()
    val optionalPkgComments = LinkedHashMap<String?, String?>()

    val debloatFile = resolveDebloatFileForModel(c, slug)
    var currentSection: String? = ""
    if (debloatFile != null && debloatFile.isFile()) {
        try {
            BufferedReader(
                    InputStreamReader(
                        java.io.FileInputStream(debloatFile),
                        StandardCharsets.UTF_8,
                    )
                )
                .use({ br ->
                    var raw: String?
                    while (br.readLine().also { raw = it } != null) {
                        val line = raw!!.trim({ it <= ' ' })
                        if (line.isEmpty()) continue

                        if (line.startsWith("#")) {
                            val afterHash = line.substring(1).trim({ it <= ' ' })
                            var candidatePkg: String? = afterHash
                            var inlineComment: String? = ""
                            val hashIdx = afterHash.indexOf('#')
                            if (hashIdx >= 0) {
                                candidatePkg =
                                    afterHash.substring(0, hashIdx).trim({ it <= ' ' })
                                inlineComment =
                                    afterHash.substring(hashIdx + 1).trim({ it <= ' ' })
                            }
                            if (looksLikePackageName(candidatePkg)) {
                                val desc =
                                    if (!inlineComment!!.isEmpty()) inlineComment
                                    else currentSection
                                optionalPkgComments.put(candidatePkg, desc)
                            } else if (
                                (!afterHash.startsWith("Disabled ") &&
                                    !afterHash.startsWith("Already ") &&
                                    !afterHash.startsWith("System ") &&
                                    !afterHash.startsWith("Android ") &&
                                    !afterHash.startsWith("Restore:") &&
                                    !afterHash.startsWith("while ") &&
                                    !afterHash.contains("pm enable"))
                            ) {
                                currentSection = afterHash
                            }
                            continue
                        }

                        var pkg: String? = line
                        var inlineComment: String? = ""
                        val hashIdx = line.indexOf('#')
                        if (hashIdx >= 0) {
                            pkg = line.substring(0, hashIdx).trim({ it <= ' ' })
                            inlineComment = line.substring(hashIdx + 1).trim({ it <= ' ' })
                        }
                        if (looksLikePackageName(pkg)) {
                            val desc =
                                if (!inlineComment!!.isEmpty()) inlineComment
                                else currentSection
                            activePkgComments.put(pkg, desc)
                        }
                    }
                })
        } catch (ignored: Throwable) {}
    } else {
        val model = findModelBySlug(c, slug)
        if (model != null && model.packages != null) {
            for (pkg in model.packages) {
                activePkgComments.put(pkg, "")
            }
        }
    }

    // Also add standard CleanYourTV prompt preference-dependent optional packages if installed
    // on this TV
    val promptChoiceDefaults = LinkedHashMap<String?, String?>()
    promptChoiceDefaults.put(
        "com.google.android.katniss",
        I18n.resourceString(c, R.string.text_google_assistant_voice_search_optional),
    )
    promptChoiceDefaults.put(
        "com.google.android.youtube.tvmusic",
        I18n.resourceString(c, R.string.text_youtube_music_optional),
    )
    promptChoiceDefaults.put(
        "com.google.android.play.games",
        I18n.resourceString(c, R.string.text_google_play_games_optional),
    )
    promptChoiceDefaults.put(
        "com.google.android.marvin.talkback",
        I18n.resourceString(c, R.string.text_android_accessibility_suite_talkback_opt),
    )
    promptChoiceDefaults.put(
        "com.google.android.apps.mediashell",
        I18n.resourceString(c, R.string.text_chromecast_built_in_google_cast_receiver),
    )
    promptChoiceDefaults.put(
        "com.google.android.tv.remote.service",
        I18n.resourceString(c, R.string.text_android_tv_remote_service_optional_keep),
    )

    for (e in promptChoiceDefaults.entries) {
        if (!activePkgComments.containsKey(e.key) && !optionalPkgComments.containsKey(e.key)) {
            optionalPkgComments.put(e.key, e.value)
        }
    }

    val pm = c!!.getPackageManager()
    val primaryItems = ArrayList<DebloatItem?>()
    val optionalItems = ArrayList<DebloatItem?>()

    // 1. Add active packages from the selected model's debloat.txt that exist on this TV.
    //    Optional choice apps are never auto-selected and are placed at the bottom of the list.
    for (e in activePkgComments.entries) {
        val pkg = e.key
        if (!installedPkgs!!.contains(pkg)) continue
        if (!isSafeToDisable(c, pkg)) continue

        val isSetupOrLauncher =
            ("com.google.android.tungsten.setupwraith" == pkg ||
                "com.google.android.apps.tv.launcherx" == pkg ||
                "com.google.android.leanbacklauncher" == pkg)
        val skippedByWifiGuard = skipSetupwraithAndLauncher && isSetupOrLauncher
        val isOptional = isOptionalChoicePackage(pkg, e.value)

        val label = resolveAppLabel(pm, pkg)
        var desc: String? = e.value
        if (desc == null || desc.isEmpty()) {
            desc = defaultDescriptionForPackage(c, pkg!!)
        }
        if (isOptional || skippedByWifiGuard) {
            optionalItems.add(DebloatItem(pkg, label, desc, true, false))
        } else {
            primaryItems.add(DebloatItem(pkg, label, desc, false, true))
        }
    }

    // 2. Add optional commented-out / prompt-choice packages that exist on this TV
    //    (unchecked by default and placed at the bottom of the list)
    for (e in optionalPkgComments.entries) {
        val pkg = e.key
        if (activePkgComments.containsKey(pkg)) continue
        if (!installedPkgs!!.contains(pkg)) continue
        if (!isSafeToDisable(c, pkg)) continue

        val label = resolveAppLabel(pm, pkg)
        var desc: String? = e.value
        if (desc == null || desc.isEmpty()) {
            desc = defaultDescriptionForPackage(c, pkg!!)
        }
        optionalItems.add(DebloatItem(pkg, label, desc, true, false))
    }

    val items = ArrayList<DebloatItem?>(primaryItems.size + optionalItems.size)
    items.addAll(primaryItems)
    items.addAll(optionalItems)
    return items
}
