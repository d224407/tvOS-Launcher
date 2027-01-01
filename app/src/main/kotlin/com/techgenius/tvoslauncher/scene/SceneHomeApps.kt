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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.isShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.home.HomeTiles
import com.techgenius.tvoslauncher.home.clearLaunchDim
import com.techgenius.tvoslauncher.home.cwEnabled
import com.techgenius.tvoslauncher.home.launchAnimated
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.saveOrder
import com.techgenius.tvoslauncher.home.setOtherApp
import com.techgenius.tvoslauncher.home.showLaunchDim
import com.techgenius.tvoslauncher.home.toast
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.media.WatchPopup
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.GEAR_KEY
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.MORE_KEY
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.buildFullSquareIcon
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.loadSquareAppLogoAsset
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.wallpaper.prepareFullBleedAppIcon
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.cancelPendingDockFocusSync() {
    if (pendingDockFocusSync != null) {
        overlay!!.removeCallbacks(pendingDockFocusSync)
        pendingDockFocusSync = null
    }
}

internal fun SceneHome.flushPendingDockFocusSync() {
    if (pendingDockFocusSync != null) {
        val r = pendingDockFocusSync
        overlay!!.removeCallbacks(r)
        pendingDockFocusSync = null
        r!!.run()
    }
}

internal fun SceneHome.scheduleDockFocusSync(
    tile: View?,
    a: MainActivity.AppEntry?,
    isGear: Boolean,
    isMore: Boolean,
    popup: WatchPopup?,
) {
    cancelPendingDockFocusSync()
    pendingDockFocusSync = Runnable {
        pendingDockFocusSync = null
        if (host.getCurrentFocus() !== tile) return@Runnable
        host.prefs!!.edit()!!.putInt("last_dock_idx", focusedDockIdx)!!.apply()
        if (popup != null) popup.onTileFocus(tile, a!!.pkg, moveDockIdx < 0)
        onDockTileFocusForShelf(tile, a, isGear, isMore, popup, true)
    }
    overlay!!.postDelayed(pendingDockFocusSync, 150L)
}

internal fun SceneHome.onDockTileFocusForShelf(
    tile: View?,
    a: MainActivity.AppEntry?,
    isGear: Boolean,
    isMore: Boolean,
    popup: WatchPopup?,
    has: Boolean,
) {
    if (has) {
        if (isGear || isMore || a == null || a.pkg == null || a.pkg!!.isEmpty()) {
            hideShelf()
            showDashboard()
            return
        }
        if (moveDockIdx >= 0 || moreExpanded || (popup != null && popup.isShowing)) {
            hideDashboard()
            hideShelf()
            return
        }
        if (!host.cwEnabled()) {
            hideShelf()
            if (HomeDashboard.isShowWhenNoCw(host)) {
                showDashboard()
            } else {
                hideDashboard()
            }
            return
        }
        showShelfForPackage(tile, a.pkg)
    } else {
        overlay!!.post(Runnable({ this.hideShelfIfFocusLeft() }))
        overlay.post(Runnable({ this.syncDashboardIfFocusChanged() }))
    }
}

// ---------------------------------------------------------------- Bottom Frosted Glass Dock

internal fun SceneHome.buildBottomDock() {
    dockContainer = LinearLayout(host)
    dockContainer!!.setOrientation(LinearLayout.VERTICAL)
    dockContainer!!.setGravity(Gravity.CENTER_HORIZONTAL)
    dockContainer!!.setClipChildren(false)
    dockContainer!!.setClipToPadding(false)
    dockContainer!!.setElevation(0f)
    dockContainer!!.setOutlineProvider(null)
    dockContainer!!.setTranslationZ(dp(24f).toFloat())

    val ptrH = dp(5f)
    dockLabel = DockHint(host)
    dockLabel!!.setElevation(0f)
    dockLabel!!.setOutlineProvider(null)
    dockLabel!!.setTranslationZ(dp(32f).toFloat())
    dockLabel!!.setVisibility(View.INVISIBLE)
    val llp = LinearLayout.LayoutParams(dp(340f), dp(26f) + ptrH)
    llp.bottomMargin = dp(5f)
    dockContainer!!.addView(dockLabel, llp)

    dockBox = LinearLayout(host)
    dockBox!!.setOrientation(LinearLayout.VERTICAL)
    dockBox!!.setGravity(Gravity.CENTER_HORIZONTAL)
    dockBox!!.setClipChildren(false)
    dockBox!!.setClipToPadding(false)
    val padH = dp(13f)
    val padV = dp(10f)
    dockBox!!.setPadding(padH, padV, padH, padV)

    val dockGlass =
        LiquidGlass(
            dp(23f).toFloat(),
            0x541E141C,
            host.glassSource,
            host.screenW,
            host.screenH,
            host.unit,
        )
    dockGlass.lens = dp(10f).toFloat()
    dockGlass.rimStrength = 0.38f
    dockBox!!.setBackground(dockGlass)

    dockContainer!!.addView(
        dockBox,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val dlp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        )
    dlp.bottomMargin = dp(14f)
    overlay!!.addView(dockContainer, dlp)
}

internal fun SceneHome.rebuildDock() {
    if (dockBox == null) return
    val savedFocusIdx = focusedDockIdx
    stopDockWiggle()
    dockBox!!.removeAllViews()
    dockTiles.clear()
    dockEntries.clear()
    dockRowTileIndices.clear()
    dockTileRowOf.clear()
    dockVisualToBucketRow.clear()
    moreExpanded = false

    val scale = Scenes.getDockScaleFactor(host)
    val tileSize = Math.max(dp(26f), Math.round(dp(54f) * scale))
    val tileGap = Math.max(dp(4f), Math.round(dp(10f) * scale))
    val padH = Math.max(dp(8f), Math.round(dp(13f) * scale))
    val padV = Math.max(dp(6f), Math.round(dp(10f) * scale))
    dockBox!!.setPadding(padH, padV, padH, padV)

    val maxDockInnerW = Math.max(tileSize * 4, host.screenW - dp(72f) - 2 * padH)
    val maxColsFit = Math.max(4, (maxDockInnerW + tileGap) / (tileSize + tileGap))
    val cols = Math.min(12, maxColsFit)
    currentDockCols = cols
    val dockRows = Scenes.getDockRows(host)
    val totalSlots = cols * dockRows

    // Collect installed apps for Home and Other Apps
    val homePool = ArrayList<MainActivity.AppEntry?>()
    val seenPkgs = HashSet<String?>()
    for (e in host.apps) {
        if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
            continue // Settings has its own dedicated Gear tile in the dock
        }
        homePool.add(e)
        if (e.pkg != null) seenPkgs.add(e.pkg)
    }

    val otherPool = ArrayList<MainActivity.AppEntry?>()
    for (o in host.otherApps) {
        if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) {
            continue
        }
        if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
            otherPool.add(o)
            if (o.pkg != null) seenPkgs.add(o.pkg)
        }
    }

    // Determine if Other Apps (...) button is needed:
    // Hidden when otherPool is empty AND all homePool apps + Gear fit in totalSlots.
    val hasAnyOtherOrOverflow = !otherPool.isEmpty() || (homePool.size + 1 > totalSlots)

    val maxDockApps =
        if (hasAnyOtherOrOverflow) Math.max(1, totalSlots - 2) else Math.max(1, totalSlots - 1)
    currentMaxSingleRowApps = maxDockApps

    val visibleApps = homePool.subList(0, Math.min(maxDockApps, homePool.size))

    val gearEntry = MainActivity.AppEntry()
    gearEntry.key = GEAR_KEY
    gearEntry.label = I18n.resourceString(host, R.string.text_settings)

    var moreEntry: MainActivity.AppEntry? = null
    if (hasAnyOtherOrOverflow) {
        moreEntry = MainActivity.AppEntry()
        moreEntry.key = MORE_KEY
        moreEntry.label = I18n.resourceString(host, R.string.text_other_apps_5ccac2)
    }

    // Group apps into explicit dock rows (default row 0 overflows naturally into rows 1/2
    // identical to sequential layout, while apps explicitly moved to Row 2 / Row 3 appear
    // directly on their assigned row even when Row 1 isn't full).
    val buckets = ArrayList<MutableList<MainActivity.AppEntry?>?>(dockRows)
    for (r in 0 until dockRows) {
        buckets.add(ArrayList<MainActivity.AppEntry?>())
    }
    if (dockRows <= 1) {
        buckets.get(0)!!.addAll(visibleApps)
        buckets.get(0)!!.add(gearEntry)
        if (moreEntry != null) buckets.get(0)!!.add(moreEntry)
    } else {
        for (e in visibleApps) {
            val prefRow = Math.min(dockRows - 1, Scenes.getAppDockRow(host, e!!.key))
            var placed = -1
            if (buckets.get(prefRow)!!.size < cols) {
                placed = prefRow
            } else {
                for (step in 1 until dockRows) {
                    val cand = (prefRow + step) % dockRows
                    if (buckets.get(cand)!!.size < cols) {
                        placed = cand
                        break
                    }
                }
            }
            if (placed >= 0) {
                buckets.get(placed)!!.add(e)
            }
        }
        // Place Gear (and More) into the first row that fits them together, or spill
        // individually.
        val specialCount = if (moreEntry != null) 2 else 1
        var specialRow = -1
        for (r in 0 until dockRows) {
            if (buckets.get(r)!!.size + specialCount <= cols) {
                specialRow = r
                break
            }
        }
        if (specialRow >= 0) {
            buckets.get(specialRow)!!.add(gearEntry)
            if (moreEntry != null) buckets.get(specialRow)!!.add(moreEntry)
        } else {
            for (r in 0 until dockRows) {
                if (buckets.get(r)!!.size < cols) {
                    buckets.get(r)!!.add(gearEntry)
                    break
                }
            }
            if (moreEntry != null) {
                for (r in 0 until dockRows) {
                    if (buckets.get(r)!!.size < cols) {
                        buckets.get(r)!!.add(moreEntry)
                        break
                    }
                }
            }
        }
    }

    for (r in 0 until dockRows) {
        val bucket = buckets.get(r)
        if (bucket!!.isEmpty()) continue
        val visualRowIdx = dockRowTileIndices.size
        val rowTileList = ArrayList<Int>(bucket.size)
        dockRowTileIndices.add(rowTileList)
        dockVisualToBucketRow.add(r)

        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        if (visualRowIdx > 0) rlp.topMargin = tileGap
        dockBox!!.addView(row, rlp)

        for (c in bucket.indices) {
            val entry = bucket.get(c)
            val flatIdx = dockEntries.size
            dockEntries.add(entry)
            val tile = buildDockTile(entry, flatIdx, tileSize, scale)
            val tlp = LinearLayout.LayoutParams(tileSize, tileSize)
            if (c > 0) tlp.leftMargin = tileGap
            row.addView(tile, tlp)
            dockTiles.add(tile)
            rowTileList.add(flatIdx)
            dockTileRowOf.add(visualRowIdx)
        }
    }
    updateShelfAndDashboardTopMargin()
    focusedDockIdx = Math.max(0, Math.min(savedFocusIdx, Math.max(0, dockTiles.size - 1)))
    dockBox!!.requestLayout()
    dockBox!!.invalidate()
    if (dockContainer != null) {
        dockContainer!!.requestLayout()
        dockContainer!!.invalidate()
    }
}

internal fun SceneHome.buildDockTile(
    a: MainActivity.AppEntry?,
    index: Int,
    size: Int,
    scale: Float,
): View {
    val rad = Math.max(dp(6f), Math.round(dp(13f) * scale)).toFloat()
    val tile = HomeTiles.tile(host, a!!, true, rad)
    val isGear = GEAR_KEY == a.key
    val isMore = MORE_KEY == a.key
    tile.setOnFocusChangeListener({ v, has ->
        val popup = if (isGear || isMore) null else watchPopupFor(a.pkg)
        if (has) {
            scheduleDockFocusSync(v, a, isGear, isMore, popup)
        } else {
            if (popup != null) popup.onTileFocus(v, a.pkg, false)
            onDockTileFocusForShelf(v, a, isGear, isMore, popup, false)
        }
        v!!.setPivotX(if (v.getWidth() > 0) v.getWidth() / 2f else size / 2f)
        v.setPivotY(if (v.getHeight() > 0) v.getHeight() / 2f else size / 2f)
        if (has) {
            focusedDockIdx = index
            if (moveDockIdx >= 0) {
                val multiRow = Scenes.getDockRows(host) > 1
                val label = (a.label).toString()
                if (multiRow) {
                    updateDockTooltip(
                        v,
                        I18n.resourceString(host, R.string.scene_move_dock_arrows, label),
                    )
                } else {
                    updateDockTooltip(
                        v,
                        I18n.resourceString(
                            host,
                            if (label.isEmpty()) R.string.dock_move_tooltip_empty
                            else R.string.dock_move_tooltip,
                            label,
                        ),
                    )
                }
            } else {
                updateDockTooltip(v, a.label)
            }
            v.animate()!!.cancel()
            v.animate()!!
                .scaleX(1.13f)
                .scaleY(1.13f)
                .translationY(0f)
                .setDuration(190)
                .setInterpolator(MainActivity.LIFT)
                .start()
        } else {
            v.animate()!!.cancel()
            v.animate()!!
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
            overlay!!.post({ if (!isAnyDockTileFocused) updateDockTooltip(null, "") })
        }
    })

    tile.setOnClickListener({ v ->
        if (moveDockIdx >= 0) {
            endDockMove()
            return@setOnClickListener
        }
        if (isGear) {
            showGearSheet(v)
        } else if (isMore) {
            showOtherAppsSheet(v)
        } else {
            openDockApp(v, a)
        }
    })

    tile.setOnLongClickListener({ v ->
        if (!isGear && !isMore && moveDockIdx < 0) {
            showDockAppMenu(index, a, v)
            return@setOnLongClickListener true
        }
        false
    })

    return tile
}

internal fun SceneHome.openDockApp(tile: View?, a: MainActivity.AppEntry) {
    if (a.key != null && a.key!!.startsWith("demo_app:")) {
        for (e in host.all.values) {
            if (a.pkg != null && a.pkg == e!!.pkg && e.launch != null) {
                host.launchAnimated(tile, e)
                return
            }
        }
        var launch = host.getPackageManager().getLeanbackLaunchIntentForPackage(a.pkg!!)
        if (launch == null) launch = host.getPackageManager().getLaunchIntentForPackage(a.pkg!!)
        if (launch != null) {
            host.showLaunchDim()
            if (Suggestions.start(host, launch)) {
                host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                val pkg = a.pkg
                host.io.execute({ host.noteLaunched(pkg) })
            } else {
                host.clearLaunchDim()
            }
            return
        }
        // Try opening Play Store or Settings if not installed on this device
        if (!Suggestions.start(host, a.launch!!)) {
            host.toast(I18n.resourceString(host, R.string.message_app_not_installed, a.label))
        }
        return
    }
    host.launchAnimated(tile, a)
}

internal fun SceneHome.toggleMoreApps() {
    val returnTile =
        if ((focusedDockIdx >= 0 && focusedDockIdx < dockTiles.size))
            dockTiles.get(focusedDockIdx)
        else null
    showOtherAppsSheet(returnTile)
}

internal fun SceneHome.showAppOnHomeDock(targetApp: MainActivity.AppEntry?): Boolean {
    if (targetApp == null) return false

    val scale = Scenes.getDockScaleFactor(host)
    val tileSize = Math.max(dp(26f), Math.round(dp(54f) * scale))
    val tileGap = Math.max(dp(4f), Math.round(dp(10f) * scale))
    val padH = Math.max(dp(8f), Math.round(dp(13f) * scale))
    val maxDockInnerW = Math.max(tileSize * 4, host.screenW - dp(72f) - 2 * padH)
    val maxColsFit = Math.max(4, (maxDockInnerW + tileGap) / (tileSize + tileGap))
    val cols = Math.min(12, maxColsFit)
    val dockRows = Scenes.getDockRows(host)
    val totalSlots = cols * dockRows

    val homePool = ArrayList<MainActivity.AppEntry?>()
    val seenPkgs = HashSet<String?>()
    for (e in host.apps) {
        if (MainActivity.SETTINGS_KEY == e!!.key || MainActivity.TV_SETTINGS == e.pkg) {
            continue
        }
        homePool.add(e)
        if (e.pkg != null) seenPkgs.add(e.pkg)
    }

    var otherRemaining = 0
    for (o in host.otherApps) {
        if (o === targetApp) continue
        if (MainActivity.SETTINGS_KEY == o!!.key || MainActivity.TV_SETTINGS == o.pkg) continue
        if (o.pkg == null || !seenPkgs.contains(o.pkg)) {
            otherRemaining++
        }
    }

    // If targetApp is already in homePool beyond visible slots, check if dock already has max
    // visible apps
    val alreadyInHome = homePool.contains(targetApp)
    val visibleSlotsIfOther = Math.max(1, totalSlots - 2)
    val visibleSlotsIfNoOther = Math.max(1, totalSlots - 1)
    val effectiveCountAfter = if (alreadyInHome) homePool.size else (homePool.size + 1)
    val willHaveOtherOrOverflow = otherRemaining > 0 || (effectiveCountAfter + 1 > totalSlots)
    val maxAllowed = if (willHaveOtherOrOverflow) visibleSlotsIfOther else visibleSlotsIfNoOther

    val currentlyVisible = Math.min(homePool.size, maxAllowed)
    if (alreadyInHome && homePool.indexOf(targetApp) < currentlyVisible) {
        return true
    }
    if (currentlyVisible >= maxAllowed) {
        host.toast(I18n.resourceString(host, R.string.scene_dock_full, maxAllowed))
        return false
    }

    // Normalize any stale overflow beyond maxAllowed to Other Apps so no hidden apps accumulate
    if (homePool.size > currentlyVisible) {
        val overflowToMove =
            ArrayList<MainActivity.AppEntry?>(homePool.subList(currentlyVisible, homePool.size))
        for (ov in overflowToMove) {
            if (ov !== targetApp) {
                host.setOtherApp(ov, true)
            }
        }
    }

    host.setOtherApp(targetApp, false)
    val idx = host.apps.indexOf(targetApp)
    if (idx >= 0 && idx >= maxAllowed) {
        host.apps.removeAt(idx)
        val insertAt = Math.max(0, Math.min(maxAllowed - 1, host.apps.size))
        host.apps.add(insertAt, targetApp)
        host.saveOrder()
    }
    return true
}

internal fun SceneHome.findDockEntryIndex(a: MainActivity.AppEntry?): Int {
    if (a == null) return -1
    for (i in dockEntries.indices) {
        val e = dockEntries.get(i)
        if (e === a || (a.key != null && a.key == e!!.key)) {
            return i
        }
    }
    return -1
}

internal fun SceneHome.moveAppToDockRow(
    a: MainActivity.AppEntry?,
    targetBucketRow: Int,
    keepMoveMode: Boolean,
) {
    if (a == null || a.key == null) return
    val dockRows = Scenes.getDockRows(host)
    if (dockRows <= 1) return
    val target = Math.max(0, Math.min(dockRows - 1, targetBucketRow))
    val cols = Math.max(1, currentDockCols)

    val oldIdx = findDockEntryIndex(a)
    val oldVisualRow =
        if ((oldIdx >= 0 && oldIdx < dockTileRowOf.size)) dockTileRowOf.get(oldIdx) else 0
    val oldBucketRow =
        if ((oldVisualRow >= 0 && oldVisualRow < dockVisualToBucketRow.size))
            dockVisualToBucketRow.get(oldVisualRow)
        else Math.min(dockRows - 1, Scenes.getAppDockRow(host, a.key))
    if (oldBucketRow == target) return

    // If target row is already at full capacity (cols apps), swap its last non-special app into
    // oldBucketRow.
    val targetVisualRow = dockVisualToBucketRow.indexOf(target)
    if (targetVisualRow >= 0 && targetVisualRow < dockRowTileIndices.size) {
        val targetTiles = dockRowTileIndices.get(targetVisualRow)
        var targetAppCount = 0
        var lastAppInTarget: MainActivity.AppEntry? = null
        for (ti in targetTiles!!) {
            if (ti >= 0 && ti < dockEntries.size) {
                val te = dockEntries.get(ti)
                if (GEAR_KEY != te!!.key && MORE_KEY != te.key) {
                    targetAppCount++
                    lastAppInTarget = te
                }
            }
        }
        if (targetAppCount >= cols && lastAppInTarget != null && lastAppInTarget !== a) {
            Scenes.setAppDockRow(host, lastAppInTarget.key, oldBucketRow)
        }
    }

    Scenes.setAppDockRow(host, a.key, target)
    rebuildDock()
    var newIdx = findDockEntryIndex(a)
    if (newIdx < 0) newIdx = Math.max(0, Math.min(focusedDockIdx, dockTiles.size - 1))
    if (keepMoveMode) {
        moveDockIdx = newIdx
        focusDock(newIdx)
        if (newIdx >= 0 && newIdx < dockTiles.size) {
            startDockWiggle(dockTiles.get(newIdx))
        }
    } else {
        focusDock(newIdx)
    }
}

internal fun SceneHome.startDockMove(index: Int) {
    moveDockIdx = index
    hideShelf()
    hideDashboard()
    focusDock(index)
    if (index >= 0 && index < dockTiles.size) {
        startDockWiggle(dockTiles.get(index))
    }
}

internal fun SceneHome.moveDockBy(delta: Int) {
    if (moveDockIdx < 0 || moveDockIdx >= dockEntries.size) return
    val cur = dockEntries.get(moveDockIdx)
    val fromReal = host.apps.indexOf(cur)
    if (fromReal < 0) return

    // When multiple dock rows exist, swap with the visual left/right neighbor on the same row
    // so moving an icon left/right always shifts it visibly by 1 slot in its row.
    val visualRow =
        if ((moveDockIdx < dockTileRowOf.size)) dockTileRowOf.get(moveDockIdx) else 0
    if (visualRow >= 0 && visualRow < dockRowTileIndices.size && Math.abs(delta) == 1) {
        val rowIndices = dockRowTileIndices.get(visualRow)
        val posInRow = rowIndices!!.indexOf(moveDockIdx)
        val neighborPos = posInRow + delta
        if (posInRow >= 0 && neighborPos >= 0 && neighborPos < rowIndices.size) {
            val neighborDockIdx = rowIndices.get(neighborPos)
            if (neighborDockIdx >= 0 && neighborDockIdx < dockEntries.size) {
                val neighbor = dockEntries.get(neighborDockIdx)
                if (GEAR_KEY != neighbor!!.key && MORE_KEY != neighbor.key) {
                    val toReal = host.apps.indexOf(neighbor)
                    if (toReal >= 0) {
                        host.apps.set(fromReal, neighbor)
                        host.apps.set(toReal, cur)
                        host.saveOrder()
                        rebuildDock()
                        val newIdx = findDockEntryIndex(cur)
                        if (newIdx >= 0) moveDockIdx = newIdx
                        focusDock(moveDockIdx)
                        if (moveDockIdx >= 0 && moveDockIdx < dockTiles.size) {
                            startDockWiggle(dockTiles.get(moveDockIdx))
                        }
                        return
                    }
                }
            }
        }
        return
    }

    val toReal = fromReal + delta
    if (toReal < 0 || toReal >= host.apps.size) return
    host.apps.removeAt(fromReal)
    host.apps.add(toReal, cur)
    host.saveOrder()
    rebuildDock()
    val newIdx = findDockEntryIndex(cur)
    if (newIdx >= 0) moveDockIdx = newIdx
    focusDock(moveDockIdx)
    if (moveDockIdx >= 0 && moveDockIdx < dockTiles.size) {
        startDockWiggle(dockTiles.get(moveDockIdx))
    }
}

internal fun SceneHome.moveDockVertical(dir: Int) {
    if (moveDockIdx < 0 || moveDockIdx >= dockEntries.size) return
    val dockRows = Scenes.getDockRows(host)
    if (dockRows <= 1) return
    val cur = dockEntries.get(moveDockIdx)
    if (GEAR_KEY == cur!!.key || MORE_KEY == cur.key) return
    val visualRow =
        if ((moveDockIdx < dockTileRowOf.size)) dockTileRowOf.get(moveDockIdx) else 0
    val curBucketRow =
        if ((visualRow >= 0 && visualRow < dockVisualToBucketRow.size))
            dockVisualToBucketRow.get(visualRow)
        else Math.min(dockRows - 1, Scenes.getAppDockRow(host, cur.key))
    val targetBucket = curBucketRow + dir
    if (targetBucket < 0 || targetBucket >= dockRows) return
    moveAppToDockRow(cur, targetBucket, true)
}

internal fun SceneHome.getTileCenterXInDock(tile: View?): Float {
    if (tile == null) return 0f
    val parent = if ((tile.getParent() is View)) tile.getParent() as View? else null
    val rowLeft = if (parent != null) parent.getLeft() else 0
    return rowLeft.toFloat() + tile.getLeft().toFloat() + tile.getWidth() / 2f
}

/**
 * Finds the dock tile index in `targetVisualRow` visually closest horizontally to `fromIdx`.
 * Fixes diagonal jumps when rows are centered with different icon counts.
 */
internal fun SceneHome.findNearestDockTileInRow(targetVisualRow: Int, fromIdx: Int): Int {
    if (targetVisualRow < 0 || targetVisualRow >= dockRowTileIndices.size) return -1
    val targetIndices = dockRowTileIndices.get(targetVisualRow)
    if (targetIndices!!.isEmpty()) return -1
    if (fromIdx < 0 || fromIdx >= dockTiles.size) return targetIndices.get(0)

    val fromTile = dockTiles.get(fromIdx)
    if (fromTile!!.getWidth() > 0 && dockTiles.get(targetIndices.get(0))!!.getWidth() > 0) {
        val fromCx = getTileCenterXInDock(fromTile)
        var bestIdx = targetIndices.get(0)
        var bestDist = java.lang.Float.MAX_VALUE
        for (candIdx in targetIndices) {
            if (candIdx < 0 || candIdx >= dockTiles.size) continue
            val dist = Math.abs(getTileCenterXInDock(dockTiles.get(candIdx)) - fromCx)
            if (dist < bestDist) {
                bestDist = dist
                bestIdx = candIdx
            }
        }
        return bestIdx
    }
    val fromRow = if (fromIdx < dockTileRowOf.size) dockTileRowOf.get(fromIdx) else 0
    val fromIndices =
        if ((fromRow >= 0 && fromRow < dockRowTileIndices.size)) dockRowTileIndices.get(fromRow)
        else null
    if (fromIndices != null && fromIndices.size > 1) {
        val pos = fromIndices.indexOf(fromIdx)
        if (pos >= 0) {
            val frac = pos / (fromIndices.size - 1).toFloat()
            val tPos = Math.round(frac * (targetIndices.size - 1))
            return targetIndices.get(Math.max(0, Math.min(tPos, targetIndices.size - 1)))
        }
    }
    return targetIndices.get(0)
}

internal fun SceneHome.endDockMove() {
    stopDockWiggle()
    val idx = moveDockIdx
    moveDockIdx = -1
    if (idx >= 0 && idx < dockEntries.size && idx < dockTiles.size) {
        updateDockTooltip(dockTiles.get(idx), dockEntries.get(idx)!!.label)
        focusDock(idx)
    }
}

internal fun SceneHome.startDockWiggle(v: View?) {
    stopDockWiggle()
    moveWiggle = ObjectAnimator.ofFloat<View?>(v, View.ROTATION, -2f, 2f)
    moveWiggle!!.setDuration(120)
    moveWiggle!!.setRepeatCount(ValueAnimator.INFINITE)
    moveWiggle!!.setRepeatMode(ValueAnimator.REVERSE)
    moveWiggle!!.start()
}

internal fun SceneHome.stopDockWiggle() {
    if (moveWiggle != null) {
        moveWiggle!!.cancel()
        val t = moveWiggle!!.getTarget()
        if (t is View) (t as View).setRotation(0f)
        moveWiggle = null
    }
}

internal fun SceneHome.focusDockPreserveState(idx: Int) {
    if (dockTiles.isEmpty()) return
    val clamped = Math.max(0, Math.min(idx, dockTiles.size - 1))
    focusedDockIdx = clamped
    val tile = dockTiles.get(clamped)
    if (tile!!.isFocused()) {
        return
    }
    tile.requestFocus()
}

internal fun SceneHome.focusDock(idx: Int) {
    if (dockTiles.isEmpty()) return
    val clamped = Math.max(0, Math.min(idx, dockTiles.size - 1))
    focusedDockIdx = clamped
    val tile = dockTiles.get(clamped)
    val alreadyFocused = tile!!.isFocused()
    tile.requestFocus()
    // Coming back to Home with focus still on the same dock tile fires no focus change,
    // so the popup/shelf has to be told directly.
    if (alreadyFocused && moveDockIdx < 0 && clamped < dockEntries.size) {
        host.prefs!!.edit()!!.putInt("last_dock_idx", clamped)!!.apply()
        val entry = dockEntries.get(clamped)
        updateDockTooltip(tile, entry!!.label)
        val pkg = entry.pkg
        val isGear = GEAR_KEY == entry.key
        val isMore = MORE_KEY == entry.key
        val popup = if (isGear || isMore) null else watchPopupFor(pkg)
        if (popup != null) popup.onTileFocus(tile, pkg, true)
        onDockTileFocusForShelf(tile, entry, isGear, isMore, popup, true)
    }
}

internal fun SceneHome.getSquareAppIcon(a: MainActivity.AppEntry?): Bitmap? {
    if (a == null) return null
    val cacheKey = if (a.key != null) a.key else a.pkg
    if (cacheKey != null && logoCache.containsKey(cacheKey)) {
        return logoCache.get(cacheKey)
    }
    if (CustomMedia.hasCustomAppIcon(host, a.key, a.pkg)) {
        val custom = CustomMedia.getCustomAppIcon(host, a.key, a.pkg)
        if (custom != null && !custom.isRecycled()) {
            val scaled =
                if (((custom.getPixel(0, 0).ushr(24)) == 255))
                    Bitmap.createScaledBitmap(custom, 192, 192, true)
                else CustomMedia.prepareFullBleedAppIcon(custom, 192, 192)
            if (cacheKey != null && scaled != null) {
                logoCache.put(cacheKey, scaled)
            }
            return scaled
        }
    }
    var bmp = getSquareAppLogo(a.pkg)
    if (bmp == null) {
        bmp = buildFullSquareIcon(a)
    }
    if (cacheKey != null) {
        logoCache.put(cacheKey, bmp)
    }
    return bmp
}

internal fun SceneHome.getSquareAppLogo(pkg: String?): Bitmap? {
    if (pkg == null || pkg.isEmpty()) return null
    if (logoCache.containsKey(pkg)) return logoCache.get(pkg)
    val bmp = loadSquareAppLogoAsset(host, pkg)
    logoCache.put(pkg, bmp)
    return bmp
}

internal fun SceneHome.getSpecialDockIconBitmap(assetPath: String?): Bitmap? {
    if (assetPath == null || assetPath.isEmpty()) return null
    if (logoCache.containsKey(assetPath)) return logoCache.get(assetPath)
    val raw = Scenes.loadAssetBitmap(host, assetPath, 192, 192)
    if (raw != null) {
        logoCache.put(assetPath, raw)
    }
    return raw
}
