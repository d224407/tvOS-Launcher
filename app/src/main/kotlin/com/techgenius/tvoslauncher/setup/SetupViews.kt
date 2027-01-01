package com.techgenius.tvoslauncher.setup

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.SetupActivity.Companion.K_DONE
import com.techgenius.tvoslauncher.SetupActivity.Step
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.hasWriteSecureSettings
import com.techgenius.tvoslauncher.adb.repairPermissionsViaSecureSettings
import com.techgenius.tvoslauncher.clean.CleanYourTv
import com.techgenius.tvoslauncher.clean.getSystemLaunchersSummary
import com.techgenius.tvoslauncher.clean.prefs
import com.techgenius.tvoslauncher.clean.showDisableSystemLaunchersDialog
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.dashboard.setPrayerLocationAuto
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.PresentIcon
import com.techgenius.tvoslauncher.present.Presenter
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isSceneEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.setClock24h
import com.techgenius.tvoslauncher.scene.setLook
import com.techgenius.tvoslauncher.scene.toggleScene
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.settings.PreferenceItem
import com.techgenius.tvoslauncher.ui.GlassChoices
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList

internal fun SetupActivity.u(v: Float): Int {
    return Ui.px(this, v)
}

// ---------------------------------------------------------------- navigation

internal fun SetupActivity.show(i: Int, dir: Int) {
    handler.removeCallbacksAndMessages(null)
    if (i != 2) lookSubStep = 0
    index = Math.max(0, Math.min(i, steps.size - 1))
    getSharedPreferences("setup", android.content.Context.MODE_PRIVATE).edit().putInt("cur_step", index).apply()
    if (skipBtn != null) {
        skipBtn!!.caption =
            I18n.resourceString(this@show, R.string.text_skip_setup) + "  " + chev()
        skipBtn!!.setVisibility(if (index == 0) View.VISIBLE else View.GONE)
    }
    page!!.animate()!!.cancel()
    page!!.removeAllViews()
    steps.get(index)!!.build()
    // New page: slide and fade. Same page re-drawn after a switch: a quick fade only.
    page!!.setAlpha(if (dir == 0) 0.6f else 0f)
    page!!.setTranslationX((u(30f) * dir * (if (I18n.isRtl(this)) -1 else 1)).toFloat())
    page!!
        .animate()!!
        .alpha(1f)
        .translationX(0f)
        .setDuration((if (dir == 0) 120 else 320).toLong())
        .start()
}

internal fun SetupActivity.next() {
    show(index + 1, 1)
}

// ---------------------------------------------------------------- building blocks

internal fun SetupActivity.title(s: String?) {
    page!!.addView(
        SetupUi.heading(this, s!!, 34f, true),
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
}

internal fun SetupActivity.subtitle(s: String?): View? {
    val t = SetupUi.heading(this, s!!, if (index == 0) 16f else 14f, false)
    val lp = LinearLayout.LayoutParams(u(520f), ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.topMargin = u(10f)
    lp.bottomMargin = u(26f)
    page!!.addView(t, lp)
    return t
}

internal fun SetupActivity.list(): LinearLayout? {
    val l = LinearLayout(this)
    l.setOrientation(LinearLayout.VERTICAL)
    l.setClipChildren(false)
    l.setClipToPadding(false)
    l.setPaddingRelative(u(22f), u(6f), u(22f), u(6f))
    if (page!!.findViewWithTag<View?>("list") == null) l.setTag("list")
    page!!.addView(l, LinearLayout.LayoutParams(u(484f), ViewGroup.LayoutParams.WRAP_CONTENT))
    return l
}

/** A choice row: title, optional detail and a tick; white with dark text when focused. */
internal fun SetupActivity.option(
    list: LinearLayout,
    label: String?,
    detail: String?,
    checked: Boolean,
    action: Runnable?,
): View? {
    val r = PreferenceItem(this, label!!, detail, checked, PreferenceItem.Style.SETUP)
    r.setOnFocusChangeListener({ v, has ->
        val zoom = if (has) 1.04f else 1f
        v!!.animate()!!.scaleX(zoom).scaleY(zoom).setDuration(180).start()
    })
    r.setOnClickListener({ v -> action!!.run() })
    val lp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lp.bottomMargin = u(8f)
    list.addView(r, lp)
    if (list.getChildCount() == 1 && "list" == list.getTag()) r.requestFocus()
    return r
}

internal fun SetupActivity.dots() {
    val d = SetupUi.steps(this, index, steps.size)
    if (page!!.findViewWithTag<View?>("scroll_container") == null) {
        val spacer = View(this)
        page!!.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))
    }
    val dlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    dlp.topMargin = u(12f)
    page!!.addView(d, dlp)
}

internal fun SetupActivity.setBackdrop(style: String?) {
    var b: Bitmap? = null
    if ("scenes" == style) {
        b = Scenes.loadAssetBitmap(this, "backgrounds/scene-night.jpg", 1280, 720)
    } else if (style != null && style.startsWith("scene_asset:")) {
        b = Scenes.loadAssetBitmap(this, style.substring(12), 1280, 720)
    } else if (style != null && style.startsWith("photo:")) {
        b = Scenes.loadAssetBitmap(this, "backgrounds/" + style.substring(6), 1280, 720)
    }
    if (b == null) {
        b = MainActivity.makeWallpaperBase(if (style != null) style else "aurora")
    }
    backdrop!!.setImageDrawable(BitmapDrawable(getResources(), b))
    backdrop!!.animate()!!.alpha(1f).setDuration(300).start()
}

// ---------------------------------------------------------------- pages

/** Forward arrow that points the right way for the reading direction. */
internal fun SetupActivity.chev(): String {
    return if (I18n.isRtl(this)) "\u2039" else "\u203a"
}

/** Welcome, then Get Started. */
internal fun SetupActivity.hello() {
    backdrop!!.animate()!!.alpha(0f).setDuration(300).start()
    page!!.addView(
        SetupUi.welcome(this),
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    val s =
        subtitle(
            I18n.resourceString(this@hello, R.string.text_let_s_set_up_tvos_launcher)
        )
    (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
    val l = scrollableList()
    val curLang = I18n.getLang(this)
    val startRow =
        option(
            l!!,
            I18n.resourceString(this@hello, R.string.text_get_started),
            null,
            false,
            {
                Scenes.setClock24h(this, I18n.isDefault24hForLang(I18n.getLang(this)))
                next()
            },
        )
    if (skipBtn != null) {
        startRow!!.setId(View.generateViewId())
        startRow.setNextFocusUpId(skipBtn!!.getId())
        startRow.setNextFocusRightId(skipBtn!!.getId())
        skipBtn!!.setNextFocusDownId(startRow.getId())
        skipBtn!!.setNextFocusLeftId(startRow.getId())
    }
    val languages = I18n.languageOptions(this)
    for (i in languages.indices) {
        val rowIdx = i + 1
        val language = languages[i]
        val code = language!!.code
        val langRow =
            option(
                l,
                language.title,
                language.description,
                code == curLang,
                {
                    val wasRtl = I18n.isRtl(this)
                    I18n.setLang(this, code)
                    if (wasRtl != I18n.isRtl(this)) {
                        // Reading direction changed: rebuild the screen so the whole layout
                        // flips.
                        getSharedPreferences("setup", android.content.Context.MODE_PRIVATE)
                            .edit()
                            .putInt("cur_step", 0)
                            .apply()
                        recreate()
                        return@option
                    }
                    show(0, 0)
                    focusRow(rowIdx)
                },
            )
        if (skipBtn != null) {
            langRow!!.setNextFocusRightId(skipBtn!!.getId())
        }
    }
    val by = TextView(this)
    by.setText("by techgenius")
    by.setTextColor(-0x7f000001)
    by.setTypeface(Ui.font(this, "regular"))
    Ui.textSize(by, 13f)
    by.setGravity(Gravity.CENTER)
    val byLp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    byLp.topMargin = u(12f)
    page!!.addView(by, byLp)
}

/**
 * Step 1: Choose Appearance (Night scenes vs Classic). Step 2: Choose Scenes or Classic
 * Background.
 */
internal fun SetupActivity.look() {
    val scenesMode = Scenes.isScenesLook(this)
    val curWall =
        Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
    if (lookSubStep == 0) {
        title(I18n.resourceString(this@look, R.string.text_appearance))
        val s =
            subtitle(
                I18n.resourceString(
                    this@look,
                    R.string.text_choose_how_you_want_your_home_screen_to,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
        setBackdrop(if (scenesMode) "scenes" else curWall)
        val l = list()
        val scenesRow =
            option(
                l!!,
                I18n.resourceString(this@look, R.string.text_night_scenes_6b95bc),
                I18n.resourceString(
                    this@look,
                    R.string.text_rotating_nature_scenes_with_a_glass_cloc,
                ),
                scenesMode,
                {
                    Scenes.setLook(this, Scenes.LOOK_SCENES)
                    lookSubStep = 1
                    show(index, 1)
                },
            )
        val scenesBase = scenesRow!!.getOnFocusChangeListener()
        scenesRow.setOnFocusChangeListener({ v, has ->
            scenesBase!!.onFocusChange(v, has)
            if (has) setBackdrop("scenes")
        })

        val classicRow =
            option(
                l,
                I18n.resourceString(this@look, R.string.text_classic),
                I18n.resourceString(
                    this@look,
                    R.string.text_top_shelf_6_column_app_grid_and_custom_w,
                ),
                !scenesMode,
                {
                    Scenes.setLook(this, Scenes.LOOK_CLASSIC)
                    lookSubStep = 2
                    show(index, 1)
                },
            )
        val classicBase = classicRow!!.getOnFocusChangeListener()
        classicRow.setOnFocusChangeListener({ v, has ->
            classicBase!!.onFocusChange(v, has)
            if (has) setBackdrop(curWall)
        })
        if (scenesMode) scenesRow.requestFocus() else classicRow.requestFocus()
        dots()
        return
    }

    if (lookSubStep == 1) {
        title(I18n.resourceString(this@look, R.string.text_choose_your_scenes))
        val s =
            subtitle(
                I18n.resourceString(
                    this@look,
                    R.string.text_choose_which_scenes_take_turns_behind_th,
                )
            )
        (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
        setBackdrop("scene_asset:" + Scenes.ALL[0]!!.bgAsset!!)
        val l = scrollableList()
        for (i in Scenes.ALL.indices) {
            val spec = Scenes.ALL[i]
            val on = Scenes.isSceneEnabled(this, spec!!.id)
            val rowRef = arrayOfNulls<View?>(1)
            val r =
                option(
                    l!!,
                    spec.title(this),
                    if (on)
                        I18n.resourceString(
                            this@look,
                            R.string.text_included_in_rotation,
                        )
                    else I18n.resourceString(this@look, R.string.status_off),
                    on,
                    {
                        if (Scenes.toggleScene(this, spec.id)) {
                            val nowOn = Scenes.isSceneEnabled(this, spec.id)
                            (rowRef[0] as PreferenceItem).update(
                                I18n.resourceString(
                                    this,
                                    if (nowOn) R.string.text_included_in_rotation
                                    else R.string.status_off,
                                ),
                                nowOn,
                            )
                        }
                    },
                )
            rowRef[0] = r
            val base = r!!.getOnFocusChangeListener()
            r.setOnFocusChangeListener({ v, has ->
                base!!.onFocusChange(v, has)
                if (has) setBackdrop("scene_asset:" + spec.bgAsset!!)
            })
            if (i == 0) r.requestFocus()
        }
        option(
            l!!,
            I18n.resourceString(this@look, R.string.text_continue),
            null,
            false,
            {
                lookSubStep = 0
                next()
            },
        )
        dots()
        return
    }

    // lookSubStep == 2: Classic Backgrounds
    title(I18n.resourceString(this@look, R.string.text_choose_a_background))
    val s =
        subtitle(
            I18n.resourceString(
                this@look,
                R.string.text_choose_a_photo_or_ambient_colour_theme_b,
            )
        )
    (s!!.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(16f)
    setBackdrop(curWall)
    val l = scrollableList()
    for (i in MainActivity.WALL_KEYS.indices) {
        val key = MainActivity.WALL_KEYS[i]
        val name = MainActivity.wallName(this, i)
        val checked = key == curWall
        val r =
            option(
                l!!,
                name,
                if (key!!.startsWith("photo:"))
                    I18n.resourceString(this@look, R.string.text_classic_photo)
                else I18n.resourceString(this@look, R.string.text_classic_look),
                checked,
                {
                    Scenes.setLook(this, Scenes.LOOK_CLASSIC)
                    Profiles.homePrefs(this)!!.edit()!!.putString("wallpaper", key)!!.apply()
                    lookSubStep = 0
                    next()
                },
            )
        val base = r!!.getOnFocusChangeListener()
        r.setOnFocusChangeListener({ v, has ->
            base!!.onFocusChange(v, has)
            if (has) setBackdrop(key)
        })
        if (checked) r.requestFocus()
    }
    dots()
}

/**
 * This profile's Home Screen: recommendations and/or news on the top shelf, as two switches.
 */
internal fun SetupActivity.homeContent() {
    backdrop!!.animate()!!.alpha(0.5f).setDuration(300).start()
    title(I18n.resourceString(this@homeContent, R.string.text_your_home_screen))
    subtitle(
        I18n.resourceString(
            this@homeContent,
            R.string.text_what_appears_at_the_top_of_home_behind_y,
        )
    )
    val recs = Suggestions.showRecs(this)
    val news = Suggestions.showNews(this)
    val l = list()
    option(
        l!!,
        I18n.resourceString(this@homeContent, R.string.text_recommendations),
        I18n.resourceString(
            this@homeContent,
            R.string.text_popular_movies_and_series_on_your_stream,
        ),
        recs,
        {
            Suggestions.setShelf(this, !recs, news)
            show(index, 0)
            focusRow(0)
        },
    )
    option(
        l,
        I18n.resourceString(this@homeContent, R.string.text_news),
        I18n.resourceString(
            this@homeContent,
            R.string.text_headlines_from_your_city_and_the_world,
        ),
        news,
        {
            Suggestions.setShelf(this, recs, !news)
            show(index, 0)
            focusRow(1)
        },
    )
    val cw = Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
    option(
        l,
        I18n.resourceString(this@homeContent, R.string.text_continue_watching),
        I18n.resourceString(
            this@homeContent,
            R.string.text_what_you_were_watching_mixed_into_the_ca,
        ),
        cw,
        {
            Profiles.homePrefs(this)!!.edit()!!.putBoolean("cw_enabled", !cw)!!.apply()
            show(index, 0)
            focusRow(2)
        },
    )
    option(
        l,
        I18n.resourceString(this@homeContent, R.string.text_continue),
        if (recs || news || cw) null
        else
            I18n.resourceString(this@homeContent, R.string.text_just_your_background_for_now),
        false,
        Runnable({ this.next() }),
    )
    dots()
}

/** Presentation is for the whole TV: switch it on and choose its options here, once. */
internal fun SetupActivity.presentation() {
    val icon = ImageView(this)
    icon.setImageBitmap(
        com.techgenius.tvoslauncher.present.PresentIcon.banner(u(90f) * 2, u(54f) * 2)
    )
    icon.setClipToOutline(true)
    val shape = GradientDrawable()
    shape.setCornerRadius(u(9f).toFloat())
    icon.setBackground(shape)
    val ilp = LinearLayout.LayoutParams(u(90f), u(54f))
    ilp.bottomMargin = u(10f)
    page!!.addView(icon, ilp)
    title(I18n.resourceString(this@presentation, R.string.text_presentation))
    subtitle(
        I18n.resourceString(
            this@presentation,
            R.string.text_images_videos_and_webpages_sent_from_any,
        )
    )
    val on = com.techgenius.tvoslauncher.present.Presenter.enabled(this)
    val l = list()
    option(
        l!!,
        I18n.resourceString(this@presentation, R.string.text_use_presentation),
        if (on)
            I18n.resourceString(
                this@presentation,
                R.string.text_adds_a_presentation_card_to_home,
            )
        else I18n.resourceString(this@presentation, R.string.status_off),
        on,
        {
            com.techgenius.tvoslauncher.present.Presenter.set(
                this,
                com.techgenius.tvoslauncher.present.Presenter.KEY_ENABLED,
                !on,
            )
            show(index, 0)
            focusRow(0)
        },
    )
    if (on) {
        val boot = com.techgenius.tvoslauncher.present.Presenter.startOnBoot(this)
        val awake = com.techgenius.tvoslauncher.present.Presenter.keepAwake(this)
        option(
            l,
            I18n.resourceString(this@presentation, R.string.text_start_with_the_tv),
            I18n.resourceString(
                this@presentation,
                R.string.text_play_as_soon_as_the_tv_turns_on_signage,
            ),
            boot,
            {
                com.techgenius.tvoslauncher.present.Presenter.set(
                    this,
                    com.techgenius.tvoslauncher.present.Presenter.KEY_BOOT,
                    !boot,
                )
                show(index, 0)
                focusRow(1)
            },
        )
        option(
            l,
            I18n.resourceString(this@presentation, R.string.text_keep_screen_awake),
            I18n.resourceString(
                this@presentation,
                R.string.text_no_screensaver_or_sleep_while_presenting,
            ),
            awake,
            {
                com.techgenius.tvoslauncher.present.Presenter.set(
                    this,
                    com.techgenius.tvoslauncher.present.Presenter.KEY_AWAKE,
                    !awake,
                )
                show(index, 0)
                focusRow(2)
            },
        )
    }
    option(
        l,
        I18n.resourceString(this@presentation, R.string.text_continue),
        null,
        false,
        Runnable({ this.next() }),
    )
    dots()
}

/**
 * Dedicated page right after permissions: Make tvOS Launcher Default Home (with sequential
 * troubleshooting steps).
 */
internal fun SetupActivity.defaultHomeSetup() {
    title(
        I18n.resourceString(this@defaultHomeSetup, R.string.text_make_tvos_launcher_default_home)
    )
    val s =
        subtitle(
            I18n.resourceString(
                this@defaultHomeSetup,
                R.string.text_on_tcl_philips_and_google_tvs_oem_firmwa,
            )
        )
    (s!!.getLayoutParams() as LinearLayout.LayoutParams).width = u(620f)
    (s.getLayoutParams() as LinearLayout.LayoutParams).bottomMargin = u(14f)
    val l = scrollableList()

    val isDef = Perms.isDefaultHome(this)
    option(
        l!!,
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_step_1_set_tvos_launcher_as_default_via,
        ),
        if (isDef)
            I18n.resourceString(
                this@defaultHomeSetup,
                R.string.text_active_set_as_default_home_launcher,
            )
        else
            I18n.resourceString(
                this@defaultHomeSetup,
                R.string.text_run_role_home_set_home_activity_over_loc,
            ),
        isDef,
        { runAdbTroubleshootStep(Runnable({ this.executeStep1SetDefaultLauncherViaAdb() })) },
    )

    option(
        l,
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_step_2_disable_system_launchers_google_t,
        ),
        CleanYourTv.getSystemLaunchersSummary(this),
        !Perms.hasEnabledStockLauncher(this),
        {
            runAdbTroubleshootStep({
                CleanYourTv.showDisableSystemLaunchersDialog(this, { show(index, 0) })
            })
        },
    )

    val homeFixOn = ButtonMapper.isHomeFixEnabled(this)
    option(
        l,
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_step_3_fix_home_button_via_accessibility,
        ),
        if (homeFixOn)
            I18n.resourceString(
                this@defaultHomeSetup,
                R.string.text_on_pressing_home_launches_tvos_launcher,
            )
        else
            I18n.resourceString(
                this@defaultHomeSetup,
                R.string.text_off_tap_to_enable_home_button_remap,
            ),
        homeFixOn,
        {
            val next = !ButtonMapper.isHomeFixEnabled(this)
            ButtonMapper.setHomeFixEnabled(this, next)
            if (next && !ButtonMapper.isServiceEnabled(this)) {
                if (
                    !LocalAdb.hasWriteSecureSettings(this) ||
                        !LocalAdb.repairPermissionsViaSecureSettings(this)
                ) {
                    val acc = Perms.accessibilityScreen(this)
                    if (acc != null) {
                        Suggestions.start(this, acc)
                    }
                }
            }
            show(index, 0)
        },
    )

    option(
        l,
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_step_4_open_android_system_home_settings,
        ),
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_open_system_selector_if_supported_by_tv,
        ),
        false,
        { Perms.openSystemHomeSettingsUi(this) },
    )

    option(
        l,
        I18n.resourceString(this@defaultHomeSetup, R.string.text_continue),
        I18n.resourceString(
            this@defaultHomeSetup,
            R.string.text_proceed_to_the_next_setup_step_when_you,
        ),
        false,
        Runnable({ this.next() }),
    )
    dots()
}

internal fun SetupActivity.finish_() {
    backdrop!!.animate()!!.alpha(0f).setDuration(300).start()
    val top = View(this)
    page!!.addView(top, LinearLayout.LayoutParams(1, 0, 1f))
    val check = SetupUi.completed(this)
    val clp = LinearLayout.LayoutParams(u(64f), u(64f))
    clp.bottomMargin = u(18f)
    page!!.addView(check, clp)
    title(I18n.resourceString(this@finish_, R.string.text_you_re_all_set))
    subtitle(
        I18n.resourceString(
            this@finish_,
            R.string.text_change_any_of_this_later_in_settings_fro,
        )
    )
    val l = list()
    option(
        l!!,
        I18n.resourceString(this@finish_, R.string.text_go_to_home_screen),
        null,
        false,
        {
            getSharedPreferences("setup", android.content.Context.MODE_PRIVATE)
                .edit()
                .putBoolean(K_DONE, true)
                .putInt("cur_step", 0)
                .apply()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        },
    )
    val bottom = View(this)
    page!!.addView(bottom, LinearLayout.LayoutParams(1, 0, 1.4f))
}

internal fun SetupActivity.scrollableList(): LinearLayout? {
    val sv = android.widget.ScrollView(this)
    sv.setVerticalScrollBarEnabled(false)
    sv.setClipChildren(true)
    sv.setClipToPadding(true)
    sv.setTag("scroll_container")
    val l = LinearLayout(this)
    l.setOrientation(LinearLayout.VERTICAL)
    l.setClipChildren(false)
    l.setClipToPadding(false)
    l.setPaddingRelative(u(22f), u(6f), u(22f), u(6f))
    if (page!!.findViewWithTag<View?>("list") == null) l.setTag("list")
    sv.addView(
        l,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    val svLp = LinearLayout.LayoutParams(u(484f), 0, 1f)
    page!!.addView(sv, svLp)
    return l
}

/** After re-building a page, put focus back on the row that was pressed. */
internal fun SetupActivity.focusRow(i: Int) {
    val v = page!!.findViewWithTag<View?>("list")
    if (v is LinearLayout && i < (v as LinearLayout).getChildCount())
        (v as LinearLayout).getChildAt(i)!!.requestFocus()
}

internal fun SetupActivity.weather() {
    title(I18n.resourceString(this@weather, R.string.text_weather))
    subtitle(
        I18n.resourceString(
            this@weather,
            R.string.text_a_small_weather_display_on_home_with_a_5,
        )
    )
    val l = list()
    val city = Weather.place(this)
    option(
        l!!,
        I18n.resourceString(this@weather, R.string.text_use_my_location),
        if (city!!.isEmpty())
            I18n.resourceString(
                this@weather,
                R.string.text_found_from_your_internet_connection,
            )
        else I18n.resourceString(this@weather, R.string.text_looks_like) + city,
        Weather.enabled(this) && !Weather.manual(this),
        {
            Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, true)!!.apply()
            HomeDashboard.setPrayerLocationAuto(this)
            Weather.setPlace(this, null)
            next()
        },
    )
    option(
        l,
        I18n.resourceString(this@weather, R.string.text_choose_a_city),
        if (Weather.manual(this)) Weather.place(this)
        else I18n.resourceString(this@weather, R.string.text_search_by_name),
        Weather.manual(this),
        Runnable({ this.searchCityDialog() }),
    )
    option(
        l,
        I18n.resourceString(this@weather, R.string.text_next_9f81b4),
        null,
        false,
        Runnable({ this.next() }),
    )
    option(
        l,
        I18n.resourceString(this@weather, R.string.text_don_t_show_weather),
        null,
        !Weather.enabled(this),
        {
            Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, false)!!.apply()
            Weather.changed(this)
            next()
        },
    )
    if (city.isEmpty())
        Weather.refresh(
            this,
            true,
            {
                if (index == 3) show(3, 0) // show the detected city
            },
        )
    dots()
}

internal fun SetupActivity.showCityMatches(q: String?, res: List<Weather.Place?>?) {
    if (isFinishing()) return
    if (res == null || res.isEmpty()) {
        android.widget.Toast.makeText(
                this,
                if (res == null)
                    I18n.resourceString(
                        this@showCityMatches,
                        R.string.text_couldn_t_search_check_the_internet_conne,
                    )
                else I18n.resourceString(this, R.string.message_no_place_found, q),
                android.widget.Toast.LENGTH_SHORT,
            )
            .show()
        return
    }
    val names = arrayOfNulls<String?>(res.size)
    for (i in names.indices) {
        val pl = res.get(i)
        names[i] = if (pl!!.detail!!.isEmpty()) pl.name else pl.name + "  \u00b7  " + pl.detail
    }
    GlassChoices(this, I18n.resourceString(this@showCityMatches, R.string.text_matching_places))
        .setItems(
            names,
            { d, w ->
                val picked = res.get(w)
                Weather.prefs(this)!!.edit()!!.putBoolean(Weather.K_ENABLED, true)!!.apply()
                HomeDashboard.setPrayerLocationAuto(this)
                Weather.setPlace(this, picked)
                Weather.refresh(this, true, null)
                show(index, 0)
                focusRow(2)
            },
        )
        .setNegativeButton(I18n.resourceString(this@showCityMatches, R.string.text_cancel), null)
        .show()
}

internal fun SetupActivity.searchCityDialog() {
    val `in` = EditText(this)
    `in`.setSingleLine(true)
    `in`.setHint(I18n.resourceString(this@searchCityDialog, R.string.text_city_name_e_g_istanbul))
    `in`.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT or
            android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
    )
    val pad = u(14f)
    val box = FrameLayout(this)
    box.setPaddingRelative(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        android.app.AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(I18n.resourceString(this@searchCityDialog, R.string.text_choose_city))!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this@searchCityDialog, R.string.text_search_946f53),
                { d, w ->
                    val q = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (q.isEmpty()) return@setPositiveButton
                    Thread({
                            var found: List<Weather.Place?>?
                            try {
                                found = Weather.search(q)
                            } catch (e: Exception) {
                                found = null
                            }

                            val res = found
                            runOnUiThread({ showCityMatches(q, res) })
                        })
                        .start()
                },
            )!!
            .setNegativeButton(
                I18n.resourceString(this@searchCityDialog, R.string.text_cancel),
                null,
            )!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun SetupActivity.openDefaultHomeSubMenu() {
    show(6, 1)
}
