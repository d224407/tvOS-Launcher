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
import com.techgenius.tvoslauncher.home.HomeSheets
import com.techgenius.tvoslauncher.home.addBlurredBackdrop
import com.techgenius.tvoslauncher.home.buildGrid
import com.techgenius.tvoslauncher.home.goTop
import com.techgenius.tvoslauncher.home.isSettings
import com.techgenius.tvoslauncher.home.loadApps
import com.techgenius.tvoslauncher.home.promptChangeAppIcon
import com.techgenius.tvoslauncher.home.promptRenameApp
import com.techgenius.tvoslauncher.home.setHidden
import com.techgenius.tvoslauncher.home.setOtherApp
import com.techgenius.tvoslauncher.home.showMenu
import com.techgenius.tvoslauncher.home.startSafe
import com.techgenius.tvoslauncher.media.WatchPopup
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.isOtherPopupShowing(self: WatchPopup?): Boolean {
    for (p in watchPopups) if (p != self && p!!.isShowing) return true
    return false
}

internal fun SceneHome.moveVisibleDockAppToOtherApps(targetApp: MainActivity.AppEntry?) {
    if (targetApp == null) return
    // Collect any implicit overflow apps in homePool beyond the currently visible dock apps
    // so moving 1 visible dock app to Other Apps immediately reduces the dock length by 1 icon!
    val homePool = ArrayList<MainActivity.AppEntry?>()
    for (e in host.apps) {
        if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
            continue
        }
        homePool.add(e)
    }
    val visibleCount = Math.min(currentMaxSingleRowApps, homePool.size)
    if (homePool.size > visibleCount) {
        val overflowToMove =
            ArrayList<MainActivity.AppEntry?>(homePool.subList(visibleCount, homePool.size))
        for (ov in overflowToMove) {
            if (ov !== targetApp) {
                host.setOtherApp(ov, true)
            }
        }
    }
    Scenes.setAppDockRow(host, targetApp.key, 0)
    host.setOtherApp(targetApp, true)
}

/** macOS 26 style "Applications" (App Library) popup modal for Other Apps. */
internal fun SceneHome.showOtherAppsSheet(returnTo: View?) {
    closeSheet()
    sheetReturnFocus = returnTo
    sheetLayer = FrameLayout(host)
    sheetLayer!!.setClickable(true)
    sheetLayer!!.setClipChildren(false)
    sheetLayer!!.setClipToPadding(false)
    host.addBlurredBackdrop(sheetLayer, 0x55000000)
    if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
        shelfBox!!.animate()!!.alpha(0f).setDuration(150).start()
    }
    if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
        dashboardBox!!.animate()!!.alpha(0f).setDuration(150).start()
    }

    // Gather overflow apps from homePool + apps in otherApps
    val homePool = ArrayList<MainActivity.AppEntry?>()
    val seenPkgs = HashSet<String?>()
    for (e in host.apps) {
        if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
            continue
        }
        homePool.add(e)
        if (e.pkg != null) seenPkgs.add(e.pkg)
    }
    val popupApps = ArrayList<MainActivity.AppEntry?>()
    if (homePool.size > currentMaxSingleRowApps) {
        popupApps.addAll(homePool.subList(currentMaxSingleRowApps, homePool.size))
    }
    for (o in host.otherApps) {
        if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) {
            continue
        }
        if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
            popupApps.add(o)
            if (o.pkg != null) seenPkgs.add(o.pkg)
        }
    }
    if (popupApps.isEmpty()) {
        popupApps.addAll(homePool)
    }

    HomeSheets.applications(this, popupApps.filterNotNull())
}

internal fun SceneHome.showOtherAppItemMenu(a: MainActivity.AppEntry?, anchor: View?) {
    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()
    labels.add(I18n.resourceString(host, R.string.text_open_4f0000))
    actions.add({
        closeSheetImmediate()
        openDockApp(anchor, a!!)
    })

    val isOverflowHomeApp = host.apps.contains(a)
    if (isOverflowHomeApp && !host.isSettings(a!!)) {
        labels.add(I18n.resourceString(host, R.string.legacy_error_remove_from_dock_b27d77465c))
        actions.add({
            host.setOtherApp(a, true)
            rebuildDock()
            if (sheetLayer != null) {
                val ret = sheetReturnFocus
                closeSheetImmediate()
                showOtherAppsSheet(ret)
            }
        })
    }

    labels.add(I18n.resourceString(host, R.string.text_show_on_home_screen))
    actions.add({
        if (showAppOnHomeDock(a)) {
            rebuildDock()
            if (sheetLayer != null) {
                val ret = sheetReturnFocus
                closeSheetImmediate()
                showOtherAppsSheet(ret)
            }
        }
    })

    labels.add(I18n.resourceString(host, R.string.text_rename_f9a6a6))
    actions.add({
        host.promptRenameApp(
            a,
            {
                rebuildDock()
                if (sheetLayer != null) {
                    val ret = sheetReturnFocus
                    closeSheetImmediate()
                    showOtherAppsSheet(ret)
                }
            },
        )
    })

    labels.add(I18n.resourceString(host, R.string.text_change_app_icon))
    actions.add({
        host.promptChangeAppIcon(
            a,
            {
                invalidateAppLogoCache(a)
                host.loadApps()
                host.buildGrid()
                rebuildDock()
                if (sheetLayer != null) {
                    val ret = sheetReturnFocus
                    closeSheetImmediate()
                    showOtherAppsSheet(ret)
                }
            },
        )
    })

    if (!host.isSettings(a!!)) {
        labels.add(I18n.resourceString(host, R.string.text_hide))
        actions.add({
            host.setHidden(a, true)
            rebuildDock()
            if (sheetLayer != null) {
                val ret = sheetReturnFocus
                closeSheetImmediate()
                showOtherAppsSheet(ret)
            }
        })
    }

    if (a.pkg != null && !a.key!!.startsWith("demo_app:") && MainActivity.INPUTS_KEY != a.key) {
        labels.add(I18n.resourceString(host, R.string.text_app_info_c575c9))
        actions.add({
            closeSheetImmediate()
            host.startSafe(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.pkg!!),
                )
            )
        })
        if (!a.system) {
            labels.add(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
            actions.add({
                closeSheetImmediate()
                host.startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
            })
        }
    }

    val uninstIdx = labels.indexOf(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
    host.showMenu(anchor, a.label, labels, actions, uninstIdx)
}

// ---------------------------------------------------------------- Gear Popup & Sleep Sheet

internal fun SceneHome.showGearSheet(returnTo: View?) {
    closeSheet()
    sheetReturnFocus = returnTo
    sheetLayer = FrameLayout(host)
    sheetLayer!!.setClickable(true)
    sheetLayer!!.setClipChildren(false)
    sheetLayer!!.setClipToPadding(false)
    if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
        shelfBox!!.animate()!!.alpha(0f).setDuration(150).start()
    }
    if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
        dashboardBox!!.animate()!!.alpha(0f).setDuration(150).start()
    }

    HomeSheets.gear(this, returnTo)
}

internal fun SceneHome.showSleepSheet() {
    closeSheet()
    sheetReturnFocus = moonBtn
    sheetLayer = FrameLayout(host)
    sheetLayer!!.setClickable(true)
    host.addBlurredBackdrop(sheetLayer, -0x78000000)

    HomeSheets.timer(this)
}

internal fun SceneHome.closeSheetImmediate() {
    if (sheetLayer == null) return
    val l = sheetLayer
    sheetLayer = null
    sheetReturnFocus = null
    if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
        shelfBox!!.animate()!!.cancel()
        shelfBox!!.setAlpha(1f)
    }
    if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
        dashboardBox!!.animate()!!.cancel()
        dashboardBox!!.setAlpha(1f)
    }
    l!!.animate()!!.cancel()
    host.root!!.removeView(l)
}

internal fun SceneHome.closeSheet() {
    if (sheetLayer == null) return
    val l = sheetLayer
    sheetLayer = null
    if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
        shelfBox!!.animate()!!.alpha(1f).setDuration(150).start()
    }
    if (dashboardBox != null && dashboardBox!!.getVisibility() == View.VISIBLE) {
        dashboardBox!!.animate()!!.alpha(1f).setDuration(150).start()
    }
    l!!
        .animate()!!
        .alpha(0f)
        .setDuration(150)
        .withEndAction({ host.root!!.removeView(l) })
        .start()
    if (sheetReturnFocus != null && sheetReturnFocus!!.isAttachedToWindow()) {
        sheetReturnFocus!!.requestFocus()
    } else if (Scenes.isScenesLook(host)) {
        focusDock(focusedDockIdx)
    } else {
        host.goTop()
    }
    sheetReturnFocus = null
}
