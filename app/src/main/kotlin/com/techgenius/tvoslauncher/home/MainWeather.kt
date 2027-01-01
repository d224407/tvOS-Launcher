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
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.refreshWeatherBtn
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.weather.Weather
import com.techgenius.tvoslauncher.weather.WeatherView
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.weatherShown(): Boolean {
    return weatherCard != null &&
        weatherCard!!.getVisibility() == View.VISIBLE &&
        weatherAlpha() > 0.5f
}

internal fun MainActivity.weatherAlpha(): Float {
    return if (folderMode || weatherOpen) 0f else clockAlpha()
}

/** Shows the cached forecast (hidden when weather is off or nothing has loaded yet). */
internal fun MainActivity.updateWeather() {
    if (weatherCard == null) return
    val d = if (Weather.enabled(this)) Weather.cached(this) else null
    if (sceneHome != null) {
        sceneHome!!.refreshWeatherBtn()
        if (d != null) {
            sceneHome!!
                .sceneView!!
                .setWeather(
                    d.temp.toString() + "\u00b0",
                    Weather.describe(this, d.code, d.day),
                    d.code,
                )
        } else {
            sceneHome!!.sceneView!!.setWeather(null, null, -1)
        }
    }
    val bigClock = !Scenes.isScenesLook(this) && Scenes.isClassicBigClockEnabled(this)
    if (classicWeatherButton != null) {
        val showShortcut =
            bigClock && SceneHome.isWeatherShortcutEnabled(this) && Weather.enabled(this)
        classicWeatherButton!!.setVisibility(if (showShortcut) View.VISIBLE else View.GONE)
    }
    val show =
        (d != null &&
            !Scenes.isScenesLook(this) &&
            !bigClock &&
            SceneHome.isWeatherShortcutEnabled(this))
    if (!show && weatherCard!!.isFocused()) focusTop()
    weatherCard!!.setVisibility(if (show) View.VISIBLE else View.GONE)
    weatherCard!!.setData(d)
    if (show && !weatherCard!!.isFocused() && launchOverlay == null)
        weatherCard!!.setAlpha(weatherAlpha())
}

/**
 * The full forecast: a glass panel opening from the weather card in the top-left corner (or
 * top-right weather shortcut in Night Scenes / Classic Big Clock).
 */
internal fun MainActivity.showWeather() {
    val d = Weather.cached(this)
    if (d == null) {
        if (Weather.enabled(this)) {
            Weather.refresh(
                this,
                true,
                {
                    updateWeather()
                    if (Weather.cached(this) != null) {
                        showWeather()
                    }
                },
            )
        }
        return
    }
    dropPicker()
    stopSway(null)
    var rightSide = false
    if (
        (Scenes.isScenesLook(this) &&
            sceneHome != null &&
            sceneHome!!.weatherBtn != null &&
            sceneHome!!.weatherBtn!!.getVisibility() == View.VISIBLE)
    ) {
        popoverReturn = sceneHome!!.weatherBtn
        rightSide = true
    } else if (
        (!Scenes.isScenesLook(this) &&
            classicWeatherButton != null &&
            classicWeatherButton!!.getVisibility() == View.VISIBLE)
    ) {
        popoverReturn = classicWeatherButton
        rightSide = true
    } else {
        popoverReturn = weatherCard
    }
    val layer = FrameLayout(this)
    layer.setClickable(true)
    layer.setFocusable(false)
    layer.setClipChildren(false)
    val shade = View(this)
    shade.setBackground(
        GradientDrawable(
            if (rightSide) GradientDrawable.Orientation.RIGHT_LEFT
            else GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(-0x5a000000, 0x4D000000, 0x00000000),
        )
    )
    layer.addView(
        shade,
        FrameLayout.LayoutParams(
            screenW * 3 / 5,
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (rightSide) Gravity.END else Gravity.START,
        ),
    )

    val panel = WeatherView(this, true, unit)
    val glass =
        LiquidGlass(dp(26f).toFloat(), 0x33000000, glassSource, screenW, screenH, unit)
            .adaptive()
    glass.lens = dp(7f).toFloat()
    panel.setBackground(glass)
    panel.setFocusable(true)
    panel.setData(d)
    val plp =
        FrameLayout.LayoutParams(
            dp(WeatherView.FULL_W),
            dp(WeatherView.FULL_H),
            Gravity.TOP or (if (rightSide) Gravity.END else Gravity.START),
        )
    plp.topMargin = dp(24f)
    if (rightSide) plp.rightMargin = dockOuter else plp.leftMargin = dockOuter
    layer.addView(panel, plp)

    root!!.addView(layer, match())
    pickerLayer = layer
    pickerCells = ArrayList<View?>()
    pickerCells.add(panel)
    weatherOpen = true
    weatherCard!!.animate()!!.alpha(0f).setDuration(150).start()
    layer.setAlpha(0f)
    panel.setTranslationY((-dp(10f)).toFloat())
    layer.animate()!!.alpha(1f).setDuration(200).start()
    panel.animate()!!.translationY(0f).setDuration(260).setInterpolator(EASE).start()
    panel.requestFocus()
    Weather.refresh(
        this,
        false,
        {
            val nd = Weather.cached(this)
            if (nd != null && panel.isAttachedToWindow()) panel.setData(nd)
            updateWeather()
        },
    )
}
