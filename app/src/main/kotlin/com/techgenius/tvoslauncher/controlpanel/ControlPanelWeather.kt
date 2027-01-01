package com.techgenius.tvoslauncher.controlpanel

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.showWeather
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList

internal fun ControlPanelOverlay.makeWeatherPanelTile(
    c: Context?,
    panel: FrameLayout?,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    unit: Float,
    screenW: Int,
    screenH: Int,
    glassSource: LiquidGlass.Backdrop?,
): View {

    val radius = dp(unit, 18f).toFloat()
    val idleBg = createControlTileBg(c, radius, unit, glassSource, screenW, screenH)

    val bar = LinearLayout(c)
    bar.setOrientation(LinearLayout.HORIZONTAL)
    bar.setGravity(Gravity.CENTER_VERTICAL)
    bar.setBackground(idleBg)
    bar.setFocusable(true)
    bar.setClickable(true)
    bar.setPadding(dp(unit, 14f), dp(unit, 8f), dp(unit, 14f), dp(unit, 8f))

    // Left half: Current weather
    val leftBox = LinearLayout(c)
    leftBox.setOrientation(LinearLayout.HORIZONTAL)
    leftBox.setGravity(Gravity.CENTER_VERTICAL)

    val curIcon = Weather.WeatherIconView(c)
    leftBox.addView(curIcon, LinearLayout.LayoutParams(dp(unit, 32f), dp(unit, 32f)))

    val leftTexts = LinearLayout(c)
    leftTexts.setOrientation(LinearLayout.VERTICAL)
    val ltlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    ltlp.leftMargin = dp(unit, 8f)

    val curTitleTv = TextView(c)
    Ui.textSize(curTitleTv, 13f)
    curTitleTv.setTypeface(Ui.font(c, "semibold"))
    curTitleTv.setTextColor(Color.WHITE)
    curTitleTv.setSingleLine(true)
    curTitleTv.setEllipsize(TextUtils.TruncateAt.END)
    leftTexts.addView(curTitleTv)

    val curSubTv = TextView(c)
    Ui.textSize(curSubTv, 10f)
    curSubTv.setTypeface(Ui.font(c, "regular"))
    curSubTv.setTextColor(-0x26000001)
    curSubTv.setSingleLine(true)
    curSubTv.setEllipsize(TextUtils.TruncateAt.END)
    leftTexts.addView(curSubTv)

    leftBox.addView(leftTexts, ltlp)
    bar.addView(leftBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    // Vertical divider
    val div = View(c)
    div.setBackgroundColor(0x2EFFFFFF)
    val dlp = LinearLayout.LayoutParams(Math.max(1, dp(unit, 1f)), dp(unit, 36f))
    dlp.leftMargin = dp(unit, 10f)
    dlp.rightMargin = dp(unit, 10f)
    bar.addView(div, dlp)

    // Right half: Tomorrow's weather
    val rightBox = LinearLayout(c)
    rightBox.setOrientation(LinearLayout.HORIZONTAL)
    rightBox.setGravity(Gravity.CENTER_VERTICAL)

    val tomIcon = Weather.WeatherIconView(c)
    rightBox.addView(tomIcon, LinearLayout.LayoutParams(dp(unit, 28f), dp(unit, 28f)))

    val rightTexts = LinearLayout(c)
    rightTexts.setOrientation(LinearLayout.VERTICAL)
    val rtlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    rtlp.leftMargin = dp(unit, 8f)

    val tomTitleTv = TextView(c)
    Ui.textSize(tomTitleTv, 11.5f)
    tomTitleTv.setTypeface(Ui.font(c, "semibold"))
    tomTitleTv.setTextColor(Color.WHITE)
    tomTitleTv.setSingleLine(true)
    tomTitleTv.setEllipsize(TextUtils.TruncateAt.END)
    rightTexts.addView(tomTitleTv)

    val tomSubTv = TextView(c)
    Ui.textSize(tomSubTv, 10f)
    tomSubTv.setTypeface(Ui.font(c, "regular"))
    tomSubTv.setTextColor(-0x26000001)
    tomSubTv.setSingleLine(true)
    tomSubTv.setEllipsize(TextUtils.TruncateAt.END)
    rightTexts.addView(tomSubTv)

    rightBox.addView(rightTexts, rtlp)
    bar.addView(rightBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    val bindWeatherData = Runnable {
        val d = Weather.cached(c)
        if (d == null) {
            curIcon.setType(Weather.ICON_PARTLY)
            curTitleTv.setText("--°")
            curSubTv.setText(I18n.resourceString(c, R.string.text_weather_updating))
            tomIcon.setType(Weather.ICON_PARTLY)
            tomTitleTv.setText(I18n.resourceString(c, R.string.text_tomorrow_short))
            tomSubTv.setText("--° / --°")
            return@Runnable
        }
        curIcon.setType(Weather.iconType(d.code))
        val citySuffix =
            if ((d.place != null && !d.place!!.isEmpty())) (" · " + d.place!!) else ""
        curTitleTv.setText(Weather.formatTemp(c, d.temp) + citySuffix)
        curSubTv.setText(Weather.codeText(c, d.code))

        if (d.days != null && d.days.size > 1 && d.days.get(1) != null) {
            val tm = d.days.get(1)
            tomIcon.setType(Weather.iconType(tm!!.code))
            tomTitleTv.setText(
                (I18n.resourceString(c, R.string.text_tomorrow_short) +
                    "  " +
                    Weather.formatTemp(c, tm.max) +
                    "/" +
                    Weather.formatTemp(c, tm.min))
            )
            tomSubTv.setText(Weather.codeText(c, tm.code))
        } else {
            tomIcon.setType(Weather.iconType(d.code))
            tomTitleTv.setText(I18n.resourceString(c, R.string.text_tomorrow_short))
            tomSubTv.setText(Weather.codeText(c, d.code))
        }
    }
    bindWeatherData.run()
    if (Weather.cached(c) == null) {
        Weather.refresh(c!!, false, { MAIN.post(bindWeatherData) })
    }

    val whiteFocus = GradientDrawable()
    whiteFocus.setCornerRadius(radius)
    whiteFocus.setColor(-0x8000001)

    bar.setOnFocusChangeListener({ v, has ->
        bar.setBackground(if (has) whiteFocus else idleBg)
        curTitleTv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
        curSubTv.setTextColor(if (has) -0x4ceeeeec else -0x26000001)
        tomTitleTv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
        tomSubTv.setTextColor(if (has) -0x4ceeeeec else -0x26000001)
        div.setBackgroundColor(if (has) 0x26111114 else 0x2EFFFFFF)
        v!!
            .animate()!!
            .scaleX(if (has) 1.035f else 1f)
            .scaleY(if (has) 1.035f else 1f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .start()
    })

    bar.setOnClickListener({ v ->
        dismissAll(c)
        openFiveDayWeather(c)
    })

    val lp = FrameLayout.LayoutParams(w, h)
    lp.leftMargin = x
    lp.topMargin = y
    panel!!.addView(bar, lp)
    return bar
}

internal fun ControlPanelOverlay.dismissWeatherOverlay() {
    if (weatherOverlayRoot != null && weatherOverlayWm != null) {
        val r = weatherOverlayRoot
        val wm = weatherOverlayWm
        weatherOverlayRoot = null
        weatherOverlayWm = null
        try {
            wm!!.removeViewImmediate(r)
        } catch (ignored: Exception) {}
    }
}

internal fun ControlPanelOverlay.openFiveDayWeather(c: Context?) {
    if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
        MainActivity.activeInstance!!.runOnUiThread({
            MainActivity.activeInstance!!.showWeather()
        })
        return
    }
    if (showWeatherOverlay(c)) {
        return
    }
    val i =
        Intent(c, MainActivity::class.java)
            .putExtra("panel", "weather")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    try {
        c!!.startActivity(i)
    } catch (ignored: Exception) {}
}
