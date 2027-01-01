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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.MatchItem
import com.techgenius.tvoslauncher.home.refreshClassicDashboard
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.refreshDashboard
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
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

internal fun HomeDashboard.prefs(c: Context): SharedPreferences {
    val sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    if (!sp!!.getBoolean(KEY_ALL_DEFAULT_V2, false)) {
        sp.edit()!!
            .putBoolean(KEY_ALL_DEFAULT_V2, true)!!
            .putBoolean(KEY_W_BIBLE, false)!!
            .putBoolean(KEY_W_PRAYER, false)!!
            .putBoolean(KEY_W_CRICKET, true)!!
            .putBoolean(KEY_W_NEWS, true)!!
            .putBoolean(KEY_W_TOP_MEDIA, true)!!
            .apply()
    }
    return sp
}

internal fun HomeDashboard.isEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_ENABLED, true)
}

internal fun HomeDashboard.setEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_ENABLED, en)!!.apply()
}

internal fun HomeDashboard.isShowWhenNoCw(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_SHOW_WHEN_NO_CW, true)
}

internal fun HomeDashboard.setShowWhenNoCw(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_SHOW_WHEN_NO_CW, en)!!.apply()
}

internal fun HomeDashboard.isWidgetBibleEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_BIBLE, false)
}

internal fun HomeDashboard.setWidgetBibleEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_BIBLE, en)!!.apply()
}

internal fun HomeDashboard.isWidgetNotesEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_NOTES, true)
}

internal fun HomeDashboard.setWidgetNotesEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_NOTES, en)!!.apply()
}

internal fun HomeDashboard.isWidgetCalendarEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_CALENDAR, true)
}

internal fun HomeDashboard.setWidgetCalendarEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_CALENDAR, en)!!.apply()
}

internal fun HomeDashboard.getWidgetOrder(c: Context?): List<String?> {
    val raw = prefs(c!!).getString(KEY_WIDGET_ORDER, "")
    val out = ArrayList<String?>()
    if (raw != null && !raw.isEmpty()) {
        for (part in
            raw.split((",").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) {
            val p = part.trim({ it <= ' ' })
            if (!p.isEmpty() && !out.contains(p)) {
                for (def in DEFAULT_WIDGET_IDS) {
                    if (def == p) {
                        out.add(p)
                        break
                    }
                }
            }
        }
    }
    for (def in DEFAULT_WIDGET_IDS) {
        if (!out.contains(def)) {
            out.add(def)
        }
    }
    return out
}

internal fun HomeDashboard.setWidgetOrder(c: Context?, order: List<String?>?) {
    if (order == null) return
    prefs(c!!).edit()!!.putString(KEY_WIDGET_ORDER, TextUtils.join(",", order))!!.apply()
}

internal fun HomeDashboard.getEnabledWidgetOrder(c: Context?): List<String?> {
    val out = ArrayList<String?>()
    for (id in getWidgetOrder(c)) {
        if (isWidgetEnabledById(c, id)) {
            out.add(id)
        }
    }
    return out
}

internal fun HomeDashboard.isWidgetEnabledById(c: Context?, id: String?): Boolean {
    if (WIDGET_BIBLE == id) return isWidgetBibleEnabled(c)
    if (WIDGET_PRAYER == id) return isWidgetPrayerEnabled(c)
    if (WIDGET_FOOTBALL == id) return isWidgetFootballEnabled(c)
    if (WIDGET_RELEASES == id) return isWidgetReleasesEnabled(c)
    if (WIDGET_WEATHER == id) return isWidgetWeatherEnabled(c)
    if (WIDGET_CRICKET == id) return isWidgetCricketEnabled(c)
    if (WIDGET_NEWS == id) return isWidgetNewsEnabled(c)
    if (WIDGET_TOP_MEDIA == id) return isWidgetTopMediaEnabled(c)
    if (WIDGET_CINEMAS == id) return isWidgetCinemasEnabled(c)
    if (WIDGET_NOTES == id) return isWidgetNotesEnabled(c)
    if (WIDGET_CALENDAR == id) return isWidgetCalendarEnabled(c)
    if (WIDGET_CLEANUP == id) return isWidgetCleanupEnabled(c)
    return false
}

internal fun HomeDashboard.setWidgetEnabledById(c: Context?, id: String?, en: Boolean) {
    if (WIDGET_BIBLE == id) setWidgetBibleEnabled(c, en)
    else if (WIDGET_PRAYER == id) setWidgetPrayerEnabled(c, en)
    else if (WIDGET_FOOTBALL == id) setWidgetFootballEnabled(c, en)
    else if (WIDGET_RELEASES == id) setWidgetReleasesEnabled(c, en)
    else if (WIDGET_WEATHER == id) setWidgetWeatherEnabled(c, en)
    else if (WIDGET_CRICKET == id) setWidgetCricketEnabled(c, en)
    else if (WIDGET_NEWS == id) setWidgetNewsEnabled(c, en)
    else if (WIDGET_TOP_MEDIA == id) setWidgetTopMediaEnabled(c, en)
    else if (WIDGET_CINEMAS == id) setWidgetCinemasEnabled(c, en)
    else if (WIDGET_NOTES == id) setWidgetNotesEnabled(c, en)
    else if (WIDGET_CALENDAR == id) setWidgetCalendarEnabled(c, en)
    else if (WIDGET_CLEANUP == id) setWidgetCleanupEnabled(c, en)
}

internal fun HomeDashboard.getWidgetTitleById(c: Context?, id: String?): String? {
    if (WIDGET_BIBLE == id) return I18n.resourceString(c, R.string.widget_bible_title)
    if (WIDGET_PRAYER == id) return I18n.resourceString(c, R.string.text_dash_prayer_times)
    if (WIDGET_FOOTBALL == id) return I18n.resourceString(c, R.string.text_dash_football)
    if (WIDGET_RELEASES == id) return I18n.resourceString(c, R.string.text_dash_latest_releases)
    if (WIDGET_WEATHER == id) return I18n.resourceString(c, R.string.text_weather)
    if (WIDGET_CRICKET == id) return I18n.resourceString(c, R.string.text_live_cricket_scores)
    if (WIDGET_NEWS == id) return I18n.resourceString(c, R.string.text_dash_news)
    if (WIDGET_TOP_MEDIA == id) return I18n.resourceString(c, R.string.text_dash_top_media)
    if (WIDGET_CINEMAS == id) return I18n.resourceString(c, R.string.text_dash_now_in_cinemas)
    if (WIDGET_NOTES == id) return I18n.resourceString(c, R.string.text_dash_notes)
    if (WIDGET_CALENDAR == id) return I18n.resourceString(c, R.string.text_dash_calendar)
    if (WIDGET_CLEANUP == id) return I18n.resourceString(c, R.string.widget_cleanup_title)
    return id
}

internal fun HomeDashboard.getWidgetEmojiById(id: String?): String {
    if (WIDGET_BIBLE == id) return "\uD83D\uDCD6  "
    if (WIDGET_PRAYER == id) return "🕌  "
    if (WIDGET_FOOTBALL == id) return "⚽  "
    if (WIDGET_RELEASES == id) return "🎬  "
    if (WIDGET_WEATHER == id) return "⛅  "
    if (WIDGET_CRICKET == id) return "🏏  "
    if (WIDGET_NEWS == id) return "📰  "
    if (WIDGET_TOP_MEDIA == id) return "🎥  "
    if (WIDGET_CINEMAS == id) return "\uD83C\uDF9F\uFE0F  "
    if (WIDGET_NOTES == id) return "\uD83D\uDCDD  "
    if (WIDGET_CALENDAR == id) return "\uD83D\uDCC5  "
    if (WIDGET_CLEANUP == id) return "\uD83E\uDDF9  "
    return ""
}

internal fun HomeDashboard.startMovingWidget(host: MainActivity?, widgetId: String?) {
    sMovingWidgetId = widgetId
    refreshHostDashboardAndFocus(host, widgetId)
}

internal fun HomeDashboard.endMovingWidget(host: MainActivity?) {
    val id = sMovingWidgetId
    sMovingWidgetId = null
    if (host != null && id != null) {
        refreshHostDashboardAndFocus(host, id)
    }
}

internal fun HomeDashboard.hasAnyWidgetEnabled(c: Context?): Boolean {
    return (isEnabled(c) &&
        ((isWidgetBibleEnabled(c) ||
            isWidgetPrayerEnabled(c) ||
            isWidgetFootballEnabled(c) ||
            isWidgetReleasesEnabled(c) ||
            isWidgetWeatherEnabled(c) ||
            isWidgetCricketEnabled(c) ||
            isWidgetNewsEnabled(c) ||
            isWidgetTopMediaEnabled(c) ||
            isWidgetCinemasEnabled(c) ||
            isWidgetNotesEnabled(c) ||
            isWidgetCalendarEnabled(c) ||
            isWidgetCleanupEnabled(c))))
}

internal fun HomeDashboard.isAnyEnabled(c: Context?): Boolean {
    return hasAnyWidgetEnabled(c)
}

internal fun HomeDashboard.parseMinutes(hhmm: String?): Int {
    try {
        val parts =
            cleanTime(hhmm)
                .split((":").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1])
    } catch (t: Throwable) {
        return 0
    }
}

internal fun HomeDashboard.clearImageCaches() {
    sLogoCache.evictAll()
    run({
        val it = sCardRefreshers.entries.iterator()
        while (it.hasNext()) {
            val v = it.next().key
            if (v == null || !v.isAttachedToWindow()) it.remove()
        }
    })
    val it = sCleanupWidgetRefreshers.entries.iterator()
    while (it.hasNext()) {
        val v = it.next().key
        if (v == null || !v.isAttachedToWindow()) it.remove()
    }
}

internal fun HomeDashboard.loadLogoAsync(url: String?, sizePx: Int, target: ImageView?) {
    if (target == null) return
    if (url == null || url.isEmpty()) {
        target.setVisibility(View.GONE)
        return
    }
    target.setTag(url)
    val cached = sLogoCache.get(url)
    if (cached != null && !cached.isRecycled()) {
        target.setVisibility(View.VISIBLE)
        target.setImageBitmap(cached)
        return
    }
    target.setVisibility(View.INVISIBLE)
    EXEC.execute({
        var conn: HttpURLConnection? = null
        try {
            var fetchUrl = url
            if (fetchUrl.contains("espncdn.com") && !fetchUrl.contains("scale=")) {
                fetchUrl =
                    fetchUrl +
                        (if (fetchUrl.contains("?")) "&" else "?") +
                        "w=80&h=80&scale=crop"
            }
            conn = URL(fetchUrl).openConnection() as HttpURLConnection?
            conn!!.setConnectTimeout(5000)
            conn.setReadTimeout(5000)
            conn.setRequestProperty("User-Agent", "tvOSLauncher/2.2")
            val `in` = conn.getInputStream()
            val baos = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var n: Int
            var totalBytes = 0
            while (`in`!!.read(buf).also { n = it } > 0 && totalBytes < 512 * 1024) {
                baos.write(buf, 0, n)
                totalBytes += n
            }
            `in`.close()
            val imgBytes = baos.toByteArray()
            val bounds = BitmapFactory.Options()
            bounds.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size, bounds)
            var sample = 1
            val req = Math.max(16, sizePx)
            while (
                bounds.outWidth / (sample * 2) >= req && bounds.outHeight / (sample * 2) >= req
            ) {
                sample *= 2
            }
            val opts = BitmapFactory.Options()
            opts.inSampleSize = sample
            val raw = BitmapFactory.decodeByteArray(imgBytes, 0, imgBytes.size, opts)
            if (raw != null) {
                val scaled = Bitmap.createScaledBitmap(raw, sizePx, sizePx, true)
                if (scaled != raw && !raw.isRecycled()) raw.recycle()
                sLogoCache.put(url, scaled)
                MAIN.post({
                    if (url == target.getTag()) {
                        target.setVisibility(View.VISIBLE)
                        target.setImageBitmap(scaled)
                    }
                })
            }
        } catch (ignored: Throwable) {} finally {
            if (conn != null) conn.disconnect()
        }
    })
}

internal fun HomeDashboard.parseEspnEvents(
    c: Context?,
    rawJson: String?,
    fallbackLeague: String?,
): List<MatchItem?>? {
    val out = ArrayList<MatchItem?>()
    try {
        val root = JSONObject(rawJson!!)
        var leagueTitle = fallbackLeague
        val leagues = root.optJSONArray("leagues")
        if (leagues != null && leagues.length() > 0) {
            val lg = leagues.optJSONObject(0)
            if (lg != null)
                leagueTitle =
                    lg.optString("abbreviation", lg.optString("name", fallbackLeague!!))
        }
        val events = root.optJSONArray("events")
        if (events == null) return out
        val favs = getFavoriteTeams(c)
        for (i in 0 until events.length()) {
            val ev = events.optJSONObject(i)
            if (ev == null) continue
            val comps = ev.optJSONArray("competitions")
            if (comps == null || comps.length() == 0) continue
            val comp = comps.optJSONObject(0)
            val competitors = comp!!.optJSONArray("competitors")
            if (competitors == null || competitors.length() < 2) continue

            val item = MatchItem()
            item.id = ev.optString("id", "")
            val evLeague = ev.optJSONObject("league")
            if (evLeague != null) {
                item.leagueName =
                    evLeague.optString(
                        "abbreviation",
                        evLeague.optString("name", leagueTitle!!),
                    )
            } else {
                item.leagueName = leagueTitle
            }
            for (j in 0 until competitors.length()) {
                val teamEntry = competitors.optJSONObject(j)
                if (teamEntry == null) continue
                val homeAway = teamEntry.optString("homeAway", if (j == 0) "home" else "away")
                val teamObj = teamEntry.optJSONObject("team")
                val tName =
                    if (teamObj != null)
                        teamObj.optString(
                            "shortDisplayName",
                            teamObj.optString("displayName", "Team"),
                        )
                    else "Team"
                var tLogo: String? = ""
                if (teamObj != null) {
                    tLogo = teamObj.optString("logo", "")
                    if (tLogo!!.isEmpty()) {
                        val logos = teamObj.optJSONArray("logos")
                        if (logos != null && logos.length() > 0) {
                            val l0 = logos.optJSONObject(0)
                            if (l0 != null) tLogo = l0.optString("href", "")
                        }
                    }
                }
                val score = teamEntry.optString("score", "0")
                if ("home".equals(homeAway, ignoreCase = true)) {
                    item.homeTeam = tName
                    item.homeLogo = tLogo
                    item.homeScore = score
                } else {
                    item.awayTeam = tName
                    item.awayLogo = tLogo
                    item.awayScore = score
                }
            }

            var status = comp.optJSONObject("status")
            if (status == null) status = ev.optJSONObject("status")
            if (status != null) {
                val type = status.optJSONObject("type")
                if (type != null) {
                    val state = type.optString("state", "pre")
                    item.isLive = "in".equals(state, ignoreCase = true)
                    item.isFinished = "post".equals(state, ignoreCase = true)
                    item.statusText =
                        type.optString("shortDetail", type.optString("detail", ""))
                }
            }

            val dateIso = ev.optString("date", "")
            if (!dateIso.isEmpty()) {
                try {
                    val cleanIso =
                        if (dateIso.length >= 16) dateIso.substring(0, 16) + "Z" else dateIso
                    val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US)
                    sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC")!!)
                    val dt = sdf.parse(cleanIso!!)
                    if (dt != null) {
                        item.startEpochMs = dt.getTime()
                        if (!item.isLive && !item.isFinished) {
                            val nowCal = Calendar.getInstance()
                            val matchCal = Calendar.getInstance()
                            matchCal.setTime(dt)
                            val sameDay =
                                (nowCal.get(Calendar.YEAR) == matchCal.get(Calendar.YEAR) &&
                                    nowCal.get(Calendar.DAY_OF_YEAR) ==
                                        matchCal.get(Calendar.DAY_OF_YEAR))
                            val localFmt =
                                SimpleDateFormat(
                                    if (sameDay) "HH:mm" else "dd MMM HH:mm",
                                    Locale.getDefault(),
                                )
                            item.statusText = localFmt.format(dt)
                        }
                    }
                } catch (ignored: Throwable) {}
            }
            item.isFav = isTeamFav(item.homeTeam, favs) || isTeamFav(item.awayTeam, favs)
            out.add(item)
        }
    } catch (ignored: Throwable) {}

    return out
}

internal fun HomeDashboard.extractXmlTag(xml: String, tag: String?): String {
    val s = xml.indexOf("<" + tag!!)
    if (s < 0) return ""
    val gt = xml.indexOf('>', s)
    if (gt < 0) return ""
    val e = xml.indexOf("</" + tag + ">", gt)
    if (e < 0) return ""
    var inner: String? = xml.substring(gt + 1, e).trim({ it <= ' ' })
    if (inner!!.startsWith("<![CDATA[") && inner.endsWith("]]>")) {
        inner = inner.substring(9, inner.length - 3).trim({ it <= ' ' })
    }
    return inner
}

internal fun HomeDashboard.decodeXmlEntities(s: String?): String {
    if (s == null) return ""
    return s.replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

internal fun HomeDashboard.createModalContainer(host: MainActivity?, widthPx: Int): LinearLayout {
    val panel = LinearLayout(host)
    panel.setOrientation(LinearLayout.VERTICAL)
    panel.setPadding(dp(host!!, 24), dp(host, 22), dp(host, 24), dp(host, 22))
    panel.setClipToPadding(false)
    panel.setClickable(true)
    val glass =
        LiquidGlass(
            dp(host, 24).toFloat(),
            -0x47e7e5de,
            host.glassSource,
            host.screenW,
            host.screenH,
            host.unit,
        )
    glass.lens = dp(host, 10).toFloat()
    glass.rimStrength = 0.45f
    panel.setBackground(glass)
    panel.setOutlineProvider(host.roundedOutline(floatArrayOf(dp(host, 24).toFloat())))
    panel.setClipToOutline(true)
    panel.setElevation(dp(host, 28).toFloat())
    panel.setTag(widthPx)
    panel.setLayoutParams(
        FrameLayout.LayoutParams(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
    )
    return panel
}

internal fun HomeDashboard.createActionPill(c: Context?, text: String?): TextView {
    val tv = TextView(c)
    tv.setText(text)
    tv.setTextColor(-0xb0b0a)
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    tv.setPadding(dp(c!!, 16), dp(c, 10), dp(c, 16), dp(c, 10))
    tv.setFocusable(true)
    tv.setClickable(true)
    val bg = GradientDrawable()
    bg.setCornerRadius(dp(c, 13).toFloat())
    bg.setColor(0x1AFFFFFF)
    bg.setStroke(dp(c, 1), 0x28FFFFFF)
    tv.setBackground(bg)
    tv.setOnFocusChangeListener(
        object : View.OnFocusChangeListener {
            public override fun onFocusChange(v: View, hasFocus: Boolean) {
                bg.setColor(if (hasFocus) -0xd000001 else 0x1AFFFFFF)
                bg.setStroke(dp(c, 1), if (hasFocus) -0x1 else 0x28FFFFFF)
                tv.setTextColor(if (hasFocus) -0xeeeeec else -0xb0b0a)
                v.animate()!!
                    .scaleX(if (hasFocus) 1.02f else 1f)
                    .scaleY(if (hasFocus) 1.02f else 1f)
                    .setDuration(150)
                    .start()
            }
        }
    )
    return tv
}

@Throws(Exception::class)
internal fun HomeDashboard.httpGetRss(urlStr: String?): String {
    var conn: HttpURLConnection? = null
    try {
        val u = URL(urlStr)
        conn = u.openConnection() as HttpURLConnection?
        conn!!.setInstanceFollowRedirects(true)
        conn.setConnectTimeout(5000)
        conn.setReadTimeout(5000)
        conn.setRequestProperty("User-Agent", "tvOSLauncher/2.2 (Android TV)")
        conn.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, */*")
        val `in` = conn.getInputStream()
        val br = BufferedReader(InputStreamReader(`in`, "UTF-8"))
        val sb = StringBuilder()
        var line: String?
        while (br.readLine().also { line = it } != null) {
            sb.append(line)
        }
        br.close()
        return sb.toString()
    } finally {
        if (conn != null) conn.disconnect()
    }
}

@Throws(Exception::class)
internal fun HomeDashboard.httpGet(urlStr: String?): String {
    var conn: HttpURLConnection? = null
    try {
        val u = URL(urlStr)
        conn = u.openConnection() as HttpURLConnection?
        conn!!.setConnectTimeout(7000)
        conn.setReadTimeout(7000)
        conn.setRequestProperty("User-Agent", "tvOSLauncher/2.2 (Android TV)")
        conn.setRequestProperty("Accept", "application/json")
        val `in` = conn.getInputStream()
        val br = BufferedReader(InputStreamReader(`in`, "UTF-8"))
        val sb = StringBuilder()
        var line: String?
        while (br.readLine().also { line = it } != null) {
            sb.append(line)
        }
        br.close()
        return sb.toString()
    } finally {
        if (conn != null) conn.disconnect()
    }
}

internal fun HomeDashboard.moveWidgetInEnabledOrder(c: Context?, widgetId: String?, delta: Int): Boolean {
    val enabled = getEnabledWidgetOrder(c)
    val curIdx = enabled.indexOf(widgetId)
    val targetIdx = curIdx + delta
    if (curIdx < 0 || targetIdx < 0 || targetIdx >= enabled.size) return false
    val otherId = enabled.get(targetIdx)
    val full = ArrayList<String?>(getWidgetOrder(c))
    val fullA = full.indexOf(widgetId)
    val fullB = full.indexOf(otherId)
    if (fullA < 0 || fullB < 0) return false
    Collections.swap(full, fullA, fullB)
    setWidgetOrder(c, full)
    return true
}

internal fun HomeDashboard.moveActiveWidget(host: MainActivity?, delta: Int) {
    val id = sMovingWidgetId
    if (host == null || id == null) return
    if (moveWidgetInEnabledOrder(host, id, delta)) {
        Clicks.move(host, 0)
        refreshHostDashboardAndFocus(host, id)
    }
}

internal fun HomeDashboard.refreshHostDashboardAndFocus(host: MainActivity?, focusWidgetId: String?) {
    if (host == null) return
    if (host.sceneHome != null && Scenes.isScenesLook(host)) {
        host.sceneHome!!.refreshDashboard()
        if (focusWidgetId != null) {
            val en = getEnabledWidgetOrder(host)
            val idx = en.indexOf(focusWidgetId)
            if (idx >= 0 && idx < host.sceneHome!!.dashboardCards.size) {
                host.sceneHome!!.dashboardCards.get(idx)!!.requestFocus()
            }
        }
    } else {
        host.refreshClassicDashboard()
        if (focusWidgetId != null) {
            val en = getEnabledWidgetOrder(host)
            val idx = en.indexOf(focusWidgetId)
            if (idx >= 0 && idx < host.classicDashboardCards.size) {
                host.classicDashboardCards.get(idx)!!.requestFocus()
            }
        }
    }
}

/**
 * Adds a vertical scrollable list inside a glass modal with extra horizontal & vertical
 * breathing room so focused rows scaling to 1.02x never clip their rounded corners, while
 * strictly clipping scrolled content to the ScrollView viewport.
 */
internal fun HomeDashboard.addModalScrollList(
    host: MainActivity?,
    panel: LinearLayout,
    col: LinearLayout,
    heightDp: Int,
    topMarginDp: Int,
): ScrollView {
    val sv = ScrollView(host)
    sv.setVerticalScrollBarEnabled(false)
    sv.setOverScrollMode(View.OVER_SCROLL_NEVER)
    sv.setClipChildren(true)
    sv.setClipToPadding(true)
    sv.setOutlineProvider(android.view.ViewOutlineProvider.BOUNDS)
    sv.setClipToOutline(true)
    col.setClipChildren(false)
    col.setClipToPadding(false)
    val hPad = dp(host!!, 10)
    col.setPadding(hPad, dp(host, 6), hPad, dp(host, 12))
    sv.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )
    val svlp =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(host, heightDp))
    svlp.topMargin = dp(host, topMarginDp)
    svlp.leftMargin = -hPad
    svlp.rightMargin = -hPad
    panel.addView(sv, svlp)
    return sv
}
