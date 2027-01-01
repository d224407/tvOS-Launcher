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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.addCustomFavoriteTeam
import com.techgenius.tvoslauncher.dashboard.defaultCountryForUiLang
import com.techgenius.tvoslauncher.dashboard.fetchLatestReleases
import com.techgenius.tvoslauncher.dashboard.fetchLiveNews
import com.techgenius.tvoslauncher.dashboard.getEffectiveNewsCountry
import com.techgenius.tvoslauncher.dashboard.getNewsCountryDisplayName
import com.techgenius.tvoslauncher.dashboard.isNewsCountryAuto
import com.techgenius.tvoslauncher.dashboard.isReleasesCountryAuto
import com.techgenius.tvoslauncher.dashboard.isReleasesCountrySelected
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.dashboard.setNewsCountry
import com.techgenius.tvoslauncher.dashboard.setReleasesCountryAuto
import com.techgenius.tvoslauncher.dashboard.toggleReleasesCountry
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.customSlotToId
import com.techgenius.tvoslauncher.scene.cycleStaySeconds
import com.techgenius.tvoslauncher.scene.enableCustomScene
import com.techgenius.tvoslauncher.scene.getStayIntervalLabel
import com.techgenius.tvoslauncher.scene.isSceneEnabled
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.search.Search
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.addCustomRedditSubreddit
import com.techgenius.tvoslauncher.wallpaper.addCustomWallpaperSlot
import com.techgenius.tvoslauncher.wallpaper.clearCustomSceneForeground
import com.techgenius.tvoslauncher.wallpaper.cycleRedditIntervalMinutes
import com.techgenius.tvoslauncher.wallpaper.fetchNextRedditWallpaperAsync
import com.techgenius.tvoslauncher.wallpaper.getActiveCustomSlot
import com.techgenius.tvoslauncher.wallpaper.getAllKnownRedditSubreddits
import com.techgenius.tvoslauncher.wallpaper.getCustomSlotCount
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.getPreferredWallpaperBounds
import com.techgenius.tvoslauncher.wallpaper.getRedditIntervalLabel
import com.techgenius.tvoslauncher.wallpaper.getRedditSubreddits
import com.techgenius.tvoslauncher.wallpaper.getWallpaperShuffleFolder
import com.techgenius.tvoslauncher.wallpaper.getWallpaperShuffleFolderSummary
import com.techgenius.tvoslauncher.wallpaper.hasCustomSceneForeground
import com.techgenius.tvoslauncher.wallpaper.isFolderImageDisabled
import com.techgenius.tvoslauncher.wallpaper.listFolderImages
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.wallpaper.removeCustomWallpaperSlot
import com.techgenius.tvoslauncher.wallpaper.setActiveCustomSlot
import com.techgenius.tvoslauncher.wallpaper.setCustomClassicWallpaper
import com.techgenius.tvoslauncher.wallpaper.setCustomSceneForeground
import com.techgenius.tvoslauncher.wallpaper.setCustomSceneWallpaper
import com.techgenius.tvoslauncher.wallpaper.setCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.setFolderImageDisabled
import com.techgenius.tvoslauncher.wallpaper.showFolderPicker
import com.techgenius.tvoslauncher.wallpaper.showImageFilePicker
import com.techgenius.tvoslauncher.wallpaper.toggleRedditSubreddit
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.subMenuAppLock() {
    screen!!.heading = I18n.resourceString(this@subMenuAppLock, R.string.applock_title)
    backSubMenuRow()
    infoNote(I18n.resourceString(this@subMenuAppLock, R.string.applock_info))

    section(I18n.resourceString(this@subMenuAppLock, R.string.applock_security_section))
    row(
        I18n.resourceString(this@subMenuAppLock, R.string.applock_change_pin),
        { chev() },
        {
            PinLock.promptSetPin(
                this,
                I18n.resourceString(this@subMenuAppLock, R.string.applock_change_pin),
                { pin ->
                    PinLock.setAppLockPin(this, pin)
                    showStatusMsg(
                        I18n.resourceString(this@subMenuAppLock, R.string.applock_pin_changed)
                    )
                },
            )
        },
    )
    row(
        I18n.resourceString(this@subMenuAppLock, R.string.applock_remove_pin),
        { "" },
        {
            dialog(I18n.resourceString(this@subMenuAppLock, R.string.applock_remove_pin))!!
                .setMessage(
                    I18n.resourceString(
                        this@subMenuAppLock,
                        R.string.applock_remove_pin_confirm,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(this@subMenuAppLock, R.string.text_delete),
                    { d, w ->
                        PinLock.clearAppLockPin(this)
                        closeSubMenu()
                        showStatusMsg(
                            I18n.resourceString(
                                this@subMenuAppLock,
                                R.string.applock_pin_removed,
                            )
                        )
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@subMenuAppLock, R.string.text_cancel),
                    null,
                )!!
                .show()
        },
    )

    section(I18n.resourceString(this@subMenuAppLock, R.string.applock_manage_apps))
    val pm = getPackageManager()
    val appsMap = java.util.LinkedHashMap<String?, String?>()
    val selfPkg = getPackageName()
    val cats = arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
    for (cat in cats) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(cat)
        for (ri in pm!!.queryIntentActivities(q, 0)) {
            if (ri == null || ri.activityInfo == null) continue
            val pkg = ri.activityInfo!!.packageName
            if (pkg == null || selfPkg == pkg || appsMap.containsKey(pkg)) continue
            val cn = android.content.ComponentName(pkg, ri.activityInfo!!.name)
            val defLbl = ri.loadLabel(pm).toString()
            val lbl =
                MainActivity.getCustomAppName(this, cn.flattenToShortString(), pkg, defLbl)
            appsMap.put(pkg, if ((lbl != null && !lbl.isEmpty())) lbl else pkg)
        }
    }
    val appList = ArrayList<MutableMap.MutableEntry<String?, String?>?>(appsMap.entries)
    Collections.sort<MutableMap.MutableEntry<String?, String?>?>(
        appList,
        { a, b -> a?.value.orEmpty().compareTo(b?.value.orEmpty(), ignoreCase = true) },
    )
    for (ent in appList) {
        val pkg = ent!!.key
        row(
            ent.value,
            {
                if (PinLock.isAppLocked(this, pkg))
                    I18n.resourceString(this@subMenuAppLock, R.string.applock_status_locked)
                else
                    I18n.resourceString(this@subMenuAppLock, R.string.applock_status_unlocked)
            },
            {
                val next = !PinLock.isAppLocked(this, pkg)
                PinLock.setAppLocked(this, pkg, next)
                refreshAll()
            },
        )
    }
}

internal fun SettingsActivity.subMenuSearchApps() {
    screen!!.heading =
        I18n.resourceString(this@subMenuSearchApps, R.string.settings_searchable_apps_heading)
    backSubMenuRow()
    infoNote(I18n.resourceString(this@subMenuSearchApps, R.string.settings_searchable_apps_info))
    section(
        I18n.resourceString(this@subMenuSearchApps, R.string.settings_installed_searchable_apps)
    )
    val apps = Search.discoverAllSearchableApps(this)
    if (apps.isEmpty()) {
        infoNote(
            I18n.resourceString(this@subMenuSearchApps, R.string.settings_no_searchable_apps)
        )
    } else {
        for (entry in apps) {
            val tag =
                if (entry!!.hasApi)
                    I18n.resourceString(this@subMenuSearchApps, R.string.settings_in_app_tab_api)
                else I18n.resourceString(this@subMenuSearchApps, R.string.settings_app_search)
            row(
                entry.label + "  (" + tag + ")",
                {
                    if (Search.isSearchAppEnabled(this, entry.pkg))
                        I18n.resourceString(this@subMenuSearchApps, R.string.status_on)
                    else I18n.resourceString(this@subMenuSearchApps, R.string.status_off)
                },
                {
                    val next = !Search.isSearchAppEnabled(this, entry.pkg)
                    Search.setSearchAppEnabled(this, entry.pkg, next)
                    refreshAll()
                },
            )
        }
    }
    section(I18n.resourceString(this@subMenuSearchApps, R.string.text_reset_043c3c))
    row(
        I18n.resourceString(this@subMenuSearchApps, R.string.settings_reset_searchable_apps),
        { "" },
        {
            Search.resetSearchAppPreferences(this)
            rebuildMainRows()
            showStatusMsg(
                I18n.resourceString(
                    this@subMenuSearchApps,
                    R.string.settings_reset_searchable_apps_done,
                )
            )
        },
    )
}

internal fun SettingsActivity.subMenuReleasesCountries() {
    screen!!.heading = I18n.resourceString(this, R.string.text_releases_country_setting)
    backSubMenuRow()

    val autoMode = HomeDashboard.isReleasesCountryAuto(this)
    val autoCode = HomeDashboard.defaultCountryForUiLang(this)
    var autoCountryLabel: String? = autoCode
    for (i in HomeDashboard.RELEASES_COUNTRIES.indices) {
        if (autoCode == HomeDashboard.RELEASES_COUNTRIES[i]!![0]) {
            autoCountryLabel =
                HomeDashboard.RELEASES_COUNTRIES[i]!![1] +
                    " " +
                    HomeDashboard.RELEASES_COUNTRIES[i]!![2]
            break
        }
    }

    section(I18n.resourceString(this@subMenuReleasesCountries, R.string.text_region_mode))
    choiceRow(
        I18n.resourceString(this, R.string.text_releases_country_auto),
        I18n.resourceString(this@subMenuReleasesCountries, R.string.text_currently_synced_to_d6cd7b) +
            autoCountryLabel!!,
        autoMode,
        {
            HomeDashboard.setReleasesCountryAuto(
                this,
                !HomeDashboard.isReleasesCountryAuto(this),
            )
            HomeDashboard.fetchLatestReleases(this, true, null)
            rebuildMainRows()
        },
    )

    section(
        I18n.resourceString(
            this@subMenuReleasesCountries,
            R.string.text_countries_select_one_or_multiple,
        )
    )
    for (i in HomeDashboard.RELEASES_COUNTRIES.indices) {
        val code = HomeDashboard.RELEASES_COUNTRIES[i]!![0]
        val flag = HomeDashboard.RELEASES_COUNTRIES[i]!![1]
        val name = HomeDashboard.RELEASES_COUNTRIES[i]!![2]
        val selected = HomeDashboard.isReleasesCountrySelected(this, code)
        choiceRow(
            flag + "  " + name + " (" + code + ")",
            if (selected)
                I18n.resourceString(
                    this@subMenuReleasesCountries,
                    R.string.text_selected_press_ok_to_toggle,
                )
            else
                I18n.resourceString(
                    this@subMenuReleasesCountries,
                    R.string.text_press_ok_to_include_releases_from_this_c,
                ),
            selected,
            {
                HomeDashboard.toggleReleasesCountry(this, code)
                HomeDashboard.fetchLatestReleases(this, true, null)
                rebuildMainRows()
            },
        )
    }
    infoNote(
        I18n.resourceString(
            this@subMenuReleasesCountries,
            R.string.text_by_default_most_watched_automatically_sy,
        )
    )
}

internal fun SettingsActivity.subMenuNewsCountry() {
    screen!!.heading = I18n.resourceString(this, R.string.text_news_country_setting)
    backSubMenuRow()

    val autoMode = HomeDashboard.isNewsCountryAuto(this)
    val autoCode = HomeDashboard.defaultCountryForUiLang(this)
    val autoLabel = HomeDashboard.getNewsCountryDisplayName(autoCode) + " (" + autoCode + ")"

    section(I18n.resourceString(this@subMenuNewsCountry, R.string.text_region_mode))
    choiceRow(
        I18n.resourceString(this, R.string.text_news_country_auto),
        I18n.resourceString(this@subMenuNewsCountry, R.string.text_currently_synced_to_d6cd7b) +
            autoLabel,
        autoMode,
        {
            HomeDashboard.setNewsCountry(this, null)
            HomeDashboard.fetchLiveNews(this, true, null)
            rebuildMainRows()
        },
    )

    section(I18n.resourceString(this@subMenuNewsCountry, R.string.text_country))
    val activeCode = HomeDashboard.getEffectiveNewsCountry(this)
    for (i in HomeDashboard.NEWS_COUNTRIES.indices) {
        val code = HomeDashboard.NEWS_COUNTRIES[i]!![0]
        val name = HomeDashboard.NEWS_COUNTRIES[i]!![1]
        val selected = !autoMode && code!!.equals(activeCode, ignoreCase = true)
        choiceRow(
            name + " (" + code + ")",
            if (selected) I18n.resourceString(this@subMenuNewsCountry, R.string.text_selected)
            else
                I18n.resourceString(
                    this@subMenuNewsCountry,
                    R.string.text_press_ok_to_select_this_country,
                ),
            selected,
            {
                HomeDashboard.setNewsCountry(this, code)
                HomeDashboard.fetchLiveNews(this, true, null)
                rebuildMainRows()
            },
        )
    }
    infoNote(
        I18n.resourceString(
            this@subMenuNewsCountry,
            R.string.text_by_default_live_news_automatically_syncs,
        )
    )
}

internal fun SettingsActivity.promptAddFavoriteTeamDialog() {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint("e.g. Qarabağ, Galatasaray, Real Madrid")
    val dlg =
        dialog(
                I18n.resourceString(
                    this@promptAddFavoriteTeamDialog,
                    R.string.text_add_favorite_football_team_56b172,
                )
            )!!
            .setView(`in`)!!
            .setPositiveButton(
                I18n.resourceString(this@promptAddFavoriteTeamDialog, R.string.text_add),
                { d, w ->
                    val name = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (!name.isEmpty()) {
                        HomeDashboard.addCustomFavoriteTeam(this, name)
                        showStatusMsg(
                            I18n.resourceString(
                                this,
                                R.string.football_favorite_team_added,
                                name,
                            )
                        )
                    }
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptAddFavoriteTeamDialog, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.subMenuCustomWallpaper(scope: String?) {
    val isScene = CustomMedia.SCOPE_SCENE == scope
    screen!!.heading =
        if (isScene)
            I18n.resourceString(
                this@subMenuCustomWallpaper,
                R.string.text_night_scenes_custom_wallpaper,
            )
        else I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_classic_custom_wallpaper)
    backSubMenuRow()

    val subMode = CustomMedia.getCustomWallpaperSubMode(this, scope)
    section(
        I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_custom_wallpaper_mode_9acb13)
    )
    choiceRow(
        I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_single_multi_wallpapers),
        I18n.resourceString(
            this@subMenuCustomWallpaper,
            R.string.text_add_as_many_custom_wallpapers_as_you_wan,
        ),
        subMode == CustomMedia.CUSTOM_MODE_SINGLE_MULTI,
        {
            CustomMedia.setCustomWallpaperSubMode(
                this,
                scope,
                CustomMedia.CUSTOM_MODE_SINGLE_MULTI,
            )
            rebuildMainRows()
        },
    )
    choiceRow(
        I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_shuffle_folder_dc8ec3),
        I18n.resourceString(
            this@subMenuCustomWallpaper,
            R.string.text_select_a_folder_and_enable_or_disable_in,
        ),
        subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE,
        {
            CustomMedia.setCustomWallpaperSubMode(
                this,
                scope,
                CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE,
            )
            rebuildMainRows()
        },
    )
    choiceRow(
        I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_reddit_wallpapers),
        I18n.resourceString(
            this@subMenuCustomWallpaper,
            R.string.text_auto_changing_1080p_4k_wallpapers_from_y,
        ),
        subMode == CustomMedia.CUSTOM_MODE_REDDIT,
        {
            CustomMedia.setCustomWallpaperSubMode(this, scope, CustomMedia.CUSTOM_MODE_REDDIT)
            CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
            rebuildMainRows()
        },
    )

    wallpaperQualityRow()
    infoNote(I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_wallpaper_quality_hint))

    if (subMode == CustomMedia.CUSTOM_MODE_SINGLE_MULTI) {
        section(
            I18n.resourceString(
                this@subMenuCustomWallpaper,
                R.string.text_custom_wallpapers_unlimited,
            )
        )
        row(
            I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_auto_change_interval),
            { Scenes.getStayIntervalLabel(this) },
            {
                Scenes.cycleStaySeconds(this)
                refreshAll()
            },
        )
        row(
            "＋  " + I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_add_new_wallpaper),
            { I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_choose_image_d3f17f) },
            {
                val wb = CustomMedia.getPreferredWallpaperBounds(this)
                CustomMedia.showImageFilePicker(
                    this,
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_select_wallpaper_image,
                    ),
                    false,
                    wb[0],
                    wb[1],
                    null,
                    null,
                    { bmp ->
                        val slot = CustomMedia.addCustomWallpaperSlot(this, scope, bmp)
                        if (isScene) {
                            Scenes.enableCustomScene(this, slot, true)
                        }
                        rebuildMainRows()
                        showStatusMsg(
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_added_custom_wallpaper_s,
                                slot,
                            )
                        )
                    },
                )
            },
        )

        val totalSlots = CustomMedia.getCustomSlotCount(this, scope)
        val activeSlot = CustomMedia.getActiveCustomSlot(this, scope)
        for (s in 1..totalSlots) {
            val slot = s
            val exists =
                if (isScene) CustomMedia.hasCustomSceneWallpaper(this, slot)
                else CustomMedia.hasCustomClassicWallpaper(this, slot)
            if (!exists) continue
            val slotTitle =
                I18n.resourceString(
                    this@subMenuCustomWallpaper,
                    R.string.text_custom_wallpaper_1e4315,
                ) + slot
            val isSelected =
                if (isScene) Scenes.isSceneEnabled(this, Scenes.customSlotToId(slot))
                else (activeSlot == slot)
            choiceRow(
                slotTitle,
                if (isScene)
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_tap_to_toggle_in_scene_rotation_long_pre,
                    )
                else
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_tap_to_set_as_active_wallpaper,
                    ),
                isSelected,
                {
                    CustomMedia.setActiveCustomSlot(this, scope, slot)
                    if (isScene) {
                        val cid = Scenes.customSlotToId(slot)
                        Scenes.enableCustomScene(this, slot, !Scenes.isSceneEnabled(this, cid))
                    }
                    rebuildMainRows()
                },
            )
            row(
                "   ↻  " +
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_replace_wallpaper,
                    ) +
                    slot,
                {
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_choose_image_d3f17f,
                    )
                },
                {
                    val wb = CustomMedia.getPreferredWallpaperBounds(this)
                    CustomMedia.showImageFilePicker(
                        this,
                        slotTitle,
                        false,
                        wb[0],
                        wb[1],
                        I18n.resourceString(
                            this@subMenuCustomWallpaper,
                            R.string.text_remove_this_wallpaper,
                        ),
                        {
                            CustomMedia.removeCustomWallpaperSlot(this, scope, slot)
                            rebuildMainRows()
                        },
                        { bmp ->
                            if (isScene) {
                                CustomMedia.setCustomSceneWallpaper(this, slot, bmp)
                            } else {
                                CustomMedia.setCustomClassicWallpaper(this, slot, bmp)
                            }
                            CustomMedia.setActiveCustomSlot(this, scope, slot)
                            rebuildMainRows()
                        },
                    )
                },
            )
            if (isScene) {
                val hasFg = CustomMedia.hasCustomSceneForeground(this, slot)
                row(
                    "   ✦  " +
                        I18n.resourceString(
                            this@subMenuCustomWallpaper,
                            R.string.text_depth_effect_foreground_png,
                        ) +
                        slot,
                    {
                        if (hasFg)
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_set_png_cutout,
                            )
                        else
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_none_choose_png,
                            )
                    },
                    {
                        CustomMedia.showImageFilePicker(
                            this,
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_select_transparent_png_foreground,
                            ) + " (#" + slot + ")",
                            false,
                            1920,
                            1080,
                            if (hasFg)
                                I18n.resourceString(
                                    this@subMenuCustomWallpaper,
                                    R.string.text_remove_foreground_cutout,
                                )
                            else null,
                            if (hasFg)
                                Runnable {
                                    CustomMedia.clearCustomSceneForeground(this, slot)
                                    rebuildMainRows()
                                    showStatusMsg(
                                        I18n.resourceString(
                                            this@subMenuCustomWallpaper,
                                            R.string.text_depth_effect_foreground_removed,
                                        )
                                    )
                                }
                            else null,
                            { bmp ->
                                CustomMedia.setCustomSceneForeground(this, slot, bmp)
                                CustomMedia.setActiveCustomSlot(this, scope, slot)
                                rebuildMainRows()
                                showStatusMsg(
                                    I18n.resourceString(
                                        this@subMenuCustomWallpaper,
                                        R.string.text_depth_effect_foreground_updated,
                                    )
                                )
                            },
                        )
                    },
                )
            }
            row(
                "   🗑  " +
                    I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_remove_wallpaper) +
                    slot,
                { "" },
                {
                    CustomMedia.removeCustomWallpaperSlot(this, scope, slot)
                    rebuildMainRows()
                },
            )
        }
    } else if (subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE) {
        section(I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_shuffle_folder_86fcb0))
        row(
            I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_auto_change_interval),
            { Scenes.getStayIntervalLabel(this) },
            {
                Scenes.cycleStaySeconds(this)
                refreshAll()
            },
        )
        row(
            "📁  " +
                I18n.resourceString(
                    this@subMenuCustomWallpaper,
                    R.string.text_select_wallpaper_folder_9bea6b,
                ),
            { CustomMedia.getWallpaperShuffleFolderSummary(this, scope) },
            {
                CustomMedia.showFolderPicker(
                    this,
                    scope,
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_select_wallpaper_folder_0c14ac,
                    ),
                    { folder -> rebuildMainRows() },
                )
            },
        )

        val folderPath = CustomMedia.getWallpaperShuffleFolder(this, scope)
        if (!folderPath.isEmpty()) {
            val dir = java.io.File(folderPath)
            val files = CustomMedia.listFolderImages(dir)
            if (!files.isEmpty()) {
                section(
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_wallpapers_in_folder_tap_to_enable_disab,
                    )
                )
                for (imgFile in files) {
                    val abs = imgFile!!.getAbsolutePath()
                    val enabled = !CustomMedia.isFolderImageDisabled(this, scope, abs)
                    choiceRow(
                        "🖼️  " + imgFile.getName(),
                        if (enabled)
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_enabled_in_shuffle,
                            )
                        else
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_disabled_ae652f,
                            ),
                        enabled,
                        {
                            val nowDisabled =
                                !CustomMedia.isFolderImageDisabled(this, scope, abs)
                            CustomMedia.setFolderImageDisabled(this, scope, abs, nowDisabled)
                            rebuildMainRows()
                        },
                    )
                }
            }
        }
    } else if (subMode == CustomMedia.CUSTOM_MODE_REDDIT) {
        section(
            I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_reddit_wallpaper_options)
        )
        row(
            I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_auto_change_interval),
            { CustomMedia.getRedditIntervalLabel(this, scope) },
            {
                CustomMedia.cycleRedditIntervalMinutes(this, scope)
                refreshAll()
            },
        )
        row(
            "⏭  " + I18n.resourceString(this, R.string.text_next_wallpaper_f38b4f),
            { I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_skip_now) },
            {
                showStatusMsg(
                    I18n.resourceString(
                        this@subMenuCustomWallpaper,
                        R.string.text_fetching_next_reddit_wallpaper,
                    )
                )
                CustomMedia.fetchNextRedditWallpaperAsync(
                    this,
                    scope,
                    {
                        showStatusMsg(
                            I18n.resourceString(
                                this@subMenuCustomWallpaper,
                                R.string.text_reddit_wallpaper_updated,
                            )
                        )
                    },
                )
            },
        )
        row(
            "＋  " +
                I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_add_custom_subreddit),
            { "r/…" },
            { promptAddCustomSubredditDialog(scope) },
        )

        section(
            I18n.resourceString(
                this@subMenuCustomWallpaper,
                R.string.text_subreddits_select_single_or_multiple,
            )
        )
        val activeSubs = CustomMedia.getRedditSubreddits(this, scope)
        val allSubs = CustomMedia.getAllKnownRedditSubreddits(this, scope)
        for (sub in allSubs) {
            var on = false
            for (a in activeSubs) {
                if (a!!.equals(sub!!, ignoreCase = true)) {
                    on = true
                    break
                }
            }
            choiceRow(
                "r/" + sub!!,
                if (on) I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_selected)
                else I18n.resourceString(this@subMenuCustomWallpaper, R.string.text_tap_to_include),
                on,
                {
                    CustomMedia.toggleRedditSubreddit(this, scope, sub)
                    CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
                    rebuildMainRows()
                },
            )
        }
    }
}

internal fun SettingsActivity.promptAddCustomSubredditDialog(scope: String?) {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint("e.g. WallpaperDump, ImaginaryLandscapes")
    val dlg =
        dialog(I18n.resourceString(this@promptAddCustomSubredditDialog, R.string.text_add_subreddit))!!
            .setView(`in`)!!
            .setPositiveButton(
                I18n.resourceString(this@promptAddCustomSubredditDialog, R.string.text_add),
                { d, w ->
                    val sub = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (!sub.isEmpty()) {
                        CustomMedia.addCustomRedditSubreddit(this, scope, sub)
                        CustomMedia.fetchNextRedditWallpaperAsync(this, scope, null)
                        rebuildMainRows()
                    }
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@promptAddCustomSubredditDialog, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SettingsActivity.subMenuAmbientThemes() {
    screen!!.heading =
        I18n.resourceString(this@subMenuAmbientThemes, R.string.text_ambient_colour_themes_930057)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuAmbientThemes, R.string.text_ambient_themes))
    val cur =
        Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
    for (i in MainActivity.WALL_KEYS.indices) {
        val key = MainActivity.WALL_KEYS[i]
        val name = MainActivity.wallName(this, i)
        choiceRow(
            name,
            null,
            key == cur,
            {
                Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", key)!!.apply()
                rebuildMainRows()
            },
        )
    }
}

internal fun SettingsActivity.subMenuWeatherSource() {
    screen!!.heading = I18n.resourceString(this@subMenuWeatherSource, R.string.text_weather_source)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuWeatherSource, R.string.text_forecast_provider))
    val cur = Weather.source(this)
    val keys = Weather.SOURCES
    val names =
        arrayOf<String?>(
            "Open-Meteo",
            "MET Norway (Yr)",
            "wttr.in  (" +
                I18n.resourceString(this@subMenuWeatherSource, R.string.text_3_days) +
                ")",
        )
    for (i in keys.indices) {
        val k = keys[i]
        val n = names[i]
        choiceRow(
            n,
            null,
            k == cur,
            {
                Weather.prefs(this)!!.edit()!!.putString(Weather.K_SOURCE, k)!!.apply()
                Weather.changed(this)
                rebuildMainRows()
            },
        )
    }
}

internal fun SettingsActivity.subMenuTopShelf() {
    screen!!.heading =
        I18n.resourceString(this@subMenuTopShelf, R.string.text_classic_top_shelf)
    backSubMenuRow()
    section(I18n.resourceString(this@subMenuTopShelf, R.string.text_top_shelf_content))
    val cur = Suggestions.shelf(this)
    val opts =
        arrayOf<Array<String?>?>(
            arrayOf<String?>(
                Suggestions.SHELF_BOTH,
                I18n.resourceString(this@subMenuTopShelf, R.string.text_recommendations_news),
            ),
            arrayOf<String?>(
                Suggestions.SHELF_RECS,
                I18n.resourceString(this@subMenuTopShelf, R.string.text_recommendations),
            ),
            arrayOf<String?>(
                Suggestions.SHELF_NEWS,
                I18n.resourceString(this@subMenuTopShelf, R.string.text_news),
            ),
            arrayOf<String?>(
                Suggestions.SHELF_NONE,
                I18n.resourceString(this@subMenuTopShelf, R.string.status_off),
            ),
        )
    for (pair in opts) {
        val k = pair!![0]
        val n = pair[1]
        choiceRow(
            n,
            null,
            k == cur,
            {
                Suggestions.setShelf(this, k)
                rebuildMainRows()
            },
        )
    }
}
