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
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.showControlCenter
import com.techgenius.tvoslauncher.home.showProfilePicker
import com.techgenius.tvoslauncher.home.showSearch
import com.techgenius.tvoslauncher.home.showWeather
import com.techgenius.tvoslauncher.home.switchProfile
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome.Companion.SHELF_LEFT_DP
import com.techgenius.tvoslauncher.ui.I18n
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet

internal fun SceneHome.cwAnimSuppressed(): Boolean {
    return android.os.SystemClock.uptimeMillis() < suppressCwAnimUntil
}

// ---------------------------------------------------------------- Top Bar (Profile pill &
// Control Panel in top-right)

internal fun SceneHome.buildTopBar() {
    val topRightRow = LinearLayout(host)
    topRightRow.setOrientation(LinearLayout.HORIZONTAL)
    topRightRow.setGravity(Gravity.CENTER_VERTICAL)
    topRightRow.setClipChildren(false)
    topRightRow.setClipToPadding(false)
    val grow = dp(6f)
    topRightRow.setPadding(grow, grow, grow, grow)

    // Top-right Profile Switcher Pill (next to Control Panel button; hidden if only 1 person)
    whoBar =
        SceneShortcut(this, "person", I18n.resourceString(host, R.string.text_switch_profile))
    whoBar!!.setOnClickListener({ v ->
        val ps = Profiles.list(host)
        if (ps.size == 2) {
            val cur = Profiles.current(host)!!.id
            val nextProfile = if (ps.get(0)!!.id == cur) ps.get(1) else ps.get(0)
            PinLock.guardProfileSwitch(
                host,
                nextProfile,
                false,
                {
                    host.switchProfile(nextProfile!!.id!!)
                    whoBar!!.requestFocus()
                },
            )
        } else {
            host.showProfilePicker(false)
        }
    })
    whoBar!!.setOnLongClickListener({ v ->
        host.showProfilePicker(false)
        true
    })

    val wlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    wlp.rightMargin = dp(10f)
    topRightRow.addView(whoBar, wlp)
    refreshWhoBar()

    // Top-right Weather Shortcut Button (icon only; opens 5-day forecast UI like Classic Home)
    val mSize = dp(42f)
    weatherBtn =
        SceneShortcut(
            this,
            "cloud",
            I18n.resourceString(host, R.string.text_weather_forecast_1f637b),
        )
    weatherBtn!!.setOnClickListener({ v -> host.showWeather() })
    weatherBtn!!.setOnLongClickListener({ v ->
        host.showWeather()
        true
    })

    val wxlp = LinearLayout.LayoutParams(mSize, mSize)
    wxlp.rightMargin = dp(10f)
    topRightRow.addView(weatherBtn, wxlp)
    refreshWeatherBtn()

    // Top-right Search Shortcut Button (next to Weather, beside Control Panel)
    searchBtn =
        SceneShortcut(this, "search", I18n.resourceString(host, R.string.text_search_946f53))
    searchBtn!!.setOnClickListener({ v -> host.showSearch(null) })
    searchBtn!!.setOnLongClickListener({ v ->
        host.showSearch(null)
        true
    })

    val sxlp = LinearLayout.LayoutParams(mSize, mSize)
    sxlp.rightMargin = dp(10f)
    topRightRow.addView(searchBtn, sxlp)
    refreshSearchBtn()

    // Top-right Control Panel Button
    moonBtn =
        SceneShortcut(this, "controls", I18n.resourceString(host, R.string.text_control_center))
    moonBtn!!.setOnClickListener({ v -> host.showControlCenter() })
    moonBtn!!.setOnLongClickListener({ v ->
        host.showControlCenter()
        true
    })

    val mlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, mSize)
    topRightRow.addView(moonBtn, mlp)
    refreshMoonBtn()

    val trlp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        )
    trlp.rightMargin = dp(40f) - grow
    trlp.topMargin = dp(28f) - grow
    overlay!!.addView(topRightRow, trlp)
}

internal fun SceneHome.buildDashboardBox() {
    dashboardBox =
        object : FrameLayout(host) {
            public override fun hasOverlappingRendering(): Boolean {
                return false
            }
        }
    dashboardBox!!.setClipChildren(false)
    dashboardBox!!.setClipToPadding(false)
    dashboardBox!!.setVisibility(View.GONE)
    val dlp =
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        )
    dlp.leftMargin = dp(SHELF_LEFT_DP)
    dlp.rightMargin = dp(SHELF_LEFT_DP)
    dlp.topMargin = dashboardTopPx
    overlay!!.addView(dashboardBox, dlp)
}

internal fun SceneHome.animateShelfOut() {
    lastWatchSig = ""
    shelfCards.clear()
    if (shelfBox == null || shelfBox!!.getVisibility() != View.VISIBLE) {
        shelfHiding = false
        if (shelfRow != null) shelfRow!!.removeAllViews()
        if (shelfBox != null) shelfBox!!.setVisibility(View.GONE)
        return
    }
    if (shelfHiding) return
    shelfHiding = true
    shelfBox!!.animate()!!.cancel()
    shelfBox!!
        .animate()!!
        .alpha(0f)
        .translationY(dp(8f).toFloat())
        .setDuration(140)
        .withEndAction({
            if (shelfHiding) {
                shelfHiding = false
                shelfBox!!.setVisibility(View.GONE)
                shelfBox!!.setTranslationY(0f)
                if (shelfRow != null) shelfRow!!.removeAllViews()
            }
        })
        .start()
}
