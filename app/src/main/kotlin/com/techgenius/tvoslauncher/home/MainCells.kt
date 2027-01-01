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
import com.techgenius.tvoslauncher.MainActivity.Companion.DEFAULT_ORDER
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MainActivity.Companion.FOCUS_SCALE
import com.techgenius.tvoslauncher.MainActivity.Companion.FOLDER_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.INPUTS_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.LIFT
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_HIDDEN
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_ORDER
import com.techgenius.tvoslauncher.MainActivity.Companion.PREF_OTHER
import com.techgenius.tvoslauncher.MainActivity.Companion.PRESENT_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.SETTINGS_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.TV_SETTINGS
import com.techgenius.tvoslauncher.MainActivity.Companion.getCustomAppName
import com.techgenius.tvoslauncher.MainActivity.Companion.tintFrom
import com.techgenius.tvoslauncher.MainActivity.Companion.topShade
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.isAnyEnabled
import com.techgenius.tvoslauncher.dashboard.isShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.PresentIcon
import com.techgenius.tvoslauncher.present.PresentationActivity
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.closeSheet
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.focusDockPreserveState
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.loadWatchCardsForPackage
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.rebuildDock
import com.techgenius.tvoslauncher.scene.showGearSheet
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.makeCell(
    a: AppEntry?,
    index: Int,
    inDock: Boolean,
    cardW: Int,
    cardH: Int,
    cardRadius: Float,
    cellLabelH: Int,
): View? {
    val cell = LinearLayout(this)
    cell.setOrientation(LinearLayout.VERTICAL)
    cell.setClipChildren(false)

    val tile = HomeTiles.tile(this, a!!, cardW == cardH, cardRadius)
    val label = HomeTiles.caption(this, a.label!!)
    label.setAlpha(0f)
    cell.addView(tile, LinearLayout.LayoutParams(cardW, cardH))
    if (!inDock) cell.addView(label, LinearLayout.LayoutParams(cardW, cellLabelH))

    tile.setOnFocusChangeListener({ v, has ->
        if (has) {
            cell.setTranslationZ(dp(10f).toFloat())
            if (moveIndex >= 0) {
                // Rebuilt while moving: appear already lifted, or every step would "pop".
                v!!.setScaleX(FOCUS_SCALE)
                v.setScaleY(FOCUS_SCALE)
                label.setAlpha(1f)
                label.setTranslationY(cardH * (FOCUS_SCALE - 1f) / 2f)
            } else {
                v!!
                    .animate()!!
                    .scaleX(FOCUS_SCALE)
                    .scaleY(FOCUS_SCALE)
                    .setDuration(180)
                    .setInterpolator(LIFT)
                    .start()
                label
                    .animate()!!
                    .alpha(1f)
                    .translationY(cardH * (FOCUS_SCALE - 1f) / 2f)
                    .setDuration(160)
                    .start()
            }
            onTileFocused(index)
        } else {
            cell.setTranslationZ(0f)
            stopSway(v)
            v!!.animate()!!.scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(EASE).start()
            label.animate()!!.alpha(0f).translationY(0f).setDuration(120).start()
        }
    })
    tile.setCameraDistance(9000 * unit)
    tile.setOnClickListener({ v ->
        if (moveIndex >= 0 || launchOverlay != null) return@setOnClickListener
        stopSway(v)
        if (FOLDER_KEY == a.key) {
            enterFolder()
        } else if (SETTINGS_KEY == a.key || TV_SETTINGS == a.pkg) {
            if (sceneHome != null) sceneHome!!.showGearSheet(v) else launchAnimated(v, a)
        } else {
            launchAnimated(v, a)
        }
    })
    tile.setOnLongClickListener({ v ->
        if (moveIndex < 0 && FOLDER_KEY != a.key) showOptions(index)
        true
    })
    tiles.add(tile)
    return cell
}

/**
 * The app's glyph as a flat white shape (tvOS system-icon style): uses the adaptive icon's
 * foreground layer when there is one. Returns null for full-bleed artwork that can't be reduced
 * to a glyph, so it is shown as-is instead of becoming a white blob.
 */
internal fun MainActivity.whiteGlyph(e: AppEntry, size: Int): Bitmap? {
    if (e.icon == null) return null
    var d = e.icon
    var zoom = 1f
    if (Build.VERSION.SDK_INT >= 26 && d is android.graphics.drawable.AdaptiveIconDrawable) {
        val fg = (d as android.graphics.drawable.AdaptiveIconDrawable).getForeground()
        if (fg != null) {
            d = fg
            zoom = 1.5f // adaptive foregrounds keep the glyph in the centre 2/3
        }
    }
    val big = Math.round(size * zoom)
    val full = Bitmap.createBitmap(big, big, Bitmap.Config.ARGB_8888)
    val old = d!!.copyBounds()
    d.setBounds(0, 0, big, big)
    d.draw(Canvas(full))
    d.setBounds(old)
    val g = Bitmap.createBitmap(full, (big - size) / 2, (big - size) / 2, size, size)
    val px = IntArray(size * size)
    g.getPixels(px, 0, size, 0, 0, size, size)
    var solid = 0
    for (v in px) if (Color.alpha(v) > 128) solid++
    if (solid > px.size * 0.6f || solid < px.size * 0.02f) return null
    for (i in px.indices) px[i] = (Color.alpha(px[i]) shl 24) or 0xFFFFFF
    val out = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    if (g != full) g.recycle()
    full.recycle()
    return out
}

/** Fine monochrome noise, tiled over glass to give it a frosted texture. */
internal fun MainActivity.grain(): Bitmap {
    if (grainBitmap != null) return grainBitmap!!
    val n = 96
    val px = IntArray(n * n)
    val rnd = java.util.Random(7)
    for (i in px.indices) {
        val a = rnd.nextInt(14)
        px[i] = if (rnd.nextBoolean()) Color.argb(a, 255, 255, 255) else Color.argb(a, 0, 0, 0)
    }
    grainBitmap = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
    return grainBitmap!!
}

/** Outline whose corner radius can be changed while animating (radius[0]). */
internal fun MainActivity.roundedOutline(r: FloatArray?): ViewOutlineProvider {
    return object : ViewOutlineProvider() {
        public override fun getOutline(v: View?, o: Outline?) {
            o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), r!![0])
        }
    }
}

/**
 * Darkening for legibility (left side for the text, bottom for the dock), painted into the
 * artwork once when it loads, so the GPU draws one full-screen image instead of three layers.
 */
internal fun MainActivity.bakeScrims(src: Bitmap?): Bitmap? {
    if (src == null) return null
    val b = if (src.isMutable()) src else src.copy(Bitmap.Config.ARGB_8888, true)
    if (b != src) src.recycle()
    val w = b!!.getWidth()
    val h = b.getHeight()
    val c = Canvas(b)
    val p = Paint(Paint.DITHER_FLAG)
    p.setShader(
        LinearGradient(
            0f,
            0f,
            w * 0.75f,
            0f,
            intArrayOf(-0x34000000, 0x66000000, 0x00000000),
            null,
            Shader.TileMode.CLAMP,
        )
    )
    c.drawRect(0f, 0f, w * 0.75f, h.toFloat(), p)
    p.setShader(
        LinearGradient(
            0f,
            0f,
            0f,
            h.toFloat(),
            intArrayOf(0x14000000, 0x40000000, -0x4d000000),
            null,
            Shader.TileMode.CLAMP,
        )
    )
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    topShade(c, w, h)
    return b
}

internal fun MainActivity.setShelfMode(mode: String) {
    if (mode == shelfMode) return
    shelfMode = mode
    Profiles.homePrefs(this)!!.edit()!!.putString("shelf_mode", mode)!!.apply()
    styleTabs()
    heroItems = ArrayList<Suggestions.Item?>()
    heroIndex = 0
    heroVersion = -1
    heroFront!!.setImageDrawable(null)
    heroBack!!.setImageDrawable(null)
    setHeroShown(false)
    loadHero()
}

/**
 * Continue Watching can be switched off per profile (Settings -> Continue Watching); on by
 * default.
 */
internal fun MainActivity.cwEnabled(): Boolean {
    return Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
}

/** The tab bar only appears when there are two things to switch between. */
internal fun MainActivity.tabsShown(): Boolean {
    return false // one carousel mixes everything; no Suggestions / Continue Watching tabs
}

internal fun MainActivity.continueMode(): Boolean {
    return "continue" == shelfMode
}

internal fun MainActivity.scheduleAdvance() {
    handler.removeCallbacks(heroAdvance)
    if (continueMode()) return // Up Next stays put
    var sec = Suggestions.advanceSeconds(this)
    if (sec > 0 && heroIsNews()) sec = Math.max(sec, 15) // time to read a story
    if (sec > 0 && heroShown && resumed) handler.postDelayed(heroAdvance, sec * 1000L)
}

internal fun MainActivity.refreshClassicDashboard() {
    if (shelfView != null) {
        rebuildClassicDashboardBox(shelfView)
        syncClassicTopShelfForIndex(focusedIndex)
    }
}

internal fun MainActivity.syncClassicTopShelfForIndex(index: Int) {
    if (Scenes.isScenesLook(this) || folderMode) {
        activeClassicCwPkg = null
        hideClassicCw()
        hideClassicDashboard()
        return
    }
    if (statusFocused() || (weatherCard != null && weatherCard!!.isFocused())) {
        onClassicNonAppFocused()
        return
    }
    // Do not show Continue Watching for apps below the dock row
    if (index >= Math.max(1, currentDockCols)) {
        activeClassicCwPkg = null
        hideClassicCw()
        if (HomeDashboard.isShowWhenNoCw(this)) {
            showClassicDashboard()
        } else {
            hideClassicDashboard()
        }
        return
    }
    val a = if ((index >= 0 && index < shown.size)) shown.get(index) else null
    if (
        (a == null ||
            isSettings(a) ||
            FOLDER_KEY == a.key ||
            INPUTS_KEY == a.key ||
            a.pkg == null ||
            a.pkg!!.isEmpty())
    ) {
        onClassicNonAppFocused()
        return
    }
    if (!cwEnabled()) {
        activeClassicCwPkg = null
        hideClassicCw()
        if (HomeDashboard.isShowWhenNoCw(this)) {
            showClassicDashboard()
        } else {
            hideClassicDashboard()
        }
        return
    }
    showClassicCwForPackage(a.pkg)
}

internal fun MainActivity.showClassicDashboard() {
    if (!HomeDashboard.isAnyEnabled(this) || folderMode) {
        hideClassicDashboard()
        return
    }
    if ((classicDashboardBox == null || classicDashboardCards.isEmpty()) && shelfView != null) {
        rebuildClassicDashboardBox(shelfView)
    }
    if (classicDashboardBox == null || classicDashboardCards.isEmpty()) return
    classicDashboardBox!!.animate()!!.cancel()
    if (classicDashboardBox!!.getVisibility() != View.VISIBLE) {
        classicDashboardBox!!.setVisibility(View.VISIBLE)
        classicDashboardBox!!.setAlpha(0f)
        classicDashboardBox!!.setTranslationY(dp(8f).toFloat())
    }
    classicDashboardBox!!
        .animate()!!
        .alpha(1f)
        .translationY(0f)
        .setDuration(210)
        .setInterpolator(EASE)
        .start()
}

internal fun MainActivity.hideClassicDashboard() {
    if (classicDashboardBox == null || classicDashboardBox!!.getVisibility() != View.VISIBLE)
        return
    classicDashboardBox!!.animate()!!.cancel()
    classicDashboardBox!!.setAlpha(0f)
    classicDashboardBox!!.setVisibility(View.GONE)
}

internal fun MainActivity.hideClassicCw() {
    classicCwLoadGen++
    if (classicCwBox == null || classicCwBox!!.getVisibility() != View.VISIBLE) return
    classicCwBox!!.animate()!!.cancel()
    classicCwBox!!.setAlpha(0f)
    classicCwBox!!.setVisibility(View.GONE)
}

internal fun MainActivity.showClassicCwForPackage(pkg: String?) {
    if (sceneHome == null || classicCwBox == null || pkg == null || pkg.isEmpty()) {
        hideClassicCw()
        if (HomeDashboard.isShowWhenNoCw(this)) showClassicDashboard()
        else hideClassicDashboard()
        return
    }
    if (!cwEnabled()) {
        activeClassicCwPkg = null
        hideClassicCw()
        if (HomeDashboard.isShowWhenNoCw(this)) showClassicDashboard()
        else hideClassicDashboard()
        return
    }
    if (
        pkg == activeClassicCwPkg &&
            classicCwBox!!.getVisibility() == View.VISIBLE &&
            !classicCwCards.isEmpty()
    ) {
        hideClassicDashboard()
        return
    }
    if (!HomeDashboard.isShowWhenNoCw(this)) {
        hideClassicDashboard()
    }
    activeClassicCwPkg = pkg
    val gen = ++classicCwLoadGen
    io.execute({
        val list = sceneHome!!.loadWatchCardsForPackage(pkg)
        handler.post({
            if (
                gen != classicCwLoadGen ||
                    pkg != activeClassicCwPkg ||
                    folderMode ||
                    Scenes.isScenesLook(this)
            ) {
                return@post
            }
            val restoreSlot = pendingClassicCwFocusSlot
            pendingClassicCwFocusSlot = -1
            classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
            classicCwRow!!.removeAllViews()
            classicCwCards.clear()
            if (list.isEmpty()) {
                classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
                classicCwBox!!.animate()!!.cancel()
                classicCwBox!!.setAlpha(0f)
                classicCwBox!!.setVisibility(View.GONE)
                if (HomeDashboard.isShowWhenNoCw(this)) {
                    showClassicDashboard()
                } else {
                    hideClassicDashboard()
                }
                if (restoreSlot >= 0) {
                    focusIndex(focusedIndex)
                }
                return@post
            }
            hideClassicDashboard()
            if (classicCwHeader != null) {
                classicCwHeader!!.setText(
                    I18n.resourceString(this, R.string.text_continue_watching_5df929)
                )
            }
            val cardW = dp(SceneHome.SHELF_CARD_W_DP)
            val cardH = dp(SceneHome.SHELF_CARD_H_DP)
            val cardGap = dp(SceneHome.SHELF_CARD_GAP_DP)
            var idx = 0
            while (idx < list.size && idx < SceneHome.MAX_SHELF_ITEMS) {
                val cardIndex = idx
                val item = list.get(idx)
                val card =
                    sceneHome!!.buildWatchCard(
                        item,
                        cardIndex,
                        cardW,
                        cardH,
                        { v, has ->
                            if (has && classicCwScroll != null) {
                                val scrollX = Math.max(0, v!!.getLeft() - dp(32f))
                                classicCwScroll!!.smoothScrollTo(scrollX, 0)
                            }
                        },
                    )
                val clp = LinearLayout.LayoutParams(cardW, cardH)
                if (idx > 0) clp.leftMargin = cardGap
                classicCwRow!!.addView(card, clp)
                classicCwCards.add(card)
                idx++
            }
            if (classicCwScroll != null) classicCwScroll!!.scrollTo(0, 0)
            classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
            if (restoreSlot >= 0 && !classicCwCards.isEmpty()) {
                classicCwCards
                    .get(Math.min(restoreSlot, classicCwCards.size - 1))!!
                    .requestFocus()
            }
            classicCwBox!!.animate()!!.cancel()
            if (classicCwBox!!.getVisibility() != View.VISIBLE) {
                classicCwBox!!.setVisibility(View.VISIBLE)
                classicCwBox!!.setAlpha(0f)
                classicCwBox!!.setTranslationY(dp(8f).toFloat())
            }
            classicCwBox!!
                .animate()!!
                .alpha(1f)
                .translationY(0f)
                .setDuration(210)
                .setInterpolator(EASE)
                .start()
        })
    })
}

/** Slow elliptical tilt of the focused card with the highlight drifting against it. */
internal fun MainActivity.startSway(v: View?, glare: View?) {
    if (moveIndex >= 0 || !v!!.hasFocus() && !v.isFocused()) return
    stopSway(swayView)
    swayView = v
    sway = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat())
    sway!!.setDuration(5200)
    sway!!.setRepeatCount(ValueAnimator.INFINITE)
    sway!!.setInterpolator(android.view.animation.LinearInterpolator())
    sway!!.addUpdateListener({ an ->
        val t = an.getAnimatedValue() as Float
        val sin = Math.sin(t.toDouble()).toFloat()
        val cos = Math.cos(t.toDouble()).toFloat()
        v.setRotationY(2.2f * sin)
        v.setRotationX(-1.4f * cos)
    })
    sway!!.start()
}

internal fun MainActivity.stopSway(v: View?) {
    if (sway != null && (v == null || v === swayView)) {
        sway!!.cancel()
        sway = null
        if (swayView != null) {
            swayView!!.animate()!!.rotationX(0f).rotationY(0f).setDuration(160).start()
        }
        swayView = null
    }
}

internal fun MainActivity.showLaunchDim() {
    prepareForAppLaunch()
    if (launchDimView != null) {
        launchDimView!!.animate()!!.cancel()
        launchDimView!!.setVisibility(View.VISIBLE)
        launchDimView!!.setAlpha(0f)
        launchDimView!!
            .animate()!!
            .withLayer()
            .alpha(1f)
            .setDuration(150)
            .setInterpolator(EASE)
            .start()
    }
}

internal fun MainActivity.clearLaunchDim() {
    if (launchDimView != null) {
        launchDimView!!.animate()!!.cancel()
        launchDimView!!.setAlpha(0f)
        launchDimView!!.setVisibility(View.GONE)
    }
}

/** Coming back to Home after a launch: the card fades away and the grid zooms back in. */
internal fun MainActivity.finishLaunchReturn() {
    val ov = launchOverlay
    val tile = launchTile
    launchOverlay = null
    launchTile = null
    if (ov == null) return
    handler.removeCallbacksAndMessages(null)

    scroll!!.setScaleX(1.06f)
    scroll!!.setScaleY(1.06f)
    scroll!!
        .animate()!!
        .withLayer()
        .scaleX(1f)
        .scaleY(1f)
        .alpha(1f)
        .setDuration(420)
        .setInterpolator(EASE)
        .setUpdateListener(null)
        .withEndAction(Runnable({ this.invalidateGlass() }))
        .start()
    clockBox!!.animate()!!.alpha(clockAlpha()).setDuration(420).start()
    switcher!!.animate()!!.alpha(if (folderMode) 0f else clockAlpha()).setDuration(420).start()
    weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(420).start()
    if (tile != null) tile.animate()!!.alpha(1f).setDuration(300).start()
    ov.animate()!!
        .withLayer()
        .alpha(0f)
        .scaleX(0.96f)
        .scaleY(0.96f)
        .setDuration(300)
        .setListener(
            object : AnimatorListenerAdapter() {
                public override fun onAnimationEnd(animation: Animator) {
                    root!!.removeView(ov)
                }
            }
        )
        .start()
    if (tile != null) tile.requestFocus()
}

/** Colour along the banner's edges, so the zoomed card blends with the banner art. */
internal fun MainActivity.edgeColor(a: AppEntry?): Int {
    val b = backdropSharp(a!!, 96, 54)
    val w = b!!.getWidth() - 3
    val h = b.getHeight() - 3
    val px =
        intArrayOf(
            b.getPixel(2, 2),
            b.getPixel(w, 2),
            b.getPixel(2, h),
            b.getPixel(w, h),
            b.getPixel(w / 2, 2),
            b.getPixel(w / 2, h),
        )
    var r = 0
    var g = 0
    var bl = 0
    for (p in px) {
        r += Color.red(p)
        g += Color.green(p)
        bl += Color.blue(p)
    }
    b.recycle()
    return Color.rgb(r / px.size, g / px.size, bl / px.size)
}

internal fun MainActivity.selectStrip(index: Int) {
    for (i in 0 until heroStrip!!.getChildCount()) {
        val v = heroStrip!!.getChildAt(i)
        val on = i == index
        v!!
            .animate()!!
            .scaleX(if (on) 1.12f else 1f)
            .scaleY(if (on) 1.12f else 1f)
            .alpha(if (on) 1f else 0.6f)
            .setDuration(220)
            .setInterpolator(LIFT)
            .start()
    }
}

internal fun MainActivity.copyOf(d: Drawable): Drawable? {
    val cs = d.getConstantState()
    return if (cs != null) cs.newDrawable(getResources()).mutate() else d
}

internal fun MainActivity.goTop() {
    if (Scenes.isScenesLook(this) && sceneHome != null) {
        if (sceneHome!!.isSheetOpen) sceneHome!!.closeSheet()
        sceneHome!!.focusDockPreserveState(sceneHome!!.focusedDockIdx)
        return
    }
    focusIndex(focusedIndex)
}

internal fun MainActivity.backdropSharp(e: AppEntry, w: Int, h: Int): Bitmap? {
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(if (e.banner != null) -0xe3e3e2 else e.color)
    val d = if (e.banner != null) e.banner else e.icon
    if (d != null) {
        val old = d.copyBounds()
        if (e.banner != null) {
            d.setBounds(0, 0, w, h)
        } else {
            val s = h * 6 / 10
            d.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
        }
        d.draw(c)
        d.setBounds(old)
    }
    return b
}

/** Fallback Settings tile for TVs whose settings app has no launcher entry. */
internal fun MainActivity.addSettingsEntry(pm: PackageManager) {
    val s = AppEntry()
    s.key = SETTINGS_KEY
    s.pkg = TV_SETTINGS
    s.defaultLabel = I18n.resourceString(this, R.string.text_settings)
    s.label = getCustomAppName(this, s.key, s.pkg, s.defaultLabel)
    s.system = true
    s.launch = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        s.banner = pm.getApplicationBanner(s.pkg!!)
        s.icon = pm.getApplicationIcon(s.pkg!!)
    } catch (e: PackageManager.NameNotFoundException) {
        s.icon = getDrawable(android.R.drawable.ic_menu_preferences)
    }

    s.color = -0xc5c5c4
    all.put(s.key, s)
}

internal fun MainActivity.priority(e: AppEntry): Int {
    if (INPUTS_KEY == e.key) return -1
    if (isSettings(e)) return 2000
    if (PRESENT_KEY == e.key) return 1999
    val i = DEFAULT_ORDER.indexOf(e.pkg)
    return if (i >= 0) i else 1000
}

internal fun MainActivity.isSettings(e: AppEntry): Boolean {
    return SETTINGS_KEY == e.key || TV_SETTINGS == e.pkg || PRESENT_KEY == e.key
}

/** Inputs card: a graphite tvOS-style card with the input glyph; OK opens the input picker. */
internal fun MainActivity.addInputsEntry() {
    val e = AppEntry()
    e.key = INPUTS_KEY
    e.pkg = getPackageName()
    e.defaultLabel = I18n.resourceString(this, R.string.text_inputs)
    e.label = getCustomAppName(this, e.key, null, e.defaultLabel)
    e.system = true
    e.color = -0xb7b7b6
    val w = 360
    val h = 216
    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    p.setShader(
        LinearGradient(0f, 0f, 0f, h.toFloat(), -0x91918d, -0xd3d3d2, Shader.TileMode.CLAMP)
    )
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
    val g = Glyphs.get("input", (h * 0.5f).toInt(), Color.WHITE)
    c.drawBitmap(g!!, (w - g.getWidth()) / 2f, (h - g.getHeight()) / 2f, null)
    e.banner = BitmapDrawable(getResources(), b)
    e.icon = e.banner
    all.put(e.key, e)
}

/** Presentation tile (shown while Presentation mode is on): tvOS-style card. */
internal fun MainActivity.addPresentEntry() {
    val e = AppEntry()
    e.key = PRESENT_KEY
    e.pkg = getPackageName()
    e.defaultLabel = I18n.resourceString(this, R.string.text_presentation)
    e.label = getCustomAppName(this, e.key, null, e.defaultLabel)
    e.system = true
    e.color = -0xbc8f01
    e.launch =
        Intent(this, com.techgenius.tvoslauncher.present.PresentationActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val b = com.techgenius.tvoslauncher.present.PresentIcon.banner(360, 216)
    e.banner = BitmapDrawable(getResources(), b)
    e.icon = e.banner
    all.put(e.key, e)
}

internal fun MainActivity.addResolved(
    pm: PackageManager,
    category: String?,
    pkgs: MutableSet<String?>?,
    leanback: Boolean,
    scenesLook: Boolean,
) {
    val q = Intent(Intent.ACTION_MAIN).addCategory(category)
    for (ri in pm.queryIntentActivities(q, 0)) {
        val ai = ri!!.activityInfo
        if (ai!!.packageName == getPackageName() || pkgs!!.contains(ai.packageName)) continue
        val e = AppEntry()
        val cn = ComponentName(ai.packageName, ai.name)
        e.pkg = ai.packageName
        e.key = cn.flattenToShortString()
        e.defaultLabel =
            if (TV_SETTINGS == e.pkg) I18n.resourceString(this, R.string.text_settings)
            else ri.loadLabel(pm).toString()
        e.label = getCustomAppName(this, e.key, e.pkg, e.defaultLabel)
        e.banner = if ((leanback && !scenesLook)) ai.loadBanner(pm) else null
        e.icon = ri.loadIcon(pm)
        e.color = tintFrom(e.icon)
        e.system = (ai.applicationInfo!!.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        val launch =
            Intent(Intent.ACTION_MAIN)
                .setComponent(cn)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                )
        if (leanback) launch.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        e.launch = launch
        all.put(e.key, e)
        pkgs.add(e.pkg)
    }
}

internal fun MainActivity.reload(focusKey: String?) {
    loadApps()
    if (folderMode && otherApps.isEmpty()) folderMode = false
    if (!Scenes.isScenesLook(this)) {
        buildGrid()
    }
    if (sceneHome != null) sceneHome!!.rebuildDock()
    shelfEntry = null
    if (Scenes.isScenesLook(this) && sceneHome != null) {
        sceneHome!!.focusDock(
            Math.min(sceneHome!!.focusedDockIdx, Math.max(0, sceneHome!!.dockTiles.size - 1))
        )
    } else {
        val i = if (focusKey == null) -1 else indexOfKey(focusKey)
        focusIndex(if (i >= 0) i else Math.min(focusedIndex, Math.max(0, shown.size - 1)))
    }
}

internal fun MainActivity.saveOrder() {
    val sb = StringBuilder()
    for (e in apps) {
        if (sb.length > 0) sb.append(',')
        sb.append(e!!.key)
    }
    prefs!!.edit()!!.putString(PREF_ORDER, sb.toString())!!.apply()
}

internal fun MainActivity.setHidden(a: AppEntry?, hide: Boolean) {
    if (a == null) return
    val hidden = HashSet<String?>(prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())!!)
    val other = HashSet<String?>(prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())!!)
    if (hide) {
        hidden.add(a.key)
        other.remove(a.key)
        if (a.pkg != null) other.remove(a.pkg)
    } else {
        hidden.remove(a.key)
        if (a.pkg != null) hidden.remove(a.pkg)
        other.remove(a.key)
        if (a.pkg != null) other.remove(a.pkg)
    }
    prefs!!
        .edit()!!
        .putStringSet(PREF_HIDDEN, hidden)!!
        .putStringSet(PREF_OTHER, other)!!
        .apply()
    val i = focusedIndex
    loadApps()
    if (folderMode && otherApps.isEmpty()) folderMode = false
    buildGrid()
    shelfEntry = null
    if (!Scenes.isScenesLook(this)) {
        focusIndex(Math.min(i, Math.max(0, shown.size - 1)))
    }
    toast(
        if (hide) I18n.resourceString(this, R.string.message_app_hidden, a.label)
        else I18n.resourceString(this, R.string.message_app_back_home, a.label)
    )
}

internal fun MainActivity.registerPackageReceiver() {
    pkgReceiver =
        object : BroadcastReceiver() {
            public override fun onReceive(c: Context?, i: Intent?) {
                handler.removeCallbacks(reloadRun)
                handler.postDelayed(reloadRun, 600)
            }
        }
    val f = IntentFilter()
    f.addAction(Intent.ACTION_PACKAGE_ADDED)
    f.addAction(Intent.ACTION_PACKAGE_REMOVED)
    f.addAction(Intent.ACTION_PACKAGE_CHANGED)
    f.addAction(Intent.ACTION_PACKAGE_REPLACED)
    f.addDataScheme("package")
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED)
    } else {
        registerReceiver(pkgReceiver, f)
    }
}

internal fun MainActivity.showOptions(index: Int) {
    val a = shown.get(index)
    val tile = tiles.get(index)
    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()
    labels.add(I18n.resourceString(this, R.string.text_open_4f0000))
    actions.add({ launchAnimated(tile, a!!) })
    if (FOLDER_KEY != a!!.key) {
        labels.add(I18n.resourceString(this, R.string.text_rename_f9a6a6))
        actions.add({ promptRenameApp(a, { reload(a.key) }) })
        labels.add(I18n.resourceString(this, R.string.text_change_app_icon))
        actions.add({ promptChangeAppIcon(a, { reload(a.key) }) })
    }
    if (folderMode) {
        labels.add(I18n.resourceString(this, R.string.text_show_on_home_screen))
        actions.add({ setOtherApp(a, false) })
        if (!isSettings(a)) {
            labels.add(I18n.resourceString(this, R.string.text_hide))
            actions.add({ setHidden(a, true) })
        }
    } else {
        labels.add(I18n.resourceString(this, R.string.text_move))
        actions.add({ startMove(index) })
        if (!isSettings(a)) {
            labels.add(I18n.resourceString(this, R.string.text_move_to_other_apps))
            actions.add({ setOtherApp(a, true) })
            labels.add(I18n.resourceString(this, R.string.text_hide))
            actions.add({ setHidden(a, true) })
        }
    }
    val uninstLabel = I18n.resourceString(this, R.string.text_uninstall_3fd78c)
    if (!isSettings(a) && INPUTS_KEY != a.key) {
        labels.add(I18n.resourceString(this, R.string.text_app_info_c575c9))
        actions.add({
            startSafe(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.pkg!!),
                )
            )
        })
        if (!a.system) {
            labels.add(uninstLabel)
            actions.add({
                startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
            })
        }
    }
    if (!folderMode) {
        labels.add(I18n.resourceString(this, R.string.text_reset_layout))
        actions.add({
            prefs!!.edit()!!.remove(PREF_ORDER)!!.apply()
            reload(a.key)
        })
    }
    showMenu(tile, a.label, labels, actions, labels.indexOf(uninstLabel))
}

/** Apps opened from Home recently, newest first (Android hides other apps' processes). */
internal fun MainActivity.noteLaunched(pkg: String?) {
    if (pkg == null || pkg == getPackageName()) return
    RecentAppsOverlay.recordAppUsed(this, pkg)
    val l =
        getSharedPreferences("clean", android.content.Context.MODE_PRIVATE)
            .getString("recent", "")
            .orEmpty()
            .split(",")
            .toMutableList()
    l.remove(pkg)
    l.remove("")
    l.add(0, pkg)
    while (l.size > 12) l.removeAt(l.size - 1)
    getSharedPreferences("clean", android.content.Context.MODE_PRIVATE)
        .edit()
        .putString("recent", android.text.TextUtils.join(",", l))
        .apply()
}

internal fun MainActivity.availMem(am: android.app.ActivityManager): Long {
    val mi = android.app.ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    return mi.availMem
}

internal fun MainActivity.dndState(): String? {
    val nm = getSystemService(android.app.NotificationManager::class.java)
    return if (
        nm!!.getCurrentInterruptionFilter() >
            android.app.NotificationManager.INTERRUPTION_FILTER_ALL
    )
        I18n.resourceString(this, R.string.status_on)
    else I18n.resourceString(this, R.string.status_off)
}

internal fun MainActivity.toggleDnd() {
    val svc = MediaWatchService.instance
    if (svc == null) {
        Perms.requestListener(this)
        return
    }
    val nm = getSystemService(android.app.NotificationManager::class.java)
    val on =
        nm!!.getCurrentInterruptionFilter() >
            android.app.NotificationManager.INTERRUPTION_FILTER_ALL
    svc.requestInterruptionFilter(
        if (on) NotificationListenerService.INTERRUPTION_FILTER_ALL
        else NotificationListenerService.INTERRUPTION_FILTER_PRIORITY
    )
}
