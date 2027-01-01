package com.techgenius.tvoslauncher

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
import com.techgenius.tvoslauncher.HomeDashboard.NewsHeadline
import com.techgenius.tvoslauncher.HomeDashboard.PrayerCallback
import com.techgenius.tvoslauncher.HomeDashboard.PrayerData

internal fun HomeDashboard.isWidgetPrayerEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_PRAYER, false)
}

internal fun HomeDashboard.setWidgetPrayerEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_PRAYER, en)!!.apply()
}

// =========================================================================
// 0. LATEST RELEASES COUNTRY SETTINGS (AUTO UI-LANG SYNC + MULTI-COUNTRY)
// =========================================================================

internal fun HomeDashboard.defaultCountryForUiLang(c: Context?): String {
    val lang = I18n.getLang(c)
    if ("tr" == lang) return "TR"
    if ("az" == lang) return "AZ"
    if ("de" == lang) return "DE"
    if ("fr" == lang) return "FR"
    if ("es" == lang) return "ES"
    if ("it" == lang) return "IT"
    if ("pt-BR" == lang) return "BR"
    if ("pt" == lang) return "PT"
    if ("ru" == lang) return "RU"
    if ("uk" == lang) return "UA"
    if ("pl" == lang) return "PL"
    if ("sv" == lang) return "SE"
    if ("hi" == lang) return "IN"
    if ("ar" == lang) return "SA"
    if ("he" == lang) return "IL"
    if ("ja" == lang) return "JP"
    if ("ko" == lang) return "KR"
    if ("zh" == lang) return "CN"
    return "US"
}

internal fun HomeDashboard.getCountryDisplayName(code: String?): String? {
    if (code == null) return ""
    for (row in RELEASES_COUNTRIES) {
        if (row!![0].equals(code, ignoreCase = true)) return row[1]
    }
    return code.toUpperCase(Locale.US)
}

internal fun HomeDashboard.isReleasesCountryAuto(c: Context?): Boolean {
    val sp = prefs(c!!)
    if (!sp.getBoolean(KEY_RELEASES_AUTO, true)) {
        val custom = sp.getStringSet(KEY_RELEASES_SET, null)
        return custom == null || custom.isEmpty()
    }
    return true
}

internal fun HomeDashboard.setReleasesCountryAuto(c: Context?, auto: Boolean) {
    val ed = prefs(c!!).edit()!!.putBoolean(KEY_RELEASES_AUTO, auto)
    if (auto) {
        ed!!.remove(KEY_RELEASES_SET)
    }
    ed!!
        .remove(KEY_RELEASES_CACHE_JSON)!!
        .remove(KEY_RELEASES_CACHE_SIG)!!
        .remove(KEY_RELEASES_CACHE_TS)!!
        .apply()
}

internal fun HomeDashboard.isReleasesCountrySelected(c: Context?, code: String?): Boolean {
    if (code == null) return false
    if (isReleasesCountryAuto(c)) {
        return code.equals(defaultCountryForUiLang(c), ignoreCase = true)
    }
    val raw = prefs(c!!).getStringSet(KEY_RELEASES_SET, emptySet<String?>())
    return raw != null && raw.contains(code.toUpperCase(Locale.US))
}

internal fun HomeDashboard.toggleReleasesCountry(c: Context?, countryCode: String?) {
    if (countryCode == null || countryCode.trim({ it <= ' ' }).isEmpty()) return
    val cc = countryCode.trim({ it <= ' ' }).toUpperCase(Locale.US)
    val sp = prefs(c!!)
    val next = HashSet<String?>()
    if (isReleasesCountryAuto(c)) {
        val autoCode = defaultCountryForUiLang(c)
        next.add(autoCode)
        if (cc.equals(autoCode, ignoreCase = true)) {
            // Already the active auto country; switch to explicit custom selection of this
            // country
        } else {
            next.add(cc)
        }
    } else {
        val cur = sp.getStringSet(KEY_RELEASES_SET, emptySet<String?>())
        if (cur != null) next.addAll(cur)
        if (next.contains(cc)) {
            next.remove(cc)
        } else {
            next.add(cc)
        }
    }
    if (next.isEmpty()) {
        setReleasesCountryAuto(c, true)
    } else {
        sp.edit()!!
            .putBoolean(KEY_RELEASES_AUTO, false)!!
            .putStringSet(KEY_RELEASES_SET, next)!!
            .remove(KEY_RELEASES_CACHE_JSON)!!
            .remove(KEY_RELEASES_CACHE_SIG)!!
            .remove(KEY_RELEASES_CACHE_TS)!!
            .apply()
    }
}

internal fun HomeDashboard.getPrayerMethod(c: Context?): Int {
    return prefs(c!!).getInt(KEY_PRAYER_METHOD, 13)
}

internal fun HomeDashboard.setPrayerMethod(c: Context?, methodId: Int) {
    prefs(c!!)
        .edit()!!
        .putInt(KEY_PRAYER_METHOD, methodId)!!
        .remove(KEY_PRAYER_CACHE_DAY)!!
        .apply()
}

internal fun HomeDashboard.getPrayerMethodName(c: Context?): String? {
    val m = getPrayerMethod(c)
    for (i in PRAYER_METHOD_IDS.indices) {
        if (PRAYER_METHOD_IDS[i] == m) return PRAYER_METHOD_NAMES[i]
    }
    return PRAYER_METHOD_NAMES[0]
}

internal fun HomeDashboard.isPrayerLocationAuto(c: Context?): Boolean {
    val sp = prefs(c!!)
    if (!sp.getBoolean(KEY_PRAYER_LOC_AUTO, true)) {
        return !sp.contains(KEY_PRAYER_LOC_LAT) || !sp.contains(KEY_PRAYER_LOC_LON)
    }
    return true
}

internal fun HomeDashboard.setPrayerLocationAuto(c: Context?) {
    prefs(c!!)
        .edit()!!
        .putBoolean(KEY_PRAYER_LOC_AUTO, true)!!
        .remove(KEY_PRAYER_LOC_NAME)!!
        .remove(KEY_PRAYER_LOC_LAT)!!
        .remove(KEY_PRAYER_LOC_LON)!!
        .remove(KEY_PRAYER_CACHE_DAY)!!
        .remove(KEY_PRAYER_CACHE_JSON)!!
        .remove(KEY_PRAYER_CACHE_CITY)!!
        .apply()
}

internal fun HomeDashboard.setPrayerLocation(c: Context?, label: String?, lat: Double, lon: Double) {
    prefs(c!!)
        .edit()!!
        .putBoolean(KEY_PRAYER_LOC_AUTO, false)!!
        .putString(KEY_PRAYER_LOC_NAME, if (label != null) label.trim({ it <= ' ' }) else "")!!
        .putFloat(KEY_PRAYER_LOC_LAT, lat.toFloat())!!
        .putFloat(KEY_PRAYER_LOC_LON, lon.toFloat())!!
        .remove(KEY_PRAYER_CACHE_DAY)!!
        .remove(KEY_PRAYER_CACHE_JSON)!!
        .remove(KEY_PRAYER_CACHE_CITY)!!
        .apply()
}

internal fun HomeDashboard.invalidatePrayerCache(c: Context?) {
    prefs(c!!).edit()!!.remove(KEY_PRAYER_CACHE_DAY)!!.remove(KEY_PRAYER_CACHE_CITY)!!.apply()
}

internal fun HomeDashboard.getEffectivePrayerCity(c: Context?): String {
    if (!isPrayerLocationAuto(c)) {
        val custom = prefs(c!!).getString(KEY_PRAYER_LOC_NAME, "")
        if (custom != null && !custom.isEmpty()) return custom
    }
    val wx = Weather.place(c)
    if (wx != null && !wx.isEmpty()) return wx
    val wd = Weather.cached(c)
    if (wd != null && wd.place != null && !wd.place!!.isEmpty()) return wd.place!!
    return ""
}

internal fun HomeDashboard.getPrayerLocationSummary(c: Context?): String? {
    if (isPrayerLocationAuto(c)) {
        var wx = Weather.place(c)
        if (wx == null || wx.isEmpty()) {
            val wd = Weather.cached(c)
            if (wd != null && wd.place != null) wx = wd.place
        }
        val base = I18n.resourceString(c, R.string.text_sync_with_weather)
        return if ((wx != null && !wx.isEmpty())) (base + " (" + wx + ")") else base
    }
    val custom = prefs(c!!).getString(KEY_PRAYER_LOC_NAME, "")
    return if ((custom != null && !custom.isEmpty())) custom
    else I18n.resourceString(c, R.string.text_custom)
}

internal fun HomeDashboard.getCachedOrFallbackPrayer(c: Context?): PrayerData {
    val sp = prefs(c!!)
    val json = sp.getString(KEY_PRAYER_CACHE_JSON, null)
    val city = sp.getString(KEY_PRAYER_CACHE_CITY, "")
    if (json != null) {
        val parsed = parsePrayerJson(json, city)
        if (parsed != null) return parsed
    }
    val fb = PrayerData()
    fb.city = getEffectivePrayerCity(c)
    return fb
}

internal fun HomeDashboard.fetchPrayerTimes(c: Context?, force: Boolean, cb: PrayerCallback?) {
    val sp = prefs(c!!)
    val todayKey =
        (Calendar.getInstance().get(Calendar.DAY_OF_YEAR) +
            Calendar.getInstance().get(Calendar.YEAR) * 1000)
    val curCity = getEffectivePrayerCity(c)
    if (!force && sp.getInt(KEY_PRAYER_CACHE_DAY, -1) == todayKey) {
        val cachedJson = sp.getString(KEY_PRAYER_CACHE_JSON, null)
        val cachedCity = sp.getString(KEY_PRAYER_CACHE_CITY, "")
        if (
            cachedJson != null &&
                (curCity.isEmpty() || curCity.equals(cachedCity!!, ignoreCase = true))
        ) {
            val d = parsePrayerJson(cachedJson, cachedCity)
            if (d != null) {
                if (cb != null) cb.onResult(d)
                return
            }
        }
    }

    EXEC.execute({
        try {
            var lat = java.lang.Float.NaN
            var lon = java.lang.Float.NaN
            var city: String? = ""

            if (!isPrayerLocationAuto(c)) {
                lat = sp.getFloat(KEY_PRAYER_LOC_LAT, java.lang.Float.NaN)
                lon = sp.getFloat(KEY_PRAYER_LOC_LON, java.lang.Float.NaN)
                city = sp.getString(KEY_PRAYER_LOC_NAME, "")
            }

            if (java.lang.Float.isNaN(lat) || java.lang.Float.isNaN(lon)) {
                val wp = Weather.prefs(c)
                if (wp!!.contains(Weather.K_LAT) && wp.contains(Weather.K_LON)) {
                    lat = wp.getFloat(Weather.K_LAT, java.lang.Float.NaN)
                    lon = wp.getFloat(Weather.K_LON, java.lang.Float.NaN)
                    city = wp.getString(Weather.K_PLACE, "")
                }
            }

            if (java.lang.Float.isNaN(lat) || java.lang.Float.isNaN(lon)) {
                try {
                    val geoRaw = httpGet("https://ipwho.is/")
                    val g = JSONObject(geoRaw)
                    if (g.optBoolean("success", true)) {
                        lat = g.optDouble("latitude", 40.4093).toFloat()
                        lon = g.optDouble("longitude", 49.8671).toFloat()
                        city = g.optString("city", "Baku")
                    }
                } catch (ignored: Throwable) {
                    lat = 40.4093f
                    lon = 49.8671f
                    city = "Baku"
                }
            }
            val method = getPrayerMethod(c)
            val ts = System.currentTimeMillis() / 1000L
            val url =
                String.format(
                    Locale.US,
                    "https://api.aladhan.com/v1/timings/%d?latitude=%.4f&longitude=%.4f&method=%d",
                    ts,
                    lat,
                    lon,
                    method,
                )
            val resp = httpGet(url)
            val parsed = parsePrayerJson(resp, city)
            if (parsed != null) {
                sp.edit()!!
                    .putString(KEY_PRAYER_CACHE_JSON, resp)!!
                    .putInt(KEY_PRAYER_CACHE_DAY, todayKey)!!
                    .putString(KEY_PRAYER_CACHE_CITY, city)!!
                    .apply()
                if (cb != null) {
                    MAIN.post({ cb.onResult(parsed) })
                }
                return@execute
            }
        } catch (ignored: Throwable) {}

        val fallback = getCachedOrFallbackPrayer(c)
        if (cb != null) {
            MAIN.post({ cb.onResult(fallback) })
        }
    })
}

internal fun HomeDashboard.parsePrayerJson(raw: String?, city: String?): PrayerData? {
    try {
        val root = JSONObject(raw!!)
        val data = root.optJSONObject("data")
        if (data == null) return null
        val timings = data.optJSONObject("timings")
        if (timings == null) return null
        val d = PrayerData()
        d.city = if (city != null) city else ""
        d.fajr = cleanTime(timings.optString("Fajr", "05:15"))
        d.sunrise = cleanTime(timings.optString("Sunrise", "06:42"))
        d.dhuhr = cleanTime(timings.optString("Dhuhr", "12:55"))
        d.asr = cleanTime(timings.optString("Asr", "16:20"))
        d.maghrib = cleanTime(timings.optString("Maghrib", "19:05"))
        d.isha = cleanTime(timings.optString("Isha", "20:30"))
        val dateObj = data.optJSONObject("date")
        if (dateObj != null) {
            d.dateStr = dateObj.optString("readable", "")
        }
        return d
    } catch (t: Throwable) {
        return null
    }
}

/** Returns [nextPrayerIndex (0..4 for Fajr,Dhuhr,Asr,Maghrib,Isha), minutesUntilNext]. */
internal fun HomeDashboard.computeNextPrayer(d: PrayerData): IntArray {
    val now = Calendar.getInstance()
    val curMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val times = arrayOf<String?>(d.fajr, d.dhuhr, d.asr, d.maghrib, d.isha)
    for (i in times.indices) {
        val pm = parseMinutes(times[i])
        if (pm > curMin) {
            return intArrayOf(i, pm - curMin)
        }
    }
    val fajrMin = parseMinutes(d.fajr)
    val untilTomorrowFajr = (24 * 60 - curMin) + fajrMin
    return intArrayOf(0, untilTomorrowFajr)
}

internal fun HomeDashboard.getPrayerLabels(c: Context?): Array<String?> {
    return arrayOf<String?>(
        I18n.resourceString(c, R.string.text_prayer_fajr),
        I18n.resourceString(c, R.string.text_prayer_dhuhr),
        I18n.resourceString(c, R.string.text_prayer_asr),
        I18n.resourceString(c, R.string.text_prayer_maghrib),
        I18n.resourceString(c, R.string.text_prayer_isha),
    )
}

// -------------------------------------------------------------------------
// WIDGET 1: PRAYER TIMES CARD
// -------------------------------------------------------------------------
internal fun HomeDashboard.createPrayerWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0xcb2c67)
    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    // Header row: dot + Unified White Title + City
    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle =
        WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_prayer_times))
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

    // Next prayer + countdown row
    val nextPrayerTv = TextView(host)
    nextPrayerTv.setTextColor(Color.WHITE)
    nextPrayerTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
    nextPrayerTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    nextPrayerTv.setSingleLine(true)
    nextPrayerTv.setEllipsize(TextUtils.TruncateAt.END)
    val nplp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    nplp.topMargin = dp(host, 2)
    col.addView(nextPrayerTv, nplp)

    val countdownTv = TextView(host)
    countdownTv.setTextColor(-0x47000001)
    countdownTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
    countdownTv.setSingleLine(true)
    col.addView(countdownTv)

    // Mini 5-prayer strip at bottom
    val strip = LinearLayout(host)
    strip.setOrientation(LinearLayout.HORIZONTAL)
    strip.setGravity(Gravity.CENTER_VERTICAL)
    val slp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    slp.topMargin = dp(host, 3)
    col.addView(strip, slp)

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val lastStripSig = arrayOf<String?>("")
    val bindUi =
        object : Runnable {
            public override fun run() {
                val d = getCachedOrFallbackPrayer(host)
                cityTv.setText(if (d.city != null) d.city else "")
                val next = computeNextPrayer(d)
                val labels = getPrayerLabels(host)
                val times = arrayOf<String?>(d.fajr, d.dhuhr, d.asr, d.maghrib, d.isha)
                val nextIdx = next[0]
                val remMin = next[1]
                val hrs = remMin / 60
                val mins = remMin % 60
                nextPrayerTv.setText(labels[nextIdx] + "  " + times[nextIdx])
                val remStr =
                    if (hrs > 0)
                        (hrs.toString() +
                            "h " +
                            mins.toString() +
                            "m " +
                            I18n.resourceString(host, R.string.text_prayer_remaining))
                    else
                        (mins.toString() +
                            "m " +
                            I18n.resourceString(host, R.string.text_prayer_remaining))
                countdownTv.setText(remStr)

                val stripSig =
                    nextIdx.toString() +
                        "|" +
                        d.fajr +
                        "|" +
                        d.dhuhr +
                        "|" +
                        d.asr +
                        "|" +
                        d.maghrib +
                        "|" +
                        d.isha
                if (stripSig == lastStripSig[0] && strip.getChildCount() == 5) {
                    return
                }
                lastStripSig[0] = stripSig

                strip.removeAllViews()
                for (i in 0..4) {
                    val cell = LinearLayout(host)
                    cell.setOrientation(LinearLayout.VERTICAL)
                    cell.setGravity(Gravity.CENTER_HORIZONTAL)
                    val isNext = (i == nextIdx)

                    val lbl = TextView(host)
                    val shortName =
                        if (labels[i]!!.length > 3) labels[i]!!.substring(0, 3) else labels[i]
                    lbl.setText(shortName)
                    lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8f)
                    lbl.setTextColor(if (isNext) -0xcb2c67 else 0x77FFFFFF)
                    lbl.setTypeface(
                        Typeface.create(
                            "sans-serif",
                            if (isNext) Typeface.BOLD else Typeface.NORMAL,
                        )
                    )
                    cell.addView(lbl)

                    val tm = TextView(host)
                    tm.setText(times[i])
                    tm.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
                    tm.setTextColor(if (isNext) Color.WHITE else -0x55000001)
                    tm.setTypeface(
                        Typeface.create(
                            "sans-serif-medium",
                            if (isNext) Typeface.BOLD else Typeface.NORMAL,
                        )
                    )
                    cell.addView(tm)

                    strip.addView(
                        cell,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                }
            }
        }

    bindUi.run()
    fetchPrayerTimes(
        host,
        false,
        object : PrayerCallback {
            public override fun onResult(data: PrayerData?) {
                bindUi.run()
            }
        },
    )
    registerCardRefresher(
        card,
        {
            bindUi.run()
            fetchPrayerTimes(host, false, { data -> bindUi.run() })
        },
    )

    card.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                showPrayerDialog(host, bindUi)
            }
        }
    )
    return card
}

internal fun HomeDashboard.isNewsCountryAuto(c: Context?): Boolean {
    val saved = prefs(c!!).getString(KEY_NEWS_COUNTRY, "auto")
    return saved == null ||
        saved.trim({ it <= ' ' }).isEmpty() ||
        "auto".equals(saved.trim({ it <= ' ' }), ignoreCase = true)
}

internal fun HomeDashboard.getEffectiveNewsCountry(c: Context?): String {
    if (isNewsCountryAuto(c)) {
        if (I18n.LANG_VI == I18n.getLang(c)) return "VN"
        return defaultCountryForUiLang(c)
    }
    return prefs(c!!)
        .getString(KEY_NEWS_COUNTRY, "US")!!
        .trim({ it <= ' ' })
        .toUpperCase(Locale.US)
}

internal fun HomeDashboard.getNewsCountryDisplayName(code: String?): String? {
    if (code == null) return ""
    for (i in NEWS_COUNTRIES.indices) {
        if (NEWS_COUNTRIES[i]!![0].equals(code, ignoreCase = true)) {
            return NEWS_COUNTRIES[i]!![1]
        }
    }
    return code.toUpperCase(Locale.US)
}

internal fun HomeDashboard.setNewsCountry(c: Context?, countryCode: String?) {
    val `val` =
        if (
            (countryCode == null ||
                countryCode.trim({ it <= ' ' }).isEmpty() ||
                "auto".equals(countryCode.trim({ it <= ' ' }), ignoreCase = true))
        )
            "auto"
        else countryCode.trim({ it <= ' ' }).toUpperCase(Locale.US)
    prefs(c!!)
        .edit()!!
        .putString(KEY_NEWS_COUNTRY, `val`)!!
        .remove(KEY_NEWS_CACHE_JSON)!!
        .remove(KEY_NEWS_CACHE_SIG)!!
        .apply()
    sMemNews = ArrayList<NewsHeadline?>()
    sNewsLastTs = 0L
    sNewsSig = ""
    sNewsIdx = 0
    sNewsRetryAttempt = 0
}

internal fun HomeDashboard.getNewsCountrySummary(c: Context?): String? {
    if (isNewsCountryAuto(c)) {
        val cc = getEffectiveNewsCountry(c)
        return I18n.resourceString(c, R.string.text_news_country_auto) + " (" + cc + ")"
    }
    return getNewsCountryDisplayName(getEffectiveNewsCountry(c))
}

// =========================================================================
// 4. INTERACTIVE DETAIL DIALOGS FOR WIDGETS
// =========================================================================

internal fun HomeDashboard.showPrayerDialog(host: MainActivity?, onUpdated: Runnable?) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 520))
    val pd = getCachedOrFallbackPrayer(host)

    val title = TextView(host)
    title.setText(
        (I18n.resourceString(host, R.string.text_dash_prayer_times) +
            (if (pd.city != null && !pd.city!!.isEmpty()) (" — " + pd.city!!) else ""))
    )
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    val next = computeNextPrayer(pd)
    val labels =
        arrayOf<String?>(
            I18n.resourceString(host, R.string.text_prayer_fajr),
            I18n.resourceString(host, R.string.text_prayer_sunrise),
            I18n.resourceString(host, R.string.text_prayer_dhuhr),
            I18n.resourceString(host, R.string.text_prayer_asr),
            I18n.resourceString(host, R.string.text_prayer_maghrib),
            I18n.resourceString(host, R.string.text_prayer_isha),
        )
    val times = arrayOf<String?>(pd.fajr, pd.sunrise, pd.dhuhr, pd.asr, pd.maghrib, pd.isha)
    val highlightIdx = if (next[0] == 0) 0 else next[0] + 1

    val table = LinearLayout(host)
    table.setOrientation(LinearLayout.VERTICAL)
    val tlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    tlp.topMargin = dp(host, 14)
    for (i in labels.indices) {
        val r = LinearLayout(host)
        r.setOrientation(LinearLayout.HORIZONTAL)
        r.setGravity(Gravity.CENTER_VERTICAL)
        r.setPadding(dp(host, 14), dp(host, 10), dp(host, 14), dp(host, 10))
        val rbg = GradientDrawable()
        rbg.setCornerRadius(dp(host, 10).toFloat())
        val hi = (i == highlightIdx)
        rbg.setColor(if (hi) 0x3334D399 else 0x14FFFFFF)
        r.setBackground(rbg)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        if (i > 0) rlp.topMargin = dp(host, 6)

        val nl = TextView(host)
        nl.setText(labels[i])
        nl.setTextColor(if (hi) -0xcb2c67 else Color.WHITE)
        nl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        nl.setTypeface(
            Typeface.create("sans-serif-medium", if (hi) Typeface.BOLD else Typeface.NORMAL)
        )
        r.addView(nl, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val tl = TextView(host)
        tl.setText(times[i])
        tl.setTextColor(Color.WHITE)
        tl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        tl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        r.addView(tl)
        table.addView(r, rlp)
    }
    panel.addView(table, tlp)

    // Location selector button (Country / City or Sync with Weather)
    val locBtn =
        createActionPill(
            host,
            I18n.resourceString(host, R.string.text_location_eeea97) +
                ": " +
                getPrayerLocationSummary(host),
        )
    val lblp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    lblp.topMargin = dp(host, 14)
    locBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                d.dismiss()
                showPrayerLocationDialog(host, onUpdated)
            }
        }
    )
    panel.addView(locBtn, lblp)

    // Calculation method cycle button
    val methodBtn =
        createActionPill(
            host,
            I18n.resourceString(host, R.string.text_prayer_method_label) +
                ": " +
                getPrayerMethodName(host),
        )
    val mblp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    mblp.topMargin = dp(host, 8)
    methodBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                val cur = getPrayerMethod(host)
                var nextIdx = 0
                for (i in PRAYER_METHOD_IDS.indices) {
                    if (PRAYER_METHOD_IDS[i] == cur) {
                        nextIdx = (i + 1) % PRAYER_METHOD_IDS.size
                        break
                    }
                }
                setPrayerMethod(host, PRAYER_METHOD_IDS[nextIdx])
                methodBtn.setText(
                    I18n.resourceString(host, R.string.text_prayer_method_label) +
                        ": " +
                        getPrayerMethodName(host)
                )
                fetchPrayerTimes(
                    host,
                    true,
                    object : PrayerCallback {
                        public override fun onResult(data: PrayerData?) {
                            if (onUpdated != null) onUpdated.run()
                            d.dismiss()
                            showPrayerDialog(host, onUpdated)
                        }
                    },
                )
            }
        }
    )
    panel.addView(methodBtn, mblp)

    presentNativeGlassDialog(host, d, panel)
    locBtn.requestFocus()
}
