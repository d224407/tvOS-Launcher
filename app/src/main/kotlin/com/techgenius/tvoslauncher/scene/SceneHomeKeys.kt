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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.endMovingWidget
import com.techgenius.tvoslauncher.dashboard.isEnabled
import com.techgenius.tvoslauncher.dashboard.isShowWhenNoCw
import com.techgenius.tvoslauncher.dashboard.moveActiveWidget
import com.techgenius.tvoslauncher.home.showControlCenter
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.GEAR_KEY
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.MORE_KEY
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.syncDashboardIfFocusChanged() {
    if (host.menuLayer != null || pendingDockFocusSync != null) {
        return
    }
    if (
        !HomeDashboard.isEnabled(host) || moreExpanded || moveDockIdx >= 0 || sheetLayer != null
    ) {
        hideDashboard()
        return
    }
    val f = host.getCurrentFocus()
    if (f != null && dashboardCards.contains(f)) {
        return
    }
    if (
        (isAnyAppDockTileFocused && !HomeDashboard.isShowWhenNoCw(host)) ||
            isShelfShowing ||
            isAnyPopupShowing
    ) {
        hideDashboard()
    } else {
        showDashboard()
    }
}

internal fun SceneHome.focusRememberedDashboardCard() {
    if (dashboardCards.isEmpty()) return
    val idx = Math.max(0, Math.min(focusedDashboardIdx, dashboardCards.size - 1))
    focusedDashboardIdx = idx
    val target = dashboardCards.get(idx)
    if (idx == 0) {
        var p: android.view.ViewParent? = target!!.getParent()
        while (p is View) {
            if (p is android.widget.HorizontalScrollView) {
                (p as android.widget.HorizontalScrollView).smoothScrollTo(0, 0)
                break
            }
            p = p.getParent()
        }
    }
    target!!.requestFocus()
}

internal fun SceneHome.hideShelfIfFocusLeft() {
    val f = host.getCurrentFocus()
    if (
        (f != null &&
            ((f === activeShelfTile ||
                shelfCards.contains(f) ||
                host.menuLayer != null ||
                sheetLayer != null)))
    ) {
        return
    }
    if (f != null && dockTiles.contains(f)) {
        return
    }
    hideShelf()
}

// ---------------------------------------------------------------- D-pad Key Handling in Scenes
// Mode

internal fun SceneHome.dispatchKey(ev: KeyEvent): Boolean {
    val k = ev.getKeyCode()
    val down = ev.getAction() == KeyEvent.ACTION_DOWN

    if (sheetLayer != null) {
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (!down) closeSheet()
            return true
        }
        if (k == KeyEvent.KEYCODE_MENU && !down) {
            val sf = host.getCurrentFocus()
            if (sf != null && sf.isLongClickable()) {
                sf.performLongClick()
                return true
            }
        }
        return false
    }

    if (moveDockIdx >= 0) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (down) moveDockBy(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) moveDockBy(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) moveDockVertical(-1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) moveDockVertical(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> {
                if (down) endDockMove()
                return true
            }
            else -> return true
        }
    }

    val f = host.getCurrentFocus()

    if (k == KeyEvent.KEYCODE_MENU && !down) {
        val dIdx = dockTiles.indexOf(f)
        if (dIdx >= 0 && dIdx < dockEntries.size) {
            val a = dockEntries.get(dIdx)
            if (GEAR_KEY != a!!.key && MORE_KEY != a.key) {
                showDockAppMenu(dIdx, a, f)
                return true
            }
        }
        host.showControlCenter()
        return true
    }

    if (k == KeyEvent.KEYCODE_BACK) {
        if (down) {
            backDownInHome = true
        } else if (backDownInHome) {
            backDownInHome = false
            if (moreExpanded) {
                toggleMoreApps()
            } else if (!isAnyDockTileFocused) {
                focusDock(focusedDockIdx)
            }
        }
        return true
    }

    // Top Bar navigation
    val whoVisible = whoBar != null && whoBar!!.getVisibility() == View.VISIBLE
    val wxVisible = weatherBtn != null && weatherBtn!!.getVisibility() == View.VISIBLE
    val searchVisible = searchBtn != null && searchBtn!!.getVisibility() == View.VISIBLE
    if (f === whoBar || f === weatherBtn || f === searchBtn || f === moonBtn) {
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down) {
                if (f === whoBar) {
                    if (wxVisible) weatherBtn!!.requestFocus()
                    else if (searchVisible) searchBtn!!.requestFocus()
                    else moonBtn!!.requestFocus()
                } else if (f === weatherBtn) {
                    if (searchVisible) searchBtn!!.requestFocus() else moonBtn!!.requestFocus()
                } else if (f === searchBtn) {
                    moonBtn!!.requestFocus()
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down) {
                if (f === moonBtn) {
                    if (searchVisible) searchBtn!!.requestFocus()
                    else if (wxVisible) weatherBtn!!.requestFocus()
                    else if (whoVisible) whoBar!!.requestFocus()
                } else if (f === searchBtn) {
                    if (wxVisible) weatherBtn!!.requestFocus()
                    else if (whoVisible) whoBar!!.requestFocus()
                } else if (f === weatherBtn && whoVisible) {
                    whoBar!!.requestFocus()
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                if (isDashboardShowing && !dashboardCards.isEmpty()) {
                    focusRememberedDashboardCard()
                } else if (
                    shelfBox!!.getVisibility() == View.VISIBLE && !shelfCards.isEmpty()
                ) {
                    cwSourceDockIdx = -1
                    cwSourceDockRow = -1
                    shelfCards.get(shelfCards.size - 1)!!.requestFocus()
                } else {
                    focusDock(focusedDockIdx)
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) return true
    }

    // Home Dashboard navigation
    val dbIdx = dashboardCards.indexOf(f)
    if (dbIdx >= 0) {
        if (HomeDashboard.isMovingWidget) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) HomeDashboard.moveActiveWidget(host, -1)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) HomeDashboard.moveActiveWidget(host, 1)
                return true
            }
            if (
                k == KeyEvent.KEYCODE_BACK ||
                    k == KeyEvent.KEYCODE_DPAD_UP ||
                    k == KeyEvent.KEYCODE_DPAD_DOWN
            ) {
                if (down) HomeDashboard.endMovingWidget(host)
                return true
            }
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && dbIdx > 0) dashboardCards.get(dbIdx - 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && dbIdx + 1 < dashboardCards.size)
                dashboardCards.get(dbIdx + 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) moonBtn!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) focusDock(focusedDockIdx)
            return true
        }
    }

    // WatchPopup top-row UP: if entered from a lower dock row (Row 2 / Row 3), climb to the
    // dock row above!
    if (k == KeyEvent.KEYCODE_DPAD_UP && cwSourceDockRow > 0) {
        for (p in watchPopups) {
            if (p!!.isTopRowFocus(f)) {
                if (down) {
                    val aboveIdx =
                        findNearestDockTileInRow(cwSourceDockRow - 1, cwSourceDockIdx)
                    cwSourceDockRow = -1
                    cwSourceDockIdx = -1
                    if (aboveIdx >= 0) {
                        focusDock(aboveIdx)
                    } else {
                        moonBtn!!.requestFocus()
                    }
                }
                return true
            }
        }
    }

    // Keep Watching Shelf navigation
    val sIdx = shelfCards.indexOf(f)
    if (sIdx >= 0) {
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && sIdx > 0) shelfCards.get(sIdx - 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && sIdx + 1 < shelfCards.size) shelfCards.get(sIdx + 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) {
                if (cwSourceDockRow > 0) {
                    val aboveIdx =
                        findNearestDockTileInRow(cwSourceDockRow - 1, cwSourceDockIdx)
                    cwSourceDockRow = -1
                    cwSourceDockIdx = -1
                    if (aboveIdx >= 0) {
                        focusDock(aboveIdx)
                    } else {
                        moonBtn!!.requestFocus()
                    }
                } else {
                    cwSourceDockRow = -1
                    cwSourceDockIdx = -1
                    moonBtn!!.requestFocus()
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                val retIdx =
                    if ((cwSourceDockIdx >= 0 && cwSourceDockIdx < dockTiles.size))
                        cwSourceDockIdx
                    else focusedDockIdx
                cwSourceDockRow = -1
                cwSourceDockIdx = -1
                focusDock(retIdx)
            }
            return true
        }
    }

    // Bottom Dock navigation
    val dIdx = dockTiles.indexOf(f)
    if (dIdx >= 0) {
        val n = dockTiles.size
        val curRow = if (dIdx < dockTileRowOf.size) dockTileRowOf.get(dIdx) else 0
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && n > 1) focusDock((dIdx - 1 + n) % n)
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && n > 1) focusDock((dIdx + 1) % n)
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) {
                flushPendingDockFocusSync()
                if (focusWatchPopupRow(f)) {
                    // Moved into the continue-watching popup above the tile.
                    cwSourceDockIdx = dIdx
                    cwSourceDockRow = curRow
                } else if (
                    shelfBox!!.getVisibility() == View.VISIBLE &&
                        !shelfCards.isEmpty() &&
                        !shelfHiding
                ) {
                    // Option B: 1st UP enters this app's Continue Watching; 2nd UP from CW
                    // climbs to row above (or Top Bar on Row 1).
                    cwSourceDockIdx = dIdx
                    cwSourceDockRow = curRow
                    shelfCards.get(0)!!.requestFocus()
                } else if (curRow > 0) {
                    val aboveIdx = findNearestDockTileInRow(curRow - 1, dIdx)
                    if (aboveIdx >= 0) focusDock(aboveIdx)
                } else if (isDashboardShowing && !dashboardCards.isEmpty()) {
                    focusRememberedDashboardCard()
                } else {
                    moonBtn!!.requestFocus()
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down && curRow + 1 < dockRowTileIndices.size) {
                val downIdx = findNearestDockTileInRow(curRow + 1, dIdx)
                if (downIdx >= 0) focusDock(downIdx)
            }
            return true
        }
    }

    return false
}
