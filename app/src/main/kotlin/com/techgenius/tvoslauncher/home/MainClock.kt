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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isClassicBigClockEnabled
import com.techgenius.tvoslauncher.scene.isClock24h
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.refreshMoonBtn
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.syncClassicClockAndWeatherUi() {
    val scenes = Scenes.isScenesLook(this)
    if (scenes) {
        if (sceneHome != null) sceneHome!!.sceneView!!.isClassicClockOnlyMode = false
        if (classicWeatherButton != null) classicWeatherButton!!.setVisibility(View.GONE)
        return
    }
    val bigClock = Scenes.isClassicBigClockEnabled(this)
    if (timeChipView != null) {
        timeChipView!!.setVisibility(if (bigClock) View.GONE else View.VISIBLE)
    }
    val showWxShortcut =
        bigClock && SceneHome.isWeatherShortcutEnabled(this) && Weather.enabled(this)
    if (classicWeatherButton != null) {
        classicWeatherButton!!.setVisibility(if (showWxShortcut) View.VISIBLE else View.GONE)
    }
    if (searchButton != null) {
        searchButton!!.setVisibility(
            if (SceneHome.isSearchShortcutEnabled(this)) View.VISIBLE else View.GONE
        )
    }
    if (weatherCard != null) {
        val showCard =
            (!bigClock &&
                SceneHome.isWeatherShortcutEnabled(this) &&
                Weather.enabled(this) &&
                Weather.cached(this) != null)
        if (!showCard && weatherCard!!.isFocused()) focusTop()
        weatherCard!!.setVisibility(if (showCard) View.VISIBLE else View.GONE)
    }
    if (sceneHome != null) {
        if (wallView != null && wallView!!.getDrawable() is BitmapDrawable) {
            sceneHome!!
                .sceneView!!
                .setClassicWallpaperBitmap(
                    (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
                )
        }
        sceneHome!!.sceneView!!.isClassicClockOnlyMode = bigClock
        sceneHome!!.sceneView!!.setVisibility(if (bigClock) View.VISIBLE else View.GONE)
        if (bigClock) {
            sceneHome!!.sceneView!!.syncSettings()
            sceneHome!!.sceneView!!.start()
            sceneHome!!.sceneView!!.setAlpha(if (folderMode) 0f else clockAlpha())
        } else {
            sceneHome!!.sceneView!!.stop()
            sceneHome!!.sceneView!!.releaseCache()
        }
    }
}

/**
 * Down from the status row: the tab bar, or (when it's hidden) the dashboard/CW shelf or the
 * dock.
 */
internal fun MainActivity.focusBelowStatus() {
    if (switcher != null && switcher!!.getVisibility() == View.VISIBLE) {
        switcher!!.requestFocus()
    } else if (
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
    } else if (shelfView!!.isFocusable() && !folderMode) {
        heroRequested = true
        shelfView!!.requestFocus()
    } else {
        focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
    }
}

internal fun MainActivity.updateStatusClockFormat() {
    if (statusClock == null) return
    val fmt = if (Scenes.isClock24h(this)) "H:mm" else "h:mm a"
    statusClock!!.setFormat12Hour(fmt)
    statusClock!!.setFormat24Hour(fmt)
}

internal fun MainActivity.clockAlpha(): Float {
    return Math.max(0f, 1f - scroll!!.getScrollY() / (shelfH * 0.4f))
}

internal fun MainActivity.wifiName(): String? {
    try {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val nc = cm!!.getNetworkCapabilities(cm.getActiveNetwork())
        if (nc == null) return I18n.resourceString(this, R.string.text_not_connected_85d0dd)
        if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))
            return "Ethernet"
        if (!nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))
            return I18n.resourceString(this, R.string.text_connected)
        val wm =
            getApplicationContext().getSystemService(android.net.wifi.WifiManager::class.java)
        val ssid = wm!!.getConnectionInfo()!!.getSSID()
        if (ssid == null || ssid.contains("unknown ssid"))
            return I18n.resourceString(this, R.string.text_connected)
        return ssid.replace("\"", "")
    } catch (e: Exception) {
        return I18n.resourceString(this, R.string.text_connected)
    }
}

internal fun MainActivity.timerState(): String? {
    val left = SleepReceiver.timerLeft(this)
    return if (left > 0) left.toString() + I18n.resourceString(this, R.string.text_min_left)
    else I18n.resourceString(this, R.string.status_off)
}

/** Off \u2192 15 \u2192 30 \u2192 60 \u2192 90 \u2192 Off. */
internal fun MainActivity.cycleSleepTimer() {
    val left = SleepReceiver.timerLeft(this)
    val steps = intArrayOf(15, 30, 60, 90)
    var next = steps[0]
    if (left > 0) {
        next = 0
        for (st in steps) if (st > left + 1) {
            next = st
            break
        }
    }
    SleepReceiver.setTimer(this, next)
    if (sceneHome != null) sceneHome!!.refreshMoonBtn()
}

// ---------------------------------------------------------------- internet status

/** Follows the default network; Android marks it "validated" once the internet is reachable. */
internal fun MainActivity.watchNetwork() {
    updateNet()
    if (netCallback != null) return
    netCallback =
        object : android.net.ConnectivityManager.NetworkCallback() {
            public override fun onAvailable(n: android.net.Network) {
                handler.post(Runnable({ this@watchNetwork.updateNet() }))
            }

            public override fun onLost(n: android.net.Network) {
                handler.post(Runnable({ this@watchNetwork.updateNet() }))
            }

            public override fun onCapabilitiesChanged(
                n: android.net.Network,
                nc: android.net.NetworkCapabilities,
            ) {
                handler.post(Runnable({ this@watchNetwork.updateNet() }))
            }
        }
    try {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        if (cm != null) {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                cm.registerDefaultNetworkCallback(netCallback!!)
            } else {
                cm.registerNetworkCallback(
                    android.net.NetworkRequest.Builder().build(),
                    netCallback!!,
                )
            }
        }
    } catch (e: Exception) {
        netCallback = null
    }
}

/**
 * SF-style Wi-Fi: a wedge and two equal bands fanning 90 degrees from a point near the bottom.
 */
internal fun MainActivity.drawWifi(c: Canvas?, s: Float, lit: Int, on: Int, off: Int) {
    val cx = s * 0.5f
    val cy = s * 0.88f
    val rw = s * 0.24f
    val t = s * 0.15f
    val gap = s * 0.075f
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.setStrokeJoin(Paint.Join.ROUND)
    p.setStrokeWidth(s * 0.05f)
    p.setStyle(Paint.Style.FILL_AND_STROKE)
    val r = RectF()
    for (i in 0..2) {
        val path = android.graphics.Path()
        if (i == 0) {
            path.moveTo(cx, cy)
            r.set(cx - rw, cy - rw, cx + rw, cy + rw)
            path.arcTo(r, -135f, 90f)
        } else {
            val inner = rw + gap + (i - 1) * (t + gap)
            val outer = inner + t
            r.set(cx - outer, cy - outer, cx + outer, cy + outer)
            path.arcTo(r, -135f, 90f, true)
            r.set(cx - inner, cy - inner, cx + inner, cy + inner)
            path.arcTo(r, -45f, -90f)
        }
        path.close()
        // Unlit bands: drawn opaque on a faded layer so fill and rounded edge don't overlap.
        val dim = i >= lit
        if (dim)
            c!!.saveLayerAlpha(
                0f,
                0f,
                c.getWidth().toFloat(),
                c.getHeight().toFloat(),
                Color.alpha(off),
            )
        p.setColor(if (dim) (off or -0x1000000) else on)
        c!!.drawPath(path, p)
        if (dim) c.restore()
    }
}

internal fun MainActivity.statusFocused(): Boolean {
    val f = getCurrentFocus()
    return f != null &&
        (f === ccButton ||
            f === avatarView ||
            f === refreshButton ||
            f === searchButton ||
            f === classicWeatherButton)
}
