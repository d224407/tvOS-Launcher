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
import com.techgenius.tvoslauncher.home.appLabel
import com.techgenius.tvoslauncher.home.clearLaunchDim
import com.techgenius.tvoslauncher.home.cwEnabled
import com.techgenius.tvoslauncher.home.launchAnimated
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.openHeroItem
import com.techgenius.tvoslauncher.home.showLaunchDim
import com.techgenius.tvoslauncher.media.Store
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.media.WatchCloud
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.GEAR_KEY
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.MAX_SHELF_ITEMS
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.MORE_KEY
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_CARD_GAP_DP
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_CARD_H_DP
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_CARD_W_DP
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_HEADER_GAP_DP
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_LEFT_DP
import com.techgenius.tvoslauncher.scene.SceneHome.WatchCardData
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.buildKeepWatchingShelf() {
    val pad = dp(SHELF_HEADER_GAP_DP)
    shelfBox =
        object : LinearLayout(host) {
            public override fun hasOverlappingRendering(): Boolean {
                return false
            }
        }
    shelfBox!!.setOrientation(LinearLayout.VERTICAL)
    shelfBox!!.setClipChildren(false)
    shelfBox!!.setClipToPadding(false)
    shelfBox!!.setVisibility(View.GONE)

    shelfHeader = TextView(host)
    Ui.textSize(shelfHeader!!, 11.5f)
    shelfHeader!!.setTypeface(Ui.font(host, "semibold"))
    shelfHeader!!.setTextColor(-0x380b0b0a)
    shelfHeader!!.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), -0x80000000)
    shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
    val hlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    hlp.bottomMargin = 0
    hlp.leftMargin = pad + dp(2f)
    shelfBox!!.addView(shelfHeader, hlp)

    shelfRow =
        object : LinearLayout(host) {
            public override fun hasOverlappingRendering(): Boolean {
                return false
            }
        }
    shelfRow!!.setOrientation(LinearLayout.HORIZONTAL)
    shelfRow!!.setClipChildren(false)
    shelfRow!!.setClipToPadding(false)
    shelfRow!!.setPadding(pad, pad, pad, pad)

    shelfScroll = android.widget.HorizontalScrollView(host)
    shelfScroll!!.setHorizontalScrollBarEnabled(false)
    shelfScroll!!.setOverScrollMode(View.OVER_SCROLL_NEVER)
    shelfScroll!!.setFocusable(false)
    shelfScroll!!.setClipChildren(false)
    shelfScroll!!.setClipToPadding(false)
    shelfScroll!!.addView(
        shelfRow,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    shelfBox!!.addView(
        shelfScroll,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val slp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        )
    slp.leftMargin = dp(SHELF_LEFT_DP) - pad
    slp.rightMargin = dp(SHELF_LEFT_DP) - pad
    slp.topMargin = shelfTopPx
    overlay!!.addView(shelfBox, slp)
}

internal fun SceneHome.hideDashboardImmediate() {
    dashboardHiding = false
    if (dashboardBox != null) {
        dashboardBox!!.animate()!!.cancel()
        dashboardBox!!.setAlpha(1f)
        dashboardBox!!.setTranslationY(0f)
        dashboardBox!!.setVisibility(View.GONE)
    }
}

internal fun SceneHome.refreshKeepWatching() {
    if (shelfRow == null) return
    shelfHeader!!.setText(I18n.resourceString(host, R.string.text_continue_watching_5df929))
    if (!host.cwEnabled() || moreExpanded) {
        pkgWatchCache.clear()
        hideShelf()
        return
    }
    val curPkg = activeShelfPkg
    val dockPkgs = ArrayList<String?>()
    for (e in dockEntries) {
        if (
            (e != null &&
                e.pkg != null &&
                !e.pkg!!.isEmpty() &&
                GEAR_KEY != e.key &&
                MORE_KEY != e.key)
        ) {
            val p = watchPopupFor(e.pkg)
            if (p == null) {
                dockPkgs.add(e.pkg)
            }
        }
    }
    val gen = ++shelfLoadGen
    host.io.execute({
        if (curPkg != null && !curPkg.isEmpty()) {
            val curCards = loadWatchCardsForPackage(curPkg)
            pkgWatchCache.put(curPkg, curCards)
            host.handler.post({
                if (gen != shelfLoadGen || curPkg != activeShelfPkg) return@post
                populateWatchRow(curPkg, curCards)
            })
        }
        for (p in dockPkgs) {
            if (p == curPkg) continue
            val cards = loadWatchCardsForPackage(p)
            pkgWatchCache.put(p!!, cards)
            for (cd in cards) {
                if (
                    cd!!.thumb == null && cd.backdropUrl != null && !cd.backdropUrl!!.isEmpty()
                ) {
                    val b = Suggestions.image(host, cd.backdropUrl, "w300", 240)
                    if (b != null) {
                        shelfThumbs.put(cd.backdropUrl, b)
                        cd.thumb = b
                    }
                }
            }
        }
    })
}

internal fun SceneHome.hideShelfImmediate() {
    activeShelfTile = null
    activeShelfPkg = null
    lastWatchSig = ""
    shelfHiding = false
    if (shelfRow != null) shelfRow!!.removeAllViews()
    shelfCards.clear()
    if (shelfBox != null) {
        shelfBox!!.animate()!!.cancel()
        shelfBox!!.setAlpha(1f)
        shelfBox!!.setTranslationY(0f)
        shelfBox!!.setVisibility(View.GONE)
    }
}

internal fun SceneHome.loadWatchCardsForPackage(pkg: String?): List<WatchCardData?> {
    val out = ArrayList<WatchCardData?>()
    if (pkg == null || pkg.isEmpty()) return out
    var cloud: WatchCloud? = null
    if (nuvioCloud != null && nuvioCloud.ownsPackage(pkg)) cloud = nuvioCloud
    else if (stremioCloud != null && stremioCloud.ownsPackage(pkg)) cloud = stremioCloud
    if (cloud != null && cloud.popupEnabled() && cloud.isSignedIn()) {
        try {
            var cloudItems: List<WatchCloud.Item?>? = cloud.loadCache(cloud.profile())
            if (cloudItems == null || cloudItems.isEmpty()) {
                cloudItems = cloud.continueWatching(cloud.profile(), MAX_SHELF_ITEMS)
            }
            if (cloudItems != null) {
                val appName = host.appLabel(pkg)
                for (it in cloudItems) {
                    if (out.size >= MAX_SHELF_ITEMS) break
                    val c = WatchCardData()
                    c.key =
                        cloud.name()!!.lowercase(java.util.Locale.ROOT) + ":" + it!!.contentId
                    c.pkg = pkg
                    c.appName = appName
                    c.title =
                        if ((it.title == null || it.title!!.isEmpty()))
                            (if (it.isSeries) I18n.resourceString(host, R.string.text_series)
                            else I18n.resourceString(host, R.string.text_movie))
                        else it.title
                    val sub = StringBuilder()
                    if (it.season >= 0 && it.episode >= 0)
                        sub.append('S').append(it.season).append(" · E").append(it.episode)
                    else if (it.episode >= 0) sub.append('E').append(it.episode)
                    val leftMin = Math.max(0, it.duration - it.position) / 60_000L
                    if (it.upNext) {
                        if (sub.length > 0) sub.append(" · ")
                        sub.append(I18n.resourceString(host, R.string.text_up_next))
                    } else if (leftMin > 0) {
                        if (sub.length > 0) sub.append(" · ")
                        sub.append(leftMin)
                            .append(I18n.resourceString(host, R.string.text_min_left))
                    }
                    if (sub.length == 0)
                        sub.append(I18n.resourceString(host, R.string.text_resume_playback))
                    c.subtitle = sub.toString()
                    c.progress = Math.max(0.05, Math.min(1.0, it.fraction())).toFloat()
                    val base = it.baseId()
                    c.backdropUrl =
                        if ((base != null && base.startsWith("tt")))
                            "https://images.metahub.space/background/medium/" + base + "/img"
                        else it.poster
                    if (c.backdropUrl != null && !c.backdropUrl!!.isEmpty()) {
                        c.thumb = shelfThumbs.get(c.backdropUrl)
                    }
                    out.add(c)
                }
                if (!out.isEmpty()) return out
            }
        } catch (ignored: Exception) {}
    }
    val cw = Store.listForPackage(host, pkg, MAX_SHELF_ITEMS)
    val appName = host.appLabel(pkg)
    for (it in cw) {
        if (out.size >= MAX_SHELF_ITEMS) break
        val c = WatchCardData()
        c.key = it!!.key
        c.pkg = pkg
        c.appName = appName
        c.title = it.title
        if (
            it.remainingMin > 0 &&
                it.overview != null &&
                !it.overview!!.isEmpty() &&
                it.overview != it.title
        ) {
            c.subtitle =
                it.overview +
                    " · " +
                    it.remainingMin.toString() +
                    I18n.resourceString(host, R.string.text_min_left)
        } else if (it.remainingMin > 0) {
            c.subtitle =
                it.remainingMin.toString() + I18n.resourceString(host, R.string.text_min_left)
        } else if (it.overview != null && !it.overview!!.isEmpty()) {
            c.subtitle = it.overview
        } else {
            c.subtitle = I18n.resourceString(host, R.string.text_resume_playback)
        }
        c.progress = if (it.progress > 0) it.progress else 0.08f
        c.backdropUrl = it.backdrop
        c.sourceItem = it
        c.removable = true
        if (it.backdrop != null && !it.backdrop!!.isEmpty()) {
            c.thumb = shelfThumbs.get(it.backdrop)
        }
        out.add(c)
    }
    return out
}

internal fun SceneHome.populateWatchRow(
    pkg: String?,
    cards: List<WatchCardData?>?,
    forcedFocusSlot: Int = -1,
) {
    if (
        (cards == null ||
            cards.isEmpty() ||
            !host.cwEnabled() ||
            moreExpanded ||
            moveDockIdx >= 0 ||
            pkg == null ||
            pkg != activeShelfPkg)
    ) {
        val wasFocusedInShelf = shelfCards.contains(host.getCurrentFocus())
        animateShelfOut()
        if (wasFocusedInShelf) {
            focusDock(focusedDockIdx)
        }
        if (
            !moreExpanded &&
                moveDockIdx < 0 &&
                !isAnyPopupShowing &&
                HomeDashboard.isShowWhenNoCw(host)
        ) {
            showDashboard()
        }
        return
    }
    hideDashboard()
    val wasVisible = shelfBox!!.getVisibility() == View.VISIBLE && !shelfHiding
    val sb = StringBuilder(pkg).append("::")
    run({
        var i = 0
        while (i < cards.size && i < MAX_SHELF_ITEMS) {
            val c = cards.get(i)
            sb.append(c!!.key)
                .append('|')
                .append(c.title)
                .append('|')
                .append(c.subtitle)
                .append('|')
                .append(c.progress)
                .append(';')
            i++
        }
    })
    val sig = sb.toString()
    if (sig == lastWatchSig && !shelfCards.isEmpty() && wasVisible) {
        if (forcedFocusSlot >= 0) {
            shelfCards.get(Math.min(forcedFocusSlot, shelfCards.size - 1))!!.requestFocus()
        }
        return
    }
    val currentSlot = shelfCards.indexOf(host.getCurrentFocus())
    val focusedSlot = if (forcedFocusSlot >= 0) forcedFocusSlot else currentSlot
    lastWatchSig = sig
    if (dockBox != null) dockBox!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
    shelfRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
    shelfRow!!.removeAllViews()
    shelfCards.clear()
    if (shelfScroll != null) shelfScroll!!.scrollTo(0, 0)
    val cardW = dp(SHELF_CARD_W_DP)
    val cardH = dp(SHELF_CARD_H_DP)
    val gap = dp(SHELF_CARD_GAP_DP)
    var i = 0
    while (i < cards.size && i < MAX_SHELF_ITEMS) {
        val idx = i
        val data = cards.get(i)
        val card = buildWatchCard(data, idx, cardW, cardH)
        val lp = LinearLayout.LayoutParams(cardW, cardH)
        if (i > 0) lp.leftMargin = gap
        shelfRow!!.addView(card, lp)
        shelfCards.add(card)
        i++
    }
    val wasHiding = shelfHiding
    shelfHiding = false
    shelfBox!!.animate()!!.cancel()
    shelfBox!!.setVisibility(View.VISIBLE)
    if (wasVisible || isAnyPopupShowing || cwAnimSuppressed()) {
        // Switching between apps that both have a continue-watching row: no re-animation.
        shelfBox!!.setAlpha(1f)
        shelfBox!!.setTranslationY(0f)
    } else {
        if (!wasHiding) {
            shelfBox!!.setAlpha(0f)
            shelfBox!!.setTranslationY(dp(10f).toFloat())
        }
        shelfBox!!
            .animate()!!
            .alpha(1f)
            .translationY(0f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .withEndAction(null)
            .start()
    }
    shelfRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
    if (focusedSlot >= 0 && !shelfCards.isEmpty()) {
        shelfCards.get(Math.min(focusedSlot, shelfCards.size - 1))!!.requestFocus()
    }
    if (dockBox != null) dockBox!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
}

internal fun SceneHome.watchCard(
    d: WatchCardData?,
    cardW: Int,
    cardH: Int,
    onFocus: View.OnFocusChangeListener?,
): WatchTile {
    val card = WatchTile(host, d!!, getSquareAppLogo(d.pkg))
    val r = dp(15f).toFloat()
    val glass =
        LiquidGlass(
            r,
            0x5C1E141C,
            host.glassSource,
            host.screenW,
            host.screenH,
            host.unit,
        )
    glass.lens = dp(6f).toFloat()
    glass.rimStrength = 0.42f
    card.setBackground(glass)

    card.setOnFocusChangeListener({ v, has ->
        v!!
            .animate()!!
            .scaleX(if (has) 1.035f else 1f)
            .scaleY(if (has) 1.035f else 1f)
            .translationY((if (has) -dp(2f) else 0).toFloat())
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .start()
        if (onFocus != null) onFocus.onFocusChange(v, has)
    })
    return card
}

/**
 * Placeholder version of [.watchCard]: same glass card and layout, with soft blocks where the
 * thumbnail, app name, title, subtitle and progress bar go. The blocks pulse gently; `index`
 * staggers the pulse so a row of them ripples. Not focusable.
 */
internal fun SceneHome.ghostWatchCard(index: Int): View {
    val card = LinearLayout(host)
    card.setOrientation(LinearLayout.HORIZONTAL)
    card.setGravity(Gravity.CENTER_VERTICAL)
    val pad = dp(8f)
    card.setPadding(pad, pad, dp(12f), pad)
    val glass =
        LiquidGlass(
            dp(15f).toFloat(),
            0x5C1E141C,
            host.glassSource,
            host.screenW,
            host.screenH,
            host.unit,
        )
    glass.lens = dp(6f).toFloat()
    glass.rimStrength = 0.42f
    card.setBackground(glass)

    val thumb = ghostBlock(dp(8.5f).toFloat())
    card.addView(thumb, LinearLayout.LayoutParams(dp(84f), dp(48f)))

    val body = LinearLayout(host)
    body.setOrientation(LinearLayout.VERTICAL)
    body.setGravity(Gravity.CENTER_VERTICAL)
    val blp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    blp.leftMargin = dp(10f)
    card.addView(body, blp)

    // App name, title, subtitle: widths vary a little per card so the row doesn't look stamped.
    val lines =
        arrayOf<FloatArray?>(
            floatArrayOf(44f, 7f, 0f),
            floatArrayOf((if (index % 2 == 0) 132 else 108).toFloat(), 11f, 5f),
            floatArrayOf((if (index % 2 == 0) 78 else 92).toFloat(), 8f, 5f),
        )
    for (l in lines) {
        val b = ghostBlock(dp(3.5f).toFloat())
        val lp = LinearLayout.LayoutParams(dp(l!![0]), dp(l[1]))
        lp.topMargin = dp(l[2])
        body.addView(b, lp)
    }
    val bar = ghostBlock(dp(1.5f).toFloat())
    val plp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2.5f))
    plp.topMargin = dp(7f)
    body.addView(bar, plp)

    val pulse = ValueAnimator.ofFloat(0.45f, 1f)
    pulse!!.setDuration(850)
    pulse.setStartDelay(index * 140L)
    pulse.setRepeatMode(ValueAnimator.REVERSE)
    pulse.setRepeatCount(ValueAnimator.INFINITE)
    pulse.addUpdateListener({ a ->
        val alpha = a.getAnimatedValue() as Float
        thumb.setAlpha(alpha)
        body.setAlpha(alpha)
    })
    card.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            public override fun onViewAttachedToWindow(v: View) {
                if (!pulse.isStarted()) pulse.start()
            }

            public override fun onViewDetachedFromWindow(v: View) {
                pulse.cancel()
            }
        }
    )
    return card
}

internal fun SceneHome.openWatchCard(d: WatchCardData) {
    if (d.sourceItem != null) {
        host.openHeroItem(d.sourceItem!!)
        return
    }
    if (d.pkg != null && !d.pkg!!.isEmpty()) {
        for (e in host.all.values) {
            if (d.pkg == e!!.pkg && e.launch != null) {
                host.launchAnimated(null, e)
                return
            }
        }
        var launch = host.getPackageManager().getLeanbackLaunchIntentForPackage(d.pkg!!)
        if (launch == null) launch = host.getPackageManager().getLaunchIntentForPackage(d.pkg!!)
        if (launch != null) {
            host.showLaunchDim()
            if (Suggestions.start(host, launch)) {
                host.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                val pkg = d.pkg
                host.io.execute({ host.noteLaunched(pkg) })
            } else {
                host.clearLaunchDim()
            }
            return
        }
    }
    // Fallback: open first streaming app or show toast
    if (!host.apps.isEmpty()) {
        host.launchAnimated(
            shelfCards.get(Math.min(focusedShelfIdx, shelfCards.size - 1)),
            host.apps.get(0)!!,
        )
    }
}
