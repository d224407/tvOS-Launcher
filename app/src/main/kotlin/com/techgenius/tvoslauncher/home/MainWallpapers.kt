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
import com.techgenius.tvoslauncher.MainActivity.AppEntry
import com.techgenius.tvoslauncher.MainActivity.Companion.CUSTOM_WALL_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.FOLDER_SHUFFLE_WALL_KEY
import com.techgenius.tvoslauncher.MainActivity.Companion.bakeShade
import com.techgenius.tvoslauncher.MainActivity.Companion.makeWallpaperBase
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isClassicCompactDockEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.loadAssetBitmap
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.fetchNextRedditWallpaperAsync
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.getNextShuffledFolderBitmap
import com.techgenius.tvoslauncher.wallpaper.getPreferredWallpaperBounds
import com.techgenius.tvoslauncher.wallpaper.getRedditWallpaperBitmap
import com.techgenius.tvoslauncher.wallpaper.isCustomWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.isMaxResolutionWallpaperEnabled
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.setWallpaper(style: String?) {
    var wp: Bitmap? = null
    if (wallPrefetch != null && style == wallPrefetchStyle) {
        try {
            wp = wallPrefetch!!.get()
        } catch (ignored: Exception) {
            // generate below
        }
    }
    wallPrefetch = null
    if (wp == null) wp = makeWallpaper(style)
    val oldWp =
        if (wallView!!.getDrawable() is BitmapDrawable)
            (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
        else null
    wallView!!.setImageBitmap(wp)
    if (sceneHome != null) {
        sceneHome!!.sceneView!!.setClassicWallpaperBitmap(wp)
    }
    if (oldWp != null && oldWp != wp && !oldWp.isRecycled()) oldWp.recycle()
    val oldBlur = wallBlur
    wallBlur = Ui.glassBackdrop(wp, 192, 108)
    if (!Scenes.isScenesLook(this) && (!heroShown || heroBlur == null)) glassBg = wallBlur
    if (oldBlur != null && oldBlur != wallBlur && !oldBlur.isRecycled()) oldBlur.recycle()
    invalidateGlass()
}

internal fun MainActivity.makeWallpaper(style: String?): Bitmap {
    val wb = CustomMedia.getPreferredWallpaperBounds(this)
    val reqW = wb[0]
    val reqH = wb[1]
    if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)) {
        val subMode = CustomMedia.getCustomWallpaperSubMode(this, CustomMedia.SCOPE_CLASSIC)
        if (subMode == CustomMedia.CUSTOM_MODE_REDDIT || Scenes.REDDIT_WALLPAPER_ID == style) {
            val rb =
                CustomMedia.getRedditWallpaperBitmap(
                    this,
                    CustomMedia.SCOPE_CLASSIC,
                    reqW,
                    reqH,
                )
            if (rb != null && !rb.isRecycled()) {
                val copy = rb.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != rb) rb.recycle()
                return bakeShade(copy!!)
            } else {
                CustomMedia.fetchNextRedditWallpaperAsync(
                    this,
                    CustomMedia.SCOPE_CLASSIC,
                    { if (!Scenes.isScenesLook(this)) setWallpaper(wallStyle) },
                )
            }
        } else if (
            subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE ||
                FOLDER_SHUFFLE_WALL_KEY == style
        ) {
            val folderBmp =
                CustomMedia.getNextShuffledFolderBitmap(
                    this,
                    CustomMedia.SCOPE_CLASSIC,
                    reqW,
                    reqH,
                    true,
                )
            if (folderBmp != null && !folderBmp.isRecycled()) {
                val copy = folderBmp.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != folderBmp) folderBmp.recycle()
                return bakeShade(copy!!)
            }
        } else {
            val custom = CustomMedia.getCustomClassicWallpaper(this)
            if (custom != null && !custom.isRecycled()) {
                val copy = custom.copy(Bitmap.Config.ARGB_8888, true)
                return bakeShade(copy!!)
            }
        }
    }
    if (FOLDER_SHUFFLE_WALL_KEY == style) {
        val folderBmp =
            CustomMedia.getNextShuffledFolderBitmap(
                this,
                CustomMedia.SCOPE_CLASSIC,
                reqW,
                reqH,
                true,
            )
        if (folderBmp != null && !folderBmp.isRecycled()) {
            val copy = folderBmp.copy(Bitmap.Config.ARGB_8888, true)
            if (copy != folderBmp) folderBmp.recycle()
            return bakeShade(copy!!)
        }
    }
    if (CUSTOM_WALL_KEY == style) {
        val custom = CustomMedia.getCustomClassicWallpaper(this)
        if (custom != null && !custom.isRecycled()) {
            val copy = custom.copy(Bitmap.Config.ARGB_8888, true)
            return bakeShade(copy!!)
        }
    }
    if (style != null && style.startsWith("photo:")) {
        val pW = if (CustomMedia.isMaxResolutionWallpaperEnabled(this)) reqW else 1280
        val pH = if (CustomMedia.isMaxResolutionWallpaperEnabled(this)) reqH else 720
        val ph = Scenes.loadAssetBitmap(this, "backgrounds/" + style.substring(6), pW, pH)
        if (ph != null) {
            val copy = ph.copy(Bitmap.Config.ARGB_8888, true)
            if (copy != ph) ph.recycle()
            return bakeShade(copy!!)
        }
    }
    return bakeShade(makeWallpaperBase(if (style != null) style else "aurora")!!)
}

internal fun MainActivity.startWallpaperDrift() {
    val dx =
        ObjectAnimator.ofFloat(
            wallView,
            View.TRANSLATION_X,
            -dp(60f).toFloat(),
            dp(60f).toFloat(),
        )
    dx!!.setDuration(38000)
    val dy =
        ObjectAnimator.ofFloat(
            wallView,
            View.TRANSLATION_Y,
            dp(30f).toFloat(),
            -dp(30f).toFloat(),
        )
    dy!!.setDuration(29000)
    for (an in arrayOf<ObjectAnimator?>(dx, dy)) {
        an!!.setRepeatCount(ValueAnimator.INFINITE)
        an.setRepeatMode(ValueAnimator.REVERSE)
        an.setInterpolator(PathInterpolator(0.45f, 0f, 0.55f, 1f))
        an.start()
    }
}

/** Frosted glass dock (tvOS): lush rounded corner radius, translucent fill, sheen and rim. */
internal fun MainActivity.dockBackground(): Drawable {
    val compact = Scenes.isClassicCompactDockEnabled(this)
    val dockRad =
        (if (compact) (radius + dp(12f)) else Math.min(dp(30f), radius + dp(14f))).toFloat()
    val g = LiquidGlass(dockRad, 0x16FFFFFF, glassSource, screenW, screenH, unit)
    g.clearDockGlass = true
    g.lens = dp(15f).toFloat()
    g.rimStrength = 0.82f
    return g
}

/** Liquid-glass surface: translucent fill, top sheen and a bright hairline rim. */
internal fun MainActivity.glassBackground(fill: GradientDrawable): LayerDrawable? {
    fill.setCornerRadius(radius.toFloat())
    fill.setColor(0x26FFFFFF)
    val sheen =
        GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x38FFFFFF, 0x08FFFFFF, 0x00FFFFFF),
        )
    sheen.setCornerRadius(radius.toFloat())
    val rim = GradientDrawable()
    rim.setCornerRadius(radius.toFloat())
    rim.setColor(Color.TRANSPARENT)
    rim.setStroke(Math.max(1, dp(1f)), 0x66FFFFFF)
    return LayerDrawable(arrayOf<Drawable?>(fill, sheen, rim))
}

/**
 * The colour the app paints first: its Android 12 splash background, else its window
 * background. Ending the zoom on this colour makes the handoff to the app seamless.
 */
internal fun MainActivity.launchBackground(a: AppEntry, fallback: Int): Int {
    val cn = a.launch!!.getComponent()
    if (cn == null) return fallback
    try {
        val ai = getPackageManager().getActivityInfo(cn, 0)
        val pc = createPackageContext(cn.getPackageName(), 0)
        val theme = pc!!.getResources()!!.newTheme()
        theme!!.applyStyle(ai.getThemeResource(), true)
        val attrs =
            if (Build.VERSION.SDK_INT >= 31)
                intArrayOf(
                    android.R.attr.windowSplashScreenBackground,
                    android.R.attr.windowBackground,
                )
            else intArrayOf(android.R.attr.windowBackground)
        val ta = theme.obtainStyledAttributes(attrs)
        try {
            for (i in attrs.indices) {
                val v = ta.peekValue(i)
                if (v == null) continue
                var color = 0
                if (
                    v.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
                        v.type <= TypedValue.TYPE_LAST_COLOR_INT
                ) {
                    color = v.data
                } else {
                    val d = ta.getDrawable(i)
                    if (d is ColorDrawable) color = (d as ColorDrawable).getColor()
                }
                if (Color.alpha(color) > 200) return color or -0x1000000
            }
        } finally {
            ta.recycle()
        }
    } catch (e: Exception) {
        // Theme unreadable: keep the banner colour.
    }

    return fallback
}
