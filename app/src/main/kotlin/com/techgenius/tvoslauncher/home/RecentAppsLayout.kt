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
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.forceStopPackagesAsync
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.notifyMemoryCleaned
import com.techgenius.tvoslauncher.home.RecentAppsOverlay.RecentAppItem
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.byId
import com.techgenius.tvoslauncher.scene.getEnabledSceneIds
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.ui.RecentTile
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.getCustomAppIcon
import com.techgenius.tvoslauncher.wallpaper.hasCustomAppIcon
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashMap
import java.util.LinkedHashSet
import java.util.Locale

internal fun RecentAppsOverlay.getOverlayGlassBitmap(c: Context?, screenW: Int, screenH: Int): Bitmap? {
    try {
        if (
            (MainActivity.activeInstance != null &&
                MainActivity.activeInstance!!.resumed &&
                MainActivity.activeInstance!!.root != null)
        ) {
            val w = Math.max(1, screenW / 4)
            val h = Math.max(1, screenH / 4)
            val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cv = Canvas(snap)
            cv.scale(w / screenW.toFloat(), h / screenH.toFloat())
            MainActivity.activeInstance!!.root!!.draw(cv)
            val blurred = Ui.blur(snap, w / 2, h / 2, 4, 3)
            snap.recycle()
            if (blurred != null) {
                if (activeOwnedBackdrop != null && !activeOwnedBackdrop!!.isRecycled()) {
                    activeOwnedBackdrop!!.recycle()
                }
                activeOwnedBackdrop = blurred
                return blurred
            }
        }
    } catch (ignored: Throwable) {}

    if (cachedSceneBlur != null && !cachedSceneBlur!!.isRecycled()) {
        return cachedSceneBlur
    }
    try {
        val w = Math.max(1, screenW / 4)
        val h = Math.max(1, screenH / 4)
        val ids = Scenes.getEnabledSceneIds(c)
        val bgAsset =
            if ((ids != null && !ids.isEmpty())) Scenes.byId(ids.get(0))!!.bgAsset
            else "backgrounds/scene-night.jpg"
        val raw = Scenes.loadAssetBitmap(c, bgAsset, w, h)
        if (raw != null) {
            cachedSceneBlur = Ui.blur(raw, w / 2, h / 2, 4, 3)
            raw.recycle()
            return cachedSceneBlur
        }
    } catch (ignored: Throwable) {}

    return null
}

internal fun RecentAppsOverlay.buildRecentCard(
    c: Context?,
    item: RecentAppItem?,
    cardW: Int,
    cardH: Int,
    screenW: Int,
    screenH: Int,
    unit: Float,
): View {

    val badge = renderCardBitmap(c, item!!, dp(unit, 80f), dp(unit, 48f))
    val container =
        RecentTile(
            c!!,
            item.label!!,
            badge!!,
            renderCardBitmap(c, item, 480, 270)!!,
            cardW,
            cardH,
        )
    container.setTag(item)

    val clp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    clp.setMarginEnd(Math.round(cardW * -0.06f))
    container.setLayoutParams(clp)

    container.setOnFocusChangeListener({ v, hasFocus ->
        if (hasFocus) {
            updateDeckFocus(v, cardW, unit)
        }
    })

    container.setOnClickListener({ v ->
        dismiss()
        launchRecentApp(c, item)
    })

    container.setOnKeyListener({ v, keyCode, ev ->
        if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
        if (activeRow == null) return@setOnKeyListener false
        val idx = activeRow!!.indexOfChild(v)
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            val nextIdx = idx + (if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            if (nextIdx >= 0 && nextIdx < activeRow!!.getChildCount()) {
                activeRow!!.getChildAt(nextIdx)!!.requestFocus()
            }
            return@setOnKeyListener true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            closeSingleCard(c, v, cardW, screenH, unit, true)
            return@setOnKeyListener true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return@setOnKeyListener true
        }
        false
    })

    return container
}

internal fun RecentAppsOverlay.closeSingleCard(
    c: Context?,
    cardView: View?,
    cardW: Int,
    screenH: Int,
    unit: Float,
    refocusAfter: Boolean,
    killNow: Boolean = true,
) {
    if (activeRow == null || !(cardView!!.getTag() is RecentAppItem)) return
    val item = cardView.getTag() as RecentAppItem?
    cardView.setTag(null)
    val idx = activeRow!!.indexOfChild(cardView)
    val step = cardW + Math.round(cardW * -0.06f)

    cardView
        .animate()!!
        .translationY(-screenH * 0.62f)
        .alpha(0f)
        .setStartDelay(0)
        .setDuration(250)
        .setInterpolator(AccelerateInterpolator(1.35f))
        .withEndAction({
            if (activeRow == null) return@withEndAction
            // Prevent Android ViewGroup from auto-jumping focus to child 0 during removeView
            activeRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
            activeRow!!.removeView(cardView)
            activeRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)

            var lastAppIdx = -1
            for (i in 0 until activeRow!!.getChildCount()) {
                if (activeRow!!.getChildAt(i)!!.getTag() is RecentAppItem) {
                    lastAppIdx = i
                }
            }
            if (lastAppIdx < 0) {
                activeRow!!.removeAllViews()
                if (activeHintView != null) {
                    activeHintView!!.setVisibility(View.GONE)
                }
                if (activeEmptyView != null) {
                    activeEmptyView!!.setAlpha(0f)
                    activeEmptyView!!.setVisibility(View.VISIBLE)
                    activeEmptyView!!.animate()!!.alpha(1f).setDuration(200).start()
                }
                if (activeRoot != null) {
                    activeRoot!!.setFocusable(true)
                    activeRoot!!.requestFocus()
                }
                val appCtx = c!!.getApplicationContext()
                MAIN.postDelayed({ dismissAndReturnHome(appCtx) }, 1500L)
                return@withEndAction
            }
            if (refocusAfter) {
                // Only offset shifted siblings when removing a left/middle card (idx <=
                // lastAppIdx);
                // removing the rightmost card snaps scrollX to the new deck end and offsets
                // preceding cards by -deltaScroll so they glide smoothly left without layout
                // clamping.
                if (idx <= lastAppIdx) {
                    for (i in idx until activeRow!!.getChildCount()) {
                        val shifted = activeRow!!.getChildAt(i)
                        shifted!!.animate()!!.cancel()
                        shifted.setTranslationX(shifted.getTranslationX() + step)
                    }
                } else {
                    val newScrollX = Math.max(0, lastAppIdx * step)
                    val deltaScroll = currentScrollX - newScrollX
                    if (scrollAnimator != null) {
                        scrollAnimator!!.cancel()
                        scrollAnimator = null
                    }
                    currentScrollX = newScrollX
                    if (activeScroll != null) {
                        activeScroll!!.scrollTo(newScrollX, 0)
                    }
                    for (i in 0..lastAppIdx) {
                        val prevCard = activeRow!!.getChildAt(i)
                        prevCard!!.animate()!!.cancel()
                        prevCard.setTranslationX(prevCard.getTranslationX() - deltaScroll)
                    }
                }
                val nextIdx = Math.min(idx, lastAppIdx)
                val nextChild = activeRow!!.getChildAt(nextIdx)
                if (nextChild != null) {
                    nextChild.requestFocus()
                    updateDeckFocus(nextChild, cardW, unit)
                }
            }
        })
        .start()

    if (killNow) {
        removeAndKillApp(c, item!!.pkg, true)
        MAIN.postDelayed(
            {
                updateRamUsage(c)
                notifyHomeMemoryViews()
            },
            600,
        )
    }
}

internal fun RecentAppsOverlay.notifyHomeMemoryViews() {
    try {
        if (MainActivity.activeInstance != null) {
            MainActivity.activeInstance!!.updateMemoryBar()
        }
    } catch (ignored: Throwable) {}

    try {
        HomeDashboard.notifyMemoryCleaned()
    } catch (ignored: Throwable) {}
}

internal fun RecentAppsOverlay.closeAllCards(c: Context?, cardW: Int, screenH: Int, unit: Float) {
    if (activeRow == null) return
    val total = activeRow!!.getChildCount()
    val lastAppIdx = total - 2
    val allPkgs = ArrayList<String?>()
    for (i in lastAppIdx downTo 0) {
        val child = activeRow!!.getChildAt(i)
        if (child!!.getTag() is RecentAppItem) {
            val pkg = (child.getTag() as RecentAppItem).pkg
            allPkgs.add(pkg)
            removeAndKillApp(c, pkg, false)
        }
        val delay = (lastAppIdx - i).toLong() * 70L
        MAIN.postDelayed(
            { closeSingleCard(c, child, cardW, screenH, unit, false, false) },
            delay,
        )
    }
    if (!allPkgs.isEmpty()) {
        LocalAdb.forceStopPackagesAsync(c, allPkgs)
        MAIN.postDelayed(
            {
                updateRamUsage(c)
                notifyHomeMemoryViews()
            },
            600,
        )
    } else {
        val appCtx = c!!.getApplicationContext()
        MAIN.postDelayed({ dismissAndReturnHome(appCtx) }, 1500L)
    }
}

internal fun RecentAppsOverlay.animateEntrance(unit: Float) {
    if (activeRoot == null) return
    currentScrollX = 0
    if (activeScroll != null) activeScroll!!.scrollTo(0, 0)
    activeRoot!!.setAlpha(0f)
    activeRoot!!.animate()!!.alpha(1f).setDuration(220).setInterpolator(SCROLL_EASE).start()
    if (activeRow != null) {
        val count = activeRow!!.getChildCount()
        for (i in 0 until count) {
            val child = activeRow!!.getChildAt(i)
            child!!.setTranslationY(dp(unit, 70f).toFloat())
            child
                .animate()!!
                .translationY(0f)
                .setStartDelay(i * 35L)
                .setDuration(420)
                .setInterpolator(ENTER_DECEL)
                .start()
        }
        if (count > 0) {
            activeRow!!.post({
                if (activeRow != null && activeRow!!.getChildCount() > 0) {
                    activeRow!!.getChildAt(0)!!.requestFocus()
                }
            })
        }
    }
}

internal fun RecentAppsOverlay.renderCardBitmap(c: Context?, item: RecentAppItem, w: Int, h: Int): Bitmap? {
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val cv = Canvas(out)

    // 0. User-configured custom app icon (synchronized with Home / Dock / All Apps)
    if (CustomMedia.hasCustomAppIcon(c, item.key, item.pkg)) {
        val custom = CustomMedia.getCustomAppIcon(c, item.key, item.pkg)
        if (custom != null && !custom.isRecycled()) {
            val edgeCol = sampleCustomIconEdgeColor(custom)
            cv.drawColor(edgeCol)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            val aspect = custom.getWidth().toFloat() / Math.max(1, custom.getHeight())
            if (aspect > 1.25f) {
                val scale =
                    Math.max(w.toFloat() / custom.getWidth(), h.toFloat() / custom.getHeight())
                val sw = custom.getWidth() * scale
                val sh = custom.getHeight() * scale
                cv.drawBitmap(
                    custom,
                    null,
                    RectF((w - sw) * 0.5f, (h - sh) * 0.5f, (w + sw) * 0.5f, (h + sh) * 0.5f),
                    p,
                )
            } else {
                val s = Math.min(w, h)
                val dst = Rect((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
                cv.drawBitmap(custom, null, dst, p)
            }
            return out
        }
    }

    // 1. Check if we have a crisp HD app-logo asset or 16:9 banner
    val logoAsset = LOGO_ASSETS.get(item.pkg)
    if (logoAsset != null) {
        val logo = Scenes.loadAssetBitmap(c, "app-logos/" + logoAsset, 256, 256)
        if (logo != null) {
            val edgeCol = sampleEdgeColor(logo)
            cv.drawColor(edgeCol)
            val s = Math.round(h * 0.65f)
            val dst = Rect((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
            cv.drawBitmap(
                logo,
                null,
                dst,
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
            )
            logo.recycle()
            return out
        }
    }

    if (item.banner != null) {
        drawCenterCropDrawable(cv, item.banner!!, w, h)
        return out
    }

    // 2. Fallback: vivid tvOS gradient in the app's dominant color + centered icon
    val baseCol = dominantColor(item.icon)
    val hsv = FloatArray(3)
    Color.colorToHSV(baseCol, hsv)
    val sat = if (hsv[1] < 0.15f) 0.12f else 0.72f
    val topCol = Color.HSVToColor(floatArrayOf(hsv[0], sat * 0.85f, 0.78f))
    val botCol =
        Color.HSVToColor(floatArrayOf((hsv[0] + 8f) % 360f, Math.min(1f, sat * 1.1f), 0.42f))
    val bgP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    bgP.setShader(
        LinearGradient(0f, 0f, 0f, h.toFloat(), topCol, botCol, Shader.TileMode.CLAMP)
    )
    cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgP)

    if (item.icon != null) {
        val s = Math.round(h * 0.46f)
        val old = item.icon!!.copyBounds()
        item.icon!!.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
        item.icon!!.draw(cv)
        item.icon!!.setBounds(old)
    }
    return out
}

internal fun RecentAppsOverlay.drawCenterCropDrawable(cv: Canvas?, d: Drawable, w: Int, h: Int) {
    val dw = if (d.getIntrinsicWidth() > 0) d.getIntrinsicWidth() else 16
    val dh = if (d.getIntrinsicHeight() > 0) d.getIntrinsicHeight() else 9
    val scale = Math.max(w.toFloat() / dw, h.toFloat() / dh)
    val sw = Math.round(dw * scale)
    val sh = Math.round(dh * scale)
    val left = (w - sw) / 2
    val top = (h - sh) / 2
    val old = d.copyBounds()
    d.setBounds(left, top, left + sw, top + sh)
    d.draw(cv!!)
    d.setBounds(old)
}
