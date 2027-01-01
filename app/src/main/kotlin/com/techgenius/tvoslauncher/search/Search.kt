package com.techgenius.tvoslauncher.search

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.defaultCountryForUiLang
import com.techgenius.tvoslauncher.dashboard.getEffectiveReleasesCountries
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.home.prepareForAppLaunch
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.NuvioCloud
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.ui.I18n
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.HashMap
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Search data: titles from JustWatch (every service in India, with each service's link) and
 * Stremio's Cinemeta catalogue, plus the generic matching of a streaming service to the app that
 * plays it. Nothing here touches views; network calls block and run off the UI thread.
 */
object Search {

    val K_TITLES = "search_titles"
    val K_RECENT = "search_recent"
    val K_APP = "search_app_"
    val JW_IMG = "https://images.justwatch.com"
    val MAX_TITLES = 20
    val MAX_RECENT = 8

    // ------------------------------------------------------------------ titles

    val JW_SEARCH: String? =
        ("query S(\$q: String!, \$first: Int!, \$country: Country!, \$lang: Language!) {" +
            " popularTitles(country: \$country, first: \$first, filter: {searchQuery: \$q}) { edges { node { objectType" +
            " content(country: \$country, language: \$lang) { title originalReleaseYear shortDescription" +
            " posterUrl(profile: S332, format: JPG) backdrops(profile: S1440, format: JPG) { backdropUrl }" +
            " genres { translation(language: \$lang) } externalIds { imdbId } scoring { imdbScore } }" +
            " offers(country: \$country, platform: WEB) { monetizationType standardWebURL deeplinkURL(platform: ANDROID_TV)" +
            " package { clearName technicalName icon(profile: S100, format: PNG) } } } } } }")

    /** Offer.icon prefix for an installed app's own launcher icon instead of a logo URL. */
    val APP_ICON = "app:"

    /**
     * Service -> "app|app to get", for the life of one search screen (apps may be installed in
     * between).
     */
    val RESOLVED: MutableMap<String?, String?> =
        java.util.Collections.synchronizedMap<String?, String?>(HashMap<String?, String?>())

    // ------------------------------------------------------------------ http

    /** The connection in flight, so a newer search can cut it off at once. */
    @Volatile var current: HttpURLConnection? = null

    private val PREFS_SEARCH_APPS = "search_apps_prefs"

    private val KNOWN_SEARCH_APPS =
        arrayOf<Array<String?>?>(
            arrayOf<String?>(
                "com.google.android.youtube.tv",
                "YouTube",
                "https://www.youtube.com/results?search_query=",
            ),
            arrayOf<String?>(
                "com.google.android.youtube",
                "YouTube",
                "https://www.youtube.com/results?search_query=",
            ),
            arrayOf<String?>(
                "org.smarttube.stable",
                "SmartTube",
                "https://www.youtube.com/results?search_query=",
            ),
            arrayOf<String?>(
                "com.liskovsoft.smarttubetv.beta",
                "SmartTube",
                "https://www.youtube.com/results?search_query=",
            ),
            arrayOf<String?>(
                "com.teamsmart.videomanager.tv",
                "SmartTube",
                "https://www.youtube.com/results?search_query=",
            ),
            arrayOf<String?>("com.netflix.ninja", "Netflix", "https://www.netflix.com/search?q="),
            arrayOf<String?>(
                "com.netflix.mediaclient",
                "Netflix",
                "https://www.netflix.com/search?q=",
            ),
            arrayOf<String?>("com.spotify.tv.android", "Spotify", "spotify:search:"),
            arrayOf<String?>("com.spotify.music", "Spotify", "spotify:search:"),
            arrayOf<String?>("com.amazon.amazonvideo.livingroom", "Prime Video", ""),
            arrayOf<String?>("com.amazon.avod.thirdpartyclient", "Prime Video", ""),
            arrayOf<String?>("com.disney.disneyplus", "Disney+", ""),
            arrayOf<String?>("in.startv.hotstar", "Disney+", ""),
            arrayOf<String?>("tv.twitch.android.app", "Twitch", "twitch://search?query="),
            arrayOf<String?>("tv.twitch.android.viewer", "Twitch", "twitch://search?query="),
            arrayOf<String?>("com.stremio.one", "Stremio", "stremio:///search?search="),
            arrayOf<String?>("com.stremio.tv", "Stremio", "stremio:///search?search="),
            arrayOf<String?>("com.android.vending", "Google Play", "market://search?q="),
        )

    /** One way to watch a title: a service, how it is offered, and its links. */
    class Offer {
        var service: String? = ""
        var tech: String? = ""
        var monetization: String? = ""
        var web: String? = ""
        var deeplink: String? = ""
        var icon: String? = ""
        /** The app that plays it ("" when none is installed) and the app to get otherwise. */
        var pkg: String? = ""
        var getPkg: String? = ""

        fun installed(): Boolean {
            return !pkg!!.isEmpty()
        }

        /** Subscription first, then free, rent and buy (lower is better). */
        fun rank(): Int {
            when (monetization) {
                "FLATRATE" -> return 0
                "FREE" -> return 1
                "ADS" -> return 2
                "RENT" -> return 3
                "BUY" -> return 4
                else -> return 5
            }
        }

        fun label(context: Context?): String? {
            val resourceId: Int
            when (monetization) {
                "FLATRATE" -> resourceId = R.string.search_offer_subscription
                "FREE" -> resourceId = R.string.search_offer_free
                "ADS" -> resourceId = R.string.search_offer_free_with_ads
                "RENT" -> resourceId = R.string.search_offer_rent
                "BUY" -> resourceId = R.string.search_offer_buy
                "STREMIO" -> resourceId = R.string.search_offer_addons
                else -> return ""
            }
            return I18n.resourceString(context, resourceId)
        }
    }

    class Title {
        var title: String? = ""
        var type: String? = "movie"
        var year: String? = ""
        var overview: String? = ""
        var genres: String? = ""
        var poster: String? = ""
        var backdrop: String? = ""
        var imdb: String? = ""
        var rating: Double = 0.toDouble()
        /** One offer per app, best first (installed apps, then subscription before rent/buy). */
        var offers: MutableList<Offer?> = ArrayList<Offer?>()
    }

    fun prefs(c: Context?): SharedPreferences? {
        return Suggestions.prefs(c!!)
    }

    fun titlesEnabled(c: Context?): Boolean {
        return prefs(c)!!.getBoolean(K_TITLES, true)
    }

    // ------------------------------------------------------------------ recent searches

    /** This profile's recent searches, newest first. */
    fun recent(c: Context?): MutableList<String?> {
        val out = ArrayList<String?>()
        try {
            val a = JSONArray(Profiles.homePrefs(c!!)!!.getString(K_RECENT, "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (ignored: Exception) {}

        return out
    }

    fun remember(c: Context?, q: String?) {
        var q = q
        q = q!!.trim({ it <= ' ' })
        if (q.length < 2) return
        val r = recent(c)
        for (i in r.indices.reversed()) if (r.get(i)!!.equals(q, ignoreCase = true)) r.removeAt(i)
        r.add(0, q)
        val a = JSONArray()
        for (i in 0 until Math.min(MAX_RECENT, r.size)) a.put(r.get(i))
        Profiles.homePrefs(c!!)!!.edit()!!.putString(K_RECENT, a.toString())!!.apply()
    }

    fun clearRecent(c: Context?) {
        Profiles.homePrefs(c!!)!!.edit()!!.remove(K_RECENT)!!.apply()
    }

    // ------------------------------------------------------------------ text matching

    /** Lower case, letters and digits only (so "Sony LIV" == "sonyliv"). */
    fun norm(s: String): String {
        val b = StringBuilder()
        for (ch in s.lowercase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(ch))
            b.append(ch)
        return b.toString()
    }

    /**
     * How well a name matches what was typed: 0 starts with it, 1 a word starts with it, 2 contains
     * it, 3 a keyword starts with it; -1 no match.
     */
    fun score(name: String, keywords: String?, q: String): Int {
        val n = name.lowercase(Locale.ROOT)
        val query = q.lowercase(Locale.ROOT).trim({ it <= ' ' })
        if (query.isEmpty()) return -1
        if (n.startsWith(query) || norm(n).startsWith(norm(query))) return 0
        for (w in
            n.split(("[^\\p{L}\\p{N}]+").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) if (!w.isEmpty() && w.startsWith(query)) return 1
        if (norm(n).contains(norm(query)) && norm(query).length >= 2) return 2
        if (keywords != null)
            for (k in
                keywords.split((" ").toRegex()).dropLastWhile({ it.isEmpty() }).toTypedArray()) if (
                k.startsWith(query)
            )
                return 3
        return -1
    }

    /**
     * Titles matching q on installed streaming apps in the active region (JustWatch), best match
     * first.
     */
    @Throws(Exception::class)
    fun titles(c: Context?, q: String?, apps: Apps?): List<Title?> {
        val countries = HomeDashboard.getEffectiveReleasesCountries(c)
        var country: String? =
            if ((countries != null && !countries.isEmpty())) countries.get(0)
            else HomeDashboard.defaultCountryForUiLang(c)
        if (country == null || country.trim({ it <= ' ' }).isEmpty()) country = "US"
        country = country.trim({ it <= ' ' }).uppercase(Locale.US)
        if ("AZ" == country) country = "TR"

        var lang = I18n.getLang(c)
        if ("az" == lang) lang = "tr"
        if (lang != null && lang.contains("-")) lang = lang.substring(0, lang.indexOf('-'))
        if (lang == null || lang.length != 2) lang = "en"

        val vars =
            JSONObject()
                .put("q", q)
                .put("first", MAX_TITLES)
                .put("country", country)
                .put("lang", lang)
        val res =
            post(
                "https://apis.justwatch.com/graphql",
                JSONObject().put("query", JW_SEARCH).put("variables", vars).toString(),
            )
        val edges = res.getJSONObject("data").getJSONObject("popularTitles").getJSONArray("edges")
        val out = ArrayList<Title?>()
        for (i in 0 until edges.length()) {
            val n = edges.getJSONObject(i)!!.getJSONObject("node")
            val ct = n.optJSONObject("content")
            if (ct == null) continue
            val t = Title()
            t.title = ct.optString("title")
            t.type = if ("SHOW" == n.optString("objectType")) "tv" else "movie"
            val y = ct.optInt("originalReleaseYear")
            t.year = if (y > 0) (y).toString() else ""
            t.overview = clean(ct.optString("shortDescription"))
            val poster = clean(ct.optString("posterUrl"))
            if (!poster.isEmpty()) t.poster = JW_IMG + poster
            val bd = ct.optJSONArray("backdrops")
            if (bd != null && bd.length() > 0)
                t.backdrop = JW_IMG + bd.getJSONObject(0)!!.optString("backdropUrl")
            val g = ct.optJSONArray("genres")
            val gn = ArrayList<String?>()
            run({
                var j = 0
                while (g != null && j < g.length() && gn.size < 2) {
                    gn.add(g.getJSONObject(j)!!.optString("translation"))
                    j++
                }
            })
            t.genres = android.text.TextUtils.join(", ", gn)
            val ids = ct.optJSONObject("externalIds")
            if (ids != null) t.imdb = clean(ids.optString("imdbId"))
            val sc = ct.optJSONObject("scoring")
            if (sc != null) t.rating = sc.optDouble("imdbScore", 0.0)
            if (java.lang.Double.isNaN(t.rating)) t.rating = 0.0
            val offers = n.optJSONArray("offers")
            val raw = ArrayList<Offer?>()
            var j = 0
            while (offers != null && j < offers.length()) {
                val o = offers.getJSONObject(j)
                val p = o!!.optJSONObject("package")
                if (p == null) {
                    j++
                    continue
                }
                val of = Offer()
                of.service = tidyService(p.optString("clearName"))
                of.tech = p.optString("technicalName")
                of.monetization = o.optString("monetizationType")
                of.web = clean(o.optString("standardWebURL"))
                of.deeplink = clean(o.optString("deeplinkURL"))
                val icon = clean(p.optString("icon"))
                of.icon = if (icon.isEmpty()) "" else JW_IMG + icon
                raw.add(of)
                j++
            }
            t.offers = group(c, raw, apps)
            if (!t.imdb!!.isEmpty()) addStremio(c, t)
            if (!t.offers.isEmpty()) out.add(t)
        }
        return out
    }

    /**
     * Stremio's catalogue search (Cinemeta), for titles JustWatch doesn't list. Only used when
     * Stremio or Nuvio is installed, since those are the only apps that can open them.
     */
    @Throws(Exception::class)
    fun stremio(c: Context?, q: String?): List<Title?> {
        val out = ArrayList<Title?>()
        val enc = URLEncoder.encode(q, "UTF-8")!!.replace("+", "%20")
        for (kind in arrayOf<String?>("movie", "series")) {
            val res =
                get("https://v3-cinemeta.strem.io/catalog/" + kind + "/top/search=" + enc + ".json")
            val metas = res.optJSONArray("metas")
            var i = 0
            while (metas != null && i < metas.length() && i < 10) {
                val m = metas.getJSONObject(i)
                val id = m!!.optString("id")
                if (!id.startsWith("tt")) {
                    i++
                    continue
                }
                val t = Title()
                t.title = m.optString("name")
                t.type = if (kind == "series") "tv" else "movie"
                val yr = m.optString("releaseInfo", m.optString("year"))
                t.year = if (yr.length >= 4) yr.substring(0, 4) else ""
                t.overview = m.optString("description")
                t.poster = m.optString("poster")
                t.backdrop = m.optString("background")
                t.imdb = id
                t.rating = m.optDouble("imdbRating", 0.0)
                if (java.lang.Double.isNaN(t.rating)) t.rating = 0.0
                val g = m.optJSONArray("genres")
                val gn = ArrayList<String?>()
                var j = 0
                while (g != null && j < g.length() && gn.size < 2) {
                    gn.add(g.optString(j))
                    j++
                }
                t.genres = android.text.TextUtils.join(", ", gn)
                addStremio(c, t)
                out.add(t)
                i++
            }
        }
        return out
    }

    fun hasStremioApp(c: Context?): Boolean {
        return Suggestions.installed(c!!, Suggestions.STREMIO.pkg) ||
            NuvioCloud.installedApp(c) != null
    }

    /**
     * "Open in Stremio" / "Open in Nuvio" / "Open in Nuvio Legacy" by IMDb id, after the services:
     * one per installed app.
     */
    fun addStremio(c: Context?, t: Title?) {
        for (p in Suggestions.stremioApps(c)) {
            val o = Offer()
            o.service = p!!.name
            o.icon = APP_ICON + p.pkg!!
            o.tech = "stremio"
            o.monetization = "STREMIO"
            o.pkg = p.pkg
            t!!.offers.add(o)
        }
    }

    fun tidyService(s: String): String {
        return s.replace(" Free with Ads", "")
            .replace(" with Ads", "")
            .replace(" Amazon Channel", "")
            .trim({ it <= ' ' })
    }

    fun clean(s: String?): String {
        return if (s == null || s == "null") "" else s
    }

    // ------------------------------------------------------------------ services -> apps

    /** The installed launcher apps, by normalised label, and the browsers to ignore as handlers. */
    class Apps {
        val byLabel: MutableMap<String?, String?> = LinkedHashMap<String?, String?>()
        val browsers: MutableSet<String?> = HashSet<String?>()
    }

    fun apps(c: Context?, all: Map<String?, MainActivity.AppEntry?>): Apps {
        RESOLVED.clear()
        val a = Apps()
        for (e in all.values) {
            if (e!!.pkg != null && e.launch != null && !e.key!!.startsWith("special:"))
                a.byLabel.put(norm(e.label!!), e.pkg)
        }
        // Whatever opens an ordinary website is a browser (or the TV's "no browser" stub), not the
        // service's app.
        val pm = c!!.getPackageManager()
        for (r in
            pm!!.queryIntentActivities(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.example.com/")),
                0,
            )) {
            a.browsers.add(r!!.activityInfo!!.packageName)
        }
        return a
    }

    /**
     * One offer per app, best first. Each offer's app is found generically, without a list of
     * services: the app named in JustWatch's Android TV link, an installed app that opens the
     * service's website, the app remembered from last time, or an installed app with the same name.
     */
    fun group(c: Context?, raw: List<Offer?>, apps: Apps?): MutableList<Offer?> {
        val best = LinkedHashMap<String?, Offer?>()
        for (o in raw) {
            resolve(c, o!!, apps)
            if (!o.installed()) continue
            val key =
                if (!o.pkg!!.isEmpty()) o.pkg
                else if (!o.getPkg!!.isEmpty()) o.getPkg else norm(o.service!!)
            val cur = best.get(key)
            if (cur == null || o.rank() < cur.rank()) best.put(key, o)
        }
        val out = ArrayList<Offer?>(best.values)
        java.util.Collections.sort<Offer?>(
            out,
            { x, y ->
                if (x!!.installed() != y!!.installed()) (if (x.installed()) -1 else 1)
                else Integer.compare(x.rank(), y.rank())
            },
        )
        return out
    }

    fun resolve(c: Context?, o: Offer, apps: Apps?) {
        val memo = RESOLVED.get(o.tech)
        if (memo != null) {
            val p = memo.split(("\\|").toRegex()).toTypedArray()
            o.pkg = p[0]
            o.getPkg = p[1]
            return
        }
        val pm = c!!.getPackageManager()
        var named: String? = ""
        if (!o.deeplink!!.isEmpty()) {
            try {
                val i = Intent.parseUri(o.deeplink, Intent.URI_INTENT_SCHEME)
                if (i!!.getPackage() != null) named = i.getPackage()
                if (named!!.isEmpty()) {
                    val r = pm!!.resolveActivity(i, 0)
                    if (r != null && !apps!!.browsers.contains(r.activityInfo!!.packageName))
                        named = r.activityInfo!!.packageName
                }
            } catch (ignored: Exception) {}
        }
        if (!named!!.isEmpty() && Suggestions.installed(c, named)) o.pkg = named
        if (o.pkg!!.isEmpty() && !o.web!!.isEmpty()) {
            val r = pm!!.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.web)), 0)
            if (
                (r != null &&
                    !apps!!.browsers.contains(r.activityInfo!!.packageName) &&
                    "android" != r.activityInfo!!.packageName)
            )
                o.pkg = r.activityInfo!!.packageName
        }
        if (o.pkg!!.isEmpty()) {
            val saved = prefs(c)!!.getString(K_APP + o.tech!!, "")
            if (!saved!!.isEmpty() && Suggestions.installed(c, saved)) o.pkg = saved
        }
        if (o.pkg!!.isEmpty()) o.pkg = byName(o.service, apps)
        if (o.pkg!!.isEmpty()) {
            // Known services from the recommendations list, by JustWatch's own technical name.
            for (p in Suggestions.PROVIDERS) {
                if (p!!.jwTech == o.tech && Suggestions.installed(c, p.pkg)) o.pkg = p.pkg
            }
        }
        if (!o.pkg!!.isEmpty()) prefs(c)!!.edit()!!.putString(K_APP + o.tech!!, o.pkg)!!.apply()
        o.getPkg = if (o.pkg!!.isEmpty()) named else o.pkg
        if (o.getPkg!!.isEmpty()) {
            for (p in Suggestions.PROVIDERS) if (p!!.jwTech == o.tech) o.getPkg = p.pkg
        }
        RESOLVED.put(o.tech, o.pkg + "|" + o.getPkg)
    }

    /**
     * An installed app whose name matches the service's ("Sony Liv" ~ "Sony LIV", "Zee5" ~ "ZEE5").
     */
    fun byName(service: String?, apps: Apps?): String? {
        val s = norm(service!!)
        if (s.length < 3) return ""
        val hit = apps!!.byLabel.get(s)
        if (hit != null) return hit
        for (e in apps.byLabel.entries) {
            val l = e.key
            if (l!!.length >= 3 && (l.startsWith(s) || s.startsWith(l))) return e.value
        }
        return ""
    }

    // ------------------------------------------------------------------ opening

    /**
     * Opens the title in the offer's app as directly as it allows: the title's page on the service
     * (in the app), JustWatch's Android TV link, the app's own search, or the app itself.
     */
    fun open(c: Context?, t: Title?, o: Offer) {
        if (o.monetization == "STREMIO") {
            val it = Suggestions.Item()
            it.type = t!!.type
            it.link = t.imdb
            it.providerId = Suggestions.STREMIO_ID
            Suggestions.openStremio(c, it, Suggestions.stremioAppFor(c, o.pkg)!!)
            return
        }
        val pm = c!!.getPackageManager()
        val tries = ArrayList<Intent?>()
        if (!o.web!!.isEmpty()) tries.add(Suggestions.view(o.web, o.pkg))
        if (!o.deeplink!!.isEmpty()) {
            try {
                val i = Intent.parseUri(o.deeplink, Intent.URI_INTENT_SCHEME)
                i!!.setSelector(null)
                i.setComponent(null)
                i.setPackage(o.pkg)
                tries.add(i)
            } catch (ignored: Exception) {}
        }
        tries.add(
            Intent(Intent.ACTION_SEARCH).setPackage(o.pkg).putExtra(SearchManager.QUERY, t!!.title)
        )
        for (i in tries) {
            if (i!!.resolveActivity(pm) != null && Suggestions.start(c, i)) return
        }
        var launch = pm!!.getLeanbackLaunchIntentForPackage(o.pkg!!)
        if (launch == null) launch = pm.getLaunchIntentForPackage(o.pkg!!)
        if (launch != null) Suggestions.start(c, launch)
    }

    /**
     * The service's app on the Play Store: its exact page when the app is known, else a search for
     * it.
     */
    fun get(c: Context?, o: Offer) {
        val u =
            if (!o.getPkg!!.isEmpty()) Uri.parse("market://details?id=" + o.getPkg!!)
            else Uri.parse("market://search?q=" + Uri.encode(o.service) + "&c=apps")
        if (!Suggestions.start(c!!, Intent(Intent.ACTION_VIEW, u))) {
            Suggestions.start(
                c,
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(
                        ("https://play.google.com/store/search?q=" +
                            Uri.encode(o.service) +
                            "&c=apps")
                    ),
                ),
            )
        }
    }

    fun cancel() {
        val con = current
        if (con != null) con.disconnect()
    }

    @Throws(Exception::class)
    fun post(url: String?, body: String): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(4000)
        con.setReadTimeout(6000)
        con.setRequestMethod("POST")
        con.setDoOutput(true)
        con.setRequestProperty("Content-Type", "application/json")
        current = con
        try {
            con.getOutputStream()!!.write(body.toByteArray(StandardCharsets.UTF_8))
            if (con.getResponseCode() != 200)
                throw IllegalStateException("HTTP " + con.getResponseCode())
            return JSONObject(
                String(Suggestions.readAll(con.getInputStream()), StandardCharsets.UTF_8!!)
            )
        } finally {
            con.disconnect()
        }
    }

    @Throws(Exception::class)
    fun get(url: String?): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(4000)
        con.setReadTimeout(6000)
        try {
            if (con.getResponseCode() != 200)
                throw IllegalStateException("HTTP " + con.getResponseCode())
            return JSONObject(
                String(Suggestions.readAll(con.getInputStream()), StandardCharsets.UTF_8!!)
            )
        } finally {
            con.disconnect()
        }
    }

    // ------------------------------------------------------------------ in-app search & providers

    class AppSearchEntry {
        var pkg: String? = ""
        var label: String? = ""
        var deepLinkPrefix: String? = ""
        var hasApi: Boolean = false
        var enabled = true
    }

    class AppSearchTarget {
        var pkg: String? = ""
        var label: String? = ""
        var deepLinkUrl: String? = ""
        var query: String? = ""
    }

    class InAppResult {
        var pkg: String? = ""
        var appName: String? = ""
        var title: String? = ""
        var subtitle: String? = ""
        var art: String? = ""
        var intentAction: String? = ""
        var intentData: String? = ""
        var intentExtra: String? = ""
        var landscape: Boolean = false
    }

    private fun searchAppsPrefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS_SEARCH_APPS, Context.MODE_PRIVATE)
    }

    fun isDefaultExcludedSearchApp(pkg: String?): Boolean {
        if (pkg == null || pkg.isEmpty()) return true
        val p = pkg.lowercase(Locale.ROOT)
        // Google Play Store, MX Player / Pro, Calendar apps, App Manager / activity interceptors,
        // file managers, browsers, and utility apps that shouldn't pollute TV media search by
        // default.
        return (p == "com.android.vending" ||
            p.startsWith("com.mxtech.videoplayer") ||
            p.contains("calendar") ||
            p.contains("appmanager") ||
            p.contains("interceptor") ||
            p.contains("packageinstaller") ||
            p.contains("activitylauncher") ||
            p.contains("shortcutmaker") ||
            p.startsWith("de.szalkowski") ||
            p.startsWith("eu.darken.sdmaid") ||
            p.startsWith("com.mixplorer") ||
            p.startsWith("com.estrongs") ||
            p.startsWith("com.alphainventor.filemanager") ||
            p.startsWith("com.lonelycatgames.xplore") ||
            p.startsWith("pl.solidexplorer") ||
            p.startsWith("com.cxinventor.file") ||
            p.startsWith("com.android.documentsui") ||
            p.startsWith("com.google.android.documentsui") ||
            p == "nextapp.fx" ||
            p == "com.android.contacts" ||
            p == "com.google.android.contacts" ||
            p == "com.android.deskclock" ||
            p == "com.google.android.deskclock" ||
            p.contains("calculator") ||
            p == "com.android.chrome" ||
            p.startsWith("org.mozilla.firefox") ||
            p.startsWith("com.opera.") ||
            p.startsWith("com.brave.") ||
            p.contains("tvwebbrowser") ||
            p.contains("browser") ||
            p.contains("downloader"))
    }

    fun isSearchAppEnabled(c: Context?, pkg: String?): Boolean {
        if (c == null || pkg == null || pkg.isEmpty()) return false
        val sp = searchAppsPrefs(c)
        val key = "enabled_" + pkg
        if (sp!!.contains(key)) {
            return sp.getBoolean(key, true)
        }
        return !isDefaultExcludedSearchApp(pkg)
    }

    fun setSearchAppEnabled(c: Context?, pkg: String?, enabled: Boolean) {
        if (c == null || pkg == null || pkg.isEmpty()) return
        searchAppsPrefs(c)!!.edit()!!.putBoolean("enabled_" + pkg, enabled)!!.apply()
    }

    fun resetSearchAppPreferences(c: Context?) {
        if (c == null) return
        searchAppsPrefs(c)!!.edit()!!.clear()!!.apply()
    }

    fun isYouTubePackage(pkg: String?): Boolean {
        if (pkg == null) return false
        return (pkg == "com.google.android.youtube.tv" ||
            pkg == "com.google.android.youtube" ||
            pkg == "org.smarttube.stable" ||
            pkg == "com.liskovsoft.smarttubetv.beta" ||
            pkg == "com.teamsmart.videomanager.tv")
    }

    /**
     * Returns ALL installed apps that expose search (known apps, SearchManager providers,
     * ACTION_SEARCH activities).
     */
    fun discoverAllSearchableApps(c: Context?): List<AppSearchEntry?> {
        val out = ArrayList<AppSearchEntry?>()
        if (c == null) return out
        val pm = c.getPackageManager()
        val seenPkgs = HashSet<String?>()
        val providerPkgs = HashSet<String?>()
        val myPkg = c.getPackageName()

        try {
            val sm = c.getSystemService(Context.SEARCH_SERVICE) as SearchManager?
            if (sm != null) {
                val searchables = sm.getSearchablesInGlobalSearch()
                if (searchables != null) {
                    for (si in searchables) {
                        if (si == null || si.getSearchActivity() == null) continue
                        val auth = si.getSuggestAuthority()
                        val pkg = si.getSearchActivity()!!.getPackageName()
                        if (pkg != null && !pkg.isEmpty() && auth != null && !auth.isEmpty()) {
                            providerPkgs.add(pkg)
                        }
                    }
                }
            }
        } catch (ignored: Throwable) {}

        for (row in KNOWN_SEARCH_APPS) {
            val pkg = row!![0]
            if (seenPkgs.contains(pkg) || !Suggestions.installed(c, pkg)) continue
            seenPkgs.add(pkg)
            val e = AppSearchEntry()
            e.pkg = pkg
            e.label = resolveAppLabel(pm, pkg, row[1])
            e.deepLinkPrefix = row[2]
            e.hasApi = isYouTubePackage(pkg) || providerPkgs.contains(pkg)
            e.enabled = isSearchAppEnabled(c, pkg)
            out.add(e)
        }

        // Also include apps that register a global SearchManager provider even if not in
        // KNOWN_SEARCH_APPS
        for (pkg in providerPkgs) {
            if (
                (seenPkgs.contains(pkg) ||
                    pkg == myPkg ||
                    pkg!!.startsWith("com.android.cts") ||
                    pkg == "com.google.android.gms" ||
                    pkg == "com.google.android.katniss" ||
                    pkg == "com.android.settings" ||
                    pkg.startsWith("com.android.providers"))
            ) {
                continue
            }
            seenPkgs.add(pkg)
            val e = AppSearchEntry()
            e.pkg = pkg
            e.label = resolveAppLabel(pm, pkg, pkg)
            e.deepLinkPrefix = ""
            e.hasApi = true
            e.enabled = isSearchAppEnabled(c, pkg)
            out.add(e)
        }

        try {
            val list = pm!!.queryIntentActivities(Intent(Intent.ACTION_SEARCH), 0)
            if (list != null) {
                for (ri in list) {
                    if (ri!!.activityInfo == null || ri.activityInfo!!.packageName == null) continue
                    val pkg = ri.activityInfo!!.packageName
                    if (
                        (seenPkgs.contains(pkg) ||
                            pkg == myPkg ||
                            pkg!!.startsWith("com.android.cts") ||
                            pkg == "com.google.android.gms" ||
                            pkg == "com.google.android.katniss" ||
                            pkg == "com.android.settings" ||
                            pkg.startsWith("com.android.providers"))
                    ) {
                        continue
                    }
                    if (
                        (pm.getLeanbackLaunchIntentForPackage(pkg) == null &&
                            pm.getLaunchIntentForPackage(pkg) == null)
                    ) {
                        continue
                    }
                    seenPkgs.add(pkg)
                    val e = AppSearchEntry()
                    e.pkg = pkg
                    val lbl = ri.loadLabel(pm)
                    e.label =
                        if ((lbl != null && lbl.length > 0)) lbl.toString()
                        else resolveAppLabel(pm, pkg, pkg)
                    e.deepLinkPrefix = ""
                    e.hasApi = isYouTubePackage(pkg) || providerPkgs.contains(pkg)
                    e.enabled = isSearchAppEnabled(c, pkg)
                    out.add(e)
                }
            }
        } catch (ignored: Throwable) {}

        return out
    }

    /**
     * Returns only enabled searchable apps (respecting user toggles & smart default exclusions).
     */
    fun discoverSearchableApps(c: Context?): List<AppSearchEntry?> {
        val all = discoverAllSearchableApps(c)
        val out = ArrayList<AppSearchEntry?>()
        for (e in all) {
            if (e!!.enabled) out.add(e)
        }
        return out
    }

    fun appSearchTargets(entries: List<AppSearchEntry?>?, q: String?): List<AppSearchTarget?> {
        val out = ArrayList<AppSearchTarget?>()
        if (entries == null || entries.isEmpty() || q == null) return out
        val trimmed = q.trim({ it <= ' ' })
        if (trimmed.isEmpty()) return out

        var enc: String?
        try {
            enc = URLEncoder.encode(trimmed, "UTF-8")!!.replace("+", "%20")
        } catch (e: Exception) {
            enc = trimmed
        }

        for (entry in entries) {
            val t = AppSearchTarget()
            t.pkg = entry!!.pkg
            t.label = entry.label
            t.deepLinkUrl =
                if (entry.deepLinkPrefix!!.isEmpty()) "" else (entry.deepLinkPrefix!! + enc!!)
            t.query = trimmed
            out.add(t)
        }
        return out
    }

    fun appSearchTargets(c: Context?, q: String?): List<AppSearchTarget?> {
        return appSearchTargets(discoverSearchableApps(c), q)
    }

    private fun resolveAppLabel(pm: PackageManager?, pkg: String?, fallback: String?): String? {
        try {
            val l = pm!!.getApplicationLabel(pm.getApplicationInfo(pkg!!, 0))
            if (l != null && l.length > 0) return l.toString()
        } catch (ignored: Throwable) {}

        return fallback
    }

    fun openAppSearch(a: android.app.Activity?, t: AppSearchTarget?): Boolean {
        if (a == null || t == null || t.pkg!!.isEmpty()) return false
        remember(a, t.query)
        if (a is MainActivity) (a as MainActivity).prepareForAppLaunch()
        else if (MainActivity.activeInstance != null)
            MainActivity.activeInstance!!.prepareForAppLaunch()

        if (!t.deepLinkUrl!!.isEmpty()) {
            try {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse(t.deepLinkUrl)).setPackage(t.pkg)
                if (Suggestions.start(a, view)) {
                    a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    return true
                }
            } catch (ignored: Throwable) {}
        }

        try {
            val search =
                Intent(Intent.ACTION_SEARCH)
                    .setPackage(t.pkg)
                    .putExtra(SearchManager.QUERY, t.query)
            if (Suggestions.start(a, search)) {
                a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return true
            }
        } catch (ignored: Throwable) {}

        try {
            val pm = a.getPackageManager()
            var launch = pm!!.getLeanbackLaunchIntentForPackage(t.pkg!!)
            if (launch == null) launch = pm.getLaunchIntentForPackage(t.pkg!!)
            if (launch != null && Suggestions.start(a, launch)) {
                a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return true
            }
        } catch (ignored: Throwable) {}

        return false
    }

    /**
     * Queries live in-app search results for every enabled searchable app that exposes a result
     * API:
     * 1) Direct YouTube / SmartTube search via YouTube's public Innertube API (returns real video
     *    cards).
     * 2) Android SearchManager global search content providers exposed by installed TV apps (Plex,
     *    Kodi, Jellyfin, Spotify, etc.), strictly respecting user per-app toggles.
     */
    fun queryAppSearchProviders(c: Context?, q: String?, maxTotal: Int): List<InAppResult?>? {
        val out = ArrayList<InAppResult?>()
        if (c == null || q == null || q.trim({ it <= ' ' }).isEmpty() || maxTotal <= 0) return out
        val trimmed = q.trim({ it <= ' ' })
        val pm = c.getPackageManager()

        // 1) Direct YouTube / SmartTube in-app results when any enabled YouTube/SmartTube app is
        // installed
        val ytApps = ArrayList<AppSearchEntry?>()
        val ytPkgs =
            arrayOf<String?>(
                "com.google.android.youtube.tv",
                "org.smarttube.stable",
                "com.liskovsoft.smarttubetv.beta",
                "com.teamsmart.videomanager.tv",
                "com.google.android.youtube",
            )
        val seenYtLabels = HashSet<String?>()
        for (pkg in ytPkgs) {
            if (Suggestions.installed(c, pkg) && isSearchAppEnabled(c, pkg)) {
                val lbl =
                    resolveAppLabel(
                        pm,
                        pkg,
                        if (pkg!!.contains("smart")) "SmartTube" else "YouTube",
                    )
                if (seenYtLabels.add(lbl!!.lowercase(Locale.ROOT))) {
                    val e = AppSearchEntry()
                    e.pkg = pkg
                    e.label = lbl
                    ytApps.add(e)
                }
            }
        }
        if (!ytApps.isEmpty()) {
            val ytRaw = fetchYouTubeInnertube(c, trimmed, 10)
            if (!ytRaw!!.isEmpty()) {
                for (app in ytApps) {
                    for (base in ytRaw) {
                        if (out.size >= maxTotal) break
                        val copy = InAppResult()
                        copy.pkg = app!!.pkg
                        copy.appName = app.label
                        copy.title = base!!.title
                        copy.subtitle = base.subtitle
                        copy.art = base.art
                        copy.intentAction = Intent.ACTION_VIEW
                        copy.intentData = base.intentData
                        copy.landscape = true
                        out.add(copy)
                    }
                }
            }
        }

        // 2) Android SearchManager global search content providers (only enabled apps!)
        try {
            val sm = c.getSystemService(Context.SEARCH_SERVICE) as SearchManager?
            if (sm == null) return out
            val searchables = sm.getSearchablesInGlobalSearch()
            if (searchables == null || searchables.isEmpty()) return out

            val myPkg = c.getPackageName()
            val seenKeys = HashSet<String?>()

            for (si in searchables) {
                if (out.size >= maxTotal || si == null) continue
                val auth = si.getSuggestAuthority()
                if (auth == null || auth.isEmpty()) continue
                val pkg =
                    if (si.getSearchActivity() != null) si.getSearchActivity()!!.getPackageName()
                    else ""
                if (
                    (pkg.isEmpty() ||
                        pkg == myPkg ||
                        pkg.startsWith("com.android.cts") ||
                        pkg == "com.google.android.gms" ||
                        pkg == "com.google.android.katniss" ||
                        pkg.startsWith("com.android.providers"))
                ) {
                    continue
                }
                // Respect user's Searchable Apps toggle (excludes Play Store, MX Player, Calendar,
                // App Manager by default)
                if (!isSearchAppEnabled(c, pkg)) continue
                // Avoid duplicating YouTube if Innertube already returned richer YouTube results
                // for this pkg
                if (isYouTubePackage(pkg)) {
                    var alreadyHasYt = false
                    for (existing in out) {
                        if (pkg == existing!!.pkg) {
                            alreadyHasYt = true
                            break
                        }
                    }
                    if (alreadyHasYt) continue
                }
                val appName = resolveAppLabel(pm, pkg, pkg)
                var cur: android.database.Cursor? = null
                try {
                    val b = Uri.Builder().scheme("content")!!.authority(auth)
                    val path = si.getSuggestPath()
                    if (path != null && !path.isEmpty()) {
                        b!!.appendEncodedPath(if (path.startsWith("/")) path.substring(1) else path)
                    }
                    b!!.appendPath(SearchManager.SUGGEST_URI_PATH_QUERY)
                    val sel = si.getSuggestSelection()
                    var selArgs: Array<String?>? = null
                    if (sel == null) {
                        b.appendPath(trimmed)
                    } else {
                        selArgs = arrayOf<String?>(trimmed)
                    }
                    b.appendQueryParameter(SearchManager.SUGGEST_PARAMETER_LIMIT, "10")

                    cur = c.getContentResolver()!!.query(b.build(), null, sel, selArgs, null)
                    if (cur != null) {
                        var count = 0
                        while (cur.moveToNext() && count < 10 && out.size < maxTotal) {
                            val title = colStr(cur, SearchManager.SUGGEST_COLUMN_TEXT_1)
                            if (title.isEmpty()) continue
                            val dedup = pkg + "|" + title.lowercase(Locale.ROOT)
                            if (!seenKeys.add(dedup)) continue

                            val r = InAppResult()
                            r.pkg = pkg
                            r.appName = appName
                            r.title = title
                            r.subtitle = colStr(cur, SearchManager.SUGGEST_COLUMN_TEXT_2)
                            r.art = colStr(cur, SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE)
                            if (r.art!!.isEmpty())
                                r.art = colStr(cur, SearchManager.SUGGEST_COLUMN_ICON_1)
                            r.intentAction = colStr(cur, SearchManager.SUGGEST_COLUMN_INTENT_ACTION)
                            if (r.intentAction!!.isEmpty()) {
                                r.intentAction =
                                    if (si.getSuggestIntentAction() != null)
                                        si.getSuggestIntentAction()
                                    else ""
                            }
                            if (r.intentAction!!.isEmpty()) r.intentAction = Intent.ACTION_VIEW

                            var d: String? = colStr(cur, SearchManager.SUGGEST_COLUMN_INTENT_DATA)
                            if (d!!.isEmpty() && si.getSuggestIntentData() != null)
                                d = si.getSuggestIntentData()
                            val did = colStr(cur, SearchManager.SUGGEST_COLUMN_INTENT_DATA_ID)
                            if (!did.isEmpty()) {
                                r.intentData =
                                    if (d!!.isEmpty()) did
                                    else (if (d.endsWith("/")) d + did else d + "/" + did)
                            } else {
                                r.intentData = d
                            }
                            r.intentExtra =
                                colStr(cur, SearchManager.SUGGEST_COLUMN_INTENT_EXTRA_DATA)
                            r.landscape = isYouTubePackage(pkg)
                            out.add(r)
                            count++
                        }
                    }
                } catch (ignored: Throwable) {} finally {
                    if (cur != null) {
                        try {
                            cur.close()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        } catch (ignored: Throwable) {}

        return out
    }

    /**
     * Public YouTube Innertube search returning real playable video results (title, channel,
     * duration, thumbnail).
     */
    private fun fetchYouTubeInnertube(
        c: Context?,
        query: String?,
        maxItems: Int,
    ): List<InAppResult?>? {
        val out = ArrayList<InAppResult?>()
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            conn = url.openConnection() as HttpURLConnection?
            conn!!.setRequestMethod("POST")
            conn.setConnectTimeout(4500)
            conn.setReadTimeout(5500)
            conn.setDoOutput(true)
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
            )

            val loc = I18n.locale(c)
            val client = JSONObject()
            client.put("clientName", "WEB")
            client.put("clientVersion", "2.20241101.00.00")
            client.put(
                "hl",
                if (loc != null && loc.getLanguage() != null && !loc.getLanguage().isEmpty())
                    loc.getLanguage()
                else "en",
            )
            val ctxObj = JSONObject()
            ctxObj.put("client", client)
            val body = JSONObject()
            body.put("context", ctxObj)
            body.put("query", query)

            val payload = body.toString().toByteArray(StandardCharsets.UTF_8)
            conn.getOutputStream()!!.use({ os -> os.write(payload) })
            if (conn.getResponseCode() != 200) return out
            val sb = StringBuilder()
            java.io
                .BufferedReader(
                    java.io.InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8),
                    8192,
                )
                .use({ br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) sb.append(line)
                })
            val root = JSONObject(sb.toString())
            val sections =
                if (
                    (root.optJSONObject("contents") != null &&
                        root
                            .optJSONObject("contents")!!
                            .optJSONObject("twoColumnSearchResultsRenderer") != null &&
                        root
                            .optJSONObject("contents")!!
                            .optJSONObject("twoColumnSearchResultsRenderer")!!
                            .optJSONObject("primaryContents") != null &&
                        root
                            .optJSONObject("contents")!!
                            .optJSONObject("twoColumnSearchResultsRenderer")!!
                            .optJSONObject("primaryContents")!!
                            .optJSONObject("sectionListRenderer") != null)
                )
                    root
                        .optJSONObject("contents")!!
                        .optJSONObject("twoColumnSearchResultsRenderer")!!
                        .optJSONObject("primaryContents")!!
                        .optJSONObject("sectionListRenderer")!!
                        .optJSONArray("contents")
                else null
            if (sections == null) return out
            val seenIds = HashSet<String?>()
            var i = 0
            while (i < sections.length() && out.size < maxItems) {
                val sec = sections.optJSONObject(i)
                if (sec == null) {
                    i++
                    continue
                }
                val isr = sec.optJSONObject("itemSectionRenderer")
                if (isr == null) {
                    i++
                    continue
                }
                val items = isr.optJSONArray("contents")
                if (items == null) {
                    i++
                    continue
                }
                var j = 0
                while (j < items.length() && out.size < maxItems) {
                    val item = items.optJSONObject(j)
                    if (item == null) {
                        j++
                        continue
                    }
                    val vr = item.optJSONObject("videoRenderer")
                    if (vr == null) {
                        j++
                        continue
                    }
                    val vid = vr.optString("videoId", "")
                    if (vid.isEmpty() || !seenIds.add(vid)) {
                        j++
                        continue
                    }
                    val title = ytText(vr.optJSONObject("title"))
                    if (title.isEmpty()) {
                        j++
                        continue
                    }
                    val owner = ytText(vr.optJSONObject("ownerText"))
                    val dur = ytText(vr.optJSONObject("lengthText"))
                    val views = ytText(vr.optJSONObject("shortViewCountText"))
                    val sub = StringBuilder()
                    if (!owner.isEmpty()) sub.append(owner)
                    if (!dur.isEmpty()) {
                        if (sub.length > 0) sub.append(" · ")
                        sub.append(dur)
                    }
                    if (!views.isEmpty()) {
                        if (sub.length > 0) sub.append(" · ")
                        sub.append(views)
                    }
                    val r = InAppResult()
                    r.title = title
                    r.subtitle = sub.toString()
                    r.art = "https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg"
                    r.intentAction = Intent.ACTION_VIEW
                    r.intentData = "https://www.youtube.com/watch?v=" + vid
                    r.landscape = true
                    out.add(r)
                    j++
                }
                i++
            }
        } catch (ignored: Throwable) {} finally {
            if (conn != null) conn.disconnect()
        }
        return out
    }

    private fun ytText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "")
        if (!simple.isEmpty()) return simple.trim({ it <= ' ' })
        val runs = obj.optJSONArray("runs")
        if (runs != null && runs.length() > 0) {
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                val r = runs.optJSONObject(i)
                if (r != null) sb.append(r.optString("text", ""))
            }
            return sb.toString().trim({ it <= ' ' })
        }
        return ""
    }

    private fun colStr(c: android.database.Cursor?, col: String?): String {
        try {
            val idx = c!!.getColumnIndex(col)
            if (idx >= 0 && !c.isNull(idx)) {
                val s = c.getString(idx)
                return if (s != null) s.trim({ it <= ' ' }) else ""
            }
        } catch (ignored: Throwable) {}

        return ""
    }

    fun openInAppResult(a: android.app.Activity?, r: InAppResult?): Boolean {
        if (a == null || r == null || r.pkg!!.isEmpty()) return false
        if (a is MainActivity) (a as MainActivity).prepareForAppLaunch()
        else if (MainActivity.activeInstance != null)
            MainActivity.activeInstance!!.prepareForAppLaunch()

        try {
            val action = if (r.intentAction!!.isEmpty()) Intent.ACTION_VIEW else r.intentAction
            val intent = Intent(action)
            if (!r.intentData!!.isEmpty()) {
                intent.setData(Uri.parse(r.intentData))
            }
            if (!r.intentExtra!!.isEmpty()) {
                intent.putExtra(SearchManager.EXTRA_DATA_KEY, r.intentExtra)
            }
            intent.setPackage(r.pkg)
            if (Suggestions.start(a, intent)) {
                a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return true
            }
            intent.setPackage(null)
            if (Suggestions.start(a, intent)) {
                a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return true
            }
        } catch (ignored: Throwable) {}

        try {
            val pm = a.getPackageManager()
            var launch = pm!!.getLeanbackLaunchIntentForPackage(r.pkg!!)
            if (launch == null) launch = pm.getLaunchIntentForPackage(r.pkg!!)
            if (launch != null && Suggestions.start(a, launch)) {
                a.overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                return true
            }
        } catch (ignored: Throwable) {}

        return false
    }
}
