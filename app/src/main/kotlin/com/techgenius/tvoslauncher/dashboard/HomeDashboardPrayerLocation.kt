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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.PrayerCallback
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.PrayerData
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

internal fun HomeDashboard.showPrayerLocationDialog(host: MainActivity?, onUpdated: Runnable?) {
    val d = createNativeGlassDialog(host)
    val panel = createModalContainer(host, dp(host!!, 560))

    val title = TextView(host)
    title.setText(I18n.resourceString(host, R.string.text_prayer_times_location_01fe75))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    val applyAndReopen =
        object : Runnable {
            public override fun run() {
                fetchPrayerTimes(
                    host,
                    true,
                    object : PrayerCallback {
                        public override fun onResult(data: PrayerData?) {
                            if (onUpdated != null) onUpdated.run()
                            showPrayerDialog(host, onUpdated)
                        }
                    },
                )
            }
        }

    // Search input row for any City / Country worldwide
    val searchRow = LinearLayout(host)
    searchRow.setOrientation(LinearLayout.HORIZONTAL)
    searchRow.setGravity(Gravity.CENTER_VERTICAL)
    searchRow.setClipChildren(false)
    searchRow.setClipToPadding(false)
    val srlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    srlp.topMargin = dp(host, 12)

    val input = EditText(host)
    input.setHint(
        I18n.resourceString(host, R.string.text_search_city_or_country_e_g_istanbul_lond)
    )
    input.setHintTextColor(-0x77000001)
    input.setTextColor(Color.WHITE)
    input.setSingleLine(true)
    input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI)
    input.setPadding(dp(host, 14), dp(host, 10), dp(host, 14), dp(host, 10))
    val inBg = GradientDrawable()
    inBg.setCornerRadius(dp(host, 12).toFloat())
    inBg.setColor(0x22FFFFFF)
    inBg.setStroke(dp(host, 1), 0x33FFFFFF)
    input.setBackground(inBg)
    searchRow.addView(
        input,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
    )

    val searchBtn =
        createActionPill(host, I18n.resourceString(host, R.string.text_search_946f53))
    val sblp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    sblp.leftMargin = dp(host, 10)
    searchRow.addView(searchBtn, sblp)
    panel.addView(searchRow, srlp)

    val listCol = LinearLayout(host)
    listCol.setOrientation(LinearLayout.VERTICAL)
    addModalScrollList(host, panel, listCol, 270, 10)

    val populateDefaults =
        object : Runnable {
            public override fun run() {
                listCol.removeAllViews()
                val isAuto = isPrayerLocationAuto(host)
                val wxCity = Weather.place(host)
                val autoLbl =
                    ((if (isAuto) "✓ " else "") +
                        I18n.resourceString(host, R.string.text_sync_with_weather_location) +
                        (if (wxCity != null && !wxCity.isEmpty()) " (" + wxCity + ")" else ""))
                val autoRow = createActionPill(host, autoLbl)
                autoRow.setOnClickListener(
                    object : View.OnClickListener {
                        public override fun onClick(v: View) {
                            setPrayerLocationAuto(host)
                            d.dismiss()
                            applyAndReopen.run()
                        }
                    }
                )
                listCol.addView(
                    autoRow,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )

                val curCustom = prefs(host).getString(KEY_PRAYER_LOC_NAME, "")
                for (i in PRAYER_POPULAR_CITIES.indices) {
                    val cName = PRAYER_POPULAR_CITIES[i][0]
                    val cLat = java.lang.Double.parseDouble(PRAYER_POPULAR_CITIES[i][1])
                    val cLon = java.lang.Double.parseDouble(PRAYER_POPULAR_CITIES[i][2])
                    val sel = !isAuto && cName.equals(curCustom, ignoreCase = true)
                    val row = createActionPill(host, (if (sel) "✓ " else "") + cName)
                    val rlp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    rlp.topMargin = dp(host, 6)
                    row.setOnClickListener(
                        object : View.OnClickListener {
                            public override fun onClick(v: View) {
                                setPrayerLocation(host, cName, cLat, cLon)
                                d.dismiss()
                                applyAndReopen.run()
                            }
                        }
                    )
                    listCol.addView(row, rlp)
                }
            }
        }
    populateDefaults.run()

    searchBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                val q = input.getText()!!.toString().trim({ it <= ' ' })
                if (q.isEmpty()) {
                    populateDefaults.run()
                    return
                }
                listCol.removeAllViews()
                val loading = TextView(host)
                loading.setText(I18n.resourceString(host, R.string.text_searching))
                loading.setTextColor(-0x47000001)
                loading.setPadding(dp(host, 8), dp(host, 12), dp(host, 8), dp(host, 12))
                listCol.addView(loading)
                EXEC.execute({
                    var found: List<Weather.Place?>? = null
                    try {
                        found = Weather.search(q)
                    } catch (ignored: Throwable) {}

                    val res = found
                    MAIN.post({
                        if (!d.isShowing()) return@post
                        listCol.removeAllViews()
                        if (res == null || res.isEmpty()) {
                            val empty = TextView(host)
                            empty.setText(
                                if (res == null)
                                    I18n.resourceString(
                                        host,
                                        R.string.text_search_failed_check_internet_connection,
                                    )
                                else
                                    I18n.resourceString(
                                        host,
                                        R.string.text_no_matching_city_or_country_found,
                                    )
                            )
                            empty.setTextColor(-0x47000001)
                            empty.setPadding(
                                dp(host, 8),
                                dp(host, 12),
                                dp(host, 8),
                                dp(host, 12),
                            )
                            listCol.addView(empty)
                            return@post
                        }
                        for (i in res.indices) {
                            val pl = res.get(i)
                            val label =
                                if ((pl!!.detail != null && !pl.detail!!.isEmpty()))
                                    (pl.name + ", " + pl.detail)
                                else pl.name
                            val row = createActionPill(host, label)
                            val rlp =
                                LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT,
                                )
                            if (i > 0) rlp.topMargin = dp(host, 6)
                            row.setOnClickListener(
                                object : View.OnClickListener {
                                    public override fun onClick(v2: View) {
                                        setPrayerLocation(host, label, pl.lat, pl.lon)
                                        d.dismiss()
                                        applyAndReopen.run()
                                    }
                                }
                            )
                            listCol.addView(row, rlp)
                        }
                        if (listCol.getChildCount() > 0) listCol.getChildAt(0)!!.requestFocus()
                    })
                })
            }
        }
    )

    presentNativeGlassDialog(host, d, panel)
    if (listCol.getChildCount() > 0) listCol.getChildAt(0)!!.requestFocus()
}
