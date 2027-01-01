package com.techgenius.tvoslauncher.media

import android.content.Context
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.weather.Weather
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.HashSet
import java.util.Locale
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * News for the top shelf from Indian newsrooms' RSS feeds, which carry a large image per story
 * (free, no key): India, Local (the city from the internet address or the city chosen for weather)
 * and World stories mixed together. Each story becomes a carousel item \u2014 headline, summary,
 * image, section, source and age (no button: stories are read on the shelf).
 */
object News {
    val K_SOURCES = "news_sources"
    val INDIA = "india"
    val LOCAL = "local"
    val WORLD = "world"
    val SECTIONS: Array<String?> = arrayOf<String?>(INDIA, LOCAL, WORLD)

    val SOURCES: MutableList<Source?> = ArrayList<Source?>()

    /** Times of India city feed ids (each checked against the feed's own title). */
    val TOI_CITIES: MutableMap<String?, String?> = java.util.HashMap<String?, String?>()

    val K_REFRESH = "news_refresh_min"
    val REFRESH_CHOICES: IntArray = intArrayOf(15, 30, 60)

    /** A newsroom and its feed for each section ({city} is the local city's slug; null = none). */
    class Source(
        val id: String?,
        val name: String?,
        val india: String?,
        val world: String?,
        val local: String?,
    )

    init {
        val ids =
            arrayOf<Array<String?>?>(
                arrayOf<String?>("delhi", "-2128839596"),
                arrayOf<String?>("mumbai", "-2128838597"),
                arrayOf<String?>("bengaluru", "-2128833038"),
                arrayOf<String?>("chennai", "2950623"),
                arrayOf<String?>("kolkata", "-2128830821"),
                arrayOf<String?>("hyderabad", "-2128816011"),
                arrayOf<String?>("pune", "-2128821991"),
                arrayOf<String?>("ahmedabad", "-2128821153"),
                arrayOf<String?>("lucknow", "-2128819658"),
                arrayOf<String?>("chandigarh", "-2128816762"),
                arrayOf<String?>("jaipur", "3012544"),
                arrayOf<String?>("patna", "-2128817995"),
                arrayOf<String?>("noida", "8021716"),
                arrayOf<String?>("gurugram", "6547154"),
                arrayOf<String?>("nagpur", "442002"),
                arrayOf<String?>("thiruvananthapuram", "878156304"),
            )
        for (e in ids) TOI_CITIES.put(e!![0], e[1])
        SOURCES.add(
            Source(
                "toi",
                "Times of India",
                "https://timesofindia.indiatimes.com/rssfeeds/-2128936835.cms",
                "https://timesofindia.indiatimes.com/rssfeeds/296589292.cms",
                "https://timesofindia.indiatimes.com/rssfeeds/{toi}.cms",
            )
        )
        SOURCES.add(
            Source(
                "ht",
                "Hindustan Times",
                "https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml",
                "https://www.hindustantimes.com/feeds/rss/world-news/rssfeed.xml",
                "https://www.hindustantimes.com/feeds/rss/cities/{ht}-news/rssfeed.xml",
            )
        )
        SOURCES.add(
            Source(
                "ie",
                "The Indian Express",
                "https://indianexpress.com/section/india/feed/",
                "https://indianexpress.com/section/world/feed/",
                "https://indianexpress.com/section/cities/{ie}/feed/",
            )
        )
        SOURCES.add(
            Source(
                "indiatoday",
                "India Today",
                "https://www.indiatoday.in/rss/1206578",
                "https://www.indiatoday.in/rss/1206577",
                null,
            )
        )
        SOURCES.add(
            Source(
                "news18",
                "News18",
                "https://www.news18.com/commonfeeds/v1/eng/rss/india.xml",
                "https://www.news18.com/commonfeeds/v1/eng/rss/world.xml",
                null,
            )
        )
        SOURCES.add(
            Source(
                "ndtv",
                "NDTV",
                "https://feeds.feedburner.com/ndtvnews-india-news",
                "https://feeds.feedburner.com/ndtvnews-world-news",
                null,
            )
        )
        SOURCES.add(
            Source(
                "hindu",
                "The Hindu",
                "https://www.thehindu.com/news/national/feeder/default.rss",
                "https://www.thehindu.com/news/international/feeder/default.rss",
                null,
            )
        )
    }

    /** The local city for news: the weather location (from the internet address or chosen). */
    fun city(c: Context?): String? {
        return Weather.place(c)
    }

    /** City slugs as each newsroom spells them in its URLs. */
    private fun slug(city: String, indianExpress: Boolean): String? {
        var s: String? =
            city
                .lowercase(Locale.ROOT)
                .trim({ it <= ' ' })
                .replace(("[^a-z ]").toRegex(), "")
                .replace(' ', '-')
        if (s == "new-delhi") s = "delhi"
        if (indianExpress) {
            when (s) {
                "bengaluru" -> return "bangalore"
                "gurugram" -> return "gurgaon"
                "mysuru" -> return "mysore"
                "thiruvananthapuram" -> return "thiruvananthapuram"
                else -> return s
            }
        }
        when (s) {
            "bangalore" -> return "bengaluru"
            "gurgaon" -> return "gurugram"
            "bombay" -> return "mumbai"
            else -> return s
        }
    }

    /** Minutes between news updates (30 by default). */
    fun refreshMinutes(c: Context?): Int {
        return Suggestions.prefs(c!!)!!.getInt(K_REFRESH, 30)
    }

    fun sources(c: Context?): Set<String?> {
        val def =
            HashSet<String?>(
                java.util.Arrays.asList<String?>("toi", "ht", "ie", "indiatoday", "news18")
            )
        return HashSet<String?>(Suggestions.prefs(c!!)!!.getStringSet(K_SOURCES, def)!!)
    }

    fun setSources(c: Context?, ids: Set<String?>?) {
        val p = Suggestions.prefs(c!!)
        p!!.edit()!!.putStringSet(K_SOURCES, ids)!!.apply()
    }

    /**
     * Latest stories: India, local and world mixed together, alternating between newsrooms.
     * Blocking.
     */
    fun fetch(c: Context?, max: Int): List<Suggestions.Item?> {
        val lists = ArrayList<List<Suggestions.Item?>?>()
        val chosen = sources(c)
        val city = city(c)
        for (sec in SECTIONS) {
            if (sec == LOCAL && city!!.isEmpty()) continue
            for (s in SOURCES) {
                if (!chosen.contains(s!!.id)) continue
                var url: String? =
                    if (sec == INDIA) s.india else if (sec == WORLD) s.world else s.local
                if (url == null) continue
                if (url.contains("{toi}")) {
                    val id = TOI_CITIES.get(slug(city!!, false))
                    if (id == null) continue
                    url = url.replace("{toi}", id)
                }
                url = url.replace("{ie}", slug(city!!, true)!!).replace("{ht}", slug(city, false)!!)
                val label = if (sec == LOCAL) city else if (sec == WORLD) "World" else "India"
                try {
                    val maxAge = (if (sec == LOCAL) 7 else 2) * 86400000L // city news moves slower
                    val l = read(url, label + "  \u00b7  " + s.name, maxAge)
                    if (!l.isEmpty()) lists.add(l)
                } catch (e: Exception) {
                    // skip a feed that can't be reached (or a city without its own feed)
                    android.util.Log.w("TvHome", "news feed " + url + ": " + e)
                }
            }
        }
        val out = ArrayList<Suggestions.Item?>()
        val seen = HashSet<String?>()
        var round = 0
        while (out.size < max) {
            var any = false
            for (l in lists) {
                if (round < l!!.size) {
                    any = true
                    val it = l.get(round)
                    if (out.size < max && seen.add(it!!.title!!.lowercase(Locale.ROOT)))
                        out.add(it)
                }
            }
            if (!any) break
            round++
        }
        return out
    }

    @Throws(Exception::class)
    private fun read(url: String?, label: String?, maxAge: Long): List<Suggestions.Item?> {
        val con = URL(url).openConnection() as HttpURLConnection?
        con!!.setConnectTimeout(8000)
        con.setReadTimeout(12000)
        con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android TV) tvOSLauncher")
        val out = ArrayList<Suggestions.Item?>()
        try {
            con.getInputStream()!!.use({ `in` ->
                val x = XmlPullParserFactory.newInstance()!!.newPullParser()
                x!!.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                x.setInput(`in`, null)
                var cur: Suggestions.Item? = null
                var tag: String? = null
                var rawDesc: String? = ""
                var seenItems = 0
                var ev = x.getEventType()
                while (ev != XmlPullParser.END_DOCUMENT && out.size < 30 && seenItems < 80) {
                    if (ev == XmlPullParser.START_TAG) {
                        tag = x.getName()
                        if (tag == "item") {
                            seenItems++
                            cur = Suggestions.Item()
                            cur.type = "news"
                            cur.year = ""
                            cur.backdrop = cur.year
                            cur.overview = cur.backdrop
                            cur.title = cur.overview
                            cur.genres = label
                            cur.logo = ""
                            rawDesc = ""
                        } else if (
                            cur != null &&
                                (tag == "media:content" ||
                                    tag == "media:thumbnail" ||
                                    tag == "enclosure")
                        ) {
                            val u = x.getAttributeValue(null, "url")
                            val type = x.getAttributeValue(null, "type")
                            if (
                                u != null &&
                                    (type == null || type.startsWith("image")) &&
                                    cur.backdrop!!.isEmpty()
                            )
                                cur.backdrop = bigger(u)
                        }
                    } else if (ev == XmlPullParser.TEXT && cur != null && tag != null) {
                        val t = x.getText()
                        when (tag) {
                            "title" -> cur.title += t
                            "link" -> cur.link += t!!.trim({ it <= ' ' })
                            "description" -> {
                                cur.overview += t
                                rawDesc += t
                            }
                            "pubDate" -> cur.published = parseDate(t!!.trim({ it <= ' ' }))
                            else -> {}
                        }
                    } else if (ev == XmlPullParser.END_TAG) {
                        if (x.getName() == "item" && cur != null) {
                            cur.title = clean(cur.title!!)
                            cur.overview = clean(cur.overview!!)
                            if (
                                cur.backdrop!!.isEmpty()
                            ) { // some feeds (India Today) put the image in the summary
                                val m =
                                    java.util.regex.Pattern.compile("<img[^>]+src=\"([^\"]+)\"")
                                        .matcher(rawDesc!!)
                                if (m.find())
                                    cur.backdrop = bigger(m.group(1)!!.replace("&amp;", "&"))
                            }
                            val fresh =
                                cur.published == 0L ||
                                    System.currentTimeMillis() - cur.published < maxAge
                            if (!cur.title!!.isEmpty() && !cur.backdrop!!.isEmpty() && fresh)
                                out.add(cur)
                            cur = null
                        }
                        tag = null
                    }
                    ev = x.next()
                }
            })
        } finally {
            con.disconnect()
        }
        java.util.Collections.sort<Suggestions.Item?>(
            out,
            { a, b -> java.lang.Long.compare(b!!.published, a!!.published) },
        ) // newest first
        return if (out.size > 8) ArrayList<Suggestions.Item?>(out.subList(0, 8)) else out
    }

    /** Ask for a larger rendition where the newsroom's image URLs allow it. */
    private fun bigger(u: String?): String {
        val toi = java.util.regex.Pattern.compile("toiimg\\.com/photo/msid-(\\d+)").matcher(u!!)
        if (toi.find())
            return "https://static.toiimg.com/thumb/msid-" +
                toi.group(1) +
                ",width-1280,height-720,resizemode-4/photo.jpg"
        return u.replace(("/LANDSCAPE_\\d+/").toRegex(), "/LANDSCAPE_1200/")
    }

    /** Strip tags and entities; keep one short paragraph. */
    fun clean(s: String): String {
        val t =
            s.replace(("(?s)<[^>]*>").toRegex(), " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(("\\s+").toRegex(), " ")
                .trim({ it <= ' ' })
        return if (t.length > 260) t.substring(0, 257).trim({ it <= ' ' }) + "\u2026" else t
    }

    /** RSS dates: RFC 822 ("Thu, 22 Oct 2026 13:33:54 +0530") or ISO 8601 (Times of India). */
    fun parseDate(pub: String?): Long {
        val fmts =
            arrayOf<String?>(
                "EEE, dd MMM yyyy HH:mm:ss Z",
                "EEE, d MMM yyyy HH:mm:ss Z",
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            )
        for (f in fmts) {
            try {
                return SimpleDateFormat(f, Locale.US).parse(pub!!)!!.getTime()
            } catch (ignored: Exception) {
                // try the next format
            }
        }
        return 0
    }

    /**
     * "Just now", "5 min ago", "3 h ago", "Yesterday" \u2014 worked out when shown, so it never
     * goes stale.
     */
    fun age(c: android.content.Context?, published: Long): String? {
        if (published <= 0) return ""
        val min = (System.currentTimeMillis() - published) / 60000
        if (min < 1) return I18n.resourceString(c, R.string.news_age_now)
        if (min < 60) return I18n.resourceString(c, R.string.news_age_minutes, min)
        if (min < 24 * 60) return I18n.resourceString(c, R.string.news_age_hours, min / 60)
        if (min < 48 * 60) return I18n.resourceString(c, R.string.news_age_yesterday)
        val days = min / 1440
        return I18n.resourceQuantityString(
            c,
            R.plurals.news_age_days,
            Math.min(days, Integer.MAX_VALUE.toLong()).toInt(),
            days,
        )
    }
}
