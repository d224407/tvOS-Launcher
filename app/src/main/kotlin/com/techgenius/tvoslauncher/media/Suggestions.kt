package com.techgenius.tvoslauncher.media

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.ui.I18n
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.Arrays
import java.util.HashSet
import java.util.LinkedHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Top-shelf suggestions: what's popular in India on the user's streaming services, from TMDB
 * (themoviedb.org). Results and artwork are cached on disk; everything here runs off the UI thread.
 */
object Suggestions {

    val PREFS = "suggestions"
    val K_ENABLED = "enabled"
    val K_TOKEN = "tmdb_token"
    val K_TYPES = "types"
    val K_PROVIDERS = "providers"
    val K_LANGS = "languages"
    val K_ADVANCE = "advance_sec"
    val K_VERSION = "version"
    val K_SOURCE = "source"
    val K_SHELF = "shelf"
    /** What the top shelf shows: recommendations, news, both (alternating) or nothing. */
    val SHELF_RECS = "recs"
    val SHELF_NEWS = "news"
    val SHELF_BOTH = "both"
    val SHELF_NONE = "none"
    /**
     * Recommendation sources: JustWatch needs no key (unofficial API); TMDB needs a token; Stremio
     * is Cinemeta's public top lists, opened in the Stremio or Nuvio app.
     */
    val SRC_JUSTWATCH = "justwatch"
    val SRC_TMDB = "tmdb"
    val SRC_STREMIO = "stremio"
    val MAX_AGE_MS = 2L * 60 * 60 * 1000 // recommendations rotate every 2 hours
    /**
     * POOL titles are fetched per service; PER_SOURCE of them are picked at random each refresh.
     */
    val PER_SOURCE = 3
    val POOL = 20
    val MAX_ITEMS = 10

    val PROVIDERS =
        Arrays.asList<Provider?>(
            Provider(8, "Netflix", "com.netflix.ninja", "nfx", "netflix"),
            Provider(
                119,
                "Prime Video",
                "com.amazon.amazonvideo.livingroom",
                "prv",
                "amazonprimevideo",
            ),
            Provider(2336, "JioHotstar", "in.startv.hotstar", "jhs", "jiohotstar"),
            Provider(350, "Apple TV", "com.apple.atve.androidtv.appletv", "atp", "appletvplus"),
            Provider(232, "ZEE5", "com.graymatrix.did", "zee", "zee5"),
            Provider(237, "SonyLIV", "com.sonyliv", "snl", "sonyliv"),
        )

    /**
     * Apps that open Cinemeta titles by IMDb id. Not streaming services, so they never appear in
     * PROVIDERS; Stremio comes first because it is the one on the Play Store.
     */
    val STREMIO_ID = -1
    val NUVIO_ID = -2
    val STREMIO = Provider(STREMIO_ID, "Stremio", "com.stremio.one", "", "")
    val NUVIO = Provider(NUVIO_ID, "Nuvio", "com.nuvio.tv", "", "")

    /** Original-language filters offered in settings (TMDB ISO 639-1 codes). */
    val LANG_CODES: Array<String?> =
        arrayOf<String?>("hi", "en", "ta", "te", "ml", "kn", "bn", "mr")
    val LANG_NAMES: Array<String?> =
        arrayOf<String?>(
            "Hindi",
            "English",
            "Tamil",
            "Telugu",
            "Malayalam",
            "Kannada",
            "Bengali",
            "Marathi",
        )

    val JW_QUERY: String? =
        ("query P(\$country: Country!, \$language: Language!, \$first: Int!, \$filter: TitleFilter) {" +
            " popularTitles(country: \$country, filter: \$filter, first: \$first, sortBy: POPULAR, sortRandomSeed: 0) {" +
            " edges { node { id objectType content(country: \$country, language: \$language) {" +
            " title originalReleaseYear shortDescription genres { shortName } backdrops { backdropUrl } scoring { imdbScore } }" +
            " offers(country: \$country, platform: WEB) { standardWebURL package { technicalName } } } } } }")

    /**
     * A streaming service available in India: TMDB provider id, display name, Android TV package.
     */
    class Provider(
        val id: Int,
        val name: String?,
        val pkg: String?,
        val jwShort: String?,
        val jwTech: String?,
    )

    class Item {
        var id: Int = 0
        var providerId: Int = 0
        var type: String? = null
        var title: String? = null
        var overview: String? = null
        var backdrop: String? = null
        var logo: String? = null
        var year: String? = null
        var genres: String? = null
        var country: String? = ""
        /**
         * Exact title page on the service (JustWatch), opened directly in the app when it supports
         * it.
         */
        var link: String? = ""
        /** Continue Watching entries: the app that played it, its store key, and progress. */
        var pkg: String? = ""
        var key: String? = ""
        var progress = -1f
        var remainingMin = -1
        var rating: Double = 0.toDouble()
        /** News: when the story was published (ms), for "2 h ago". */
        var published: Long = 0

        @Throws(Exception::class)
        fun toJson(): JSONObject {
            return JSONObject()
                .put("id", id)
                .put("providerId", providerId)
                .put("type", type)
                .put("title", title)
                .put("overview", overview)
                .put("backdrop", backdrop)
                .put("logo", if (logo == null) "" else logo)
                .put("year", year)
                .put("genres", genres)
                .put("rating", rating)
                .put("link", link)
                .put("pub", published)
                .put("country", if (country == null) "" else country)
        }

        fun provider(): Provider? {
            for (p in PROVIDERS) if (p!!.id == providerId) return p
            return null
        }

        /**
         * The app that opens this title: its service, or for Stremio titles whichever player is
         * installed.
         */
        fun provider(c: Context?): Provider? {
            return if (providerId == STREMIO_ID) stremioApp(c) else provider()
        }

        companion object {

            fun fromJson(o: JSONObject): Item {
                val i = Item()
                i.id = o.optInt("id")
                i.providerId = o.optInt("providerId")
                i.type = o.optString("type")
                i.title = o.optString("title")
                i.overview = o.optString("overview")
                i.backdrop = o.optString("backdrop")
                i.logo = o.optString("logo")
                if (i.logo!!.isEmpty()) i.logo = null
                i.year = o.optString("year")
                i.genres = o.optString("genres")
                i.rating = o.optDouble("rating", 0.0)
                i.link = o.optString("link")
                i.published = o.optLong("pub")
                i.country = o.optString("country", "")
                return i
            }
        }
    }

    // ------------------------------------------------------------------ settings

    fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * What this profile's top shelf shows (each profile chooses; older global setting as fallback;
     * off by default).
     */
    fun shelf(c: Context?): String? {
        val own = Profiles.homePrefs(c!!)!!.getString(K_SHELF, null)
        if (own != null) return own
        val p = prefs(c)
        if (!p!!.contains(K_SHELF)) return SHELF_NONE
        return p.getString(K_SHELF, SHELF_NONE)
    }

    fun setShelf(c: Context?, value: String?) {
        Profiles.homePrefs(c!!)!!.edit()!!.putString(K_SHELF, value)!!.apply()
        changed(c)
    }

    /** Recommendations and/or news for this profile, as two switches. */
    fun setShelf(c: Context?, recs: Boolean, news: Boolean) {
        setShelf(
            c,
            if (recs && news) SHELF_BOTH
            else if (recs) SHELF_RECS else if (news) SHELF_NEWS else SHELF_NONE,
        )
    }

    fun showRecs(c: Context?): Boolean {
        val s = shelf(c)
        return s == SHELF_RECS || s == SHELF_BOTH
    }

    fun showNews(c: Context?): Boolean {
        val s = shelf(c)
        return s == SHELF_NEWS || s == SHELF_BOTH
    }

    fun enabled(c: Context?): Boolean {
        return shelf(c) != SHELF_NONE
    }

    fun source(c: Context?): String? {
        return prefs(c!!)!!.getString(K_SOURCE, SRC_JUSTWATCH)
    }

    /**
     * The default app for Stremio titles: the first of [.stremioApps], or Stremio when none is
     * installed.
     */
    fun stremioApp(c: Context?): Provider? {
        val all = stremioApps(c)
        return if (all.isEmpty()) STREMIO else all.get(0)
    }

    /**
     * Every installed app that opens Cinemeta titles by IMDb id: Stremio, the official Nuvio app,
     * then linked Nuvio forks (each under its own name, e.g. "Nuvio Legacy").
     */
    fun stremioApps(c: Context?): List<Provider?> {
        val out = ArrayList<Provider?>()
        if (installed(c!!, STREMIO.pkg)) out.add(STREMIO)
        for (pkg in NuvioCloud.installedApps(c)) out.add(nuvioProvider(c, pkg!!))
        return out
    }

    /** The app for a Stremio-title offer's package (Stremio or one of the Nuvio apps). */
    fun stremioAppFor(c: Context?, pkg: String?): Provider? {
        for (p in stremioApps(c)) if (p!!.pkg == pkg) return p
        return stremioApp(c)
    }

    private fun nuvioProvider(c: Context?, pkg: String): Provider {
        if (pkg == NUVIO.pkg) return NUVIO
        var label = NUVIO.name
        try {
            val pm = c!!.getPackageManager()
            label =
                pm!!
                    .getApplicationLabel(pm.getApplicationInfo(pkg, 0))
                    .toString()
                    .trim({ it <= ' ' })
        } catch (ignored: Exception) {}

        return Provider(NUVIO_ID, if (label!!.isEmpty()) NUVIO.name else label, pkg, "", "")
    }

    fun sourceName(s: String): String {
        return if (s == SRC_TMDB) "TMDB" else if (s == SRC_STREMIO) "Stremio" else "JustWatch"
    }

    /**
     * Whether the chosen source is usable right now (JustWatch and Stremio always; TMDB once a
     * token is set).
     */
    fun ready(c: Context?): Boolean {
        return showNews(c) || source(c) != SRC_TMDB || hasToken(c)
    }

    fun hasToken(c: Context?): Boolean {
        return !prefs(c!!)!!.getString(K_TOKEN, "")!!.trim({ it <= ' ' }).isEmpty()
    }

    /** "both", "movie" or "tv". */
    fun types(c: Context?): String? {
        return prefs(c!!)!!.getString(K_TYPES, "both")
    }

    fun providers(c: Context?): Set<String?> {
        val def = HashSet<String?>()
        for (p in PROVIDERS) def.add((p!!.id).toString())
        return HashSet<String?>(prefs(c!!)!!.getStringSet(K_PROVIDERS, def)!!)
    }

    fun languages(c: Context?): Set<String?> {
        return HashSet<String?>(prefs(c!!)!!.getStringSet(K_LANGS, HashSet<String?>())!!)
    }

    fun advanceSeconds(c: Context?): Int {
        return prefs(c!!)!!.getInt(K_ADVANCE, 8)
    }

    /** Bumped on every settings change so the home screen knows to refetch. */
    fun changed(c: Context?) {
        val p = prefs(c!!)
        p!!.edit()!!.putInt(K_VERSION, p.getInt(K_VERSION, 0) + 1)!!.apply()
        cacheFile(c).delete()
    }

    fun version(c: Context?): Int {
        return prefs(c!!)!!.getInt(K_VERSION, 0)
    }

    // ------------------------------------------------------------------ data

    /** One cache per content mix, so profiles with different choices don't overwrite each other. */
    fun cacheFile(c: Context): File {
        return File(c.getFilesDir(), "suggestions_" + shelf(c) + ".json")
    }

    /** Cached list, or null when missing/stale. */
    fun cached(c: Context?, allowStale: Boolean): List<Item?>? {
        val f = cacheFile(c!!)
        if (!f.exists()) return null
        val maxAge =
            if (showNews(c)) Math.min(News.refreshMinutes(c) * 60000L, MAX_AGE_MS) else MAX_AGE_MS
        if (!allowStale && System.currentTimeMillis() - f.lastModified() > maxAge) return null
        try {
            val a = JSONArray(String(readAll(FileInputStream(f)), StandardCharsets.UTF_8!!))
            val out = ArrayList<Item?>()
            for (i in 0 until a.length()) out.add(Item.fromJson(a.getJSONObject(i)!!))
            return if (out.isEmpty()) null else out
        } catch (e: Exception) {
            return null
        }
    }

    /** Fetches fresh suggestions from the chosen source (blocking; call off the UI thread). */
    @Throws(Exception::class)
    fun fetch(c: Context?): List<Item?> {
        var recs: List<Item?> = ArrayList<Item?>()
        var news: List<Item?> = ArrayList<Item?>()
        var err: Exception? = null
        if (showRecs(c) && (source(c) != SRC_TMDB || hasToken(c))) {
            try {
                recs = fetchRecs(c)
            } catch (e: Exception) {
                err = e
            }
        }
        if (showNews(c)) news = News.fetch(c, if (showRecs(c)) 6 else MAX_ITEMS + 2)
        // Both: alternate a recommendation and a story.
        val out = ArrayList<Item?>()
        for (i in 0 until Math.max(recs.size, news.size)) {
            if (i < recs.size) out.add(recs.get(i))
            if (i < news.size) out.add(news.get(i))
        }
        android.util.Log.i(
            "TvHome",
            "top shelf: " + recs.size + " recommendations, " + news.size + " news",
        )
        if (out.isEmpty() && err != null) throw err
        val a = JSONArray()
        for (it in out) a.put(it!!.toJson())
        FileOutputStream(cacheFile(c!!))
            .use({ os -> os.write(a.toString().toByteArray(StandardCharsets.UTF_8)) })
        return out
    }

    /** Recommendations from the chosen source, interleaved across services. */
    @Throws(Exception::class)
    fun fetchRecs(c: Context?): MutableList<Item?> {
        val from = source(c)
        val sources =
            if (from == SRC_TMDB) fetchTmdb(c)
            else if (from == SRC_STREMIO) fetchStremio(c) else fetchJustWatch(c)
        // Rotate: a random pick from each service's popular pool, so the carousel changes through
        // the day.
        val rnd = java.util.Random()
        for (src in sources) java.util.Collections.shuffle(src!!, rnd)
        java.util.Collections.shuffle(sources, rnd)
        val out = ArrayList<Item?>()
        val seen = HashSet<String?>()
        var round = 0
        while (round < PER_SOURCE && out.size < MAX_ITEMS) {
            for (src in sources) {
                if (round < src!!.size && out.size < MAX_ITEMS) {
                    val it = src.get(round)
                    if (seen.add(it!!.title!!.lowercase())) out.add(it)
                }
            }
            round++
        }
        return out
    }

    /** What's popular in India per service, from JustWatch's public GraphQL endpoint (no key). */
    @Throws(Exception::class)
    fun fetchJustWatch(c: Context?): List<List<Item?>?> {
        val t = types(c)
        val kinds =
            if (t == "both") Arrays.asList<String?>("tv", "movie") else Arrays.asList<String?>(t!!)
        val provs = providers(c)
        val sources = ArrayList<List<Item?>?>()
        for (p in PROVIDERS) {
            if (!provs.contains((p!!.id).toString())) continue
            for (kind in kinds) {
                val filter =
                    JSONObject()
                        .put("packages", JSONArray().put(p.jwShort))
                        .put("objectTypes", JSONArray().put(if (kind == "tv") "SHOW" else "MOVIE"))
                        .put(
                            "monetizationTypes",
                            JSONArray().put("FLATRATE")!!.put("FREE")!!.put("ADS"),
                        )
                val vars =
                    JSONObject()
                        .put("country", "IN")
                        .put("language", "en")
                        .put("first", POOL)
                        .put("filter", filter)
                val body = JSONObject().put("query", JW_QUERY).put("variables", vars)
                val res = post("https://apis.justwatch.com/graphql", body.toString())
                val edges =
                    res.getJSONObject("data").getJSONObject("popularTitles").getJSONArray("edges")
                val list = ArrayList<Item?>()
                var i = 0
                while (i < edges.length() && list.size < POOL) {
                    val n = edges.getJSONObject(i)!!.getJSONObject("node")
                    val ct = n.getJSONObject("content")
                    val bds = ct.optJSONArray("backdrops")
                    if (bds == null || bds.length() == 0) {
                        i++
                        continue
                    }
                    val it = Item()
                    it.id = Math.abs(n.optString("id").hashCode())
                    it.type = kind
                    it.providerId = p.id
                    it.title = ct.optString("title")
                    it.overview = ct.optString("shortDescription")
                    it.backdrop =
                        ("https://images.justwatch.com" +
                            bds.getJSONObject(0)!!
                                .getString("backdropUrl")
                                .replace("{profile}", "s1440")
                                .replace("{format}", "jpg"))
                    it.logo = ""
                    val y = ct.optInt("originalReleaseYear", 0)
                    it.year = if (y > 0) (y).toString() else ""
                    val sc = ct.optJSONObject("scoring")
                    it.rating = if (sc == null) 0.0 else sc.optDouble("imdbScore", 0.0)
                    it.genres = jwGenres(ct.optJSONArray("genres"))
                    val offers = n.optJSONArray("offers")
                    var k = 0
                    while (offers != null && k < offers.length()) {
                        val o = offers.getJSONObject(k)
                        if (p.jwTech == o!!.getJSONObject("package").optString("technicalName")) {
                            it.link = o.optString("standardWebURL")
                            break
                        }
                        k++
                    }
                    list.add(it)
                    i++
                }
                sources.add(list)
            }
        }
        return sources
    }

    /**
     * Fetches popular & recently released movies and TV series for one or more countries (used by
     * the Home Dashboard Latest Releases widget).
     */
    fun fetchReleasesForCountries(c: Context?, countries: List<String?>?): List<Item?>? {
        val effCountries =
            if ((countries == null || countries.isEmpty())) Arrays.asList<String?>("US")
            else countries
        val uiLang = I18n.getLang(c)
        var jwLang: String? = if ("az" == uiLang) "tr" else uiLang
        if (jwLang != null && jwLang.contains("-")) {
            jwLang = jwLang.substring(0, jwLang.indexOf('-'))
        }
        if (jwLang == null || jwLang.length != 2) jwLang = "en"

        val perCountryLists = ArrayList<List<Item?>?>()
        for (rawCountry in effCountries) {
            if (rawCountry == null || rawCountry.trim({ it <= ' ' }).isEmpty()) continue
            val cc = rawCountry.trim({ it <= ' ' }).uppercase(java.util.Locale.US)
            // JustWatch GraphQL uses TR storefront for AZ if AZ is not a standalone storefront
            val queryCountries =
                if ("AZ" == cc) arrayOf<String?>("AZ", "TR") else arrayOf<String?>(cc)
            val countryItems = ArrayList<Item?>()
            for (qCountry in queryCountries) {
                if (!countryItems.isEmpty()) break
                for (kind in arrayOf<String?>("movie", "tv")) {
                    try {
                        val filter =
                            JSONObject()
                                .put(
                                    "objectTypes",
                                    JSONArray().put(if (kind == "tv") "SHOW" else "MOVIE"),
                                )
                                .put(
                                    "monetizationTypes",
                                    JSONArray().put("FLATRATE")!!.put("FREE")!!.put("ADS"),
                                )
                        val vars =
                            JSONObject()
                                .put("country", qCountry)
                                .put("language", jwLang)
                                .put("first", 12)
                                .put("filter", filter)
                        val body = JSONObject().put("query", JW_QUERY).put("variables", vars)
                        val res = post("https://apis.justwatch.com/graphql", body.toString())
                        val edges =
                            res.getJSONObject("data")
                                .getJSONObject("popularTitles")
                                .getJSONArray("edges")
                        var i = 0
                        while (i < edges.length() && countryItems.size < 20) {
                            val n = edges.getJSONObject(i)!!.getJSONObject("node")
                            val ct = n.getJSONObject("content")
                            val bds = ct.optJSONArray("backdrops")
                            if (bds == null || bds.length() == 0) {
                                i++
                                continue
                            }
                            val it = Item()
                            it.id = Math.abs(n.optString("id").hashCode())
                            it.type = kind
                            it.country = cc
                            it.title = ct.optString("title")
                            it.overview = ct.optString("shortDescription")
                            it.backdrop =
                                ("https://images.justwatch.com" +
                                    bds.getJSONObject(0)!!
                                        .getString("backdropUrl")
                                        .replace("{profile}", "s1440")
                                        .replace("{format}", "jpg"))
                            it.logo = ""
                            val y = ct.optInt("originalReleaseYear", 0)
                            it.year = if (y > 0) (y).toString() else ""
                            val sc = ct.optJSONObject("scoring")
                            it.rating = if (sc == null) 0.0 else sc.optDouble("imdbScore", 0.0)
                            it.genres = jwGenres(ct.optJSONArray("genres"))
                            val offers = n.optJSONArray("offers")
                            if (offers != null && offers.length() > 0) {
                                it.link = offers.getJSONObject(0)!!.optString("standardWebURL", "")
                            }
                            countryItems.add(it)
                            i++
                        }
                    } catch (ignored: Throwable) {}
                }
            }
            if (!countryItems.isEmpty()) {
                perCountryLists.add(countryItems)
            }
        }

        var out: MutableList<Item?> = ArrayList<Item?>()
        val seen = HashSet<String?>()
        var round = 0
        while (round < 20 && out.size < 20) {
            for (list in perCountryLists) {
                if (round < list!!.size && out.size < 20) {
                    val it = list.get(round)
                    if (
                        it!!.title != null &&
                            !it.title!!.isEmpty() &&
                            seen.add(it.title!!.lowercase(java.util.Locale.ROOT))
                    ) {
                        out.add(it)
                    }
                }
            }
            round++
        }
        if (out.isEmpty()) {
            try {
                out = fetchRecs(c)
            } catch (ignored: Throwable) {}
        }
        return out
    }

    fun jwGenres(g: JSONArray?): String? {
        val names = LinkedHashMap<String?, String?>()
        val table =
            arrayOf<Array<String?>?>(
                arrayOf<String?>("act", "Action"),
                arrayOf<String?>("ani", "Animation"),
                arrayOf<String?>("cmy", "Comedy"),
                arrayOf<String?>("crm", "Crime"),
                arrayOf<String?>("doc", "Documentary"),
                arrayOf<String?>("drm", "Drama"),
                arrayOf<String?>("fml", "Family"),
                arrayOf<String?>("fnt", "Fantasy"),
                arrayOf<String?>("hst", "History"),
                arrayOf<String?>("hrr", "Horror"),
                arrayOf<String?>("msc", "Music"),
                arrayOf<String?>("trl", "Thriller"),
                arrayOf<String?>("rma", "Romance"),
                arrayOf<String?>("scf", "Sci-Fi"),
                arrayOf<String?>("spt", "Sport"),
                arrayOf<String?>("war", "War"),
                arrayOf<String?>("wsn", "Western"),
                arrayOf<String?>("rly", "Reality"),
            )
        for (r in table) names.put(r!![0], r[1])
        val out = ArrayList<String?>()
        var i = 0
        while (g != null && i < g.length() && out.size < 2) {
            val n = names.get(g.optJSONObject(i)!!.optString("shortName"))
            if (n != null) out.add(n)
            i++
        }
        return android.text.TextUtils.join(" \u00b7 ", out)
    }

    @Throws(Exception::class)
    fun post(url: String?, json: String): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(8000)
        con.setReadTimeout(12000)
        con.setDoOutput(true)
        con.setRequestMethod("POST")
        con.setRequestProperty("Content-Type", "application/json")
        con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV)")
        try {
            con.getOutputStream()!!.use({ os ->
                os.write(json.toByteArray(StandardCharsets.UTF_8))
            })
            val code = con.getResponseCode()
            if (code != 200) throw IllegalStateException("HTTP " + code)
            return JSONObject(String(readAll(con.getInputStream()), StandardCharsets.UTF_8!!))
        } finally {
            con.disconnect()
        }
    }

    /**
     * Stremio's Cinemeta "Popular" lists (public, no key): one per kind. Backdrops and logos are
     * absolute metahub.space URLs; the IMDb id goes in link for the deep link.
     */
    @Throws(Exception::class)
    fun fetchStremio(c: Context?): List<List<Item?>?> {
        val t = types(c)
        val kinds =
            if (t == "both") Arrays.asList<String?>("tv", "movie") else Arrays.asList<String?>(t!!)
        val sources = ArrayList<List<Item?>?>()
        for (kind in kinds) {
            val url =
                "https://v3-cinemeta.strem.io/catalog/" +
                    (if (kind == "tv") "series" else "movie") +
                    "/top.json"
            val con = URL(url).openConnection() as HttpURLConnection?
            con!!.setConnectTimeout(8000)
            con.setReadTimeout(20000)
            val metas: JSONArray?
            try {
                if (con.getResponseCode() != 200)
                    throw IllegalStateException("Cinemeta HTTP " + con.getResponseCode())
                metas =
                    JSONObject(String(readAll(con.getInputStream()), StandardCharsets.UTF_8!!))
                        .optJSONArray("metas")
            } finally {
                con.disconnect()
            }
            val list = ArrayList<Item?>()
            var i = 0
            while (metas != null && i < metas.length() && list.size < POOL) {
                val m = metas.getJSONObject(i)
                val id = m!!.optString("id")
                val backdrop = m.optString("background")
                if (!id.startsWith("tt") || backdrop.isEmpty()) {
                    i++
                    continue
                }
                val it = Item()
                it.id = id.hashCode()
                it.type = kind
                it.providerId = STREMIO_ID
                it.title = m.optString("name")
                it.overview = m.optString("description")
                it.backdrop = backdrop
                it.logo = m.optString("logo")
                val year = m.optString("releaseInfo", m.optString("year"))
                it.year = if (year.length >= 4) year.substring(0, 4) else ""
                it.rating = m.optDouble("imdbRating", 0.0)
                val g = m.optJSONArray("genres")
                val names = ArrayList<String?>()
                var j = 0
                while (g != null && j < g.length() && names.size < 2) {
                    names.add(g.optString(j))
                    j++
                }
                it.genres = android.text.TextUtils.join(", ", names)
                it.link = id
                list.add(it)
                i++
            }
            sources.add(list)
        }
        return sources
    }

    @Throws(Exception::class)
    fun fetchTmdb(c: Context?): List<List<Item?>?> {
        val movieGenres = genres(c!!, "movie")
        val tvGenres = genres(c, "tv")
        val t = types(c)
        val kinds =
            if (t == "both") Arrays.asList<String?>("tv", "movie") else Arrays.asList<String?>(t!!)
        val provs = providers(c)
        val langs = languages(c)

        // One popular list per (service, kind), then interleave so every service gets a turn.
        val sources = ArrayList<List<Item?>?>()
        for (p in PROVIDERS) {
            if (!provs.contains((p!!.id).toString())) continue
            for (kind in kinds) {
                val q =
                    StringBuilder("/discover/")
                        .append(kind)
                        .append(
                            "?watch_region=IN&with_watch_monetization_types=flatrate&sort_by=popularity.desc"
                        )
                        .append("&language=en-IN&include_adult=false&with_watch_providers=")
                        .append(p.id)
                if (!langs.isEmpty())
                    q.append("&with_original_language=")
                        .append(URLEncoder.encode(android.text.TextUtils.join("|", langs), "UTF-8"))
                val results = get(c, q.toString()).optJSONArray("results")
                val list = ArrayList<Item?>()
                var i = 0
                while (results != null && i < results.length() && list.size < POOL) {
                    val r = results.getJSONObject(i)
                    val backdrop = r!!.optString("backdrop_path", "")
                    if (backdrop.isEmpty() || backdrop == "null") {
                        i++
                        continue
                    }
                    val it = Item()
                    it.id = r.getInt("id")
                    it.type = kind
                    it.providerId = p.id
                    it.title = r.optString(if (kind == "tv") "name" else "title")
                    it.overview = r.optString("overview")
                    it.backdrop = backdrop
                    val date =
                        r.optString(if (kind == "tv") "first_air_date" else "release_date", "")
                    it.year = if (date.length >= 4) date.substring(0, 4) else ""
                    it.rating = r.optDouble("vote_average", 0.0)
                    it.genres =
                        genreNames(
                            r.optJSONArray("genre_ids"),
                            if (kind == "tv") tvGenres else movieGenres,
                        )
                    list.add(it)
                    i++
                }
                sources.add(list)
            }
        }
        return sources
    }

    /**
     * Title-treatment logo for an item (English preferred), fetched once and cached in the list.
     */
    fun logoFor(c: Context?, it: Item): String {
        if (it.logo != null) return it.logo!!
        if (source(c) != SRC_TMDB) return ""
        try {
            val logos =
                get(c, "/" + it.type + "/" + it.id + "/images?include_image_language=en,hi,null")
                    .optJSONArray("logos")
            var best: String? = ""
            var i = 0
            while (logos != null && i < logos.length()) {
                val l = logos.getJSONObject(i)
                if (best!!.isEmpty() || "en" == l!!.optString("iso_639_1")) {
                    best = l!!.optString("file_path")
                    if ("en" == l.optString("iso_639_1")) break
                }
                i++
            }
            it.logo = best
        } catch (e: Exception) {
            it.logo = ""
        }

        return it.logo!!
    }

    fun genres(c: Context, kind: String?): Map<Int?, String?> {
        val f = File(c.getFilesDir(), "genres_" + kind + ".json")
        try {
            val o: JSONObject?
            if (f.exists()) {
                o = JSONObject(String(readAll(FileInputStream(f)), StandardCharsets.UTF_8!!))
            } else {
                o = get(c, "/genre/" + kind + "/list?language=en")
                FileOutputStream(f)
                    .use({ os -> os.write(o.toString().toByteArray(StandardCharsets.UTF_8)) })
            }
            val m = LinkedHashMap<Int?, String?>()
            val g = o.optJSONArray("genres")
            var i = 0
            while (g != null && i < g.length()) {
                m.put(g.getJSONObject(i)!!.getInt("id"), g.getJSONObject(i)!!.getString("name"))
                i++
            }
            return m
        } catch (e: Exception) {
            return LinkedHashMap<Int?, String?>()
        }
    }

    fun genreNames(ids: JSONArray?, names: Map<Int?, String?>?): String? {
        val out = ArrayList<String?>()
        var i = 0
        while (ids != null && i < ids.length() && out.size < 2) {
            val n = names!!.get(ids.optInt(i))
            if (n != null)
                out.add(
                    n.replace("Action & Adventure", "Action").replace("Sci-Fi & Fantasy", "Sci-Fi")
                )
            i++
        }
        return android.text.TextUtils.join(" \u00b7 ", out)
    }

    /** TMDB GET. Accepts either a v4 read-access token (eyJ\u2026) or a v3 API key. */
    @Throws(Exception::class)
    fun get(c: Context?, path: String?): JSONObject {
        val token = prefs(c!!)!!.getString(K_TOKEN, "")!!.trim({ it <= ' ' })
        if (token.isEmpty()) throw IllegalStateException("No TMDB token")
        var url: String? = "https://api.themoviedb.org/3" + path!!
        val bearer = token.startsWith("eyJ")
        if (!bearer)
            url +=
                (if (url!!.contains("?")) "&" else "?") +
                    "api_key=" +
                    URLEncoder.encode(token, "UTF-8")
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(8000)
        con.setReadTimeout(10000)
        con.setRequestProperty("Accept", "application/json")
        if (bearer) con.setRequestProperty("Authorization", "Bearer " + token)
        try {
            val code = con.getResponseCode()
            if (code != 200) throw IllegalStateException("TMDB HTTP " + code)
            return JSONObject(String(readAll(con.getInputStream()), StandardCharsets.UTF_8!!))
        } finally {
            con.disconnect()
        }
    }

    // ------------------------------------------------------------------ images

    /**
     * TMDB / TvProvider / Continue Watching image, cached on disk, decoded no larger than maxWidth.
     */
    fun image(c: Context?, path: String?, size: String?, maxWidth: Int): Bitmap? {
        var path = path
        if (path == null || path.isEmpty()) return null
        if (path.startsWith("file://")) {
            path = Uri.parse(path)!!.getPath()
            if (path == null || path.isEmpty()) return null
        }
        if (path.startsWith("/")) { // local artwork (Continue Watching)
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, o)
            o.inSampleSize = 1
            while (o.outWidth / (o.inSampleSize * 2) >= maxWidth) o.inSampleSize *= 2
            o.inJustDecodeBounds = false
            return BitmapFactory.decodeFile(path, o)
        }
        if (path.startsWith("content://") || path.startsWith("android.resource://")) {
            try {
                c!!
                    .getContentResolver()!!
                    .openInputStream(Uri.parse(path))!!
                    .use({ `in` ->
                        if (`in` == null) return null
                        val data = readAll(`in`)
                        if (data == null || data.size == 0) return null
                        val o = BitmapFactory.Options()
                        o.inJustDecodeBounds = true
                        BitmapFactory.decodeByteArray(data, 0, data.size, o)
                        o.inSampleSize = 1
                        while (o.outWidth / (o.inSampleSize * 2) >= maxWidth) o.inSampleSize *= 2
                        o.inJustDecodeBounds = false
                        return BitmapFactory.decodeByteArray(data, 0, data.size, o)
                    })
            } catch (e: Exception) {
                return null
            }
        }
        try {
            val dir = File(c!!.getCacheDir(), "tmdb")
            dir.mkdirs()
            val abs = path.startsWith("http")
            val f =
                File(
                    dir,
                    (if (abs) "u" + Integer.toHexString(path.hashCode())
                    else size + "_" + path.replace("/", "")) + ".img",
                )
            if (!f.exists()) {
                val con =
                    URL(if (abs) path else "https://image.tmdb.org/t/p/" + size + path)
                        .openConnection() as HttpURLConnection?
                con!!.setInstanceFollowRedirects(true)
                con.setConnectTimeout(8000)
                con.setReadTimeout(15000)
                con.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 11; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
                )
                try {
                    if (con.getResponseCode() != 200) return null
                    val data = readAll(con.getInputStream())
                    val tmp = File(dir, f.getName() + ".part")
                    FileOutputStream(tmp).use({ os -> os.write(data) })
                    tmp.renameTo(f)
                } finally {
                    con.disconnect()
                }
            }
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.getPath(), o)
            o.inSampleSize = 1
            while (o.outWidth / (o.inSampleSize * 2) >= maxWidth) o.inSampleSize *= 2
            o.inJustDecodeBounds = false
            return BitmapFactory.decodeFile(f.getPath(), o)
        } catch (e: Exception) {
            return null
        }
    }

    @Throws(Exception::class)
    fun readAll(`in`: InputStream?): ByteArray {
        `in`!!.use({ `is` ->
            val bos = ByteArrayOutputStream()
            val buf = ByteArray(16384)
            var n: Int
            while (`is`.read(buf).also { n = it } > 0) bos.write(buf, 0, n)
            return bos.toByteArray()
        })
    }

    // ------------------------------------------------------------------ deep links

    fun installed(c: Context, pkg: String?): Boolean {
        try {
            c.getPackageManager()!!.getPackageInfo(pkg!!, 0)
            return true
        } catch (e: PackageManager.NameNotFoundException) {
            return false
        }
    }

    /**
     * Opens the title in its streaming app as directly as the app allows: the app's own search for
     * the title (search intent, then its web-search link), falling back to launching the app, and
     * to its Play Store page when it isn't installed. TMDB has no per-service title ids, so search
     * is the most precise link available.
     */
    fun open(c: Context?, it: Item) {
        val p = it.provider(c)
        if (p == null) return
        if (!installed(c!!, p.pkg)) {
            start(c, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + p.pkg!!)))
            return
        }
        if (it.providerId == STREMIO_ID) {
            openStremio(c, it, p)
            return
        }
        val q = it.title
        val tries = ArrayList<Intent?>()
        if (it.link != null && !it.link!!.isEmpty()) tries.add(view(it.link, p.pkg))
        val search = Intent(Intent.ACTION_SEARCH).setPackage(p.pkg).putExtra(SearchManager.QUERY, q)
        tries.add(search)
        var enc: String?
        try {
            enc = URLEncoder.encode(q, "UTF-8")
        } catch (e: Exception) {
            enc = q
        }

        when (p.id) {
            8 -> tries.add(view("https://www.netflix.com/search?q=" + enc!!, p.pkg))
            119 -> tries.add(view("https://www.primevideo.com/search/?phrase=" + enc!!, p.pkg))
            2336 -> tries.add(view("https://www.hotstar.com/in/search?q=" + enc!!, p.pkg))
            350 -> tries.add(view("https://tv.apple.com/search?term=" + enc!!, p.pkg))
            232 -> tries.add(view("https://www.zee5.com/search?q=" + enc!!, p.pkg))
            237 -> tries.add(view("https://www.sonyliv.com/search?searchTerm=" + enc!!, p.pkg))
            else -> {}
        }
        val pm = c.getPackageManager()
        for (i in tries) {
            if (i!!.resolveActivity(pm) != null && start(c, i)) return
        }
        var launch = pm!!.getLeanbackLaunchIntentForPackage(p.pkg!!)
        if (launch == null) launch = pm.getLaunchIntentForPackage(p.pkg)
        if (launch != null) start(c, launch)
    }

    /**
     * Stremio titles open on their detail page: Stremio takes
     * stremio:///detail/{type}/{id}/{videoId}, Nuvio takes nuvio://detail/{type}/{id} (its
     * stremio:// handler only installs add-ons), and Nuvio forks without that link the title's IMDb
     * page (see NuvioCloud.titleLinks).
     */
    fun openStremio(c: Context?, it: Item, p: Provider) {
        val type = if (it.type == "tv") "series" else "movie"
        val urls =
            if (p.id == NUVIO_ID) NuvioCloud.titleLinks(type == "series", it.link)
            else
                listOf<String?>(
                    ("stremio:///detail/" +
                        type +
                        "/" +
                        it.link +
                        (if (type == "movie") "/" + it.link!! else ""))
                )
        openLinks(c!!, p.pkg, urls)
    }

    /**
     * Opens the first of these links the app handles, else just launches the app. Returns whether
     * anything started.
     */
    fun openLinks(c: Context, pkg: String?, urls: List<String?>): Boolean {
        val pm = c.getPackageManager()
        for (url in urls) {
            val i = view(url, pkg)
            if (i!!.resolveActivity(pm) != null && start(c, i)) return true
        }
        var launch = pm!!.getLeanbackLaunchIntentForPackage(pkg!!)
        if (launch == null) launch = pm.getLaunchIntentForPackage(pkg)
        return launch != null && start(c, launch)
    }

    fun view(url: String?, pkg: String?): Intent? {
        return Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg)
    }

    fun start(c: Context, i: Intent): Boolean {
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: ActivityNotFoundException) {
            return false
        } catch (e: SecurityException) {
            return false
        }
    }
}
