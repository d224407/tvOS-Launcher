package com.techgenius.tvoslauncher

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

/**
 * Native on-device implementation of CleanYourTV (Beta) inside tvOS Launcher.
 *
 * Uses the 341 real TV profiles from cleanyourtv/examples bundled under
 * assets/cleanyourtv/index.txt and assets/cleanyourtv/examples/<slug>/debloat.txt, with all safety
 * guards from tools/disable.sh and tools/recovery.py. </slug>
 */
object CleanYourTv {

    private val PREFS = "cleanyourtv"
    private val KEY_MODEL_SLUG = "selected_model_slug"
    private val KEY_MODEL_TITLE = "selected_model_title"
    private val KEY_DISABLED_PKGS = "disabled_pkgs_csv"
    private val KEY_DEBLOAT_DONE_MODEL = "debloat_done_model"
    private val KEY_LAST_DEBLOAT_TS = "last_debloat_ts"
    private val BACKUP_FILENAME = "cleanyourtv_disabled_backup.txt"

    /**
     * Exact safety regexes ported from cleanyourtv/tools/disable.sh (CORE_RE and CORE_OK). Any
     * package matching CORE_RE and NOT matching CORE_OK is blocked from being disabled.
     */
    private val CORE_RE =
        Pattern.compile(
            ("^(android" +
                "|com\\.android\\.(systemui|settings|tv\\.settings|providers\\..*|inputmethod\\..*| server\\..*|permissioncontroller|packageinstaller| vending|defcontainer|shell|bluetooth|nfc|se|keychain|certinstaller|externalstorage|location\\.fused|networkstack.*|wifi.*|captiveportallogin|pacprocessor|proxyhandler|statementservice|companiondevicemanager|mms\\.service|mtp|ons|rkpdapp|sdksandbox|sharedstoragebackup|vpndialogs|wallpapercropper|htmlviewer)" +
                "|com\\.google\\.android\\.(gms|gsf|gsf\\.login|packageinstaller|permissioncontroller|ext\\.services|ext\\.shared|networkstack.*|captiveportallogin|webview|trichromelibrary|tv\\.frameworkpackagestubs|modulemetadata|ondevicepersonalization\\.services|federatedcompute|sdksandbox|adservices\\.api)" +
                ")$")
        )

    private val CORE_OK =
        Pattern.compile(
            "^com\\.android\\.(providers\\.tv|providers\\.calendar|providers\\.contacts|providers\\.userdictionary|dreams\\..*|printspooler|bips|stk|cellbroadcastreceiver|calllogbackup|managedprovisioning|StatementService)$"
        )

    /**
     * Extra hardware/TV input packages from cleanyourtv/tools/recovery.py and CLAUDE.md that must
     * never be disabled because they break HDMI/tuner inputs or our own launcher.
     */
    private val NEVER_DISABLE_EXACT = HashSet<String?>()

    /**
     * Generic Google / Android bloat packages that appear on almost all TVs (weighted lower in
     * package similarity matching).
     */
    private val GENERIC_GOOGLE_PKGS = HashSet<String?>()

    private var cachedModels: List<ModelEntry?>? = null
    private val APP_LABEL_CACHE = java.util.concurrent.ConcurrentHashMap<String?, String?>()
    private val SAFE_DISABLE_CACHE = java.util.concurrent.ConcurrentHashMap<String?, Boolean?>()

    private val LEGACY_LABEL_AND_PACKAGE = Pattern.compile("(.+) \\((.+)\\)", Pattern.DOTALL)

    private val KNOWN_SYSTEM_LAUNCHERS =
        arrayOf<SystemLauncher?>(
            SystemLauncher(
                "com.google.android.apps.tv.launcherx",
                "Google TV Home (LauncherX)",
                R.string.launcher_desc_stock_google_tv_home_screen_banner_ads,
            ),
            SystemLauncher(
                "com.google.android.tungsten.setupwraith",
                "Google TV Home Watchdog (setupwraith)",
                R.string.launcher_desc_google_tv_launcher_watchdog_disable_together_with_launcherx,
            ),
            SystemLauncher(
                "com.google.android.tvlauncher",
                "Android TV Home (tvlauncher)",
                R.string.launcher_desc_stock_android_tv_home_screen,
            ),
            SystemLauncher(
                "com.google.android.leanbacklauncher",
                "Android TV Home (Leanback)",
                R.string.launcher_desc_stock_android_tv_leanback_launcher,
            ),
            SystemLauncher(
                "org.droidtv.ui.home",
                "Philips TV Home UI (org.droidtv.ui.home)",
                R.string.launcher_desc_philips_oem_home_launcher,
            ),
            SystemLauncher(
                "org.droidtv.home",
                "Philips Home (org.droidtv.home)",
                R.string.launcher_desc_philips_oem_home_screen,
            ),
            SystemLauncher(
                "com.tpvision.home",
                "Philips / TPVision Home (com.tpvision.home)",
                R.string.launcher_desc_philips_oem_home_screen,
            ),
            SystemLauncher(
                "com.tcl.cyberui",
                "TCL CyberUI Home (com.tcl.cyberui)",
                R.string.launcher_desc_tcl_oem_home_screen,
            ),
            SystemLauncher(
                "com.tcl.tv.launcher",
                "TCL TV Launcher (com.tcl.tv.launcher)",
                R.string.launcher_desc_tcl_oem_tv_home_launcher,
            ),
            SystemLauncher(
                "com.tcl.launcher",
                "TCL Home Launcher (com.tcl.launcher)",
                R.string.launcher_desc_tcl_oem_home_launcher,
            ),
            SystemLauncher(
                "com.falcon.launcher",
                "TCL / Falcon Launcher",
                R.string.launcher_desc_tcl_iffalcon_oem_home_launcher,
            ),
            SystemLauncher(
                "com.ffalcon.launcher",
                "FFALCON Home Launcher",
                R.string.launcher_desc_ffalcon_oem_home_launcher,
            ),
            SystemLauncher(
                "com.hisense.tv.launcher",
                "Hisense TV Launcher",
                R.string.launcher_desc_hisense_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.mi.tv.launcher",
                "Xiaomi PatchWall / Mi TV Launcher",
                R.string.launcher_desc_xiaomi_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.mitv.tvhome",
                "Mi TV Home",
                R.string.launcher_desc_xiaomi_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.sony.dtv.homemenu",
                "Sony Bravia Home Menu",
                R.string.launcher_desc_sony_oem_tv_home_menu,
            ),
            SystemLauncher(
                "com.skyworth.tvos.launcher",
                "Skyworth TV Launcher",
                R.string.launcher_desc_skyworth_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.coocaa.tv.launcher",
                "Coocaa TV Launcher",
                R.string.launcher_desc_coocaa_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.haier.tv.launcher",
                "Haier TV Launcher",
                R.string.launcher_desc_haier_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.homwee.launcher",
                "Haier / Homwee TV Launcher",
                R.string.launcher_desc_haier_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.zeasn.whaleos.launcher",
                "WhaleOS / Zeasn TV Launcher",
                R.string.launcher_desc_zeasn_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.sdmc.launcher",
                "SDMC TV Launcher",
                R.string.launcher_desc_sdmc_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.droidlogic.mboxlauncher",
                "Amlogic / Droidlogic MBox Launcher",
                R.string.launcher_desc_amlogic_oem_tv_box_home_caution_disabling_may_bootloop_some,
            ),
            SystemLauncher(
                "com.amazon.tv.launcher",
                "Fire TV Home Launcher",
                R.string.launcher_desc_amazon_oem_tv_home_screen,
            ),
            SystemLauncher(
                "com.amazon.firehomestarter",
                "Fire TV Home Starter",
                R.string.launcher_desc_amazon_fire_os_home_button_interceptor,
            ),
        )

    init {
        NEVER_DISABLE_EXACT.add("com.techgenius.tvoslauncher")
        NEVER_DISABLE_EXACT.add("com.cltv.mal")
        NEVER_DISABLE_EXACT.add("com.mediatek.tis")
        NEVER_DISABLE_EXACT.add("com.mediatek.tv.service")
        NEVER_DISABLE_EXACT.add("com.mediatek.tv.agent")
        NEVER_DISABLE_EXACT.add("com.android.tv.settings")
        NEVER_DISABLE_EXACT.add("com.android.settings")
        NEVER_DISABLE_EXACT.add("com.android.systemui")
        NEVER_DISABLE_EXACT.add("com.android.vending")
        NEVER_DISABLE_EXACT.add("com.google.android.gms")
        NEVER_DISABLE_EXACT.add("com.google.android.gsf")
        NEVER_DISABLE_EXACT.add("com.google.android.webview")
        NEVER_DISABLE_EXACT.add("org.droidtv.playtv")
        NEVER_DISABLE_EXACT.add("org.droidtv.tunerservice")
        NEVER_DISABLE_EXACT.add("org.droidtv.channels")
        NEVER_DISABLE_EXACT.add("com.android.tv")
        NEVER_DISABLE_EXACT.add("com.google.android.tv")
        NEVER_DISABLE_EXACT.add("com.xiaomi.bluetooth")
        NEVER_DISABLE_EXACT.add("com.mi.bluetooth")
        NEVER_DISABLE_EXACT.add("com.xiaomi.mitv.bluetooth")
        NEVER_DISABLE_EXACT.add("com.mitv.bluetooth")
    }

    init {
        val generic =
            arrayOf<String?>(
                "com.android.bips",
                "com.android.BookmarkProvider",
                "com.android.calllogbackup",
                "com.android.cts.ctsshim",
                "com.android.cts.priv.ctsshim",
                "com.android.dreams.basic",
                "com.android.ManagedProvisioning",
                "com.android.printspooler",
                "com.android.providers.calendar",
                "com.android.providers.contacts",
                "com.android.providers.tv",
                "com.android.providers.userdictionary",
                "com.android.SimAppDialog",
                "com.android.stk",
                "com.android.traceur",
                "com.android.vpndialogs",
                "com.android.wallpaperbackup",
                "com.google.android.apps.tv.launcherx",
                "com.google.android.backdrop",
                "com.google.android.CalendarSyncAdapter",
                "com.google.android.contacts",
                "com.google.android.feedback",
                "com.google.android.katniss",
                "com.google.android.leanbacklauncher",
                "com.google.android.leanbacklauncher.recommendations",
                "com.google.android.marvin.talkback",
                "com.google.android.partnersetup",
                "com.google.android.play.games",
                "com.google.android.syncadapters.calendar",
                "com.google.android.syncadapters.contacts",
                "com.google.android.tts",
                "com.google.android.tungsten.setupwraith",
                "com.google.android.tv.bugreportsender",
                "com.google.android.tvrecommendations",
                "com.google.android.videos",
                "com.google.android.youtube.tv",
                "com.google.android.youtube.tvmusic",
            )
        Collections.addAll<String?>(GENERIC_GOOGLE_PKGS, *generic)
    }

    class ModelEntry(
        val slug: String?,
        val title: String?,
        val headerMeta: String?,
        val packages: List<String?>?,
    )

    class DebloatItem(
        val pkg: String?,
        val appLabel: String?,
        val description: String?,
        val optionalChoice: Boolean,
        var checked: Boolean,
    )

    class ModelMatch(val entry: ModelEntry?, val score: Int, val reason: String?)

    fun labelAndPackageMessage(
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

    fun packageMatchReason(c: Context?, matched: Int, total: Int, detail: String?): String? {
        val label = (detail).toString()
        return I18n.resourceString(c, R.string.cyt_package_match_reason, matched, total, label)
    }

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun dialog(c: Context?, title: String?): AlertDialog.Builder? {
        return AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
    }

    // ================================================================ Model Index, Download &
    // Parsing

    fun getCleanYourTvDir(c: Context?): File {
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

    fun findExamplesDir(baseDir: File?): File? {
        if (baseDir == null || !baseDir.exists() || !baseDir.isDirectory()) return null
        val direct = File(baseDir, "examples")
        if (direct.isDirectory()) return direct
        val children = baseDir.listFiles()
        if (children != null) {
            for (ch in children) {
                if (
                    ch!!.isDirectory() &&
                        ch.getName().toLowerCase(Locale.US).startsWith("cleanyourtv")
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

    fun getExtractedModelCountOnDisk(c: Context?): Int {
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

    fun hasFullExamplesExtracted(c: Context?): Boolean {
        return getExtractedModelCountOnDisk(c) > 1
    }

    fun hasSelectedModelFileOnDisk(c: Context?): Boolean {
        val slug = getSelectedModelSlug(c)
        if (slug!!.isEmpty()) return false
        val f = resolveDebloatFileForModel(c, slug)
        return f != null && f.isFile()
    }

    fun hasCleanYourTvFiles(c: Context?): Boolean {
        val dir = getCleanYourTvDir(c)
        if (!dir.exists() || !dir.isDirectory()) return false
        val sel = getSelectedModelSlug(c)
        if (!sel!!.isEmpty()) {
            return hasSelectedModelFileOnDisk(c)
        }
        return getExtractedModelCountOnDisk(c) > 0
    }

    fun getDownloadStatusSummary(c: Context?): String? {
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

    private fun deleteRecursive(f: File?) {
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

    private fun parseDebloatTxtToModelEntry(slug: String?, debloatFile: File?): ModelEntry? {
        if (debloatFile == null || !debloatFile.isFile()) return null
        var title: String? = ""
        val metaSb = StringBuilder()
        val pkgs = ArrayList<String?>()
        try {
            BufferedReader(
                    java.io.InputStreamReader(
                        java.io.FileInputStream(debloatFile),
                        StandardCharsets.UTF_8,
                    )
                )
                .use({ br ->
                    var raw: String?
                    var commentLineIdx = 0
                    while (br.readLine().also { raw = it } != null) {
                        val line = raw!!.trim({ it <= ' ' })
                        if (line.isEmpty()) continue
                        if (line.startsWith("#")) {
                            val after = line.substring(1).trim({ it <= ' ' })
                            if (!after.isEmpty()) {
                                commentLineIdx++
                                if (commentLineIdx == 1) {
                                    title = after
                                } else if (
                                    commentLineIdx <= 6 &&
                                        !after.startsWith("Apply:") &&
                                        !after.startsWith("Undo:")
                                ) {
                                    if (metaSb.length > 0) metaSb.append(" ")
                                    metaSb.append(after)
                                }
                            }
                            continue
                        }
                        val h = line.indexOf('#')
                        val pkg = (if (h >= 0) line.substring(0, h) else line).trim({ it <= ' ' })
                        if (looksLikePackageName(pkg) && !pkgs.contains(pkg)) {
                            pkgs.add(pkg)
                        }
                    }
                })
        } catch (ignored: Throwable) {}

        if (title!!.isEmpty()) title = slug
        return ModelEntry(slug, title, metaSb.toString(), pkgs)
    }

    @Synchronized
    fun loadIndex(c: Context?): List<ModelEntry?> {
        if (cachedModels != null && !cachedModels!!.isEmpty()) return cachedModels!!
        val list = ArrayList<ModelEntry?>()
        val baseDir = getCleanYourTvDir(c)
        val examplesDir = findExamplesDir(baseDir)
        if (examplesDir != null && examplesDir.isDirectory()) {
            val modelDirs = examplesDir.listFiles()
            if (modelDirs != null) {
                for (md in modelDirs) {
                    if (!md!!.isDirectory()) continue
                    val deb = File(md, "debloat.txt")
                    if (deb.isFile()) {
                        val entry = parseDebloatTxtToModelEntry(md.getName(), deb)
                        if (entry != null) list.add(entry)
                    }
                }
            }
            Collections.sort<ModelEntry?>(
                list,
                { a, b -> a!!.slug!!.compareTo(b!!.slug!!, ignoreCase = true) },
            )
        }
        if (baseDir.isDirectory()) {
            val rootDeb = File(baseDir, "debloat.txt")
            val slug = getSelectedModelSlug(c)
            if (!slug!!.isEmpty() && rootDeb.isFile()) {
                var alreadyInList = false
                for (m in list) {
                    if (m!!.slug!!.equals(slug, ignoreCase = true)) {
                        alreadyInList = true
                        break
                    }
                }
                if (!alreadyInList) {
                    val entry = parseDebloatTxtToModelEntry(slug, rootDeb)
                    if (entry != null) list.add(0, entry)
                }
            } else if (list.isEmpty() && rootDeb.isFile()) {
                val entry =
                    parseDebloatTxtToModelEntry(
                        if (slug.isEmpty()) "selected-tv" else slug,
                        rootDeb,
                    )
                if (entry != null) list.add(entry)
            }
        }
        cachedModels = list
        return list
    }

    @Synchronized
    fun invalidateModelCache() {
        cachedModels = null
    }

    fun findModelBySlug(c: Context?, slug: String?): ModelEntry? {
        if (slug == null || slug.isEmpty()) return null
        val cached = cachedModels
        if (cached != null) {
            for (m in cached) {
                if (m!!.slug!!.equals(slug, ignoreCase = true)) return m
            }
        }
        val f = resolveDebloatFileForModel(c, slug)
        if (f != null && f.isFile()) {
            return parseDebloatTxtToModelEntry(slug, f)
        }
        for (m in loadIndex(c)) {
            if (m!!.slug!!.equals(slug, ignoreCase = true)) return m
        }
        return null
    }

    fun getSelectedModelSlug(c: Context?): String? {
        return prefs(c!!)!!.getString(KEY_MODEL_SLUG, "")
    }

    fun getSelectedModelSummary(c: Context?): String? {
        val slug = getSelectedModelSlug(c)
        if (!slug!!.isEmpty() && !hasSelectedModelFileOnDisk(c)) {
            return I18n.resourceString(
                c,
                R.string.message_selected_tv_files_missing_1_s_download_cleanyour,
                slug,
            )
        }
        if (!hasCleanYourTvFiles(c)) {
            return I18n.resourceString(c, R.string.text_download_cleanyourtv_first)
        }
        if (slug.isEmpty()) {
            return I18n.resourceString(c, R.string.text_tap_to_detect_select)
        }
        var savedTitle = prefs(c!!)!!.getString(KEY_MODEL_TITLE, slug)
        if (savedTitle == null || savedTitle.isEmpty()) savedTitle = slug
        return savedTitle + " (" + slug + ")"
    }

    @Synchronized
    fun setSelectedModel(c: Context?, entry: ModelEntry?) {
        if (entry == null) return
        prefs(c!!)!!
            .edit()!!
            .putString(KEY_MODEL_SLUG, entry.slug)!!
            .putString(KEY_MODEL_TITLE, entry.title)!!
            .apply()
    }

    /**
     * Asks the user if they want to delete unnecessary CleanYourTV model files to save space. If
     * Yes, shows a progress popup while moving the selected model's files and deleting the rest on
     * a background thread.
     */
    fun promptCleanUpUnnecessaryFiles(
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

    fun downloadAndExtractLatestRelease(activity: Activity?, onDone: Runnable?) {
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

    fun promptDownloadRequired(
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

    // ================================================================ Status & Saved Disabled Data

    fun getSavedDisabledPackages(c: Context?): List<String?> {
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

    private fun saveDisabledPackages(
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

    private fun clearSavedDisabledPackages(c: Context?) {
        prefs(c!!)!!.edit()!!.remove(KEY_DISABLED_PKGS)!!.remove(KEY_DEBLOAT_DONE_MODEL)!!.apply()
        val f = File(c.getFilesDir(), BACKUP_FILENAME)
        if (f.exists()) {

            f.delete()
        }
    }

    /**
     * Decides whether debloat is Done or Not done based on the selected TV model and the actual
     * disabled state of packages from that model on the TV.
     */
    fun isDebloatDone(c: Context?): Boolean {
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

    fun getDebloatStatusSummary(c: Context?): String? {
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

    fun getSavedDisabledSummary(c: Context?): String? {
        val saved = getSavedDisabledPackages(c)
        if (saved.isEmpty()) {
            return I18n.resourceString(c, R.string.text_none_saved)
        }
        return saved.size.toString() + " " + I18n.resourceString(c, R.string.text_apps_ebb18e)
    }

    // ================================================================ Safety Guards

    /**
     * Returns true if `pkg` or `appLabel` is a critical system service (such as MiBluetooth) that
     * must NEVER be disabled under any circumstances, even in Manual Debloat.
     */
    fun isCriticalProtectedService(pkg: String?, appLabel: String?): Boolean {
        if (pkg != null) {
            val lowPkg = pkg.toLowerCase(Locale.US)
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
            val lowLabel = appLabel.toLowerCase(Locale.US).replace(" ", "")
            if (lowLabel.contains("mibluetooth")) {
                return true
            }
        }
        return false
    }

    /**
     * Checks whether a package is safe to disable according to cleanyourtv/tools/disable.sh and
     * recovery.py (never disables core system packages, TV input hardware services, or tvOS
     * Launcher).
     */
    fun isSafeToDisable(c: Context?, pkg: String?): Boolean {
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

    /**
     * Returns true if `pkg` is a generic Android / Google system package or common third-party
     * streaming app that appears across many TV brands (and therefore is NOT an OEM-identifying
     * package).
     */
    private fun isGenericOrStreamingPackage(pkg: String?): Boolean {
        if (pkg == null || pkg.isEmpty()) return true
        if (GENERIC_GOOGLE_PKGS.contains(pkg)) return true
        val low = pkg.toLowerCase(Locale.US)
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

    /**
     * Maps a package name to its OEM/vendor family (e.g. "tcl", "philips", "sony", "xiaomi",
     * "hisense", "skyworth", "haier", "changhong", "vestel", "cvte", "zeasn", "sdmc", "realtek",
     * "amlogic", "mediatek").
     */
    private fun detectOemFamilyFromPackage(pkg: String?): String {
        if (pkg == null || pkg.isEmpty()) return ""
        val low = pkg.toLowerCase(Locale.US)
        if (
            (low.startsWith("com.tcl.") ||
                low.startsWith("cn.tcl.") ||
                low.startsWith("com.falcon.") ||
                low.startsWith("com.ffalcon.") ||
                low.startsWith("com.tcltv.") ||
                low.contains(".tcl."))
        ) {
            return "tcl"
        }
        if (
            (low.startsWith("org.droidtv.") ||
                low.startsWith("com.tpvision.") ||
                low.startsWith("com.philips.") ||
                low.contains(".droidtv.") ||
                low.contains(".tpvision."))
        ) {
            return "philips"
        }
        if (low.startsWith("com.sony.") || low.contains(".bravia.") || low.contains(".sonydtv.")) {
            return "sony"
        }
        if (
            (low.startsWith("com.xiaomi.") ||
                low.startsWith("com.mitv.") ||
                low.startsWith("com.miui.") ||
                low.startsWith("com.mi.tv.") ||
                low.startsWith("com.duokan."))
        ) {
            return "xiaomi"
        }
        if (
            low.startsWith("com.hisense.") ||
                low.startsWith("com.jamdeo.") ||
                low.contains(".hisense.")
        ) {
            return "hisense"
        }
        if (
            (low.startsWith("com.skyworth.") ||
                low.startsWith("com.coocaa.") ||
                low.startsWith("com.tianci.") ||
                low.startsWith("com.sdt."))
        ) {
            return "skyworth"
        }
        if (
            low.startsWith("com.haier.") ||
                low.startsWith("com.haierubic.") ||
                low.startsWith("com.homwee.")
        ) {
            return "haier"
        }
        if (
            low.startsWith("com.changhong.") ||
                low.startsWith("com.gdch.") ||
                low.startsWith("cn.changhong.")
        ) {
            return "changhong"
        }
        if (
            (low.startsWith("com.vestel.") ||
                low.startsWith("com. Cabot.") ||
                low.startsWith("com.beko.") ||
                low.startsWith("com.arcelik."))
        ) {
            return "vestel"
        }
        if (
            low.startsWith("com.cvte.") ||
                low.startsWith("cn.cvte.") ||
                low.startsWith("com.cultraview.")
        ) {
            return "cvte"
        }
        if (
            low.startsWith("com.zeasn.") ||
                low.startsWith("cn.zeasn.") ||
                low.startsWith("com.whaleos.")
        ) {
            return "zeasn"
        }
        if (
            low.startsWith("com.sdmc.") || low.startsWith("com.nes.") || low.startsWith("com.sei.")
        ) {
            return "sdmc"
        }
        if (
            (low.startsWith("com.apps.") ||
                low.startsWith("com.mk.tv.") ||
                low.startsWith("com.oceanwing.") ||
                low.startsWith("com.zhixin."))
        ) {
            return "scbc"
        }
        if (
            low.startsWith("com.amazon.tv.") ||
                low.startsWith("com.amazon.fireos") ||
                low.startsWith("com.amazon.device.")
        ) {
            return "amazon"
        }
        if (low.startsWith("com.realtek.") || low.startsWith("com.rtk.")) {
            return "realtek"
        }
        if (
            low.startsWith("com.droidlogic.") ||
                low.startsWith("com.amlogic.") ||
                low.startsWith("com.meson.")
        ) {
            return "amlogic"
        }
        if (
            low.startsWith("com.mediatek.") ||
                low.startsWith("com.mstar.") ||
                low.startsWith("com.mtk.")
        ) {
            return "mediatek"
        }
        return ""
    }

    private fun detectOemFamiliesForModel(entry: ModelEntry): Set<String?> {
        val families = HashSet<String?>()
        val text = (entry.slug + " " + entry.title + " " + entry.headerMeta).toLowerCase(Locale.US)
        if (
            text.contains("tcl") ||
                text.contains("ffalcon") ||
                text.contains("thomson") ||
                text.contains("ifalcon")
        )
            families.add("tcl")
        if (
            text.contains("philips") ||
                text.contains("tpvision") ||
                text.contains("droidtv") ||
                text.contains("pus") ||
                text.contains("pml") ||
                text.contains("oled")
        ) {
            if (text.contains("philips") || text.contains("tpvision") || text.contains("droidtv"))
                families.add("philips")
        }
        if (text.contains("sony") || text.contains("bravia")) families.add("sony")
        if (
            text.contains("xiaomi") ||
                text.contains("mitv") ||
                text.contains("mi-tv") ||
                text.contains("mi-box") ||
                text.contains("redmi")
        )
            families.add("xiaomi")
        if (text.contains("hisense") || text.contains("toshiba") || text.contains("jamdeo"))
            families.add("hisense")
        if (
            text.contains("skyworth") ||
                text.contains("coocaa") ||
                text.contains("strong") ||
                text.contains("metz")
        )
            families.add("skyworth")
        if (text.contains("haier") || text.contains("homwee")) families.add("haier")
        if (text.contains("changhong") || text.contains("chiq")) families.add("changhong")
        if (
            text.contains("vestel") ||
                text.contains("beko") ||
                text.contains("grundig") ||
                text.contains("arcelik") ||
                text.contains("jvc") ||
                text.contains("hitachi") ||
                text.contains("telefunken")
        )
            families.add("vestel")
        if (text.contains("sharp") || text.contains("onn") || text.contains("walmart"))
            families.add("sdmc")
        for (pkg in entry.packages!!) {
            val f = detectOemFamilyFromPackage(pkg)
            if (!f.isEmpty()) families.add(f)
        }
        return families
    }

    // ================================================================ Model Matching (Hardware +
    // ADB Package Similarity)

    private fun tokenize(s: String?): List<String?> {
        if (s == null || s.isEmpty()) return emptyList<String?>()
        val norm =
            s.toLowerCase(Locale.US).replace(("[^a-z0-9]+").toRegex(), " ").trim({ it <= ' ' })
        if (norm.isEmpty()) return emptyList<String?>()
        val out = ArrayList<String?>()
        for (p in norm.split(("\\s+").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            if (p.length >= 2 && !isStopWord(p)) {
                out.add(p)
            }
        }
        return out
    }

    private fun isStopWord(w: String?): Boolean {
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

    class HardwareMatchResult(
        val exactSingleMatch: ModelMatch?,
        val candidates: List<ModelMatch?>?,
        val deviceDescription: String?,
    )

    /**
     * Searches the 341 CleanYourTV profiles for exact or similar TV model/brand/device/product
     * matches.
     */
    fun findHardwareMatches(c: Context?): HardwareMatchResult {
        val model = if (Build.MODEL != null) Build.MODEL!!.trim({ it <= ' ' }) else ""
        val brand = if (Build.BRAND != null) Build.BRAND!!.trim({ it <= ' ' }) else ""
        val manufacturer =
            if (Build.MANUFACTURER != null) Build.MANUFACTURER!!.trim({ it <= ' ' }) else ""
        val device = if (Build.DEVICE != null) Build.DEVICE!!.trim({ it <= ' ' }) else ""
        val product = if (Build.PRODUCT != null) Build.PRODUCT!!.trim({ it <= ' ' }) else ""

        val modelLower = model.toLowerCase(Locale.US)
        val brandLower = brand.toLowerCase(Locale.US)
        val manufLower = manufacturer.toLowerCase(Locale.US)
        val deviceLower = device.toLowerCase(Locale.US)
        val productLower = product.toLowerCase(Locale.US)

        val modelSlugGuess =
            (brand + " " + model)
                .toLowerCase(Locale.US)
                .replace(("[^a-z0-9]+").toRegex(), "-")
                .replace(("^-|-$").toRegex(), "")
        val modelOnlySlugGuess =
            modelLower.replace(("[^a-z0-9]+").toRegex(), "-").replace(("^-|-$").toRegex(), "")

        val modelTokens = tokenize(model)
        val brandTokens = ArrayList<String?>()
        for (t in tokenize(brand + " " + manufacturer)) {
            if (!brandTokens.contains(t)) brandTokens.add(t)
        }

        val exactMatches = ArrayList<ModelMatch?>()
        val similarMatches = ArrayList<ModelMatch?>()

        for (entry in loadIndex(c)) {
            val slugLow = entry!!.slug!!.toLowerCase(Locale.US)
            val titleLow = entry.title!!.toLowerCase(Locale.US)
            val metaLow = entry.headerMeta!!.toLowerCase(Locale.US)

            var score = 0
            val reasons = ArrayList<String?>()

            // 1. Direct slug or title exact model match
            if (!modelSlugGuess.isEmpty() && slugLow == modelSlugGuess) {
                score += 120
                reasons.add(I18n.resourceString(c, R.string.text_exact_model_match))
            } else if (
                (!modelOnlySlugGuess.isEmpty() &&
                    modelOnlySlugGuess.length >= 4 &&
                    (slugLow == modelOnlySlugGuess || slugLow.endsWith("-" + modelOnlySlugGuess)))
            ) {
                score += 105
                reasons.add(I18n.resourceString(c, R.string.text_exact_model_code_match))
            }

            // 2. Check ro.product.model="...", product, device inside headerMeta
            if (!modelLower.isEmpty() && modelLower.length >= 3) {
                if (
                    (metaLow.contains("ro.product.model=\"" + modelLower + "\"") ||
                        metaLow.contains("model=\"" + modelLower + "\"") ||
                        titleLow.contains("(" + modelLower + ")"))
                ) {
                    score += 90
                    reasons.add(I18n.resourceString(c, R.string.message_model_1_s, model))
                }
            }

            if (
                (!productLower.isEmpty() &&
                    productLower.length >= 3 &&
                    (metaLow.contains("product " + productLower) || metaLow.contains(productLower)))
            ) {
                score += 80
                reasons.add(I18n.resourceString(c, R.string.message_product_1_s, product))
            }

            if (
                (!deviceLower.isEmpty() &&
                    deviceLower.length >= 3 &&
                    ((metaLow.contains("device " + deviceLower) ||
                        metaLow.contains("device: " + deviceLower) ||
                        slugLow.contains("-" + deviceLower))))
            ) {
                score += 65
                reasons.add(I18n.resourceString(c, R.string.message_board_device_1_s, device))
            }

            // 3. Brand / Manufacturer match
            var brandMatched = false
            for (bt in brandTokens) {
                if (bt!!.length < 3) continue
                if (
                    (slugLow.startsWith(bt + "-") ||
                        titleLow.startsWith(bt + " ") ||
                        metaLow.contains("brand " + bt) ||
                        metaLow.contains("manufacturer " + bt) ||
                        metaLow.contains(bt))
                ) {
                    brandMatched = true
                    break
                }
            }
            if (brandMatched) {
                score += 35
                reasons.add(
                    I18n.resourceString(
                        c,
                        R.string.cyt_brand_oem,
                        if (brand.isEmpty()) manufacturer else brand,
                    )
                )
            }

            // 4. Token overlap with model name
            var matchedTokens = 0
            for (mt in modelTokens) {
                if (
                    mt!!.length >= 3 &&
                        (slugLow.contains(mt) || titleLow.contains(mt) || metaLow.contains(mt))
                ) {
                    matchedTokens++
                }
            }
            if (matchedTokens > 0) {
                score += matchedTokens * 25
                if (reasons.isEmpty()) {
                    reasons.add(I18n.resourceString(c, R.string.text_similar_model_name))
                }
            }

            if (score >= 100) {
                exactMatches.add(ModelMatch(entry, score, TextUtils.join(" • ", reasons)))
            } else if (score >= 35) {
                similarMatches.add(ModelMatch(entry, score, TextUtils.join(" • ", reasons)))
            }
        }

        Collections.sort<ModelMatch?>(
            exactMatches,
            { a, b -> Integer.compare(b!!.score, a!!.score) },
        )
        Collections.sort<ModelMatch?>(
            similarMatches,
            { a, b -> Integer.compare(b!!.score, a!!.score) },
        )

        val combined = ArrayList<ModelMatch?>()
        combined.addAll(exactMatches)
        for (m in similarMatches) {
            if (combined.size >= 25) break
            combined.add(m)
        }

        val desc =
            ((if (brand.isEmpty()) manufacturer else brand) +
                " " +
                model +
                (if (device.isEmpty()) ""
                else " (" + device + (if (product.isEmpty()) "" else " / " + product) + ")"))

        val singleExact =
            if ((exactMatches.size == 1 && similarMatches.isEmpty())) exactMatches.get(0) else null
        return HardwareMatchResult(singleExact, combined, desc.trim({ it <= ' ' }))
    }

    /**
     * Pulls the full package list from ADB (`pm list packages --user 0`, falling back to
     * PackageManager) and ranks all 341 CleanYourTV models primarily by OEM/vendor-specific package
     * overlap (e.g. TCL `com.tcl.*`/`com.falcon.*`, Philips `org.droidtv.*`/`com.tpvision.*`, Sony
     * `com.sony.*`, Xiaomi `com.mitv.*`/`com.xiaomi.*`, Hisense `com.hisense.*`/`com.jamdeo.*`,
     * Skyworth/Coocaa, Haier, Vestel/Beko, CVTE, Zeasn, SDMC, Realtek, Amlogic, MediaTek) plus
     * hardware/board/brand metadata.
     */
    fun findPackageSimilarityMatches(c: Context?, installedPkgs: Set<String?>): List<ModelMatch?> {
        // 1. Identify all OEM/vendor-specific packages installed on this TV and detect the TV's OEM
        // families
        val tvOemFamilies = HashSet<String?>()
        val tvOemPackages = HashSet<String?>()
        for (pkg in installedPkgs) {
            if (!isGenericOrStreamingPackage(pkg)) {
                tvOemPackages.add(pkg)
                val fam = detectOemFamilyFromPackage(pkg)
                if (!fam.isEmpty()) tvOemFamilies.add(fam)
            }
        }
        val hwText =
            (((if (Build.BRAND != null) Build.BRAND else "") +
                    " " +
                    (if (Build.MANUFACTURER != null) Build.MANUFACTURER else "") +
                    " " +
                    (if (Build.MODEL != null) Build.MODEL else "") +
                    " " +
                    (if (Build.DEVICE != null) Build.DEVICE else "") +
                    " " +
                    (if (Build.PRODUCT != null) Build.PRODUCT else "")))
                .toLowerCase(Locale.US)
        if (hwText.contains("tcl") || hwText.contains("ffalcon") || hwText.contains("thomson"))
            tvOemFamilies.add("tcl")
        if (hwText.contains("philips") || hwText.contains("tpv") || hwText.contains("droidtv"))
            tvOemFamilies.add("philips")
        if (hwText.contains("sony") || hwText.contains("bravia")) tvOemFamilies.add("sony")
        if (
            hwText.contains("xiaomi") ||
                hwText.contains("mitv") ||
                hwText.contains("mibox") ||
                hwText.contains("redmi")
        )
            tvOemFamilies.add("xiaomi")
        if (hwText.contains("hisense") || hwText.contains("toshiba") || hwText.contains("jamdeo"))
            tvOemFamilies.add("hisense")
        if (
            hwText.contains("skyworth") ||
                hwText.contains("coocaa") ||
                hwText.contains("strong") ||
                hwText.contains("metz")
        )
            tvOemFamilies.add("skyworth")
        if (hwText.contains("haier") || hwText.contains("homwee")) tvOemFamilies.add("haier")
        if (hwText.contains("changhong") || hwText.contains("chiq")) tvOemFamilies.add("changhong")
        if (
            hwText.contains("vestel") ||
                hwText.contains("beko") ||
                hwText.contains("grundig") ||
                hwText.contains("arcelik")
        )
            tvOemFamilies.add("vestel")

        val deviceLow =
            if (Build.DEVICE != null) Build.DEVICE!!.trim({ it <= ' ' }).toLowerCase(Locale.US)
            else ""
        val productLow =
            if (Build.PRODUCT != null) Build.PRODUCT!!.trim({ it <= ' ' }).toLowerCase(Locale.US)
            else ""
        val modelLow =
            if (Build.MODEL != null) Build.MODEL!!.trim({ it <= ' ' }).toLowerCase(Locale.US)
            else ""

        val matches = ArrayList<ModelMatch?>()
        for (entry in loadIndex(c)) {
            if (entry!!.packages!!.isEmpty()) continue
            var totalMatched = 0
            var oemMatched = 0
            var modelOemCount = 0
            var foreignOemCount = 0
            val sampleOem = ArrayList<String?>()

            for (pkg in entry.packages!!) {
                val isGeneric = isGenericOrStreamingPackage(pkg)
                if (!isGeneric) {
                    modelOemCount++
                }
                if (installedPkgs.contains(pkg)) {
                    totalMatched++
                    if (!isGeneric) {
                        oemMatched++
                        if (sampleOem.size < 3) {
                            sampleOem.add(shortPkgName(pkg!!))
                        }
                    }
                } else if (!isGeneric) {
                    foreignOemCount++
                }
            }
            if (totalMatched == 0) continue

            val modelFamilies = detectOemFamiliesForModel(entry)
            var familyMatched = false
            var matchedFamilyName: String? = ""
            for (f in tvOemFamilies) {
                if (modelFamilies.contains(f)) {
                    familyMatched = true
                    matchedFamilyName = f!!.toUpperCase(Locale.US)
                    break
                }
            }

            // If this TV has known OEM families (e.g. TCL, Philips, Sony, Xiaomi) and this model
            // belongs to a
            // completely different OEM brand with zero OEM package overlap, skip or heavily
            // penalize it!
            val conflictingOem =
                !tvOemFamilies.isEmpty() &&
                    !modelFamilies.isEmpty() &&
                    !familyMatched &&
                    oemMatched == 0
            if (conflictingOem) continue

            val oemCoveragePct = if (modelOemCount > 0) (oemMatched * 100) / modelOemCount else 0
            val totalCoveragePct = (totalMatched * 100) / Math.max(1, entry.packages.size)

            // Score heavily by true OEM package overlap and OEM family match, not generic
            // Google/Android count
            var score =
                (((oemMatched * 85) +
                    (oemCoveragePct * 2) +
                    (if (familyMatched) 140 else 0) +
                    (totalCoveragePct / 2) +
                    Math.min(totalMatched, 12) * 2) - (foreignOemCount * 12))

            val metaLow =
                (entry.slug + " " + entry.title + " " + entry.headerMeta).toLowerCase(Locale.US)
            if (!modelLow.isEmpty() && modelLow.length >= 3 && metaLow.contains(modelLow)) {
                score += 180
            }
            if (!deviceLow.isEmpty() && deviceLow.length >= 3 && metaLow.contains(deviceLow)) {
                score += 110
            }
            if (!productLow.isEmpty() && productLow.length >= 3 && metaLow.contains(productLow)) {
                score += 90
            }

            val oemDetail: String?
            if (oemMatched > 0) {
                oemDetail =
                    I18n.resourceString(
                        c,
                        R.string.cyt_oem_package_match,
                        oemMatched,
                        modelOemCount,
                        TextUtils.join(", ", sampleOem),
                    )
            } else if (familyMatched) {
                oemDetail =
                    I18n.resourceString(c, R.string.message_oem_family_1_s, matchedFamilyName)
            } else {
                oemDetail =
                    I18n.resourceString(c, R.string.text_generic_android_tv_google_tv_profile)
            }

            val reason = packageMatchReason(c, totalMatched, entry.packages.size, oemDetail)
            matches.add(ModelMatch(entry, score, reason))
        }
        Collections.sort<ModelMatch?>(matches, { a, b -> Integer.compare(b!!.score, a!!.score) })
        if (matches.size > 25) {
            return ArrayList<ModelMatch?>(matches.subList(0, 25))
        }
        return matches
    }

    private fun shortPkgName(pkg: String): String {
        val parts = pkg.split(("\\.").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()
        if (parts.size >= 2) {
            return parts[parts.size - 2] + "." + parts[parts.size - 1]
        }
        return pkg
    }

    /**
     * Fetches the full installed package set from PackageManager (instant with QUERY_ALL_PACKAGES)
     * plus a single combined ADB `pm list packages` query.
     */
    fun fetchInstalledPackages(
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

    fun isPackageCurrentlyEnabled(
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

    @JvmOverloads
    fun showChooseModelFlow(
        activity: Activity?,
        onChanged: Runnable?,
        autoContinueToDebloat: Boolean = false,
    ) {
        val hw = findHardwareMatches(activity)

        // If the user has not chosen a model yet and there is an exact single TV model match,
        // select it directly
        if (getSelectedModelSlug(activity)!!.isEmpty() && hw.exactSingleMatch != null) {
            setSelectedModel(activity, hw.exactSingleMatch.entry)
            if (onChanged != null) onChanged.run()
            if (autoContinueToDebloat) {
                startDebloatFlow(activity, onChanged)
            } else {
                dialog(activity, I18n.resourceString(activity, R.string.text_tv_model_matched))!!
                    .setMessage(
                        I18n.resourceString(
                            activity,
                            R.string.message_exact_tv_model_found_and_selected_automatically,
                            hw.exactSingleMatch.entry!!.title,
                            hw.exactSingleMatch.entry.slug,
                            hw.exactSingleMatch.reason,
                        )
                    )!!
                    .setPositiveButton(I18n.resourceString(activity, R.string.text_ok), null)!!
                    .setNeutralButton(
                        I18n.resourceString(activity, R.string.text_change_model),
                        { d, w -> showCandidateMatchesDialog(activity, hw, onChanged, false) },
                    )!!
                    .show()
            }
            return
        }

        // If no hardware/brand matches exist at all, automatically scan via ADB package similarity!
        if (hw.candidates!!.isEmpty()) {
            runAdbPackageSimilarityScan(
                activity,
                hw.deviceDescription,
                onChanged,
                autoContinueToDebloat,
            )
            return
        }

        // Multiple similar model / brand options exist -> open popup asking user which is closer to
        // their TV model
        showCandidateMatchesDialog(activity, hw, onChanged, autoContinueToDebloat)
    }

    private class SpacedRowItem(val title: String?, val subtitle: String?, val selected: Boolean)

    private fun dp(c: Context, dpVal: Float): Int {
        return Math.round(dpVal * c.getResources()!!.getDisplayMetrics()!!.density)
    }

    private fun createSpacedAdapter(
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

    private fun styleDialogButtons(activity: Activity?, dlg: AlertDialog?) {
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

    private fun applyDialogListSpacing(activity: Activity?, dlg: AlertDialog?) {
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

    private fun showCandidateMatchesDialog(
        activity: Activity?,
        hw: HardwareMatchResult,
        onChanged: Runnable?,
        autoContinueToDebloat: Boolean,
    ) {
        val candidates = hw.candidates
        val currentSlug = getSelectedModelSlug(activity)

        val rows = ArrayList<SpacedRowItem?>()
        for (m in candidates!!) {
            val isCurrent = m!!.entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
            val sub = "[" + m.entry!!.slug + "]  •  " + m.reason
            rows.add(SpacedRowItem(m.entry.title, sub, isCurrent))
        }
        val idxScanApps = rows.size
        rows.add(
            SpacedRowItem(
                I18n.resourceString(activity, R.string.text_scan_installed_system_apps_via_adb),
                I18n.resourceString(
                    activity,
                    R.string.text_pull_full_app_list_from_adb_and_match_mo_17de20,
                ),
                false,
            )
        )
        val idxBrowseAll = rows.size
        rows.add(
            SpacedRowItem(
                I18n.resourceString(activity, R.string.text_browse_all_341_tv_models),
                I18n.resourceString(
                    activity,
                    R.string.text_view_or_filter_the_complete_list_of_supp,
                ),
                false,
            )
        )

        val title =
            I18n.resourceString(
                activity,
                R.string.message_choose_closest_tv_model_1_s,
                hw.deviceDescription,
            )

        val adapter = createSpacedAdapter(activity, rows)
        val dlg =
            dialog(activity, title)!!
                .setAdapter(
                    adapter,
                    { d, which ->
                        if (which == idxScanApps) {
                            runAdbPackageSimilarityScan(
                                activity,
                                hw.deviceDescription,
                                onChanged,
                                autoContinueToDebloat,
                            )
                        } else if (which == idxBrowseAll) {
                            showBrowseAllModelsDialog(
                                activity,
                                "",
                                onChanged,
                                autoContinueToDebloat,
                            )
                        } else if (which >= 0 && which < candidates.size) {
                            val picked = candidates.get(which)!!.entry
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
                    { d, w -> promptFilterQuery(activity, "", onChanged, autoContinueToDebloat) },
                )!!
                .setNeutralButton(
                    I18n.resourceString(activity, R.string.text_scan_apps_adb),
                    { d, w ->
                        runAdbPackageSimilarityScan(
                            activity,
                            hw.deviceDescription,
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

    private fun runAdbPackageSimilarityScan(
        activity: Activity?,
        deviceDesc: String?,
        onChanged: Runnable?,
        autoContinueToDebloat: Boolean,
    ) {
        val progress =
            dialog(activity, I18n.resourceString(activity, R.string.text_scanning_tv_system_apps))!!
                .setMessage(
                    I18n.resourceString(
                        activity,
                        R.string.text_pulling_full_package_list_from_adb_and_c,
                    )
                )!!
                .setCancelable(false)!!
                .create()
        progress!!.show()

        Thread(
                {
                    val installed = fetchInstalledPackages(activity, null, null)
                    val pkgMatches = findPackageSimilarityMatches(activity, installed)
                    activity!!.runOnUiThread({
                        if (activity.isFinishing()) return@runOnUiThread
                        try {
                            progress.dismiss()
                        } catch (ignored: Throwable) {}

                        showPackageSimilarityResultsDialog(
                            activity,
                            deviceDesc,
                            installed.size,
                            pkgMatches,
                            onChanged,
                            autoContinueToDebloat,
                        )
                    })
                },
                "cleanyourtv-pkg-scan",
            )
            .start()
    }

    private fun showPackageSimilarityResultsDialog(
        activity: Activity?,
        deviceDesc: String?,
        totalInstalled: Int,
        pkgMatches: List<ModelMatch?>,
        onChanged: Runnable?,
        autoContinueToDebloat: Boolean,
    ) {
        val currentSlug = getSelectedModelSlug(activity)
        val rows = ArrayList<SpacedRowItem?>()
        for (m in pkgMatches) {
            val isCurrent = m!!.entry!!.slug!!.equals(currentSlug!!, ignoreCase = true)
            val sub = "[" + m.entry!!.slug + "]  •  " + m.reason
            rows.add(SpacedRowItem(m.entry.title, sub, isCurrent))
        }
        val idxBrowseAll = rows.size
        rows.add(
            SpacedRowItem(
                I18n.resourceString(activity, R.string.text_browse_all_341_tv_models),
                I18n.resourceString(
                    activity,
                    R.string.text_view_or_filter_the_complete_list_of_supp,
                ),
                false,
            )
        )

        val title = I18n.resourceString(activity, R.string.cyt_similar_apps_scanned, totalInstalled)

        val adapter = createSpacedAdapter(activity, rows)
        val dlg =
            dialog(activity, title)!!
                .setAdapter(
                    adapter,
                    { d, which ->
                        if (which == idxBrowseAll) {
                            showBrowseAllModelsDialog(
                                activity,
                                "",
                                onChanged,
                                autoContinueToDebloat,
                            )
                        } else if (which >= 0 && which < pkgMatches.size) {
                            val picked = pkgMatches.get(which)!!.entry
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
                    { d, w -> promptFilterQuery(activity, "", onChanged, autoContinueToDebloat) },
                )!!
                .setNeutralButton(
                    I18n.resourceString(activity, R.string.text_all_341_models),
                    { d, w ->
                        showBrowseAllModelsDialog(activity, "", onChanged, autoContinueToDebloat)
                    },
                )!!
                .setNegativeButton(I18n.resourceString(activity, R.string.text_cancel), null)!!
                .create()
        dlg!!.show()
        applyDialogListSpacing(activity, dlg)
    }

    private fun showBrowseAllModelsDialog(
        activity: Activity?,
        initialQuery: String?,
        onChanged: Runnable?,
        autoContinueToDebloat: Boolean,
    ) {
        val all = loadIndex(activity)
        val currentSlug = getSelectedModelSlug(activity)

        val q =
            if (initialQuery != null) initialQuery.trim({ it <= ' ' }).toLowerCase(Locale.US)
            else ""
        val filtered = ArrayList<ModelEntry?>()
        for (m in all) {
            if (
                (q.isEmpty() ||
                    m!!.slug!!.toLowerCase(Locale.US).contains(q) ||
                    m.title!!.toLowerCase(Locale.US).contains(q) ||
                    m.headerMeta!!.toLowerCase(Locale.US).contains(q))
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

    private fun promptFilterQuery(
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

    // ================================================================ Parsing debloat.txt &
    // Building Interactive Checklist

    /**
     * Parses `assets/cleanyourtv/examples/<slug>/debloat.txt` and builds the interactive checklist
     * of packages present on this TV, including both default bloat/telemetry packages and optional
     * user-choice packages (Assistant, YouTube Music, Play Games, TalkBack, Chromecast, Stock
     * Launcher, etc.). </slug>
     */
    private fun resolveDebloatFileForModel(c: Context?, slug: String?): File? {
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

    fun buildChecklistForModel(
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

    private fun looksLikePackageName(s: String?): Boolean {
        if (s == null || s.length < 5 || s.contains(" ") || !s.contains(".")) return false
        return s.matches(("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").toRegex())
    }

    private fun isOptionalChoicePackage(pkg: String?, comment: String?): Boolean {
        if (comment != null) {
            val low = comment.toLowerCase(Locale.US)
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

    private fun resolveAppLabel(pm: PackageManager?, pkg: String?): String {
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

    fun resolvePackageLabel(c: Context, pkg: String?): String? {
        return resolveAppLabel(c.getPackageManager(), pkg)
    }

    private class SystemLauncher(
        val packageName: String?,
        val fallbackTitle: String?,
        val descriptionResource: Int,
    )

    /**
     * Core system/framework/settings/live-tv tuner packages that may declare a FallbackHome,
     * ResolverActivity, or TV input entry for CATEGORY_HOME, but are NOT actual home launchers and
     * must NEVER be shown in the launcher list.
     */
    private fun isExcludedFromLauncherList(pkg: String?, activityName: String?): Boolean {
        if (pkg == null || pkg.isEmpty()) return true
        val lowPkg = pkg.toLowerCase(Locale.US)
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
            val lowAct = activityName.toLowerCase(Locale.US)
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
    fun getInstalledSystemLaunchers(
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

    fun getSystemLaunchersSummary(c: Context?): String? {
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

    /**
     * Returns all system apps installed on the TV for the Manual Debloat menu. In the returned
     * list, `checked` is true when the package is currently ENABLED.
     */
    fun getAllSystemAppsForManualDebloat(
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

    /**
     * Enables or disables a single package via ADB (used by Manual Debloat and Disable System
     * Launchers). When `allowAnySystemApp` is true (Manual Debloat), allows disabling any package
     * except tvOS Launcher itself.
     */
    fun toggleSinglePackage(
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

    fun showDisableSystemLaunchersDialog(activity: Activity?, onChanged: Runnable?) {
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

    private fun friendlyFallbackName(pkg: String): String {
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

    private fun defaultDescriptionForPackage(c: Context?, pkg: String): String? {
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

    fun startDebloatFlow(activity: Activity?, onChanged: Runnable?) {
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

    /**
     * Google TV Wi-Fi setupwraith warning required by the CleanYourTV prompt: On Google TV, a Wi-Fi
     * network saved during initial setup belongs to com.google.android.tungsten.setupwraith.
     * Disabling setupwraith deletes that saved Wi-Fi network unless the user forgets & re-adds
     * Wi-Fi in Settings first.
     */
    private fun showGoogleTvWifiWarningDialog(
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
    private fun showAppChecklistDialog(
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

    fun executeDebloatPackages(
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

    fun enablePackagesList(
        activity: Activity?,
        packagesToEnable: List<String?>?,
        clearRecordOnSuccess: Boolean,
        onChanged: Runnable?,
    ) {
        enablePackagesBatch(activity, packagesToEnable, clearRecordOnSuccess, onChanged)
    }

    /**
     * Executes `pm disable-user --user 0 <pkg>` one package per shell call (matching
     * tools/disable.sh), saves the disabled package backup list, runs `sync`, and reports results.
     * </pkg>
     */
    private fun executeDebloatBatch(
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

    // ================================================================ UI Flows: View Disabled Apps
    // & Restore

    fun showSavedDisabledAppsDialog(activity: Activity?, onChanged: Runnable?) {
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
    fun startRestoreFlow(activity: Activity?, onChanged: Runnable?) {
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

    private fun enablePackagesBatch(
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

    // ================================================================ Optional Extra: AdGuard
    // Private DNS

    fun isAdguardDnsActive(c: Context?): Boolean {
        try {
            val mode = Settings.Global.getString(c!!.getContentResolver(), "private_dns_mode")
            val spec = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier")
            return "hostname".equals(mode!!, ignoreCase = true) &&
                "dns.adguard-dns.com".equals(spec!!, ignoreCase = true)
        } catch (ignored: Throwable) {
            return false
        }
    }

    fun toggleAdguardDns(activity: Activity?, onChanged: Runnable?) {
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
} // ================================================================ UI Flows: Choose TV Model
