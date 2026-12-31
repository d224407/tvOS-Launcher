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

/**
 * Default Home Dashboard displayed when no application is selected, when focus is on non-app
 * elements (Settings, More, top bar), or when the focused app has no Continue Watching items.
 *
 * Displays 4 customizable Liquid Glass widgets in one horizontal row:
 * 1. Prayer Times: Daily prayer schedule and live countdown to the next prayer.
 * 2. Football Matches: Upcoming matches, live scores, and favorite teams.
 * 3. Latest Releases: Recently released movies and TV series from streaming platforms.
 * 4. Weather: Current conditions and forecast. Further optional cards: cricket, news, top media and
 *    Now in Cinemas (films in cinemas, with trailers).
 */
object HomeDashboard {

    private val PREF = "home_dashboard_prefs"
    private val KEY_ENABLED = "dashboard_enabled"
    private val KEY_SHOW_WHEN_NO_CW = "show_when_no_cw"
    private val KEY_W_BIBLE = "widget_bible"
    private val KEY_W_PRAYER = "widget_prayer"
    private val KEY_W_FOOTBALL = "widget_football"
    private val KEY_W_RELEASES = "widget_releases"
    private val KEY_W_WEATHER = "widget_weather"
    private val KEY_W_CRICKET = "widget_cricket"
    private val KEY_W_NEWS = "widget_news"
    private val KEY_W_TOP_MEDIA = "widget_top_media"
    private val KEY_W_CINEMAS = "widget_now_in_cinemas"
    private val KEY_W_NOTES = "widget_notes"
    private val KEY_W_CALENDAR = "widget_calendar"
    private val KEY_W_CLEANUP = "widget_cleanup"
    private val KEY_WIDGET_ORDER = "widget_order"
    private val KEY_ALL_DEFAULT_V2 = "widgets_all_default_v2"

    val WIDGET_BIBLE = "bible"
    val WIDGET_PRAYER = "prayer"
    val WIDGET_FOOTBALL = "football"
    val WIDGET_RELEASES = "releases"
    val WIDGET_WEATHER = "weather"
    val WIDGET_CRICKET = "cricket"
    val WIDGET_NEWS = "news"
    val WIDGET_TOP_MEDIA = "top_media"
    val WIDGET_CINEMAS = "now_in_cinemas"
    val WIDGET_NOTES = "notes"
    val WIDGET_CALENDAR = "calendar"
    val WIDGET_CLEANUP = "cleanup"

    val DEFAULT_WIDGET_IDS: Array<String?> =
        arrayOf<String?>(
            WIDGET_PRAYER,
            WIDGET_FOOTBALL,
            WIDGET_RELEASES,
            WIDGET_WEATHER,
            WIDGET_CRICKET,
            WIDGET_NEWS,
            WIDGET_TOP_MEDIA,
            WIDGET_CINEMAS,
            WIDGET_NOTES,
            WIDGET_CALENDAR,
            WIDGET_CLEANUP,
            WIDGET_BIBLE,
        )

    @Volatile private var sMovingWidgetId: String? = null
    private val sCleanupWidgetRefreshers = java.util.WeakHashMap<View?, Runnable?>()

    private val KEY_PRAYER_METHOD = "prayer_method" // Default 13 (Diyanet / Turkey & region)
    private val KEY_PRAYER_LOC_AUTO = "prayer_loc_auto"
    private val KEY_PRAYER_LOC_NAME = "prayer_loc_name"
    private val KEY_PRAYER_LOC_LAT = "prayer_loc_lat"
    private val KEY_PRAYER_LOC_LON = "prayer_loc_lon"
    private val KEY_PRAYER_CACHE_JSON = "prayer_cache_json"
    private val KEY_PRAYER_CACHE_DAY = "prayer_cache_day"
    private val KEY_PRAYER_CACHE_CITY = "prayer_cache_city"

    /** Popular quick-pick cities for Prayer Times: { "City, Country", "lat", "lon" }. */
    val PRAYER_POPULAR_CITIES: Array<Array<String>> =
        arrayOf<Array<String>>(
            arrayOf("Istanbul, Turkey", "41.0082", "28.9784"),
            arrayOf("Ankara, Turkey", "39.9334", "32.8597"),
            arrayOf("Izmir, Turkey", "38.4237", "27.1428"),
            arrayOf("Baku, Azerbaijan", "40.4093", "49.8671"),
            arrayOf("Mecca, Saudi Arabia", "21.3891", "39.8579"),
            arrayOf("Medina, Saudi Arabia", "24.5247", "39.5692"),
            arrayOf("Riyadh, Saudi Arabia", "24.7136", "46.6753"),
            arrayOf("Dubai, UAE", "25.2048", "55.2708"),
            arrayOf("Cairo, Egypt", "30.0444", "31.2357"),
            arrayOf("London, United Kingdom", "51.5074", "-0.1278"),
            arrayOf("Berlin, Germany", "52.5200", "13.4050"),
            arrayOf("Paris, France", "48.8566", "2.3522"),
            arrayOf("New York, United States", "40.7128", "-74.0060"),
            arrayOf("Toronto, Canada", "43.6532", "-79.3832"),
            arrayOf("Jakarta, Indonesia", "-6.2088", "106.8456"),
            arrayOf("Kuala Lumpur, Malaysia", "3.1390", "101.6869"),
            arrayOf("Karachi, Pakistan", "24.8607", "67.0011"),
            arrayOf("Dhaka, Bangladesh", "23.8103", "90.4125"),
            arrayOf("Sarajevo, Bosnia", "43.8563", "18.4131"),
            arrayOf("S\u00e3o Paulo, Brazil", "-23.5505", "-46.6333"),
        )

    private val KEY_FAV_TEAMS = "football_fav_teams"
    private val KEY_FOOTBALL_LEAGUE = "football_league"
    private val KEY_FOOTBALL_CACHE_JSON = "football_cache_json"
    private val KEY_FOOTBALL_CACHE_TS = "football_cache_ts"

    private val KEY_RELEASES_AUTO = "releases_countries_auto"
    private val KEY_RELEASES_SET = "releases_countries_set"
    private val KEY_RELEASES_CACHE_JSON = "releases_cache_json"
    private val KEY_RELEASES_CACHE_SIG = "releases_cache_sig"
    private val KEY_RELEASES_CACHE_TS = "releases_cache_ts"
    private val KEY_NEWS_COUNTRY = "news_country"
    private val KEY_NEWS_CACHE_JSON = "news_cache_json"
    private val KEY_NEWS_CACHE_SIG = "news_cache_sig"

    /**
     * Supported countries for Latest Releases widget: { ISO-3166 alpha-2 code, Display Name, UI
     * language code }.
     */
    val RELEASES_COUNTRIES: Array<Array<String?>?> =
        arrayOf<Array<String?>?>(
            arrayOf<String?>("TR", "Türkiye (Turkey)", "tr"),
            arrayOf<String?>("AZ", "Azərbaycan (Azerbaijan)", "az"),
            arrayOf<String?>("US", "United States", "en"),
            arrayOf<String?>("GB", "United Kingdom", "en"),
            arrayOf<String?>("DE", "Deutschland (Germany)", "de"),
            arrayOf<String?>("FR", "France", "fr"),
            arrayOf<String?>("ES", "España (Spain)", "es"),
            arrayOf<String?>("IT", "Italia (Italy)", "it"),
            arrayOf<String?>("PT", "Portugal", "pt"),
            arrayOf<String?>("BR", "Brasil (Brazil)", "pt"),
            arrayOf<String?>("RU", "Россия (Russia)", "ru"),
            arrayOf<String?>("UA", "Україна (Ukraine)", "uk"),
            arrayOf<String?>("SA", "السعودية (Saudi Arabia)", "ar"),
            arrayOf<String?>("EG", "مصر (Egypt)", "ar"),
            arrayOf<String?>("IN", "India", "en"),
            arrayOf<String?>("KR", "South Korea", "en"),
            arrayOf<String?>("JP", "Japan", "en"),
        )

    /**
     * Supported countries/editions for Live News widget: { ISO code (gl), Display Name, Google News
     * hl, ceid }.
     */
    val NEWS_COUNTRIES: Array<Array<String?>?> =
        arrayOf<Array<String?>?>(
            arrayOf<String?>("US", "\uD83C\uDDFA\uD83C\uDDF8  United States", "en-US", "US:en"),
            arrayOf<String?>("GB", "\uD83C\uDDEC\uD83C\uDDE7  United Kingdom", "en-GB", "GB:en"),
            arrayOf<String?>("CA", "\uD83C\uDDE8\uD83C\uDDE6  Canada", "en-CA", "CA:en"),
            arrayOf<String?>("AU", "\uD83C\uDDE6\uD83C\uDDFA  Australia", "en-AU", "AU:en"),
            arrayOf<String?>("TR", "\uD83C\uDDF9\uD83C\uDDF7  Türkiye (Turkey)", "tr", "TR:tr"),
            arrayOf<String?>(
                "BR",
                "\uD83C\uDDE7\uD83C\uDDF7  Brasil (Brazil)",
                "pt-BR",
                "BR:pt-419",
            ),
            arrayOf<String?>("PT", "\uD83C\uDDF5\uD83C\uDDF9  Portugal", "pt-PT", "PT:pt-150"),
            arrayOf<String?>(
                "DE",
                "\uD83C\uDDE9\uD83C\uDDEA  Deutschland (Germany)",
                "de",
                "DE:de",
            ),
            arrayOf<String?>("FR", "\uD83C\uDDEB\uD83C\uDDF7  France", "fr", "FR:fr"),
            arrayOf<String?>("ES", "\uD83C\uDDEA\uD83C\uDDF8  España (Spain)", "es", "ES:es"),
            arrayOf<String?>(
                "MX",
                "\uD83C\uDDF2\uD83C\uDDFD  México (Mexico)",
                "es-419",
                "MX:es-419",
            ),
            arrayOf<String?>("IT", "\uD83C\uDDEE\uD83C\uDDF9  Italia (Italy)", "it", "IT:it"),
            arrayOf<String?>("RU", "\uD83C\uDDF7\uD83C\uDDFA  Россия (Russia)", "ru", "RU:ru"),
            arrayOf<String?>("UA", "\uD83C\uDDFA\uD83C\uDDE6  Україна (Ukraine)", "uk", "UA:uk"),
            arrayOf<String?>("PL", "\uD83C\uDDF5\uD83C\uDDF1  Polska (Poland)", "pl", "PL:pl"),
            arrayOf<String?>("SE", "\uD83C\uDDF8\uD83C\uDDEA  Sverige (Sweden)", "sv", "SE:sv"),
            arrayOf<String?>("IN", "\uD83C\uDDEE\uD83C\uDDF3  India", "en-IN", "IN:en"),
            arrayOf<String?>(
                "AZ",
                "\uD83C\uDDE6\uD83C\uDDFF  Azərbaycan (Azerbaijan)",
                "az",
                "AZ:az",
            ),
            arrayOf<String?>(
                "SA",
                "\uD83C\uDDF8\uD83C\uDDE6  السعودية (Saudi Arabia)",
                "ar",
                "SA:ar",
            ),
            arrayOf<String?>("EG", "\uD83C\uDDEA\uD83C\uDDEC  مصر (Egypt)", "ar", "EG:ar"),
            arrayOf<String?>("IL", "\uD83C\uDDEE\uD83C\uDDF1  ישראל (Israel)", "he", "IL:he"),
            arrayOf<String?>("JP", "\uD83C\uDDEF\uD83C\uDDF5  日本 (Japan)", "ja", "JP:ja"),
            arrayOf<String?>("KR", "\uD83C\uDDF0\uD83C\uDDF7  대한민국 (South Korea)", "ko", "KR:ko"),
            arrayOf<String?>("TW", "\uD83C\uDDF9\uD83C\uDDFC  台灣 (Taiwan)", "zh-TW", "TW:zh-Hant"),
            arrayOf<String?>("CN", "\uD83C\uDDE8\uD83C\uDDF3  中国 (China)", "zh-CN", "CN:zh-Hans"),
            arrayOf<String?>(
                "VN",
                "\uD83C\uDDFB\uD83C\uDDF3  Vi\u1ec7t Nam (Vietnam)",
                "vi",
                "VN:vi",
            ),
        )

    private val EXEC = Ui.newIdlePool(3, 20L, "dash-io")
    private val NEWS_EXEC = Ui.newIdlePool(1, 20L, "dash-news")
    private val MAIN = Handler(Looper.getMainLooper())

    val isMovingWidget: Boolean
        get() {
            return sMovingWidgetId != null
        }

    val PRAYER_METHOD_IDS: IntArray = intArrayOf(13, 3, 2, 4, 5, 0, 7)
    val PRAYER_METHOD_NAMES: Array<String?> =
        arrayOf<String?>(
            "Diyanet / Qafqaz (Regional)",
            "Muslim World League (MWL)",
            "ISNA (North America)",
            "Umm Al-Qura (Makkah)",
            "Egyptian General Authority",
            "Shia Ithna-Ashari (Jafari)",
            "Institute of Geophysics (Tehran)",
        )

    private val sLogoCache =
        object : android.util.LruCache<String?, Bitmap?>(3 * 1024) {
            protected override fun sizeOf(key: String?, value: Bitmap?): Int {
                if (value == null || value.isRecycled()) return 1
                return Math.max(1, value.getAllocationByteCount() / 1024)
            }
        }
    private val sCardRefreshers = java.util.WeakHashMap<View?, Runnable?>()

    val POPULAR_TEAMS: Array<String?> =
        arrayOf<String?>(
            "Qarabağ",
            "Neftçi",
            "Sabah",
            "Zirə",
            "Turan Tovuz",
            "Galatasaray",
            "Fenerbahçe",
            "Beşiktaş",
            "Trabzonspor",
            "Başakşehir",
            "Real Madrid",
            "Barcelona",
            "Atlético Madrid",
            "Real Sociedad",
            "Athletic Club",
            "Manchester City",
            "Arsenal",
            "Liverpool",
            "Chelsea",
            "Manchester United",
            "Tottenham",
            "Aston Villa",
            "Newcastle",
            "Bayern Munich",
            "Borussia Dortmund",
            "Bayer Leverkusen",
            "RB Leipzig",
            "Inter Milan",
            "AC Milan",
            "Juventus",
            "Napoli",
            "AS Roma",
            "Atalanta",
            "PSG",
            "Marseille",
            "Monaco",
            "Lyon",
            "Ajax",
            "PSV",
            "Feyenoord",
            "Benfica",
            "Sporting CP",
            "Porto",
            "Al-Nassr",
            "Al-Hilal",
            "Al-Ittihad",
            "Inter Miami",
            "Boca Juniors",
            "River Plate",
            "Flamengo",
        )

    val LEAGUES: Array<Array<String?>?> =
        arrayOf<Array<String?>?>(
            arrayOf<String?>("all", "All Leagues & Cups (Worldwide)"),
            arrayOf<String?>("uefa.champions", "UEFA Champions League"),
            arrayOf<String?>("uefa.europa", "UEFA Europa League"),
            arrayOf<String?>("uefa.europa.conf", "UEFA Conference League"),
            arrayOf<String?>("uefa.nations", "UEFA Nations League"),
            arrayOf<String?>("fifa.world", "FIFA World Cup / Qualifiers"),
            arrayOf<String?>("eng.1", "Premier League (England)"),
            arrayOf<String?>("eng.fa", "FA Cup / EFL Cup"),
            arrayOf<String?>("esp.1", "LaLiga (Spain)"),
            arrayOf<String?>("esp.copa_del_rey", "Copa del Rey"),
            arrayOf<String?>("ita.1", "Serie A (Italy)"),
            arrayOf<String?>("ita.coppa_italia", "Coppa Italia"),
            arrayOf<String?>("ger.1", "Bundesliga (Germany)"),
            arrayOf<String?>("ger.dfb_pokal", "DFB-Pokal"),
            arrayOf<String?>("tur.1", "Trendyol Süper Lig (Turkey)"),
            arrayOf<String?>("tur.cup", "Ziraat Türkiye Kupası"),
            arrayOf<String?>("fra.1", "Ligue 1 (France)"),
            arrayOf<String?>("aze.1", "Misli Premyer Liqası (Azerbaijan)"),
            arrayOf<String?>("ned.1", "Eredivisie (Netherlands)"),
            arrayOf<String?>("por.1", "Liga Portugal"),
            arrayOf<String?>("ksa.1", "Saudi Pro League"),
            arrayOf<String?>("usa.1", "MLS"),
            arrayOf<String?>("bra.1", "Brasileirão"),
            arrayOf<String?>("conmebol.libertadores", "Copa Libertadores"),
        )

    private var sMemMatches: List<MatchItem?> = ArrayList<MatchItem?>()

    // ESPN's site API stopped accepting a date *range* ("dates=YYYYMMDD-YYYYMMDD"): every league
    // now
    // answers HTTP 400 "Failed to get events endpoint." for it, so the widget never received
    // matches.
    // A single day ("dates=YYYYMMDD") and no dates param (the league's current window) still work.
    private val FOOTBALL_DAYS_AHEAD = 7

    // -------------------------------------------------------------------------
    // WIDGET 3: LATEST RELEASES / POPULAR CARD
    // -------------------------------------------------------------------------
    private var sReleaseIdx = 0

    private var sMemCricket: List<CricketMatch?> = ArrayList<CricketMatch?>()
    private var sCricketLastTs = 0L

    @Volatile private var sMemNews: List<NewsHeadline?> = ArrayList<NewsHeadline?>()
    @Volatile private var sNewsLastTs = 0L
    @Volatile private var sNewsSig: String? = ""
    private var sNewsIdx = 0
    private val NEWS_LOCK = Any()
    private var sNewsFetchInFlight = false
    private val sNewsPendingCallbacks = ArrayList<Runnable?>()
    private var sNewsRetryAttempt = 0
    private var sNewsRetryTask: Runnable? = null
    private val NEWS_BOOT_RETRY_MS = longArrayOf(2000L, 3500L, 5000L, 8000L, 12000L)

    // -------------------------------------------------------------------------
    // WIDGET 7: TOP MOVIES / WEB SERIES CARD
    // -------------------------------------------------------------------------
    private var sMemTopMedia: List<Suggestions.Item?> = ArrayList<Suggestions.Item?>()
    private var sTopMediaLastTs = 0L
    private var sTopMediaIdx = 0

    // -------------------------------------------------------------------------
    // WIDGET: NOW IN CINEMAS (data in NowInCinemas.java)
    // -------------------------------------------------------------------------

    /** Empty results are not asked again for this long (per country/language/source). */
    @Volatile private var sCinemaEmptySig: String? = null
    @Volatile private var sCinemaEmptyTs = 0L
    @Volatile private var sCinemaEmptyFailed = false

    private var sActiveDialog: Dialog? = null

    fun notifyMemoryCleaned() {
        MAIN.post(
            object : Runnable {
                public override fun run() {
                    for (r in ArrayList<Runnable?>(sCleanupWidgetRefreshers.values)) {
                        if (r != null) {
                            try {
                                r.run()
                            } catch (ignored: Throwable) {}
                        }
                    }
                }
            }
        )
    }

    private fun prefs(c: Context): SharedPreferences {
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

    fun isEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_ENABLED, true)
    }

    fun setEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_ENABLED, en)!!.apply()
    }

    fun isShowWhenNoCw(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_SHOW_WHEN_NO_CW, true)
    }

    fun setShowWhenNoCw(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_SHOW_WHEN_NO_CW, en)!!.apply()
    }

    fun isWidgetBibleEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_BIBLE, false)
    }

    fun setWidgetBibleEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_BIBLE, en)!!.apply()
    }

    fun isWidgetPrayerEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_PRAYER, false)
    }

    fun setWidgetPrayerEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_PRAYER, en)!!.apply()
    }

    fun isWidgetFootballEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_FOOTBALL, true)
    }

    fun setWidgetFootballEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_FOOTBALL, en)!!.apply()
    }

    fun isWidgetReleasesEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_RELEASES, true)
    }

    fun setWidgetReleasesEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_RELEASES, en)!!.apply()
    }

    fun isWidgetWeatherEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_WEATHER, true)
    }

    fun setWidgetWeatherEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_WEATHER, en)!!.apply()
    }

    fun isWidgetCricketEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_CRICKET, true)
    }

    fun setWidgetCricketEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_CRICKET, en)!!.apply()
    }

    fun isWidgetNewsEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_NEWS, true)
    }

    fun setWidgetNewsEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_NEWS, en)!!.apply()
    }

    fun isWidgetTopMediaEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_TOP_MEDIA, true)
    }

    fun setWidgetTopMediaEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_TOP_MEDIA, en)!!.apply()
    }

    fun isWidgetCinemasEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_CINEMAS, true)
    }

    fun setWidgetCinemasEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_CINEMAS, en)!!.apply()
    }

    fun isWidgetNotesEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_NOTES, true)
    }

    fun setWidgetNotesEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_NOTES, en)!!.apply()
    }

    fun isWidgetCalendarEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_CALENDAR, true)
    }

    fun setWidgetCalendarEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_CALENDAR, en)!!.apply()
    }

    fun isWidgetCleanupEnabled(c: Context?): Boolean {
        return prefs(c!!).getBoolean(KEY_W_CLEANUP, true)
    }

    fun setWidgetCleanupEnabled(c: Context?, en: Boolean) {
        prefs(c!!).edit()!!.putBoolean(KEY_W_CLEANUP, en)!!.apply()
    }

    fun getWidgetOrder(c: Context?): List<String?> {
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

    fun setWidgetOrder(c: Context?, order: List<String?>?) {
        if (order == null) return
        prefs(c!!).edit()!!.putString(KEY_WIDGET_ORDER, TextUtils.join(",", order))!!.apply()
    }

    fun getEnabledWidgetOrder(c: Context?): List<String?> {
        val out = ArrayList<String?>()
        for (id in getWidgetOrder(c)) {
            if (isWidgetEnabledById(c, id)) {
                out.add(id)
            }
        }
        return out
    }

    fun isWidgetEnabledById(c: Context?, id: String?): Boolean {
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

    fun setWidgetEnabledById(c: Context?, id: String?, en: Boolean) {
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

    fun getWidgetTitleById(c: Context?, id: String?): String? {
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

    fun getWidgetEmojiById(id: String?): String {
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

    fun startMovingWidget(host: MainActivity?, widgetId: String?) {
        sMovingWidgetId = widgetId
        refreshHostDashboardAndFocus(host, widgetId)
    }

    fun endMovingWidget(host: MainActivity?) {
        val id = sMovingWidgetId
        sMovingWidgetId = null
        if (host != null && id != null) {
            refreshHostDashboardAndFocus(host, id)
        }
    }

    fun moveWidgetInEnabledOrder(c: Context?, widgetId: String?, delta: Int): Boolean {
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

    fun moveActiveWidget(host: MainActivity?, delta: Int) {
        val id = sMovingWidgetId
        if (host == null || id == null) return
        if (moveWidgetInEnabledOrder(host, id, delta)) {
            Clicks.move(host, 0)
            refreshHostDashboardAndFocus(host, id)
        }
    }

    fun refreshHostDashboardAndFocus(host: MainActivity?, focusWidgetId: String?) {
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

    fun hasAnyWidgetEnabled(c: Context?): Boolean {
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

    fun isAnyEnabled(c: Context?): Boolean {
        return hasAnyWidgetEnabled(c)
    }

    // =========================================================================
    // 0. LATEST RELEASES COUNTRY SETTINGS (AUTO UI-LANG SYNC + MULTI-COUNTRY)
    // =========================================================================

    fun defaultCountryForUiLang(c: Context?): String {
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

    fun getCountryDisplayName(code: String?): String? {
        if (code == null) return ""
        for (row in RELEASES_COUNTRIES) {
            if (row!![0].equals(code, ignoreCase = true)) return row[1]
        }
        return code.toUpperCase(Locale.US)
    }

    fun isReleasesCountryAuto(c: Context?): Boolean {
        val sp = prefs(c!!)
        if (!sp.getBoolean(KEY_RELEASES_AUTO, true)) {
            val custom = sp.getStringSet(KEY_RELEASES_SET, null)
            return custom == null || custom.isEmpty()
        }
        return true
    }

    fun setReleasesCountryAuto(c: Context?, auto: Boolean) {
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

    fun getEffectiveReleasesCountries(c: Context?): List<String?> {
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

    fun isReleasesCountrySelected(c: Context?, code: String?): Boolean {
        if (code == null) return false
        if (isReleasesCountryAuto(c)) {
            return code.equals(defaultCountryForUiLang(c), ignoreCase = true)
        }
        val raw = prefs(c!!).getStringSet(KEY_RELEASES_SET, emptySet<String?>())
        return raw != null && raw.contains(code.toUpperCase(Locale.US))
    }

    fun toggleReleasesCountry(c: Context?, countryCode: String?) {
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

    fun getReleasesCountriesSummary(c: Context?): String? {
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

    private fun getReleasesCacheSignature(c: Context?): String {
        return I18n.getLang(c) + ":" + TextUtils.join(",", getEffectiveReleasesCountries(c))
    }

    fun getCachedReleases(c: Context?): List<Suggestions.Item?> {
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

    fun interface ReleasesCallback {
        fun onResult(items: List<Suggestions.Item?>?)
    }

    fun fetchLatestReleases(c: Context?, force: Boolean, cb: ReleasesCallback?) {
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

    // =========================================================================
    // 1. PRAYER TIMES MODEL & FETCHER
    // =========================================================================

    class PrayerData {
        var city: String? = ""
        var fajr: String? = "05:15"
        var sunrise: String? = "06:42"
        var dhuhr: String? = "12:55"
        var asr: String? = "16:20"
        var maghrib: String? = "19:05"
        var isha: String? = "20:30"
        var dateStr: String? = ""
    }

    fun getPrayerMethod(c: Context?): Int {
        return prefs(c!!).getInt(KEY_PRAYER_METHOD, 13)
    }

    fun setPrayerMethod(c: Context?, methodId: Int) {
        prefs(c!!)
            .edit()!!
            .putInt(KEY_PRAYER_METHOD, methodId)!!
            .remove(KEY_PRAYER_CACHE_DAY)!!
            .apply()
    }

    fun getPrayerMethodName(c: Context?): String? {
        val m = getPrayerMethod(c)
        for (i in PRAYER_METHOD_IDS.indices) {
            if (PRAYER_METHOD_IDS[i] == m) return PRAYER_METHOD_NAMES[i]
        }
        return PRAYER_METHOD_NAMES[0]
    }

    fun isPrayerLocationAuto(c: Context?): Boolean {
        val sp = prefs(c!!)
        if (!sp.getBoolean(KEY_PRAYER_LOC_AUTO, true)) {
            return !sp.contains(KEY_PRAYER_LOC_LAT) || !sp.contains(KEY_PRAYER_LOC_LON)
        }
        return true
    }

    fun setPrayerLocationAuto(c: Context?) {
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

    fun setPrayerLocation(c: Context?, label: String?, lat: Double, lon: Double) {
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

    fun invalidatePrayerCache(c: Context?) {
        prefs(c!!).edit()!!.remove(KEY_PRAYER_CACHE_DAY)!!.remove(KEY_PRAYER_CACHE_CITY)!!.apply()
    }

    fun getEffectivePrayerCity(c: Context?): String {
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

    fun getPrayerLocationSummary(c: Context?): String? {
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

    fun interface PrayerCallback {
        fun onResult(data: PrayerData?)
    }

    fun getCachedOrFallbackPrayer(c: Context?): PrayerData {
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

    fun fetchPrayerTimes(c: Context?, force: Boolean, cb: PrayerCallback?) {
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

    private fun parsePrayerJson(raw: String?, city: String?): PrayerData? {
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

    private fun cleanTime(t: String?): String {
        var t = t
        if (t == null) return "00:00"
        val idx = t.indexOf(' ')
        if (idx > 0) t = t.substring(0, idx)
        return t.trim({ it <= ' ' })
    }

    private fun parseMinutes(hhmm: String?): Int {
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

    /** Returns [nextPrayerIndex (0..4 for Fajr,Dhuhr,Asr,Maghrib,Isha), minutesUntilNext]. */
    fun computeNextPrayer(d: PrayerData): IntArray {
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

    fun getPrayerLabels(c: Context?): Array<String?> {
        return arrayOf<String?>(
            I18n.resourceString(c, R.string.text_prayer_fajr),
            I18n.resourceString(c, R.string.text_prayer_dhuhr),
            I18n.resourceString(c, R.string.text_prayer_asr),
            I18n.resourceString(c, R.string.text_prayer_maghrib),
            I18n.resourceString(c, R.string.text_prayer_isha),
        )
    }

    // =========================================================================
    // 2. FOOTBALL MATCHES MODEL & FETCHER
    // =========================================================================

    class MatchItem {
        var id: String? = ""
        var homeTeam: String? = ""
        var awayTeam: String? = ""
        var homeLogo: String? = ""
        var awayLogo: String? = ""
        var homeScore: String? = ""
        var awayScore: String? = ""
        var statusText: String? = ""
        var isLive = false
        var isFinished = false
        var isFav = false
        var leagueName: String? = ""
        var startEpochMs = 0L
    }

    fun registerCardRefresher(card: View?, refresher: Runnable?) {
        if (card == null || refresher == null) return
        sCardRefreshers.put(card, refresher)
        card.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    sCardRefreshers.put(card, refresher)
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    sCardRefreshers.remove(card)
                }
            }
        )
    }

    fun refreshCardsInPlace(cards: List<View?>?) {
        if (cards == null) return
        for (i in cards.indices) {
            val card = cards.get(i)
            if (card == null) continue
            val r = sCardRefreshers.get(card)
            if (r != null) r.run()
        }
    }

    fun clearImageCaches() {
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

    fun loadLogoAsync(url: String?, sizePx: Int, target: ImageView?) {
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

    fun getFavoriteTeams(c: Context?): MutableSet<String?> {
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

    fun toggleFavoriteTeam(c: Context?, team: String?) {
        val favs = getFavoriteTeams(c)
        if (favs.contains(team)) {
            favs.remove(team)
        } else {
            favs.add(team)
        }
        prefs(c!!).edit()!!.putStringSet(KEY_FAV_TEAMS, favs)!!.apply()
    }

    fun addCustomFavoriteTeam(c: Context?, team: String?) {
        if (team == null || team.trim({ it <= ' ' }).isEmpty()) return
        val favs = getFavoriteTeams(c)
        favs.add(team.trim({ it <= ' ' }))
        prefs(c!!).edit()!!.putStringSet(KEY_FAV_TEAMS, favs)!!.apply()
    }

    fun getSelectedLeague(c: Context?): String? {
        return prefs(c!!).getString(KEY_FOOTBALL_LEAGUE, "all")
    }

    fun setSelectedLeague(c: Context?, code: String?) {
        prefs(c!!)
            .edit()!!
            .putString(KEY_FOOTBALL_LEAGUE, code)!!
            .putLong(KEY_FOOTBALL_CACHE_TS, 0L)!!
            .apply()
    }

    fun interface FootballCallback {
        fun onResult(matches: List<MatchItem?>?)
    }

    fun getCachedMatches(c: Context?): List<MatchItem?> {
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

    private fun scoreboardUrl(code: String?, yyyymmdd: String?): String {
        val url =
            "https://site.api.espn.com/apis/site/v2/sports/soccer/" + code + "/scoreboard?limit=100"
        return if (yyyymmdd == null) url else url + "&dates=" + yyyymmdd
    }

    /** No-dates URL (current matchday / window) first, then one URL per day for the coming week. */
    private fun scoreboardUrlsForLeague(code: String?): List<String?> {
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

    fun fetchFootballMatches(c: Context?, force: Boolean, cb: FootballCallback?) {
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

    private fun sortMatches(c: Context?, list: List<MatchItem?>) {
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

    private fun isTeamFav(teamName: String?, favs: Set<String?>?): Boolean {
        if (teamName == null || favs == null) return false
        val lower = normalizeTeamName(teamName)
        for (f in favs) {
            if (f != null && !f.isEmpty() && lower.contains(normalizeTeamName(f))) {
                return true
            }
        }
        return false
    }

    private fun normalizeTeamName(s: String?): String {
        if (s == null) return ""
        return s.toLowerCase(Locale.ROOT)
            .replace('ğ', 'g')
            .replace('ə', 'e')
            .replace('ı', 'i')
            .replace('ş', 's')
            .replace('ç', 'c')
            .replace('ö', 'o')
            .replace('ü', 'u')
    }

    private fun parseEspnEvents(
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

    // =========================================================================
    // 3. DASHBOARD ROW UI BUILDER
    // =========================================================================

    private fun dp(c: Context, v: Int): Int {
        return Math.round(v * c.getResources()!!.getDisplayMetrics()!!.density)
    }

    interface NavBridge {
        fun onFocusUp()

        fun onFocusDown()

        fun onOpenWeather()
    }

    /** Builds the 4-widget horizontal dashboard row. */
    fun buildDashboardView(
        host: MainActivity?,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
        screenW: Int,
        screenH: Int,
        unit: Float,
        outCards: MutableList<View?>?,
    ): View {
        return buildDashboardViewInternal(host, outCards, null)
    }

    fun buildRow(
        host: MainActivity?,
        unit: Float,
        screenW: Int,
        side: Int,
        outCards: MutableList<View?>?,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
    ): FrameLayout {
        val wrap = FrameLayout(host!!)
        wrap.setClipChildren(false)
        wrap.setClipToPadding(false)
        val box = buildDashboardViewInternal(host, outCards, null) as LinearLayout
        box.setPadding(side, 0, side, 0)
        wrap.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        return wrap
    }

    fun buildDashboardView(host: MainActivity?, nav: NavBridge?): View {
        return buildDashboardViewInternal(host, null, nav)
    }

    private fun buildDashboardViewInternal(
        host: MainActivity?,
        outCards: MutableList<View?>?,
        nav: NavBridge?,
    ): View {
        val outer = LinearLayout(host)
        outer.setOrientation(LinearLayout.HORIZONTAL)
        outer.setGravity(Gravity.CENTER_VERTICAL)
        outer.setClipChildren(false)
        outer.setClipToPadding(false)

        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setClipChildren(false)
        row.setClipToPadding(false)

        val cards = ArrayList<View?>()
        val enabledIds = getEnabledWidgetOrder(host)
        for (i in enabledIds.indices) {
            val wid = enabledIds.get(i)
            val card = createWidgetCardById(host, wid, nav)
            if (card == null) continue
            card.setLongClickable(true)
            card.setOnLongClickListener(
                object : View.OnLongClickListener {
                    public override fun onLongClick(v: View): Boolean {
                        if (isMovingWidget) {
                            endMovingWidget(host)
                            return true
                        }
                        showWidgetLongPressMenu(host, v, wid)
                        return true
                    }
                }
            )
            if (wid == sMovingWidgetId) {
                val moveRing = GradientDrawable()
                moveRing.setCornerRadius(dp(host!!, 15).toFloat())
                moveRing.setColor(0x2238BDF8)
                moveRing.setStroke(dp(host, 2), -0xc74208)
                card.setForeground(moveRing)
                val wig =
                    android.animation.ObjectAnimator.ofFloat<View?>(
                        card,
                        View.ROTATION,
                        -1.5f,
                        1.5f,
                    )
                wig!!.setDuration(130)
                wig.setRepeatCount(android.animation.ValueAnimator.INFINITE)
                wig.setRepeatMode(android.animation.ValueAnimator.REVERSE)
                wig.start()
            }
            cards.add(card)
        }
        if (outCards != null) {
            outCards.clear()
            outCards.addAll(cards)
        }

        val screenW = host!!.getResources().getDisplayMetrics().widthPixels
        val sidePad = dp(host, 48)
        val gap = dp(host, 14)
        val count = Math.max(1, cards.size)
        val totalAvailW = screenW - sidePad * 2 - gap * (Math.min(4, count) - 1)
        val cardW =
            if (count <= 4) Math.min(dp(host, 290), Math.max(dp(host, 180), totalAvailW / count))
            else dp(host, 252)
        val cardH = dp(host, 96)

        for (i in cards.indices) {
            val idx = i
            val card = cards.get(i)
            val lp = LinearLayout.LayoutParams(cardW, cardH)
            if (i > 0) lp.leftMargin = gap
            row.addView(card, lp)

            if (nav != null) {
                card!!.setOnKeyListener(
                    object : View.OnKeyListener {
                        public override fun onKey(
                            v: View?,
                            keyCode: Int,
                            event: KeyEvent?,
                        ): Boolean {
                            if (event!!.getAction() != KeyEvent.ACTION_DOWN) return false
                            if (isMovingWidget) {
                                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                    moveActiveWidget(host, -1)
                                    return true
                                }
                                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                                    moveActiveWidget(host, 1)
                                    return true
                                }
                                if (
                                    (keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                                        keyCode == KeyEvent.KEYCODE_ENTER ||
                                        keyCode == KeyEvent.KEYCODE_BACK ||
                                        keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                                        keyCode == KeyEvent.KEYCODE_DPAD_DOWN)
                                ) {
                                    endMovingWidget(host)
                                    return true
                                }
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                                if (idx > 0) {
                                    cards.get(idx - 1)!!.requestFocus()
                                }
                                return true
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                                if (idx + 1 < cards.size) {
                                    cards.get(idx + 1)!!.requestFocus()
                                }
                                return true
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                                nav.onFocusUp()
                                return true
                            }
                            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                                nav.onFocusDown()
                                return true
                            }
                            return false
                        }
                    }
                )
            }
        }

        if (count > 4) {
            val hsv = android.widget.HorizontalScrollView(host)
            hsv.setHorizontalScrollBarEnabled(false)
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER)
            hsv.setClipChildren(false)
            hsv.setClipToPadding(false)
            val pad = dp(host, 6)
            row.setPadding(pad, pad, pad, pad)
            hsv.addView(
                row,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            outer.addView(
                hsv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            return outer
        }
        return row
    }

    private fun createWidgetCardById(host: MainActivity?, id: String?, nav: NavBridge?): View? {
        var card: View? = null
        if (WIDGET_BIBLE == id) card = BibleVerseWidget.createBibleWidgetCard(host)
        else if (WIDGET_PRAYER == id) card = createPrayerWidgetCard(host)
        else if (WIDGET_FOOTBALL == id) card = createFootballWidgetCard(host)
        else if (WIDGET_RELEASES == id) card = createReleasesWidgetCard(host)
        else if (WIDGET_WEATHER == id) card = createWeatherWidgetCard(host, nav)
        else if (WIDGET_CRICKET == id) card = createCricketWidgetCard(host)
        else if (WIDGET_NEWS == id) card = createNewsWidgetCard(host)
        else if (WIDGET_TOP_MEDIA == id) card = createTopMediaWidgetCard(host)
        else if (WIDGET_CINEMAS == id) card = createCinemasWidgetCard(host)
        else if (WIDGET_NOTES == id) card = NotesCalendarWidgets.createNotesWidgetCard(host)
        else if (WIDGET_CALENDAR == id) card = NotesCalendarWidgets.createCalendarWidgetCard(host)
        else if (WIDGET_CLEANUP == id) card = createCleanupWidgetCard(host)
        return card
    }

    fun showWidgetLongPressMenu(host: MainActivity?, anchorCard: View?, widgetId: String?) {
        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()
        labels.add(I18n.resourceString(host, R.string.text_move))
        actions.add(
            object : Runnable {
                public override fun run() {
                    startMovingWidget(host, widgetId)
                }
            }
        )
        labels.add(I18n.resourceString(host, R.string.text_disable))
        actions.add(
            object : Runnable {
                public override fun run() {
                    setWidgetEnabledById(host, widgetId, false)
                    refreshHostDashboardAndFocus(host, null)
                }
            }
        )
        host!!.showMenu(anchorCard, getWidgetTitleById(host, widgetId), labels, actions, 1)
    }

    fun createBaseGlassCard(host: MainActivity?, accentColor: Int): FrameLayout {
        val card =
            object : FrameLayout(host!!) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }

                public override fun setOnClickListener(l: View.OnClickListener?) {
                    super.setOnClickListener(
                        if (l == null) null
                        else
                            object : View.OnClickListener {
                                public override fun onClick(v: View) {
                                    if (isMovingWidget) {
                                        endMovingWidget(host)
                                        return
                                    }
                                    l.onClick(v)
                                }
                            }
                    )
                }
            }
        val r = dp(host, 15).toFloat()
        val glass =
            MainActivity.LiquidGlass(
                r,
                0x5C1E141C,
                host.glassSource,
                host.screenW,
                host.screenH,
                host.unit,
            )
        glass.lens = dp(host, 6).toFloat()
        glass.rimStrength = 0.42f
        card.setBackground(glass)

        val focusRing = GradientDrawable()
        focusRing.setCornerRadius(r)
        focusRing.setColor(Color.TRANSPARENT)
        focusRing.setStroke(dp(host, 2), Color.WHITE)

        card.setFocusable(true)
        card.setFocusableInTouchMode(false)
        card.setPadding(dp(host, 12), dp(host, 8), dp(host, 12), dp(host, 8))
        card.setOnFocusChangeListener(
            object : View.OnFocusChangeListener {
                public override fun onFocusChange(v: View, hasFocus: Boolean) {
                    card.setForeground(if (hasFocus) focusRing else null)
                    v.animate()!!.cancel()
                    v.animate()!!
                        .scaleX(if (hasFocus) 1.035f else 1.0f)
                        .scaleY(if (hasFocus) 1.035f else 1.0f)
                        .translationY(if (hasFocus) -dp(host, 2).toFloat() else 0f)
                        .translationZ(if (hasFocus) dp(host, 8).toFloat() else 0f)
                        .setDuration(150)
                        .setInterpolator(MainActivity.EASE)
                        .start()
                }
            }
        )
        return card
    }

    // -------------------------------------------------------------------------
    // WIDGET 1: PRAYER TIMES CARD
    // -------------------------------------------------------------------------
    private fun createPrayerWidgetCard(host: MainActivity?): View {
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

    // -------------------------------------------------------------------------
    // WIDGET 2: FOOTBALL MATCHES CARD (WITH CLUB LOGOS & LIVE SCORES)
    // -------------------------------------------------------------------------
    private fun createFootballWidgetCard(host: MainActivity?): View {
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

    private fun createReleasesWidgetCard(host: MainActivity?): View {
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

    // -------------------------------------------------------------------------
    // WIDGET 4: WEATHER CARD
    // -------------------------------------------------------------------------
    private fun createWeatherWidgetCard(host: MainActivity?, nav: NavBridge?): View {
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

    // -------------------------------------------------------------------------
    // WIDGET 5: LIVE CRICKET SCORES CARD
    // -------------------------------------------------------------------------
    class CricketMatch {
        var series: String? = ""
        var team1: String? = ""
        var team2: String? = ""
        var score1: String? = ""
        var score2: String? = ""
        var status: String? = ""
        var isLive = false
    }

    fun fetchCricketMatches(c: Context?, force: Boolean, onDone: Runnable?) {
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

    private fun createCricketWidgetCard(host: MainActivity?): View {
        val card = createBaseGlassCard(host, -0xb52180)
        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val head = LinearLayout(host)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)

        val dot = View(host)
        head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

        dot.setVisibility(View.GONE)
        val headerTitle =
            WidgetUi.heading(host, I18n.resourceString(host, R.string.text_live_cricket_scores))
        val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        htlp.leftMargin = 0
        head.addView(headerTitle, htlp)

        val badgeTv = TextView(host)
        badgeTv.setTextColor(-0xb52180)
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

        val rowsBox = LinearLayout(host)
        rowsBox.setOrientation(LinearLayout.VERTICAL)
        val rblp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rblp.topMargin = dp(host, 4)
        col.addView(rowsBox, rblp)

        card.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val lastCricketSig = arrayOf<String?>("")
        val bindUi =
            object : Runnable {
                public override fun run() {
                    if (sMemCricket.isEmpty()) {
                        if ("EMPTY" == lastCricketSig[0] && rowsBox.getChildCount() > 0) return
                        lastCricketSig[0] = "EMPTY"
                        rowsBox.removeAllViews()
                        val tv = TextView(host)
                        tv.setText(I18n.resourceString(host, R.string.text_loading_cricket_scores))
                        tv.setTextColor(-0x66000001)
                        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        rowsBox.addView(tv)
                        return
                    }
                    val m = sMemCricket.get(0)
                    val sig =
                        (m!!.series +
                            "|" +
                            m.isLive +
                            "|" +
                            m.team1 +
                            "|" +
                            m.score1 +
                            "|" +
                            m.team2 +
                            "|" +
                            m.score2 +
                            "|" +
                            m.status +
                            (if (sMemCricket.size > 1)
                                ("|" +
                                    sMemCricket.get(1)!!.team1 +
                                    "|" +
                                    sMemCricket.get(1)!!.status)
                            else ""))
                    if (sig == lastCricketSig[0] && rowsBox.getChildCount() > 0) {
                        return
                    }
                    lastCricketSig[0] = sig
                    rowsBox.removeAllViews()
                    badgeTv.setText(if (m.isLive) "● LIVE" else m.series)

                    val t1 = TextView(host)
                    t1.setText(
                        (m.team1 +
                            (if (m.score1!!.isEmpty()) "" else ("  " + m.score1!!)) +
                            "   vs   " +
                            m.team2 +
                            (if (m.score2!!.isEmpty()) "" else ("  " + m.score2!!)))
                    )
                    t1.setTextColor(Color.WHITE)
                    t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f)
                    t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                    t1.setSingleLine(true)
                    t1.setEllipsize(TextUtils.TruncateAt.END)
                    rowsBox.addView(t1)

                    val st = TextView(host)
                    st.setText(m.status)
                    st.setTextColor(if (m.isLive) -0xb52180 else -0x47000001)
                    st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                    st.setSingleLine(true)
                    st.setEllipsize(TextUtils.TruncateAt.END)
                    rowsBox.addView(st)

                    if (sMemCricket.size > 1) {
                        val m2 = sMemCricket.get(1)
                        val sub = TextView(host)
                        sub.setText(m2!!.team1 + " vs " + m2.team2 + " • " + m2.status)
                        sub.setTextColor(-0x77000001)
                        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.8f)
                        sub.setSingleLine(true)
                        sub.setEllipsize(TextUtils.TruncateAt.END)
                        val slp =
                            LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                            )
                        slp.topMargin = dp(host, 2)
                        rowsBox.addView(sub, slp)
                    }
                }
            }

        bindUi.run()
        fetchCricketMatches(host, false, bindUi)
        registerCardRefresher(card, { fetchCricketMatches(host, false, bindUi) })
        card.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    showCricketDialog(host, bindUi)
                }
            }
        )
        return card
    }

    // -------------------------------------------------------------------------
    // WIDGET 6: LIVE NEWS CARD
    // -------------------------------------------------------------------------
    class NewsHeadline {
        var title: String? = ""
        var source: String? = ""
        var pubDate: String? = ""
    }

    fun needsNewsRefresh(c: Context?): Boolean {
        if (c == null) return false
        val sig = I18n.getLang(c) + ":" + getEffectiveNewsCountry(c)
        return sNewsLastTs == 0L || sMemNews.isEmpty() || sig != sNewsSig
    }

    private fun loadCachedNewsIfNeeded(c: Context?) {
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

    private fun saveCachedNews(c: Context?, sig: String?, list: List<NewsHeadline?>?) {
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

    fun isNewsCountryAuto(c: Context?): Boolean {
        val saved = prefs(c!!).getString(KEY_NEWS_COUNTRY, "auto")
        return saved == null ||
            saved.trim({ it <= ' ' }).isEmpty() ||
            "auto".equals(saved.trim({ it <= ' ' }), ignoreCase = true)
    }

    fun getEffectiveNewsCountry(c: Context?): String {
        if (isNewsCountryAuto(c)) {
            if (I18n.LANG_VI == I18n.getLang(c)) return "VN"
            return defaultCountryForUiLang(c)
        }
        return prefs(c!!)
            .getString(KEY_NEWS_COUNTRY, "US")!!
            .trim({ it <= ' ' })
            .toUpperCase(Locale.US)
    }

    fun getNewsCountryDisplayName(code: String?): String? {
        if (code == null) return ""
        for (i in NEWS_COUNTRIES.indices) {
            if (NEWS_COUNTRIES[i]!![0].equals(code, ignoreCase = true)) {
                return NEWS_COUNTRIES[i]!![1]
            }
        }
        return code.toUpperCase(Locale.US)
    }

    fun setNewsCountry(c: Context?, countryCode: String?) {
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

    fun getNewsCountrySummary(c: Context?): String? {
        if (isNewsCountryAuto(c)) {
            val cc = getEffectiveNewsCountry(c)
            return I18n.resourceString(c, R.string.text_news_country_auto) + " (" + cc + ")"
        }
        return getNewsCountryDisplayName(getEffectiveNewsCountry(c))
    }

    private fun buildNewsRssUrl(c: Context?): String {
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

    fun fetchLiveNews(c: Context?, force: Boolean, onDone: Runnable?) {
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

    private fun extractXmlTag(xml: String, tag: String?): String {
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

    private fun decodeXmlEntities(s: String?): String {
        if (s == null) return ""
        return s.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }

    private fun createNewsWidgetCard(host: MainActivity?): View {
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

    fun fetchTopMedia(c: Context?, force: Boolean, onDone: Runnable?) {
        val now = System.currentTimeMillis()
        if (!force && !sMemTopMedia.isEmpty() && (now - sTopMediaLastTs < 60 * 60_000L)) {
            if (onDone != null) onDone.run()
            return
        }
        EXEC.execute({
            val out = ArrayList<Suggestions.Item?>()
            try {
                val urls =
                    arrayOf<String?>(
                        "https://v3-cinemeta.strem.io/catalog/series/top.json",
                        "https://v3-cinemeta.strem.io/catalog/movie/top.json",
                    )
                for (uIdx in urls.indices) {
                    try {
                        val raw = httpGet(urls[uIdx])
                        val root = JSONObject(raw)
                        val metas = root.optJSONArray("metas")
                        if (metas == null) continue
                        for (i in 0 until Math.min(12, metas.length())) {
                            val m = metas.optJSONObject(i)
                            if (m == null) continue
                            val it = Suggestions.Item()
                            it.key = m.optString("id", "")
                            it.title = m.optString("name", "")
                            it.type = if (uIdx == 0) "series" else "movie"
                            it.year = m.optString("releaseInfo", "")
                            it.backdrop = m.optString("poster", m.optString("background", ""))
                            try {
                                it.rating =
                                    java.lang.Float.parseFloat(m.optString("imdbRating", "0"))
                                        .toDouble()
                            } catch (ignored: Throwable) {}

                            if (it.title != null && !it.title!!.isEmpty()) {
                                out.add(it)
                            }
                        }
                    } catch (ignored: Throwable) {}
                }
            } catch (ignored: Throwable) {}

            if (!out.isEmpty()) {
                sMemTopMedia = out
                sTopMediaLastTs = System.currentTimeMillis()
            }
            if (onDone != null) {
                MAIN.post(onDone)
            }
        })
    }

    private fun createTopMediaWidgetCard(host: MainActivity?): View {
        val card = createBaseGlassCard(host, -0xa61f5)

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
            WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_top_media))
        val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        htlp.leftMargin = 0
        head.addView(headerTitle, htlp)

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

        val bindTop =
            object : Runnable {
                public override fun run() {
                    if (sMemTopMedia.isEmpty()) {
                        titleTv.setText(I18n.resourceString(host, R.string.text_loading_imdb_top))
                        metaTv.setText("")
                        return
                    }
                    if (sTopMediaIdx >= sMemTopMedia.size) sTopMediaIdx = 0
                    val it = sMemTopMedia.get(sTopMediaIdx)
                    titleTv.setText(if (it!!.title != null) it.title else "")
                    val badge =
                        if ("series".equals(it.type!!, ignoreCase = true))
                            I18n.resourceString(host, R.string.text_web_series)
                        else I18n.resourceString(host, R.string.text_movie)
                    val sb = StringBuilder(badge)
                    if (it.year != null && !it.year!!.isEmpty()) sb.append(" • ").append(it.year)
                    if (it.rating > 0) sb.append(String.format(Locale.US, " • ★ %.1f", it.rating))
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

        bindTop.run()
        fetchTopMedia(host, false, bindTop)
        registerCardRefresher(card, { fetchTopMedia(host, false, bindTop) })
        card.setOnClickListener({ v ->
            showTopMediaDialog(
                host,
                {
                    sTopMediaIdx++
                    bindTop.run()
                },
            )
        })
        return card
    }

    // =========================================================================
    // 4. INTERACTIVE DETAIL DIALOGS FOR WIDGETS
    // =========================================================================

    private fun showPrayerDialog(host: MainActivity?, onUpdated: Runnable?) {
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

    private fun showPrayerLocationDialog(host: MainActivity?, onUpdated: Runnable?) {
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

    private fun showFootballDialog(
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

    private fun showFavoriteTeamsDialog(host: MainActivity?, onUpdated: Runnable?) {
        val d = createNativeGlassDialog(host)

        val panel = createModalContainer(host, dp(host!!, 560))

        val title = TextView(host)
        title.setText("★ " + I18n.resourceString(host, R.string.text_football_fav_teams))
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        panel.addView(title)

        // Custom team input row
        val customRow = LinearLayout(host)
        customRow.setOrientation(LinearLayout.HORIZONTAL)
        customRow.setGravity(Gravity.CENTER_VERTICAL)
        customRow.setClipChildren(false)
        customRow.setClipToPadding(false)
        val crlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        crlp.topMargin = dp(host, 10)

        val input = EditText(host)
        input.setHint(I18n.resourceString(host, R.string.text_enter_any_club_or_national_team))
        input.setHintTextColor(0x77FFFFFF)
        input.setTextColor(Color.WHITE)
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        input.setSingleLine(true)
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI)
        input.setPadding(dp(host, 12), dp(host, 9), dp(host, 12), dp(host, 9))
        val inBg = GradientDrawable()
        inBg.setCornerRadius(dp(host, 10).toFloat())
        inBg.setColor(0x22FFFFFF)
        inBg.setStroke(dp(host, 1), 0x44FFFFFF)
        input.setBackground(inBg)
        customRow.addView(
            input,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val addBtn = createActionPill(host, "+ " + I18n.resourceString(host, R.string.text_add))
        val ablp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        ablp.leftMargin = dp(host, 8)
        addBtn.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    val t =
                        if (input.getText() != null)
                            input.getText()!!.toString().trim({ it <= ' ' })
                        else ""
                    if (!t.isEmpty()) {
                        addCustomFavoriteTeam(host, t)
                        fetchFootballMatches(
                            host,
                            true,
                            object : FootballCallback {
                                public override fun onResult(matches: List<MatchItem?>?) {
                                    if (onUpdated != null) onUpdated.run()
                                }
                            },
                        )
                        d.dismiss()
                        showFavoriteTeamsDialog(host, onUpdated)
                    }
                }
            }
        )
        customRow.addView(addBtn, ablp)
        panel.addView(customRow, crlp)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val favs = getFavoriteTeams(host)
        val allTeams = ArrayList<String?>()
        for (f in favs) {
            if (!allTeams.contains(f)) allTeams.add(f)
        }
        for (p in POPULAR_TEAMS) {
            if (!allTeams.contains(p)) allTeams.add(p)
        }

        for (team in allTeams) {
            val isFav = favs.contains(team)
            val row = createActionPill(host, (if (isFav) "★  " else "☆  ") + team!!)
            row.setTextColor(if (isFav) -0x21fb9 else Color.WHITE)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)
            row.setOnClickListener(
                object : View.OnClickListener {
                    public override fun onClick(v: View) {
                        toggleFavoriteTeam(host, team)
                        val nowFav = getFavoriteTeams(host).contains(team)
                        row.setText((if (nowFav) "★  " else "☆  ") + team)
                        row.setTextColor(if (nowFav) -0x21fb9 else Color.WHITE)
                        fetchFootballMatches(
                            host,
                            true,
                            object : FootballCallback {
                                public override fun onResult(matches: List<MatchItem?>?) {
                                    if (onUpdated != null) onUpdated.run()
                                }
                            },
                        )
                    }
                }
            )
            col.addView(row, rlp)
        }

        addModalScrollList(host, panel, col, 270, 10)

        presentNativeGlassDialog(host, d, panel)
    }

    private fun showCricketDialog(host: MainActivity?, onUpdated: Runnable?) {
        val d = createNativeGlassDialog(host)

        val panel = createModalContainer(host, dp(host!!, 600))
        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.text_live_cricket_scores))
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        panel.addView(title)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        for (i in sMemCricket.indices) {
            val cm = sMemCricket.get(i)
            val line =
                ("[" +
                    cm!!.series +
                    "]  " +
                    cm.team1 +
                    (if (cm.score1!!.isEmpty()) "" else (" " + cm.score1!!)) +
                    "  vs  " +
                    cm.team2 +
                    (if (cm.score2!!.isEmpty()) "" else (" " + cm.score2!!)) +
                    "   —   " +
                    cm.status)
            val row = createActionPill(host, line)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)
            col.addView(row, rlp)
        }

        addModalScrollList(host, panel, col, 290, 10)

        val refreshBtn =
            createActionPill(host, "↻ " + I18n.resourceString(host, R.string.text_refresh_scores))
        val rblp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rblp.topMargin = dp(host, 12)
        refreshBtn.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    fetchCricketMatches(
                        host,
                        true,
                        object : Runnable {
                            public override fun run() {
                                if (onUpdated != null) onUpdated.run()
                                d.dismiss()
                                showCricketDialog(host, onUpdated)
                            }
                        },
                    )
                }
            }
        )
        panel.addView(refreshBtn, rblp)

        presentNativeGlassDialog(host, d, panel)
        refreshBtn.requestFocus()
    }

    private fun showNewsDialog(host: MainActivity?, onCycle: Runnable?) {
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

    private fun showTopMediaDialog(host: MainActivity?, onCycle: Runnable?) {
        val d = createNativeGlassDialog(host)

        val panel = createModalContainer(host, dp(host!!, 580))
        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.text_top_movies_web_series))
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        panel.addView(title)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        for (i in sMemTopMedia.indices) {
            val idx = i
            val it = sMemTopMedia.get(i)
            val badge =
                if ("series".equals(it!!.type!!, ignoreCase = true))
                    I18n.resourceString(host, R.string.text_series)
                else I18n.resourceString(host, R.string.text_movie)
            val label =
                ("[" +
                    badge +
                    "]  " +
                    it.title +
                    (if (it.year != null && !it.year!!.isEmpty()) (" (" + it.year + ")") else "") +
                    (if (it.rating > 0) String.format(Locale.US, "   ★ %.1f", it.rating) else ""))
            val row = createActionPill(host, label)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)
            row.setOnClickListener(
                object : View.OnClickListener {
                    public override fun onClick(v: View) {
                        sTopMediaIdx = idx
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

    private fun showReleasesDialog(
        host: MainActivity?,
        items: List<Suggestions.Item?>,
        onCycle: Runnable?,
    ) {
        val d = createNativeGlassDialog(host)

        val panel = createModalContainer(host, dp(host!!, 560))

        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.text_dash_latest_releases))
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        panel.addView(title)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        for (i in 0 until Math.min(20, items.size)) {
            val idx = i
            val it = items.get(i)
            val label =
                (it!!.title +
                    (if (it.year != null && !it.year!!.isEmpty()) (" (" + it.year + ")") else "") +
                    (if (it.rating > 0) String.format(Locale.US, "  ★ %.1f", it.rating) else ""))
            val row = createActionPill(host, label)
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)
            row.setOnClickListener(
                object : View.OnClickListener {
                    public override fun onClick(v: View) {
                        sReleaseIdx = idx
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

    /** Delivers the films (possibly empty, never "still loading") on the main thread. */
    fun interface CinemasCallback {
        fun onResult(films: List<NowInCinemas.Film?>?, failed: Boolean)
    }

    fun fetchNowInCinemas(c: Context?, force: Boolean, cb: CinemasCallback?) {
        val sig = NowInCinemas.signature(c)
        if (!force && NowInCinemas.isFresh(c)) {
            val cached = NowInCinemas.cached(c)
            NowInCinemas.syncTrailers(c, cached, false)
            if (cb != null) cb.onResult(cached, false)
            return
        }
        if (
            (!force &&
                sig == sCinemaEmptySig &&
                System.currentTimeMillis() - sCinemaEmptyTs < NowInCinemas.EMPTY_RETRY_MS)
        ) {
            val stale = NowInCinemas.cached(c)
            if (cb != null) cb.onResult(stale, stale.isEmpty() && sCinemaEmptyFailed)
            return
        }
        val app = c!!.getApplicationContext()
        EXEC.execute({
            val r = NowInCinemas.fetch(app)
            var films: List<NowInCinemas.Film?>? = r.films
            var failed = r.failed
            if (!films!!.isEmpty()) {
                NowInCinemas.store(app, sig, films)
                sCinemaEmptySig = null
                NowInCinemas.syncTrailers(app, films, true)
            } else {
                sCinemaEmptySig = sig
                sCinemaEmptyTs = System.currentTimeMillis()
                sCinemaEmptyFailed = failed
                films = NowInCinemas.cached(app) // keep showing the last good list, if any
                if (!films.isEmpty()) failed = false
            }
            val out = films
            val outFailed = failed
            if (cb != null) MAIN.post({ cb.onResult(out, outFailed) })
        })
    }

    /** Short meta line: "15 Jul 2026 \u2022 \u2605 8.4". */
    private fun cinemaMeta(c: Context?, f: NowInCinemas.Film?): String {
        val sb = StringBuilder(NowInCinemas.displayDate(c, f!!))
        if (f.rating > 0) {
            if (sb.length > 0) sb.append(" \u2022 ")
            sb.append(String.format(Locale.US, "\u2605 %.1f", f.rating))
            if (f.ratingMax != 10) sb.append('/').append(f.ratingMax)
        }
        return sb.toString()
    }

    /** Text for an empty list: { title, detail for the dialog, short detail for the card }. */
    private fun cinemaEmptyText(c: Context?, failed: Boolean): Array<String?> {
        val detail =
            I18n.resourceString(
                c,
                if (failed) R.string.cinema_failed_detail else R.string.cinema_unavailable_detail,
            )
        return arrayOf<String?>(I18n.resourceString(c, R.string.cinema_unavailable), detail, detail)
    }

    /** Loads a poster URL into the view, memory- and disk-cached. */
    private fun bindCinemaPoster(
        host: MainActivity?,
        view: ImageView?,
        poster: String?,
        maxW: Int,
    ) {
        if (poster == null || poster.isEmpty()) {
            view!!.setTag(null)
            view.setImageDrawable(null)
            return
        }
        if (poster == view!!.getTag()) return
        view.setTag(poster)
        view.setImageDrawable(null)
        val key = "cinema:" + maxW + ":" + poster
        val cachedBmp = sLogoCache.get(key)
        if (cachedBmp != null && !cachedBmp.isRecycled()) {
            view.setImageBitmap(cachedBmp)
            return
        }
        EXEC.execute({
            val bmp = Suggestions.image(host, poster, "w185", maxW)
            if (bmp == null) return@execute
            sLogoCache.put(key, bmp)
            MAIN.post({ if (poster == view.getTag()) view.setImageBitmap(bmp) })
        })
    }

    private fun createCinemasWidgetCard(host: MainActivity?): View {
        val card = createBaseGlassCard(host, -0xbc0a2)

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
            WidgetUi.heading(host, I18n.resourceString(host, R.string.text_dash_now_in_cinemas))
        head.addView(
            headerTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val countryTv = TextView(host)
        countryTv.setTextColor(-0x77000001)
        countryTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
        countryTv.setSingleLine(true)
        head.addView(countryTv)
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

        val nextTv = TextView(host)
        nextTv.setTextColor(-0x77000001)
        nextTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
        nextTv.setSingleLine(true)
        nextTv.setEllipsize(TextUtils.TruncateAt.END)
        col.addView(
            nextTv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        rootRow.addView(col, colp)
        card.addView(
            rootRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val films = ArrayList<NowInCinemas.Film?>()
        // [0] = a fetch has answered, [1] = it failed: an empty list only shows "Loading" before
        // the first answer.
        val state = BooleanArray(2)
        val bind =
            object : Runnable {
                public override fun run() {
                    countryTv.setText(NowInCinemas.country(host))
                    if (films.isEmpty()) {
                        bindCinemaPoster(host, posterView, null, 0)
                        if (!state[0]) {
                            titleTv.setText(I18n.resourceString(host, R.string.cinema_loading))
                            metaTv.setText("")
                        } else {
                            val msg = cinemaEmptyText(host, state[1])
                            titleTv.setText(msg[0])
                            metaTv.setText(msg[2])
                        }
                        nextTv.setText("")
                        return
                    }
                    val f = films.get(0)
                    titleTv.setText(f!!.title)
                    metaTv.setText(cinemaMeta(host, f))
                    val next = StringBuilder()
                    var i = 1
                    while (i < films.size && i < 4) {
                        if (next.length > 0) next.append(", ")
                        next.append(films.get(i)!!.title)
                        i++
                    }
                    nextTv.setText(if (next.length > 0) "+ " + next else "")
                    bindCinemaPoster(host, posterView, f.poster, dp(host, 100))
                }
            }
        val onFilms = CinemasCallback { fresh, failed ->
            state[0] = true
            state[1] = failed
            films.clear()
            films.addAll(fresh!!)
            bind.run()
        }

        films.addAll(NowInCinemas.cached(host))
        if (!films.isEmpty()) state[0] = true
        bind.run()
        fetchNowInCinemas(host, false, onFilms)
        registerCardRefresher(card, { fetchNowInCinemas(host, false, onFilms) })

        card.setOnClickListener({ v ->
            showCinemasDialog(host, films, state[0], state[1], onFilms)
        })
        return card
    }

    /**
     * One focusable film row: poster, title, date/rating and what OK does (trailer or YouTube
     * search).
     */
    private fun createCinemaRow(host: MainActivity?, f: NowInCinemas.Film): LinearLayout {
        val row = LinearLayout(host)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setPadding(dp(host!!, 10), dp(host, 7), dp(host, 14), dp(host, 7))
        row.setFocusable(true)
        row.setClickable(true)
        val bg = GradientDrawable()
        bg.setCornerRadius(dp(host, 13).toFloat())
        bg.setColor(0x1AFFFFFF)
        bg.setStroke(dp(host, 1), 0x28FFFFFF)
        row.setBackground(bg)

        val poster = ImageView(host)
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP)
        val pbg = GradientDrawable()
        pbg.setColor(0x33FFFFFF)
        pbg.setCornerRadius(dp(host, 5).toFloat())
        poster.setBackground(pbg)
        poster.setOutlineProvider(host.roundedOutline(floatArrayOf(dp(host, 5).toFloat())))
        poster.setClipToOutline(true)
        row.addView(poster, LinearLayout.LayoutParams(dp(host, 32), dp(host, 48)))
        bindCinemaPoster(host, poster, f.poster, dp(host, 64))

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)
        val clp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        clp.leftMargin = dp(host, 12)
        val title = TextView(host)
        title.setText(f.title)
        title.setTextColor(-0xb0b0a)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        title.setSingleLine(true)
        title.setEllipsize(TextUtils.TruncateAt.END)
        col.addView(title)
        val meta = TextView(host)
        meta.setText(cinemaMeta(host, f))
        meta.setTextColor(-0x47000001)
        meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        meta.setSingleLine(true)
        col.addView(meta)
        row.addView(col, clp)

        val action = TextView(host)
        action.setText("\u25B6  " + I18n.resourceString(host, R.string.cinema_trailer))
        action.setTextColor(-0x47000001)
        action.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        action.setSingleLine(true)
        val alp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        alp.leftMargin = dp(host, 10)
        row.addView(action, alp)

        row.setOnFocusChangeListener({ v, hasFocus ->
            bg.setColor(if (hasFocus) -0xd000001 else 0x1AFFFFFF)
            bg.setStroke(dp(host, 1), if (hasFocus) -0x1 else 0x28FFFFFF)
            title.setTextColor(if (hasFocus) -0xeeeeec else -0xb0b0a)
            meta.setTextColor(if (hasFocus) -0x47eeeeec else -0x47000001)
            action.setTextColor(if (hasFocus) -0xeeeeec else -0x47000001)
            v!!
                .animate()!!
                .scaleX(if (hasFocus) 1.02f else 1f)
                .scaleY(if (hasFocus) 1.02f else 1f)
                .setDuration(150)
                .start()
        })
        return row
    }

    private fun showCinemasDialog(
        host: MainActivity?,
        films: List<NowInCinemas.Film?>,
        answered: Boolean,
        failed: Boolean,
        onFilms: CinemasCallback?,
    ) {
        val d = createNativeGlassDialog(host)
        val panel = createModalContainer(host, dp(host!!, 580))
        // Keep horizontal breathing room inside the ScrollView so 1.02x focused rows never crop
        // their rounded corners.
        panel.setPadding(dp(host, 14), dp(host, 22), dp(host, 14), dp(host, 22))

        val title = TextView(host)
        title.setText(I18n.resourceString(host, R.string.text_dash_now_in_cinemas))
        title.setTextColor(Color.WHITE)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        title.setPadding(dp(host, 10), 0, dp(host, 10), 0)
        panel.addView(title)

        var allocineHost: String? = ""
        var hasJw = false
        for (fl in films) {
            if (
                NowInCinemas.SRC_ALLOCINE == fl!!.source &&
                    allocineHost!!.isEmpty() &&
                    !fl.page!!.isEmpty()
            ) {
                val h = Uri.parse(fl.page)!!.getHost()
                if (h != null) allocineHost = h.replace("www.", "")
            } else if (NowInCinemas.SRC_JUSTWATCH == fl.source) {
                hasJw = true
            }
        }
        val src =
            if (!allocineHost!!.isEmpty() && hasJw) (allocineHost + " + JustWatch")
            else (if (!allocineHost.isEmpty()) allocineHost else (if (hasJw) "JustWatch" else ""))
        val sub = TextView(host)
        sub.setText(NowInCinemas.country(host)!! + (if (src.isEmpty()) "" else "  \u2022  " + src))
        sub.setTextColor(-0x66000001)
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        sub.setPadding(dp(host, 10), 0, dp(host, 10), 0)
        panel.addView(sub)

        if (films.isEmpty()) {
            val msg =
                if (answered) cinemaEmptyText(host, failed)
                else arrayOf<String?>(I18n.resourceString(host, R.string.cinema_loading), "")
            val body = TextView(host)
            body.setText(msg[0] + (if (msg[1]!!.isEmpty()) "" else "\n" + msg[1]))
            body.setTextColor(-0x19000001)
            body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            body.setPadding(dp(host, 10), 0, dp(host, 10), 0)
            val blp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            blp.topMargin = dp(host, 12)
            panel.addView(body, blp)
            val refresh = createActionPill(host, I18n.resourceString(host, R.string.text_refresh))
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 14)
            rlp.leftMargin = dp(host, 10)
            refresh.setOnClickListener({ v ->
                d.dismiss()
                fetchNowInCinemas(host, true, onFilms)
            })
            panel.addView(refresh, rlp)
            presentNativeGlassDialog(host, d, panel)
            refresh.post(Runnable({ refresh.requestFocus() }))
            return
        }

        val sv = ScrollView(host)
        sv.setVerticalScrollBarEnabled(false)
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER)
        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)
        col.setClipChildren(false)
        col.setClipToPadding(false)
        col.setPadding(dp(host, 10), dp(host, 4), dp(host, 10), dp(host, 10))
        var first: View? = null
        for (i in films.indices) {
            val f = films.get(i)
            val row = createCinemaRow(host, f!!)
            row.setOnClickListener({ v -> openCinemaTrailer(host, f) })
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            rlp.topMargin = dp(host, 6)
            col.addView(row, rlp)
            if (first == null) first = row
        }
        sv.addView(col)
        val svlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(host, 310))
        svlp.topMargin = dp(host, 10)
        panel.addView(sv, svlp)

        presentNativeGlassDialog(host, d, panel)
        val focusFirst = first
        if (focusFirst != null) focusFirst.post(Runnable({ focusFirst.requestFocus() }))
    }

    /**
     * Plays the film's trailer: the downloaded file in the in-app player, else the site's MP4
     * streamed (and downloaded in the background), else its YouTube trailer in the YouTube app.
     */
    private fun openCinemaTrailer(host: MainActivity?, f: NowInCinemas.Film?) {
        val local = NowInCinemas.localTrailer(host, f!!)
        if (local != null) {
            NowInCinemas.playInApp(host, f, local, null)
            return
        }
        val app = host!!.getApplicationContext()
        EXEC.execute({
            val mp4 = NowInCinemas.trailerMp4(app, f)
            val yt = if (mp4.isEmpty()) NowInCinemas.youtubeId(app, f) else ""
            MAIN.post({
                if (!mp4.isEmpty() && NowInCinemas.playInApp(host, f, null, mp4)) return@post
                NowInCinemas.openYoutube(host, f, yt)
            })
        })
    }

    fun createModalContainer(host: MainActivity?, widthPx: Int): LinearLayout {
        val panel = LinearLayout(host)
        panel.setOrientation(LinearLayout.VERTICAL)
        panel.setPadding(dp(host!!, 24), dp(host, 22), dp(host, 24), dp(host, 22))
        panel.setClipToPadding(false)
        panel.setClickable(true)
        val glass =
            MainActivity.LiquidGlass(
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

    /**
     * Adds a vertical scrollable list inside a glass modal with extra horizontal & vertical
     * breathing room so focused rows scaling to 1.02x never clip their rounded corners, while
     * strictly clipping scrolled content to the ScrollView viewport.
     */
    fun addModalScrollList(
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

    fun dismissActiveDialog() {
        val d = sActiveDialog
        sActiveDialog = null
        if (d != null) {
            try {
                if (d.isShowing()) d.dismiss()
            } catch (ignored: Throwable) {}
        }
    }

    fun clearActiveDialogRef(d: Dialog?) {
        if (sActiveDialog === d) sActiveDialog = null
    }

    fun createNativeGlassDialog(host: MainActivity?): Dialog {
        val d = Dialog(host!!, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        if (d.getWindow() != null) {
            d.getWindow()!!.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            d.getWindow()!!.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            d.getWindow()!!.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            d.getWindow()!!.setSoftInputMode(
                (android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
            )
        }
        return d
    }

    fun presentNativeGlassDialog(host: MainActivity?, d: Dialog, panel: LinearLayout) {
        dismissActiveDialog()
        sActiveDialog = d
        d.setOnDismissListener({ dialog -> if (sActiveDialog === dialog) sActiveDialog = null })
        d.setOnKeyListener({ dialog, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_HOME) {
                if (event!!.getAction() == KeyEvent.ACTION_UP) dialog!!.dismiss()
                return@setOnKeyListener true
            }
            false
        })

        val layer = FrameLayout(host!!)
        layer.setClickable(true)
        host.addBlurredBackdrop(layer, 0x66000000)
        layer.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    d.dismiss()
                }
            }
        )

        val widthPx = if ((panel.getTag() is Int)) panel.getTag() as Int? else dp(host, 560)
        val maxW = Math.min(widthPx!!, Math.max(dp(host, 360), host.screenW - dp(host, 64)))
        val plp =
            FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        plp.topMargin = dp(host, 24)
        plp.bottomMargin = dp(host, 24)
        layer.addView(panel, plp)

        d.setContentView(layer)
        d.show()

        layer.setAlpha(0f)
        panel.setScaleX(0.94f)
        panel.setScaleY(0.94f)
        layer.animate()!!.alpha(1f).setDuration(180).start()
        panel
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(MainActivity.LIFT)
            .start()
    }

    fun createActionPill(c: Context?, text: String?): TextView {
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
    private fun httpGetRss(urlStr: String?): String {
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

    // -------------------------------------------------------------------------
    // WIDGET 11: RAM CLEANUP & USAGE CARD
    // -------------------------------------------------------------------------
    private class RamRingView(c: Context?) : View(c) {
        private val trackPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val arcPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val arcRect = android.graphics.RectF()
        private var progress = 0f // 0..1
        private var anim: android.animation.ValueAnimator? = null

        init {
            val stroke = dp(c!!, 5).toFloat()
            trackPaint.setStyle(android.graphics.Paint.Style.STROKE)
            trackPaint.setStrokeWidth(stroke)
            trackPaint.setColor(0x30FFFFFF)

            arcPaint.setStyle(android.graphics.Paint.Style.STROKE)
            arcPaint.setStrokeWidth(stroke)
            arcPaint.setStrokeCap(android.graphics.Paint.Cap.ROUND)
            arcPaint.setColor(-0xcb2c67)

            textPaint.setColor(Color.WHITE)
            textPaint.setTextAlign(android.graphics.Paint.Align.CENTER)
            textPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            textPaint.setTextSize(
                TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP,
                    11.5f,
                    c.getResources()!!.getDisplayMetrics(),
                )
            )
        }

        fun setProgress(target: Float, animate: Boolean) {
            val clamped = Math.max(0f, Math.min(1f, target))
            if (Math.abs(clamped - progress) < 0.005f) {
                return
            }
            if (anim != null) {
                anim!!.cancel()
                anim = null
            }
            if (!animate) {
                progress = clamped
                updateArcColor()
                invalidate()
                return
            }
            anim = android.animation.ValueAnimator.ofFloat(progress, clamped)
            anim!!.setDuration(420L)
            anim!!.addUpdateListener({ a ->
                progress = (a.getAnimatedValue() as Float?)!!
                updateArcColor()
                invalidate()
            })
            anim!!.start()
        }

        protected override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            if (anim != null) {
                anim!!.cancel()
                anim = null
            }
        }

        private fun updateArcColor() {
            if (progress > 0.85f) {
                arcPaint.setColor(-0x78e8f)
            } else if (progress > 0.70f) {
                arcPaint.setColor(-0x440dc)
            } else {
                arcPaint.setColor(-0xcb2c67)
            }
        }

        protected override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val w = getWidth()
            val h = getHeight()
            if (w <= 0 || h <= 0) return
            val pad = trackPaint.getStrokeWidth() * 0.65f + 1f
            val size = Math.min(w, h) - pad * 2f
            val left = (w - size) * 0.5f
            val top = (h - size) * 0.5f
            arcRect.set(left, top, left + size, top + size)
            canvas.drawOval(arcRect, trackPaint)
            canvas.drawArc(arcRect, -90f, Math.max(6f, 360f * progress), false, arcPaint)
            val pct = Math.round(progress * 100f).toString() + "%"
            val fm = textPaint.getFontMetrics()
            val textY = h * 0.5f - (fm!!.ascent + fm.descent) * 0.5f
            canvas.drawText(pct, w * 0.5f, textY, textPaint)
        }
    }

    private fun formatRamBytes(bytes: Long): String {
        var bytes = bytes
        if (bytes < 0L) bytes = 0L
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
        }
        return (bytes / (1024L * 1024L)).toString() + " MB"
    }

    private fun createCleanupWidgetCard(host: MainActivity?): View {
        val card = createBaseGlassCard(host, -0xd22b41)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val head = LinearLayout(host)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)

        val dot = View(host)
        head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

        dot.setVisibility(View.GONE)
        val headerTitle =
            WidgetUi.heading(host, I18n.resourceString(host, R.string.widget_cleanup_title))
        val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(headerTitle, htlp)

        val freeBadgeTv = TextView(host)
        freeBadgeTv.setTextColor(-0x66000001)
        freeBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
        freeBadgeTv.setSingleLine(true)
        freeBadgeTv.setEllipsize(TextUtils.TruncateAt.END)
        head.addView(freeBadgeTv)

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

        val ring = RamRingView(host)
        val ringSize = dp(host, 46)
        mid.addView(ring, LinearLayout.LayoutParams(ringSize, ringSize))

        val infoCol = LinearLayout(host)
        infoCol.setOrientation(LinearLayout.VERTICAL)
        infoCol.setGravity(Gravity.CENTER_VERTICAL)
        val iclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        iclp.leftMargin = dp(host, 10)

        val usageTv = TextView(host)
        usageTv.setTextColor(Color.WHITE)
        usageTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        usageTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        usageTv.setSingleLine(true)
        usageTv.setEllipsize(TextUtils.TruncateAt.END)
        infoCol.addView(usageTv)

        val statusTv = TextView(host)
        statusTv.setTextColor(-0x44000001)
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        statusTv.setMaxLines(2)
        statusTv.setEllipsize(TextUtils.TruncateAt.END)
        val stlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        stlp.topMargin = dp(host, 2)
        infoCol.addView(statusTv, stlp)

        mid.addView(infoCol, iclp)
        col.addView(mid, mlp)

        card.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val isCleaning = booleanArrayOf(false)
        val statusOverrideUntilMs = longArrayOf(0L)

        val animateNextBind = booleanArrayOf(false)
        val bindRam =
            object : Runnable {
                public override fun run() {
                    val doAnim = animateNextBind[0]
                    animateNextBind[0] = false
                    try {
                        val am = host.getSystemService(android.app.ActivityManager::class.java)
                        if (am == null) return
                        val mi = android.app.ActivityManager.MemoryInfo()
                        am.getMemoryInfo(mi)
                        val total = Math.max(1L, mi.totalMem)
                        val avail = Math.max(0L, Math.min(total, mi.availMem))
                        val used = Math.max(0L, total - avail)
                        val frac = used.toFloat() / total.toFloat()
                        ring.setProgress(frac, doAnim)
                        val usageStr =
                            I18n.resourceString(
                                host,
                                R.string.widget_cleanup_used_of,
                                formatRamBytes(used),
                                formatRamBytes(total),
                            )
                        if (usageStr != usageTv.getText()!!.toString()) {
                            usageTv.setText(usageStr)
                        }
                        val freeStr =
                            I18n.resourceString(
                                host,
                                R.string.widget_cleanup_free_short,
                                formatRamBytes(avail),
                            )
                        if (freeStr != freeBadgeTv.getText()!!.toString()) {
                            freeBadgeTv.setText(freeStr)
                        }
                        if (
                            !isCleaning[0] && System.currentTimeMillis() >= statusOverrideUntilMs[0]
                        ) {
                            statusTv.setTextColor(-0x44000001)
                            val hintStr =
                                I18n.resourceString(host, R.string.widget_cleanup_tap_clean)
                            if (hintStr != statusTv.getText()!!.toString()) {
                                statusTv.setText(hintStr)
                            }
                        }
                    } catch (ignored: Throwable) {}
                }
            }

        // Initial non-animated bind so card draws crisp immediately
        try {
            val am = host.getSystemService(android.app.ActivityManager::class.java)
            if (am != null) {
                val mi = android.app.ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                val total = Math.max(1L, mi.totalMem)
                val avail = Math.max(0L, Math.min(total, mi.availMem))
                val used = Math.max(0L, total - avail)
                ring.setProgress(used.toFloat() / total.toFloat(), false)
                usageTv.setText(
                    I18n.resourceString(
                        host,
                        R.string.widget_cleanup_used_of,
                        formatRamBytes(used),
                        formatRamBytes(total),
                    )
                )
                freeBadgeTv.setText(
                    I18n.resourceString(
                        host,
                        R.string.widget_cleanup_free_short,
                        formatRamBytes(avail),
                    )
                )
                statusTv.setText(I18n.resourceString(host, R.string.widget_cleanup_tap_clean))
            }
        } catch (ignored: Throwable) {}

        registerCardRefresher(card, bindRam)
        sCleanupWidgetRefreshers.put(card, bindRam)

        val periodicTick =
            object : Runnable {
                public override fun run() {
                    if (!card.isAttachedToWindow()) return
                    if (
                        !isCleaning[0] &&
                            MainActivity.activeInstance != null &&
                            MainActivity.activeInstance!!.resumed
                    ) {
                        bindRam.run()
                    }
                    MAIN.postDelayed(this, 10000L)
                }
            }
        card.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    sCleanupWidgetRefreshers.put(card, bindRam)
                    MAIN.removeCallbacks(periodicTick)
                    MAIN.postDelayed(periodicTick, 10000L)
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    sCleanupWidgetRefreshers.remove(card)
                    MAIN.removeCallbacks(periodicTick)
                }
            }
        )

        card.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    if (isCleaning[0]) return
                    isCleaning[0] = true
                    Clicks.select(host)
                    statusTv.setTextColor(-0xa1152c)
                    statusTv.setText(I18n.resourceString(host, R.string.widget_cleanup_cleaning))

                    ControlPanelOverlay.cleanMemoryWithCallback(
                        host,
                        false,
                        object : ControlPanelOverlay.CleanCallback {
                            public override fun onCleaned(freedMb: Long) {
                                isCleaning[0] = false
                                val msg =
                                    if (freedMb > 0L)
                                        I18n.resourceString(
                                            host,
                                            R.string.widget_cleanup_freed_mb,
                                            freedMb.toInt(),
                                        )
                                    else
                                        I18n.resourceString(host, R.string.widget_cleanup_optimized)
                                statusOverrideUntilMs[0] = System.currentTimeMillis() + 4500L
                                statusTv.setTextColor(-0xcb2c67)
                                statusTv.setText(msg)
                                animateNextBind[0] = true
                                bindRam.run()
                                android.widget.Toast.makeText(
                                        host,
                                        msg,
                                        android.widget.Toast.LENGTH_SHORT,
                                    )
                                    .show()
                                MAIN.postDelayed(bindRam, 4600L)
                            }
                        },
                    )
                }
            }
        )

        return card
    }

    @Throws(Exception::class)
    private fun httpGet(urlStr: String?): String {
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
}
