package com.techgenius.tvoslauncher.search

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.search.Search.InAppResult
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.concurrent.Executors

internal fun SearchPanel.renderTitlesTab(q: String) {
    val key = q.lowercase()
    titleRow =
        addRow(I18n.resourceString(a, R.string.text_movies_tv), ArrayList<View?>(), dp(162f))
    val hit = cache.get(key)
    if (hit != null) fillTitles(hit)
    else
        titleStatus(
            if (q == failed) I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
            else I18n.resourceString(a, R.string.text_searching)
        )
    if (Search.hasStremioApp(a)) {
        val sh = stremioCache.get(key)
        if (sh != null) fillStremio(sh)
    }
}

internal fun SearchPanel.firstTabOrResult(): View? {
    if (tabScroll!!.getVisibility() == View.VISIBLE && tabRow!!.getChildCount() > 0) {
        return tabRow.getChildAt(0)
    }
    return firstResult()
}

/**
 * Apps (including hidden ones), TV inputs, tvOS Launcher actions and TV settings matching q,
 * best first.
 */
internal fun SearchPanel.localResults(q: String?): List<View?> {
    val hits = ArrayList<Array<Any?>?>()
    val allApps = host!!.apps()
    if (allApps != null) {
        for (e in allApps.values) {
            if (e!!.key == MainActivity.FOLDER_KEY || e.key == MainActivity.INPUTS_KEY) continue
            val s = Search.score(e.label!!, null, q!!)
            if (s >= 0) hits.add(arrayOf<Any?>(s, appCard(e)))
        }
    }
    val ins = host.inputs()
    if (ins != null) {
        for (`in` in ins) {
            val s =
                Search.score(
                    `in`!!.label!!,
                    keywords(R.string.search_keywords_input)!! + " scart",
                    q!!,
                )
            if (s >= 0)
                hits.add(
                    arrayOf<Any?>(
                        s,
                        actionCard(
                            `in`.label,
                            Inputs.glyph(`in`),
                            {
                                Inputs.open(a, `in`)
                                host.onExternalLaunched()
                            },
                        ),
                    )
                )
        }
    }
    for (act in actions()) {
        val s = Search.score(act!![0] as String, act[1] as String, q!!)
        if (s >= 0)
            hits.add(
                arrayOf<Any?>(
                    s + 1,
                    actionCard(act[0] as String, act[2] as String, act[3] as Runnable),
                )
            )
    }
    java.util.Collections.sort<Array<Any?>?>(
        hits,
        { x, y -> Integer.compare(x!![0] as Int, y!![0] as Int) },
    )
    val out = ArrayList<View?>()
    var i = 0
    while (i < hits.size && i < 14) {
        out.add(hits.get(i)!![1] as View)
        i++
    }
    return out
}

/** A section title and a horizontal row; items keep focus inside the row at its ends. */
internal fun SearchPanel.addRow(title: String?, items: List<View?>?, height: Int): LinearLayout {
    if (title != null && !title.isEmpty()) {
        val h = text(12.5f, Ui.font(a, "semibold"), 0.72f)
        h.setText(title)
        h.setShadowLayer(0f, 0f, 0f, 0)
        h.setPadding(dp(22f), dp(12f), dp(22f), dp(2f))
        list!!.addView(h)
    }
    val hs = HorizontalScrollView(a)
    hs.setHorizontalScrollBarEnabled(false)
    hs.setOverScrollMode(View.OVER_SCROLL_NEVER)
    hs.setClipToPadding(false)
    hs.setClipChildren(false)
    hs.setPadding(dp(22f), dp(8f), dp(22f), dp(8f))
    val row = LinearLayout(a)
    row.setOrientation(LinearLayout.HORIZONTAL)
    row.setClipChildren(false)
    row.setClipToPadding(false)
    hs.addView(row)
    list!!.addView(
        hs,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height + dp(16f)),
    )
    setItems(row, items!!)
    return row
}

internal fun SearchPanel.titleStatus(s: String?) {
    if (titleRow == null) return
    titleRow!!.removeAllViews()
    titleStatus = text(14f, Ui.font(a, "regular"), 0.6f)
    titleStatus!!.setText(s)
    titleStatus!!.setShadowLayer(0f, 0f, 0f, 0)
    titleRow!!.addView(
        titleStatus,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(144f)),
    )
    titleStatus!!.setGravity(Gravity.CENTER_VERTICAL)
}

// ---------------------------------------------------------------- titles & per-app APIs
// (network)

internal fun SearchPanel.fetchTitles() {
    val q = q()
    if (q.length < 2 || closed) return
    val g = gen
    val key = q.lowercase()
    if (Search.titlesEnabled(a) && !cache.containsKey(key)) {
        net!!.execute({
            var r: List<Search.Title?>? = null
            try {
                r = Search.titles(a, q, apps)
            } catch (e: Exception) {
                android.util.Log.w("TvHome", "search: " + e)
            }

            val res = r
            host!!
                .handler()!!
                .post({
                    if (closed) return@post
                    if (res != null) cache.put(key, res) else failed = q
                    if (g != gen) return@post
                    rebuildTabs(q, groupInAppByPkg(inAppCache.get(key)))
                    if (res != null) fillTitles(res)
                    else
                        titleStatus(
                            I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
                        )
                })
        })
    }
    if (Search.titlesEnabled(a) && Search.hasStremioApp(a) && !stremioCache.containsKey(key)) {
        net!!.execute({
            val r: List<Search.Title?>?
            try {
                r = Search.stremio(a, q)
            } catch (e: Exception) {
                return@execute
            }

            host!!
                .handler()!!
                .post({
                    if (closed) return@post
                    stremioCache.put(key, r)
                    if (g == gen) fillStremio(r)
                })
        })
    }
    if (!inAppCache.containsKey(key)) {
        net!!.execute({
            val r = Search.queryAppSearchProviders(a, q, 40)
            host!!
                .handler()!!
                .post({
                    if (closed) return@post
                    inAppCache.put(key, r)
                    if (g == gen) render()
                })
        })
    }
}

internal fun SearchPanel.fillTitles(ts: List<Search.Title?>?) {
    if (titleRow == null) return
    if (ts!!.isEmpty()) {
        titleStatus(I18n.resourceString(a, R.string.text_no_movies_or_shows_found))
        return
    }
    val cards = ArrayList<View?>()
    for (t in ts) cards.add(titleCard(t!!))
    setItems(titleRow!!, cards)
    val sh = stremioCache.get(q().lowercase())
    if (sh != null) fillStremio(sh)
}

// ---------------------------------------------------------------- cards

internal fun SearchPanel.inAppCard(r: Search.InAppResult): View {
    val w = if (r.landscape) dp(166f) else dp(86f)
    val h = if (r.landscape) dp(94f) else dp(129f)
    val art = FrameLayout(a!!)
    art.setBackgroundColor(0x22FFFFFF)
    val poster = ImageView(a)
    poster.setScaleType(ImageView.ScaleType.CENTER_CROP)
    art.addView(poster, match())
    val fallback = text(11.5f, Ui.font(a, "semibold"), 0.85f)
    fallback.setText(r.title)
    fallback.setGravity(Gravity.CENTER)
    fallback.setPadding(dp(6f), 0, dp(6f), 0)
    art.addView(fallback, match())
    if (!r.art!!.isEmpty()) load(poster, r.art, w, fallback)
    val label = r.title!! + (if (!r.subtitle!!.isEmpty()) "\n" + r.subtitle!! else "")
    val cell =
        if (r.landscape) twoLineCell(art, w, h, r.title, r.subtitle, dp(10f))
        else cell(art, w, h, label, dp(10f))
    cell.setOnClickListener({ v ->
        Search.remember(a, q())
        if (Search.openInAppResult(a, r)) host!!.onExternalLaunched()
    })
    return cell
}

internal fun SearchPanel.appCard(e: MainActivity.AppEntry): View {
    val sz = dp(60f)
    val rad = dp(14f)
    val art = FrameLayout(a!!)
    art.setBackgroundColor(if (e.color != 0) e.color else -0xe5e3de)
    val iv = ImageView(a)
    iv.setScaleType(ImageView.ScaleType.CENTER_CROP)
    val d = if (e.icon != null) e.icon else e.banner
    iv.setImageDrawable(d)
    art.addView(iv, match())
    val cell = cell(art, sz, sz, e.label, rad, true)
    cell.setOnClickListener({ v ->
        Search.remember(a, q())
        host!!.launchApp(v, e)
    })
    return cell
}

internal fun SearchPanel.actionCard(label: String?, glyph: String?, run: Runnable?): View {
    val sz = dp(60f)
    val rad = dp(14f)
    val art = ImageView(a)
    art.setScaleType(ImageView.ScaleType.CENTER)
    art.setImageBitmap(Glyphs.get(glyph, dp(24f), -0xb0b0a))
    val bg =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x38FFFFFF, 0x18FFFFFF))
    bg.setCornerRadius(rad.toFloat())
    bg.setStroke(Math.max(1, dp(0.8f)), 0x26FFFFFF)
    art.setBackground(bg)
    val cell = cell(art, sz, sz, label, rad, true)
    cell.setOnClickListener({ v ->
        Search.remember(a, q())
        run!!.run()
    })
    return cell
}

internal fun SearchPanel.titleCard(t: Search.Title): View {
    val w = dp(86f)
    val h = dp(129f)
    val art = FrameLayout(a!!)
    art.setBackgroundColor(0x22FFFFFF)
    val poster = ImageView(a)
    poster.setScaleType(ImageView.ScaleType.CENTER_CROP)
    art.addView(poster, match())
    val fallback = text(11.5f, Ui.font(a, "semibold"), 0.85f)
    fallback.setText(t.title)
    fallback.setGravity(Gravity.CENTER)
    fallback.setPadding(dp(6f), 0, dp(6f), 0)
    art.addView(fallback, match())
    val logos = LinearLayout(a)
    logos.setOrientation(LinearLayout.HORIZONTAL)
    logos.setPadding(dp(4f), 0, 0, dp(4f))
    var n = 0
    for (o in t.offers) {
        if (o!!.icon!!.isEmpty() || n >= 3) continue
        val li = ImageView(a)
        li.setScaleType(ImageView.ScaleType.FIT_CENTER)
        round(li, dp(4f))
        val llp = LinearLayout.LayoutParams(dp(18f), dp(18f))
        llp.rightMargin = dp(3f)
        logos.addView(li, llp)
        load(li, o.icon, dp(18f), null)
        n++
    }
    art.addView(
        logos,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START,
        ),
    )
    if (!t.poster!!.isEmpty()) load(poster, t.poster, w, fallback)
    val cell =
        cell(
            art,
            w,
            h,
            t.title!! + (if (t.year!!.isEmpty()) "" else "  ·  " + t.year!!),
            dp(10f),
            false,
        )
    cell.setOnClickListener({ v -> showSheet(t, v) })
    return cell
}

internal fun SearchPanel.firstRow(): LinearLayout? {
    for (i in 0 until list!!.getChildCount()) {
        val c = list.getChildAt(i)
        if (c is HorizontalScrollView) {
            val row = (c as HorizontalScrollView).getChildAt(0) as LinearLayout?
            if (row!!.getChildCount() > 0 && row.getChildAt(0)!!.isFocusable()) return row
        }
    }
    return null
}

internal fun SearchPanel.firstResult(): View? {
    val r = firstRow()
    return if (r == null) null else r.getChildAt(0)
}
