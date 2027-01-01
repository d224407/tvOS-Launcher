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
import com.techgenius.tvoslauncher.SettingsActivity.Companion.ROOT
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SCENE_THUMB_CACHE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.THUMB_EXEC
import com.techgenius.tvoslauncher.SettingsActivity.HiddenAppItem
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.openInputs
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.media.NuvioCloud
import com.techgenius.tvoslauncher.media.Store
import com.techgenius.tvoslauncher.media.StremioCloud
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.media.WatchCloud
import com.techgenius.tvoslauncher.present.PresentationActivity
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.setup.chev
import com.techgenius.tvoslauncher.setup.list
import com.techgenius.tvoslauncher.setup.next
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.setup.u
import com.techgenius.tvoslauncher.setup.weather
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getNextShuffledFolderBitmap
import com.techgenius.tvoslauncher.wallpaper.getWallpaperShuffleFolderSummary
import com.techgenius.tvoslauncher.wallpaper.hasWallpaperShuffleFolder
import com.techgenius.tvoslauncher.wallpaper.showFolderPicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

internal fun SettingsActivity.pageApps() {
    if (showingHiddenApps) {
        pageHiddenApps()
        return
    }
    row(
        I18n.resourceString(this@pageApps, R.string.text_hidden_apps),
        {
            val hidden =
                Profiles.homePrefs(this)!!.getStringSet(
                    MainActivity.PREF_HIDDEN,
                    emptySet<String?>(),
                )
            val count = if (hidden != null) hidden.size else 0
            (if (count > 0) count.toString() + "  " else "") + chev()
        },
        {
            showingHiddenApps = true
            rebuildMainRows()
            focusFirstRow()
        },
    )
    row(
        I18n.resourceString(this@pageApps, R.string.applock_title),
        {
            if (!PinLock.isAppLockPinSet(this)) {
                return@row I18n.resourceString(
                    this@pageApps,
                    R.string.applock_status_not_set,
                ) + "  " + chev()
            }
            val count = PinLock.getLockedApps(this).size
            ((if (count > 0)
                I18n.resourceString(
                    this@pageApps,
                    R.string.applock_status_count,
                    (count).toString(),
                )
            else I18n.resourceString(this@pageApps, R.string.applock_status_no_apps)) +
                "  " +
                chev())
        },
        {
            if (!PinLock.isAppLockPinSet(this)) {
                PinLock.promptSetPin(
                    this,
                    I18n.resourceString(this@pageApps, R.string.applock_title),
                    { pin ->
                        PinLock.setAppLockPin(this, pin)
                        showStatusMsg(
                            I18n.resourceString(
                                this@pageApps,
                                R.string.applock_pin_saved,
                            )
                        )
                        openSubMenu("applock_mgr")
                    },
                )
            } else {
                PinLock.promptVerifyPin(
                    this,
                    I18n.resourceString(this@pageApps, R.string.applock_title),
                    I18n.resourceString(this@pageApps, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyAppLockPin(this, pin) },
                    { openSubMenu("applock_mgr") },
                )
            }
        },
    )
    row(
        I18n.resourceString(this@pageApps, R.string.text_reset_app_order_unhide_all),
        { "" },
        {
            Profiles.homePrefs(this)!!.edit()!!.remove(MainActivity.PREF_ORDER)!!.remove(
                    MainActivity.PREF_OTHER
                )!!
                .remove(MainActivity.PREF_HIDDEN)!!
                .apply()
            showStatusMsg(
                I18n.resourceString(
                    this@pageApps,
                    R.string.text_app_layout_reset_to_default,
                )
            )
        },
    )
    row(
        I18n.resourceString(
            this@pageApps,
            R.string.text_show_continue_watching_on_home,
        ),
        {
            if (Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true))
                I18n.resourceString(this@pageApps, R.string.status_on)
            else I18n.resourceString(this@pageApps, R.string.status_off)
        },
        {
            val on = !Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
            Profiles.homePrefs(this)!!.edit()!!.putBoolean("cw_enabled", on)!!.apply()
        },
    )
    row(
        I18n.resourceString(this@pageApps, R.string.text_home_screen_weather_shortcut),
        {
            if (SceneHome.isWeatherShortcutEnabled(this))
                I18n.resourceString(this@pageApps, R.string.status_on)
            else I18n.resourceString(this@pageApps, R.string.status_off)
        },
        {
            val next = !SceneHome.isWeatherShortcutEnabled(this)
            SceneHome.setWeatherShortcutEnabled(this, next)
            refreshAll()
        },
    )
    row(
        I18n.resourceString(this@pageApps, R.string.text_home_screen_search_shortcut),
        {
            if (SceneHome.isSearchShortcutEnabled(this))
                I18n.resourceString(this@pageApps, R.string.status_on)
            else I18n.resourceString(this@pageApps, R.string.status_off)
        },
        {
            val next = !SceneHome.isSearchShortcutEnabled(this)
            SceneHome.setSearchShortcutEnabled(this, next)
            refreshAll()
        },
    )
    twoLineRow(
        I18n.resourceString(this@pageApps, R.string.settings_searchable_apps_title),
        { I18n.resourceString(this@pageApps, R.string.settings_searchable_apps_sub) },
        { openSubMenu("search_apps") },
    )
    row(
        I18n.resourceString(
            this@pageApps,
            R.string.text_clear_continue_watching_history,
        ),
        { "" },
        {
            Store.clear(this)
            showStatusMsg(
                I18n.resourceString(
                    this@pageApps,
                    R.string.text_continue_watching_cleared,
                )
            )
        },
    )
    row(
        I18n.resourceString(
            this@pageApps,
            R.string.text_manage_system_apps_in_tv_settings,
        ),
        { chev() },
        { Suggestions.start(this, Intent(Settings.ACTION_APPLICATION_SETTINGS)) },
    )
    infoNote(
        I18n.resourceString(
            this@pageApps,
            R.string.text_tip_hold_ok_on_any_app_on_the_home_scree,
        )
    )

    // One section per streaming app with a continue-watching popup on its dock tile.
    for (cloud in arrayOf<WatchCloud?>(NuvioCloud(this), StremioCloud(this))) {
        section(cloud!!.name()!!.uppercase(java.util.Locale.ROOT))
        row(
            I18n.resourceString(this@pageApps, R.string.text_continue_watching_on_dock),
            {
                if (cloud.popupEnabled())
                    I18n.resourceString(this@pageApps, R.string.status_on)
                else I18n.resourceString(this@pageApps, R.string.status_off)
            },
            {
                cloud.setPopupEnabled(!cloud.popupEnabled())
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@pageApps, R.string.text_account),
            {
                if (cloud.isSignedIn())
                    I18n.resourceString(this@pageApps, R.string.text_signed_in_sign_out)
                else I18n.resourceString(this@pageApps, R.string.text_not_signed_in)
            },
            { confirmWatchSignOut(cloud) },
        )
        if (cloud is NuvioCloud) {
            row(
                I18n.resourceString(this@pageApps, R.string.text_apps_using_nuvio),
                {
                    val n = NuvioCloud.linkedApps(this).size
                    (if (n > 0) "+" + n + "  " else "") + "›"
                },
                { openSubMenu("nuvio_apps") },
            )
        }
    }
}

internal fun SettingsActivity.listHiddenAppItems(): List<HiddenAppItem?>? {
    val out = ArrayList<HiddenAppItem?>()
    try {
        val hidden =
            Profiles.homePrefs(this)!!.getStringSet(
                MainActivity.PREF_HIDDEN,
                emptySet<String?>(),
            )
        if (hidden == null || hidden.isEmpty()) return out
        val pm = getPackageManager()
        val seenPkgs = HashSet<String?>()
        collectHiddenResolved(
            pm!!,
            Intent.CATEGORY_LEANBACK_LAUNCHER,
            hidden,
            seenPkgs,
            true,
            out,
        )
        collectHiddenResolved(pm, Intent.CATEGORY_LAUNCHER, hidden, seenPkgs, false, out)
        if (hidden.contains(MainActivity.INPUTS_KEY)) {
            val it = HiddenAppItem()
            it.key = MainActivity.INPUTS_KEY
            it.pkg = getPackageName()
            it.label =
                MainActivity.getCustomAppName(
                    this,
                    it.key,
                    null,
                    I18n.resourceString(this@listHiddenAppItems, R.string.text_inputs),
                )
            it.icon = BitmapDrawable(getResources(), Glyphs.get("input", u(22f), Color.WHITE))
            out.add(it)
        }
        if (hidden.contains(MainActivity.PRESENT_KEY)) {
            val it = HiddenAppItem()
            it.key = MainActivity.PRESENT_KEY
            it.pkg = getPackageName()
            it.label =
                MainActivity.getCustomAppName(
                    this,
                    it.key,
                    null,
                    I18n.resourceString(this@listHiddenAppItems, R.string.text_presentation),
                )
            it.icon = BitmapDrawable(getResources(), Glyphs.get("present", u(22f), Color.WHITE))
            it.launch =
                Intent(
                        this,
                        com.techgenius.tvoslauncher.present.PresentationActivity::class.java,
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            out.add(it)
        }
        Collections.sort<HiddenAppItem?>(
            out,
            { a, b -> a!!.label!!.compareTo(b!!.label!!, ignoreCase = true) },
        )
    } catch (ignored: Throwable) {}

    return out
}

internal fun SettingsActivity.pageHiddenApps() {
    screen!!.heading = I18n.resourceString(this@pageHiddenApps, R.string.text_hidden_apps)
    val hiddenList = listHiddenAppItems()
    if (hiddenList!!.isEmpty()) {
        row(
            (if (I18n.isRtl(this)) "\u2192  " else "\u2190  ") +
                I18n.resourceString(this@pageHiddenApps, R.string.text_back_to_apps),
            { "" },
            {
                showingHiddenApps = false
                rebuildMainRows()
                focusFirstRow()
            },
        )
        infoNote(
            I18n.resourceString(
                this@pageHiddenApps,
                R.string.text_no_hidden_apps_hold_ok_on_any_app_on_the,
            )
        )
        return
    }
    for (i in hiddenList.indices) {
        val item = hiddenList.get(i)
        hiddenAppRow(item!!)
    }
    infoNote(
        I18n.resourceString(this@pageHiddenApps, R.string.text_ok_to_open_hold_ok_to_restore)
    )
}

internal fun SettingsActivity.hiddenAppRow(item: HiddenAppItem) {
    val r =
        PreviewItem(
            this,
            item.label!!,
            item.icon,
            I18n.resourceString(this, R.string.text_open_4f0000),
        )
    bindPreviewFocus(r, false)
    r.setOnClickListener({ view ->
        if (MainActivity.INPUTS_KEY == item.key) {
            ControlPanelOverlay.openInputs(this, null)
            return@setOnClickListener
        }
        if (item.launch != null && Suggestions.start(this, item.launch!!)) {
            overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
            return@setOnClickListener
        }
        if (item.pkg != null) {
            var launch = getPackageManager().getLeanbackLaunchIntentForPackage(item.pkg!!)
            if (launch == null)
                launch = getPackageManager().getLaunchIntentForPackage(item.pkg!!)
            if (launch != null && Suggestions.start(this, launch)) {
                overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
            }
        }
    })

    r.setOnLongClickListener({ view ->
        val hidden =
            HashSet<String?>(
                Profiles.homePrefs(this)!!.getStringSet(
                    MainActivity.PREF_HIDDEN,
                    emptySet<String?>(),
                )!!
            )
        val other =
            HashSet<String?>(
                Profiles.homePrefs(this)!!.getStringSet(
                    MainActivity.PREF_OTHER,
                    emptySet<String?>(),
                )!!
            )
        if (item.key != null) {
            hidden.remove(item.key)
            other.remove(item.key)
        }
        if (item.pkg != null) {
            hidden.remove(item.pkg)
            other.remove(item.pkg)
        }
        Profiles.homePrefs(this)!!.edit()!!.putStringSet(MainActivity.PREF_HIDDEN, hidden)!!
            .putStringSet(MainActivity.PREF_OTHER, other)!!
            .apply()
        rebuildMainRows()
        showStatusMsg(I18n.resourceString(this, R.string.message_app_restored_home, item.label))
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(42f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.pageButtonMapper() {
    section(
        I18n.resourceString(this@pageButtonMapper, R.string.text_accessibility_service_a268b7)
    )
    row(
        I18n.resourceString(
            this@pageButtonMapper,
            R.string.text_button_mapper_accessibility_service,
        ),
        {
            if (ButtonMapper.isServiceEnabled(this))
                I18n.resourceString(
                    this@pageButtonMapper,
                    R.string.text_active_works_in_all_apps,
                )
            else
                I18n.resourceString(
                    this@pageButtonMapper,
                    R.string.text_enable_in_accessibility,
                )
        },
        {
            val acc = Perms.accessibilityScreen(this)
            if (acc != null && Suggestions.start(this, acc)) {
                return@row
            }
            dialog(
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_accessibility_service_bb9182,
                    )
                )!!
                .setMessage(
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_this_tv_does_not_have_a_built_in_accessi,
                    )
                )!!
                .setPositiveButton(
                    I18n.resourceString(this@pageButtonMapper, R.string.text_enable_via_adb),
                    { d, w -> pairOrRepairAdb() },
                )!!
                .setNeutralButton(
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_tv_settings_32ce87,
                    ),
                    { d, w -> Suggestions.start(this, Intent(Settings.ACTION_SETTINGS)) },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this@pageButtonMapper, R.string.text_cancel),
                    null,
                )!!
                .show()
        },
    )
    row(
        I18n.resourceString(
            this@pageButtonMapper,
            R.string.text_fix_home_button_launch_tvos_launcher,
        ),
        {
            if (ButtonMapper.isHomeFixEnabled(this))
                I18n.resourceString(this@pageButtonMapper, R.string.status_on)
            else I18n.resourceString(this@pageButtonMapper, R.string.status_off)
        },
        {
            val next = !ButtonMapper.isHomeFixEnabled(this)
            ButtonMapper.setHomeFixEnabled(this, next)
            refreshAll()
            if (next && !ButtonMapper.isServiceEnabled(this)) {
                showStatusMsg(
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_home_button_fix_enabled_please_also_enab,
                    )
                )
            } else {
                showStatusMsg(
                    if (next)
                        I18n.resourceString(
                            this@pageButtonMapper,
                            R.string.text_home_button_fix_enabled_pressing_home_wi,
                        )
                    else
                        I18n.resourceString(
                            this@pageButtonMapper,
                            R.string.text_home_button_fix_disabled,
                        )
                )
            }
        },
    )
    row(
        I18n.resourceString(this@pageButtonMapper, R.string.text_long_press_volume_button_fix),
        {
            if (ButtonMapper.isVolumeHoldFixEnabled(this))
                I18n.resourceString(this@pageButtonMapper, R.string.status_on)
            else I18n.resourceString(this@pageButtonMapper, R.string.status_off)
        },
        {
            val next = !ButtonMapper.isVolumeHoldFixEnabled(this)
            ButtonMapper.setVolumeHoldFixEnabled(this, next)
            refreshAll()
            showStatusMsg(
                if (next)
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_long_press_volume_fix_enabled_for_tvs_wh,
                    )
                else
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_long_press_volume_fix_disabled_using_nat,
                    )
            )
        },
    )
    row(
        I18n.resourceString(this@pageButtonMapper, R.string.text_volume_button_fix_mode_28c643),
        { ButtonMapper.getVolumeHoldFixModeLabel(this) },
        Runnable({ this.showVolumeFixModeSelectorDialog() }),
    )

    section(I18n.resourceString(this@pageButtonMapper, R.string.text_button_remapping))
    row(
        I18n.resourceString(
            this@pageButtonMapper,
            R.string.text_add_new_button_to_remap_e322f7,
        ),
        { "＋" },
        {
            ButtonMapper.showCaptureAndConfigureDialog(
                this,
                Runnable({ this.rebuildMainRows() }),
            )
        },
    )

    val mappedKeys = ButtonMapper.getMappedKeys(this)
    if (!mappedKeys.isEmpty()) {
        section(
            I18n.resourceString(
                this@pageButtonMapper,
                R.string.text_remapped_buttons_1x_2x_3x_tap,
            )
        )
        for (keyCode in mappedKeys) {
            twoLineRow(
                ButtonMapper.keyLabel(this, keyCode!!),
                { ButtonMapper.keySummaryLabel(this, keyCode) },
                { openButtonKeySubMenu(keyCode) },
            )
        }
        row(
            I18n.resourceString(
                this@pageButtonMapper,
                R.string.text_clear_all_remapped_buttons,
            ),
            { "" },
            {
                ButtonMapper.clearAll(this)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@pageButtonMapper,
                        R.string.text_all_button_mappings_cleared,
                    )
                )
            },
        )
    }

}

internal fun SettingsActivity.resetAllAppDataAndReturnToSetup() {
    try {
        val spDir = java.io.File(getApplicationInfo().dataDir, "shared_prefs")
        if (spDir.exists() && spDir.isDirectory()) {
            val files = spDir.listFiles()
            if (files != null) {
                for (f in files) {
                    val name = f!!.getName()
                    if (name.endsWith(".xml")) {
                        val prefName = name.substring(0, name.length - 4)
                        getSharedPreferences(prefName, android.content.Context.MODE_PRIVATE).edit().clear().commit()
                    }
                }
            }
        }
    } catch (ignored: Throwable) {}

    val knownPrefs =
        arrayOf<String?>(
            "settings",
            "setup",
            "profiles",
            "home",
            "home_default",
            "app_custom_names",
            "button_mapper",
            "control_panel",
            "weather",
            "suggestions",
            "inputs",
            "clicks",
            "media_watch",
            "cleanyourtv_prefs",
            "local_adb",
            "present",
            "custom_media",
            "app_updater",
            "pin_lock",
        )
    for (p in knownPrefs) {
        try {
            getSharedPreferences(p, android.content.Context.MODE_PRIVATE).edit().clear().commit()
        } catch (ignored: Throwable) {}
    }
    try {
        Store.clear(this)
    } catch (ignored: Throwable) {}

    I18n.resetCache()
    val setup =
        Intent(this, SetupActivity::class.java)
            .putExtra("step", 0)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    startActivity(setup)
    finish()
}

internal fun SettingsActivity.pickFolderForClassicShuffle() {
    CustomMedia.showFolderPicker(
        this,
        CustomMedia.SCOPE_CLASSIC,
        I18n.resourceString(
            this@pickFolderForClassicShuffle,
            R.string.text_choose_background_folder_to_shuffle,
        ),
        { dir ->
            SCENE_THUMB_CACHE.remove("folder_classic")
            Profiles.homePrefs(this)!!.edit()!!.putString(
                    "wallpaper",
                    MainActivity.FOLDER_SHUFFLE_WALL_KEY,
                )!!
                .apply()
            rebuildMainRows()
            val name = dir!!.getName()
            showStatusMsg(
                I18n.resourceString(
                    this,
                    if (name.isEmpty()) R.string.folder_shuffle_enabled_empty
                    else R.string.folder_shuffle_enabled,
                    name,
                )
            )
        },
    )
}

internal fun SettingsActivity.folderShuffleClassicRow(checked: Boolean) {
    val hasFolder = CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_CLASSIC)
    val baseTitle = I18n.resourceString(this@folderShuffleClassicRow, R.string.text_folder_shuffle)

    val r = PreviewItem(this, baseTitle, null, null)
    val tw = u(46f)
    val th = u(26f)
    if (hasFolder) {
        bindCustomThumbAsync(
            r,
            "folder_classic",
            tw * 2,
            th * 2,
            {
                CustomMedia.getNextShuffledFolderBitmap(
                    this,
                    CustomMedia.SCOPE_CLASSIC,
                    tw * 2,
                    th * 2,
                    false,
                )
            },
        )
    } else {
        r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
    }
    if (hasFolder) {
        THUMB_EXEC.execute({
            val summary =
                CustomMedia.getWallpaperShuffleFolderSummary(this, CustomMedia.SCOPE_CLASSIC)
            if (!summary!!.isEmpty()) {
                runOnUiThread({ if (!isFinishing()) r.caption = baseTitle + "  ·  " + summary })
            }
        })
    }

    r.showSelection(checked, false)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasWallpaperShuffleFolder(this, CustomMedia.SCOPE_CLASSIC)) {
            pickFolderForClassicShuffle()
            return@setOnClickListener
        }
        if (!checked) {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@folderShuffleClassicRow,
                        R.string.text_use_folder_shuffle_background,
                    ),
                    I18n.resourceString(
                        this@folderShuffleClassicRow,
                        R.string.text_choose_folder_768e16,
                    ),
                )
            GlassChoices(
                    this,
                    I18n.resourceString(this@folderShuffleClassicRow, R.string.text_folder_shuffle),
                )
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            Profiles.homePrefs(this)!!.edit()!!.putString(
                                    "wallpaper",
                                    MainActivity.FOLDER_SHUFFLE_WALL_KEY,
                                )!!
                                .apply()
                            rebuildMainRows()
                        } else {
                            pickFolderForClassicShuffle()
                        }
                    },
                )
                .show()
        } else {
            pickFolderForClassicShuffle()
        }
    })

    r.setOnLongClickListener({ view ->
        pickFolderForClassicShuffle()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}
