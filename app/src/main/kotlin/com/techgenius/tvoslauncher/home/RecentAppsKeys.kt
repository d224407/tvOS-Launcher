package com.techgenius.tvoslauncher.home

import android.animation.ObjectAnimator
import android.app.ActivityManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.techgenius.tvoslauncher.home.RecentAppsOverlay.RecentAppItem
import com.techgenius.tvoslauncher.ui.OverlayUi
import com.techgenius.tvoslauncher.ui.RecentTile
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import java.util.Locale

internal fun RecentAppsOverlay.buildCloseAllButton(c: Context?, cardW: Int, screenH: Int, unit: Float): View {
    val btn = OverlayUi.closeAll(c!!)
    val blp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    blp.topMargin = dp(unit, 38f)
    blp.setMarginStart(Math.round(cardW * 0.06f) + dp(unit, 40f))
    btn.setLayoutParams(blp)

    btn.setOnFocusChangeListener({ v, hasFocus ->
        v!!
            .animate()!!
            .scaleX(if (hasFocus) 1.12f else 1f)
            .scaleY(if (hasFocus) 1.12f else 1f)
            .alpha(if (hasFocus) 1f else 0.7f)
            .setDuration(220)
            .start()
        if (hasFocus) {
            updateDeckFocus(v, cardW, unit)
        }
    })

    btn.setOnKeyListener({ v, keyCode, ev ->
        if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && activeRow != null) {
            val idx = activeRow!!.indexOfChild(v)
            if (idx > 0) activeRow!!.getChildAt(idx - 1)!!.requestFocus()
            return@setOnKeyListener true
        }
        if (
            (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
                keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
        ) {
            return@setOnKeyListener true
        }
        false
    })

    btn.setOnClickListener({ v -> closeAllCards(c, cardW, screenH, unit) })
    return btn
}

/**
 * Exact tvOS App Switcher stacked-deck focus animation from Lm2 in tvOS_2.0.3-standard-release.
 */
internal fun RecentAppsOverlay.updateDeckFocus(focusedView: View?, cardW: Int, unit: Float) {
    if (activeRow == null) return
    val focusedIdx = activeRow!!.indexOfChild(focusedView)
    if (focusedIdx < 0) return
    val negOverlap = (-cardW) * -0.06f // +0.06 * cardW

    val count = activeRow!!.getChildCount()
    val isCloseAll = !(focusedView!!.getTag() is RecentAppItem)
    // When Close All is focused, keep the app card deck anchored at the last app card
    // so cards stay on the left and swipe left with the scroll view instead of sliding behind
    // Close All.
    val deckAnchorIdx = if (isCloseAll) Math.max(0, count - 2) else focusedIdx

    for (i in 0 until count) {
        val child = activeRow!!.getChildAt(i)
        if (!(child!!.getTag() is RecentAppItem)) {
            // Ensure Close All button glides back to translationX = 0f after a card is removed
            child
                .animate()!!
                .translationX(0f)
                .setDuration(380)
                .setInterpolator(SCROLL_EASE)
                .start()
            continue
        }
        val rel = i - deckAnchorIdx
        val dist = Math.abs(rel)
        val headerAlpha = if ((!isCloseAll && dist == 0)) 1f else 0f
        var transX = 0f
        if (rel < 0) {
            val d = dist.toFloat()
            val shift = (0.12f * d + 0.25f) * cardW
            transX = (cardW + negOverlap) * d - shift
        }
        val zDp = if ((!isCloseAll && dist == 0)) 40 else (20 - Math.min(9, dist) * 2)
        child.setTranslationZ(zDp * unit)
        child
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .translationX(transX)
            .setDuration(380)
            .setInterpolator(SCROLL_EASE)
            .start()

        if (child is RecentTile) {
            (child as RecentTile).showLabel = headerAlpha > 0f
        }
    }
    smoothScrollToCard(focusedView, focusedIdx, cardW, unit)
}

internal fun RecentAppsOverlay.smoothScrollToCard(card: View?, focusedIdx: Int, cardW: Int, unit: Float) {
    if (activeScroll == null || card == null || focusedIdx < 0) return
    val step = cardW + Math.round(cardW * -0.06f)
    val targetX: Int
    if (card.getTag() is RecentAppItem) {
        targetX = Math.max(0, focusedIdx * step)
    } else {
        val btnLeft = focusedIdx * step + Math.round(cardW * 0.06f) + dp(unit, 40f)
        val btnW = if (card.getWidth() > 0) card.getWidth() else dp(unit, 84f)
        val scrollW =
            if (activeScroll!!.getWidth() > 0) activeScroll!!.getWidth()
            else (cardW + activeScroll!!.getPaddingLeft() * 2)
        targetX =
            Math.max(0, btnLeft + btnW / 2 - scrollW / 2 + activeScroll!!.getPaddingLeft())
    }
    if (scrollAnimator != null) {
        scrollAnimator!!.cancel()
        scrollAnimator = null
    }
    if (Math.abs(targetX - currentScrollX) <= 1) {
        currentScrollX = targetX
        activeScroll!!.scrollTo(targetX, 0)
        return
    }
    activeScroll!!.scrollTo(currentScrollX, 0)
    scrollAnimator = ObjectAnimator.ofInt(activeScroll, "scrollX", currentScrollX, targetX)
    scrollAnimator!!.addUpdateListener({ anim ->
        val `val` = anim.getAnimatedValue()
        if (`val` is Int) currentScrollX = (`val` as Int?)!!
    })
    scrollAnimator!!.setDuration(380)
    scrollAnimator!!.setInterpolator(SCROLL_EASE)
    scrollAnimator!!.start()
}

internal fun RecentAppsOverlay.buildWarningButton(
    c: Context?,
    label: String?,
    unit: Float,
    onClick: Runnable?,
): TextView {
    val btn = TextView(c)
    btn.setText(label)
    btn.setGravity(Gravity.CENTER)
    btn.setPadding(dp(unit, 26f), dp(unit, 12f), dp(unit, 26f), dp(unit, 12f))
    btn.setTypeface(Ui.font(c, "semibold"))
    Ui.textSize(btn, 14f)
    btn.setFocusable(true)
    btn.setClickable(true)

    val bg = GradientDrawable()
    bg.setCornerRadius(dp(unit, 22f).toFloat())
    bg.setColor(0x26FFFFFF)
    btn.setBackground(bg)
    btn.setTextColor(-0x19000001)

    btn.setOnFocusChangeListener({ v, hasFocus ->
        bg.setColor(if (hasFocus) Color.WHITE else 0x26FFFFFF)
        btn.setTextColor(if (hasFocus) -0xeeeeef else -0x19000001)
        v!!
            .animate()!!
            .scaleX(if (hasFocus) 1.06f else 1f)
            .scaleY(if (hasFocus) 1.06f else 1f)
            .setDuration(140)
            .start()
    })
    btn.setOnClickListener({ v -> if (onClick != null) onClick.run() })
    return btn
}
