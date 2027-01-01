package com.techgenius.tvoslauncher.media

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Uri
import android.text.Html
import com.techgenius.tvoslauncher.TrailerActivity
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.defaultCountryForUiLang
import com.techgenius.tvoslauncher.dashboard.getEffectiveReleasesCountries
import com.techgenius.tvoslauncher.dashboard.httpGet
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Collections
import java.util.Date
import java.util.HashMap
import java.util.HashSet
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Pattern
import org.json.JSONArray
import org.json.JSONObject

/**
 * Data for the "Now in Cinemas" Home widget: films playing in cinemas in the widget's country and
 * their trailers. No keys or accounts; none of these sources is an official API, so every parser
 * fails soft (no films / no trailer) and the next source is tried.
 * * Listings: the AlloCin network's "now showing" page for TR (Beyazperde), FR (AlloCin), ES
 *   (SensaCine) and BR (AdoroCinema), parsed from HTML; every other country (or when that page
 *   gives nothing) uses JustWatch's public GraphQL titles with the `CINEMA` monetization type. One
 *   listing request per refresh, at most once an hour; only non-empty lists are cached.
 * * Trailers: AlloCin-network films have the site's own MP4 trailer (film page trailer page
 *   best-quality MP4, up to 1280 px wide). They are downloaded in the background, one at a time, on
 *   Wi-Fi/Ethernet only, into `cache/cinema_trailers` (at most [.CACHE_LIMIT], never when less than
 *   [.MIN_FREE] is free) and deleted once the film leaves the list, so a trailer plays instantly
 *   from the TV while the film is in cinemas. Other films open their YouTube trailer (JustWatch's
 *   clip id, else the first YouTube search result) in the YouTube app.
 */
object NowInCinemas {

    val SRC_ALLOCINE = "allocine"
    val SRC_JUSTWATCH = "justwatch"
    private val PREFS = "now_in_cinemas"
    private val K_JSON = "cache_json"
    private val K_SIG = "cache_sig"
    private val K_TS = "cache_ts"
    private val K_MP4 = "mp4_"
    private val K_YT = "yt_"
    val TTL_MS = 60 * 60_000L
    val EMPTY_RETRY_MS = 15 * 60_000L
    /** A film page without a trailer is asked again after this long. */
    private val NO_TRAILER_RETRY_MS = 24 * 60 * 60_000L
    private val MAX_FILMS = 20
    /** JustWatch keeps old re-runs in its cinema list; drop films released longer ago than this. */
    private val MAX_AGE_MS = 180L * 24 * 60 * 60_000L
    val CACHE_LIMIT = 400L * 1024 * 1024
    val MIN_FREE = 1024L * 1024 * 1024
    private val SYNC_MIN_INTERVAL_MS = 10 * 60_000L

    private val DESKTOP_UA =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /**
     * AlloCin-network "now showing" pages: { country, site, list path, date locale, date pattern }.
     */
    private val ALLOCINE_SITES =
        arrayOf<Array<String?>?>(
            arrayOf<String?>(
                "TR",
                "https://www.beyazperde.com",
                "/filmler/vizyondakiler/sinema-sayisi/",
                "tr-TR",
                "d MMMM yyyy",
            ),
            arrayOf<String?>(
                "FR",
                "https://www.allocine.fr",
                "/film/aucinema/",
                "fr-FR",
                "d MMMM yyyy",
            ),
            arrayOf<String?>(
                "ES",
                "https://www.sensacine.com",
                "/peliculas/en-cartelera/cines/",
                "es-ES",
                "d 'de' MMMM 'de' yyyy",
            ),
            arrayOf<String?>(
                "BR",
                "https://www.adorocinema.com",
                "/filmes/numero-cinemas/",
                "pt-BR",
                "d 'de' MMMM 'de' yyyy",
            ),
        )

    private val P_TITLE =
        Pattern.compile("<a class=\"meta-title-link\" href=\"([^\"]+)\"[^>]*>([^<]+)</a>")
    private val P_POSTER = Pattern.compile("(?:data-src|src)=\"(https://[^\"]+/c_310_420/[^\"]+)\"")
    private val P_DATE = Pattern.compile("<span class=\"date\">([^<]+)</span>")
    private val P_RATING = Pattern.compile("stareval-note\">([0-9]+[.,]?[0-9]*)<")
    private val P_ID = Pattern.compile("(\\d{3,})")
    private val P_URL = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"")
    private val P_MP4 =
        Pattern.compile("(https://[^\"\\s\\\\]+?_(hd|high|medium|low)_\\d+\\.mp4[^\"\\s\\\\]*)")
    private val P_VIDEO_ID = Pattern.compile("\"videoId\":\"([A-Za-z0-9_-]{11})\"")

    val JW_CINEMA_QUERY: String? =
        ("query C(\$country: Country!, \$language: Language!, \$first: Int!, \$filter: TitleFilter) {" +
            " popularTitles(country: \$country, filter: \$filter, first: \$first, sortBy: POPULAR, sortRandomSeed: 0) {" +
            " edges { node { id content(country: \$country, language: \$language) {" +
            " title originalReleaseYear originalReleaseDate posterUrl scoring { imdbScore } clips { externalId provider } } } } } }")

    /** Trailer downloads: one low-priority thread, one file at a time (exits when idle). */
    private val DOWNLOADS = Ui.newIdlePool(1, 20L, "cinema-trailers")
    private val sSyncing = AtomicBoolean(false)
    @Volatile private var sLastSync = 0L

    /** One film in cinemas. */
    class Film {
        /** Stable id ("tr-1000051044", "jw-tm123"); also the trailer file name. */
        var id: String? = ""
        var title: String? = ""
        var poster: String? = ""
        var dateText: String? = ""
        var dateIso: String? = ""
        var youtube: String? = ""
        var page: String? = ""
        var source: String? = ""
        var rating: Double = 0.toDouble()
        var ratingMax = 10

        @Throws(Exception::class)
        fun toJson(): JSONObject {
            return JSONObject()
                .put("id", id)
                .put("t", title)
                .put("p", poster)
                .put("dt", dateText)
                .put("di", dateIso)
                .put("y", youtube)
                .put("pg", page)
                .put("s", source)
                .put("r", rating)
                .put("rm", ratingMax)
        }

        /** Whether this film has (or may have) the site's own MP4 trailer. */
        fun hasSiteTrailer(): Boolean {
            return SRC_ALLOCINE == source && !page!!.isEmpty()
        }

        companion object {

            fun fromJson(o: JSONObject): Film {
                val f = Film()
                f.id = o.optString("id")
                f.title = o.optString("t")
                f.poster = o.optString("p")
                f.dateText = o.optString("dt")
                f.dateIso = o.optString("di")
                f.youtube = o.optString("y")
                f.page = o.optString("pg")
                f.source = o.optString("s")
                f.rating = o.optDouble("r", 0.0)
                f.ratingMax = o.optInt("rm", 10)
                return f
            }
        }
    }

    /** What a fetch produced: the films, or whether every source failed. */
    class Result(val films: List<Film?>?, val failed: Boolean)

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * The widget follows the Most Watched country setting (first country when several are chosen).
     */
    fun country(c: Context?): String? {
        val cc = HomeDashboard.getEffectiveReleasesCountries(c)
        return if (cc.isEmpty()) HomeDashboard.defaultCountryForUiLang(c) else cc.get(0)
    }

    private fun shortLang(c: Context?): String {
        var l = I18n.getLang(c)
        if (l == null) return "en"
        val dash = l.indexOf('-')
        if (dash > 0) l = l.substring(0, dash)
        return if (l.length == 2) l else "en"
    }

    fun signature(c: Context?): String {
        return "v2:" + I18n.getLang(c) + ":" + country(c)
    }

    // ------------------------------------------------------------------ listings

    /** Cached films for the current country/language, whatever their age. */
    fun cached(c: Context?): List<Film?> {
        val sp = prefs(c!!)
        if (signature(c) != sp!!.getString(K_SIG, "")) return emptyList<Film?>()
        val raw = sp.getString(K_JSON, null)
        if (raw == null) return emptyList<Film?>()
        try {
            val arr = JSONArray(raw)
            val out = ArrayList<Film?>()
            for (i in 0 until arr.length()) out.add(Film.fromJson(arr.getJSONObject(i)!!))
            return out
        } catch (e: Exception) {
            return emptyList<Film?>()
        }
    }

    /** Whether the cached list is recent enough that no request is needed. */
    fun isFresh(c: Context?): Boolean {
        val sp = prefs(c!!)
        return (signature(c) == sp!!.getString(K_SIG, "") &&
            System.currentTimeMillis() - sp.getLong(K_TS, 0L) < TTL_MS &&
            !cached(c).isEmpty())
    }

    fun store(c: Context?, sig: String?, films: List<Film?>?) {
        if (films == null || films.isEmpty()) return
        try {
            val arr = JSONArray()
            for (f in films) arr.put(f!!.toJson())
            prefs(c!!)!!
                .edit()!!
                .putString(K_JSON, arr.toString())!!
                .putString(K_SIG, sig)!!
                .putLong(K_TS, System.currentTimeMillis())!!
                .apply()
        } catch (ignored: Exception) {}
    }

    /**
     * Blocking fetch (call off the UI thread):
     * - For TR: blends Beyazperde (local Turkish cinema releases + MP4 trailers) with JustWatch's
     *   international cinema releases localized to the UI language so Hollywood blockbusters
     *   (Spider-Man, Odyssey, Resident Evil, etc.) appear alongside Turkish cinema releases.
     * - For FR/ES/BR: uses the AlloCin-network site, falling back to JustWatch.
     * - For all other countries: uses JustWatch for that country, falling back to international
     *   JustWatch cinema releases (localized to the UI language) when JustWatch has no local cinema
     *   showtimes for that country.
     */
    fun fetch(c: Context?): Result {
        val cc = country(c)
        val lang = shortLang(c)
        var anyAnswered = false
        val site = siteFor(cc)
        if (site != null) {
            var localFilms: List<Film?>? = emptyList<Film?>()
            try {
                localFilms = fetchAllocine(site)
                anyAnswered = true
            } catch (ignored: Exception) {}

            if ("TR".equals(cc!!, ignoreCase = true)) {
                var intlFilms: List<Film?>? = emptyList<Film?>()
                try {
                    intlFilms = fetchJustWatch("US", lang)
                    anyAnswered = true
                } catch (ignored: Exception) {}

                val merged = mergeFilms(intlFilms, localFilms, MAX_FILMS)
                if (!merged.isEmpty()) return Result(merged, false)
                return Result(emptyList<Film?>(), !anyAnswered)
            }
            if (!localFilms!!.isEmpty()) return Result(localFilms, false)
        }
        try {
            val jw = fetchJustWatch(cc, lang)
            anyAnswered = true
            if (!jw.isEmpty()) return Result(jw, false)
        } catch (ignored: Exception) {}

        if (!"US".equals(cc!!, ignoreCase = true)) {
            try {
                val intl = fetchJustWatch("US", lang)
                anyAnswered = true
                if (!intl.isEmpty()) return Result(intl, false)
            } catch (ignored: Exception) {}
        }
        return Result(emptyList<Film?>(), !anyAnswered)
    }

    /** Interleaves two film lists while deduplicating by normalized title. */
    private fun mergeFilms(
        primary: List<Film?>?,
        secondary: List<Film?>?,
        limit: Int,
    ): List<Film?> {
        val out = ArrayList<Film?>()
        val seen = HashSet<String?>()
        var i = 0
        var j = 0
        while (out.size < limit && (i < primary!!.size || j < secondary!!.size)) {
            if (i < primary.size) {
                val f = primary.get(i++)
                val key = normTitle(f!!.title)
                if (!key.isEmpty() && seen.add(key)) out.add(f)
            }
            if (out.size >= limit) break
            if (j < secondary!!.size) {
                val f = secondary.get(j++)
                val key = normTitle(f!!.title)
                if (!key.isEmpty() && seen.add(key)) out.add(f)
            }
        }
        return out
    }

    private fun normTitle(title: String?): String {
        if (title == null) return ""
        val s = title.replace('\u0130', 'i').replace('\u0131', 'i').lowercase(Locale.ROOT)
        val sb = StringBuilder(s.length)
        for (k in 0 until s.length) {
            val ch = s.get(k)
            if (Character.isLetterOrDigit(ch)) sb.append(ch)
        }
        return sb.toString()
    }

    private fun siteFor(cc: String?): Array<String?>? {
        for (s in ALLOCINE_SITES) if (s!![0].equals(cc!!, ignoreCase = true)) return s
        return null
    }

    @Throws(Exception::class)
    fun fetchAllocine(site: Array<String?>): List<Film?> {
        val html = httpGet(site[1] + site[2], DESKTOP_UA)
        val cards =
            html
                .split(("class=\"card entity-card").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()
        val dateLocale = Locale.forLanguageTag(site[3].orEmpty())
        val out = ArrayList<Film?>()
        val seen = HashSet<String?>()
        var i = 1
        while (i < cards.size && out.size < MAX_FILMS) {
            val card = cards[i]
            val t = P_TITLE.matcher(card)
            if (!t.find()) {
                i++
                continue
            }
            val href = t.group(1)
            val idm = P_ID.matcher(href!!)
            if (!idm.find()) {
                i++
                continue
            }
            val f = Film()
            f.source = SRC_ALLOCINE
            f.id = site[0]!!.lowercase(Locale.US) + "-" + idm.group(1)
            if (!seen.add(f.id)) {
                i++
                continue
            }
            f.title = unescape(t.group(2)).trim({ it <= ' ' })
            if (f.title!!.isEmpty()) {
                i++
                continue
            }
            f.page = if (href.startsWith("http")) href else site[1] + href
            val p = P_POSTER.matcher(card)
            if (p.find()) f.poster = p.group(1)
            val d = P_DATE.matcher(card)
            if (d.find()) {
                f.dateText = unescape(d.group(1)).trim({ it <= ' ' })
                f.dateIso = parseLocalDate(f.dateText, site[4], dateLocale)
            }
            val r = P_RATING.matcher(card)
            if (r.find()) {
                try {
                    f.rating = java.lang.Double.parseDouble(r.group(1)!!.replace(',', '.'))
                    f.ratingMax = 5
                } catch (ignored: NumberFormatException) {}
            }
            out.add(f)
            i++
        }
        return out
    }

    @Throws(Exception::class)
    fun fetchJustWatch(cc: String?, language: String?): List<Film?> {
        val filter =
            JSONObject()
                .put("objectTypes", JSONArray().put("MOVIE"))
                .put("monetizationTypes", JSONArray().put("CINEMA"))
        val vars =
            JSONObject()
                .put("country", cc)
                .put("language", language)
                .put("first", 40)
                .put("filter", filter)
        val body = JSONObject().put("query", JW_CINEMA_QUERY).put("variables", vars)
        val res = Suggestions.post("https://apis.justwatch.com/graphql", body.toString())
        val edges = res.getJSONObject("data").getJSONObject("popularTitles").getJSONArray("edges")
        val now = System.currentTimeMillis()
        val thisYear = Integer.parseInt(SimpleDateFormat("yyyy", Locale.US).format(Date(now)))
        val out = ArrayList<Film?>()
        var i = 0
        while (i < edges.length() && out.size < MAX_FILMS) {
            val node = edges.getJSONObject(i)!!.getJSONObject("node")
            val ct = node.optJSONObject("content")
            if (ct == null || ct.optString("title").isEmpty()) {
                i++
                continue
            }
            var date: String? = ct.optString("originalReleaseDate", "")
            if (date == "null") date = ""
            val released = parseIso(date)
            if (released > 0) {
                if (now - released > MAX_AGE_MS) {
                    i++
                    continue
                } // an old film re-run, not a new release
            } else if (ct.optInt("originalReleaseYear", 0) < thisYear) {
                continue
            }
            val f = Film()
            f.source = SRC_JUSTWATCH
            f.id = "jw-" + node.optString("id").replace(("[^A-Za-z0-9]").toRegex(), "")
            f.title = ct.optString("title")
            f.dateIso = date
            val poster = ct.optString("posterUrl", "")
            if (!poster.isEmpty() && poster != "null") {
                f.poster =
                    ("https://images.justwatch.com" +
                        poster.replace("{profile}", "s166").replace("{format}", "jpg"))
            }
            val sc = ct.optJSONObject("scoring")
            f.rating = if (sc == null) 0.0 else sc.optDouble("imdbScore", 0.0)
            val clips = ct.optJSONArray("clips")
            var k = 0
            while (clips != null && k < clips.length()) {
                val clip = clips.optJSONObject(k)
                if (
                    (clip != null &&
                        "YOUTUBE" == clip.optString("provider") &&
                        !clip.optString("externalId").isEmpty())
                ) {
                    f.youtube = clip.optString("externalId")
                    break
                }
                k++
            }
            out.add(f)
            i++
        }
        return out
    }

    // ------------------------------------------------------------------ dates

    /** "2026-07-15" to epoch ms (UTC), 0 when missing or malformed. */
    fun parseIso(ymd: String?): Long {
        if (ymd == null || ymd.length < 10) return 0
        try {
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            f.setTimeZone(TimeZone.getTimeZone("UTC")!!)
            val d = f.parse(ymd.substring(0, 10))
            return if (d == null) 0 else d.getTime()
        } catch (e: Exception) {
            return 0
        }
    }

    /** "13 Kas\u0131m 2026" (site language) to "2026-11-13", or "" when it doesn't parse. */
    private fun parseLocalDate(text: String?, pattern: String?, locale: Locale?): String {
        try {
            val `in` = SimpleDateFormat(pattern, locale)
            `in`.setTimeZone(TimeZone.getTimeZone("UTC")!!)
            val d = `in`.parse(text!!)
            if (d == null) return ""
            val iso = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            iso.setTimeZone(TimeZone.getTimeZone("UTC")!!)
            return iso.format(d)
        } catch (e: Exception) {
            return ""
        }
    }

    /** The release date as shown: the site's own text, else "15 Jul 2026" in the UI language. */
    fun displayDate(c: Context?, f: Film): String {
        if (!f.dateText!!.isEmpty()) return f.dateText!!
        val t = parseIso(f.dateIso)
        if (t <= 0) return ""
        val out = SimpleDateFormat("d MMM yyyy", I18n.locale(c))
        out.setTimeZone(TimeZone.getTimeZone("UTC")!!)
        return out.format(Date(t))
    }

    // ------------------------------------------------------------------ trailers

    fun trailerDir(c: Context): File {
        return File(c.getCacheDir(), "cinema_trailers")
    }

    /** The downloaded trailer, or null while it isn't complete. */
    fun localTrailer(c: Context?, f: Film): File? {
        val file = File(trailerDir(c!!), f.id!! + ".mp4")
        return if (file.isFile() && file.length() > 0) file else null
    }

    /**
     * The site's best MP4 trailer URL (blocking: film page, then trailer page; remembered per
     * film). Returns "" when the film has none.
     */
    fun trailerMp4(c: Context?, f: Film): String {
        if (!f.hasSiteTrailer()) return ""
        val sp = prefs(c!!)
        val saved = sp!!.getString(K_MP4 + f.id!!, null)
        if (saved != null) {
            if (!saved.startsWith("none:")) return saved
            try {
                if (
                    System.currentTimeMillis() - java.lang.Long.parseLong(saved.substring(5)) <
                        NO_TRAILER_RETRY_MS
                )
                    return ""
            } catch (ignored: NumberFormatException) {}
        }
        var mp4: String? = ""
        var answered = false
        try {
            val page = httpGet(f.page, DESKTOP_UA)
            answered = true
            val at = page.indexOf("\"trailer\"")
            if (at >= 0) {
                val u = P_URL.matcher(page.substring(at, Math.min(page.length, at + 2500)))
                if (u.find()) {
                    var trailerPage: String? = jsonUnescape(u.group(1)!!)
                    if (trailerPage!!.startsWith("/")) {
                        val base = Uri.parse(f.page)
                        trailerPage = base!!.getScheme() + "://" + base.getHost() + trailerPage
                    }
                    mp4 = bestMp4(jsonUnescape(httpGet(trailerPage, DESKTOP_UA)))
                }
            }
        } catch (ignored: Exception) {}

        if (!mp4!!.isEmpty()) sp.edit()!!.putString(K_MP4 + f.id!!, mp4)!!.apply()
        else if (answered)
            sp.edit()!!.putString(K_MP4 + f.id!!, "none:" + System.currentTimeMillis())!!.apply()
        return mp4
    }

    /** Highest quality of the MP4s on a trailer page (hd > high > medium > low). */
    fun bestMp4(page: String?): String? {
        val rank = HashMap<String?, Int?>()
        rank.put("hd", 4)
        rank.put("high", 3)
        rank.put("medium", 2)
        rank.put("low", 1)
        val m = P_MP4.matcher(page!!)
        var best: String? = ""
        var bestRank = 0
        while (m.find()) {
            val r = rank.get(m.group(2))
            if (r != null && r > bestRank) {
                bestRank = r
                best = m.group(1)
            }
        }
        return best
    }

    /**
     * A YouTube video id for the film: JustWatch's clip, else the first result of a YouTube search
     * for "title trailer" ("fragman" in Turkish), remembered per film. "" when none is found.
     */
    fun youtubeId(c: Context?, f: Film): String {
        if (!f.youtube!!.isEmpty()) return f.youtube!!
        val sp = prefs(c!!)
        val saved = sp!!.getString(K_YT + f.id!!, "")
        if (!saved!!.isEmpty()) return saved
        try {
            val html =
                httpGet(
                    ("https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(searchQuery(c, f), "UTF-8")!!),
                    DESKTOP_UA,
                )
            val m = P_VIDEO_ID.matcher(html)
            if (m.find()) {
                sp.edit()!!.putString(K_YT + f.id!!, m.group(1))!!.apply()
                return m.group(1)
            }
        } catch (ignored: Exception) {}

        return ""
    }

    private fun searchQuery(c: Context?, f: Film): String {
        return f.title!! + (if ("tr" == shortLang(c)) " fragman" else " trailer")
    }

    /**
     * Opens the YouTube trailer in the YouTube app (or SmartTube), or a YouTube search without an
     * id.
     */
    fun openYoutube(c: Context?, f: Film?, videoId: String?): Boolean {
        val url: String?
        if (videoId != null && !videoId.isEmpty()) {
            url = "https://www.youtube.com/watch?v=" + videoId
        } else {
            try {
                url =
                    "https://www.youtube.com/results?search_query=" +
                        URLEncoder.encode(searchQuery(c, f!!), "UTF-8")!!
            } catch (e: Exception) {
                return false
            }
        }
        return Suggestions.start(c!!, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** Plays a downloaded file or streams the MP4 in the in-app player. */
    fun playInApp(c: Context?, f: Film, local: File?, mp4: String?): Boolean {
        val i =
            Intent(c, TrailerActivity::class.java)
                .putExtra(TrailerActivity.EXTRA_TITLE, f.title)
                .putExtra(
                    TrailerActivity.EXTRA_URL,
                    if (local != null) Uri.fromFile(local)!!.toString() else mp4,
                )
        return Suggestions.start(c!!, i)
    }

    // ------------------------------------------------------------------ trailer cache

    /**
     * Brings the trailer cache in line with the list, in the background: deletes trailers (and any
     * unfinished .part files) of films no longer in cinemas, then downloads the missing ones in
     * list order, one at a time, only on an unmetered (Wi-Fi/Ethernet) network, with at least
     * [.MIN_FREE] free and at most [.CACHE_LIMIT] in total (films released earliest are dropped
     * first to make room). Runs at most every 10 minutes.
     */
    fun syncTrailers(c: Context?, films: List<Film?>?, force: Boolean) {
        if (films == null || films.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!force && now - sLastSync < SYNC_MIN_INTERVAL_MS) return
        if (!sSyncing.compareAndSet(false, true)) return
        sLastSync = now
        val app = c!!.getApplicationContext()
        val list = ArrayList<Film?>(films)
        DOWNLOADS.execute({
            try {
                syncNow(app, list)
            } catch (ignored: Throwable) {} finally {
                sSyncing.set(false)
            }
        })
    }

    private fun syncNow(c: Context?, films: List<Film?>?) {
        val dir = trailerDir(c!!)
        if (!dir.isDirectory() && !dir.mkdirs()) return
        val keep = HashSet<String?>()
        for (f in films!!) if (f!!.hasSiteTrailer()) keep.add(f.id!! + ".mp4")
        val existing = dir.listFiles()
        var i = 0
        while (existing != null && i < existing.size) {
            val e = existing[i]
            if (e!!.getName().endsWith(".part") || !keep.contains(e.getName())) e.delete()
            i++
        }
        for (f in films) {
            if (!f!!.hasSiteTrailer() || localTrailer(c, f) != null) continue
            if (!unmetered(c) || dir.getUsableSpace() < MIN_FREE) return
            val mp4 = trailerMp4(c, f)
            if (mp4.isEmpty()) continue
            if (!download(c, dir, films, f, mp4)) return
        }
    }

    /**
     * Whether the active network is Wi-Fi or Ethernet (ACCESS_NETWORK_STATE is already declared).
     */
    fun unmetered(c: Context?): Boolean {
        try {
            val cm = c!!.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager?
            if (cm == null) return false
            val ni = cm.getActiveNetworkInfo()
            if (ni == null || !ni.isConnected()) return false
            val t = ni.getType()
            return t == ConnectivityManager.TYPE_WIFI || t == ConnectivityManager.TYPE_ETHERNET
        } catch (e: Exception) {
            return false
        }
    }

    /**
     * Downloads one trailer to .part and renames it when complete. Returns false to stop the run.
     */
    private fun download(
        c: Context?,
        dir: File?,
        films: List<Film?>?,
        f: Film,
        mp4: String?,
    ): Boolean {
        val part = File(dir, f.id!! + ".part")
        val done = File(dir, f.id!! + ".mp4")
        var con: HttpURLConnection? = null
        try {
            con = URL(mp4).openConnection() as HttpURLConnection?
            con!!.setConnectTimeout(10000)
            con.setReadTimeout(20000)
            con.setRequestProperty("User-Agent", DESKTOP_UA)
            if (con.getResponseCode() != 200) return true
            val len = con.getContentLength().toLong()
            if (len <= 0 || !makeRoom(dir, films, f, len)) return true // skip this one
            con.getInputStream()!!.use({ `in` ->
                FileOutputStream(part)
                    .use({ out ->
                        val buf = ByteArray(64 * 1024)
                        var n: Int
                        var total: Long = 0
                        while (`in`.read(buf).also { n = it } > 0) {
                            out.write(buf, 0, n)
                            total += n.toLong()
                            if (total > len) break
                        }
                        if (total != len) {
                            part.delete()
                            return false
                        }
                    })
            })
            if (!part.renameTo(done)) part.delete()
            return true
        } catch (e: Exception) {
            part.delete()
            return false
        } finally {
            if (con != null) con.disconnect()
        }
    }

    /**
     * Frees space for `need` bytes under [.CACHE_LIMIT] by deleting trailers of films released
     * earlier than `f`, earliest first. Returns false when that isn't enough.
     */
    private fun makeRoom(dir: File?, films: List<Film?>?, f: Film?, need: Long): Boolean {
        if (need > CACHE_LIMIT) return false
        var used: Long = 0
        val files = dir!!.listFiles()
        var i = 0
        while (files != null && i < files.size) {
            used += files[i].length()
            i++
        }
        if (used + need <= CACHE_LIMIT) return true
        val older = ArrayList<Film?>()
        val mine = parseIso(f!!.dateIso)
        for (o in films!!) {
            if (o == f || !File(dir, o!!.id!! + ".mp4").isFile()) continue
            if (mine <= 0 || parseIso(o.dateIso) < mine) older.add(o)
        }
        Collections.sort<Film?>(
            older,
            { a, b -> java.lang.Long.compare(parseIso(a!!.dateIso), parseIso(b!!.dateIso)) },
        )
        for (o in older) {
            val victim = File(dir, o!!.id!! + ".mp4")
            used -= victim.length()
            victim.delete()
            if (used + need <= CACHE_LIMIT) return true
        }
        return used + need <= CACHE_LIMIT
    }

    // ------------------------------------------------------------------ http

    @Throws(Exception::class)
    private fun httpGet(url: String?, ua: String?): String {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(8000)
        con.setReadTimeout(15000)
        con.setRequestProperty("User-Agent", ua)
        con.setRequestProperty("Accept-Language", "en;q=0.5")
        try {
            val code = con.getResponseCode()
            if (code != 200) throw IllegalStateException("HTTP " + code)
            return String(Suggestions.readAll(con.getInputStream()), StandardCharsets.UTF_8!!)
        } finally {
            con.disconnect()
        }
    }

    private fun unescape(html: String?): String {
        return Html.fromHtml(html)!!.toString()
    }

    /** Undoes JSON string escapes found in page source: "\/" and "\\u0026". */
    private fun jsonUnescape(s: String): String {
        return s.replace("\\/", "/").replace("\\u0026", "&")
    }
}
