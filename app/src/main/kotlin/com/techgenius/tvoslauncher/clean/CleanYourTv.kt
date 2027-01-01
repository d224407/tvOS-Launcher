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

/**
 * Native on-device implementation of CleanYourTV (Beta) inside tvOS Launcher.
 *
 * Uses the 341 real TV profiles from cleanyourtv/examples bundled under
 * assets/cleanyourtv/index.txt and assets/cleanyourtv/examples/<slug>/debloat.txt, with all safety
 * guards from tools/disable.sh and tools/recovery.py. </slug>
 */
object CleanYourTv {

    internal val PREFS = "cleanyourtv"
    internal val KEY_MODEL_SLUG = "selected_model_slug"
    internal val KEY_MODEL_TITLE = "selected_model_title"
    internal val KEY_DISABLED_PKGS = "disabled_pkgs_csv"
    internal val KEY_DEBLOAT_DONE_MODEL = "debloat_done_model"
    internal val KEY_LAST_DEBLOAT_TS = "last_debloat_ts"
    internal val BACKUP_FILENAME = "cleanyourtv_disabled_backup.txt"

    /**
     * Exact safety regexes ported from cleanyourtv/tools/disable.sh (CORE_RE and CORE_OK). Any
     * package matching CORE_RE and NOT matching CORE_OK is blocked from being disabled.
     */
    internal val CORE_RE =
        Pattern.compile(
            ("^(android" +
                "|com\\.android\\.(systemui|settings|tv\\.settings|providers\\..*|inputmethod\\..*| server\\..*|permissioncontroller|packageinstaller| vending|defcontainer|shell|bluetooth|nfc|se|keychain|certinstaller|externalstorage|location\\.fused|networkstack.*|wifi.*|captiveportallogin|pacprocessor|proxyhandler|statementservice|companiondevicemanager|mms\\.service|mtp|ons|rkpdapp|sdksandbox|sharedstoragebackup|vpndialogs|wallpapercropper|htmlviewer)" +
                "|com\\.google\\.android\\.(gms|gsf|gsf\\.login|packageinstaller|permissioncontroller|ext\\.services|ext\\.shared|networkstack.*|captiveportallogin|webview|trichromelibrary|tv\\.frameworkpackagestubs|modulemetadata|ondevicepersonalization\\.services|federatedcompute|sdksandbox|adservices\\.api)" +
                ")$")
        )

    internal val CORE_OK =
        Pattern.compile(
            "^com\\.android\\.(providers\\.tv|providers\\.calendar|providers\\.contacts|providers\\.userdictionary|dreams\\..*|printspooler|bips|stk|cellbroadcastreceiver|calllogbackup|managedprovisioning|StatementService)$"
        )

    /**
     * Extra hardware/TV input packages from cleanyourtv/tools/recovery.py and CLAUDE.md that must
     * never be disabled because they break HDMI/tuner inputs or our own launcher.
     */
    internal val NEVER_DISABLE_EXACT = HashSet<String?>()

    /**
     * Generic Google / Android bloat packages that appear on almost all TVs (weighted lower in
     * package similarity matching).
     */
    internal val GENERIC_GOOGLE_PKGS = HashSet<String?>()

    internal var cachedModels: List<ModelEntry?>? = null
    internal val APP_LABEL_CACHE = java.util.concurrent.ConcurrentHashMap<String?, String?>()
    internal val SAFE_DISABLE_CACHE = java.util.concurrent.ConcurrentHashMap<String?, Boolean?>()

    internal val LEGACY_LABEL_AND_PACKAGE = Pattern.compile("(.+) \\((.+)\\)", Pattern.DOTALL)

    internal val KNOWN_SYSTEM_LAUNCHERS =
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

    @Synchronized
    fun setSelectedModel(c: Context?, entry: ModelEntry?) {
        if (entry == null) return
        prefs(c!!)!!
            .edit()!!
            .putString(KEY_MODEL_SLUG, entry.slug)!!
            .putString(KEY_MODEL_TITLE, entry.title)!!
            .apply()
    }

    class HardwareMatchResult(
        val exactSingleMatch: ModelMatch?,
        val candidates: List<ModelMatch?>?,
        val deviceDescription: String?,
    )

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

    internal class SpacedRowItem(val title: String?, val subtitle: String?, val selected: Boolean)

    internal fun dp(c: Context, dpVal: Float): Int {
        return Math.round(dpVal * c.getResources()!!.getDisplayMetrics()!!.density)
    }

    internal class SystemLauncher(
        val packageName: String?,
        val fallbackTitle: String?,
        val descriptionResource: Int,
    )

} // ================================================================ UI Flows: Choose TV Model
