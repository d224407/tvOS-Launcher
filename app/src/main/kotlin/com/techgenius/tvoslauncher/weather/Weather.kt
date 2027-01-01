package com.techgenius.tvoslauncher.weather

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.fetchPrayerTimes
import com.techgenius.tvoslauncher.dashboard.invalidatePrayerCache
import com.techgenius.tvoslauncher.dashboard.isPrayerLocationAuto
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.ui.I18n
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

/**
 * Current weather and a 5-day forecast from free services that need no key: Open-Meteo, MET Norway
 * (Yr) and wttr.in. The chosen source is tried first and the others are fallbacks. The location
 * comes from the internet address (ipapi.co, ipwho.is, geojs.io) unless a city is chosen in
 * Settings. Every source is stored in one format, cached, and refreshed on a schedule (every 15
 * minutes by default).
 */
object Weather {
    val PREFS = "weather"
    val K_ENABLED = "enabled"
    val K_UNITS = "units"
    val K_PLACE = "place"
    val K_LAT = "lat"
    val K_LON = "lon"
    val K_MANUAL = "manual"
    val K_SOURCE = "source"
    val K_REFRESH = "refresh_min"
    val K_CACHE = "cache2"
    val K_CACHE_AT = "cache_at"
    val K_CACHE_KEY = "cache_key"
    val SRC_OPEN_METEO = "openmeteo"
    val SRC_MET = "met"
    val SRC_WTTR = "wttr"
    val SOURCES: Array<String?> = arrayOf<String?>(SRC_OPEN_METEO, SRC_MET, SRC_WTTR)
    val REFRESH_CHOICES: IntArray = intArrayOf(10, 15, 30, 60)
    val UA = "tvOSLauncher/2.0 (Android TV launcher)"

    private var busy: Boolean = false

    val ICON_SUN = 0
    val ICON_PARTLY = 1
    val ICON_CLOUD = 2
    val ICON_RAIN = 3
    val ICON_SNOW = 4
    val ICON_STORM = 5

    fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun enabled(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean(K_ENABLED, true)
    }

    /** "c" or "f"; default to "c" (Celsius) unless explicitly set to "f". */
    fun units(c: Context?): String {
        val u = prefs(c!!)!!.getString(K_UNITS, "c")
        if (u == "c" || u == "f") return u
        val cc = Locale.getDefault().getCountry()
        return if (cc == "US" || cc == "LR" || cc == "MM") "f" else "c"
    }

    fun manual(c: Context?): Boolean {
        return prefs(c!!)!!.getBoolean(K_MANUAL, false)
    }

    fun place(c: Context?): String? {
        return prefs(c!!)!!.getString(K_PLACE, "")
    }

    fun source(c: Context?): String? {
        return prefs(c!!)!!.getString(K_SOURCE, SRC_OPEN_METEO)
    }

    fun sourceName(s: String): String {
        return if (s == SRC_MET) "MET Norway" else if (s == SRC_WTTR) "wttr.in" else "Open-Meteo"
    }

    /** Minutes between updates (15 by default). */
    fun refreshMinutes(c: Context?): Int {
        return prefs(c!!)!!.getInt(K_REFRESH, 15)
    }

    /** Settings changed: clear cache so the next refresh fetches immediately in the new unit. */
    fun changed(c: Context?) {
        prefs(c!!)!!.edit()!!.remove(K_CACHE_AT)!!.remove(K_CACHE)!!.remove(K_CACHE_KEY)!!.apply()
    }

    // ---------------------------------------------------------------- data

    class Hour {
        var time: Long = 0
        var temp: Int = 0
        var code: Int = 0
        var day: Boolean = false
        var label: String? = null
    }

    class Day {
        var date: String? = null
        var label: String? = null
        var code: Int = 0
        var max: Int = 0
        var min: Int = 0
        var rain = -1
    }

    class Data {
        var place: String? = ""
        var source: String? = SRC_OPEN_METEO
        var windUnit: String? = "km/h"
        var fetchedAt: Long = 0
        var temp: Int = 0
        var feels: Int = 0
        var code: Int = 0
        var humidity: Int = 0
        var wind: Int = 0
        var max: Int = 0
        var min: Int = 0
        var day = true
        val hours: MutableList<Hour?> = ArrayList<Hour?>()
        val days: MutableList<Day?> = ArrayList<Day?>()

        @Throws(Exception::class)
        fun toJson(): JSONObject {
            val j = JSONObject()
            j.put("place", place)
                .put("source", source)
                .put("windUnit", windUnit)
                .put("fetchedAt", fetchedAt)
                .put("temp", temp)
                .put("feels", feels)
                .put("code", code)
                .put("humidity", humidity)
                .put("wind", wind)
                .put("day", day)
            val h = JSONArray()
            for (x in hours) {
                h.put(
                    JSONObject()
                        .put("t", x!!.time)
                        .put("temp", x.temp)
                        .put("code", x.code)
                        .put("day", x.day)
                )
            }
            val d = JSONArray()
            for (x in days) {
                d.put(
                    JSONObject()
                        .put("date", x!!.date)
                        .put("code", x.code)
                        .put("max", x.max)
                        .put("min", x.min)
                        .put("rain", x.rain)
                )
            }
            return j.put("hours", h).put("days", d)
        }

        companion object {

            @Throws(Exception::class)
            fun fromJson(j: JSONObject): Data {
                val d = Data()
                d.place = j.optString("place")
                d.source = j.optString("source", SRC_OPEN_METEO)
                d.windUnit = j.optString("windUnit", "km/h")
                d.fetchedAt = j.optLong("fetchedAt")
                d.temp = j.getInt("temp")
                d.feels = j.optInt("feels", d.temp)
                d.code = j.getInt("code")
                d.humidity = j.optInt("humidity")
                d.wind = j.optInt("wind")
                d.day = j.optBoolean("day", true)
                val h = j.getJSONArray("hours")
                for (i in 0 until h.length()) {
                    val o = h.getJSONObject(i)
                    val x = Hour()
                    x.time = o!!.getLong("t")
                    x.temp = o.getInt("temp")
                    x.code = o.getInt("code")
                    x.day = o.optBoolean("day", true)
                    d.hours.add(x)
                }
                val a = j.getJSONArray("days")
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    val x = Day()
                    x.date = o!!.getString("date")
                    x.code = o.getInt("code")
                    x.max = o.getInt("max")
                    x.min = o.getInt("min")
                    x.rain = o.optInt("rain", -1)
                    d.days.add(x)
                }
                return d
            }
        }
    }

    /**
     * The cached forecast ready to show: hours from the current hour ("Now" first), days from today
     * ("Today" first), and today's high/low. Null when nothing has loaded yet.
     */
    fun cached(c: Context?): Data? {
        val raw = prefs(c!!)!!.getString(K_CACHE, null)
        if (raw == null) return null
        try {
            return present(c, Data.fromJson(JSONObject(raw)))
        } catch (e: Exception) {
            return null
        }
    }

    @Throws(Exception::class)
    private fun present(c: Context?, src: Data): Data {
        val d = Data.fromJson(src.toJson())
        d.hours.clear()
        d.days.clear()
        val hourStart = localHourStart()
        val hourFmt =
            SimpleDateFormat(
                if (android.text.format.DateFormat.is24HourFormat(c)) "HH" else "h a",
                I18n.locale(c),
            )
        for (h in src.hours) {
            if (h!!.time < hourStart || d.hours.size >= 6) continue
            if (d.hours.isEmpty()) {
                h.label = I18n.resourceString(c, R.string.text_now)
                h.temp = d.temp
                h.code = d.code
                h.day = d.day
            } else {
                h.label = hourFmt.format(Date(h.time)).replace(" ", "").uppercase(I18n.locale(c))
            }
            d.hours.add(h)
        }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayFmt = SimpleDateFormat("EEE", I18n.locale(c))
        for (x in src.days) {
            if (x!!.date!!.compareTo(today) < 0 || d.days.size >= 5) continue
            x.label =
                if (d.days.isEmpty()) I18n.resourceString(c, R.string.text_today)
                else dayFmt.format(ymd.parse(x.date!!)!!)
            d.days.add(x)
        }
        if (!d.days.isEmpty()) {
            d.max = Math.max(d.days.get(0)!!.max, d.temp)
            d.min = Math.min(d.days.get(0)!!.min, d.temp)
        } else {
            d.min = d.temp
            d.max = d.min
        }
        return d
    }

    fun stale(c: Context?): Boolean {
        val p = prefs(c!!)
        return (System.currentTimeMillis() - p!!.getLong(K_CACHE_AT, 0) >
            refreshMinutes(c) * 60000L || key(c) != p.getString(K_CACHE_KEY, ""))
    }

    private fun key(c: Context?): String {
        return units(c) +
            "|" +
            source(c) +
            (if (manual(c))
                "|" + prefs(c!!)!!.getFloat(K_LAT, 0f) + "," + prefs(c)!!.getFloat(K_LON, 0f)
            else "|auto")
    }

    /** Fetches in the background when the cache is due; `done` runs on the main thread. */
    fun refresh(ctx: Context, force: Boolean, done: Runnable?) {
        val c = ctx.getApplicationContext()
        if (!enabled(c) || busy || (!force && !stale(c))) return
        busy = true
        val main = Handler(Looper.getMainLooper())
        Thread({
                try {
                    val p = prefs(c!!)
                    val lat: Double
                    val lon: Double
                    val place: String?
                    if (manual(c)) {
                        lat = p!!.getFloat(K_LAT, 0f).toDouble()
                        lon = p.getFloat(K_LON, 0f).toDouble()
                        place = p.getString(K_PLACE, "")
                    } else {
                        val ll = DoubleArray(2)
                        place = locate(ll)
                        lat = ll[0]
                        lon = ll[1]
                    }
                    val f = units(c) == "f"
                    // The chosen source first, then the others.
                    val order = ArrayList<String?>()
                    order.add(source(c))
                    for (s in SOURCES) if (!order.contains(s)) order.add(s)
                    var d: Data? = null
                    for (s in order) {
                        try {
                            d =
                                if (s == SRC_MET) fetchMet(lat, lon, f)
                                else if (s == SRC_WTTR) fetchWttr(lat, lon, f)
                                else fetchOpenMeteo(lat, lon, f)
                            d.source = s
                            break
                        } catch (ignored: Exception) {
                            // try the next source
                        }
                    }
                    if (d != null) {
                        if (!place!!.isEmpty() || d.place!!.isEmpty()) d.place = place
                        d.fetchedAt = System.currentTimeMillis()
                        p!!
                            .edit()!!
                            .putString(K_CACHE, d.toJson().toString())!!
                            .putString(K_PLACE, d.place)!!
                            .putLong(K_CACHE_AT, d.fetchedAt)!!
                            .putString(K_CACHE_KEY, key(c))!!
                            .apply()
                    }
                } catch (ignored: Exception) {
                    // Keep showing the last forecast.
                }

                main.post({
                    busy = false
                    if (done != null) done.run()
                })
            })
            .start()
    }

    // ---------------------------------------------------------------- sources

    /** Open-Meteo: hourly and daily forecast in the place's own time zone. */
    @Throws(Exception::class)
    private fun fetchOpenMeteo(lat: Double, lon: Double, f: Boolean): Data {
        val j =
            JSONObject(
                get(
                    ("https://api.open-meteo.com/v1/forecast?latitude=" +
                        lat +
                        "&longitude=" +
                        lon +
                        "&current=temperature_2m,apparent_temperature,weather_code,is_day,relative_humidity_2m,wind_speed_10m" +
                        "&hourly=temperature_2m,weather_code,is_day" +
                        "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
                        "&timezone=auto&forecast_days=6&forecast_hours=24" +
                        (if (f) "&temperature_unit=fahrenheit&wind_speed_unit=mph" else ""))
                )
            )
        val d = Data()
        d.windUnit = if (f) "mph" else "km/h"
        val cur = j.getJSONObject("current")
        d.temp = round(cur.getDouble("temperature_2m"))
        d.feels = round(cur.getDouble("apparent_temperature"))
        d.code = cur.getInt("weather_code")
        d.day = cur.optInt("is_day", 1) == 1
        d.humidity = cur.optInt("relative_humidity_2m")
        d.wind = round(cur.optDouble("wind_speed_10m", 0.0))
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US)
        iso.setTimeZone(TimeZone.getTimeZone(j.optString("timezone", "UTC"))!!)
        val h = j.getJSONObject("hourly")
        val ht = h.getJSONArray("time")
        for (i in 0 until ht.length()) {
            val x = Hour()
            x.time = iso.parse(ht.getString(i)!!)!!.getTime()
            x.temp = round(h.getJSONArray("temperature_2m").getDouble(i))
            x.code = h.getJSONArray("weather_code").getInt(i)
            x.day = h.getJSONArray("is_day").getInt(i) == 1
            d.hours.add(x)
        }
        val dl = j.getJSONObject("daily")
        val dt = dl.getJSONArray("time")
        val rain = dl.optJSONArray("precipitation_probability_max")
        for (i in 0 until dt.length()) {
            val x = Day()
            x.date = dt.getString(i)
            x.code = dl.getJSONArray("weather_code").getInt(i)
            x.max = round(dl.getJSONArray("temperature_2m_max").getDouble(i))
            x.min = round(dl.getJSONArray("temperature_2m_min").getDouble(i))
            x.rain = if (rain == null || rain.isNull(i)) -1 else rain.getInt(i)
            d.days.add(x)
        }
        return d
    }

    /**
     * MET Norway (Yr) Locationforecast: UTC time series in \u00b0C and m/s; days grouped locally.
     */
    @Throws(Exception::class)
    private fun fetchMet(lat: Double, lon: Double, f: Boolean): Data {
        val j =
            JSONObject(
                get(
                    String.format(
                        Locale.US,
                        "https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=%.4f&lon=%.4f",
                        lat,
                        lon,
                    )
                )
            )
        val ts = j.getJSONObject("properties").getJSONArray("timeseries")
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        iso.setTimeZone(TimeZone.getTimeZone("UTC")!!)
        val ymd = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val d = Data()
        d.windUnit = if (f) "mph" else "km/h"
        val now = System.currentTimeMillis()
        val days = LinkedHashMap<String?, Day?>()
        val noonGap = LinkedHashMap<String?, Long?>()
        var first = true
        for (i in 0 until ts.length()) {
            val e = ts.getJSONObject(i)
            val t = iso.parse(e!!.getString("time"))!!.getTime()
            val data = e.getJSONObject("data")
            val inst = data.getJSONObject("instant").getJSONObject("details")
            val c = inst.getDouble("air_temperature")
            var sym = symbol(data, "next_1_hours")
            if (sym == null) sym = symbol(data, "next_6_hours")
            if (first && t <= now + 3600000L) {
                val ws = inst.optDouble("wind_speed", 0.0)
                val rh = inst.optDouble("relative_humidity", 50.0)
                d.temp = temp(c, f)
                d.feels = temp(apparent(c, rh, ws), f)
                d.humidity = Math.round(rh).toInt()
                d.wind = Math.round(if (f) ws * 2.237 else ws * 3.6).toInt()
                d.code = metCode(sym)
                d.day = sym == null || !sym.contains("night")
                first = false
            }
            if (t >= now - 3600000L && t <= now + 24 * 3600000L && data.has("next_1_hours")) {
                val x = Hour()
                x.time = t
                x.temp = temp(c, f)
                x.code = metCode(sym)
                x.day = sym == null || !sym.contains("night")
                d.hours.add(x)
            }
            val date = ymd.format(Date(t))
            var day = days.get(date)
            if (day == null) {
                day = Day()
                day.date = date
                day.max = Integer.MIN_VALUE
                day.min = Integer.MAX_VALUE
                day.code = 3
                days.put(date, day)
            }
            day.max = Math.max(day.max, temp(c, f))
            day.min = Math.min(day.min, temp(c, f))
            // The day's weather: the symbol nearest midday.
            val cal = Calendar.getInstance()
            cal.setTimeInMillis(t)
            val gap = Math.abs(cal.get(Calendar.HOUR_OF_DAY) - 12).toLong()
            val best = noonGap.get(date)
            var daySym = symbol(data, "next_6_hours")
            if (daySym == null) daySym = sym
            if (daySym != null && (best == null || gap < best)) {
                noonGap.put(date, gap)
                day.code = metCode(daySym)
            }
        }
        if (first) throw Exception("No current data")
        d.days.addAll(days.values)
        return d
    }

    /** wttr.in JSON: current conditions and 3 days in 3-hour steps, local time. */
    @Throws(Exception::class)
    private fun fetchWttr(lat: Double, lon: Double, f: Boolean): Data {
        val j =
            JSONObject(
                get(String.format(Locale.US, "https://wttr.in/%.4f,%.4f?format=j1", lat, lon))
            )
        val cur = j.getJSONArray("current_condition").getJSONObject(0)
        val d = Data()
        d.windUnit = if (f) "mph" else "km/h"
        d.temp = cur!!.getInt(if (f) "temp_F" else "temp_C")
        d.feels = cur.optInt(if (f) "FeelsLikeF" else "FeelsLikeC", d.temp)
        d.humidity = cur.optInt("humidity")
        d.wind = cur.optInt(if (f) "windspeedMiles" else "windspeedKmph")
        d.code = wwoCode(cur.optInt("weatherCode", 116))
        val hourNow = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        d.day = hourNow >= 6 && hourNow < 18
        try {
            d.place =
                j.getJSONArray("nearest_area")
                    .getJSONObject(0)!!
                    .getJSONArray("areaName")
                    .getJSONObject(0)!!
                    .getString("value")
        } catch (ignored: Exception) {
            // no area name
        }

        val local = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US)
        val w = j.getJSONArray("weather")
        for (i in 0 until w.length()) {
            val o = w.getJSONObject(i)
            val x = Day()
            x.date = o!!.getString("date")
            x.max = o.getInt(if (f) "maxtempF" else "maxtempC")
            x.min = o.getInt(if (f) "mintempF" else "mintempC")
            val hr = o.getJSONArray("hourly")
            x.code = 3
            x.rain = 0
            for (k in 0 until hr.length()) {
                val h = hr.getJSONObject(k)
                val hhmm = h!!.getInt("time")
                val code = wwoCode(h.optInt("weatherCode", 116))
                if (hhmm == 1200) x.code = code
                x.rain = Math.max(x.rain, h.optInt("chanceofrain", 0))
                val hour = Hour()
                hour.time =
                    local.parse(x.date + " " + String.format(Locale.US, "%04d", hhmm))!!.getTime()
                hour.temp = h.getInt(if (f) "tempF" else "tempC")
                hour.code = code
                hour.day = hhmm >= 600 && hhmm < 1800
                d.hours.add(hour)
            }
            d.days.add(x)
        }
        // 3-hour steps: keep the step containing now as the first hour.
        val now = System.currentTimeMillis()
        val keep = ArrayList<Hour?>()
        for (h in d.hours) if (h!!.time + 3 * 3600000L > now) keep.add(h)
        if (!keep.isEmpty()) keep.get(0)!!.time = Math.max(keep.get(0)!!.time, localHourStart())
        d.hours.clear()
        d.hours.addAll(keep)
        return d
    }

    private fun symbol(data: JSONObject, period: String?): String? {
        val p = data.optJSONObject(period)
        if (p == null || p.optJSONObject("summary") == null) return null
        return p.optJSONObject("summary")!!.optString("symbol_code", null!!)
    }

    /** MET Norway symbol \u2192 WMO weather code. */
    fun metCode(sym: String?): Int {
        if (sym == null) return 3
        val s = sym.replace("_day", "").replace("_night", "").replace("_polartwilight", "")
        if (s.contains("thunder")) return 95
        if (s.contains("snow"))
            return if (s.startsWith("heavy")) 75 else if (s.startsWith("light")) 71 else 73
        if (s.contains("sleet")) return 66
        if (s.contains("rain")) {
            if (s.contains("showers")) return if (s.startsWith("heavy")) 82 else 80
            return if (s.startsWith("heavy")) 65 else if (s.startsWith("light")) 61 else 63
        }
        when (s) {
            "clearsky" -> return 0
            "fair" -> return 1
            "partlycloudy" -> return 2
            "fog" -> return 45
            else -> return 3
        }
    }

    /** World Weather Online code (used by wttr.in) \u2192 WMO weather code. */
    fun wwoCode(c: Int): Int {
        when (c) {
            113 -> return 0
            116 -> return 2
            143,
            248,
            260 -> return 45
            176,
            263,
            266,
            293,
            296,
            353 -> return 61
            299,
            302,
            356 -> return 63
            305,
            308,
            359 -> return 65
            179,
            227,
            323,
            326,
            368 -> return 71
            329,
            332,
            335,
            371 -> return 73
            230,
            338,
            392,
            395 -> return 75
            182,
            185,
            281,
            284,
            311,
            314,
            317,
            320,
            350,
            362,
            365,
            374,
            377 -> return 66
            200,
            386,
            389 -> return 95
            else -> return 3
        }
    }

    /**
     * Apparent temperature (Australian BoM formula), \u00b0C from \u00b0C, % humidity and m/s wind.
     */
    fun apparent(t: Double, rh: Double, ws: Double): Double {
        val e = rh / 100 * 6.105 * Math.exp(17.27 * t / (237.7 + t))
        return t + 0.33 * e - 0.70 * ws - 4.00
    }

    /** Start of the current hour in local time (half-hour time zones such as India included). */
    fun localHourStart(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.getTimeInMillis()
    }

    private fun temp(celsius: Double, f: Boolean): Int {
        return round(if (f) celsius * 9 / 5 + 32 else celsius)
    }

    private fun round(v: Double): Int {
        return Math.round(v).toInt()
    }

    // ---------------------------------------------------------------- location

    /** Approximate location from the internet address; returns the city name. */
    @Throws(Exception::class)
    private fun locate(out: DoubleArray?): String {
        val services =
            arrayOf<String?>(
                "https://ipapi.co/json/",
                "https://ipwho.is/",
                "https://get.geojs.io/v1/ip/geo.json",
            )
        var last: Exception? = null
        for (url in services) {
            try {
                val j = JSONObject(get(url))
                if (!j.has("latitude") || j.optBoolean("error") || !j.optBoolean("success", true))
                    continue
                out!![0] = java.lang.Double.parseDouble(j.getString("latitude"))
                out[1] = java.lang.Double.parseDouble(j.getString("longitude"))
                return j.optString("city", "")
            } catch (e: Exception) {
                last = e
            }
        }
        throw if (last != null) last else Exception("No location")
    }

    class Place {
        var name: String? = null
        var detail: String? = null
        var lat: Double = 0.toDouble()
        var lon: Double = 0.toDouble()
    }

    /** City search for Settings (Open-Meteo geocoding). Call off the main thread. */
    @Throws(Exception::class)
    fun search(q: String): List<Place?> {
        val j =
            JSONObject(
                get(
                    ("https://geocoding-api.open-meteo.com/v1/search?count=8&language=en&name=" +
                        URLEncoder.encode(q.trim({ it <= ' ' }), "UTF-8")!!)
                )
            )
        val out = ArrayList<Place?>()
        val a = j.optJSONArray("results")
        if (a == null) return out
        for (i in 0 until a.length()) {
            val r = a.getJSONObject(i)
            val pl = Place()
            pl.name = r!!.optString("name")
            val d = StringBuilder()
            for (k in arrayOf<String?>("admin1", "country")) {
                val v = r.optString(k, "")
                if (!v.isEmpty()) d.append(if (d.length > 0) ", " else "").append(v)
            }
            pl.detail = d.toString()
            pl.lat = r.getDouble("latitude")
            pl.lon = r.getDouble("longitude")
            out.add(pl)
        }
        return out
    }

    fun setPlace(c: Context?, pl: Place?) {
        val e = prefs(c!!)!!.edit()
        if (pl == null) e!!.putBoolean(K_MANUAL, false)
        else
            e!!
                .putBoolean(K_MANUAL, true)!!
                .putString(K_PLACE, pl.name)!!
                .putFloat(K_LAT, pl.lat.toFloat())!!
                .putFloat(K_LON, pl.lon.toFloat())
        e.remove(K_CACHE_AT)!!.apply()
        if (HomeDashboard.isPrayerLocationAuto(c)) {
            HomeDashboard.invalidatePrayerCache(c)
            HomeDashboard.fetchPrayerTimes(c, true, null)
        }
    }

    /** WMO weather code -> short description, as Apple Weather words it. */
    fun describe(c: Context?, code: Int, day: Boolean): String? {
        val description: Int
        when (code) {
            0 ->
                description =
                    if (day) R.string.weather_condition_sunny else R.string.weather_condition_clear
            1 ->
                description =
                    if (day) R.string.weather_condition_mostly_sunny
                    else R.string.weather_condition_mostly_clear
            2 -> description = R.string.weather_condition_partly_cloudy
            3 -> description = R.string.weather_condition_cloudy
            45,
            48 -> description = R.string.weather_condition_foggy
            51,
            53,
            55,
            56,
            57 -> description = R.string.weather_condition_drizzle
            61,
            63,
            80,
            81 -> description = R.string.weather_condition_rain
            65,
            82 -> description = R.string.weather_condition_heavy_rain
            66,
            67 -> description = R.string.weather_condition_sleet
            71,
            73,
            75,
            77,
            85,
            86 -> description = R.string.weather_condition_snow
            95,
            96,
            99 -> description = R.string.weather_condition_thunderstorms
            else -> return ""
        }
        return I18n.resourceString(c, description)
    }

    @Throws(Exception::class)
    private fun get(url: String?): String {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(8000)
        con.setReadTimeout(10000)
        con.setRequestProperty("User-Agent", UA)
        try {
            con.getInputStream()!!.use({ `in` ->
                val out = ByteArrayOutputStream()
                val b = ByteArray(8192)
                var n: Int
                while (`in`.read(b).also { n = it } > 0) out.write(b, 0, n)
                return out.toString("UTF-8")
            })
        } finally {
            con.disconnect()
        }
    }

    fun iconType(code: Int): Int {
        when (code) {
            0,
            1 -> return ICON_SUN
            2 -> return ICON_PARTLY
            3,
            45,
            48 -> return ICON_CLOUD
            51,
            53,
            55,
            56,
            57,
            61,
            63,
            65,
            80,
            81,
            82 -> return ICON_RAIN
            66,
            67,
            71,
            73,
            75,
            77,
            85,
            86 -> return ICON_SNOW
            95,
            96,
            99 -> return ICON_STORM
            else -> return ICON_PARTLY
        }
    }

    fun formatTemp(c: Context?, temp: Int): String {
        return temp.toString() + "°"
    }

    fun codeText(c: Context?, code: Int): String? {
        return describe(c, code, true)
    }

    class WeatherIconView(c: Context?) : android.view.View(c) {
        private var type = ICON_PARTLY
        private val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

        fun setType(t: Int) {
            this.type = t
            invalidate()
        }

        protected override fun onDraw(cv: android.graphics.Canvas) {
            super.onDraw(cv)
            val w = getWidth().toFloat()
            val h = getHeight().toFloat()
            if (w <= 0 || h <= 0) return
            val cx = w * 0.5f
            val cy = h * 0.5f
            val r = Math.min(w, h) * 0.28f
            p.setStyle(android.graphics.Paint.Style.FILL)
            if (type == ICON_SUN) {
                p.setColor(-0x3400)
                cv.drawCircle(cx, cy, r * 1.15f, p)
            } else if (type == ICON_PARTLY) {
                p.setColor(-0x3400)
                cv.drawCircle(cx - r * 0.35f, cy - r * 0.25f, r * 0.85f, p)
                p.setColor(-0x1a1815)
                cv.drawRoundRect(
                    cx - r * 0.9f,
                    cy - r * 0.1f,
                    cx + r * 1.1f,
                    cy + r * 0.85f,
                    r * 0.5f,
                    r * 0.5f,
                    p,
                )
            } else {
                p.setColor(if (type == ICON_STORM) -0x635c51 else -0x1a1815)
                cv.drawRoundRect(
                    cx - r * 1.05f,
                    cy - r * 0.45f,
                    cx + r * 1.05f,
                    cy + r * 0.45f,
                    r * 0.5f,
                    r * 0.5f,
                    p,
                )
                cv.drawCircle(cx - r * 0.3f, cy - r * 0.35f, r * 0.55f, p)
                cv.drawCircle(cx + r * 0.3f, cy - r * 0.25f, r * 0.45f, p)
                if (type == ICON_RAIN || type == ICON_STORM) {
                    p.setColor(if (type == ICON_STORM) -0x440dc else -0xc74208)
                    p.setStrokeWidth(Math.max(2f, r * 0.18f))
                    cv.drawLine(cx - r * 0.4f, cy + r * 0.55f, cx - r * 0.55f, cy + r * 1.0f, p)
                    cv.drawLine(cx + r * 0.1f, cy + r * 0.55f, cx - r * 0.05f, cy + r * 1.0f, p)
                    cv.drawLine(cx + r * 0.6f, cy + r * 0.55f, cx + r * 0.45f, cy + r * 1.0f, p)
                } else if (type == ICON_SNOW) {
                    p.setColor(-0x1)
                    cv.drawCircle(cx - r * 0.4f, cy + r * 0.78f, r * 0.15f, p)
                    cv.drawCircle(cx + r * 0.1f, cy + r * 0.82f, r * 0.15f, p)
                    cv.drawCircle(cx + r * 0.6f, cy + r * 0.78f, r * 0.15f, p)
                }
            }
        }
    }
}
