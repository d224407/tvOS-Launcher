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
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.execShellOutput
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

internal fun CleanYourTv.getExtractedModelCountOnDisk(c: Context?): Int {
    val baseDir = getCleanYourTvDir(c)
    val ex = findExamplesDir(baseDir)
    if (ex != null && ex.isDirectory()) {
        val dirs = ex.listFiles()
        if (dirs != null) {
            var count = 0
            for (d in dirs) {
                if (d!!.isDirectory()) count++
            }
            return count
        }
    }
    if (File(baseDir, "debloat.txt").isFile()) return 1
    return 0
}

internal fun CleanYourTv.hasFullExamplesExtracted(c: Context?): Boolean {
    return getExtractedModelCountOnDisk(c) > 1
}

internal fun CleanYourTv.getDownloadStatusSummary(c: Context?): String? {
    val n = getExtractedModelCountOnDisk(c)
    if (n > 1) {
        return I18n.resourceString(c, R.string.message_downloaded_1_s_tv_models_ready, n)
    }
    if (n == 1 && hasCleanYourTvFiles(c)) {
        val slug = getSelectedModelSlug(c)
        return I18n.resourceString(
            c,
            R.string.cyt_one_model_kept,
            if (slug!!.isEmpty()) "selected-tv" else slug,
        )
    }
    return I18n.resourceString(c, R.string.text_not_downloaded_tap_to_download)
}

internal fun CleanYourTv.downloadAndExtractLatestRelease(activity: Activity?, onDone: Runnable?) {
    val progress =
        dialog(activity, I18n.resourceString(activity, R.string.text_downloading_cleanyourtv))!!
            .setMessage(
                I18n.resourceString(activity, R.string.text_downloading_to_download_folder)
            )!!
            .setCancelable(false)!!
            .create()
    progress!!.show()

    Thread(
            {
                var ok = false
                var modelCount = 0
                var errMsg: String? = ""
                val baseDir = getCleanYourTvDir(activity)
                val tempZip = File(baseDir, "cleanyourtv-latest.zip")
                try {
                    if (!baseDir.exists()) baseDir.mkdirs()
                    val existing = baseDir.listFiles()
                    if (existing != null && existing.size > 0) {
                        activity!!.runOnUiThread({
                            if (!activity.isFinishing() && progress.isShowing()) {
                                progress.setMessage(
                                    I18n.resourceString(
                                        activity,
                                        R.string.text_preparing_download_folder,
                                    )
                                )
                            }
                        })
                        for (f in existing) {
                            deleteRecursive(f)
                        }
                    }

                    // 1. Resolve latest release zip URL from
                    // https://api.github.com/repos/Gathin23/cleanyourtv/releases/latest
                    var zipUrl: String? = null
                    try {
                        val apiConn =
                            java.net
                                .URL(
                                    "https://api.github.com/repos/Gathin23/cleanyourtv/releases/latest"
                                )
                                .openConnection() as java.net.HttpURLConnection?
                        apiConn!!.setConnectTimeout(8000)
                        apiConn.setReadTimeout(8000)
                        apiConn.setRequestProperty("User-Agent", "tvOS-Launcher")
                        apiConn.setRequestProperty("Accept", "application/vnd.github+json")
                        if (apiConn.getResponseCode() == 200) {
                            val sb = StringBuilder()
                            BufferedReader(
                                    InputStreamReader(
                                        apiConn.getInputStream(),
                                        StandardCharsets.UTF_8,
                                    )
                                )
                                .use({ br ->
                                    var line: String?
                                    while (br.readLine().also { line = it } != null) sb.append(
                                        line
                                    )
                                })
                            val json = org.json.JSONObject(sb.toString())
                            val tag = json.optString("tag_name", "").trim({ it <= ' ' })
                            if (!tag.isEmpty()) {
                                zipUrl =
                                    "https://codeload.github.com/Gathin23/cleanyourtv/zip/refs/tags/" +
                                        tag
                            } else {
                                zipUrl = json.optString("zipball_url", null!!)
                            }
                        }
                        apiConn.disconnect()
                    } catch (ignored: Throwable) {}

                    if (zipUrl == null || zipUrl.isEmpty()) {
                        zipUrl =
                            "https://codeload.github.com/Gathin23/cleanyourtv/zip/refs/heads/main"
                    }

                    // 2. Download source code zip to Download folder with live progress
                    val dlConn =
                        java.net.URL(zipUrl).openConnection() as java.net.HttpURLConnection?
                    dlConn!!.setInstanceFollowRedirects(true)
                    dlConn.setConnectTimeout(12000)
                    dlConn.setReadTimeout(25000)
                    dlConn.setRequestProperty("User-Agent", "tvOS-Launcher")
                    val contentLen = dlConn.getContentLength()
                    var totalRead = 0L
                    var lastUiUpdate = 0L
                    try {
                        dlConn
                            .getInputStream()!!
                            .use({ `in` ->
                                FileOutputStream(tempZip)
                                    .use({ fos ->
                                        val buf = ByteArray(16384)
                                        var r: Int
                                        while (`in`.read(buf).also { r = it } != -1) {
                                            fos.write(buf, 0, r)
                                            totalRead += r.toLong()
                                            val now = System.currentTimeMillis()
                                            if (now - lastUiUpdate > 120L) {
                                                lastUiUpdate = now
                                                val kb = totalRead / 1024L
                                                val pct =
                                                    if (contentLen > 0)
                                                        Math.min(
                                                                100L,
                                                                (totalRead * 100L) / contentLen,
                                                            )
                                                            .toInt()
                                                    else -1
                                                activity!!.runOnUiThread({
                                                    if (
                                                        !activity.isFinishing() &&
                                                            progress.isShowing()
                                                    ) {
                                                        val progStr =
                                                            if (pct >= 0)
                                                                (pct.toString() +
                                                                    "% · " +
                                                                    kb +
                                                                    " KB")
                                                            else (kb.toString() + " KB")
                                                        progress.setMessage(
                                                            I18n.resourceString(
                                                                activity,
                                                                R.string
                                                                    .message_downloading_to_download_folder_1_s,
                                                                progStr,
                                                            )
                                                        )
                                                    }
                                                })
                                            }
                                        }
                                    })
                            })
                    } finally {
                        dlConn.disconnect()
                    }

                    // 3. Unzip cleanyourtv-x.x.x/examples/... with live progress
                    val canonicalBase = baseDir.getCanonicalPath()
                    var extractedFiles = 0
                    var lastUnzipUi = 0L
                    java.util.zip
                        .ZipInputStream(
                            java.io.BufferedInputStream(java.io.FileInputStream(tempZip))
                        )
                        .use({ zis ->
                            var ze: java.util.zip.ZipEntry?
                            val buf = ByteArray(16384)
                            while (zis.getNextEntry().also { ze = it } != null) {
                                val name = ze!!.getName()
                                if (!ze!!.isDirectory() && name!!.contains("/examples/")) {
                                    val outFile = File(baseDir, name)
                                    if (outFile.getCanonicalPath().startsWith(canonicalBase)) {
                                        val parent = outFile.getParentFile()
                                        if (parent != null && !parent.exists()) parent.mkdirs()
                                        FileOutputStream(outFile)
                                            .use({ fos ->
                                                var r: Int
                                                while (zis.read(buf).also { r = it } != -1) {
                                                    fos.write(buf, 0, r)
                                                }
                                            })
                                        extractedFiles++
                                        val now = System.currentTimeMillis()
                                        if (now - lastUnzipUi > 120L) {
                                            lastUnzipUi = now
                                            val extCount = extractedFiles
                                            activity!!.runOnUiThread({
                                                if (
                                                    !activity.isFinishing() &&
                                                        progress.isShowing()
                                                ) {
                                                    progress.setMessage(
                                                        I18n.resourceString(
                                                            activity,
                                                            R.string
                                                                .message_unzipping_tv_models_in_download_folder_1_s_files,
                                                            extCount,
                                                        )
                                                    )
                                                }
                                            })
                                        }
                                    }
                                }
                                zis.closeEntry()
                            }
                        })

                    // 4. Delete the temporary zip file so no zip leftover remains
                    if (tempZip.exists()) {

                        tempZip.delete()
                    }

                    // 5. Load models from cleanyourtv-x.x.x/examples
                    activity!!.runOnUiThread({
                        if (!activity.isFinishing() && progress.isShowing()) {
                            progress.setMessage(
                                I18n.resourceString(activity, R.string.text_loading_tv_models)
                            )
                        }
                    })
                    invalidateModelCache()
                    val loaded = loadIndex(activity)
                    modelCount = loaded.size
                    ok = modelCount > 0
                } catch (t: Throwable) {
                    errMsg = if (t.message != null) t.message else t.toString()
                } finally {
                    if (tempZip.exists()) {

                        tempZip.delete()
                    }
                }

                val finalOk = ok
                val finalCount = modelCount
                val finalErr = errMsg
                activity!!.runOnUiThread({
                    if (activity.isFinishing()) return@runOnUiThread
                    try {
                        progress.dismiss()
                    } catch (ignored: Throwable) {}

                    if (finalOk) {
                        if (onDone != null) onDone.run()
                    } else {
                        dialog(
                                activity,
                                I18n.resourceString(activity, R.string.text_download_failed),
                            )!!
                            .setMessage(
                                I18n.resourceString(
                                    activity,
                                    R.string
                                        .message_could_not_download_cleanyourtv_from_github_1_s,
                                    finalErr,
                                )
                            )!!
                            .setPositiveButton(
                                I18n.resourceString(activity, R.string.text_retry),
                                { d, w -> downloadAndExtractLatestRelease(activity, onDone) },
                            )!!
                            .setNegativeButton(
                                I18n.resourceString(activity, R.string.text_cancel),
                                null,
                            )!!
                            .show()
                    }
                })
            },
            "cyt-download",
        )
        .start()
}

internal fun CleanYourTv.promptDownloadRequired(
    activity: Activity?,
    deletedWarning: Boolean,
    onDownloaded: Runnable?,
) {
    val count = loadIndex(activity).size
    val onlyOneKept = !deletedWarning && count == 1
    val title =
        if (deletedWarning)
            I18n.resourceString(activity, R.string.text_cleanyourtv_files_missing)
        else
            (if (onlyOneKept)
                I18n.resourceString(activity, R.string.text_download_all_tv_models_again)
            else I18n.resourceString(activity, R.string.text_download_cleanyourtv_required))
    val msg =
        if (deletedWarning)
            I18n.resourceString(
                activity,
                R.string.text_your_selected_tv_model_s_files_in_the_do,
            )
        else
            (if (onlyOneKept)
                I18n.resourceString(
                    activity,
                    R.string.text_only_your_currently_selected_tv_model_is,
                )
            else
                I18n.resourceString(
                    activity,
                    R.string.text_please_download_cleanyourtv_first_it_wil,
                ))
    dialog(activity, title)!!
        .setMessage(msg)!!
        .setPositiveButton(
            I18n.resourceString(activity, R.string.text_download_cleanyourtv_now),
            { d, w -> downloadAndExtractLatestRelease(activity, onDownloaded) },
        )!!
        .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
        .show()
}

/**
 * Fetches the full installed package set from PackageManager (instant with QUERY_ALL_PACKAGES)
 * plus a single combined ADB `pm list packages` query.
 */
internal fun CleanYourTv.fetchInstalledPackages(
    c: Context?,
    outEnabled: MutableSet<String?>?,
    outDisabled: MutableSet<String?>?,
): Set<String?> {
    val all = HashSet<String?>()
    var gotAdbLists = false
    try {
        val combinedOut =
            LocalAdb.execShellOutput(
                c,
                "pm list packages -e --user 0; echo '__CYT_DISABLED__'; pm list packages -d --user 0",
            )
        if (combinedOut != null && !combinedOut.isEmpty()) {
            var inDisabledSection = false
            for (line in
                combinedOut
                    .split(("\\r?\\n").toRegex())
                    .dropLastWhile({ it.isEmpty() })
                    .toTypedArray()) {
                val s = line.trim({ it <= ' ' })
                if ("__CYT_DISABLED__" == s) {
                    inDisabledSection = true
                    continue
                }
                if (s.startsWith("package:")) {
                    val pkg = s.substring("package:".length).trim({ it <= ' ' })
                    if (!pkg.isEmpty()) {
                        gotAdbLists = true
                        all.add(pkg)
                        if (inDisabledSection) {
                            if (outDisabled != null) outDisabled.add(pkg)
                            if (outEnabled != null) outEnabled.remove(pkg)
                        } else {
                            if (outEnabled != null) outEnabled.add(pkg)
                        }
                    }
                }
            }
        }
    } catch (ignored: Throwable) {}

    // Also merge PackageManager view (including disabled/uninstalled-for-user packages)
    try {
        val pm = c!!.getPackageManager()
        val flags =
            PackageManager.MATCH_UNINSTALLED_PACKAGES or
                PackageManager.MATCH_DISABLED_COMPONENTS
        val pis = pm!!.getInstalledPackages(flags)
        if (pis != null) {
            for (pi in pis) {
                if (pi == null || pi.packageName == null) continue
                val pkg = pi.packageName
                all.add(pkg)
                if (!gotAdbLists && pi.applicationInfo != null) {
                    val enabled = isPackageCurrentlyEnabled(pm, pkg, pi.applicationInfo)
                    if (enabled) {
                        if (outEnabled != null) outEnabled.add(pkg)
                    } else {
                        if (outDisabled != null) outDisabled.add(pkg)
                    }
                }
            }
        }
    } catch (ignored: Throwable) {}

    return all
}
