package com.techgenius.tvoslauncher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MainActivity.AppEntry
import com.techgenius.tvoslauncher.MainActivity.Companion.COLS
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MainActivity.Companion.FOCUS_SCALE
import com.techgenius.tvoslauncher.MainActivity.Companion.FOLDER_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.INPUTS_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.LIFT
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_HIDDEN
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_ORDER
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_OTHER
import com.techgenius.tvoslauncher.MainActivity.Companion.SETTINGS_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.TVOS_CARD_PKGS
import com.techgenius.tvoslauncher.MainActivity.Companion.TV_SETTINGS
import com.techgenius.tvoslauncher.MainActivity.Companion.releaseOverlayTreeResources
import com.techgenius.tvoslauncher.MainActivity.Status
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.controlpanel.hasCustomAction
import com.techgenius.tvoslauncher.controlpanel.memoryUsed
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.media.News
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.Presenter
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.clearTransientMemory
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.isClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.isClassicCompactDockEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.rebuildDock
import com.techgenius.tvoslauncher.scene.refreshDashboard
import com.techgenius.tvoslauncher.scene.refreshKeepWatching
import com.techgenius.tvoslauncher.scene.refreshMoonBtn
import com.techgenius.tvoslauncher.scene.refreshWhoBar
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.buildClassicBannerFromCustomIcon
import com.techgenius.tvoslauncher.wallpaper.getCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.prefs
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.applyLookMode() {
    val scenes = Scenes.isScenesLook(this)
    if (sceneHome != null) {
        sceneHome!!.overlay!!.setVisibility(if (scenes) View.VISIBLE else View.GONE)
        if (scenes) {
            sceneHome!!.sceneView!!.isClassicClockOnlyMode = false
            sceneHome!!.sceneView!!.setVisibility(View.VISIBLE)
            sceneHome!!.sceneView!!.setAlpha(1f)
            sceneHome!!.sceneView!!.syncSettings()
            sceneHome!!.sceneView!!.start()
            sceneHome!!.refreshWhoBar()
            sceneHome!!.refreshMoonBtn()
            sceneHome!!.refreshKeepWatching()
            sceneHome!!.refreshDashboard()
            sceneHome!!.rebuildDock()
        }
    }
    if (scenes) {
        if (wallView!!.getDrawable() is BitmapDrawable) {
            val wb = (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
            wallView!!.setImageDrawable(null)
            if (wb != null && !wb.isRecycled()) wb.recycle()
        }
        if (wallBlur != null && !wallBlur!!.isRecycled()) {
            wallBlur!!.recycle()
            wallBlur = null
        }
        if (content != null) {
            while (content!!.getChildCount() > 1) {
                val child = content!!.getChildAt(1)
                content!!.removeViewAt(1)
                releaseOverlayTreeResources(child)
            }
        }
        tiles.clear()
        dockRow = null
        if (classicDashboardBox != null) {
            val p = classicDashboardBox!!.getParent() as ViewGroup?
            if (p != null) p.removeView(classicDashboardBox)
            releaseOverlayTreeResources(classicDashboardBox)
            classicDashboardBox = null
        }
        classicDashboardCards.clear()
    } else {
        if (sceneHome != null) sceneHome!!.clearTransientMemory()
        if (wallView!!.getDrawable() == null) {
            setWallpaper(wallStyle)
        }
        if (tiles.isEmpty()) {
            buildGrid()
        }
        if (classicDashboardBox == null) {
            refreshClassicDashboard()
        }
    }
    wallView!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
    heroBack!!.setVisibility(View.GONE)
    heroFront!!.setVisibility(View.GONE)
    scroll!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
    heroInfo!!.setVisibility(View.GONE)
    heroDots!!.setVisibility(View.GONE)
    if (switcher != null) switcher!!.setVisibility(View.GONE)
    clockBox!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
    syncClassicClockAndWeatherUi()
    if (scenes && sceneHome != null) {
        sceneHome!!.focusDock(sceneHome!!.focusedDockIdx)
    } else {
        focusIndex(focusedIndex)
    }
}

internal fun MainActivity.recomputeClassicTileGeometry() {
    val compact = Scenes.isClassicCompactDockEnabled(this)
    if (compact) {
        gap = dp(14f)
        tileW = dp(64f)
        tileH = dp(64f)
        radius = dp(15f)
        labelH = dp(26f)
        currentDockCols = Math.min(10, Math.max(6, (screenW - 2 * side + gap) / (tileW + gap)))
        shelfH = (screenH * 0.77f).toInt()
    } else {
        gap = dp(24f)
        tileW = (screenW - 2 * side - (COLS - 1) * gap) / COLS
        tileH = tileW * 3 / 5
        labelH = dp(30f)
        radius = Math.round(tileW * 0.118f)
        currentDockCols = COLS
        shelfH = (screenH * 0.72f).toInt()
    }
    val shelfChild =
        if ((content != null && content!!.getChildCount() > 0)) content!!.getChildAt(0)
        else null
    if (
        shelfChild != null &&
            shelfChild.getLayoutParams() != null &&
            shelfChild.getLayoutParams()!!.height != shelfH
    ) {
        shelfChild.getLayoutParams()!!.height = shelfH
        shelfChild.requestLayout()
    }
}

internal fun MainActivity.buildGrid() {
    stopWiggle()
    recomputeClassicTileGeometry()
    shown.clear()
    effectiveOtherApps.clear()

    val cols = Math.max(1, currentDockCols)
    val focusGrowX = Math.round(tileW * (FOCUS_SCALE - 1f) / 2f)
    val focusGrowY = Math.round(tileH * (FOCUS_SCALE - 1f) / 2f)
    val focusedRimMargin = dp(12f)
    val dockPadH = focusGrowX + focusedRimMargin
    val dockPadVScaled = focusGrowY + focusedRimMargin

    effectiveOtherApps.addAll(otherApps)
    if (folderMode && effectiveOtherApps.isEmpty()) {
        folderMode = false
    }
    if (folderMode) {
        shown.addAll(effectiveOtherApps)
    } else {
        shown.addAll(apps)
        if (!effectiveOtherApps.isEmpty()) shown.add(folderEntry())
    }
    // Like tvOS, the home grid has no big title; only the folder gets a header.
    titleBox!!.setVisibility(if (folderMode) View.VISIBLE else View.GONE)
    chevron!!.setVisibility(if (folderMode) View.GONE else View.VISIBLE)
    shelfTitle!!.setText(I18n.resourceString(this, R.string.text_other_apps_bdcc9c))
    shelfHint!!.setText(
        I18n.resourceString(this, R.string.text_back_to_return_hold_ok_for_options)
    )

    // Removing the focused card would make Android hand focus to the first card (and scroll
    // to the top); block that while rebuilding \u2014 callers focus the right card afterwards.
    content!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
    while (content!!.getChildCount() > 1) content!!.removeViewAt(1)
    tiles.clear()
    var row: LinearLayout? = null
    val rowInnerW = cols * tileW + (cols - 1) * gap
    for (i in shown.indices) {
        val inDockRow = hasDock() && i < cols
        val startNewRow = (i % cols == 0)
        if (startNewRow) {
            row = LinearLayout(this)
            row.setOrientation(LinearLayout.HORIZONTAL)
            row.setClipChildren(false)
            row.setClipToPadding(false)
            if (i == 0 && hasDock()) {
                // tvOS dock: the top row sits on one frosted glass panel, centered with
                // symmetrical focus margins.
                row.setPadding(dockPadH, dockPadVScaled, dockPadH, dockPadVScaled)
                val rlp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                rlp.gravity = Gravity.CENTER_HORIZONTAL
                rlp.bottomMargin = dockGapBelow()
                row.setBackground(dockBackground())
                dockRow = row
                content!!.addView(row, rlp)
            } else {
                row.setPadding(dockPadH, 0, dockPadH, 0)
                val rlp =
                    LinearLayout.LayoutParams(
                        rowInnerW + 2 * dockPadH,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                rlp.gravity = Gravity.CENTER_HORIZONTAL
                rlp.bottomMargin = gap / 2
                content!!.addView(row, rlp)
            }
        }
        val lp = LinearLayout.LayoutParams(tileW, ViewGroup.LayoutParams.WRAP_CONTENT)
        if (!startNewRow) lp.leftMargin = gap
        row!!.addView(
            makeCell(shown.get(i), i, inDockRow, tileW, tileH, radius.toFloat(), labelH),
            lp,
        )
    }
    content!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
}

internal fun MainActivity.hasDock(): Boolean {
    return !folderMode
}

internal fun MainActivity.dockGapBelow(): Int {
    return dp(20f)
}

/** Applies the profile's choices: hides the tab bar and picks the one remaining mode. */
internal fun MainActivity.applyTabs() {
    if (switcher == null) return
    if ("suggest" != shelfMode) setShelfMode("suggest")
    val show = tabsShown()
    if (!show && switcher!!.isFocused()) ccButton!!.requestFocus()
    switcher!!.setVisibility(if (show) View.VISIBLE else View.GONE)
}

/** Title/meta/overview for an item, applied in the same frame as its artwork. */
internal fun MainActivity.applyHeroInfo(it: Suggestions.Item, logo: Bitmap?, dir: Int) {
    val news = "news" == it.type
    if (removeSelected) selectRemove(false)
    heroRemove!!.setVisibility(
        if (!it.pkg!!.isEmpty() && shelfView!!.isFocused()) View.VISIBLE else View.GONE
    )
    if (shelfView!!.isFocused()) {
        heroButton!!.setVisibility(if (news) View.GONE else View.VISIBLE)
        if (!news) heroButton!!.setAlpha(1f)
    }
    Ui.textSize(
        heroTitle!!,
        (if (news) 26 else 36).toFloat(),
    ) // headlines are long: smaller, up to four lines
    heroTitle!!.setMaxLines(if (news) 4 else 2)
    if (!news) {
        heroOverview!!.setMaxLines(2)
        Ui.textSize(heroOverview!!, 12.5f)
        if (
            !shelfView!!.isFocused()
        ) { // titles keep tvOS behaviour: overview only when focused
            heroOverview!!.animate()!!.cancel()
            heroOverview!!.setAlpha(0f)
            heroOverview!!.setVisibility(View.GONE)
        }
    }
    heroTitle!!.setText(it.title)
    heroTitle!!.setVisibility(View.VISIBLE)
    heroLogo!!.setImageDrawable(null)
    heroLogo!!.setVisibility(View.GONE)
    selectStrip(heroIndex)
    if (!it.pkg!!.isEmpty()) { // Continue Watching entry
        val meta = ArrayList<String?>()
        meta.add(appLabel(it.pkg))
        if (it.remainingMin > 0)
            meta.add(
                if (it.remainingMin >= 60)
                    I18n.resourceString(
                        this,
                        R.string.remaining_hours_minutes,
                        it.remainingMin / 60,
                        it.remainingMin % 60,
                    )
                else I18n.resourceString(this, R.string.remaining_minutes, it.remainingMin)
            )
        heroMeta!!.setText(android.text.TextUtils.join("  \u00B7  ", meta))
        heroOverview!!.setText(it.overview)
        heroBtnText!!.setText(
            "\u25B6  " + I18n.resourceString(this, R.string.text_resume_06852b)
        )
        try {
            heroProvider!!.setImageDrawable(getPackageManager().getApplicationIcon(it.pkg!!))
            heroProvider!!.setVisibility(View.VISIBLE)
        } catch (e: PackageManager.NameNotFoundException) {
            heroProvider!!.setVisibility(View.GONE)
        }

        heroBtnIcon!!.setVisibility(View.GONE)
        if (heroShown && dir != 0) {
            heroInfo!!.animate()!!.cancel()
            heroInfo!!.setAlpha(0f)
            heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
            heroInfo!!
                .animate()!!
                .withLayer()
                .alpha(1f)
                .translationX(0f)
                .setDuration(520)
                .setInterpolator(EASE)
                .start()
        }
        return
    }
    if ("news" == it.type) {
        // News: section and newsroom, how long ago. No button: stories are read on the shelf.
        val age = News.age(this, it.published)
        heroMeta!!.setText(it.genres!! + (if (age!!.isEmpty()) "" else "  \u00B7  " + age))
        heroOverview!!.setText(it.overview)
        // Stories are for reading: the summary stays visible, up to four lines.
        heroOverview!!.setMaxLines(4)
        Ui.textSize(heroOverview!!, 13.5f)
        heroOverview!!.animate()!!.cancel()
        heroOverview!!.setVisibility(if (it.overview!!.isEmpty()) View.GONE else View.VISIBLE)
        heroOverview!!.setAlpha(0.85f)
        heroProvider!!.setVisibility(View.GONE)
        heroBtnIcon!!.setVisibility(View.GONE)
        if (heroShown && dir != 0) {
            heroInfo!!.animate()!!.cancel()
            heroInfo!!.setAlpha(0f)
            heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
            heroInfo!!
                .animate()!!
                .withLayer()
                .alpha(1f)
                .translationX(0f)
                .setDuration(520)
                .setInterpolator(EASE)
                .start()
        }
        return
    }
    val meta = ArrayList<String?>()
    if (!it.year!!.isEmpty()) meta.add(it.year)
    meta.add(if (it.type == "tv") "Series" else "Movie")
    if (!it.genres!!.isEmpty()) meta.add(it.genres)
    if (it.rating > 0) meta.add(String.format(java.util.Locale.US, "\u2605 %.1f", it.rating))
    heroMeta!!.setText(meta.joinToString("  \u00B7  "))
    heroOverview!!.setText(it.overview)
    val p = it.provider(this)
    heroBtnText!!.setText(
        if (p != null && !Suggestions.installed(this, p.pkg))
            I18n.resourceString(this, R.string.text_get)
        else "\u25B6  " + I18n.resourceString(this, R.string.text_open_55abf9)
    )
    val icon =
        if (p == null) 0
        else
            getResources()
                .getIdentifier("provider_" + p.jwShort!!, "drawable", getPackageName())
    heroProvider!!.setImageResource(icon)
    heroProvider!!.setVisibility(if (icon == 0) View.GONE else View.VISIBLE)
    heroBtnIcon!!.setVisibility(View.GONE)
    if (logo != null) {
        heroLogo!!.setImageBitmap(logo)
        heroLogo!!.setVisibility(View.VISIBLE)
        heroTitle!!.setVisibility(View.GONE)
    }
    if (heroShown && dir != 0) {
        // Text glides in from the side you pressed, like the artwork.
        heroInfo!!.animate()!!.cancel()
        heroInfo!!.setAlpha(0f)
        heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
        heroInfo!!
            .animate()!!
            .withLayer()
            .alpha(1f)
            .translationX(0f)
            .setDuration(520)
            .setInterpolator(EASE)
            .start()
    }
}

internal fun MainActivity.onClassicNonAppFocused() {
    if (Scenes.isScenesLook(this) || folderMode) return
    activeClassicCwPkg = null
    hideClassicCw()
    showClassicDashboard()
}

/**
 * Immediately halts all launcher animations and timers before starting an external app
 * (cleanyourtv style) so 100% of CPU/GPU goes to the opening app and WindowManager transition.
 */
internal fun MainActivity.prepareForAppLaunch() {
    stopSway(null)
    if (!folderMode && prefs != null) {
        prefs!!.edit()!!.putInt("last_classic_idx", focusedIndex)!!.apply()
    }
    if (sceneHome != null) sceneHome!!.sceneView!!.stop()
    if (scroll != null) scroll!!.animate()!!.cancel()
    if (heroFront != null) heroFront!!.animate()!!.cancel()
    if (heroBack != null) heroBack!!.animate()!!.cancel()
    if (heroInfo != null) heroInfo!!.animate()!!.cancel()
    if (heroDots != null) heroDots!!.animate()!!.cancel()
    if (chevron != null) chevron!!.animate()!!.cancel()
    handler.removeCallbacks(shelfUpdate)
    handler.removeCallbacks(heroAdvance)
    handler.removeCallbacks(weatherTick)
    handler.removeCallbacks(idleRunnable)
}

internal fun MainActivity.appLabel(pkg: String?): String? {
    var e: AppEntry? = null
    for (a in all.values) if (pkg == a!!.pkg) e = a
    if (e != null) return e.label
    try {
        return getPackageManager()
            .getApplicationLabel(getPackageManager().getApplicationInfo(pkg!!, 0))
            .toString()
    } catch (ex: PackageManager.NameNotFoundException) {
        return pkg
    }
}

/** Banner rendered sharp, minus a hairline border so anti-aliased edges don't get extended. */
internal fun MainActivity.bannerArt(a: AppEntry?): Bitmap? {
    val w = 640
    val h = 360
    val `in` = 3
    val full = backdropSharp(a!!, w, h)
    val art = Bitmap.createBitmap(full!!, `in`, `in`, w - 2 * `in`, h - 2 * `in`)
    if (art != full) full.recycle()
    return art
}

internal fun MainActivity.onTileFocused(index: Int) {
    focusedIndex = index
    val cols = Math.max(1, currentDockCols)
    setHeroShown(false)
    syncClassicTopShelfForIndex(index)
    val row = index / cols
    scrollToRow(row)
    handler.removeCallbacks(shelfUpdate)
    handler.postDelayed(shelfUpdate, 90)
}

// ---------------------------------------------------------------- folder of hidden apps

internal fun MainActivity.folderEntry(): AppEntry {
    val f = AppEntry()
    f.key = FOLDER_KEY
    f.label = I18n.resourceString(this, R.string.text_other_apps_bdcc9c)
    f.color = -0xc5c5c4
    f.banner = BitmapDrawable(getResources(), folderArt())
    f.icon = f.banner
    return f
}

/** Folder card: dark glass gradient, 3x3 app-grid glyph, title and hidden-app count. */
internal fun MainActivity.folderArt(): Bitmap? {
    val w = 360
    val h = 216
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    // tvOS system-icon style: a vivid vertical gradient, white glyph, no words.
    p.setShader(
        LinearGradient(0f, 0f, 0f, h.toFloat(), -0x91840e, -0xc5c038, Shader.TileMode.CLAMP)
    )
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    p.setShader(null)

    val cell = 28
    val gapPx = 11
    val grid = cell * 3 + gapPx * 2
    val gx = (w - grid) / 2f
    val gy = (h - grid) / 2f
    val sh = Paint(Paint.ANTI_ALIAS_FLAG)
    sh.setColor(0x33000000)
    sh.setMaskFilter(
        android.graphics.BlurMaskFilter(6f, android.graphics.BlurMaskFilter.Blur.NORMAL)
    )
    p.setColor(Color.WHITE)
    for (i in 0..8) {
        val x = gx + (i % 3) * (cell + gapPx)
        val y = gy + (i / 3) * (cell + gapPx)
        c.drawRoundRect(x, y + 3, x + cell, y + cell.toFloat() + 3f, 8f, 8f, sh)
        c.drawRoundRect(x, y, x + cell, y + cell, 8f, 8f, p)
    }
    return b
}

internal fun MainActivity.enterFolder() {
    if (effectiveOtherApps.isEmpty()) return
    animateGridSwap({
        folderMode = true
        setHeroShown(false)
        hideClassicCw()
        hideClassicDashboard()
        if (
            !Scenes.isScenesLook(this) &&
                Scenes.isClassicBigClockEnabled(this) &&
                sceneHome != null
        ) {
            sceneHome!!.sceneView!!.setAlpha(0f)
        }
        switcher!!.setAlpha(0f)
        weatherCard!!.setAlpha(0f)
        shelfEmpty!!.setAlpha(0f)
        buildGrid()
        shelfEntry = null
        scroll!!.scrollTo(0, 0)
        focusIndex(0)
    })
}

internal fun MainActivity.exitFolder() {
    animateGridSwap({
        folderMode = false
        if (
            !Scenes.isScenesLook(this) &&
                Scenes.isClassicBigClockEnabled(this) &&
                sceneHome != null
        ) {
            sceneHome!!.sceneView!!.animate()!!.alpha(clockAlpha()).setDuration(250).start()
        }
        switcher!!.animate()!!.alpha(1f).setDuration(250).start()
        weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(250).start()
        buildGrid()
        shelfEntry = null
        val i = indexOfKey(FOLDER_KEY)
        focusIndex(if (i >= 0) i else 0)
        syncClassicTopShelfForIndex(focusedIndex)
    })
}

/** Quick zoom-through between home and folder, so it reads as "opening" the folder. */
internal fun MainActivity.animateGridSwap(swap: Runnable?) {
    scroll!!
        .animate()!!
        .alpha(0f)
        .scaleX(0.94f)
        .scaleY(0.94f)
        .setDuration(140)
        .setInterpolator(EASE)
        .withEndAction({
            swap!!.run()
            scroll!!.setScaleX(1.04f)
            scroll!!.setScaleY(1.04f)
            scroll!!
                .animate()!!
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(260)
                .setInterpolator(EASE)
                .withEndAction(null)
                .start()
        })
        .start()
}

// ---------------------------------------------------------------- apps

internal fun MainActivity.loadApps() {
    all.clear()
    apps.clear()
    otherApps.clear()
    hiddenApps.clear()
    val scenesLook = Scenes.isScenesLook(this)
    val pm = getPackageManager()
    val pkgs = HashSet<String?>()
    addResolved(pm!!, Intent.CATEGORY_LEANBACK_LAUNCHER, pkgs, true, scenesLook)
    addResolved(pm, Intent.CATEGORY_LAUNCHER, pkgs, false, scenesLook)
    if (!pkgs.contains(TV_SETTINGS)) addSettingsEntry(pm)
    if (com.techgenius.tvoslauncher.present.Presenter.enabled(this)) addPresentEntry()
    inputs = Inputs.list(this)
    if (
        Inputs.showCard(this) &&
            (!inputs.isEmpty() ||
                ControlPanelOverlay.hasCustomAction(this, ControlPanelOverlay.ACTION_INPUTS))
    ) {
        addInputsEntry()
    }
    for (e in all.values) {
        if (CustomMedia.hasCustomAppIcon(this, e!!.key, e.pkg)) {
            val cIcon = CustomMedia.getCustomAppIcon(this, e.key, e.pkg)
            if (cIcon != null && !cIcon.isRecycled()) {
                e.icon = BitmapDrawable(getResources(), cIcon)
                if (!scenesLook) {
                    e.banner =
                        BitmapDrawable(
                            getResources(),
                            CustomMedia.buildClassicBannerFromCustomIcon(cIcon, e.color),
                        )
                }
                continue
            }
        }
        if (!scenesLook && (e.banner == null || TVOS_CARD_PKGS.contains(e.pkg))) {
            e.banner = BitmapDrawable(getResources(), tvosCard(e))
        }
    }

    val hidden = prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())
    val other = prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())
    val pool = LinkedHashMap<String?, AppEntry?>()
    for (e in all.values) {
        if (hidden!!.contains(e!!.key) || (e.pkg != null && hidden.contains(e.pkg))) {
            hiddenApps.add(e)
        } else if (other!!.contains(e.key) || (e.pkg != null && other.contains(e.pkg))) {
            otherApps.add(e)
        } else {
            pool.put(e.key, e)
        }
    }
    Collections.sort<AppEntry?>(
        hiddenApps,
        { x, y -> x!!.label!!.compareTo(y!!.label!!, ignoreCase = true) },
    )
    Collections.sort<AppEntry?>(
        otherApps,
        { x, y -> x!!.label!!.compareTo(y!!.label!!, ignoreCase = true) },
    )

    for (key in
        prefs!!
            .getString(PREF_ORDER, "")!!
            .split((",").toRegex())
            .dropLastWhile({ it.isEmpty() })
            .toTypedArray()) {
        val e = pool.remove(key)
        if (e != null) apps.add(e)
    }
    val rest = ArrayList<AppEntry?>(pool.values)
    Collections.sort<AppEntry?>(
        rest,
        { x, y ->
            val px = priority(x!!)
            val py = priority(y!!)
            if (px != py) Integer.compare(px, py)
            else x.label!!.compareTo(y.label!!, ignoreCase = true)
        },
    )
    apps.addAll(rest)
    // Inputs starts as the first card in the dock until it is moved.
    if (
        !Arrays.asList<String?>(
                *prefs!!
                    .getString(PREF_ORDER, "")!!
                    .split((",").toRegex())
                    .dropLastWhile({ it.isEmpty() })
                    .toTypedArray()
            )
            .contains(INPUTS_KEY)
    ) {
        for (i in apps.indices) {
            if (INPUTS_KEY == apps.get(i)!!.key) {
                apps.add(0, apps.removeAt(i))
                break
            }
        }
    }
}

internal fun MainActivity.setOtherApp(a: AppEntry?, toOther: Boolean) {
    if (a == null) return
    val other = HashSet<String?>(prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())!!)
    val hidden = HashSet<String?>(prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())!!)
    if (toOther) {
        other.add(a.key)
        hidden.remove(a.key)
        if (a.pkg != null) hidden.remove(a.pkg)
    } else {
        other.remove(a.key)
        if (a.pkg != null) other.remove(a.pkg)
        hidden.remove(a.key)
        if (a.pkg != null) hidden.remove(a.pkg)
    }
    prefs!!
        .edit()!!
        .putStringSet(PREF_OTHER, other)!!
        .putStringSet(PREF_HIDDEN, hidden)!!
        .apply()
    val i = focusedIndex
    loadApps()
    if (!toOther) {
        // Ensure restored app sits in the first dock row (top 10 non-settings apps)
        ensureInFirstDockRow(a.key)
    }
    if (folderMode && otherApps.isEmpty()) folderMode = false
    buildGrid()
    shelfEntry = null
    if (!Scenes.isScenesLook(this)) {
        focusIndex(Math.min(i, Math.max(0, shown.size - 1)))
    }
    toast(
        if (toOther)
            I18n.resourceString(this, R.string.message_app_moved_to_other_apps, a.label)
        else I18n.resourceString(this, R.string.message_app_back_home, a.label)
    )
}

internal fun MainActivity.ensureInFirstDockRow(key: String?) {
    if (key == null) return
    var curIdx = -1
    var dockPos = 0
    var tenthRealIdx = -1
    for (idx in apps.indices) {
        val e = apps.get(idx)
        if (SETTINGS_KEY == e!!.key || TV_SETTINGS == e.pkg) continue
        if (dockPos == 9) tenthRealIdx = idx
        if (key == e.key) {
            curIdx = idx
            if (dockPos < 10) return // Already on first dock row!
        }
        dockPos++
    }
    if (curIdx >= 0 && tenthRealIdx >= 0 && curIdx > tenthRealIdx) {
        val moved = apps.removeAt(curIdx)
        apps.add(tenthRealIdx, moved)
        saveOrder()
    }
}

/**
 * One Control Center tile: glass with glyph (+ title / live status). Square tiles stack the
 * glyph over the title; capsules put the glyph left of two lines; circles are glyph-only.
 * Focus: the glass lights up and the tile lifts.
 */
internal fun MainActivity.ccTile(
    panel: FrameLayout?,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    glyph: String?,
    title: String?,
    status: Status?,
    square: Boolean,
    click: View.OnClickListener?,
): View? {
    val circle = title == null
    val radius = if (circle) h / 2f else if (square) dp(26f).toFloat() else h / 2f
    val glass =
        LiquidGlass(radius, 0x24FFFFFF, glassSource, screenW, screenH, unit)
            .adaptive()
            .darker(0x59)
    glass.lens = dp(7f).toFloat()
    val t = LinearLayout(this)
    t.setOrientation(if (square) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL)
    t.setGravity(Gravity.CENTER)
    t.setBackground(glass)
    t.setFocusable(true)
    t.setClickable(true)
    t.setPadding(if (circle) 0 else dp(16f), 0, if (circle) 0 else dp(14f), 0)
    val gs = if (square) dp(54f) else if (circle) dp(30f) else dp(28f)
    val gi = ImageView(this)
    gi.setImageBitmap(Glyphs.get(glyph, gs, if (glyph == "wifi") -0xf57b01 else Color.WHITE))
    t.addView(gi, LinearLayout.LayoutParams(gs, gs))
    var sub: TextView? = null
    val titleRef = arrayOf<TextView?>(null)
    if (!circle) {
        val texts = LinearLayout(this)
        texts.setOrientation(LinearLayout.VERTICAL)
        texts.setGravity(if (square) Gravity.CENTER_HORIZONTAL else Gravity.START)
        val tt = text(if (square) 13.5f else 13f, Ui.font(this, "medium"), 1f)
        titleRef[0] = tt
        tt!!.setText(title)
        tt.setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), -0x67000000)
        tt.setMaxLines(2)
        texts.addView(tt)
        if (status != null) {
            sub = text(11.5f, Ui.font(this, "regular"), 0.85f)
            sub!!.setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), -0x67000000)
            sub.setText(status.get())
            sub.setSingleLine(true)
            sub.setEllipsize(TextUtils.TruncateAt.END)
            texts.addView(sub)
        }
        val tlp =
            LinearLayout.LayoutParams(
                if (square) ViewGroup.LayoutParams.WRAP_CONTENT else 0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                if (square) 0f else 1f,
            )
        if (square) tlp.topMargin = dp(12f) else tlp.leftMargin = dp(10f)
        t.addView(texts, tlp)
    }
    val subRef = sub
    // Focused (tvOS): the tile turns solid white with a dark glyph and text.
    val white = GradientDrawable()
    white.setCornerRadius(radius)
    white.setColor(-0x8000001)
    val glyphColor = if (glyph == "wifi") -0xf57b01 else Color.WHITE
    t.setOnFocusChangeListener({ v, has ->
        t.setBackground(if (has) white else glass)
        gi.setImageBitmap(
            Glyphs.get(
                glyph,
                gs,
                if (has) (if (glyph == "wifi") -0xf57b01 else -0xeeeeec) else glyphColor,
            )
        )
        val tt = titleRef[0]
        if (tt != null) {
            tt.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            tt.setShadowLayer(
                (if (has) 0 else dp(4f)).toFloat(),
                0f,
                (if (has) 0 else dp(1f)).toFloat(),
                -0x67000000,
            )
        }
        if (subRef != null) {
            subRef.setTextColor(if (has) -0x4ceeeeec else Color.WHITE)
            subRef.setShadowLayer(
                (if (has) 0 else dp(4f)).toFloat(),
                0f,
                (if (has) 0 else dp(1f)).toFloat(),
                -0x67000000,
            )
        }
        if (
            memBarFill != null &&
                memBarFill!!.getParent() != null &&
                v === (memBarFill!!.getParent() as View).getParent()!!.getParent()
        ) {
            ((memBarFill!!.getParent() as View).getBackground() as GradientDrawable).setColor(
                if (has) 0x33111114 else 0x40FFFFFF
            )
            (memBarFill!!.getBackground() as GradientDrawable).setColor(
                if (has) -0xeeeeec else (if (memoryUsed() > 0.85f) -0x60f6 else Color.WHITE)
            )
        }
        v!!
            .animate()!!
            .scaleX(if (has) 1.06f else 1f)
            .scaleY(if (has) 1.06f else 1f)
            .setDuration(200)
            .setInterpolator(LIFT)
            .start()
    })
    t.setOnClickListener({ v ->
        click!!.onClick(v)
        if (subRef != null && status != null) subRef.setText(status.get())
    })
    val lp = FrameLayout.LayoutParams(w, h)
    lp.leftMargin = x
    lp.topMargin = y
    panel!!.addView(t, lp)
    return t
}

internal fun MainActivity.recentApps(): List<String?>? {
    val l = ArrayList<String?>()
    for (p in
        getSharedPreferences("clean", android.content.Context.MODE_PRIVATE).getString("recent", "")!!.split(",")) {
        if (!p.isEmpty() && Suggestions.installed(this, p)) l.add(p)
    }
    return l
}

internal fun MainActivity.openAllAppsFromShortcut() {
    AllAppsOverlay.showInActivity(this)
}

/** Window position of every visible card, keyed by app, for the move animation. */
internal fun MainActivity.tilePositions(): Map<String?, IntArray?>? {
    val m = LinkedHashMap<String?, IntArray?>()
    for (i in tiles.indices) {
        val loc = IntArray(2)
        tiles.get(i)!!.getLocationInWindow(loc)
        m.put(shown.get(i)!!.key, loc)
    }
    return m
}
