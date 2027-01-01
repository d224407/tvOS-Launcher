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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ABOUT
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ADVANCED
import com.techgenius.tvoslauncher.SettingsActivity.Companion.APPS
import com.techgenius.tvoslauncher.SettingsActivity.Companion.BUTTON_MAPPER
import com.techgenius.tvoslauncher.SettingsActivity.Companion.CONTROL_PANEL
import com.techgenius.tvoslauncher.SettingsActivity.Companion.HOME
import com.techgenius.tvoslauncher.SettingsActivity.Companion.INPUTS
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LANGUAGE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LOCATION
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LOOK_SCENES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.PERMS
import com.techgenius.tvoslauncher.SettingsActivity.Companion.PRESENT
import com.techgenius.tvoslauncher.SettingsActivity.Companion.PROFILES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.QUICK
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SCENE_THUMB_CACHE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SHELF
import com.techgenius.tvoslauncher.SettingsActivity.Companion.THUMB_EXEC
import com.techgenius.tvoslauncher.SettingsActivity.Companion.UPDATES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.WATCHING
import com.techgenius.tvoslauncher.SettingsActivity.Companion.WEATHER
import com.techgenius.tvoslauncher.SettingsActivity.Companion.sCachedBackdropBmp
import com.techgenius.tvoslauncher.SettingsActivity.Companion.sCachedBackdropKey
import com.techgenius.tvoslauncher.SettingsActivity.HiddenAppItem
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.checkAndRepairPermissionsIfNeeded
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.getAdbModeLabel
import com.techgenius.tvoslauncher.adb.getStatusLabel
import com.techgenius.tvoslauncher.adb.hasWriteSecureSettings
import com.techgenius.tvoslauncher.adb.isAdbSettingEnabled
import com.techgenius.tvoslauncher.adb.isKeepAliveEnabled
import com.techgenius.tvoslauncher.adb.isPaired
import com.techgenius.tvoslauncher.adb.isWifiPaired
import com.techgenius.tvoslauncher.adb.probePortAsync
import com.techgenius.tvoslauncher.adb.setKeepAliveEnabled
import com.techgenius.tvoslauncher.adb.showPairingDialog
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.dialog
import com.techgenius.tvoslauncher.clean.downloadAndExtractLatestRelease
import com.techgenius.tvoslauncher.clean.getDebloatStatusSummary
import com.techgenius.tvoslauncher.clean.getDownloadStatusSummary
import com.techgenius.tvoslauncher.clean.getExtractedModelCountOnDisk
import com.techgenius.tvoslauncher.clean.getSavedDisabledSummary
import com.techgenius.tvoslauncher.clean.getSelectedModelSlug
import com.techgenius.tvoslauncher.clean.getSelectedModelSummary
import com.techgenius.tvoslauncher.clean.getSystemLaunchersSummary
import com.techgenius.tvoslauncher.clean.hasCleanYourTvFiles
import com.techgenius.tvoslauncher.clean.hasFullExamplesExtracted
import com.techgenius.tvoslauncher.clean.hasSelectedModelFileOnDisk
import com.techgenius.tvoslauncher.clean.isAdguardDnsActive
import com.techgenius.tvoslauncher.clean.promptCleanUpUnnecessaryFiles
import com.techgenius.tvoslauncher.clean.promptDownloadRequired
import com.techgenius.tvoslauncher.clean.toggleAdguardDns
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.present.BootReceiver
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.getEnabledSceneIds
import com.techgenius.tvoslauncher.scene.isCustomId
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.backupSettingsToDownload
import com.techgenius.tvoslauncher.wallpaper.showRestoreSettingsPicker
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.resolvePageExtra(pg: String?): String {
    if (pg == null || pg.isEmpty()) return LOOK_SCENES
    if (
        INPUTS == pg ||
            "cp".equals(pg, ignoreCase = true) ||
            "control_panel".equals(pg, ignoreCase = true)
    ) {
        return CONTROL_PANEL
    } else if (LOCATION == pg || WEATHER == pg || "weather".equals(pg, ignoreCase = true)) {
        return WEATHER
    } else if (
        SHELF == pg ||
            PRESENT == pg ||
            WATCHING == pg ||
            HOME == pg ||
            PERMS == pg ||
            "quick".equals(pg, ignoreCase = true)
    ) {
        return QUICK
    } else if ("look".equals(pg, ignoreCase = true) || "scenes".equals(pg, ignoreCase = true)) {
        return LOOK_SCENES
    } else if (
        "bm".equals(pg, ignoreCase = true) || "button_mapper".equals(pg, ignoreCase = true)
    ) {
        return BUTTON_MAPPER
    } else if ("advanced".equals(pg, ignoreCase = true)) {
        return ADVANCED
    } else if ("updates".equals(pg, ignoreCase = true)) {
        return UPDATES
    } else if ("about".equals(pg, ignoreCase = true)) {
        return ABOUT
    } else if ("apps".equals(pg, ignoreCase = true)) {
        return APPS
    } else if (
        "profiles".equals(pg, ignoreCase = true) || "people".equals(pg, ignoreCase = true)
    ) {
        return PROFILES
    } else if ("language".equals(pg, ignoreCase = true)) {
        return LANGUAGE
    }
    return pg
}

/** Forward arrow that points the right way for the reading direction. */
internal fun SettingsActivity.chev(): String {
    return if (I18n.isRtl(this)) "\u2039" else "\u203a"
}

internal fun SettingsActivity.u(dp: Float): Int {
    return Ui.px(this, dp)
}

internal fun SettingsActivity.sectionTitle(sec: String): String? {
    when (sec) {
        LOOK_SCENES ->
            return I18n.resourceString(
                this@sectionTitle,
                R.string.text_appearance_and_scenes,
            )
        LOCATION,
        WEATHER ->
            return I18n.resourceString(
                this@sectionTitle,
                R.string.text_weather_and_location,
            )
        APPS -> return I18n.resourceString(this@sectionTitle, R.string.text_apps_825c0a)
        PROFILES ->
            return I18n.resourceString(this@sectionTitle, R.string.text_people_3a2eb8)
        CONTROL_PANEL ->
            return I18n.resourceString(this@sectionTitle, R.string.text_control_panel)
        BUTTON_MAPPER ->
            return I18n.resourceString(
                this@sectionTitle,
                R.string.text_button_mapper_bed8af,
            )
        QUICK -> return I18n.resourceString(this@sectionTitle, R.string.text_quick_settings)
        LANGUAGE -> return I18n.resourceString(this@sectionTitle, R.string.text_language)
        ADVANCED ->
            return I18n.resourceString(this@sectionTitle, R.string.text_advanced_e7d42a)
        UPDATES ->
            return I18n.resourceString(this@sectionTitle, R.string.text_updates_3c957c)
        ABOUT -> return I18n.resourceString(this@sectionTitle, R.string.text_about)
        else -> return sec
    }
}

internal fun SettingsActivity.bindSettingsBackdropAsync(bgView: ImageView?) {
    val enabled = Scenes.getEnabledSceneIds(this)
    val sceneId = if (enabled.isEmpty()) "night" else enabled.get(0)
    val key = sceneId + ":" + (if (Scenes.isCustomId(sceneId)) "custom" else "asset")
    val cached = sCachedBackdropBmp
    if (cached != null && !cached.isRecycled() && key == sCachedBackdropKey) {
        bgView!!.setImageDrawable(BitmapDrawable(getResources(), cached))
        return
    }
    if (cached != null && !cached.isRecycled()) {
        bgView!!.setImageDrawable(BitmapDrawable(getResources(), cached))
    }
    THUMB_EXEC.execute({
        val blurred = buildSettingsBackdrop(sceneId)
        if (blurred != null) {
            sCachedBackdropBmp = blurred
            sCachedBackdropKey = key
            runOnUiThread({
                if (!isFinishing()) {
                    bgView!!.setImageDrawable(BitmapDrawable(getResources(), blurred))
                }
            })
        }
    })
}

internal fun SettingsActivity.selectSection(sec: String?, focusRightPane: Boolean, rowIdx: Int) {
    if (sideList != null) sideList!!.removeCallbacks(pendingSidebarRebuild)
    pendingSidebarRebuildScheduled = false
    currentSection = sec
    inRows = focusRightPane
    rebuildMainRows()
    updateSidebarStyles()
    if (focusRightPane) {
        focusRowAtIndex(rowIdx)
    } else {
        val sideRow = sideRowViews.get(sec)
        if (sideRow != null) sideRow.requestFocus()
    }
}

internal fun SettingsActivity.showStatusMsg(text: String?) {
    if (screen != null) screen!!.status = text
}

// ================================================================ Section Pages

internal fun SettingsActivity.pageLanguage() {
    val cur = I18n.getLang(this)
    val languages = I18n.languageOptions(this)
    for (i in languages.indices) {
        val idx = i
        val language = languages[i]
        val code = language!!.code
        choiceRow(
            language.title,
            language.description,
            code == cur,
            {
                val wasRtl = I18n.isRtl(this)
                I18n.setLang(this, code)
                if (wasRtl != I18n.isRtl(this)) {
                    // Reading direction changed: rebuild the screen so the whole layout flips.
                    getIntent().putExtra("page", "language")
                    recreate()
                    return@choiceRow
                }
                updateSidebarTranslations()
                selectSection(LANGUAGE, true, idx)
            },
        )
    }
}

internal fun SettingsActivity.collectHiddenResolved(
    pm: PackageManager,
    category: String?,
    hidden: Set<String?>?,
    seenPkgs: MutableSet<String?>?,
    leanback: Boolean,
    out: MutableList<HiddenAppItem?>?,
) {
    val q = Intent(Intent.ACTION_MAIN).addCategory(category)
    for (ri in pm.queryIntentActivities(q, 0)) {
        if (ri == null || ri.activityInfo == null) continue
        val ai = ri.activityInfo
        if (ai!!.packageName == getPackageName() || seenPkgs!!.contains(ai.packageName))
            continue
        seenPkgs.add(ai.packageName)
        val cn = android.content.ComponentName(ai.packageName, ai.name)
        val key = cn.flattenToShortString()
        if (!hidden!!.contains(key) && !hidden.contains(ai.packageName)) continue
        val it = HiddenAppItem()
        it.key = key
        it.pkg = ai.packageName
        val defLabel = ri.loadLabel(pm).toString()
        it.label = MainActivity.getCustomAppName(this, key, ai.packageName, defLabel)
        it.icon = ri.loadIcon(pm)
        val launch =
            Intent(Intent.ACTION_MAIN)
                .setComponent(cn)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
        if (leanback) launch.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        it.launch = launch
        out!!.add(it)
    }
}

internal fun SettingsActivity.pageAdvanced() {
    section(I18n.resourceString(this@pageAdvanced, R.string.text_uninstall_f2f89e))
    twoLineRow(
        I18n.resourceString(this@pageAdvanced, R.string.text_uninstall_tvos_launcher),
        {
            I18n.resourceString(
                this@pageAdvanced,
                R.string.text_restore_debloated_apps_disabled_launcher,
            )
        },
        Runnable({ this.showUninstallLauncherFlow() }),
    )

    section(I18n.resourceString(this@pageAdvanced, R.string.text_adb_security_mode))
    twoLineRow(
        I18n.resourceString(this@pageAdvanced, R.string.text_adb_operating_mode_01f44c),
        { LocalAdb.getAdbModeLabel(this) },
        Runnable({ this.showAdbModeSelectorDialog() }),
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_adb_connection_status),
        { LocalAdb.getStatusLabel(this) },
        Runnable({ this.pairOrRepairAdb() }),
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_pair_repair_adb_connection),
        {
            if (LocalAdb.isPaired(this))
                I18n.resourceString(this@pageAdvanced, R.string.text_repair)
            else I18n.resourceString(this@pageAdvanced, R.string.text_pair_now)
        },
        Runnable({ this.pairOrRepairAdb() }),
    )
    if (AdbWifi.isSupported) {
        twoLineRow(
            I18n.resourceString(this@pageAdvanced, R.string.settings_pair_adb_wifi_title),
            {
                if (AdbWifi.isWifiPaired(this))
                    I18n.resourceString(
                        this@pageAdvanced,
                        R.string.settings_pair_adb_wifi_sub_paired,
                    )
                else
                    I18n.resourceString(
                        this@pageAdvanced,
                        R.string.settings_pair_adb_wifi_sub_unpaired,
                    )
            },
            { AdbWifi.showPairingDialog(this, Runnable({ this.refreshAll() })) },
        )
    }
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_turn_on_off_adb),
        {
            if ((LocalAdb.isAdbSettingEnabled(this) || LocalAdb.portReachable))
                I18n.resourceString(this@pageAdvanced, R.string.status_on)
            else I18n.resourceString(this@pageAdvanced, R.string.status_off)
        },
        Runnable({ this.toggleAdbPort() }),
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_check_permissions),
        { if (advPermSummary != null) advPermSummary else "…" },
        { openSubMenu("check_permissions") },
    )
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_remove_revoke_all_permissions_c108cc,
        ),
        { I18n.resourceString(this@pageAdvanced, R.string.text_revoke) },
        Runnable({ this.confirmRevokeAllPermissions() }),
    )

    section(I18n.resourceString(this@pageAdvanced, R.string.text_startup_keep_alive))
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_launch_automatically_on_system_boot,
        ),
        {
            if (com.techgenius.tvoslauncher.present.BootReceiver.isLaunchOnBootEnabled(this))
                I18n.resourceString(this@pageAdvanced, R.string.status_on)
            else I18n.resourceString(this@pageAdvanced, R.string.status_off)
        },
        {
            val next =
                !com.techgenius.tvoslauncher.present.BootReceiver.isLaunchOnBootEnabled(this)
            com.techgenius.tvoslauncher.present.BootReceiver.setLaunchOnBootEnabled(this, next)
            refreshAll()
            showStatusMsg(
                if (next)
                    I18n.resourceString(
                        this@pageAdvanced,
                        R.string.text_tvos_launcher_will_launch_immediately_on,
                    )
                else
                    I18n.resourceString(
                        this@pageAdvanced,
                        R.string.text_automatic_launch_on_boot_disabled,
                    )
            )
        },
    )
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_keep_alive_auto_repair_accessibility,
        ),
        {
            if (LocalAdb.isKeepAliveEnabled(this))
                I18n.resourceString(this@pageAdvanced, R.string.text_on_default)
            else I18n.resourceString(this@pageAdvanced, R.string.status_off)
        },
        Runnable({ this.toggleKeepAliveWithWarning() }),
    )
    row(
        I18n.resourceString(this, R.string.text_caffeine_title),
        {
            if (PowerService.isCaffeineEnabled(this))
                I18n.resourceString(this@pageAdvanced, R.string.status_on)
            else I18n.resourceString(this@pageAdvanced, R.string.status_off)
        },
        {
            val next = !PowerService.isCaffeineEnabled(this)
            PowerService.setCaffeineEnabled(this, next)
            refreshAll()
            showStatusMsg(
                if (next)
                    I18n.resourceString(
                        this@pageAdvanced,
                        R.string.text_caffeine_enabled_tv_will_stay_awake_and,
                    )
                else I18n.resourceString(this@pageAdvanced, R.string.text_caffeine_disabled)
            )
        },
    )
    infoNote(I18n.resourceString(this, R.string.text_caffeine_desc))

    infoNote(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_security_note_keep_alive_is_enabled_by_d,
        )
    )

    section(I18n.resourceString(this@pageAdvanced, R.string.text_cleanyourtv_beta))
    twoLineRow(
        I18n.resourceString(this@pageAdvanced, R.string.text_download_cleanyourtv),
        { if (advCytDownloadSummary != null) advCytDownloadSummary else "…" },
        {
            CleanYourTv.downloadAndExtractLatestRelease(
                this,
                {
                    loadAdvancedSummariesAsync()
                    rebuildMainRows()
                    showStatusMsg(
                        I18n.resourceString(
                            this@pageAdvanced,
                            R.string.text_cleanyourtv_downloaded_to_download_folde,
                        )
                    )
                },
            )
        },
    )
    twoLineRow(
        I18n.resourceString(this@pageAdvanced, R.string.text_choose_tv_model_eb4b40),
        { if (advCytModelSummary != null) advCytModelSummary else "…" },
        {
            cytAutoContinueToDebloat = false
            val count = CleanYourTv.getExtractedModelCountOnDisk(this)
            if (
                count <= 1 ||
                    (!CleanYourTv.getSelectedModelSlug(this)!!.isEmpty() &&
                        !CleanYourTv.hasSelectedModelFileOnDisk(this))
            ) {
                val wasDeleted =
                    (!CleanYourTv.getSelectedModelSlug(this)!!.isEmpty() &&
                        !CleanYourTv.hasSelectedModelFileOnDisk(this))
                CleanYourTv.promptDownloadRequired(
                    this,
                    wasDeleted,
                    {
                        loadAdvancedSummariesAsync()
                        openSubMenu("cyt_models")
                    },
                )
            } else {
                openSubMenu("cyt_models")
            }
        },
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_debloat_status),
        { if (advDebloatSummary != null) advDebloatSummary else "…" },
        { openSubMenu("cyt_saved") },
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_debloat_tv_3ec289),
        { I18n.resourceString(this@pageAdvanced, R.string.text_start) },
        {
            if (!CleanYourTv.hasCleanYourTvFiles(this)) {
                val wasDeleted = !CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()
                CleanYourTv.promptDownloadRequired(
                    this,
                    wasDeleted,
                    {
                        loadAdvancedSummariesAsync()
                        if (CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()) {
                            cytAutoContinueToDebloat = true
                            openSubMenu("cyt_models")
                        } else {
                            cytChecklistItems = null
                            openSubMenu("cyt_debloat")
                        }
                    },
                )
                return@row
            }
            if (CleanYourTv.getSelectedModelSlug(this)!!.isEmpty()) {
                cytAutoContinueToDebloat = true
                if (!CleanYourTv.hasFullExamplesExtracted(this)) {
                    CleanYourTv.promptDownloadRequired(
                        this,
                        false,
                        {
                            loadAdvancedSummariesAsync()
                            openSubMenu("cyt_models")
                        },
                    )
                } else {
                    openSubMenu("cyt_models")
                }
            } else {
                cytChecklistItems = null
                openSubMenu("cyt_debloat")
            }
        },
    )
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_disable_system_launchers_e1810e,
        ),
        { if (advLaunchersSummary != null) advLaunchersSummary else "…" },
        { openSubMenu("cyt_launchers") },
    )
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_manual_debloat_all_system_apps_99b35c,
        ),
        { I18n.resourceString(this@pageAdvanced, R.string.text_advanced_981d59) },
        Runnable({ this.promptManualDebloatWarning() }),
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_disabled_apps_backup),
        { if (advSavedSummary != null) advSavedSummary else "…" },
        { openSubMenu("cyt_saved") },
    )
    row(
        I18n.resourceString(this@pageAdvanced, R.string.text_restore_debloated_apps_3d05c1),
        { I18n.resourceString(this@pageAdvanced, R.string.text_restore) },
        { openSubMenu("cyt_restore") },
    )
    row(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_ad_blocking_private_dns_adguard,
        ),
        {
            if (CleanYourTv.isAdguardDnsActive(this))
                I18n.resourceString(this@pageAdvanced, R.string.status_on)
            else I18n.resourceString(this@pageAdvanced, R.string.status_off)
        },
        { CleanYourTv.toggleAdguardDns(this, Runnable({ this.refreshAll() })) },
    )

    infoNote(
        I18n.resourceString(
            this@pageAdvanced,
            R.string.text_cleanyourtv_beta_runs_the_cleanyourtv_de,
        )
    )

    // Expensive PackageManager scans (launchers, debloat status) run off the UI thread so the
    // page's first frames aren't blocked; rows show "…" until the values arrive.
    loadAdvancedSummariesAsync()
    if (
        (LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_PERSISTENT ||
            LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_WIFI)
    ) {
        LocalAdb.probePortAsync(
            getApplicationContext(),
            {
                runOnUiThread({
                    if (
                        !isFinishing() &&
                            !isDestroyed() &&
                            ADVANCED == currentSection &&
                            activeSubMenu == null
                    ) {
                        refreshAll()
                    }
                })
            },
        )
    } else {
        LocalAdb.portReachable = false
    }
}

internal fun SettingsActivity.loadAdvancedSummariesAsync() {
    if (advSummariesLoading) return
    advSummariesLoading = true
    val app = getApplicationContext()
    Thread(
            {
                var perm: String?
                var cytDl: String?
                var cytModel: String?
                var launchers: String?
                var debloat: String?
                var saved: String?
                try {
                    perm = permissionsSummaryCount()
                    cytDl = CleanYourTv.getDownloadStatusSummary(app)
                    cytModel = CleanYourTv.getSelectedModelSummary(app)
                    launchers = CleanYourTv.getSystemLaunchersSummary(app)
                    debloat = CleanYourTv.getDebloatStatusSummary(app)
                    saved = CleanYourTv.getSavedDisabledSummary(app)
                } catch (t: Throwable) {
                    saved = ""
                    debloat = saved
                    launchers = debloat
                    cytModel = launchers
                    cytDl = cytModel
                    perm = cytDl
                }

                val p = if (perm != null) perm else ""
                val dl = if (cytDl != null) cytDl else ""
                val cm = if (cytModel != null) cytModel else ""
                val l = if (launchers != null) launchers else ""
                val d = if (debloat != null) debloat else ""
                val s = if (saved != null) saved else ""
                runOnUiThread({
                    advSummariesLoading = false
                    val changed =
                        (p != advPermSummary ||
                            dl != advCytDownloadSummary ||
                            cm != advCytModelSummary ||
                            l != advLaunchersSummary ||
                            d != advDebloatSummary ||
                            s != advSavedSummary)
                    advPermSummary = p
                    advCytDownloadSummary = dl
                    advCytModelSummary = cm
                    advLaunchersSummary = l
                    advDebloatSummary = d
                    advSavedSummary = s
                    if (
                        (changed &&
                            !isFinishing() &&
                            !isDestroyed() &&
                            ADVANCED == currentSection &&
                            activeSubMenu == null)
                    ) {
                        refreshAll()
                    }
                })
            },
            "adv-summaries",
        )
        .start()
}

internal fun SettingsActivity.pageAbout() {
    section(I18n.resourceString(this@pageAbout, R.string.text_application))
    infoRow(
        I18n.resourceString(this@pageAbout, R.string.text_home_screen),
        "tvOS Launcher",
        null,
    )
    infoRow(
        I18n.resourceString(this@pageAbout, R.string.text_developer),
        "techgenius",
        null,
    )
    infoRow(I18n.resourceString(this@pageAbout, R.string.text_version), version(), null)
    infoRow(
        I18n.resourceString(this@pageAbout, R.string.text_settings_kept),
        I18n.resourceString(this@pageAbout, R.string.text_on_this_tv),
        null,
    )

    section(I18n.resourceString(this@pageAbout, R.string.text_backup_restore))
    row(
        I18n.resourceString(this@pageAbout, R.string.text_backup_settings_to_download),
        { "Download/" + CustomMedia.SETTINGS_BACKUP_FILENAME },
        { CustomMedia.backupSettingsToDownload(this, Runnable({ this.refreshAll() })) },
    )
    row(
        I18n.resourceString(this@pageAbout, R.string.text_restore_settings_from_folder),
        { I18n.resourceString(this@pageAbout, R.string.text_choose_folder_840d4f) },
        { CustomMedia.showRestoreSettingsPicker(this, Runnable({ this.refreshAll() })) },
    )

    section(I18n.resourceString(this@pageAbout, R.string.text_reset_043c3c))
    row(
        I18n.resourceString(this@pageAbout, R.string.text_reset_settings_to_defaults),
        { "" },
        {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(
                    I18n.resourceString(this@pageAbout, R.string.text_reset_settings)
                )!!
                .setMessage(
                    I18n.resourceString(
                        this@pageAbout,
                        R.string.text_this_resets_look_scenes_clock_and_langua,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(this@pageAbout, R.string.text_reset_a1f27d),
                    { d, w -> resetAllAppDataAndReturnToSetup() },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@pageAbout, R.string.text_cancel),
                    null,
                )!!
                .show()
        },
    )
}

internal fun SettingsActivity.toggleKeepAliveWithWarning() {
    val currentlyOn = LocalAdb.isKeepAliveEnabled(this)
    if (currentlyOn) {
        LocalAdb.setKeepAliveEnabled(this, false)
        refreshAll()
        showStatusMsg(
            I18n.resourceString(this@toggleKeepAliveWithWarning, R.string.text_keep_alive_disabled)
        )
        return
    }
    val hasSecure = LocalAdb.hasWriteSecureSettings(this)
    dialog(I18n.resourceString(this@toggleKeepAliveWithWarning, R.string.text_enable_keep_alive_5ae818))!!
        .setMessage(
            if (hasSecure)
                I18n.resourceString(
                    this@toggleKeepAliveWithWarning,
                    R.string.message_keep_alive_monitors_the_accessibility_service_an,
                )
            else
                I18n.resourceString(
                    this@toggleKeepAliveWithWarning,
                    R.string.message_security_warning_keep_alive_monitors_and_restore,
                )
        )!!
        .setPositiveButton(
            I18n.resourceString(this@toggleKeepAliveWithWarning, R.string.text_enable_keep_alive_348093),
            { d, w ->
                LocalAdb.setKeepAliveEnabled(this, true)
                LocalAdb.checkAndRepairPermissionsIfNeeded(this, true)
                refreshAll()
                showStatusMsg(
                    I18n.resourceString(this@toggleKeepAliveWithWarning, R.string.text_keep_alive_enabled)
                )
            },
        )!!
        .setNegativeButton(
            I18n.resourceString(this@toggleKeepAliveWithWarning, R.string.text_cancel),
            null,
        )!!
        .show()
}

internal fun SettingsActivity.selectCytModelAndProceed(entry: CleanYourTv.ModelEntry?) {
    CleanYourTv.setSelectedModel(this, entry)
    cytChecklistItems = null
    loadAdvancedSummariesAsync()
    val autoDebloat = cytAutoContinueToDebloat
    cytAutoContinueToDebloat = false
    CleanYourTv.promptCleanUpUnnecessaryFiles(
        this,
        entry,
        {
            loadAdvancedSummariesAsync()
            if (autoDebloat) {
                subMenuStack.clear()
                subMenuParentFocusIdx.clear()
                subMenuStack.add("")
                subMenuParentFocusIdx.add(1)
                activeSubMenu = "cyt_debloat"
                rebuildMainRows()
                focusFirstRow()
            } else {
                subMenuStack.clear()
                subMenuParentFocusIdx.clear()
                activeSubMenu = null
                rebuildMainRows()
                focusFirstRow()
                showStatusMsg(
                    I18n.resourceString(
                        this,
                        if (entry!!.title!!.isEmpty()) R.string.cyt_selected_model_empty
                        else R.string.cyt_selected_model,
                        entry.title,
                    )
                )
            }
        },
    )
}

internal fun SettingsActivity.bindAssetThumbAsync(thumb: PreviewItem?, assetPath: String?, reqW: Int, reqH: Int) {
    if (assetPath == null || assetPath.isEmpty()) return
    val key = assetPath + ":" + reqW + "x" + reqH
    val cached = SCENE_THUMB_CACHE.get(key)
    if (cached != null && !cached.isRecycled()) {
        thumb!!.artwork = cached
        return
    }
    thumb!!.artwork = buildPlaceholderThumb(reqW, reqH)
    THUMB_EXEC.execute({
        val loaded = getSceneThumb(assetPath, reqW, reqH)
        if (loaded != null) {
            runOnUiThread({ if (!isFinishing()) thumb.artwork = loaded })
        }
    })
}

internal fun SettingsActivity.bindCustomThumbAsync(
    thumb: PreviewItem?,
    cacheKey: String?,
    reqW: Int,
    reqH: Int,
    loader: java.util.concurrent.Callable<Bitmap?>?,
) {
    val cached = SCENE_THUMB_CACHE.get(cacheKey)
    if (cached != null && !cached.isRecycled()) {
        thumb!!.artwork = cached
        return
    }
    thumb!!.artwork = buildPlaceholderThumb(reqW, reqH)
    THUMB_EXEC.execute({
        try {
            val loaded = loader!!.call()
            if (loaded != null) {
                SCENE_THUMB_CACHE.put(cacheKey!!, loaded)
                runOnUiThread({ if (!isFinishing()) thumb.artwork = loaded })
            }
        } catch (ignored: Throwable) {}
    })
}

/** Sub-heading (.shead in couch-tv). */
internal fun SettingsActivity.section(name: String) {
    val t = SettingsText.section(this, name.uppercase(I18n.locale(this)))
    val lp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lp.setMarginStart(u(14f))
    lp.topMargin = if (list!!.getChildCount() == 0) u(2f) else u(12f)
    lp.bottomMargin = u(4f)
    list!!.addView(t, lp)
}

internal fun SettingsActivity.addPreference(item: PreferenceItem, action: Runnable?) {
    item.setOnFocusChangeListener({ view, has ->
        if (has) {
            inRows = true
            updateSidebarStyles()
            updateHintText(false)
        }
    })
    item.setOnClickListener({ v -> action!!.run() })
    val lp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lp.bottomMargin = u(5f)
    list!!.addView(item, lp)
}

internal fun SettingsActivity.isDescendantOf(target: View?, potentialParent: View?): Boolean {
    if (!(potentialParent is ViewGroup)) return false
    var p: android.view.ViewParent? = target!!.getParent()
    while (p != null) {
        if (p === potentialParent) return true
        p = p.getParent()
    }
    return false
}

internal fun SettingsActivity.refreshAll() {
    for (x in refreshers) x!!.run()
}

internal fun SettingsActivity.version(): String? {
    try {
        return getPackageManager().getPackageInfo(getPackageName(), 0).versionName
    } catch (e: Exception) {
        return "2.3.0"
    }
}

internal fun SettingsActivity.showCities(q: String?, res: List<Weather.Place?>?) {
    if (isFinishing()) return
    showStatusMsg(null)
    if (res == null) {
        showStatusMsg(
            I18n.resourceString(
                this@showCities,
                R.string.text_couldn_t_search_check_the_internet_conne,
            )
        )
        return
    }
    if (res.isEmpty()) {
        showStatusMsg(I18n.resourceString(this, R.string.message_no_place_found, q))
        return
    }
    val names = arrayOfNulls<String?>(res.size)
    for (i in names.indices) {
        val pl = res.get(i)
        names[i] = if (pl!!.detail!!.isEmpty()) pl.name else pl.name + "  ·  " + pl.detail
    }
    GlassChoices(
            this,
            I18n.resourceString(this@showCities, R.string.text_matching_places),
        )
        .setItems(
            names,
            { d, w ->
                val picked = res.get(w)
                Weather.setPlace(this, picked)
                rebuildMainRows()
                focusFirstRow()
                showStatusMsg(
                    I18n.resourceString(this, R.string.message_location_set, picked!!.name)
                )
            },
        )
        .setNegativeButton(
            I18n.resourceString(this@showCities, R.string.text_cancel),
            null,
        )
        .show()
}
