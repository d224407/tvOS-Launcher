package com.techgenius.tvoslauncher.dashboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.scene.WidgetUi
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Daily Bible Verse widget ("Versículo del Día") for the Liquid Glass Home Dashboard. Fetches the
 * Spanish Verse of the Day from https://www.bible.com/es/verse-of-the-day once per calendar day,
 * caches it locally in SharedPreferences, and automatically refreshes on day rollover, TV
 * wake/resume, and midnight while attached.
 */
object BibleVerseWidget {

    private val PREF = "home_dashboard_prefs"
    private val KEY_VERSE_DAY = "bible_verse_day"
    private val KEY_VERSE_REF = "bible_verse_ref"
    private val KEY_VERSE_TEXT = "bible_verse_text"
    private val KEY_VERSE_FETCH_TS = "bible_verse_fetch_ts"
    private val KEY_VERSE_STALE_RETRY = "bible_verse_stale_retry"
    private val VERSE_URL = "https://www.bible.com/es/verse-of-the-day"
    private val STALE_RETRY_MS = 60L * 60L * 1000L // 1 hour retry if CDN hadn't flipped at midnight

    private val IO = Ui.newIdlePool(1, 15L, "bible-io")
    private val MAIN = Handler(Looper.getMainLooper())
    private val FETCHING = AtomicBoolean(false)

    private val META_OG_DESC_1 =
        Pattern.compile(
            "<meta[^>]+(?:property|name)\\s*=\\s*[\"']og:description[\"'][^>]+content\\s*=\\s*[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE,
        )
    private val META_OG_DESC_2 =
        Pattern.compile(
            "<meta[^>]+content\\s*=\\s*[\"']([^\"']+)[\"'][^>]+(?:property|name)\\s*=\\s*[\"']og:description[\"']",
            Pattern.CASE_INSENSITIVE,
        )
    private val REF_SPLIT =
        Pattern.compile(
            ("^([1-3]?\\s*[A-Z\\u00C1\\u00C9\\u00CD\\u00D3\\u00DA\\u00DC\\u00D1]" +
                "[A-Z\\u00C1\\u00C9\\u00CD\\u00D3\\u00DA\\u00DC\\u00D1a-z\\u00E1\\u00E9\\u00ED\\u00F3\\u00FA\\u00FC\\u00F1.\\s]{1,28}?" +
                "\\s+\\d+:\\d+(?:[-\\u2013]\\d+)?)\\s+(.+)$")
        )
    private val HTML_NUM_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);")

    class VerseData(ref: String?, text: String?, day: String?) {
        val ref: String?
        val text: String?
        val day: String?

        val isValid: Boolean
            get() {
                return !text!!.trim({ it <= ' ' }).isEmpty()
            }

        init {
            this.ref = if (ref != null) ref else ""
            this.text = if (text != null) text else ""
            this.day = if (day != null) day else ""
        }
    }

    fun interface Callback {
        fun onResult(data: VerseData?)
    }

    private fun prefs(c: Context): SharedPreferences? {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    private fun dp(c: Context?, v: Float): Int {
        return Math.max(1, Math.round(v * Ui.unit(c)))
    }

    private fun todayKey(): String {
        return SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    }

    private fun todayPretty(c: Context?): String {
        return java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG, I18n.locale(c))
            .format(Date())
    }

    private fun msUntilNextMidnight(): Long {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 20)
        cal.set(Calendar.MILLISECOND, 0)
        val delay = cal.getTimeInMillis() - System.currentTimeMillis()
        return Math.max(60_000L, delay)
    }

    fun getCachedVerse(c: Context?): VerseData? {
        val sp = prefs(c!!)
        val ref = sp!!.getString(KEY_VERSE_REF, "")
        val text = sp.getString(KEY_VERSE_TEXT, "")
        val day = sp.getString(KEY_VERSE_DAY, "")
        if (text == null || text.trim({ it <= ' ' }).isEmpty()) return null
        return VerseData(ref, text, day)
    }

    fun needsFetch(c: Context?): Boolean {
        val sp = prefs(c!!)
        val cached = getCachedVerse(c)
        if (cached == null || !cached.isValid) return true
        val today = todayKey()
        if (today != cached.day) return true
        if (sp!!.getBoolean(KEY_VERSE_STALE_RETRY, false)) {
            val lastTs = sp.getLong(KEY_VERSE_FETCH_TS, 0L)
            if (System.currentTimeMillis() - lastTs >= STALE_RETRY_MS) {
                return true
            }
        }
        return false
    }

    fun fetchVerse(c: Context, force: Boolean, cb: Callback?) {
        val app = c.getApplicationContext()
        val today = todayKey()
        if (!force && !needsFetch(app)) {
            val cached = getCachedVerse(app)
            MAIN.post({ cb!!.onResult(cached) })
            return
        }
        if (!force && !FETCHING.compareAndSet(false, true)) {
            return
        }
        if (force) {
            FETCHING.set(true)
        }
        IO.execute({
            try {
                val prev = getCachedVerse(app)
                val fetched = fetchFromWeb(today)
                if (fetched != null && fetched.isValid) {
                    // If the day rolled over but bible.com still served yesterday's verse
                    // (e.g. timezone offset right after midnight), allow a retry in 1 hour.
                    val sameAsPreviousDay =
                        (prev != null && today != prev.day && fetched.text == prev.text)
                    prefs(app!!)!!
                        .edit()!!
                        .putString(KEY_VERSE_DAY, fetched.day)!!
                        .putString(KEY_VERSE_REF, fetched.ref)!!
                        .putString(KEY_VERSE_TEXT, fetched.text)!!
                        .putLong(KEY_VERSE_FETCH_TS, System.currentTimeMillis())!!
                        .putBoolean(KEY_VERSE_STALE_RETRY, sameAsPreviousDay)!!
                        .apply()
                    val res = fetched
                    MAIN.post({ cb!!.onResult(res) })
                } else {
                    val fallback = getCachedVerse(app)
                    MAIN.post({ cb!!.onResult(fallback) })
                }
            } finally {
                FETCHING.set(false)
            }
        })
    }

    private fun fetchFromWeb(today: String?): VerseData? {
        var conn: HttpURLConnection? = null
        try {
            val url = URL(VERSE_URL)
            conn = url.openConnection() as HttpURLConnection?
            conn!!.setRequestMethod("GET")
            conn.setUseCaches(false)
            conn.setConnectTimeout(8000)
            conn.setReadTimeout(8000)
            conn.setInstanceFollowRedirects(true)
            conn.setRequestProperty("Cache-Control", "no-cache")
            conn.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36",
            )
            conn.setRequestProperty("Accept-Language", "es-ES,es;q=0.9")
            if (conn.getResponseCode() != 200) return null

            val sb = StringBuilder(16384)
            BufferedReader(InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))
                .use({ br ->
                    var line: String?
                    while (br.readLine().also { line = it } != null) {
                        sb.append(line).append('\n')
                        // og:description is in <head>; stop reading once we pass </head> to keep
                        // memory tiny.
                        if (sb.length > 32768 || line!!.contains("</head>")) break
                    }
                })

            val html = sb.toString()
            val raw = extractOgDescription(html)
            if (raw == null || raw.trim({ it <= ' ' }).isEmpty()) return null

            val decoded = unescapeHtml(raw).trim({ it <= ' ' }).replace(("\\s+").toRegex(), " ")
            var ref: String? = ""
            var text: String? = decoded
            val m = REF_SPLIT.matcher(decoded)
            if (m.matches()) {
                ref = m.group(1)!!.trim({ it <= ' ' })
                text = m.group(2)!!.trim({ it <= ' ' })
            }
            return VerseData(ref, text, today)
        } catch (ignored: Throwable) {
            return null
        } finally {
            if (conn != null) conn.disconnect()
        }
    }

    private fun extractOgDescription(html: String?): String? {
        val m1 = META_OG_DESC_1.matcher(html!!)
        if (m1.find()) return m1.group(1)
        val m2 = META_OG_DESC_2.matcher(html)
        if (m2.find()) return m2.group(1)
        return null
    }

    private fun unescapeHtml(s: String): String {
        val out =
            s.replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
        val m = HTML_NUM_ENTITY.matcher(out)
        val sb = StringBuffer()
        while (m.find()) {
            val tok = m.group(1)
            try {
                val cp =
                    if ((tok!!.startsWith("x") || tok.startsWith("X")))
                        Integer.parseInt(tok.substring(1), 16)
                    else Integer.parseInt(tok, 10)
                m.appendReplacement(sb, Matcher.quoteReplacement(String(Character.toChars(cp))))
            } catch (ignored: Throwable) {
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)!!))
            }
        }
        m.appendTail(sb)
        return sb.toString()
    }

    // WIDGET CARD & LIQUID GLASS MODAL

    fun createBibleWidgetCard(host: MainActivity?): View {
        val card = HomeDashboard.createBaseGlassCard(host, -0xa61f5)

        val col = LinearLayout(host)
        col.setOrientation(LinearLayout.VERTICAL)

        val head = LinearLayout(host)
        head.setOrientation(LinearLayout.HORIZONTAL)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val dot = View(host)
        head.addView(dot, LinearLayout.LayoutParams(dp(host, 6f), dp(host, 6f)))
        dot.setVisibility(View.GONE)
        val headerTitle =
            WidgetUi.heading(host!!, I18n.resourceString(host, R.string.widget_bible_title))
        head.addView(
            headerTitle,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val badgeTv = TextView(host)
        badgeTv.setText("\uD83D\uDCD6")
        badgeTv.setTextColor(-0x27021976)
        badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.0f)
        badgeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        badgeTv.setSingleLine(true)
        badgeTv.setEllipsize(TextUtils.TruncateAt.END)
        head.addView(badgeTv)

        col.addView(
            head,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val refTv = TextView(host)
        refTv.setTextColor(-0x21976)
        refTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        refTv.setTypeface(Ui.font(host, "semibold"))
        refTv.setSingleLine(true)
        refTv.setEllipsize(TextUtils.TruncateAt.END)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.topMargin = dp(host, 4f)
        col.addView(refTv, rlp)

        val bodyTv = TextView(host)
        bodyTv.setTextColor(-0xf000001)
        bodyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.2f)
        bodyTv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL))
        bodyTv.setMaxLines(3)
        bodyTv.setLineSpacing(dp(host, 1.5f).toFloat(), 1.0f)
        bodyTv.setEllipsize(TextUtils.TruncateAt.END)
        val blp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        blp.topMargin = dp(host, 2f)
        col.addView(bodyTv, blp)

        card.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )

        val latestRef = arrayOfNulls<VerseData?>(1)
        val applyUi = Runnable {
            val v = latestRef[0]
            if (v != null && v.isValid) {
                refTv.setText(
                    if (v.ref!!.isEmpty())
                        I18n.resourceString(host, R.string.widget_bible_fallback_ref)
                    else v.ref
                )
                refTv.setVisibility(View.VISIBLE)
                bodyTv.setText("\u201C" + v.text + "\u201D")
            } else {
                refTv.setVisibility(View.GONE)
                bodyTv.setText(I18n.resourceString(host, R.string.widget_bible_loading))
            }
        }

        val refreshCard = Runnable {
            val cached = getCachedVerse(host)
            if (cached != null && cached.isValid) {
                latestRef[0] = cached
                applyUi.run()
            }
            if (needsFetch(host)) {
                fetchVerse(
                    host,
                    false,
                    { data ->
                        if (data != null && data.isValid) {
                            latestRef[0] = data
                            applyUi.run()
                        } else if (latestRef[0] == null) {
                            refTv.setVisibility(View.GONE)
                            bodyTv.setText(I18n.resourceString(host, R.string.widget_bible_offline))
                        }
                    },
                )
            }
        }

        // Schedule a single zero-CPU wakeup at next local midnight while the card is attached.
        val midnightTick = arrayOfNulls<Runnable?>(1)
        midnightTick[0] = Runnable {
            refreshCard.run()
            MAIN.removeCallbacks(midnightTick[0]!!)
            MAIN.postDelayed(midnightTick[0]!!, msUntilNextMidnight())
        }
        card.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    refreshCard.run()
                    MAIN.removeCallbacks(midnightTick[0]!!)
                    MAIN.postDelayed(midnightTick[0]!!, msUntilNextMidnight())
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    MAIN.removeCallbacks(midnightTick[0]!!)
                }
            }
        )

        // Register for in-place refresh on TV wake, onResume, and Home presses (just like Weather).
        HomeDashboard.registerCardRefresher(card, refreshCard)

        latestRef[0] = getCachedVerse(host)
        applyUi.run()
        refreshCard.run()

        card.setOnClickListener({ v -> showBibleModal(host, latestRef[0], refreshCard) })
        return card
    }

    fun showBibleModal(host: MainActivity?, initialData: VerseData?, onUpdated: Runnable?) {
        val d = HomeDashboard.createNativeGlassDialog(host)
        val panel = HomeDashboard.createModalContainer(host, dp(host, 640f))

        val hdr = LinearLayout(host)
        hdr.setOrientation(LinearLayout.HORIZONTAL)
        hdr.setGravity(Gravity.CENTER_VERTICAL)
        hdr.setClipChildren(false)
        hdr.setClipToPadding(false)

        val titleTv = TextView(host)
        titleTv.setText("\uD83D\uDCD6  " + I18n.resourceString(host, R.string.widget_bible_title))
        titleTv.setTextColor(Color.WHITE)
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17.5f)
        titleTv.setTypeface(Ui.font(host, "semibold"))
        titleTv.setSingleLine(true)
        hdr.addView(titleTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val refreshBtn =
            HomeDashboard.createActionPill(host, I18n.resourceString(host, R.string.text_refresh))
        val rblp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rblp.setMarginEnd(dp(host, 8f))
        hdr.addView(refreshBtn, rblp)

        val closeBtn =
            HomeDashboard.createActionPill(host, I18n.resourceString(host, R.string.text_close))
        closeBtn.setOnClickListener({ v -> d.dismiss() })
        hdr.addView(closeBtn)

        panel.addView(
            hdr,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val dateTv = TextView(host)
        dateTv.setText(todayPretty(host))
        dateTv.setTextColor(-0x66000001)
        dateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        val dlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        dlp.topMargin = dp(host, 4f)
        panel.addView(dateTv, dlp)

        val quoteBox = LinearLayout(host)
        quoteBox.setOrientation(LinearLayout.VERTICAL)
        quoteBox.setPadding(dp(host, 20f), dp(host, 18f), dp(host, 20f), dp(host, 18f))
        val qBg = GradientDrawable()
        qBg.setCornerRadius(dp(host, 16f).toFloat())
        qBg.setColor(0x1EFFFFFF)
        qBg.setStroke(dp(host, 1f), 0x33FDE68A)
        quoteBox.setBackground(qBg)

        val modalVerseTv = TextView(host)
        modalVerseTv.setTextColor(-0x1)
        modalVerseTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        modalVerseTv.setTypeface(Typeface.create("serif", Typeface.NORMAL))
        modalVerseTv.setLineSpacing(dp(host, 5f).toFloat(), 1.0f)
        quoteBox.addView(
            modalVerseTv,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val modalRefTv = TextView(host)
        modalRefTv.setTextColor(-0x21976)
        modalRefTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        modalRefTv.setTypeface(Ui.font(host, "semibold"))
        modalRefTv.setGravity(Gravity.END)
        val mrlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        mrlp.topMargin = dp(host, 14f)
        quoteBox.addView(modalRefTv, mrlp)

        val scroll = ScrollView(host)
        scroll.setVerticalScrollBarEnabled(false)
        scroll.addView(
            quoteBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val slp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        slp.topMargin = dp(host, 14f)
        panel.addView(scroll, slp)

        val srcTv = TextView(host)
        srcTv.setText(
            I18n.resourceString(host, R.string.widget_bible_source, "bible.com/es/verse-of-the-day")
        )
        srcTv.setTextColor(0x66FFFFFF)
        srcTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
        val srclp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        srclp.topMargin = dp(host, 10f)
        panel.addView(srcTv, srclp)

        val renderRef = arrayOfNulls<Runnable?>(1)
        val cur =
            arrayOf<VerseData?>(if (initialData != null) initialData else getCachedVerse(host))
        renderRef[0] = Runnable {
            val v = cur[0]
            if (v != null && v.isValid) {
                modalVerseTv.setText("\u201C" + v.text + "\u201D")
                modalRefTv.setText(if (v.ref!!.isEmpty()) "" else "\u2014 " + v.ref)
            } else {
                modalVerseTv.setText(I18n.resourceString(host, R.string.widget_bible_load_failed))
                modalRefTv.setText("")
            }
        }
        renderRef[0]!!.run()

        if (needsFetch(host)) {
            fetchVerse(
                host!!,
                false,
                { fresh ->
                    if (fresh != null && fresh.isValid) {
                        cur[0] = fresh
                        renderRef[0]!!.run()
                    }
                },
            )
        }

        refreshBtn.setOnClickListener({ v ->
            modalVerseTv.setText(I18n.resourceString(host, R.string.widget_bible_refreshing))
            modalRefTv.setText("")
            fetchVerse(
                host!!,
                true,
                { fresh ->
                    if (fresh != null && fresh.isValid) {
                        cur[0] = fresh
                        if (onUpdated != null) onUpdated.run()
                    }
                    renderRef[0]!!.run()
                },
            )
        })

        HomeDashboard.presentNativeGlassDialog(host, d, panel)
        d.setOnDismissListener({ dialog ->
            HomeDashboard.clearActiveDialogRef(d)
            if (onUpdated != null) onUpdated.run()
        })
        closeBtn.requestFocus()
    }
}
