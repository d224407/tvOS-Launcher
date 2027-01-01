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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.CinemasCallback
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.media.NowInCinemas
import com.techgenius.tvoslauncher.media.Suggestions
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

internal fun HomeDashboard.isWidgetTopMediaEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_TOP_MEDIA, true)
}

internal fun HomeDashboard.setWidgetTopMediaEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_TOP_MEDIA, en)!!.apply()
}

internal fun HomeDashboard.isWidgetCinemasEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_CINEMAS, true)
}

internal fun HomeDashboard.setWidgetCinemasEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_CINEMAS, en)!!.apply()
}

internal fun HomeDashboard.fetchTopMedia(c: Context?, force: Boolean, onDone: Runnable?) {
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

internal fun HomeDashboard.createTopMediaWidgetCard(host: MainActivity?): View {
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

internal fun HomeDashboard.showTopMediaDialog(host: MainActivity?, onCycle: Runnable?) {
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

internal fun HomeDashboard.fetchNowInCinemas(c: Context?, force: Boolean, cb: CinemasCallback?) {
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
internal fun HomeDashboard.cinemaMeta(c: Context?, f: NowInCinemas.Film?): String {
    val sb = StringBuilder(NowInCinemas.displayDate(c, f!!))
    if (f.rating > 0) {
        if (sb.length > 0) sb.append(" \u2022 ")
        sb.append(String.format(Locale.US, "\u2605 %.1f", f.rating))
        if (f.ratingMax != 10) sb.append('/').append(f.ratingMax)
    }
    return sb.toString()
}

/** Text for an empty list: { title, detail for the dialog, short detail for the card }. */
internal fun HomeDashboard.cinemaEmptyText(c: Context?, failed: Boolean): Array<String?> {
    val detail =
        I18n.resourceString(
            c,
            if (failed) R.string.cinema_failed_detail else R.string.cinema_unavailable_detail,
        )
    return arrayOf<String?>(I18n.resourceString(c, R.string.cinema_unavailable), detail, detail)
}

/** Loads a poster URL into the view, memory- and disk-cached. */
internal fun HomeDashboard.bindCinemaPoster(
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

internal fun HomeDashboard.createCinemasWidgetCard(host: MainActivity?): View {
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
internal fun HomeDashboard.createCinemaRow(host: MainActivity?, f: NowInCinemas.Film): LinearLayout {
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

internal fun HomeDashboard.showCinemasDialog(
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
internal fun HomeDashboard.openCinemaTrailer(host: MainActivity?, f: NowInCinemas.Film?) {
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
