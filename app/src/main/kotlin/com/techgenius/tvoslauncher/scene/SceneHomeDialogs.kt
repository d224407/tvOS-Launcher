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
import com.techgenius.tvoslauncher.home.buildGrid
import com.techgenius.tvoslauncher.home.isSettings
import com.techgenius.tvoslauncher.home.loadApps
import com.techgenius.tvoslauncher.home.promptChangeAppIcon
import com.techgenius.tvoslauncher.home.promptRenameApp
import com.techgenius.tvoslauncher.home.refreshClassicCwAfterRemove
import com.techgenius.tvoslauncher.home.setHidden
import com.techgenius.tvoslauncher.home.showMenu
import com.techgenius.tvoslauncher.home.startSafe
import com.techgenius.tvoslauncher.media.Store
import com.techgenius.tvoslauncher.media.WatchPopup
import com.techgenius.tvoslauncher.scene.SceneHome.WatchCardData
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

/** The continue-watching popup for a dock tile's app, or null when it has none. */
internal fun SceneHome.watchPopupFor(pkg: String?): WatchPopup? {
    for (p in watchPopups) if (p!!.owns(pkg)) return p
    return null
}

/** DPAD Up on a dock tile: moves into that tile's popup row, if one is open. */
internal fun SceneHome.focusWatchPopupRow(tile: View?): Boolean {
    for (p in watchPopups) if (p!!.focusRow(tile)) return true
    return false
}

/** @param returnedFrom package of the app the launcher opened before this resume, or null. */
internal fun SceneHome.onWatchPopupsResume(returnedFrom: String?) {
    // Home pressed / launcher resumed: rows reappear in place, without the entrance slide.
    suppressCwAnimUntil = android.os.SystemClock.uptimeMillis() + 700L
    for (p in watchPopups) p!!.onLauncherResume(returnedFrom != null && p.owns(returnedFrom))
}

internal fun SceneHome.onWatchPopupsPause() {
    if (pendingDockFocusSync != null) {
        cancelPendingDockFocusSync()
        host.prefs!!.edit()!!.putInt("last_dock_idx", focusedDockIdx)!!.apply()
    }
    for (p in watchPopups) p!!.onLauncherPause()
    // Keep the shelf exactly as it is: on Home / return the focused tile is usually the same,
    // and Android won't re-fire its focus listener, so hiding here made the row slide in again.
    if (shelfBox != null && shelfBox!!.getVisibility() == View.VISIBLE) {
        shelfBox!!.animate()!!.cancel()
        if (shelfHiding) {
            hideShelfImmediate()
        } else {
            shelfBox!!.setAlpha(1f)
            shelfBox!!.setTranslationY(0f)
        }
    }
}

internal fun SceneHome.showWatchCardMenu(anchor: View?, d: WatchCardData) {
    val anchorIdx = Math.max(0, shelfCards.indexOf(anchor))
    val classicIdx = Math.max(0, host.classicCwCards.indexOf(anchor))
    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()
    labels.add(I18n.resourceString(host, R.string.text_resume_45e750))
    actions.add({ openWatchCard(d) })
    var destructive = -1
    if (d.removable && d.key != null) {
        destructive = labels.size
        labels.add(I18n.resourceString(host, R.string.text_remove_from_keep_watching))
        actions.add({
            Store.remove(host, d.key, d.pkg, d.title)
            lastWatchSig = ""
            if (d.pkg != null) {
                val cached = pkgWatchCache.get(d.pkg)
                if (cached != null) {
                    val updated = ArrayList<WatchCardData?>()
                    for (item in cached) {
                        if (item == d) continue
                        if (d.key == item!!.key) continue
                        if (d.title != null && d.title == item.title) continue
                        updated.add(item)
                    }
                    pkgWatchCache.put(d.pkg!!, updated)
                    if (Scenes.isScenesLook(host)) {
                        if (activeShelfPkg == null) activeShelfPkg = d.pkg
                        if (d.pkg == activeShelfPkg) {
                            populateWatchRow(d.pkg, updated, anchorIdx)
                        }
                    }
                } else {
                    pkgWatchCache.remove(d.pkg)
                }
            }
            if (!Scenes.isScenesLook(host)) {
                host.refreshClassicCwAfterRemove(d.pkg, classicIdx)
            } else {
                refreshKeepWatching()
            }
        })
    }
    host.showMenu(anchor, d.title, labels, actions, destructive)
}

internal fun SceneHome.showDockAppMenu(index: Int, a: MainActivity.AppEntry?, tile: View?) {
    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()
    labels.add(I18n.resourceString(host, R.string.text_open_4f0000))
    actions.add({ openDockApp(tile, a!!) })

    val realIdx = host.apps.indexOf(a)
    if (realIdx >= 0) {
        labels.add(I18n.resourceString(host, R.string.text_move))
        actions.add({ startDockMove(index) })
    }

    val dockRows = Scenes.getDockRows(host)
    if (dockRows > 1 && realIdx >= 0 && !host.otherApps.contains(a)) {
        val curVisualRow =
            if ((index >= 0 && index < dockTileRowOf.size)) dockTileRowOf.get(index) else 0
        val curBucketRow =
            if ((curVisualRow >= 0 && curVisualRow < dockVisualToBucketRow.size))
                dockVisualToBucketRow.get(curVisualRow)
            else Math.min(dockRows - 1, Scenes.getAppDockRow(host, a!!.key))
        for (r in 0 until dockRows) {
            if (r == curBucketRow) continue
            val targetRow = r
            labels.add(I18n.resourceString(host, R.string.scene_move_to_row, r + 1))
            actions.add({ moveAppToDockRow(a, targetRow, false) })
        }
    }

    labels.add(I18n.resourceString(host, R.string.text_rename_f9a6a6))
    actions.add({
        host.promptRenameApp(
            a,
            {
                rebuildDock()
                val targetIdx = Math.min(index, Math.max(0, dockTiles.size - 1))
                focusDock(targetIdx)
                if (
                    targetIdx >= 0 && targetIdx < dockTiles.size && targetIdx < dockEntries.size
                ) {
                    updateDockTooltip(
                        dockTiles.get(targetIdx),
                        dockEntries.get(targetIdx)!!.label,
                    )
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
                val targetIdx = Math.min(index, Math.max(0, dockTiles.size - 1))
                focusDock(targetIdx)
            },
        )
    })

    val inOtherApps = host.otherApps.contains(a)
    if (!host.isSettings(a!!)) {
        if (inOtherApps) {
            labels.add(I18n.resourceString(host, R.string.text_show_on_home_screen))
            actions.add({
                showAppOnHomeDock(a)
                rebuildDock()
                focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
            })
        } else {
            labels.add(I18n.resourceString(host, R.string.text_move_to_other_apps))
            actions.add({
                moveVisibleDockAppToOtherApps(a)
                rebuildDock()
                focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
            })
        }
        labels.add(I18n.resourceString(host, R.string.text_hide))
        actions.add({
            host.setHidden(a, true)
            rebuildDock()
            focusDock(Math.min(index, Math.max(0, dockTiles.size - 1)))
        })
    }

    if (a.pkg != null && !a.key!!.startsWith("demo_app:") && MainActivity.INPUTS_KEY != a.key) {
        labels.add(I18n.resourceString(host, R.string.text_app_info_c575c9))
        actions.add({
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
                host.startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
            })
        }
    }

    labels.add(I18n.resourceString(host, R.string.text_reset_layout))
    actions.add({
        host.prefs!!
            .edit()!!
            .remove(MainActivity.PREF_ORDER)!!
            .remove(MainActivity.PREF_OTHER)!!
            .apply()
        Scenes.clearAllAppDockRows(host)
        host.loadApps()
        rebuildDock()
        focusDock(0)
    })

    val uninstIdx = labels.indexOf(I18n.resourceString(host, R.string.text_uninstall_3fd78c))
    host.showMenu(tile, a.label, labels, actions, uninstIdx)
}
