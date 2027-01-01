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
import com.techgenius.tvoslauncher.SettingsActivity.Companion.LOOK_SCENES
import com.techgenius.tvoslauncher.SettingsActivity.Companion.SCENE_THUMB_CACHE
import com.techgenius.tvoslauncher.SettingsActivity.Companion.sCachedBackdropKey
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.isEnabled
import com.techgenius.tvoslauncher.home.refreshAll
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.byId
import com.techgenius.tvoslauncher.scene.classicClockPosLabel
import com.techgenius.tvoslauncher.scene.clockStyleLabel
import com.techgenius.tvoslauncher.scene.customClockPosLabel
import com.techgenius.tvoslauncher.scene.customId
import com.techgenius.tvoslauncher.scene.cycleClassicClockPos
import com.techgenius.tvoslauncher.scene.cycleClockStyle
import com.techgenius.tvoslauncher.scene.cycleCustomClockPos
import com.techgenius.tvoslauncher.scene.cycleDefaultClockPos
import com.techgenius.tvoslauncher.scene.cycleDockRows
import com.techgenius.tvoslauncher.scene.cycleStaySeconds
import com.techgenius.tvoslauncher.scene.defaultClockPosLabel
import com.techgenius.tvoslauncher.scene.dockRowsLabel
import com.techgenius.tvoslauncher.scene.dockScaleLabel
import com.techgenius.tvoslauncher.scene.enableCustomScene
import com.techgenius.tvoslauncher.scene.enableFolderShuffleScene
import com.techgenius.tvoslauncher.scene.getSceneOrder
import com.techgenius.tvoslauncher.scene.getStayIntervalLabel
import com.techgenius.tvoslauncher.scene.isAnyCustomSceneEnabled
import com.techgenius.tvoslauncher.scene.isClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.isClassicCompactDockEnabled
import com.techgenius.tvoslauncher.scene.isClock24h
import com.techgenius.tvoslauncher.scene.isCustomId
import com.techgenius.tvoslauncher.scene.isDockNamesShown
import com.techgenius.tvoslauncher.scene.isSceneEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.isShowGreetingEnabled
import com.techgenius.tvoslauncher.scene.isSmallClockEnabled
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.scene.setClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.setClassicCompactDockEnabled
import com.techgenius.tvoslauncher.scene.setClock24h
import com.techgenius.tvoslauncher.scene.setDockNamesShown
import com.techgenius.tvoslauncher.scene.setLook
import com.techgenius.tvoslauncher.scene.setShowGreetingEnabled
import com.techgenius.tvoslauncher.scene.setSmallClockEnabled
import com.techgenius.tvoslauncher.scene.toggleScene
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.fetchNextRedditWallpaperAsync
import com.techgenius.tvoslauncher.wallpaper.getCustomSceneWallpaper
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperModeLabel
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.getPreferredWallpaperBounds
import com.techgenius.tvoslauncher.wallpaper.getWallpaperQualityLabel
import com.techgenius.tvoslauncher.wallpaper.isCustomWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.isMaxResolutionWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.setCustomClassicWallpaper
import com.techgenius.tvoslauncher.wallpaper.setCustomSceneWallpaper
import com.techgenius.tvoslauncher.wallpaper.setCustomWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.setMaxResolutionWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.showFolderPicker
import com.techgenius.tvoslauncher.wallpaper.showImageFilePicker
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.HashSet

/**
 * Exact Couch-TV "Look and scenes" layout (matching docs/screens/home-settings.jpg):
 * - DOCK: Dock resize option (-50% to +50%, default 100%)
 * - LOOK: Night scenes vs Classic
 * - SCENES: Night, Golden hour, Waterline, Fog, Rainforest dawn (with 16:9 thumbnails & green
 *   circular checkmarks)
 * - Each scene stays: 20 seconds
 * - Clock: 12 hour / 24 hour
 * - CLASSIC BACKGROUND: Couch-TV photos & ambient themes
 */
internal fun SettingsActivity.pageLookAndScenes() {
    val scenesLook = Scenes.isScenesLook(this)

    section(I18n.resourceString(this@pageLookAndScenes, R.string.text_look))
    choiceRow(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_night_scenes_6b95bc),
        I18n.resourceString(
            this@pageLookAndScenes,
            R.string.text_a_big_glass_clock_scenes_taking_turns,
        ),
        scenesLook,
        {
            Scenes.setLook(this, Scenes.LOOK_SCENES)
            selectSection(LOOK_SCENES, true, 0)
        },
    )
    choiceRow(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_classic),
        I18n.resourceString(
            this@pageLookAndScenes,
            R.string.text_one_photo_and_a_grid_of_app_banners,
        ),
        !scenesLook,
        {
            Scenes.setLook(this, Scenes.LOOK_CLASSIC)
            selectSection(LOOK_SCENES, true, 1)
        },
    )

    section(I18n.resourceString(this@pageLookAndScenes, R.string.text_home_screen_widgets))
    row(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_home_screen_widget_settings),
        {
            (if (HomeDashboard.isEnabled(this))
                I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
            else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)) + "  ›"
        },
        { openSubMenu("home_dashboard") },
    )

    section(I18n.resourceString(this@pageLookAndScenes, R.string.text_dock))
    row(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_dock_size),
        { Scenes.dockScaleLabel(this) },
        { openSubMenu("dock_size") },
    )
    row(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_dock_rows),
        { Scenes.dockRowsLabel(this) },
        {
            Scenes.cycleDockRows(this)
            refreshAll()
        },
    )
    row(
        I18n.resourceString(this@pageLookAndScenes, R.string.text_show_app_names),
        {
            if (Scenes.isDockNamesShown(this))
                I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
            else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
        },
        {
            Scenes.setDockNamesShown(this, !Scenes.isDockNamesShown(this))
            refreshAll()
        },
    )

    if (scenesLook) {
        section(I18n.resourceString(this@pageLookAndScenes, R.string.text_night_scenes_clock))
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_small_clock),
            {
                if (Scenes.isSmallClockEnabled(this))
                    I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
            },
            {
                Scenes.setSmallClockEnabled(this, !Scenes.isSmallClockEnabled(this))
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.settings_show_greeting_line),
            {
                if (Scenes.isShowGreetingEnabled(this))
                    I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
            },
            {
                Scenes.setShowGreetingEnabled(this, !Scenes.isShowGreetingEnabled(this))
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_clock),
            {
                if (Scenes.isClock24h(this))
                    I18n.resourceString(this@pageLookAndScenes, R.string.text_24_hour)
                else I18n.resourceString(this@pageLookAndScenes, R.string.text_12_hour)
            },
            {
                Scenes.setClock24h(this, !Scenes.isClock24h(this))
                refreshAll()
            },
        )
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_clock_font),
            { Scenes.clockStyleLabel(this) },
            {
                Scenes.cycleClockStyle(this)
                refreshAll()
            },
        )
        clockColorRow()
        row(
            I18n.resourceString(
                this@pageLookAndScenes,
                R.string.text_default_wallpaper_clock_alignment,
            ),
            { Scenes.defaultClockPosLabel(this) },
            {
                Scenes.cycleDefaultClockPos(this)
                refreshAll()
            },
        )
        val customSceneOn = CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE)
        if (customSceneOn || Scenes.isAnyCustomSceneEnabled(this)) {
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_custom_wallpaper_clock_alignment,
                ),
                { Scenes.customClockPosLabel(this) },
                {
                    Scenes.cycleCustomClockPos(this)
                    refreshAll()
                },
            )
        }
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_each_scene_stays),
            { Scenes.getStayIntervalLabel(this) },
            {
                Scenes.cycleStaySeconds(this)
                refreshAll()
            },
        )

        section(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_custom_wallpaper_208136)
        )
        row(
            I18n.resourceString(
                this@pageLookAndScenes,
                R.string.text_custom_wallpaper_mode_f2890b,
            ),
            {
                if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE))
                    I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
            },
            {
                val next = !CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE)
                CustomMedia.setCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE, next)
                rebuildMainRows()
            },
        )
        if (customSceneOn) {
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_custom_wallpaper_settings,
                ),
                { CustomMedia.getCustomWallpaperModeLabel(this, CustomMedia.SCOPE_SCENE) },
                { openSubMenu("custom_wall:" + CustomMedia.SCOPE_SCENE) },
            )
        }
        wallpaperQualityRow()
        if (!customSceneOn) {
            section(I18n.resourceString(this@pageLookAndScenes, R.string.text_scenes))
            val order = Scenes.getSceneOrder(this)
            for (i in order.indices) {
                val id = order.get(i)
                if (Scenes.isCustomId(id)) continue
                val sceneIdx = i
                val spec = Scenes.byId(id)
                sceneCheckRow(spec!!, sceneIdx, order)
            }
        }
    } else {
        section(I18n.resourceString(this@pageLookAndScenes, R.string.text_classic_clock_weather))
        row(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_classic_dock_style),
            {
                I18n.resourceString(
                    this@pageLookAndScenes,
                    if (Scenes.isClassicCompactDockEnabled(this))
                        R.string.text_dock_style_compact
                    else R.string.text_dock_style_banners,
                )
            },
            {
                Scenes.setClassicCompactDockEnabled(
                    this,
                    !Scenes.isClassicCompactDockEnabled(this),
                )
                refreshAll()
            },
        )
        val bigClock = Scenes.isClassicBigClockEnabled(this)
        row(
            I18n.resourceString(
                this@pageLookAndScenes,
                R.string.text_big_clock_night_scene_style,
            ),
            {
                if (bigClock) I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
            },
            {
                Scenes.setClassicBigClockEnabled(this, !Scenes.isClassicBigClockEnabled(this))
                rebuildMainRows()
            },
        )
        if (bigClock) {
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.settings_show_greeting_line,
                ),
                {
                    if (Scenes.isShowGreetingEnabled(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
                },
                {
                    Scenes.setShowGreetingEnabled(this, !Scenes.isShowGreetingEnabled(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@pageLookAndScenes, R.string.text_clock_alignment),
                { Scenes.classicClockPosLabel(this) },
                {
                    Scenes.cycleClassicClockPos(this)
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@pageLookAndScenes, R.string.text_clock),
                {
                    if (Scenes.isClock24h(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.text_24_hour)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.text_12_hour)
                },
                {
                    Scenes.setClock24h(this, !Scenes.isClock24h(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(this@pageLookAndScenes, R.string.text_clock_font),
                { Scenes.clockStyleLabel(this) },
                {
                    Scenes.cycleClockStyle(this)
                    refreshAll()
                },
            )
            clockColorRow()
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_top_right_weather_shortcut,
                ),
                {
                    if (SceneHome.isWeatherShortcutEnabled(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
                },
                {
                    SceneHome.setWeatherShortcutEnabled(
                        this,
                        !SceneHome.isWeatherShortcutEnabled(this),
                    )
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_top_right_search_shortcut,
                ),
                {
                    if (SceneHome.isSearchShortcutEnabled(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
                },
                {
                    SceneHome.setSearchShortcutEnabled(
                        this,
                        !SceneHome.isSearchShortcutEnabled(this),
                    )
                    refreshAll()
                },
            )
        } else {
            row(
                I18n.resourceString(this@pageLookAndScenes, R.string.text_clock),
                {
                    if (Scenes.isClock24h(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.text_24_hour)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.text_12_hour)
                },
                {
                    Scenes.setClock24h(this, !Scenes.isClock24h(this))
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_home_screen_weather_shortcut,
                ),
                {
                    if (SceneHome.isWeatherShortcutEnabled(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
                },
                {
                    SceneHome.setWeatherShortcutEnabled(
                        this,
                        !SceneHome.isWeatherShortcutEnabled(this),
                    )
                    refreshAll()
                },
            )
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_home_screen_search_shortcut,
                ),
                {
                    if (SceneHome.isSearchShortcutEnabled(this))
                        I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                    else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
                },
                {
                    SceneHome.setSearchShortcutEnabled(
                        this,
                        !SceneHome.isSearchShortcutEnabled(this),
                    )
                    refreshAll()
                },
            )
        }

        section(
            I18n.resourceString(this@pageLookAndScenes, R.string.text_custom_wallpaper_208136)
        )
        val customClassicOn =
            CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)
        row(
            I18n.resourceString(
                this@pageLookAndScenes,
                R.string.text_custom_wallpaper_mode_f2890b,
            ),
            {
                if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC))
                    I18n.resourceString(this@pageLookAndScenes, R.string.status_on)
                else I18n.resourceString(this@pageLookAndScenes, R.string.status_off)
            },
            {
                val next =
                    !CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)
                CustomMedia.setCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC, next)
                rebuildMainRows()
            },
        )
        if (customClassicOn) {
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_custom_wallpaper_settings,
                ),
                { CustomMedia.getCustomWallpaperModeLabel(this, CustomMedia.SCOPE_CLASSIC) },
                { openSubMenu("custom_wall:" + CustomMedia.SCOPE_CLASSIC) },
            )
        }
        wallpaperQualityRow()
        if (!customClassicOn) {
            section(
                I18n.resourceString(this@pageLookAndScenes, R.string.text_classic_background)
            )
            val curWall =
                Profiles.homePrefs(this)!!.getString(
                    "wallpaper",
                    "photo:tessellated-pavement.jpg",
                )
            for (i in Scenes.CLASSIC_PHOTOS.indices) {
                val photoFile = Scenes.CLASSIC_PHOTOS[i]!!.id
                val wallKey = "photo:" + photoFile!!
                val label = Scenes.CLASSIC_PHOTOS[i]!!.title(this)
                classicPhotoRow(
                    label,
                    "backgrounds/" + photoFile,
                    wallKey == curWall,
                    {
                        Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", wallKey)!!
                            .apply()
                        rebuildMainRows()
                    },
                )
            }
            row(
                I18n.resourceString(
                    this@pageLookAndScenes,
                    R.string.text_ambient_colour_themes_028289,
                ),
                {
                    val k =
                        Profiles.homePrefs(this)!!.getString(
                            "wallpaper",
                            "photo:tessellated-pavement.jpg",
                        )
                    val idx = Arrays.asList<String?>(*MainActivity.WALL_KEYS).indexOf(k)
                    MainActivity.wallName(this, Math.max(0, idx))
                },
                { openSubMenu("ambient_themes") },
            )
        }
    }
}

internal fun SettingsActivity.wallpaperQualityRow() {
    row(
        I18n.resourceString(this@wallpaperQualityRow, R.string.text_wallpaper_quality),
        { CustomMedia.getWallpaperQualityLabel(this) },
        {
            val next = !CustomMedia.isMaxResolutionWallpaperEnabled(this)
            CustomMedia.setMaxResolutionWallpaperEnabled(this, next)
            SCENE_THUMB_CACHE.clear()
            sCachedBackdropKey = null
            if (next) {
                if (
                    (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_SCENE) &&
                        CustomMedia.getCustomWallpaperSubMode(this, CustomMedia.SCOPE_SCENE) ==
                            CustomMedia.CUSTOM_MODE_REDDIT)
                ) {
                    CustomMedia.fetchNextRedditWallpaperAsync(
                        this,
                        CustomMedia.SCOPE_SCENE,
                        null,
                    )
                }
                if (
                    (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC) &&
                        CustomMedia.getCustomWallpaperSubMode(
                            this,
                            CustomMedia.SCOPE_CLASSIC,
                        ) == CustomMedia.CUSTOM_MODE_REDDIT)
                ) {
                    CustomMedia.fetchNextRedditWallpaperAsync(
                        this,
                        CustomMedia.SCOPE_CLASSIC,
                        null,
                    )
                }
            }
            refreshAll()
        },
    )
}

// ================================================================ Row Builders (.shead, .srow)

internal fun SettingsActivity.getSceneThumb(assetPath: String?, reqW: Int, reqH: Int): Bitmap? {
    val key = assetPath + ":" + reqW + "x" + reqH
    val cached = SCENE_THUMB_CACHE.get(key)
    if (cached != null && !cached.isRecycled()) return cached
    val raw = Scenes.loadAssetBitmap(this, assetPath, reqW, reqH)
    if (raw != null) {
        val scaled = Bitmap.createScaledBitmap(raw, reqW, reqH, true)
        if (scaled != raw) raw.recycle()
        SCENE_THUMB_CACHE.put(key, scaled)
        return scaled
    }
    return null
}

/**
 * Scene row (.srow.k-check in couch-tv): 16:9 rounded thumbnail (.sthumb) + scene name + green
 * circular check badge (.sbox.on). Long-pressing OK lifts the row in-place so Up/Down reorders
 * scenes directly.
 */
internal fun SettingsActivity.sceneCheckRow(spec: Scenes.Spec, sceneIdx: Int, order: List<String?>?) {
    val r = PreviewItem(this, spec.title(this)!!, null, null)
    r.setTag("scene:" + spec.id!!)
    val tw = u(46f)
    val th = u(26f)
    bindAssetThumbAsync(r, spec.bgAsset, tw * 2, th * 2)
    val updateCheck = Runnable {
        r.showSelection(Scenes.isSceneEnabled(this, spec.id), spec.id == liftedSceneId)
    }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, true)

    r.setOnClickListener({ view ->
        if (liftedSceneId != null) {
            liftedSceneId = null
            updateHintText(true)
            refreshAll()
            view!!.animate()!!.scaleX(1f).scaleY(1f).translationX(0f).setDuration(150).start()
            return@setOnClickListener
        }
        if (!Scenes.toggleScene(this, spec.id)) {
            showStatusMsg(
                I18n.resourceString(
                    this@sceneCheckRow,
                    R.string.text_one_scene_has_to_stay_on,
                )
            )
        } else {
            showStatusMsg(null)
        }
        refreshAll()
    })

    r.setOnLongClickListener({ view ->
        if (liftedSceneId != null) {
            liftedSceneId = null
        } else {
            liftedSceneId = spec.id
        }
        updateHintText(true)
        updateCheck.run()
        val nowLifted = spec.id == liftedSceneId
        view!!
            .animate()!!
            .scaleX(if (nowLifted) 1.04f else 1f)
            .scaleY(if (nowLifted) 1.04f else 1f)
            .translationX(if (nowLifted) u(6f).toFloat() else 0f)
            .setDuration(160)
            .start()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.customSceneTitle(slot: Int): String? {
    if (slot <= 1) return I18n.resourceString(this@customSceneTitle, R.string.text_custom)
    return Scenes.byId(Scenes.customId(slot))!!.title(this)
}

internal fun SettingsActivity.pickCustomSceneWallpaper(slot: Int) {
    val wb = CustomMedia.getPreferredWallpaperBounds(this)
    CustomMedia.showImageFilePicker(
        this,
        I18n.resourceString(this@pickCustomSceneWallpaper, R.string.text_choose_custom_scene_image) +
            (if (slot > 1) " (" + slot + ")" else ""),
        false,
        wb[0],
        wb[1],
        null,
        null,
        { bmp ->
            if (CustomMedia.setCustomSceneWallpaper(this, slot, bmp)) {
                SCENE_THUMB_CACHE.remove("custom_scene:" + slot)
                sCachedBackdropKey = null
                Scenes.enableCustomScene(this, slot, true)
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@pickCustomSceneWallpaper,
                        R.string.text_custom_scene_wallpaper_updated,
                    )
                )
            } else {
                Toast.makeText(
                        this,
                        I18n.resourceString(
                            this@pickCustomSceneWallpaper,
                            R.string.text_could_not_load_selected_image,
                        ),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        },
    )
}

internal fun SettingsActivity.customSceneRow(slot: Int) {
    val cid = Scenes.customId(slot)
    val labelText = customSceneTitle(slot)

    val r = PreviewItem(this, labelText!!, null, null)
    r.setTag("scene:" + cid)
    val tw = u(46f)
    val th = u(26f)
    if (CustomMedia.hasCustomSceneWallpaper(this, slot)) {
        bindCustomThumbAsync(
            r,
            "custom_scene:" + slot,
            tw * 2,
            th * 2,
            { CustomMedia.getCustomSceneWallpaper(this, slot, tw * 2, th * 2) },
        )
    } else {
        r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
    }
    val updateCheck = Runnable { r.showSelection(Scenes.isSceneEnabled(this, cid), false) }
    updateCheck.run()
    refreshers.add(updateCheck)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasCustomSceneWallpaper(this, slot)) {
            pickCustomSceneWallpaper(slot)
            return@setOnClickListener
        }
        val enabled = Scenes.isSceneEnabled(this, cid)
        if (!enabled) {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@customSceneRow,
                        R.string.text_turn_on_custom_scene,
                    ),
                    I18n.resourceString(
                        this@customSceneRow,
                        R.string.text_choose_image_44c803,
                    ),
                )
            GlassChoices(this, labelText)
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            Scenes.enableCustomScene(this, slot, true)
                            rebuildMainRows()
                        } else {
                            pickCustomSceneWallpaper(slot)
                        }
                    },
                )
                .show()
        } else {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@customSceneRow,
                        R.string.text_choose_image_44c803,
                    ),
                    I18n.resourceString(
                        this@customSceneRow,
                        R.string.text_turn_off_custom_scene,
                    ),
                )
            GlassChoices(this, labelText)
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            pickCustomSceneWallpaper(slot)
                        } else {
                            if (!Scenes.toggleScene(this, cid)) {
                                showStatusMsg(
                                    I18n.resourceString(
                                        this@customSceneRow,
                                        R.string.text_one_scene_has_to_stay_on,
                                    )
                                )
                            } else {
                                rebuildMainRows()
                            }
                        }
                    },
                )
                .show()
        }
    })

    r.setOnLongClickListener({ view ->
        pickCustomSceneWallpaper(slot)
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.pickCustomClassicWallpaper() {
    val wb = CustomMedia.getPreferredWallpaperBounds(this)
    CustomMedia.showImageFilePicker(
        this,
        I18n.resourceString(
            this@pickCustomClassicWallpaper,
            R.string.text_choose_custom_background_image,
        ),
        false,
        wb[0],
        wb[1],
        null,
        null,
        { bmp ->
            if (CustomMedia.setCustomClassicWallpaper(this, bmp)) {
                SCENE_THUMB_CACHE.remove("custom_classic")
                Profiles.homePrefs(this)!!.edit()!!.putString(
                        "wallpaper",
                        MainActivity.CUSTOM_WALL_KEY,
                    )!!
                    .apply()
                rebuildMainRows()
                showStatusMsg(
                    I18n.resourceString(
                        this@pickCustomClassicWallpaper,
                        R.string.text_custom_background_updated,
                    )
                )
            } else {
                Toast.makeText(
                        this,
                        I18n.resourceString(
                            this@pickCustomClassicWallpaper,
                            R.string.text_could_not_load_selected_image,
                        ),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
        },
    )
}

internal fun SettingsActivity.customClassicPhotoRow(checked: Boolean) {
    val r =
        PreviewItem(
            this,
            I18n.resourceString(this@customClassicPhotoRow, R.string.text_custom),
            null,
            null,
        )
    val tw = u(46f)
    val th = u(26f)
    if (CustomMedia.hasCustomClassicWallpaper(this)) {
        bindCustomThumbAsync(
            r,
            "custom_classic",
            tw * 2,
            th * 2,
            {
                val full = CustomMedia.getCustomClassicWallpaper(this)
                if (full == null) return@bindCustomThumbAsync null
                val scaled = Bitmap.createScaledBitmap(full, tw * 2, th * 2, true)
                if (scaled != full) full.recycle()
                scaled
            },
        )
    } else {
        r.artwork = buildPlaceholderThumb(tw * 2, th * 2)
    }
    r.showSelection(checked, false)
    bindPreviewFocus(r, false)

    r.setOnClickListener({ view ->
        if (!CustomMedia.hasCustomClassicWallpaper(this)) {
            pickCustomClassicWallpaper()
            return@setOnClickListener
        }
        if (!checked) {
            val opts =
                arrayOf<String?>(
                    I18n.resourceString(
                        this@customClassicPhotoRow,
                        R.string.text_use_custom_background,
                    ),
                    I18n.resourceString(
                        this@customClassicPhotoRow,
                        R.string.text_choose_image_44c803,
                    ),
                )
            GlassChoices(this, I18n.resourceString(this@customClassicPhotoRow, R.string.text_custom))
                .setItems(
                    opts,
                    { d, which ->
                        if (which == 0) {
                            Profiles.homePrefs(this)!!.edit()!!.putString(
                                    "wallpaper",
                                    MainActivity.CUSTOM_WALL_KEY,
                                )!!
                                .apply()
                            rebuildMainRows()
                        } else {
                            pickCustomClassicWallpaper()
                        }
                    },
                )
                .show()
        } else {
            pickCustomClassicWallpaper()
        }
    })

    r.setOnLongClickListener({ view ->
        pickCustomClassicWallpaper()
        true
    })

    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, u(40f))
    lp.bottomMargin = u(5f)
    list!!.addView(r, lp)
}

internal fun SettingsActivity.pickFolderForSceneShuffle() {
    CustomMedia.showFolderPicker(
        this,
        CustomMedia.SCOPE_SCENE,
        I18n.resourceString(
            this@pickFolderForSceneShuffle,
            R.string.text_choose_wallpaper_folder_to_shuffle,
        ),
        { dir ->
            SCENE_THUMB_CACHE.remove("folder_scene")
            Scenes.enableFolderShuffleScene(this, true)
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
