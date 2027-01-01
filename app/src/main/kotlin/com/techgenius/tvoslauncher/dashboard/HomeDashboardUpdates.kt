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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.ReleasesCallback
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.WidgetUi
import com.techgenius.tvoslauncher.ui.I18n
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

internal fun HomeDashboard.isWidgetReleasesEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_RELEASES, true)
}

internal fun HomeDashboard.setWidgetReleasesEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_RELEASES, en)!!.apply()
}

internal fun HomeDashboard.getEffectiveReleasesCountries(c: Context?): List<String?> {
    if (isReleasesCountryAuto(c)) {
        val single = ArrayList<String?>(1)
        single.add(defaultCountryForUiLang(c))
        return single
    }
    val raw = prefs(c!!).getStringSet(KEY_RELEASES_SET, emptySet<String?>())
    val ordered = ArrayList<String?>()
    for (row in RELEASES_COUNTRIES) {
        if (raw != null && raw.contains(row!![0])) {
            ordered.add(row[0])
        }
    }
    if (ordered.isEmpty()) {
        ordered.add(defaultCountryForUiLang(c))
    }
    return ordered
}

internal fun HomeDashboard.getReleasesCountriesSummary(c: Context?): String? {
    if (isReleasesCountryAuto(c)) {
        val cc = defaultCountryForUiLang(c)
        return I18n.resourceString(c, R.string.text_releases_country_auto) + " (" + cc + ")"
    }
    val codes = getEffectiveReleasesCountries(c)
    if (codes.size == 1) {
        return getCountryDisplayName(codes.get(0))
    }
    return TextUtils.join(", ", codes)
}

internal fun HomeDashboard.getReleasesCacheSignature(c: Context?): String {
    return I18n.getLang(c) + ":" + TextUtils.join(",", getEffectiveReleasesCountries(c))
}

internal fun HomeDashboard.getCachedReleases(c: Context?): List<Suggestions.Item?> {
    val sp = prefs(c!!)
    val sig = getReleasesCacheSignature(c)
    val savedSig = sp.getString(KEY_RELEASES_CACHE_SIG, "")
    val raw = sp.getString(KEY_RELEASES_CACHE_JSON, null)
    if (raw != null && sig == savedSig) {
        try {
            val arr = JSONArray(raw)
            val out = ArrayList<Suggestions.Item?>()
            for (i in 0 until arr.length()) {
                out.add(Suggestions.Item.fromJson(arr.getJSONObject(i)!!))
            }
            if (!out.isEmpty()) return out
        } catch (ignored: Throwable) {}
    }
    return emptyList<Suggestions.Item?>()
}

internal fun HomeDashboard.fetchLatestReleases(c: Context?, force: Boolean, cb: ReleasesCallback?) {
    val sp = prefs(c!!)
    val sig = getReleasesCacheSignature(c)
    val now = System.currentTimeMillis()
    val lastTs = sp.getLong(KEY_RELEASES_CACHE_TS, 0L)
    if (
        !force &&
            sig == sp.getString(KEY_RELEASES_CACHE_SIG, "") &&
            (now - lastTs) < 60 * 60_000L
    ) {
        val cached = getCachedReleases(c)
        if (!cached.isEmpty()) {
            if (cb != null) cb.onResult(cached)
            return
        }
    }
    val countries = getEffectiveReleasesCountries(c)
    EXEC.execute({
        try {
            val fetched = Suggestions.fetchReleasesForCountries(c, countries)
            if (fetched != null && !fetched.isEmpty()) {
                val arr = JSONArray()
                for (it in fetched) {
                    arr.put(it!!.toJson())
                }
                sp.edit()!!
                    .putString(KEY_RELEASES_CACHE_JSON, arr.toString())!!
                    .putString(KEY_RELEASES_CACHE_SIG, sig)!!
                    .putLong(KEY_RELEASES_CACHE_TS, System.currentTimeMillis())!!
                    .apply()
                if (cb != null) {
                    MAIN.post({ cb.onResult(fetched) })
                }
                return@execute
            }
        } catch (ignored: Throwable) {}

        val fallback = getCachedReleases(c)
        if (cb != null) {
            MAIN.post({ cb.onResult(fallback) })
        }
    })
}

internal fun HomeDashboard.createReleasesWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0x57aa09)

    val rootRow = LinearLayout(host)
    rootRow.setOrientation(LinearLayout.HORIZONTAL)
    rootRow.setGravity(Gravity.CENTER_VERTICAL)

    val posterView = ImageView(host)
    posterView.setScaleType(ImageView.ScaleType.CENTER_CROP)
    val posterBg = GradientDrawable()
    posterBg.setColor(0x33FFFFFF)
    posterBg.setCornerRadius(dp(host!!, 8).toFloat())
    posterView.setBackground(posterBg)
    posterView.setOutlineProvider(host.roundedOutline(floatArrayOf(dp(host, 8).toFloat())))
    posterView.setClipToOutline(true)
    rootRow.addView(posterView, LinearLayout.LayoutParams(dp(host, 50), dp(host, 74)))

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)
    val colp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    colp.leftMargin = dp(host, 10)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle =
        WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_latest_releases))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    htlp.leftMargin = 0
    head.addView(headerTitle, htlp)

    val countryBadgeTv = TextView(host)
    countryBadgeTv.setTextColor(-0x77000001)
    countryBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    countryBadgeTv.setSingleLine(true)
    head.addView(countryBadgeTv)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val titleTv = TextView(host)
    titleTv.setTextColor(Color.WHITE)
    titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
    titleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    titleTv.setMaxLines(2)
    titleTv.setEllipsize(TextUtils.TruncateAt.END)
    val ttlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    ttlp.topMargin = dp(host, 3)
    col.addView(titleTv, ttlp)

    val metaTv = TextView(host)
    metaTv.setTextColor(-0x47000001)
    metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
    metaTv.setSingleLine(true)
    metaTv.setEllipsize(TextUtils.TruncateAt.END)
    val mtlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    mtlp.topMargin = dp(host, 2)
    col.addView(metaTv, mtlp)

    rootRow.addView(col, colp)
    card.addView(
        rootRow,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val itemsRef = ArrayList<Suggestions.Item?>()
    val bindItem =
        object : Runnable {
            public override fun run() {
                val effCountries = getEffectiveReleasesCountries(host)
                countryBadgeTv.setText(TextUtils.join(",", effCountries))
                if (itemsRef.isEmpty()) {
                    titleTv.setText(I18n.resourceString(host, R.string.text_releases_loading))
                    metaTv.setText("")
                    return
                }
                if (sReleaseIdx >= itemsRef.size) sReleaseIdx = 0
                val it = itemsRef.get(sReleaseIdx)
                titleTv.setText(if (it!!.title != null) it.title else "")
                val typeBadge =
                    if (
                        "tv".equals(it.type!!, ignoreCase = true) ||
                            "series".equals(it.type!!, ignoreCase = true)
                    )
                        "TV Series"
                    else "Movie"
                val sb = StringBuilder(typeBadge)
                if (it.year != null && !it.year!!.isEmpty()) sb.append(" • ").append(it.year)
                if (it.rating > 0) sb.append(String.format(Locale.US, " • ★ %.1f", it.rating))
                if (it.country != null && !it.country!!.isEmpty() && effCountries.size > 1) {
                    sb.append(" • ").append(it.country)
                }
                metaTv.setText(sb.toString())

                val imgUrl = it.backdrop
                if (imgUrl != null && !imgUrl.isEmpty()) {
                    if (imgUrl == posterView.getTag()) {
                        return
                    }
                    val cacheKey = "poster:" + imgUrl
                    val cachedBmp = sLogoCache.get(cacheKey)
                    if (cachedBmp != null && !cachedBmp.isRecycled()) {
                        posterView.setTag(imgUrl)
                        posterView.setImageBitmap(cachedBmp)
                    } else {
                        posterView.setTag(imgUrl)
                        EXEC.execute({
                            val bmp = Suggestions.image(host, imgUrl, "w342", dp(host, 140))
                            if (bmp != null) {
                                sLogoCache.put(cacheKey, bmp)
                                MAIN.post({
                                    if (imgUrl == posterView.getTag()) {
                                        posterView.setImageBitmap(bmp)
                                    }
                                })
                            }
                        })
                    }
                }
            }
        }

    val cached = getCachedReleases(host)
    if (cached != null && !cached.isEmpty()) {
        itemsRef.addAll(cached)
    }
    bindItem.run()
    fetchLatestReleases(
        host,
        false,
        { fresh ->
            if (fresh != null && !fresh.isEmpty()) {
                itemsRef.clear()
                itemsRef.addAll(fresh)
                bindItem.run()
            }
        },
    )
    registerCardRefresher(
        card,
        {
            fetchLatestReleases(
                host,
                false,
                { fresh ->
                    if (fresh != null && !fresh.isEmpty()) {
                        itemsRef.clear()
                        itemsRef.addAll(fresh)
                        bindItem.run()
                    }
                },
            )
        },
    )

    card.setOnClickListener({ v ->
        showReleasesDialog(
            host,
            itemsRef,
            {
                sReleaseIdx++
                bindItem.run()
            },
        )
    })
    return card
}
