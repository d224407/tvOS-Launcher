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
import com.techgenius.tvoslauncher.media.Suggestions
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

internal fun CleanYourTv.dialog(c: Context?, title: String?): AlertDialog.Builder? {
    return AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
        .setTitle(title)
}

/**
 * Asks the user if they want to delete unnecessary CleanYourTV model files to save space. If
 * Yes, shows a progress popup while moving the selected model's files and deleting the rest on
 * a background thread.
 */
internal fun CleanYourTv.promptCleanUpUnnecessaryFiles(
    activity: Activity?,
    selectedEntry: ModelEntry?,
    onDone: Runnable?,
) {
    if (selectedEntry == null || !hasFullExamplesExtracted(activity)) {
        if (onDone != null) onDone.run()
        return
    }
    dialog(activity, I18n.resourceString(activity, R.string.text_clean_up_space))!!
        .setMessage(
            I18n.resourceString(
                activity,
                R.string.message_selected_tv_model_1_s_would_you_like_to_delete_t,
                selectedEntry.title,
            )
        )!!
        .setPositiveButton(
            I18n.resourceString(activity, R.string.text_yes_delete_unnecessary_files),
            { d, w ->
                val delProgress =
                    dialog(
                            activity,
                            I18n.resourceString(activity, R.string.text_cleaning_up_files),
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                activity,
                                R.string.text_preparing_to_clean_up_unnecessary_files,
                            )
                        )!!
                        .setCancelable(false)!!
                        .create()
                delProgress!!.show()

                Thread(
                        {
                            try {
                                val baseDir = getCleanYourTvDir(activity)
                                val examplesDir = findExamplesDir(baseDir)
                                if (examplesDir != null && examplesDir.isDirectory()) {
                                    val modelDir = File(examplesDir, selectedEntry.slug!!)
                                    if (modelDir.isDirectory()) {
                                        // 1. Copy selected model's files directly into baseDir
                                        // FIRST so they are safe
                                        val mFiles = modelDir.listFiles()
                                        if (mFiles != null) {
                                            for (mf in mFiles) {
                                                if (mf!!.isFile()) {
                                                    val dst = File(baseDir, mf.getName())
                                                    java.io
                                                        .FileInputStream(mf)
                                                        .use({ fis ->
                                                            FileOutputStream(dst)
                                                                .use({ fos ->
                                                                    val buf = ByteArray(8192)
                                                                    var r: Int
                                                                    while (
                                                                        fis.read(buf).also {
                                                                            r = it
                                                                        } != -1
                                                                    ) {
                                                                        fos.write(buf, 0, r)
                                                                    }
                                                                })
                                                        })
                                                }
                                            }
                                        }
                                        FileOutputStream(File(baseDir, ".selected_slug"))
                                            .use({ sfos ->
                                                sfos.write(
                                                    selectedEntry.slug.toByteArray(
                                                        StandardCharsets.UTF_8
                                                    )
                                                )
                                            })
                                    }

                                    // 2. Delete all model folders in examplesDir with live
                                    // progress
                                    val allDirs = examplesDir.listFiles()
                                    if (allDirs != null) {
                                        val total = allDirs.size
                                        var lastUi = 0L
                                        for (i in 0 until total) {
                                            deleteRecursive(allDirs[i])
                                            val now = System.currentTimeMillis()
                                            if (now - lastUi > 120L || i == total - 1) {
                                                lastUi = now
                                                val done = i + 1
                                                activity!!.runOnUiThread({
                                                    if (
                                                        !activity.isFinishing() &&
                                                            delProgress.isShowing()
                                                    ) {
                                                        delProgress.setMessage(
                                                            I18n.resourceString(
                                                                activity,
                                                                R.string
                                                                    .message_deleting_unnecessary_model_files_1_s_2_s,
                                                                done,
                                                                total,
                                                            )
                                                        )
                                                    }
                                                })
                                            }
                                        }
                                    }

                                    // 3. Delete the empty cleanyourtv-x.x.x wrapper directory
                                    val topChildren = baseDir.listFiles()
                                    if (topChildren != null) {
                                        for (ch in topChildren) {
                                            if (ch!!.isDirectory()) {
                                                deleteRecursive(ch)
                                            }
                                        }
                                    }
                                }
                                synchronized(CleanYourTv::class.java) {
                                    cachedModels = listOf<ModelEntry?>(selectedEntry)
                                }
                            } catch (ignored: Throwable) {}

                            activity!!.runOnUiThread({
                                if (activity.isFinishing()) return@runOnUiThread
                                try {
                                    delProgress.dismiss()
                                } catch (ignored: Throwable) {}

                                if (onDone != null) onDone.run()
                            })
                        },
                        "cyt-cleanup",
                    )
                    .start()
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(activity, R.string.text_no_keep_all),
            { d, w -> if (onDone != null) onDone.run() },
        )!!
        .setCancelable(false)!!
        .show()
}

internal fun CleanYourTv.styleDialogButtons(activity: Activity?, dlg: AlertDialog?) {
    if (dlg == null) return
    val btnIds =
        intArrayOf(
            DialogInterface.BUTTON_POSITIVE,
            DialogInterface.BUTTON_NEUTRAL,
            DialogInterface.BUTTON_NEGATIVE,
        )
    val marginH = dp(activity!!, 6f)
    val marginV = dp(activity, 5f)
    val padH = dp(activity, 14f)
    val padV = dp(activity, 8f)
    var parentBar: ViewGroup? = null
    for (id in btnIds) {
        val b = dlg.getButton(id)
        if (b == null) continue
        b.setPaddingRelative(padH, padV, padH, padV)
        val lp = b.getLayoutParams()
        if (lp is ViewGroup.MarginLayoutParams) {
            val mlp = lp as ViewGroup.MarginLayoutParams?
            mlp!!.setMargins(marginH, marginV, marginH, marginV)
            b.setLayoutParams(mlp)
        }
        if (b.getParent() is ViewGroup) {
            parentBar = b.getParent() as ViewGroup?
        }
    }
    if (parentBar != null) {
        parentBar.setPaddingRelative(
            dp(activity, 12f),
            dp(activity, 8f),
            dp(activity, 12f),
            dp(activity, 8f),
        )
        parentBar.setClipToPadding(false)
        parentBar.setClipChildren(false)
    }
}

internal fun CleanYourTv.applyDialogListSpacing(activity: Activity?, dlg: AlertDialog?) {
    if (dlg == null) return
    val lv = dlg.getListView()
    if (lv != null) {
        lv.setDivider(ColorDrawable(Color.TRANSPARENT))
        lv.setDividerHeight(dp(activity!!, 9f))
        val padH = dp(activity, 14f)
        val padV = dp(activity, 8f)
        lv.setPaddingRelative(padH, padV, padH, padV)
        lv.setClipToPadding(false)
    }
    styleDialogButtons(activity, dlg)
}

internal fun CleanYourTv.promptFilterQuery(
    activity: Activity?,
    currentQuery: String?,
    onChanged: Runnable?,
    autoContinueToDebloat: Boolean,
) {
    val input = EditText(activity)
    input.setSingleLine(true)
    input.setHint(
        I18n.resourceString(activity, R.string.text_e_g_tcl_sony_hisense_xiaomi_philips_skyw)
    )
    if (currentQuery != null && !currentQuery.isEmpty()) {
        input.setText(currentQuery)
        input.setSelection(currentQuery.length)
    }
    val pad = Math.round(16 * activity!!.getResources()!!.getDisplayMetrics()!!.density)
    val box = FrameLayout(activity)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(input)

    val dlg =
        dialog(
                activity,
                I18n.resourceString(activity, R.string.text_search_tv_model_or_brand),
            )!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_search_946f53),
                { d, w ->
                    val nextQ = input.getText()!!.toString().trim({ it <= ' ' })
                    showBrowseAllModelsDialog(activity, nextQ, onChanged, autoContinueToDebloat)
                },
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    Ui.setupDialogEditText(input, dlg)
    styleDialogButtons(activity, dlg)
    input.requestFocus()
}

/**
 * Google TV Wi-Fi setupwraith warning required by the CleanYourTV prompt: On Google TV, a Wi-Fi
 * network saved during initial setup belongs to com.google.android.tungsten.setupwraith.
 * Disabling setupwraith deletes that saved Wi-Fi network unless the user forgets & re-adds
 * Wi-Fi in Settings first.
 */
internal fun CleanYourTv.showGoogleTvWifiWarningDialog(
    activity: Activity?,
    model: ModelEntry?,
    installedPkgs: Set<String?>?,
    enabledPkgs: Set<String?>?,
    wifiOwnedBySetupwraith: Boolean,
    onChanged: Runnable?,
) {
    val statusLine =
        if (wifiOwnedBySetupwraith)
            I18n.resourceString(
                activity,
                R.string.text_detected_your_current_wi_fi_network_is_o,
            )
        else
            I18n.resourceString(
                activity,
                R.string.text_google_tv_notice_setupwraith_wi_fi_check,
            )

    val msg =
        statusLine +
            I18n.resourceString(
                activity,
                R.string.message_on_google_tv_sets_wi_fi_networks_saved_during_in,
            )

    val options =
        arrayOf<String?>(
            I18n.resourceString(activity, R.string.text_re_added_wi_fi_continue),
            I18n.resourceString(activity, R.string.text_wi_fi_settings),
            I18n.resourceString(activity, R.string.text_skip_setupwraith),
        )

    val dlg =
        dialog(activity, I18n.resourceString(activity, R.string.text_google_tv_wi_fi_warning))!!
            .setMessage(msg)!!
            .setPositiveButton(
                options[0],
                { d, w ->
                    showAppChecklistDialog(
                        activity,
                        model!!,
                        installedPkgs,
                        enabledPkgs,
                        false,
                        onChanged,
                    )
                },
            )!!
            .setNeutralButton(
                options[1],
                { d, w ->
                    val wifi = Intent(Settings.ACTION_WIFI_SETTINGS)
                    if (!Suggestions.start(activity!!, wifi)) {
                        Suggestions.start(activity, Intent(Settings.ACTION_SETTINGS))
                    }
                },
            )!!
            .setNegativeButton(
                options[2],
                { d, w ->
                    showAppChecklistDialog(
                        activity,
                        model!!,
                        installedPkgs,
                        enabledPkgs,
                        true,
                        onChanged,
                    )
                },
            )!!
            .create()
    dlg!!.show()
    styleDialogButtons(activity, dlg)
}

/**
 * Interactive multi-choice checklist dialog asking the user which apps to disable, just like
 * the CleanYourTV prompt, with spaced card rows and spaced bottom buttons.
 */
internal fun CleanYourTv.showAppChecklistDialog(
    activity: Activity?,
    model: ModelEntry,
    installedPkgs: Set<String?>?,
    enabledPkgs: Set<String?>?,
    skipSetupwraithAndLauncher: Boolean,
    onChanged: Runnable?,
) {
    val items =
        buildChecklistForModel(activity, model.slug, installedPkgs, skipSetupwraithAndLauncher)

    // If the selected model had very few matching apps on this TV, also offer scanning by
    // package names
    if (items.isEmpty()) {
        val emptyDlg =
            dialog(
                    activity,
                    I18n.resourceString(activity, R.string.text_no_matching_apps_found),
                )!!
                .setMessage(
                    labelAndPackageMessage(
                        activity,
                        R.string.cyt_no_model_packages_scan,
                        R.string.cyt_no_model_packages_scan_hebrew_fallback,
                        model.title,
                        model.slug,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(activity, R.string.text_scan_installed_apps),
                    { d, w ->
                        runAdbPackageSimilarityScan(activity, Build.MODEL, onChanged, true)
                    },
                )!!
                .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
                .create()
        emptyDlg!!.show()
        styleDialogButtons(activity, emptyDlg)
        return
    }

    val title =
        I18n.resourceString(
            activity,
            if (model.title!!.isEmpty()) R.string.cyt_select_apps_for_model_empty
            else R.string.cyt_select_apps_for_model,
            model.title,
            items.size,
        )

    val adapter =
        object : ArrayAdapter<DebloatItem?>(activity!!, 0, items) {
            public override fun getView(
                position: Int,
                convertView: View?,
                parent: ViewGroup,
            ): View {
                val rowBox: LinearLayout?
                val tvTitle: TextView?
                val tvSub: TextView?
                val tvBadge: TextView?
                if (convertView is LinearLayout && convertView.getTag() is Array<*>) {
                    rowBox = convertView
                    val refs = rowBox.tag as Array<*>
                    tvTitle = refs[0] as TextView?
                    tvSub = refs[1] as TextView?
                    tvBadge = refs[2] as TextView?
                } else {
                    rowBox = LinearLayout(activity)
                    rowBox.setOrientation(LinearLayout.HORIZONTAL)
                    rowBox.setGravity(Gravity.CENTER_VERTICAL)
                    val padH = dp(activity!!, 16f)
                    val padV = dp(activity, 11f)
                    rowBox.setPaddingRelative(padH, padV, padH, padV)

                    val cardBg = GradientDrawable()
                    cardBg.setCornerRadius(dp(activity, 10f).toFloat())
                    cardBg.setColor(0x16FFFFFF)
                    rowBox.setBackground(cardBg)

                    val texts = LinearLayout(activity)
                    texts.setOrientation(LinearLayout.VERTICAL)

                    tvTitle = TextView(activity)
                    tvTitle.setTypeface(Ui.font(activity, "semibold"))
                    tvTitle.setTextSize(15f)
                    tvTitle.setTextColor(-0xb0b0a)
                    tvTitle.setSingleLine(true)
                    tvTitle.setEllipsize(TextUtils.TruncateAt.END)
                    texts.addView(
                        tvTitle,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ),
                    )

                    tvSub = TextView(activity)
                    tvSub.setTypeface(Ui.font(activity, "regular"))
                    tvSub.setTextSize(12f)
                    tvSub.setTextColor(-0x55000001)
                    tvSub.setMaxLines(2)
                    tvSub.setEllipsize(TextUtils.TruncateAt.END)
                    val slp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    slp.topMargin = dp(activity, 4f)
                    texts.addView(tvSub, slp)

                    rowBox.addView(
                        texts,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )

                    tvBadge = TextView(activity)
                    tvBadge.setTypeface(Ui.font(activity, "semibold"))
                    tvBadge.setTextSize(16f)
                    tvBadge.setGravity(Gravity.CENTER)
                    val blp = LinearLayout.LayoutParams(dp(activity, 32f), dp(activity, 32f))
                    blp.setMarginStart(dp(activity, 12f))
                    rowBox.addView(tvBadge, blp)

                    rowBox.setTag(arrayOf<TextView?>(tvTitle, tvSub, tvBadge))
                }

                val it = getItem(position)
                if (it != null) {
                    val alreadyDisabled =
                        !enabledPkgs!!.isEmpty() && !enabledPkgs.contains(it.pkg)
                    val stateTag =
                        if (alreadyDisabled)
                            I18n.resourceString(activity, R.string.text_already_disabled)
                        else
                            (if (it.optionalChoice)
                                I18n.resourceString(activity, R.string.text_optional)
                            else "")
                    tvTitle!!.setText(it.appLabel!! + stateTag)
                    tvTitle.setTextColor(if (it.checked) -0xb0b0a else -0x4c0b0b0a)
                    val sub =
                        it.pkg!! +
                            (if (it.description!!.isEmpty()) "" else "  •  " + it.description)
                    tvSub!!.setText(sub)

                    val badgeBg = GradientDrawable()
                    badgeBg.setCornerRadius(dp(activity!!, 8f).toFloat())
                    if (it.checked) {
                        badgeBg.setColor(-0xd15fbd)
                        tvBadge!!.setText("✓")
                        tvBadge.setTextColor(Color.WHITE)
                    } else {
                        badgeBg.setColor(0x22FFFFFF)
                        badgeBg.setStroke(Math.max(1, dp(activity, 1.5f)), 0x66FFFFFF)
                        tvBadge!!.setText("")
                    }
                    tvBadge.setBackground(badgeBg)
                }
                return rowBox
            }
        }

    val dlg =
        dialog(activity, title)!!
            .setAdapter(adapter, null)!!
            .setPositiveButton(
                I18n.resourceString(activity, R.string.text_disable_selected),
                { d, w ->
                    val toDisable = ArrayList<String?>()
                    for (it in items) {
                        if (it!!.checked) {
                            toDisable.add(it.pkg)
                        }
                    }
                    if (toDisable.isEmpty()) return@setPositiveButton
                    executeDebloatBatch(activity, model, toDisable, onChanged)
                },
            )!!
            .setNeutralButton(
                I18n.resourceString(activity, R.string.text_select_all_none),
                null,
            )!!
            .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
            .create()
    dlg!!.show()
    applyDialogListSpacing(activity, dlg)

    // Toggle individual item checkbox in-place without closing the dialog
    val lv = dlg.getListView()
    if (lv != null) {
        lv.setOnItemClickListener({ parent, view, position, id ->
            if (position >= 0 && position < items.size) {
                val it = items.get(position)
                it!!.checked = !it.checked
                adapter.notifyDataSetChanged()
            }
        })
    }

    // Toggle Select All / None in-place without closing the dialog
    val neutralBtn = dlg.getButton(DialogInterface.BUTTON_NEUTRAL)
    if (neutralBtn != null) {
        neutralBtn.setOnClickListener({ v ->
            var anyUnchecked = false
            for (it in items) {
                if (!it!!.checked) {
                    anyUnchecked = true
                    break
                }
            }
            for (it in items) {
                it!!.checked = anyUnchecked
            }
            adapter.notifyDataSetChanged()
        })
    }
}
