package com.techgenius.tvoslauncher.dashboard

import android.app.Dialog
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.NavBridge
import com.techgenius.tvoslauncher.home.showWeather
import com.techgenius.tvoslauncher.scene.WidgetUi
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.weather.Weather
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.Collections
import java.util.Comparator
import java.util.HashSet
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal fun HomeDashboard.isWidgetWeatherEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_WEATHER, true)
}

internal fun HomeDashboard.setWidgetWeatherEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_WEATHER, en)!!.apply()
}

// WIDGET 4: WEATHER CARD
internal fun HomeDashboard.createWeatherWidgetCard(host: MainActivity?, nav: NavBridge?): View {
    val card = createBaseGlassCard(host, -0x440dc)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle = WidgetUi.heading(host, I18n.resourceString(host, R.string.text_weather))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    htlp.leftMargin = 0
    head.addView(headerTitle, htlp)

    val cityTv = TextView(host)
    cityTv.setTextColor(-0x77000001)
    cityTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
    cityTv.setSingleLine(true)
    cityTv.setEllipsize(TextUtils.TruncateAt.END)
    head.addView(cityTv)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val mid = LinearLayout(host)
    mid.setOrientation(LinearLayout.HORIZONTAL)
    mid.setGravity(Gravity.CENTER_VERTICAL)
    val mlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    mlp.topMargin = dp(host, 4)

    // Left column: Today
    val todayCol = LinearLayout(host)
    todayCol.setOrientation(LinearLayout.VERTICAL)

    val todayLabelTv = TextView(host)
    todayLabelTv.setText(I18n.resourceString(host, R.string.text_today))
    todayLabelTv.setTextColor(-0x66000001)
    todayLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    todayLabelTv.setSingleLine(true)
    todayCol.addView(todayLabelTv)

    val todayRow = LinearLayout(host)
    todayRow.setOrientation(LinearLayout.HORIZONTAL)
    todayRow.setGravity(Gravity.CENTER_VERTICAL)
    val trlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    trlp.topMargin = dp(host, 2)

    val iconView = Weather.WeatherIconView(host)
    todayRow.addView(iconView, LinearLayout.LayoutParams(dp(host, 28), dp(host, 28)))

    val tCol = LinearLayout(host)
    tCol.setOrientation(LinearLayout.VERTICAL)
    val tclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    tclp.leftMargin = dp(host, 6)

    val tempTv = TextView(host)
    tempTv.setTextColor(Color.WHITE)
    tempTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
    tempTv.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD))
    tempTv.setSingleLine(true)
    tCol.addView(tempTv)

    val condTv = TextView(host)
    condTv.setTextColor(-0x33000001)
    condTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
    condTv.setSingleLine(true)
    condTv.setEllipsize(TextUtils.TruncateAt.END)
    tCol.addView(condTv)

    todayRow.addView(tCol, tclp)
    todayCol.addView(todayRow, trlp)
    mid.addView(todayCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    // Vertical divider
    val weatherDiv = View(host)
    weatherDiv.setBackgroundColor(0x24FFFFFF)
    val wdlp = LinearLayout.LayoutParams(Math.max(1, dp(host, 1)), dp(host, 42))
    wdlp.leftMargin = dp(host, 6)
    wdlp.rightMargin = dp(host, 6)
    mid.addView(weatherDiv, wdlp)

    // Right column: Tomorrow
    val tomCol = LinearLayout(host)
    tomCol.setOrientation(LinearLayout.VERTICAL)

    val tomLabelTv = TextView(host)
    tomLabelTv.setText(I18n.resourceString(host, R.string.text_tomorrow_short))
    tomLabelTv.setTextColor(-0x66000001)
    tomLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    tomLabelTv.setSingleLine(true)
    tomCol.addView(tomLabelTv)

    val tomRow = LinearLayout(host)
    tomRow.setOrientation(LinearLayout.HORIZONTAL)
    tomRow.setGravity(Gravity.CENTER_VERTICAL)
    val tmrlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    tmrlp.topMargin = dp(host, 2)

    val tomIconView = Weather.WeatherIconView(host)
    tomRow.addView(tomIconView, LinearLayout.LayoutParams(dp(host, 28), dp(host, 28)))

    val tomTCol = LinearLayout(host)
    tomTCol.setOrientation(LinearLayout.VERTICAL)
    val ttclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    ttclp.leftMargin = dp(host, 6)

    val tomTempTv = TextView(host)
    tomTempTv.setTextColor(Color.WHITE)
    tomTempTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
    tomTempTv.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD))
    tomTempTv.setSingleLine(true)
    tomTCol.addView(tomTempTv)

    val tomCondTv = TextView(host)
    tomCondTv.setTextColor(-0x33000001)
    tomCondTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
    tomCondTv.setSingleLine(true)
    tomCondTv.setEllipsize(TextUtils.TruncateAt.END)
    tomTCol.addView(tomCondTv)

    tomRow.addView(tomTCol, ttclp)
    tomCol.addView(tomRow, tmrlp)
    mid.addView(tomCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    col.addView(mid, mlp)

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val bindWeather =
        object : Runnable {
            public override fun run() {
                val w = Weather.cached(host)
                if (w == null) {
                    tempTv.setText("--°")
                    condTv.setText(I18n.resourceString(host, R.string.text_weather_updating))
                    cityTv.setText("")
                    weatherDiv.setVisibility(View.GONE)
                    tomCol.setVisibility(View.GONE)
                    return
                }
                cityTv.setText(if (w.place != null) w.place else "")
                iconView.setType(Weather.iconType(w.code))
                tempTv.setText(Weather.formatTemp(host, w.temp))
                condTv.setText(Weather.codeText(host, w.code))
                if (w.days != null && w.days.size > 1 && w.days.get(1) != null) {
                    val tm = w.days.get(1)
                    weatherDiv.setVisibility(View.VISIBLE)
                    tomCol.setVisibility(View.VISIBLE)
                    tomIconView.setType(Weather.iconType(tm!!.code))
                    tomTempTv.setText(Weather.formatTemp(host, tm.max))
                    tomCondTv.setText(
                        Weather.codeText(host, tm.code) +
                            " · " +
                            Weather.formatTemp(host, tm.min)
                    )
                } else {
                    weatherDiv.setVisibility(View.GONE)
                    tomCol.setVisibility(View.GONE)
                }
            }
        }

    bindWeather.run()
    registerCardRefresher(card, bindWeather)
    card.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                if (nav != null) nav.onOpenWeather() else host.showWeather()
            }
        }
    )
    return card
}
