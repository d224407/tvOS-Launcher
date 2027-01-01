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
import com.techgenius.tvoslauncher.MainActivity.Companion.LIFT
import com.techgenius.tvoslauncher.MainActivity.Companion.topShade
import com.techgenius.tvoslauncher.MainActivity.Status
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.endMovingWidget
import com.techgenius.tvoslauncher.dashboard.moveActiveWidget
import com.techgenius.tvoslauncher.media.Store
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.showWatchCardMenu
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

// ---------------------------------------------------------------- suggestions carousel

internal fun MainActivity.heroLayer(): ImageView? {
    val v = ImageView(this)
    v.setScaleType(ImageView.ScaleType.CENTER_CROP)
    v.setAlpha(0f)
    return v
}

/**
 * Title logo (or title), meta line, overview, "Open in \u2026" capsule and page dots,
 * bottom-left of the shelf.
 */
internal fun MainActivity.buildHeroInfo(shelf: FrameLayout) {
    heroInfo = LinearLayout(this)
    heroInfo!!.setOrientation(LinearLayout.VERTICAL)
    heroInfo!!.setClipChildren(false)
    heroInfo!!.setClipToPadding(false)
    heroInfo!!.setAlpha(0f)
    heroProvider = ImageView(this)
    heroProvider!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
    heroProvider!!.setOutlineProvider(roundedOutline(floatArrayOf(dp(7f).toFloat())))
    heroProvider!!.setClipToOutline(true)
    heroProvider!!.setElevation(dp(2f).toFloat())
    val pvlp = LinearLayout.LayoutParams(dp(30f), dp(30f))
    pvlp.bottomMargin = dp(12f)
    heroInfo!!.addView(heroProvider, pvlp)
    heroLogo = ImageView(this)
    heroLogo!!.setAdjustViewBounds(true)
    heroLogo!!.setScaleType(ImageView.ScaleType.FIT_START)
    heroLogo!!.setMaxWidth(dp(260f))
    heroLogo!!.setMaxHeight(dp(90f))
    heroInfo!!.addView(
        heroLogo,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    heroTitle = text(36f, Ui.font(this, "display"), 1f)
    heroTitle!!.setLetterSpacing(-0.02f)
    heroTitle!!.setIncludeFontPadding(false)
    heroTitle!!.setMaxLines(2)
    heroTitle!!.setEllipsize(TextUtils.TruncateAt.END)
    heroInfo!!.addView(
        heroTitle,
        LinearLayout.LayoutParams(dp(420f), ViewGroup.LayoutParams.WRAP_CONTENT),
    )
    heroMeta = text(12.5f, Ui.font(this, "medium"), 0.8f)
    val mlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    mlp.topMargin = dp(10f)
    heroInfo!!.addView(heroMeta, mlp)
    heroOverview = text(12.5f, Ui.font(this, "regular"), 0.8f)
    heroOverview!!.setMaxLines(2)
    heroOverview!!.setEllipsize(TextUtils.TruncateAt.END)
    heroOverview!!.setLineSpacing(0f, 1.15f)
    val olp = LinearLayout.LayoutParams(dp(380f), ViewGroup.LayoutParams.WRAP_CONTENT)
    olp.topMargin = dp(6f)
    heroInfo!!.addView(heroOverview, olp)
    heroButton = LinearLayout(this)
    heroButton!!.setOrientation(LinearLayout.HORIZONTAL)
    heroButton!!.setGravity(Gravity.CENTER_VERTICAL)
    heroButton!!.setPadding(dp(18f), 0, dp(20f), 0)
    heroBtnBg = GradientDrawable()
    heroBtnBg!!.setCornerRadius(dp(16f).toFloat())
    heroBtnBg!!.setColor(0x47FFFFFF)
    heroButton!!.setBackground(heroBtnBg)
    heroBtnText = text(13f, Ui.font(this, "semibold"), 1f)
    heroBtnText!!.setShadowLayer(0f, 0f, 0f, 0)
    heroButton!!.addView(heroBtnText)
    heroBtnIcon = ImageView(this)
    heroBtnIcon!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
    heroBtnIcon!!.setOutlineProvider(roundedOutline(floatArrayOf(dp(5f).toFloat())))
    heroBtnIcon!!.setClipToOutline(true)
    val iclp = LinearLayout.LayoutParams(dp(22f), dp(22f))
    iclp.leftMargin = dp(9f)
    heroButton!!.addView(heroBtnIcon, iclp)
    // Resume / Open capsule, plus a Remove capsule on Continue Watching items (Right reaches
    // it).
    val btnRow = LinearLayout(this)
    btnRow.setOrientation(LinearLayout.HORIZONTAL)
    btnRow.setClipChildren(false)
    btnRow.addView(
        heroButton,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)),
    )
    heroRemove = text(13f, Ui.font(this, "semibold"), 1f)
    heroRemove!!.setShadowLayer(0f, 0f, 0f, 0)
    heroRemove!!.setText("\u2715  " + I18n.resourceString(this, R.string.text_remove_8d75c6))
    heroRemove!!.setGravity(Gravity.CENTER)
    heroRemove!!.setPadding(dp(16f), 0, dp(18f), 0)
    heroRemoveBg = GradientDrawable()
    heroRemoveBg!!.setCornerRadius(dp(16f).toFloat())
    heroRemoveBg!!.setColor(0x47FFFFFF)
    heroRemove!!.setBackground(heroRemoveBg)
    heroRemove!!.setVisibility(View.GONE)
    val rlp2 = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f))
    rlp2.leftMargin = dp(10f)
    btnRow.addView(heroRemove, rlp2)
    val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f))
    blp.topMargin = dp(14f)
    heroInfo!!.addView(btnRow, blp)
    // Overview and button only show while the carousel itself is focused (tvOS).
    heroOverview!!.setAlpha(0f)
    heroButton!!.setAlpha(0f)
    heroOverview!!.setVisibility(View.GONE)
    heroButton!!.setVisibility(View.GONE)
    val ilp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        )
    val room = dp(12f)
    heroInfo!!.setPadding(room, room, room, room)
    ilp.leftMargin = side - room
    ilp.bottomMargin = dp(40f) - room
    root!!.addView(heroInfo, ilp)
    heroInfo!!.setTranslationY(heroInfoRestY())

    heroDots = LinearLayout(this)
    heroDots!!.setOrientation(LinearLayout.HORIZONTAL)
    heroDots!!.setAlpha(0f)
    val dlp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
        )
    dlp.bottomMargin = dp(22f)
    root!!.addView(heroDots, dlp)
    heroDots!!.setTranslationY(heroDotsRestY())

    // Up Next strip (Continue Watching): thumbnails with progress, shown while the shelf is
    // focused.
    heroStrip = LinearLayout(this)
    heroStrip!!.setOrientation(LinearLayout.HORIZONTAL)
    heroStrip!!.setClipChildren(false)
    heroStrip!!.setClipToPadding(false)
    heroStrip!!.setVisibility(View.GONE)
    val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(64f))
    slp.topMargin = dp(16f)
    heroInfo!!.addView(heroStrip, slp)

    // Empty state for Continue Watching.
    shelfEmpty = text(15f, Ui.font(this, "medium"), 0f)
    shelfEmpty!!.setGravity(Gravity.CENTER)
    val elp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        )
    shelf.addView(shelfEmpty, elp)

    buildSwitcher()

    // The shelf itself is the carousel's focus target (UP from the dock).
    shelf.setFocusable(false)
    shelf.setOnFocusChangeListener({ v, has -> heroFocused(has) })
}

/**
 * News layout (editorial, built for reading): a blurred, darkened copy of the photo fills the
 * screen, the photo itself sits sharp on the right ~60% and fades in from the left, and the
 * left side is a near-solid dark panel for the headline and summary. Baked once per story.
 */
internal fun MainActivity.bakeNews(src: Bitmap?): Bitmap? {
    if (src == null) return null
    val tw = Math.min(1280, screenW)
    val th = tw * screenH / screenW
    val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    // Background: the photo shrunk to a few dozen pixels and stretched back (a cheap blur),
    // darkened.
    val tiny =
        Bitmap.createScaledBitmap(
            src,
            32,
            Math.max(1, 32 * src.getHeight() / src.getWidth()),
            true,
        )
    c.drawBitmap(tiny, null, android.graphics.RectF(0f, 0f, tw.toFloat(), th.toFloat()), p)
    tiny.recycle()
    c.drawColor(-0x4cf4f4f0)
    // The photo, centre-cropped into the right 60%, with a soft left edge.
    val dst = android.graphics.RectF(tw * 0.4f, 0f, tw.toFloat(), th.toFloat())
    val scale = Math.max(dst.width() / src.getWidth(), dst.height() / src.getHeight())
    val sw = dst.width() / scale
    val sh = dst.height() / scale
    val from =
        Rect(
            ((src.getWidth() - sw) / 2).toInt(),
            ((src.getHeight() - sh) / 2).toInt(),
            ((src.getWidth() + sw) / 2).toInt(),
            ((src.getHeight() + sh) / 2).toInt(),
        )
    val layer = c.saveLayer(dst, null)
    c.drawBitmap(src, from, dst, p)
    val mask = Paint()
    mask.setXfermode(
        android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    )
    mask.setShader(
        LinearGradient(
            dst.left,
            0f,
            dst.left + dst.width() * 0.35f,
            0f,
            0x00000000,
            -0x1000000,
            Shader.TileMode.CLAMP,
        )
    )
    c.drawRect(dst, mask)
    c.restoreToCount(layer)
    src.recycle()
    // Reading panel on the left, then the usual bottom shade for the dock.
    p.setShader(
        LinearGradient(
            0f,
            0f,
            tw * 0.62f,
            0f,
            intArrayOf(-0xdf4f4f0, -0x26f4f4f0, 0x000B0B10),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP,
        )
    )
    c.drawRect(0f, 0f, tw * 0.62f, th.toFloat(), p)
    p.setShader(
        LinearGradient(
            0f,
            0f,
            0f,
            th.toFloat(),
            intArrayOf(0x00000000, 0x26000000, -0x4d000000),
            null,
            Shader.TileMode.CLAMP,
        )
    )
    c.drawRect(0f, 0f, tw.toFloat(), th.toFloat(), p)
    topShade(c, tw, th)
    return out
}

/** Info block sits just above the dock while a dock app is focused... */
internal fun MainActivity.heroInfoRestY(): Float {
    return (-(screenH - shelfH) + dp(40f) - dp(36f)).toFloat()
}

/** ...and the page dots sit centred between the info and the dock. */
internal fun MainActivity.heroDotsRestY(): Float {
    return (-(screenH - shelfH) + dp(22f) - dp(12f)).toFloat()
}

/**
 * Classic Appearance top shelf now behaves like Night Scenes:
 * - When an app with Continue Watching content is focused, shows the Continue Watching card
 *   row.
 * - When an app without Continue Watching content is focused, shows the clean wallpaper (+ Big
 *   Clock).
 * - When Settings / Other Apps / Inputs / top bar / no app is focused, shows the 4-widget Home
 *   Dashboard.
 */
internal fun MainActivity.loadHero() {
    if (shelfEmpty != null) shelfEmpty!!.setAlpha(0f)
    heroItems = ArrayList<Suggestions.Item?>()
    if (shelfView != null) shelfView!!.setFocusable(false)
    setHeroShown(false)
    activeClassicCwPkg = null
    if (!Scenes.isScenesLook(this)) {
        syncClassicTopShelfForIndex(focusedIndex)
    }
}

internal fun MainActivity.setHeroItems(items: List<Suggestions.Item?>) {
    var items = items
    // Keep the carousel where it was when the list is refreshed (same title -> same position).
    val curTitle =
        if (heroItems.isEmpty()) null
        else heroItems.get(Math.min(heroIndex, heroItems.size - 1))!!.title
    val same = curTitle != null && heroFront!!.getDrawable() != null
    if (items.size > 24) items = ArrayList<Suggestions.Item?>(items.subList(0, 24))
    heroItems = items
    var keep = 0
    run({
        var i = 0
        while (curTitle != null && i < items.size) {
            if (items.get(i)!!.title == curTitle) keep = i
            i++
        }
    })
    heroIndex = keep
    shelfView!!.setFocusable(!items.isEmpty())
    heroDots!!.removeAllViews()
    run({
        var i = 0
        while (i < items.size && items.size > 1 && !continueMode()) {
            val d = View(this)
            val g = GradientDrawable()
            g.setShape(GradientDrawable.OVAL)
            g.setColor(Color.WHITE)
            d.setBackground(g)
            val lp = LinearLayout.LayoutParams(dp(5f), dp(5f))
            lp.rightMargin = dp(5f)
            heroDots!!.addView(d, lp)
            i++
        }
    })
    buildStrip(items)
    if (items.isEmpty()) {
        setHeroShown(false)
        return
    }
    val f = getCurrentFocus()
    val i = tiles.indexOf(f)
    val dock = f === shelfView || (hasDock() && i >= 0 && i < Math.max(1, currentDockCols))
    setHeroShown(dock)
    if (!(same && items.get(keep)!!.title == curTitle)) showHero(keep, 0)
    else
        for (j in 0 until heroDots!!.getChildCount()) heroDots!!
            .getChildAt(j)!!
            .setAlpha(if (j == keep) 1f else 0.35f)
    val pre = items
    io.execute({
        for (it in pre) {
            Suggestions.image(
                this,
                it!!.backdrop,
                "w1280",
                64,
            ) // downloads to disk; tiny decode
            Suggestions.logoFor(this, it)
        }
    })
}

/** Carousel vs launcher background: crossfade between them. */
internal fun MainActivity.setHeroShown(show: Boolean) {
    var show = show
    show = show && !heroItems.isEmpty() && !folderMode
    if (show == heroShown) return
    heroShown = show
    if (!Scenes.isScenesLook(this)) {
        glassBg = if (show && heroBlur != null) heroBlur else wallBlur
        invalidateGlass()
    }
    val a = if (show) 1f else 0f
    if (show) {
        heroFront!!.setVisibility(View.VISIBLE)
    } else {
        wallView!!.setVisibility(View.VISIBLE)
    }
    val dur = if (show) 360 else 220
    heroFront!!
        .animate()!!
        .alpha(a)
        .setDuration(dur.toLong())
        .withEndAction({
            if (heroShown && heroFront!!.getAlpha() >= 1f) {
                wallView!!.setVisibility(View.INVISIBLE)
            } else if (!heroShown && heroFront!!.getAlpha() <= 0f) {
                heroFront!!.setVisibility(View.GONE)
                heroBack!!.setVisibility(View.GONE)
            }
        })
        .start()
    heroScrim!!.setVisibility(View.GONE)

    heroInfo!!.animate()!!.alpha(a).setDuration(dur.toLong()).start()
    heroDots!!.animate()!!.alpha(a).setDuration(dur.toLong()).start()
    chevron!!.animate()!!.alpha(1f - a).setDuration(dur.toLong()).start()
    heroBack!!.animate()!!.alpha(0f).setDuration(dur.toLong()).start()
    handler.removeCallbacks(heroAdvance)
    if (show) scheduleAdvance()
}

internal fun MainActivity.heroStep(dir: Int, user: Boolean) {
    if (heroItems.size < 2) return
    showHero((heroIndex + dir + heroItems.size) % heroItems.size, dir)
    if (!user || !shelfView!!.hasFocus()) scheduleAdvance()
}

/** dir: +1 next, -1 previous, 0 first show (no slide). */
internal fun MainActivity.showHero(index: Int, dir: Int) {
    heroIndex = index
    val it = heroItems.get(index)
    for (i in 0 until heroDots!!.getChildCount()) {
        heroDots!!
            .getChildAt(i)!!
            .animate()!!
            .alpha(if (i == index) 1f else 0.35f)
            .setDuration(250)
            .start()
    }
    val want = index
    io.execute({
        val raw = Suggestions.image(this, it!!.backdrop, "w1280", Math.min(1280, screenW))
        val bd = if ("news" == it.type) bakeNews(raw) else bakeScrims(raw)
        val bdBlur = Ui.glassBackdrop(bd, 160, 90)
        val logoPath = Suggestions.logoFor(this, it)
        val logo =
            if (logoPath.isEmpty()) null else Suggestions.image(this, logoPath, "w500", 500)
        handler.post({
            if (heroIndex != want || heroItems.isEmpty()) return@post
            applyHeroInfo(it, logo, dir)
            if (bd != null) crossfadeHero(bd, dir)
            if (bdBlur != null) {
                heroBlur = bdBlur
                if (heroShown) {
                    glassBg = heroBlur
                    invalidateGlass()
                }
            }
        })
    })
}

/**
 * Artwork transition (tvOS carousel): the new image slides in from the side you pressed and
 * fades up over the old one, which drifts the other way and fades out.
 */
internal fun MainActivity.crossfadeHero(bd: Bitmap?, dir: Int) {
    val next = heroBack
    heroBack = heroFront
    heroFront = next
    val old = heroBack
    next!!.animate()!!.cancel()
    next.setImageBitmap(bd)
    val target = if (heroShown) 1f else 0f
    if (dir == 0 || !heroShown) {
        next.setTranslationX(0f)
        next.setAlpha(target)
        old!!.setAlpha(0f)
        return
    }
    next.setTranslationX(screenW.toFloat() * 0.12f * dir.toFloat())
    next.setAlpha(0f)
    next.animate()!!.translationX(0f).alpha(1f).setDuration(650).setInterpolator(EASE).start()
    old!!.animate()!!.cancel()
    old.animate()!!
        .translationX((-screenW).toFloat() * 0.06f * dir.toFloat())
        .alpha(0f)
        .setDuration(650)
        .setInterpolator(EASE)
        .withEndAction({ old.setTranslationX(0f) })
        .start()
}

internal fun MainActivity.heroFocused(has: Boolean) {
    if (has && !heroRequested) {
        // Android parked focus here on its own (startup/rebuild): hand it back to the dock.
        handler.post({ focusIndex(Math.min(focusedIndex, Math.max(0, tiles.size - 1))) })
        return
    }
    if (!has) heroRequested = false
    if (has) {
        setHeroShown(true)
        heroButton!!
            .animate()!!
            .scaleX(1.08f)
            .scaleY(1.08f)
            .setDuration(220)
            .setInterpolator(LIFT)
            .start()
        heroButton!!.setElevation(dp(10f).toFloat())
        heroBtnBg!!.setColor(-0x1)
        heroBtnText!!.setTextColor(-0xeeeeec)
        scroll!!.smoothScrollTo(0, 0)
        scroll!!
            .animate()!!
            .translationY((screenH - shelfH + dp(30f)).toFloat())
            .setDuration(380)
            .setInterpolator(EASE)
            .setUpdateListener(null)
            .withEndAction(Runnable({ this.invalidateGlass() }))
            .start()
        heroInfo!!.animate()!!.translationY(0f).setDuration(380).setInterpolator(EASE).start()
        heroDots!!.animate()!!.translationY(0f).setDuration(380).setInterpolator(EASE).start()
        heroOverview!!.setVisibility(View.VISIBLE)
        heroButton!!.setVisibility(if (heroIsNews()) View.GONE else View.VISIBLE)
        heroRemove!!.setVisibility(if (heroIsContinue()) View.VISIBLE else View.GONE)
        heroRemove!!.setAlpha(1f)
        if (continueMode() && heroStrip!!.getChildCount() > 0)
            heroStrip!!.setVisibility(View.VISIBLE)
        heroOverview!!.animate()!!.alpha(0.85f).setDuration(320).setStartDelay(80).start()
        heroButton!!.animate()!!.alpha(1f).setDuration(320).setStartDelay(80).start()
        handler.removeCallbacks(heroAdvance)
    } else {
        heroButton!!.animate()!!.scaleX(1f).scaleY(1f).setDuration(180).start()
        heroButton!!.setElevation(0f)
        heroBtnBg!!.setColor(0x47FFFFFF)
        heroBtnText!!.setTextColor(Color.WHITE)
        scroll!!
            .animate()!!
            .translationY(0f)
            .setDuration(340)
            .setInterpolator(EASE)
            .setUpdateListener(null)
            .withEndAction(Runnable({ this.invalidateGlass() }))
            .start()
        heroInfo!!
            .animate()!!
            .translationY(heroInfoRestY())
            .setDuration(340)
            .setInterpolator(EASE)
            .start()
        heroDots!!
            .animate()!!
            .translationY(heroDotsRestY())
            .setDuration(340)
            .setInterpolator(EASE)
            .start()
        if (!heroIsNews()) {
            heroOverview!!
                .animate()!!
                .alpha(0f)
                .setDuration(160)
                .setStartDelay(0)
                .withEndAction({ heroOverview!!.setVisibility(View.GONE) })
                .start()
        }
        heroButton!!
            .animate()!!
            .alpha(0f)
            .setDuration(160)
            .setStartDelay(0)
            .withEndAction({ heroButton!!.setVisibility(View.GONE) })
            .start()
        if (removeSelected) selectRemove(false)
        heroRemove!!.setVisibility(View.GONE)
        heroStrip!!.setVisibility(View.GONE)
        scheduleAdvance()
    }
}

internal fun MainActivity.heroIsContinue(): Boolean {
    return heroIndex >= 0 &&
        heroIndex < heroItems.size &&
        !heroItems.get(heroIndex)!!.pkg!!.isEmpty()
}

internal fun MainActivity.removeHeroItem(it: Suggestions.Item) {
    Store.remove(this, it.key)
    selectRemove(false)
    lastCwSig = ""
    heroVersion = -1
    toast(I18n.resourceString(this, R.string.message_removed, it.title))
    loadHero()
}

/** News stories have no button: they are read right on the shelf. */
internal fun MainActivity.heroIsNews(): Boolean {
    return heroIndex >= 0 &&
        heroIndex < heroItems.size &&
        "news" == heroItems.get(heroIndex)!!.type
}

/**
 * Carousel and capsule navigation: LEFT/RIGHT browse, OK opens, UP/DOWN move between capsule,
 * carousel and dock.
 */
internal fun MainActivity.heroKeys(ev: KeyEvent?): Boolean {
    if (moveIndex >= 0) return false
    val k = ev!!.getKeyCode()
    val down = ev.getAction() == KeyEvent.ACTION_DOWN
    val f = getCurrentFocus()
    val heroActive = shelfView!!.isFocusable() && !folderMode
    if (f === shelfView) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (down) {
                    if (removeSelected) selectRemove(false) else heroStep(-1, true)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) {
                    if (!removeSelected && heroIsContinue()) selectRemove(true)
                    else heroStep(1, true)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (!down && !heroItems.isEmpty()) {
                    if (removeSelected) removeHeroItem(heroItems.get(heroIndex)!!)
                    else openHeroItem(heroItems.get(heroIndex)!!)
                }
                return true
            }
            KeyEvent.KEYCODE_MENU -> {
                if (
                    !down && !heroItems.isEmpty() && !heroItems.get(heroIndex)!!.pkg!!.isEmpty()
                ) {
                    val it = heroItems.get(heroIndex)
                    val l = ArrayList<String?>()
                    val act = ArrayList<Runnable?>()
                    l.add(I18n.resourceString(this, R.string.text_resume_06852b))
                    act.add({ openHeroItem(it!!) })
                    l.add(
                        I18n.resourceString(this, R.string.text_remove_from_continue_watching)
                    )
                    act.add({
                        Store.remove(this, it!!.key)
                        heroItems = ArrayList<Suggestions.Item?>()
                        loadHero()
                    })
                    showMenu(heroButton, it!!.title, l, act, 1)
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) focusTop()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_BACK -> {
                if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                return true
            }
            else -> return false
        }
    }
    if (f === switcher) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (down) {
                    if (continueMode()) setShelfMode("suggest")
                    else if (weatherShown()) weatherCard!!.requestFocus()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                // Past the last tab, Right continues to the status row (Control Center).
                if (down) {
                    if (continueMode()) ccButton!!.requestFocus() else setShelfMode("continue")
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER -> {
                if (!down) setShelfMode(if (continueMode()) "suggest" else "continue")
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) ccButton!!.requestFocus()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_BACK -> {
                if (down) {
                    if (heroActive) {
                        heroRequested = true
                        shelfView!!.requestFocus()
                    } else {
                        focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                    }
                }
                return true
            }
            else -> return false
        }
    }
    if (
        f === classicWeatherButton ||
            f === refreshButton ||
            f === searchButton ||
            f === ccButton ||
            f === avatarView
    ) {
        // Status row, left to right: Weather (if Big Clock), Refresh, Search, Control Center,
        // profile.
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down) {
                if (f === avatarView) ccButton!!.requestFocus()
                else if (f === ccButton) {
                    if (
                        searchButton != null && searchButton!!.getVisibility() == View.VISIBLE
                    ) {
                        searchButton!!.requestFocus()
                    } else {
                        refreshButton!!.requestFocus()
                    }
                } else if (f === searchButton) refreshButton!!.requestFocus()
                else if (
                    f === refreshButton &&
                        classicWeatherButton != null &&
                        classicWeatherButton!!.getVisibility() == View.VISIBLE
                ) {
                    classicWeatherButton!!.requestFocus()
                } else if (switcher!!.getVisibility() == View.VISIBLE) switcher!!.requestFocus()
                else if (weatherShown()) weatherCard!!.requestFocus()
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down) {
                if (f === classicWeatherButton) refreshButton!!.requestFocus()
                else if (f === refreshButton) {
                    if (
                        searchButton != null && searchButton!!.getVisibility() == View.VISIBLE
                    ) {
                        searchButton!!.requestFocus()
                    } else {
                        ccButton!!.requestFocus()
                    }
                } else if (f === searchButton) ccButton!!.requestFocus()
                else if (
                    f === ccButton &&
                        avatarView != null &&
                        avatarView!!.getVisibility() == View.VISIBLE
                )
                    avatarView!!.requestFocus()
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
            if (down) focusBelowStatus()
            return true
        }
        return k == KeyEvent.KEYCODE_DPAD_UP
    }
    if (f === weatherCard) {
        when (k) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (down) focusTop()
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_BACK -> {
                if (down) {
                    focusBelowStatus()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT -> return true
            else -> return false
        }
    }
    val dashIdx = classicDashboardCards.indexOf(f)
    if (dashIdx >= 0) {
        if (HomeDashboard.isMovingWidget) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) HomeDashboard.moveActiveWidget(this, -1)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) HomeDashboard.moveActiveWidget(this, 1)
                return true
            }
            if (
                k == KeyEvent.KEYCODE_BACK ||
                    k == KeyEvent.KEYCODE_DPAD_UP ||
                    k == KeyEvent.KEYCODE_DPAD_DOWN
            ) {
                if (down) HomeDashboard.endMovingWidget(this)
                return true
            }
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && dashIdx > 0) classicDashboardCards.get(dashIdx - 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && dashIdx + 1 < classicDashboardCards.size)
                classicDashboardCards.get(dashIdx + 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) focusTop()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
            if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
            return true
        }
        return false
    }
    val cwIdx = classicCwCards.indexOf(f)
    if (cwIdx >= 0) {
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && cwIdx > 0) classicCwCards.get(cwIdx - 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && cwIdx + 1 < classicCwCards.size)
                classicCwCards.get(cwIdx + 1)!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) focusTop()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
            if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
            return true
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            if (!down && sceneHome != null && f!!.getTag() is SceneHome.WatchCardData) {
                val item = f.getTag() as SceneHome.WatchCardData?
                sceneHome!!.showWatchCardMenu(f, item!!)
                activeClassicCwPkg = null
            }
            return true
        }
        return false
    }
    val i = tiles.indexOf(f)
    if (i >= 0) {
        val cols = Math.max(1, currentDockCols)
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (down && i > 0) focusIndex(i - 1)
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down && i + 1 < tiles.size) focusIndex(i + 1)
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) {
                if (i < cols) {
                    if (
                        (!folderMode &&
                            classicDashboardBox != null &&
                            classicDashboardBox!!.getVisibility() == View.VISIBLE &&
                            !classicDashboardCards.isEmpty())
                    ) {
                        focusRememberedClassicDashboardCard()
                    } else if (
                        (!folderMode &&
                            classicCwBox != null &&
                            classicCwBox!!.getVisibility() == View.VISIBLE &&
                            !classicCwCards.isEmpty())
                    ) {
                        classicCwCards.get(0)!!.requestFocus()
                    } else if (heroActive) {
                        heroRequested = true
                        shelfView!!.requestFocus()
                    } else {
                        focusTop()
                    }
                } else {
                    focusIndex(i - cols)
                }
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                val curGridRow = i / cols
                val totalGridRows = (tiles.size + cols - 1) / cols
                if (curGridRow + 1 < totalGridRows) {
                    focusIndex(Math.min(i + cols, tiles.size - 1))
                }
            }
            return true
        }
    }
    return false
}

internal fun MainActivity.openHeroItem(it: Suggestions.Item) {
    if ("news" == it.type) return // news is read on the shelf; there is nothing to open
    if (it.pkg!!.isEmpty()) {
        Suggestions.open(this, it)
        return
    }
    Store.openContinueItem(
        this,
        it,
        {
            for (e in all.values) {
                if (it.pkg == e!!.pkg && e.launch != null) {
                    launchAnimated(heroButton, e)
                    return@openContinueItem
                }
            }
            var i = getPackageManager().getLeanbackLaunchIntentForPackage(it.pkg!!)
            if (i == null) i = getPackageManager().getLaunchIntentForPackage(it.pkg!!)
            if (i != null) {
                showLaunchDim()
                Suggestions.start(this, i)
                overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                val pkg = it.pkg
                io.execute({ noteLaunched(pkg) })
            }
        },
    )
}
