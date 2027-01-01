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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.NewsHeadline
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

internal fun HomeDashboard.isWidgetNewsEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_NEWS, true)
}

internal fun HomeDashboard.setWidgetNewsEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_NEWS, en)!!.apply()
}

internal fun HomeDashboard.needsNewsRefresh(c: Context?): Boolean {
    if (c == null) return false
    val sig = I18n.getLang(c) + ":" + getEffectiveNewsCountry(c)
    return sNewsLastTs == 0L || sMemNews.isEmpty() || sig != sNewsSig
}

internal fun HomeDashboard.loadCachedNewsIfNeeded(c: Context?) {
    if (c == null || !sMemNews.isEmpty()) return
    try {
        val sp = prefs(c)
        val sig = I18n.getLang(c) + ":" + getEffectiveNewsCountry(c)
        val savedSig = sp.getString(KEY_NEWS_CACHE_SIG, "")
        val raw = sp.getString(KEY_NEWS_CACHE_JSON, null)
        if (sig != savedSig || raw == null || raw.isEmpty()) return
        val arr = JSONArray(raw)
        val restored = ArrayList<NewsHeadline?>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) continue
            val title = o.optString("t", "")
            if (title.isEmpty()) continue
            val nh = NewsHeadline()
            nh.title = title
            nh.source = o.optString("s", "LIVE")
            restored.add(nh)
        }
        if (!restored.isEmpty() && sMemNews.isEmpty()) {
            sMemNews = restored
            sNewsSig = sig
            // Keep sNewsLastTs = 0L so cold boot ALWAYS fetches fresh updated headlines
            // immediately!
        }
    } catch (ignored: Throwable) {}
}

internal fun HomeDashboard.saveCachedNews(c: Context?, sig: String?, list: List<NewsHeadline?>?) {
    if (c == null || list == null || list.isEmpty()) return
    try {
        val arr = JSONArray()
        for (i in 0 until Math.min(15, list.size)) {
            val nh = list.get(i)
            val o = JSONObject()
            o.put("t", if (nh!!.title != null) nh.title else "")
            o.put("s", if (nh.source != null) nh.source else "LIVE")
            arr.put(o)
        }
        prefs(c)
            .edit()!!
            .putString(KEY_NEWS_CACHE_JSON, arr.toString())!!
            .putString(KEY_NEWS_CACHE_SIG, sig)!!
            .apply()
    } catch (ignored: Throwable) {}
}

internal fun HomeDashboard.buildNewsRssUrl(c: Context?): String {
    val cc = getEffectiveNewsCountry(c)
    if (isNewsCountryAuto(c) && I18n.LANG_HI == I18n.getLang(c)) {
        return "https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi"
    }
    for (i in NEWS_COUNTRIES.indices) {
        if (NEWS_COUNTRIES[i]!![0].equals(cc, ignoreCase = true)) {
            return ("https://news.google.com/rss?hl=" +
                NEWS_COUNTRIES[i]!![2] +
                "&gl=" +
                NEWS_COUNTRIES[i]!![0] +
                "&ceid=" +
                NEWS_COUNTRIES[i]!![3])
        }
    }
    return "https://news.google.com/rss?hl=en-US&gl=US&ceid=US:en"
}

internal fun HomeDashboard.fetchLiveNews(c: Context?, force: Boolean, onDone: Runnable?) {
    if (c == null) return
    val appCtx = c.getApplicationContext()
    val now = System.currentTimeMillis()
    val sig = I18n.getLang(appCtx) + ":" + getEffectiveNewsCountry(appCtx)
    if (
        !force &&
            sNewsLastTs > 0L &&
            !sMemNews.isEmpty() &&
            sig == sNewsSig &&
            (now - sNewsLastTs < 15 * 60_000L)
    ) {
        if (onDone != null) MAIN.post(onDone)
        return
    }
    synchronized(NEWS_LOCK) {
        if (sNewsRetryTask != null) {
            MAIN.removeCallbacks(sNewsRetryTask!!)
            sNewsRetryTask = null
        }
        if (onDone != null && !sNewsPendingCallbacks.contains(onDone)) {
            sNewsPendingCallbacks.add(onDone)
        }
        if (sNewsFetchInFlight) {
            return
        }
        sNewsFetchInFlight = true
    }
    // Dedicated single-thread executor ensures Live News starts immediately on boot without
    // waiting behind Football (multiple ESPN calls), Cinemas, or logo downloads on EXEC.
    NEWS_EXEC.execute({
        val list = ArrayList<NewsHeadline?>()
        try {
            val rssUrl = buildNewsRssUrl(appCtx)
            val xml = httpGetRss(rssUrl)
            var pos = 0
            while (list.size < 15) {
                val itemStart = xml.indexOf("<item>", pos)
                if (itemStart < 0) break
                val itemEnd = xml.indexOf("</item>", itemStart)
                if (itemEnd < 0) break
                val block = xml.substring(itemStart, itemEnd)
                pos = itemEnd + 7
                var rawTitle: String? = extractXmlTag(block, "title")
                var source: String? = extractXmlTag(block, "source")
                if (rawTitle != null && !rawTitle.isEmpty()) {
                    val dashIdx = rawTitle.lastIndexOf(" - ")
                    if (dashIdx > 10) {
                        if (source == null || source.isEmpty()) {
                            source = rawTitle.substring(dashIdx + 3).trim({ it <= ' ' })
                        }
                        rawTitle = rawTitle.substring(0, dashIdx).trim({ it <= ' ' })
                    }
                    val nh = NewsHeadline()
                    nh.title = decodeXmlEntities(rawTitle)
                    nh.source =
                        if (source != null && !source.isEmpty()) decodeXmlEntities(source)
                        else "LIVE"
                    list.add(nh)
                }
            }
        } catch (ignored: Throwable) {}

        val fetchedOk = !list.isEmpty()
        if (fetchedOk) {
            sMemNews = list
            sNewsLastTs = System.currentTimeMillis()
            sNewsSig = sig
            sNewsIdx = 0
            saveCachedNews(appCtx, sig, list)
        }
        val cbs: List<Runnable?>?
        synchronized(NEWS_LOCK) {
            sNewsFetchInFlight = false
            cbs = ArrayList<Runnable?>(sNewsPendingCallbacks)
            sNewsPendingCallbacks.clear()
            if (fetchedOk) {
                sNewsRetryAttempt = 0
            } else if (sNewsRetryAttempt < NEWS_BOOT_RETRY_MS.size) {
                // Network/DNS may still be initializing right after Android TV bootup:
                // schedule a quick automatic retry until live headlines succeed.
                val delay = NEWS_BOOT_RETRY_MS[sNewsRetryAttempt++]
                val retryCb = if (cbs.isEmpty()) onDone else cbs.get(cbs.size - 1)
                sNewsRetryTask = Runnable {
                    synchronized(NEWS_LOCK) { sNewsRetryTask = null }
                    fetchLiveNews(appCtx, true, retryCb)
                }
                MAIN.postDelayed(sNewsRetryTask!!, delay)
            }
        }
        if (!cbs!!.isEmpty()) {
            MAIN.post({
                for (r in cbs) {
                    try {
                        r!!.run()
                    } catch (ignored: Throwable) {}
                }
            })
        }
    })
}

internal fun HomeDashboard.createNewsWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0x78e8f)
    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle = WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_news))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    htlp.leftMargin = 0
    head.addView(headerTitle, htlp)

    val srcBadge = TextView(host)
    srcBadge.setTextColor(-0x77000001)
    srcBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    srcBadge.setSingleLine(true)
    head.addView(srcBadge)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val headlineTv = TextView(host)
    headlineTv.setTextColor(Color.WHITE)
    headlineTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
    headlineTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    headlineTv.setMaxLines(2)
    headlineTv.setEllipsize(TextUtils.TruncateAt.END)
    val hllp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    hllp.topMargin = dp(host, 4)
    col.addView(headlineTv, hllp)

    val newsDivider = View(host)
    newsDivider.setBackgroundColor(0x26FFFFFF)
    val ndlp =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(host, 1)))
    ndlp.topMargin = dp(host, 4)
    ndlp.bottomMargin = dp(host, 3)
    col.addView(newsDivider, ndlp)

    val subTv = TextView(host)
    subTv.setTextColor(-0x55000001)
    subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    subTv.setSingleLine(true)
    subTv.setEllipsize(TextUtils.TruncateAt.END)
    col.addView(
        subTv,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val bindNews =
        object : Runnable {
            public override fun run() {
                if (sMemNews.isEmpty()) {
                    headlineTv.setText(
                        I18n.resourceString(host, R.string.text_loading_top_headlines)
                    )
                    srcBadge.setText("● LIVE")
                    newsDivider.setVisibility(View.GONE)
                    subTv.setText("")
                    return
                }
                if (sNewsIdx >= sMemNews.size) sNewsIdx = 0
                val nh = sMemNews.get(sNewsIdx)
                srcBadge.setText(nh!!.source)
                headlineTv.setText(nh.title)
                if (sMemNews.size > 1) {
                    val next = sMemNews.get((sNewsIdx + 1) % sMemNews.size)
                    newsDivider.setVisibility(View.VISIBLE)
                    subTv.setText(
                        I18n.resourceString(host, R.string.text_next_b8f003) + next!!.title!!
                    )
                } else {
                    newsDivider.setVisibility(View.GONE)
                    subTv.setText("")
                }
            }
        }

    loadCachedNewsIfNeeded(host)
    bindNews.run()
    fetchLiveNews(host, false, bindNews)
    registerCardRefresher(card, { fetchLiveNews(host, false, bindNews) })
    card.setOnClickListener({ v ->
        showNewsDialog(
            host,
            {
                sNewsIdx++
                bindNews.run()
            },
        )
    })
    return card
}

internal fun HomeDashboard.showNewsDialog(host: MainActivity?, onCycle: Runnable?) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 620))
    val title = TextView(host)
    title.setText(I18n.resourceString(host, R.string.text_live_news_headlines))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    for (i in sMemNews.indices) {
        val idx = i
        val nh = sMemNews.get(i)
        val row = createActionPill(host, "[" + nh!!.source + "]  " + nh.title)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.topMargin = dp(host, 6)
        row.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    sNewsIdx = idx
                    if (onCycle != null) onCycle.run()
                    d.dismiss()
                }
            }
        )
        col.addView(row, rlp)
    }

    addModalScrollList(host, panel, col, 310, 10)

    presentNativeGlassDialog(host, d, panel)
    if (col.getChildCount() > 0) {
        val firstRow = col.getChildAt(0)
        firstRow!!.post(Runnable({ firstRow.requestFocus() }))
    }
}
