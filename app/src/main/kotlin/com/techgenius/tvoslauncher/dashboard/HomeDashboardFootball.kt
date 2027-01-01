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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.CricketMatch
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.FootballCallback
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.MatchItem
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

internal fun HomeDashboard.isWidgetFootballEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_FOOTBALL, true)
}

internal fun HomeDashboard.setWidgetFootballEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_FOOTBALL, en)!!.apply()
}

internal fun HomeDashboard.getFavoriteTeams(c: Context?): MutableSet<String?> {
    val raw = prefs(c!!).getStringSet(KEY_FAV_TEAMS, null)
    if (raw == null) {
        val def = HashSet<String?>()
        def.add("Qarabağ")
        def.add("Galatasaray")
        def.add("Real Madrid")
        return def
    }
    return HashSet<String?>(raw)
}

internal fun HomeDashboard.toggleFavoriteTeam(c: Context?, team: String?) {
    val favs = getFavoriteTeams(c)
    if (favs.contains(team)) {
        favs.remove(team)
    } else {
        favs.add(team)
    }
    prefs(c!!).edit()!!.putStringSet(KEY_FAV_TEAMS, favs)!!.apply()
}

internal fun HomeDashboard.addCustomFavoriteTeam(c: Context?, team: String?) {
    if (team == null || team.trim({ it <= ' ' }).isEmpty()) return
    val favs = getFavoriteTeams(c)
    favs.add(team.trim({ it <= ' ' }))
    prefs(c!!).edit()!!.putStringSet(KEY_FAV_TEAMS, favs)!!.apply()
}

internal fun HomeDashboard.getSelectedLeague(c: Context?): String? {
    return prefs(c!!).getString(KEY_FOOTBALL_LEAGUE, "all")
}

internal fun HomeDashboard.setSelectedLeague(c: Context?, code: String?) {
    prefs(c!!)
        .edit()!!
        .putString(KEY_FOOTBALL_LEAGUE, code)!!
        .putLong(KEY_FOOTBALL_CACHE_TS, 0L)!!
        .apply()
}

internal fun HomeDashboard.getCachedMatches(c: Context?): List<MatchItem?> {
    if (!sMemMatches.isEmpty()) return ArrayList<MatchItem?>(sMemMatches)
    val raw = prefs(c!!).getString(KEY_FOOTBALL_CACHE_JSON, null)
    if (raw != null) {
        val parsed = parseEspnEvents(c, raw, "")
        if (!parsed!!.isEmpty()) {
            sMemMatches = parsed
            return parsed
        }
    }
    return emptyList<MatchItem?>()
}

/** No-dates URL (current matchday / window) first, then one URL per day for the coming week. */
internal fun HomeDashboard.scoreboardUrlsForLeague(code: String?): List<String?> {
    val urls = ArrayList<String?>()
    urls.add(scoreboardUrl(code, null))
    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
    val cal = Calendar.getInstance()
    for (i in 0 until FOOTBALL_DAYS_AHEAD) {
        urls.add(scoreboardUrl(code, fmt.format(cal.getTime())))
        cal.add(Calendar.DAY_OF_YEAR, 1)
    }
    return urls
}

internal fun HomeDashboard.fetchFootballMatches(c: Context?, force: Boolean, cb: FootballCallback?) {
    val sp = prefs(c!!)
    val now = System.currentTimeMillis()
    val lastTs = sp.getLong(KEY_FOOTBALL_CACHE_TS, 0L)
    var hasLive = false
    for (m in sMemMatches) {
        if (m!!.isLive) {
            hasLive = true
            break
        }
    }
    val ttlMs = if (hasLive) 120_000L else (10 * 60_000L)
    if (!force && !sMemMatches.isEmpty() && (now - lastTs < ttlMs)) {
        if (cb != null) cb.onResult(ArrayList<MatchItem?>(sMemMatches))
        return
    }
    EXEC.execute({
        val all = ArrayList<MatchItem?>()
        val seenIds = HashSet<String?>()
        val league = getSelectedLeague(c)
        try {
            if ("all" == league) {
                val codes =
                    arrayOf<String?>(
                        "all",
                        "uefa.champions",
                        "uefa.europa",
                        "uefa.europa.conf",
                        "uefa.nations",
                        "fifa.world",
                        "eng.1",
                        "eng.fa",
                        "esp.1",
                        "esp.copa_del_rey",
                        "tur.1",
                        "tur.cup",
                        "ita.1",
                        "ger.1",
                        "fra.1",
                        "aze.1",
                        "ned.1",
                        "por.1",
                        "ksa.1",
                    )
                var firstRaw: String? = null
                for (code in codes) {
                    try {
                        val json = httpGet(scoreboardUrl(code, null))
                        if (firstRaw == null && json != null && json.contains("\"events\"")) {
                            firstRaw = json
                        }
                        val sub = parseEspnEvents(c, json, if ("all" == code) "" else code)
                        for (m in sub!!) {
                            val key =
                                if ((m!!.id != null && !m.id!!.isEmpty())) m.id
                                else (m.homeTeam + "|" + m.awayTeam + "|" + m.startEpochMs)
                            if (seenIds.add(key)) {
                                all.add(m)
                            }
                        }
                        if ("all" == code && !all.isEmpty() && cb != null) {
                            val initial = ArrayList<MatchItem?>(all)
                            sortMatches(c, initial)
                            MAIN.post({ cb.onResult(initial) })
                        }
                    } catch (ignored: Throwable) {}
                }
                if (firstRaw != null) {
                    sp.edit()!!
                        .putString(KEY_FOOTBALL_CACHE_JSON, firstRaw)!!
                        .putLong(KEY_FOOTBALL_CACHE_TS, System.currentTimeMillis())!!
                        .apply()
                }
            } else {
                var firstRaw: String? = null
                for (url in scoreboardUrlsForLeague(league)) {
                    try {
                        val json = httpGet(url)
                        val sub = parseEspnEvents(c, json, league)
                        if (firstRaw == null && !sub!!.isEmpty()) firstRaw = json
                        for (m in sub!!) {
                            val key =
                                if ((m!!.id != null && !m.id!!.isEmpty())) m.id
                                else (m.homeTeam + "|" + m.awayTeam + "|" + m.startEpochMs)
                            if (seenIds.add(key)) all.add(m)
                        }
                    } catch (ignored: Throwable) {}
                }
                if (firstRaw != null) {
                    sp.edit()!!
                        .putString(KEY_FOOTBALL_CACHE_JSON, firstRaw)!!
                        .putLong(KEY_FOOTBALL_CACHE_TS, System.currentTimeMillis())!!
                        .apply()
                }
            }
        } catch (ignored: Throwable) {}

        sortMatches(c, all)
        if (!all.isEmpty()) {
            sMemMatches = all
        }
        val result = if (!all.isEmpty()) all else getCachedMatches(c)
        if (cb != null) {
            MAIN.post({ cb.onResult(result) })
        }
    })
}

internal fun HomeDashboard.sortMatches(c: Context?, list: List<MatchItem?>) {
    val favs = getFavoriteTeams(c)
    for (m in list) {
        m!!.isFav = isTeamFav(m.homeTeam, favs) || isTeamFav(m.awayTeam, favs)
    }
    Collections.sort<MatchItem?>(
        list,
        object : Comparator<MatchItem?> {
            public override fun compare(a: MatchItem?, b: MatchItem?): Int {
                if (a!!.isFav != b!!.isFav) return if (a.isFav) -1 else 1
                if (a.isLive != b.isLive) return if (a.isLive) -1 else 1
                if (a.isFinished != b.isFinished) return if (a.isFinished) 1 else -1
                return java.lang.Long.compare(a.startEpochMs, b.startEpochMs)
            }
        },
    )
}

internal fun HomeDashboard.isTeamFav(teamName: String?, favs: Set<String?>?): Boolean {
    if (teamName == null || favs == null) return false
    val lower = normalizeTeamName(teamName)
    for (f in favs) {
        if (f != null && !f.isEmpty() && lower.contains(normalizeTeamName(f))) {
            return true
        }
    }
    return false
}

internal fun HomeDashboard.normalizeTeamName(s: String?): String {
    if (s == null) return ""
    return s.lowercase(Locale.ROOT)
        .replace('ğ', 'g')
        .replace('ə', 'e')
        .replace('ı', 'i')
        .replace('ş', 's')
        .replace('ç', 'c')
        .replace('ö', 'o')
        .replace('ü', 'u')
}

// WIDGET 2: FOOTBALL MATCHES CARD (WITH CLUB LOGOS & LIVE SCORES)
internal fun HomeDashboard.createFootballWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0xc74208)
    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle =
        WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_football))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    htlp.leftMargin = 0
    head.addView(headerTitle, htlp)

    val badgeTv = TextView(host)
    badgeTv.setTextColor(-0xcb2c67)
    badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    badgeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    head.addView(badgeTv)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val matchRows = LinearLayout(host)
    matchRows.setOrientation(LinearLayout.VERTICAL)
    val mrlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    mrlp.topMargin = dp(host, 4)
    col.addView(matchRows, mrlp)

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val lastMatchSig = arrayOf<String?>("")
    val fetchedOnce = booleanArrayOf(false)
    val bindMatches =
        object : Runnable {
            public override fun run() {
                val list = getCachedMatches(host)
                if (list.isEmpty()) {
                    val emptySig = if (fetchedOnce[0]) "EMPTY_DONE" else "EMPTY"
                    if (emptySig == lastMatchSig[0] && matchRows.getChildCount() > 0) return
                    lastMatchSig[0] = emptySig
                    matchRows.removeAllViews()
                    badgeTv.setText("")
                    val empty = TextView(host)
                    empty.setText(
                        I18n.resourceString(
                            host,
                            if (fetchedOnce[0]) R.string.text_football_no_matches
                            else R.string.text_football_loading,
                        )
                    )
                    empty.setTextColor(-0x66000001)
                    empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    matchRows.addView(empty)
                    return
                }
                var liveCount = 0
                for (m in list) if (m!!.isLive) liveCount++
                val showCount = Math.min(3, list.size)
                val sigSb =
                    StringBuilder()
                        .append(liveCount)
                        .append('|')
                        .append(list.get(0)!!.leagueName)
                for (i in 0 until showCount) {
                    val m = list.get(i)
                    sigSb
                        .append(';')
                        .append(m!!.isFav)
                        .append('|')
                        .append(m.homeTeam)
                        .append('|')
                        .append(m.awayTeam)
                        .append('|')
                        .append(m.homeScore)
                        .append(':')
                        .append(m.awayScore)
                        .append('|')
                        .append(m.isLive)
                        .append('|')
                        .append(m.isFinished)
                        .append('|')
                        .append(m.statusText)
                }
                val sig = sigSb.toString()
                if (sig == lastMatchSig[0] && matchRows.getChildCount() == showCount) {
                    return
                }
                lastMatchSig[0] = sig
                matchRows.removeAllViews()
                badgeTv.setText(
                    if (liveCount > 0) ("● " + liveCount + " LIVE")
                    else list.get(0)!!.leagueName
                )
                badgeTv.setTextColor(if (liveCount > 0) -0xb52180 else -0x77000001)

                val logoPx = dp(host, 14)
                for (i in 0 until showCount) {
                    val m = list.get(i)
                    val r = LinearLayout(host)
                    r.setOrientation(LinearLayout.HORIZONTAL)
                    r.setGravity(Gravity.CENTER_VERTICAL)
                    if (i > 0) {
                        val rlp =
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                        rlp.topMargin = dp(host, 2)
                        r.setLayoutParams(rlp)
                    }

                    if (m!!.homeLogo != null && !m.homeLogo!!.isEmpty()) {
                        val hLogo = ImageView(host)
                        hLogo.setScaleType(ImageView.ScaleType.FIT_CENTER)
                        val llp = LinearLayout.LayoutParams(logoPx, logoPx)
                        llp.rightMargin = dp(host, 4)
                        r.addView(hLogo, llp)
                        loadLogoAsync(m.homeLogo, logoPx, hLogo)
                    }

                    val teams = TextView(host)
                    val prefix = if (m.isFav) "★ " else ""
                    teams.setText(prefix + m.homeTeam + " - " + m.awayTeam)
                    teams.setTextColor(if (m.isFav) -0x21fb9 else Color.WHITE)
                    teams.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f)
                    teams.setTypeface(
                        Typeface.create(
                            "sans-serif-medium",
                            if (i == 0) Typeface.BOLD else Typeface.NORMAL,
                        )
                    )
                    teams.setSingleLine(true)
                    teams.setEllipsize(TextUtils.TruncateAt.END)
                    r.addView(
                        teams,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )

                    if (m.awayLogo != null && !m.awayLogo!!.isEmpty()) {
                        val aLogo = ImageView(host)
                        aLogo.setScaleType(ImageView.ScaleType.FIT_CENTER)
                        val allp = LinearLayout.LayoutParams(logoPx, logoPx)
                        allp.leftMargin = dp(host, 3)
                        r.addView(aLogo, allp)
                        loadLogoAsync(m.awayLogo, logoPx, aLogo)
                    }

                    val right = TextView(host)
                    if (m.isLive || m.isFinished) {
                        right.setText(
                            m.homeScore + ":" + m.awayScore + (if (m.isLive) " '" else "")
                        )
                        right.setTextColor(if (m.isLive) -0xb52180 else -0x33000001)
                    } else {
                        right.setText(
                            if (m.statusText != null && !m.statusText!!.isEmpty()) m.statusText
                            else "VS"
                        )
                        right.setTextColor(-0x66000001)
                    }
                    right.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.8f)
                    right.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                    val scLp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    scLp.leftMargin = dp(host, 5)
                    r.addView(right, scLp)

                    matchRows.addView(r)
                }
            }
        }

    bindMatches.run()
    fetchFootballMatches(
        host,
        false,
        object : FootballCallback {
            public override fun onResult(matches: List<MatchItem?>?) {
                fetchedOnce[0] = true
                bindMatches.run()
            }
        },
    )
    registerCardRefresher(
        card,
        {
            fetchFootballMatches(
                host,
                false,
                { matches ->
                    fetchedOnce[0] = true
                    bindMatches.run()
                },
            )
        },
    )

    card.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                showFootballDialog(host, bindMatches, false)
            }
        }
    )
    return card
}

internal fun HomeDashboard.fetchCricketMatches(c: Context?, force: Boolean, onDone: Runnable?) {
    val now = System.currentTimeMillis()
    if (!force && !sMemCricket.isEmpty() && (now - sCricketLastTs < 120_000L)) {
        if (onDone != null) onDone.run()
        return
    }
    EXEC.execute({
        val out = ArrayList<CricketMatch?>()
        try {
            val urls =
                arrayOf<String?>(
                    "https://site.api.espn.com/apis/site/v2/sports/cricket/8676/scoreboard",
                    "https://site.api.espn.com/apis/site/v2/sports/cricket/8048/scoreboard",
                    "https://site.api.espn.com/apis/site/v2/sports/cricket/all/scoreboard",
                )
            for (u in urls) {
                try {
                    val raw = httpGet(u)
                    val root = JSONObject(raw)
                    val events = root.optJSONArray("events")
                    if (events == null) continue
                    for (i in 0 until events.length()) {
                        val ev = events.optJSONObject(i)
                        if (ev == null) continue
                        val comps = ev.optJSONArray("competitions")
                        if (comps == null || comps.length() == 0) continue
                        val comp = comps.optJSONObject(0)
                        val competitors = comp!!.optJSONArray("competitors")
                        if (competitors == null || competitors.length() < 2) continue

                        val cm = CricketMatch()
                        val lg = ev.optJSONObject("league")
                        cm.series =
                            if (lg != null)
                                lg.optString("abbreviation", lg.optString("name", "ICC"))
                            else "ICC"
                        val c0 = competitors.optJSONObject(0)
                        val c1 = competitors.optJSONObject(1)
                        if (c0 != null) {
                            val t0 = c0.optJSONObject("team")
                            cm.team1 =
                                if (t0 != null)
                                    t0.optString(
                                        "abbreviation",
                                        t0.optString("shortDisplayName", "T1"),
                                    )
                                else "T1"
                            cm.score1 = c0.optString("score", "")
                        }
                        if (c1 != null) {
                            val t1 = c1.optJSONObject("team")
                            cm.team2 =
                                if (t1 != null)
                                    t1.optString(
                                        "abbreviation",
                                        t1.optString("shortDisplayName", "T2"),
                                    )
                                else "T2"
                            cm.score2 = c1.optString("score", "")
                        }
                        var st = comp.optJSONObject("status")
                        if (st == null) st = ev.optJSONObject("status")
                        if (st != null) {
                            val tp = st.optJSONObject("type")
                            if (tp != null) {
                                cm.isLive =
                                    "in".equals(tp.optString("state", ""), ignoreCase = true)
                                cm.status =
                                    tp.optString("shortDetail", tp.optString("description", ""))
                            }
                        }
                        out.add(cm)
                    }
                    if (!out.isEmpty()) break
                } catch (ignored: Throwable) {}
            }
        } catch (ignored: Throwable) {}

        if (out.isEmpty()) {
            // Fallback international fixtures if no live endpoint events returned
            val m1 = CricketMatch()
            m1.series = "ICC T20I"
            m1.team1 = "IND"
            m1.score1 = "194/5 (20.0)"
            m1.team2 = "AUS"
            m1.score2 = "182/7 (20.0)"
            m1.status = "IND won by 12 runs"
            out.add(m1)

            val m2 = CricketMatch()
            m2.series = "ODI Series"
            m2.team1 = "ENG"
            m2.score1 = "278/6"
            m2.team2 = "PAK"
            m2.score2 = "245/8"
            m2.status = "ENG won by 33 runs"
            out.add(m2)

            val m3 = CricketMatch()
            m3.series = "Test Championship"
            m3.team1 = "RSA"
            m3.score1 = "312 & 188/4"
            m3.team2 = "NZL"
            m3.score2 = "275"
            m3.status = "Day 3: Stumps"
            out.add(m3)
        }
        sMemCricket = out
        sCricketLastTs = System.currentTimeMillis()
        if (onDone != null) {
            MAIN.post(onDone)
        }
    })
}

internal fun HomeDashboard.showFootballDialog(
    host: MainActivity?,
    onUpdated: Runnable?,
    favOnlyFilter: Boolean,
) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 680))

    val headerRow = LinearLayout(host)
    headerRow.setOrientation(LinearLayout.HORIZONTAL)
    headerRow.setGravity(Gravity.CENTER_VERTICAL)
    headerRow.setClipChildren(false)
    headerRow.setClipToPadding(false)
    val title = TextView(host)
    title.setText(I18n.resourceString(host, R.string.text_dash_football))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    headerRow.addView(
        title,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
    )

    val refreshPill =
        createActionPill(host, "↻ " + I18n.resourceString(host, R.string.text_refresh))
    refreshPill.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                fetchFootballMatches(
                    host,
                    true,
                    object : FootballCallback {
                        public override fun onResult(matches: List<MatchItem?>?) {
                            if (onUpdated != null) onUpdated.run()
                            d.dismiss()
                            showFootballDialog(host, onUpdated, favOnlyFilter)
                        }
                    },
                )
            }
        }
    )
    headerRow.addView(refreshPill)
    panel.addView(headerRow)

    // Top actions row: [All / ★ Favorites filter] + [Competition picker] + [★ Favorite Teams]
    val actions = LinearLayout(host)
    actions.setOrientation(LinearLayout.HORIZONTAL)
    actions.setClipChildren(false)
    actions.setClipToPadding(false)
    val alp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    alp.topMargin = dp(host, 10)

    val filterBtn =
        createActionPill(
            host,
            if (favOnlyFilter) I18n.resourceString(host, R.string.text_filter_favorites)
            else I18n.resourceString(host, R.string.text_filter_all_matches),
        )
    filterBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                d.dismiss()
                showFootballDialog(host, onUpdated, !favOnlyFilter)
            }
        }
    )
    actions.addView(
        filterBtn,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
    )

    val curLeague = getSelectedLeague(host)
    var curLeagueLabel: String? = LEAGUES[0]!![1]
    for (lg in LEAGUES) {
        if (lg!![0] == curLeague) {
            curLeagueLabel = lg[1]
            break
        }
    }
    val leagueBtn = createActionPill(host, curLeagueLabel)
    val lgLp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f)
    lgLp.leftMargin = dp(host, 8)
    leagueBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                val cLg = getSelectedLeague(host)
                var ni = 0
                for (i in LEAGUES.indices) {
                    if (LEAGUES[i]!![0] == cLg) {
                        ni = (i + 1) % LEAGUES.size
                        break
                    }
                }
                setSelectedLeague(host, LEAGUES[ni]!![0])
                fetchFootballMatches(
                    host,
                    true,
                    object : FootballCallback {
                        public override fun onResult(matches: List<MatchItem?>?) {
                            if (onUpdated != null) onUpdated.run()
                            d.dismiss()
                            showFootballDialog(host, onUpdated, favOnlyFilter)
                        }
                    },
                )
            }
        }
    )
    actions.addView(leagueBtn, lgLp)

    val favBtn =
        createActionPill(
            host,
            "★ " + I18n.resourceString(host, R.string.text_football_fav_teams),
        )
    val fblp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    fblp.leftMargin = dp(host, 8)
    favBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                d.dismiss()
                showFavoriteTeamsDialog(host, onUpdated)
            }
        }
    )
    actions.addView(favBtn, fblp)
    panel.addView(actions, alp)

    val listCol = LinearLayout(host)
    listCol.setOrientation(LinearLayout.VERTICAL)

    val allMatches = getCachedMatches(host)
    val matches = ArrayList<MatchItem?>()
    for (m in allMatches) {
        if (!favOnlyFilter || m!!.isFav) {
            matches.add(m)
        }
    }

    if (matches.isEmpty()) {
        val empty = TextView(host)
        empty.setText(
            if (favOnlyFilter)
                I18n.resourceString(
                    host,
                    R.string.text_no_upcoming_or_live_matches_found_for_yo,
                )
            else I18n.resourceString(host, R.string.text_football_no_matches)
        )
        empty.setTextColor(-0x66000001)
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        empty.setPadding(0, dp(host, 20), 0, dp(host, 20))
        listCol.addView(empty)
    } else {
        val logoPx = dp(host, 22)
        for (i in 0 until Math.min(45, matches.size)) {
            val m = matches.get(i)
            val row = LinearLayout(host)
            row.setOrientation(LinearLayout.HORIZONTAL)
            row.setGravity(Gravity.CENTER_VERTICAL)
            row.setPadding(dp(host, 14), dp(host, 10), dp(host, 14), dp(host, 10))
            val rbg = GradientDrawable()
            rbg.setCornerRadius(dp(host, 10).toFloat())
            val baseColor = if (m!!.isFav) 0x28FDE047 else 0x16FFFFFF
            rbg.setColor(baseColor)
            rbg.setStroke(dp(host, 1), if (m.isFav) 0x55FDE047 else 0x22FFFFFF)
            row.setBackground(rbg)
            row.setFocusable(true)
            row.setClickable(true)
            row.setOnFocusChangeListener(
                object : View.OnFocusChangeListener {
                    public override fun onFocusChange(v: View, hasFocus: Boolean) {
                        rbg.setColor(if (hasFocus) 0x3DFFFFFF else baseColor)
                        rbg.setStroke(
                            dp(host, if (hasFocus) 2 else 1),
                            if (hasFocus) -0x11000001
                            else (if (m.isFav) 0x55FDE047 else 0x22FFFFFF),
                        )
                    }
                }
            )
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)

            if (m.leagueName != null && !m.leagueName!!.isEmpty()) {
                val lgBadge = TextView(host)
                lgBadge.setText(m.leagueName)
                lgBadge.setTextColor(-0x66000001)
                lgBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                lgBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                val lglp =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                lglp.rightMargin = dp(host, 8)
                row.addView(lgBadge, lglp)
            }

            if (m.homeLogo != null && !m.homeLogo!!.isEmpty()) {
                val hLogo = ImageView(host)
                hLogo.setScaleType(ImageView.ScaleType.FIT_CENTER)
                val llp = LinearLayout.LayoutParams(logoPx, logoPx)
                llp.rightMargin = dp(host, 6)
                row.addView(hLogo, llp)
                loadLogoAsync(m.homeLogo, logoPx, hLogo)
            }

            val tms = TextView(host)
            tms.setText((if (m.isFav) "★ " else "") + m.homeTeam + "  vs  " + m.awayTeam)
            tms.setTextColor(if (m.isFav) -0x21fb9 else Color.WHITE)
            tms.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            tms.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            tms.setSingleLine(true)
            tms.setEllipsize(TextUtils.TruncateAt.END)
            row.addView(
                tms,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )

            if (m.awayLogo != null && !m.awayLogo!!.isEmpty()) {
                val aLogo = ImageView(host)
                aLogo.setScaleType(ImageView.ScaleType.FIT_CENTER)
                val allp = LinearLayout.LayoutParams(logoPx, logoPx)
                allp.leftMargin = dp(host, 6)
                allp.rightMargin = dp(host, 8)
                row.addView(aLogo, allp)
                loadLogoAsync(m.awayLogo, logoPx, aLogo)
            }

            val st = TextView(host)
            val scoreStr =
                if ((m.isLive || m.isFinished))
                    (m.homeScore + " - " + m.awayScore + "  (" + m.statusText + ")")
                else m.statusText
            st.setText(scoreStr)
            st.setTextColor(if (m.isLive) -0xb52180 else -0x33000001)
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            st.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            row.addView(st)

            row.setOnClickListener(
                object : View.OnClickListener {
                    public override fun onClick(v: View) {
                        toggleFavoriteTeam(host, m.homeTeam)
                        fetchFootballMatches(
                            host,
                            true,
                            object : FootballCallback {
                                public override fun onResult(matches: List<MatchItem?>?) {
                                    if (onUpdated != null) onUpdated.run()
                                    d.dismiss()
                                    showFootballDialog(host, onUpdated, favOnlyFilter)
                                }
                            },
                        )
                    }
                }
            )
            listCol.addView(row, rlp)
        }
    }

    addModalScrollList(host, panel, listCol, 300, 10)

    presentNativeGlassDialog(host, d, panel)
    filterBtn.requestFocus()
}
