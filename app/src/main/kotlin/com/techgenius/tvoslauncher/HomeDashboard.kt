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

    internal val PREF = "home_dashboard_prefs"
    internal val KEY_ENABLED = "dashboard_enabled"
    internal val KEY_SHOW_WHEN_NO_CW = "show_when_no_cw"
    internal val KEY_W_BIBLE = "widget_bible"
    internal val KEY_W_PRAYER = "widget_prayer"
    internal val KEY_W_FOOTBALL = "widget_football"
    internal val KEY_W_RELEASES = "widget_releases"
    internal val KEY_W_WEATHER = "widget_weather"
    internal val KEY_W_CRICKET = "widget_cricket"
    internal val KEY_W_NEWS = "widget_news"
    internal val KEY_W_TOP_MEDIA = "widget_top_media"
    internal val KEY_W_CINEMAS = "widget_now_in_cinemas"
    internal val KEY_W_NOTES = "widget_notes"
    internal val KEY_W_CALENDAR = "widget_calendar"
    internal val KEY_W_CLEANUP = "widget_cleanup"
    internal val KEY_WIDGET_ORDER = "widget_order"
    internal val KEY_ALL_DEFAULT_V2 = "widgets_all_default_v2"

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

    @Volatile internal var sMovingWidgetId: String? = null
    internal val sCleanupWidgetRefreshers = java.util.WeakHashMap<View?, Runnable?>()

    internal val KEY_PRAYER_METHOD = "prayer_method" // Default 13 (Diyanet / Turkey & region)
    internal val KEY_PRAYER_LOC_AUTO = "prayer_loc_auto"
    internal val KEY_PRAYER_LOC_NAME = "prayer_loc_name"
    internal val KEY_PRAYER_LOC_LAT = "prayer_loc_lat"
    internal val KEY_PRAYER_LOC_LON = "prayer_loc_lon"
    internal val KEY_PRAYER_CACHE_JSON = "prayer_cache_json"
    internal val KEY_PRAYER_CACHE_DAY = "prayer_cache_day"
    internal val KEY_PRAYER_CACHE_CITY = "prayer_cache_city"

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

    internal val KEY_FAV_TEAMS = "football_fav_teams"
    internal val KEY_FOOTBALL_LEAGUE = "football_league"
    internal val KEY_FOOTBALL_CACHE_JSON = "football_cache_json"
    internal val KEY_FOOTBALL_CACHE_TS = "football_cache_ts"

    internal val KEY_RELEASES_AUTO = "releases_countries_auto"
    internal val KEY_RELEASES_SET = "releases_countries_set"
    internal val KEY_RELEASES_CACHE_JSON = "releases_cache_json"
    internal val KEY_RELEASES_CACHE_SIG = "releases_cache_sig"
    internal val KEY_RELEASES_CACHE_TS = "releases_cache_ts"
    internal val KEY_NEWS_COUNTRY = "news_country"
    internal val KEY_NEWS_CACHE_JSON = "news_cache_json"
    internal val KEY_NEWS_CACHE_SIG = "news_cache_sig"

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

    internal val EXEC = Ui.newIdlePool(3, 20L, "dash-io")
    internal val NEWS_EXEC = Ui.newIdlePool(1, 20L, "dash-news")
    internal val MAIN = Handler(Looper.getMainLooper())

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

    internal val sLogoCache =
        object : android.util.LruCache<String?, Bitmap?>(3 * 1024) {
            protected override fun sizeOf(key: String?, value: Bitmap?): Int {
                if (value == null || value.isRecycled()) return 1
                return Math.max(1, value.getAllocationByteCount() / 1024)
            }
        }
    internal val sCardRefreshers = java.util.WeakHashMap<View?, Runnable?>()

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

    internal var sMemMatches: List<MatchItem?> = ArrayList<MatchItem?>()

    // ESPN's site API stopped accepting a date *range* ("dates=YYYYMMDD-YYYYMMDD"): every league
    // now
    // answers HTTP 400 "Failed to get events endpoint." for it, so the widget never received
    // matches.
    // A single day ("dates=YYYYMMDD") and no dates param (the league's current window) still work.
    internal val FOOTBALL_DAYS_AHEAD = 7

    // -------------------------------------------------------------------------
    // WIDGET 3: LATEST RELEASES / POPULAR CARD
    // -------------------------------------------------------------------------
    internal var sReleaseIdx = 0

    internal var sMemCricket: List<CricketMatch?> = ArrayList<CricketMatch?>()
    internal var sCricketLastTs = 0L

    @Volatile internal var sMemNews: List<NewsHeadline?> = ArrayList<NewsHeadline?>()
    @Volatile internal var sNewsLastTs = 0L
    @Volatile internal var sNewsSig: String? = ""
    internal var sNewsIdx = 0
    internal val NEWS_LOCK = Any()
    internal var sNewsFetchInFlight = false
    internal val sNewsPendingCallbacks = ArrayList<Runnable?>()
    internal var sNewsRetryAttempt = 0
    internal var sNewsRetryTask: Runnable? = null
    internal val NEWS_BOOT_RETRY_MS = longArrayOf(2000L, 3500L, 5000L, 8000L, 12000L)

    // -------------------------------------------------------------------------
    // WIDGET 7: TOP MOVIES / WEB SERIES CARD
    // -------------------------------------------------------------------------
    internal var sMemTopMedia: List<Suggestions.Item?> = ArrayList<Suggestions.Item?>()
    internal var sTopMediaLastTs = 0L
    internal var sTopMediaIdx = 0

    // -------------------------------------------------------------------------
    // WIDGET: NOW IN CINEMAS (data in NowInCinemas.java)
    // -------------------------------------------------------------------------

    /** Empty results are not asked again for this long (per country/language/source). */
    @Volatile internal var sCinemaEmptySig: String? = null
    @Volatile internal var sCinemaEmptyTs = 0L
    @Volatile internal var sCinemaEmptyFailed = false

    internal var sActiveDialog: Dialog? = null

    fun interface ReleasesCallback {
        fun onResult(items: List<Suggestions.Item?>?)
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

    fun interface PrayerCallback {
        fun onResult(data: PrayerData?)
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

    fun interface FootballCallback {
        fun onResult(matches: List<MatchItem?>?)
    }

    // =========================================================================
    // 3. DASHBOARD ROW UI BUILDER
    // =========================================================================

    internal fun dp(c: Context, v: Int): Int {
        return Math.round(v * c.getResources()!!.getDisplayMetrics()!!.density)
    }

    interface NavBridge {
        fun onFocusUp()

        fun onFocusDown()

        fun onOpenWeather()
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
            LiquidGlass(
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

    // -------------------------------------------------------------------------
    // WIDGET 6: LIVE NEWS CARD
    // -------------------------------------------------------------------------
    class NewsHeadline {
        var title: String? = ""
        var source: String? = ""
        var pubDate: String? = ""
    }

    /** Delivers the films (possibly empty, never "still loading") on the main thread. */
    fun interface CinemasCallback {
        fun onResult(films: List<NowInCinemas.Film?>?, failed: Boolean)
    }

    // -------------------------------------------------------------------------
    // WIDGET 11: RAM CLEANUP & USAGE CARD
    // -------------------------------------------------------------------------
    internal class RamRingView(c: Context?) : View(c) {
        internal val trackPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val arcPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val arcRect = android.graphics.RectF()
        internal var progress = 0f // 0..1
        internal var anim: android.animation.ValueAnimator? = null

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

        internal fun updateArcColor() {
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

}
