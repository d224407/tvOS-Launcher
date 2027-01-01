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
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MainActivity.Companion.FOCUS_SCALE
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

/** Up from the shelf/dock: the tab bar, or the status row when the tab bar is hidden. */
internal fun MainActivity.focusTop() {
    if (switcher != null && switcher!!.getVisibility() == View.VISIBLE) {
        switcher!!.requestFocus()
    } else if (
        classicWeatherButton != null && classicWeatherButton!!.getVisibility() == View.VISIBLE
    ) {
        classicWeatherButton!!.requestFocus()
    } else {
        ccButton!!.requestFocus()
    }
}

internal fun MainActivity.focusRememberedClassicDashboardCard() {
    if (classicDashboardCards.isEmpty()) return
    val idx = Math.max(0, Math.min(focusedClassicDashboardIdx, classicDashboardCards.size - 1))
    focusedClassicDashboardIdx = idx
    val target = classicDashboardCards.get(idx)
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

internal fun MainActivity.refreshClassicCwAfterRemove(pkg: String?, focusSlot: Int) {
    activeClassicCwPkg = null
    pendingClassicCwFocusSlot = Math.max(0, focusSlot)
    syncClassicTopShelfForIndex(focusedIndex)
}

/** Moves the highlight between Resume and Remove (the carousel keeps focus). */
internal fun MainActivity.selectRemove(on: Boolean) {
    removeSelected = on
    heroBtnBg!!.setColor(if (on) 0x47FFFFFF else -0x1)
    heroBtnText!!.setTextColor(if (on) Color.WHITE else -0xeeeeec)
    heroRemoveBg!!.setColor(if (on) -0x1 else 0x47FFFFFF)
    heroRemove!!.setTextColor(if (on) -0xeeeeec else Color.WHITE)
    heroButton!!
        .animate()!!
        .scaleX(if (on) 1f else 1.08f)
        .scaleY(if (on) 1f else 1.08f)
        .setDuration(180)
        .start()
    heroRemove!!
        .animate()!!
        .scaleX(if (on) 1.08f else 1f)
        .scaleY(if (on) 1.08f else 1f)
        .setDuration(180)
        .start()
}

/**
 * Row tops come from the fixed grid geometry rather than getTop(), so this also works right
 * after buildGrid() (e.g. while moving a card), before the new rows have been laid out. Uses an
 * explicit ObjectAnimator on scrollY instead of ScrollView.smoothScrollTo because Android's
 * ScrollView aborts smooth scroll and jumps immediately if called twice within 250ms.
 */
internal fun MainActivity.scrollToRow(row: Int) {
    val focusGrowY = Math.round(tileH * (FOCUS_SCALE - 1f) / 2f)
    val dockPadVScaled = focusGrowY + dp(12f)
    val rowH = tileH + labelH + gap / 2
    val rowTop =
        if (!hasDock()) shelfH + row * rowH
        else if (row == 0) shelfH
        else shelfH + tileH + 2 * dockPadVScaled + dockGapBelow() + (row - 1) * rowH
    val target = Math.max(0, if (row == 0) 0 else rowTop - (screenH * 0.30f).toInt())
    val cur = scroll!!.getScrollY()
    if (scrollAnim != null) {
        scrollAnim!!.cancel()
        scrollAnim = null
    }
    if (Math.abs(cur - target) <= 2) {
        scroll!!.scrollTo(0, target)
        return
    }
    scrollAnim = ObjectAnimator.ofInt(scroll, "scrollY", cur, target)
    scrollAnim!!.setDuration(380)
    scrollAnim!!.setInterpolator(EASE)
    scrollAnim!!.start()
}

internal fun MainActivity.focusIndex(i: Int) {
    var i = i
    if (tiles.isEmpty()) return
    i = Math.max(0, Math.min(i, tiles.size - 1))
    tiles.get(i)!!.requestFocus()
    focusedIndex = i
    updateShelf(shown.get(i))
    val cols = Math.max(1, currentDockCols)
    val row = i / cols
    if (content!!.isLayoutRequested()) {
        scroll!!.post({ scrollToRow(row) })
    }
}

internal fun MainActivity.currentKey(): String? {
    return if (focusedIndex >= 0 && focusedIndex < shown.size) shown.get(focusedIndex)!!.key
    else null
}

internal fun MainActivity.indexOfKey(key: String?): Int {
    for (j in shown.indices) if (shown.get(j)!!.key == key) return j
    return -1
}

// ---------------------------------------------------------------- move mode

internal fun MainActivity.startMove(index: Int) {
    stopSway(null)
    moveIndex = index
    focusIndex(index)
    startWiggle(tiles.get(index))
    toast(I18n.resourceString(this, R.string.message_use_arrows_to_move))
}

internal fun MainActivity.endMove() {
    stopWiggle()
    moveIndex = -1
}
