package com.techgenius.tvoslauncher.scene

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.buildDashboardView
import com.techgenius.tvoslauncher.dashboard.isEnabled
import com.techgenius.tvoslauncher.dashboard.isShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.refreshCardsInPlace
import com.techgenius.tvoslauncher.home.invalidateGlass
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.isSearchShortcutEnabled
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.isWeatherShortcutEnabled
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.clearTransientMemory() {
    shelfThumbs.evictAll()
    for (p in watchPopups) p!!.clearTransientMemory()
    if (dashboardBox != null && dashboardBox!!.getVisibility() != View.VISIBLE) {
        dashboardBox!!.removeAllViews()
        dashboardCards.clear()
    }
}

internal fun SceneHome.refreshWhoBar() {
    if (whoBar == null) return
    whoBar!!.refreshPeople()
}

internal fun SceneHome.refreshSearchBtn() {
    if (searchBtn == null) return
    val show = isSearchShortcutEnabled(host)
    searchBtn!!.setVisibility(if (show) View.VISIBLE else View.GONE)
}

internal fun SceneHome.refreshMoonBtn() {
    if (moonBtn == null) return
    val left = SleepReceiver.timerLeft(host)
    moonBtn!!.countdown =
        if (left > 0) left.toString() + I18n.resourceString(host, R.string.text_m) else ""
}

internal fun SceneHome.refreshDashboard() {
    if (!HomeDashboard.isEnabled(host)) {
        if (dashboardBox != null) dashboardBox!!.removeAllViews()
        dashboardCards.clear()
        hideDashboardImmediate()
        return
    }
    if (isDashboardShowing) {
        populateDashboard(true)
    } else {
        if (dashboardBox != null) dashboardBox!!.removeAllViews()
        dashboardCards.clear()
        syncDashboardIfFocusChanged()
    }
}

internal fun SceneHome.refreshDashboardInPlace() {
    if (!HomeDashboard.isEnabled(host)) {
        if (dashboardBox != null) dashboardBox!!.removeAllViews()
        dashboardCards.clear()
        hideDashboardImmediate()
        return
    }
    if (
        dashboardBox != null && dashboardBox!!.getChildCount() > 0 && !dashboardCards.isEmpty()
    ) {
        HomeDashboard.refreshCardsInPlace(dashboardCards)
        if (!isDashboardShowing) {
            syncDashboardIfFocusChanged()
        }
        return
    }
    syncDashboardIfFocusChanged()
}

internal fun SceneHome.showDashboard() {
    if (
        dashboardBox == null ||
            !HomeDashboard.isEnabled(host) ||
            moreExpanded ||
            moveDockIdx >= 0 ||
            sheetLayer != null
    ) {
        hideDashboard()
        return
    }
    if (
        dashboardBox!!.getVisibility() == View.VISIBLE &&
            !dashboardHiding &&
            !dashboardCards.isEmpty()
    ) {
        return
    }
    if (dashboardBox!!.getChildCount() > 0 && !dashboardCards.isEmpty()) {
        val wasHiding = dashboardHiding
        dashboardHiding = false
        dashboardBox!!.animate()!!.cancel()
        dashboardBox!!.setVisibility(View.VISIBLE)
        if (cwAnimSuppressed()) {
            dashboardBox!!.setAlpha(1f)
            dashboardBox!!.setTranslationY(0f)
        } else {
            if (!wasHiding) {
                dashboardBox!!.setAlpha(0f)
                dashboardBox!!.setTranslationY(dp(8f).toFloat())
            }
            dashboardBox!!
                .animate()!!
                .alpha(1f)
                .translationY(0f)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .withEndAction(null)
                .start()
        }
        return
    }
    populateDashboard(false)
}

internal fun SceneHome.populateDashboard(keepFocus: Boolean) {
    if (dashboardBox == null) return
    val focusedIdx = if (keepFocus) dashboardCards.indexOf(host.getCurrentFocus()) else -1
    dashboardBox!!.removeAllViews()
    dashboardCards.clear()
    val row =
        HomeDashboard.buildDashboardView(
            host,
            host.glassSource,
            host.screenW,
            host.screenH,
            host.unit,
            dashboardCards,
        )
    if (row == null || dashboardCards.isEmpty()) {
        hideDashboardImmediate()
        return
    }
    for (i in dashboardCards.indices) {
        val cardIdx = i
        val card = dashboardCards.get(i)
        val prev = card!!.getOnFocusChangeListener()
        card.setOnFocusChangeListener({ v, has ->
            if (has) focusedDashboardIdx = cardIdx
            if (prev != null) prev.onFocusChange(v, has)
            if (!has) overlay!!.post(Runnable({ this.syncDashboardIfFocusChanged() }))
        })
    }
    if (focusedDashboardIdx >= dashboardCards.size) {
        focusedDashboardIdx = Math.max(0, dashboardCards.size - 1)
    }
    dashboardBox!!.addView(
        row,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    val wasVisible = dashboardBox!!.getVisibility() == View.VISIBLE && !dashboardHiding
    dashboardHiding = false
    dashboardBox!!.animate()!!.cancel()
    dashboardBox!!.setVisibility(View.VISIBLE)
    if (wasVisible || cwAnimSuppressed()) {
        dashboardBox!!.setAlpha(1f)
        dashboardBox!!.setTranslationY(0f)
    } else {
        dashboardBox!!.setAlpha(0f)
        dashboardBox!!.setTranslationY(dp(8f).toFloat())
        dashboardBox!!
            .animate()!!
            .alpha(1f)
            .translationY(0f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .withEndAction(null)
            .start()
    }
    if (focusedIdx >= 0 && !dashboardCards.isEmpty()) {
        dashboardCards.get(Math.min(focusedIdx, dashboardCards.size - 1))!!.requestFocus()
    }
}

internal fun SceneHome.hideDashboard() {
    if (cwAnimSuppressed()) {
        hideDashboardImmediate()
        return
    }
    if (dashboardBox == null || dashboardBox!!.getVisibility() != View.VISIBLE) {
        dashboardHiding = false
        if (dashboardBox != null) {
            dashboardBox!!.setVisibility(View.GONE)
        }
        return
    }
    if (dashboardHiding) return
    dashboardHiding = true
    dashboardBox!!.animate()!!.cancel()
    dashboardBox!!
        .animate()!!
        .alpha(0f)
        .translationY(dp(6f).toFloat())
        .setDuration(130)
        .withEndAction({
            if (dashboardHiding) {
                dashboardHiding = false
                dashboardBox!!.setVisibility(View.GONE)
                dashboardBox!!.setTranslationY(0f)
            }
        })
        .start()
}

internal fun SceneHome.showShelfForPackage(tile: View?, pkg: String?) {
    activeShelfTile = tile
    activeShelfPkg = pkg
    shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
    val cached = pkgWatchCache.get(pkg)
    if (cached != null && !cached.isEmpty()) {
        hideDashboard()
        populateWatchRow(pkg, cached)
    } else if (cached != null) {
        animateShelfOut()
        if (HomeDashboard.isShowWhenNoCw(host)) {
            showDashboard()
        } else {
            hideDashboard()
        }
    } else if (!HomeDashboard.isShowWhenNoCw(host)) {
        hideDashboard()
    }
    val gen = ++shelfLoadGen
    val targetPkg = pkg
    host.io.execute({
        val fresh = loadWatchCardsForPackage(targetPkg)
        pkgWatchCache.put(targetPkg!!, fresh)
        host.handler.post({
            if (gen != shelfLoadGen || targetPkg != activeShelfPkg) return@post
            populateWatchRow(targetPkg, fresh)
        })
    })
}

internal fun SceneHome.hideShelf() {
    // A continue-watching popup took over (or the launcher just resumed): swap instantly.
    if (isAnyPopupShowing || cwAnimSuppressed()) {
        hideShelfImmediate()
        return
    }
    activeShelfTile = null
    activeShelfPkg = null
    animateShelfOut()
}

internal fun SceneHome.invalidateSceneGlass() {
    if (whoBar != null) whoBar!!.invalidate()
    if (weatherBtn != null) weatherBtn!!.invalidate()
    if (searchBtn != null) searchBtn!!.invalidate()
    if (moonBtn != null) moonBtn!!.invalidate()
    if (dockBox != null) dockBox!!.invalidate()
    for (c in shelfCards) c!!.invalidate()
    for (c in dashboardCards) c!!.invalidate()
    for (p in watchPopups) p!!.invalidateGlass()
}

internal fun SceneHome.updateShelfAndDashboardTopMargin() {
    val topPx = shelfTopPx
    if (shelfBox != null && shelfBox!!.getLayoutParams() is FrameLayout.LayoutParams) {
        val slp = shelfBox!!.getLayoutParams() as FrameLayout.LayoutParams?
        if (slp!!.topMargin != topPx) {
            slp.topMargin = topPx
            shelfBox!!.setLayoutParams(slp)
        }
    }
    if (dashboardBox != null && dashboardBox!!.getLayoutParams() is FrameLayout.LayoutParams) {
        val dlp = dashboardBox!!.getLayoutParams() as FrameLayout.LayoutParams?
        val dbTop = dashboardTopPx
        if (dlp!!.topMargin != dbTop) {
            dlp.topMargin = dbTop
            dashboardBox!!.setLayoutParams(dlp)
        }
    }
}

/**
 * Fades the Keep Watching row out while a continue-watching popup sits in front of it. Checks
 * all popups, so moving from one app's tile straight to another's keeps it hidden.
 */
internal fun SceneHome.updateShelfDim() {
    var dim = false
    for (p in watchPopups) dim = dim or p!!.isShowing
    val a = if (dim) 0f else 1f
    if (shelfHeader != null) {
        shelfHeader!!.animate()!!.cancel()
        shelfHeader!!.setAlpha(a)
    }
    if (shelfRow != null) {
        shelfRow!!.animate()!!.cancel()
        shelfRow!!.setAlpha(a)
    }
}

internal fun SceneHome.updateDockTooltip(tile: View?, text: String?) {
    if (dockLabel == null) return
    if (text == null || text.isEmpty() || tile == null || !Scenes.isDockNamesShown(host)) {
        dockLabel!!.setVisibility(View.INVISIBLE)
        return
    }
    dockLabel!!.caption = text
    val lblZ = dp(40f).toFloat()
    if (dockLabel!!.getTranslationZ() != lblZ) dockLabel!!.setTranslationZ(lblZ)
    if (dockBox != null && dockBox!!.getTranslationZ() != 0f) dockBox!!.setTranslationZ(0f)
    if (dockContainer != null) {
        val contZ = dp(24f).toFloat()
        if (dockContainer!!.getTranslationZ() != contZ) dockContainer!!.setTranslationZ(contZ)
    }
    if (dockLabel!!.getVisibility() != View.VISIBLE) {
        dockLabel!!.setVisibility(View.VISIBLE)
    }
    val align = Runnable {
        if (dockBox == null || dockBox!!.getWidth() <= 0 || tile.getWidth() <= 0)
            return@Runnable
        val parent = if ((tile.getParent() is View)) tile.getParent() as View? else null
        val rowLeft = if (parent != null) parent.getLeft() else 0
        val tileCenterInDock =
            rowLeft.toFloat() + tile.getLeft().toFloat() + tile.getWidth() / 2f
        val dockCenter = dockBox!!.getWidth() / 2f
        dockLabel!!.setTranslationX(tileCenterInDock - dockCenter)

        val idx = dockTiles.indexOf(tile)
        val visualRow =
            if ((idx >= 0 && idx < dockTileRowOf.size)) dockTileRowOf.get(idx) else 0
        if (visualRow <= 0 || parent == null) {
            // Row 1: sit cleanly right above the top of the dock
            dockLabel!!.setTranslationY(0f)
        } else {
            // Row 2 / Row 3: float directly above the focused icon itself, always-on-top over
            // upper row icons
            val focusedTileTopInContainer =
                (dockBox!!.getTop() + parent.getTop() + tile.getTop() -
                    tile.getHeight() * 0.065f)
            val targetBottom = focusedTileTopInContainer - dp(4f)
            dockLabel!!.setTranslationY(targetBottom - dockLabel!!.getBottom())
        }
        dockLabel!!.invalidate()
    }
    if (
        (dockBox != null &&
            dockBox!!.getWidth() > 0 &&
            tile.getWidth() > 0 &&
            !dockBox!!.isLayoutRequested() &&
            !tile.isLayoutRequested())
    ) {
        align.run()
    } else if (dockBox != null) {
        dockBox!!.post(align)
    } else {
        tile.post(align)
    }
}

internal fun SceneHome.invalidateAppLogoCache(a: MainActivity.AppEntry?) {
    if (a == null) {
        logoCache.clear()
        return
    }
    if (a.key != null) logoCache.remove(a.key)
    if (a.pkg != null) logoCache.remove(a.pkg)
}

internal fun SceneHome.release() {
    cancelPendingDockFocusSync()
    stopDockWiggle()
    clearTransientMemory()
    for (p in watchPopups) p!!.release()
}

internal fun SceneHome.refreshWeatherBtn() {
    if (weatherBtn == null) return
    val show = isWeatherShortcutEnabled(host) && Weather.enabled(host)
    weatherBtn!!.setVisibility(if (show) View.VISIBLE else View.GONE)
}

internal fun SceneHome.ghostBlock(radius: Float): View {
    val v = View(host)
    val bg = GradientDrawable()
    bg.setCornerRadius(radius)
    bg.setColor(0x2EFFFFFF)
    v.setBackground(bg)
    return v
}
