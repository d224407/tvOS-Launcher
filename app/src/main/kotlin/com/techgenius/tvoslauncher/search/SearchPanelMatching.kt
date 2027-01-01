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
import com.techgenius.tvoslauncher.home.closeSearch
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.SearchUi
import com.techgenius.tvoslauncher.search.Search.InAppResult
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.DEBOUNCE_MS
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.REQ_MIC
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.TAB_ALL
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.TAB_TITLES
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.isInside
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.mergeKeywords
import com.techgenius.tvoslauncher.search.SearchPanel.Dictation
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.concurrent.Executors

internal fun SearchPanel.match(): FrameLayout.LayoutParams {
    return FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
}

internal fun SearchPanel.roundedOutline(r: FloatArray?): ViewOutlineProvider {
    return object : ViewOutlineProvider() {
        public override fun getOutline(v: View?, o: Outline?) {
            o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), r!![0])
        }
    }
}

internal fun SearchPanel.paintSourcesBtn() {
    if (sourcesBtn == null) return
    val f = sourcesBtn!!.isFocused()
    sourcesBg!!.setColor(if (f) -0xd000001 else 0x1EFFFFFF)
    sourcesBg!!.setStroke(Math.max(1, dp(0.8f)), if (f) -0x1 else 0x2EFFFFFF)
    sourcesBtn!!.setImageBitmap(Glyphs.get("gear", dp(18f), if (f) -0xeeeeec else -0xb0b0a))
}

internal fun SearchPanel.backspace() {
    if (query.length == 0) return
    query.setLength(query.length - 1)
    syncEditTextFromQuery()
    changed()
}

internal fun SearchPanel.clear() {
    query.setLength(0)
    activeTab = TAB_ALL
    syncEditTextFromQuery()
    changed()
}

internal fun SearchPanel.setQuery(q: String?) {
    query.setLength(0)
    if (q != null) query.append(q)
    activeTab = TAB_ALL
    syncEditTextFromQuery()
    changed()
}

internal fun SearchPanel.speechIntent(): Intent? {
    val isTr = I18n.isTr(a)
    val langTag = I18n.locale(a).toLanguageTag()
    return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH,
        )
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
        .putExtra(
            "android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES",
            arrayOf<String?>(if (isTr || I18n.isRtl(a)) "en-US" else "hi-IN"),
        )
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a!!.getPackageName())
        .putExtra(
            RecognizerIntent.EXTRA_PROMPT,
            I18n.resourceString(a, R.string.text_say_a_movie_show_or_app),
        )
}

internal fun SearchPanel.stopped() {
    listening = false
    if (mic != null)
        mic!!
            .animate()!!
            .scaleX(if (mic!!.isFocused()) 1.1f else 1f)
            .scaleY(if (mic!!.isFocused()) 1.1f else 1f)
            .setDuration(150)
            .start()
    paintMic()
    showQuery()
}

internal fun SearchPanel.showQuery() {
    val empty = query.length == 0
    queryEdit!!.setHint(
        if (listening) I18n.resourceString(a, R.string.text_listening)
        else I18n.resourceString(a, R.string.search_hint_click_to_type)
    )
    clearBtn!!.setVisibility(if (empty) View.GONE else View.VISIBLE)
    wireHeaderFocus()
}

/**
 * Every key press: the local rows at once; titles and per-app API results once typing pauses.
 */
internal fun SearchPanel.changed() {
    showQuery()
    host!!.handler()!!.removeCallbacks(fetch)
    gen++
    Search.cancel()
    if (q().length < 2) activeTab = TAB_ALL
    render()
    val q = q()
    if (
        (q.length >= 2 &&
            (((Search.titlesEnabled(a) && !cache.containsKey(q.lowercase())) ||
                !inAppCache.containsKey(q.lowercase()))))
    ) {
        host.handler()!!.postDelayed(fetch, DEBOUNCE_MS)
    }
}

internal fun SearchPanel.q(): String {
    return query.toString().trim({ it <= ' ' })
}

// ---------------------------------------------------------------- results

internal fun SearchPanel.render() {
    val focus = a!!.getCurrentFocus()
    val inResults = focus != null && isInside(focus, list)
    list!!.removeAllViews()
    stremioRow = null
    titleRow = stremioRow
    titleStatus = null
    val q = q()
    val key = q.lowercase()
    val groupedInApp =
        if (q.length >= 2) groupInAppByPkg(inAppCache.get(key))
        else LinkedHashMap<String?, List<Search.InAppResult?>?>()

    rebuildTabs(q, groupedInApp)

    if (q.isEmpty()) {
        renderSuggestions()
    } else if (activeTab!!.startsWith("app:")) {
        val targetPkg = activeTab!!.substring(4)
        val appItems = groupedInApp.get(targetPkg)
        renderSingleAppTab(q, targetPkg, appItems)
    } else if (TAB_TITLES == activeTab) {
        renderTitlesTab(q)
    } else {
        // TAB_ALL: local apps/settings + per-app API rows + Movies & TV + quick-open fallback
        // chips
        val local = localResults(q)
        if (!local.isEmpty())
            addRow(I18n.resourceString(a, R.string.text_apps_settings), local, dp(92f))

        if (q.length >= 2) {
            // Dedicated horizontal row per enabled API app (YouTube, SmartTube, Plex, Kodi,
            // etc.)
            for (entry in groupedInApp.entries) {
                val bucket = entry.value
                if (bucket!!.isEmpty()) continue
                val landscape = bucket.get(0)!!.landscape
                val appName = bucket.get(0)!!.appName
                val cards = ArrayList<View?>()
                for (r in bucket) cards.add(inAppCard(r!!))
                addRow(appName, cards, if (landscape) dp(134f) else dp(162f))
            }
        }

        if (q.length >= 2 && Search.titlesEnabled(a)) {
            titleRow =
                addRow(
                    I18n.resourceString(a, R.string.text_movies_tv),
                    ArrayList<View?>(),
                    dp(162f),
                )
            val hit = cache.get(key)
            if (hit != null) fillTitles(hit)
            else
                titleStatus(
                    if (q == failed)
                        I18n.resourceString(a, R.string.text_can_t_reach_the_internet)
                    else I18n.resourceString(a, R.string.text_searching)
                )
            if (Search.hasStremioApp(a)) {
                val sh = stremioCache.get(key)
                if (sh != null) fillStremio(sh)
            }
        }

        // Quick-open chips ONLY for enabled searchable apps that didn't already produce an API
        // result row
        var hasAppTargets = false
        if (q.length >= 2) {
            val targets = Search.appSearchTargets(searchableApps, q)
            val chips = ArrayList<View?>()
            for (t in targets) {
                if (groupedInApp.containsKey(t!!.pkg)) continue
                chips.add(
                    chip(
                        t.label,
                        { if (Search.openAppSearch(a, t)) host!!.onExternalLaunched() },
                    )
                )
            }
            if (!chips.isEmpty()) {
                hasAppTargets = true
                addRow(
                    I18n.resourceString(a, R.string.search_open_in_other_apps),
                    chips,
                    dp(40f),
                )
            }
        }

        if (
            local.isEmpty() &&
                groupedInApp.isEmpty() &&
                !hasAppTargets &&
                !(q.length >= 2 && Search.titlesEnabled(a))
        ) {
            addNote(
                if (q.length < 2) I18n.resourceString(a, R.string.search_keep_typing_all)
                else I18n.resourceString(a, R.string.text_no_results)
            )
        }
    }
    if (inResults) {
        val target = firstTabOrResult()
        if (target != null) target.requestFocus() else queryPill!!.requestFocus()
    }
}

internal fun SearchPanel.actions(): List<Array<Any?>?> {
    val l = ArrayList<Array<Any?>?>()
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_control_center),
            keywords(R.string.search_keywords_control_center),
            "controls",
            {
                close()
                host!!.openControlCenter()
            }
                as Runnable,
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_weather_forecast_0d1601),
            keywords(R.string.search_keywords_weather),
            "refresh",
            {
                close()
                host!!.openWeather()
            }
                as Runnable,
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_switch_profile),
            keywords(R.string.search_keywords_profile),
            "controls",
            {
                close()
                host!!.openProfilePicker()
            }
                as Runnable,
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_home_settings_c5e57e),
            keywords(R.string.search_keywords_home_settings),
            "gear",
            { host!!.openHomeSettings() } as Runnable,
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_refresh_carousel),
            keywords(R.string.search_keywords_refresh),
            "refresh",
            {
                close()
                host!!.refreshHome()
            }
                as Runnable,
        )
    )
    l.add(
        arrayOf<Any?>(
            "Wi-Fi",
            keywords(R.string.search_keywords_wifi),
            "wifi",
            settings(Settings.ACTION_WIFI_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            "Bluetooth",
            keywords(R.string.search_keywords_bluetooth),
            "gamepad",
            settings(Settings.ACTION_BLUETOOTH_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_sound),
            keywords(R.string.search_keywords_sound),
            "audio",
            settings("android.settings.SOUND_SETTINGS"),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_display),
            keywords(R.string.search_keywords_display),
            "present",
            settings(Settings.ACTION_DISPLAY_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_screen_saver),
            keywords(R.string.search_keywords_screen_saver),
            "moon",
            settings("android.settings.DREAM_SETTINGS"),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_date_time),
            keywords(R.string.search_keywords_date_time),
            "timer",
            settings(Settings.ACTION_DATE_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_accessibility),
            keywords(R.string.search_keywords_accessibility),
            "accessibility",
            settings(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_apps_825c0a),
            keywords(R.string.search_keywords_apps),
            "memory",
            settings(Settings.ACTION_APPLICATION_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_storage),
            keywords(R.string.search_keywords_storage),
            "memory",
            settings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        )
    )
    l.add(
        arrayOf<Any?>(
            I18n.resourceString(a, R.string.text_tv_settings_32ce87),
            keywords(R.string.search_keywords_tv_settings),
            "gear",
            settings(Settings.ACTION_SETTINGS),
        )
    )
    return l
}

internal fun SearchPanel.settings(action: String?): Runnable {
    return Runnable {
        if (
            Suggestions.start(a!!, Intent(action)) ||
                Suggestions.start(a, Intent(Settings.ACTION_SETTINGS))
        ) {
            host!!.onExternalLaunched()
        }
    }
}

internal fun SearchPanel.setItems(row: LinearLayout, items: List<View?>) {
    row.removeAllViews()
    for (i in items.indices) {
        val v = items.get(i)
        if (v!!.getId() == View.NO_ID) v.setId(View.generateViewId())
        val lp =
            if (v.getLayoutParams() is LinearLayout.LayoutParams)
                v.getLayoutParams() as LinearLayout.LayoutParams?
            else
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
        lp!!.rightMargin = dp(14f)
        row.addView(v, lp)
    }
    if (!items.isEmpty()) {
        items.get(0)!!.setNextFocusLeftId(items.get(0)!!.getId())
        val last = items.get(items.size - 1)
        last!!.setNextFocusRightId(last.getId())
    }
}

internal fun SearchPanel.addNote(s: String?) {
    val t = text(14f, Ui.font(a, "regular"), 0.6f)
    t.setText(s)
    t.setShadowLayer(0f, 0f, 0f, 0)
    t.setPadding(dp(22f), dp(20f), dp(22f), 0)
    list!!.addView(t)
}

internal fun SearchPanel.fillStremio(ts: List<Search.Title?>?) {
    if (TAB_ALL != activeTab && TAB_TITLES != activeTab) return
    val listed = HashSet<String?>()
    val jw = cache.get(q().lowercase())
    if (jw != null) for (t in jw) if (!t!!.imdb!!.isEmpty()) listed.add(t.imdb)
    val cards = ArrayList<View?>()
    for (t in ts!!) if (!listed.contains(t!!.imdb)) cards.add(titleCard(t))
    if (cards.isEmpty()) return
    if (stremioRow == null) {
        val names = ArrayList<String?>()
        for (p in Suggestions.stremioApps(a)) names.add(p!!.name)
        if (names.isEmpty()) names.add(Suggestions.stremioApp(a)!!.name)
        stremioRow =
            addRow(
                I18n.resourceString(
                    a,
                    R.string.search_available_on,
                    android.text.TextUtils.join(" \u00b7 ", names),
                ),
                cards,
                dp(162f),
            )
    } else {
        setItems(stremioRow!!, cards)
    }
}

internal fun SearchPanel.twoLineCell(
    art: View?,
    w: Int,
    h: Int,
    title: String?,
    subtitle: String?,
    radius: Int,
): View {
    return SearchUi.result(art!!, w, h, radius, title, subtitle, false)
}

internal fun SearchPanel.chip(label: String?, click: Runnable?): View {
    val t = SearchUi.chip(a!!, label!!, false)
    t.setOnClickListener({ v -> click!!.run() })
    t.setLayoutParams(LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28f)))
    return t
}

internal fun SearchPanel.round(v: View, r: Int) {
    v.setOutlineProvider(
        object : ViewOutlineProvider() {
            public override fun getOutline(view: View?, o: Outline?) {
                o!!.setRoundRect(0, 0, view!!.getWidth(), view.getHeight(), r.toFloat())
            }
        }
    )
    v.setClipToOutline(true)
}

internal fun SearchPanel.load(iv: ImageView, url: String?, width: Int, hideWhenLoaded: View?) {
    iv.setTag(url)
    val mem = bitmaps.get(url)
    if (mem != null) {
        iv.setImageBitmap(mem)
        if (hideWhenLoaded != null) hideWhenLoaded.setVisibility(View.GONE)
        return
    }
    img!!.execute({
        if (closed || url != iv.getTag()) return@execute
        val b =
            if (url!!.startsWith(Search.APP_ICON))
                appIcon(url.substring(Search.APP_ICON.length), Math.max(64, width))
            else Suggestions.image(a, url, "", Math.max(64, width))
        if (b == null) return@execute
        host!!
            .handler()!!
            .post({
                if (closed) return@post
                bitmaps.put(url, b)
                if (url == iv.getTag()) {
                    iv.setImageBitmap(b)
                    iv.setAlpha(0f)
                    iv.animate()!!.alpha(1f).setDuration(160).start()
                    if (hideWhenLoaded != null) hideWhenLoaded.setVisibility(View.GONE)
                }
            })
    })
}

// ---------------------------------------------------------------- keys and lifecycle

internal fun SearchPanel.dispatch(ev: KeyEvent): Boolean {
    val k = ev.getKeyCode()
    val down = ev.getAction() == KeyEvent.ACTION_DOWN
    if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
        if (!down) {
            if (sheet != null) {
                closeSheet()
            } else if (queryEdit!!.isFocused()) {
                hideSoftKeyboard()
                queryPill!!.requestFocus()
            } else {
                host!!.closeSearch()
            }
        }
        return true
    }
    if (sheet != null) {
        return false
    }
    if (k == KeyEvent.KEYCODE_SEARCH || k == KeyEvent.KEYCODE_VOICE_ASSIST) {
        if (!down && ev.getRepeatCount() == 0) {
            if (mic != null) mic!!.requestFocus()
            hideSoftKeyboard()
            listen()
        }
        return true
    }
    val f = a!!.getCurrentFocus()
    if (f == null || !isInside(f, layer)) {
        if (
            (down &&
                ((k == KeyEvent.KEYCODE_DPAD_UP ||
                    k == KeyEvent.KEYCODE_DPAD_DOWN ||
                    k == KeyEvent.KEYCODE_DPAD_LEFT ||
                    k == KeyEvent.KEYCODE_DPAD_RIGHT ||
                    k == KeyEvent.KEYCODE_DPAD_CENTER)))
        ) {
            queryPill!!.requestFocus()
            return true
        }
    }

    // While actively editing inside the soft keyboard
    if (f === queryEdit) {
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                hideSoftKeyboard()
                val target = firstTabOrResult()
                if (target != null) target.requestFocus() else queryPill!!.requestFocus()
            }
            return true
        }
        return false
    }

    // Focused on the clickable search box pill (keyboard closed)
    if (f === queryPill) {
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
            if (!down) openSoftKeyboard()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                val target = firstTabOrResult()
                if (target != null) target.requestFocus()
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_LEFT) {
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down) {
                val next =
                    if (clearBtn!!.getVisibility() == View.VISIBLE) clearBtn
                    else (if (mic != null) mic else sourcesBtn)
                next!!.requestFocus()
            }
            return true
        }
    }

    // Hardware keyboard typing while focus is elsewhere appends to queryEdit
    if (k == KeyEvent.KEYCODE_DEL) {
        if (down) backspace()
        return true
    }
    if (down && k != KeyEvent.KEYCODE_DPAD_CENTER && k != KeyEvent.KEYCODE_ENTER) {
        val ch = ev.getUnicodeChar()
        if (ch > 0 && !Character.isISOControl(ch)) {
            type((ch.toChar()).toString())
            return true
        }
    }

    if (f === clearBtn || f === mic || f === sourcesBtn) {
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                val target = firstTabOrResult()
                if (target != null) target.requestFocus()
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP) return true
    }

    if (f != null && f.getParent() === tabRow) {
        if (k == KeyEvent.KEYCODE_DPAD_UP) {
            if (down) queryPill!!.requestFocus()
            return true
        }
        if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) {
                val first = firstResult()
                if (first != null) first.requestFocus()
            }
            return true
        }
    }

    if (
        k == KeyEvent.KEYCODE_DPAD_UP &&
            f != null &&
            isInside(f, list) &&
            f.getParent() === firstRow()
    ) {
        if (down) {
            if (tabScroll!!.getVisibility() == View.VISIBLE && tabRow!!.getChildCount() > 0) {
                tabRow.getChildAt(0)!!.requestFocus()
            } else {
                queryPill!!.requestFocus()
            }
        }
        return true
    }
    return false
}

internal fun SearchPanel.close() {
    hideSoftKeyboard()
    host!!.closeSearch()
}

internal fun SearchPanel.text(sp: Float, tf: Typeface?, alpha: Float): TextView {
    val t = TextView(a)
    Ui.textSize(t, sp)
    t.setTypeface(tf)
    t.setTextColor(Color.WHITE)
    t.setAlpha(alpha)
    t.setShadowLayer(10f, 0f, 2f, -0x67000000)
    return t
}

internal fun SearchPanel.syncEditTextFromQuery() {
    suppressTextWatch = true
    try {
        val text = query.toString()
        if (text != queryEdit!!.getText()!!.toString()) {
            queryEdit.setText(text)
            queryEdit.setSelection(text.length)
        }
    } finally {
        suppressTextWatch = false
    }
}

internal fun SearchPanel.rebuildTabs(q: String, groupedInApp: Map<String?, List<Search.InAppResult?>?>?) {
    if (q.length < 2) {
        tabScroll!!.setVisibility(View.GONE)
        tabDivider!!.setVisibility(View.GONE)
        tabRow!!.removeAllViews()
        activeTab = TAB_ALL
        return
    }
    // Build ordered tab list: All, Movies & TV (if enabled), plus one tab per API app that
    // returned results
    val tabs = ArrayList<Array<String?>?>()
    tabs.add(arrayOf<String?>(TAB_ALL, I18n.resourceString(a, R.string.search_tab_all)))
    if (Search.titlesEnabled(a)) {
        val tHits = cache.get(q.lowercase())
        var tLabel = I18n.resourceString(a, R.string.text_movies_tv)
        if (tHits != null && !tHits.isEmpty()) tLabel += " (" + tHits.size + ")"
        tabs.add(arrayOf<String?>(TAB_TITLES, tLabel))
    }
    for (entry in groupedInApp!!.entries) {
        val bucket = entry.value
        if (bucket!!.isEmpty()) continue
        var appName = bucket.get(0)!!.appName
        if (appName == null || appName.isEmpty()) appName = entry.key
        tabs.add(arrayOf<String?>("app:" + entry.key, appName + " (" + bucket.size + ")"))
    }

    // Validate activeTab still exists
    var valid = false
    for (t in tabs) {
        if (t!![0] == activeTab) {
            valid = true
            break
        }
    }
    if (!valid) activeTab = TAB_ALL

    var prevFocusedTabId: String? = null
    val curFocus = a!!.getCurrentFocus()
    if (curFocus != null && curFocus.getParent() === tabRow && curFocus.getTag() is String) {
        prevFocusedTabId = curFocus.getTag() as String?
    }

    tabRow!!.removeAllViews()
    var restoreTabFocus: View? = null
    val tabViews = ArrayList<View?>()
    for (i in tabs.indices) {
        val tabId = tabs.get(i)!![0]
        val tabLabel = tabs.get(i)!![1]
        val selected = tabId == activeTab

        val tv = SearchUi.chip(a, tabLabel!!, selected)
        tv.setId(View.generateViewId())
        tv.setTag(tabId)
        tv.setOnClickListener({ v ->
            if (tabId != activeTab) {
                activeTab = tabId
                render()
                for (cIdx in 0 until tabRow.getChildCount()) {
                    val child = tabRow.getChildAt(cIdx)
                    if (tabId == child!!.getTag()) {
                        child.requestFocus()
                        break
                    }
                }
            }
        })
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(29f))
        if (i > 0) lp.setMarginStart(dp(8f))
        tabRow.addView(tv, lp)
        tabViews.add(tv)
        if (tabId == prevFocusedTabId) restoreTabFocus = tv
    }
    if (!tabViews.isEmpty()) {
        tabViews.get(0)!!.setNextFocusLeftId(tabViews.get(0)!!.getId())
        tabViews
            .get(tabViews.size - 1)!!
            .setNextFocusRightId(tabViews.get(tabViews.size - 1)!!.getId())
        for (tv in tabViews) {
            tv!!.setNextFocusUpId(queryPill!!.getId())
        }
    }

    tabScroll!!.setVisibility(View.VISIBLE)
    tabDivider!!.setVisibility(View.VISIBLE)
    if (restoreTabFocus != null) restoreTabFocus.requestFocus()
}

internal fun SearchPanel.keywords(resourceId: Int): String? {
    if (keywordResources == null) keywordResources = I18n.languageResources(a!!)
    var value = keywordCache.get(resourceId)
    if (value == null) {
        value = mergeKeywords(keywordResources!!, resourceId)
        keywordCache.put(resourceId, value)
    }
    return value
}

internal fun SearchPanel.openSoftKeyboard() {
    if (closed) return
    queryPill!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
    queryEdit!!.setClickable(true)
    queryEdit.setFocusable(true)
    queryEdit.setFocusableInTouchMode(true)
    queryEdit.setShowSoftInputOnFocus(true)
    queryEdit.requestFocus()
    queryEdit.setSelection(if (queryEdit.getText() != null) queryEdit.getText()!!.length else 0)
    queryEdit.post({
        if (closed) return@post
        try {
            val imm = a!!.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
            if (imm != null) {
                if (!imm.showSoftInput(queryEdit, InputMethodManager.SHOW_IMPLICIT)) {
                    imm.showSoftInput(queryEdit, InputMethodManager.SHOW_FORCED)
                }
            }
        } catch (ignored: Throwable) {}
    })
}

internal fun SearchPanel.hideSoftKeyboard() {
    queryEdit!!.setShowSoftInputOnFocus(false)
    try {
        val imm = a!!.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
        if (imm != null) {
            imm.hideSoftInputFromWindow(queryEdit.getWindowToken(), 0)
        }
    } catch (ignored: Throwable) {}

    queryEdit.clearFocus()
    queryEdit.setClickable(false)
    queryEdit.setFocusable(false)
    queryEdit.setFocusableInTouchMode(false)
    queryPill!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
}

internal fun SearchPanel.type(s: String?) {
    if (s == null || s.isEmpty()) return
    if (s == " " && (query.length == 0 || query.get(query.length - 1) == ' ')) return
    query.append(s)
    syncEditTextFromQuery()
    changed()
}

// ---------------------------------------------------------------- dictation

/** Focused white; red while listening; glass otherwise. */
internal fun SearchPanel.paintMic() {
    if (mic == null) return
    val f = mic!!.isFocused()
    micBg!!.setColor(if (listening) -0xc4d0 else if (f) -0xd000001 else 0x1EFFFFFF)
    micBg!!.setStroke(
        Math.max(1, dp(0.8f)),
        if (listening) -0xc4d0 else if (f) -0x1 else 0x2EFFFFFF,
    )
    mic!!.setImageBitmap(
        Glyphs.get("mic", dp(20f), if (listening || !f) -0xb0b0a else -0xeeeeec)
    )
}

internal fun SearchPanel.listen() {
    if (listening) {
        if (recognizer != null) recognizer!!.stopListening()
        return
    }
    if (!live) {
        prompt()
        return
    }
    if (
        a!!.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
    ) {
        a.requestPermissions(arrayOf<String?>(Manifest.permission.RECORD_AUDIO), REQ_MIC)
        return
    }
    try {
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(a)
            recognizer!!.setRecognitionListener(Dictation())
        }
        listening = true
        heard = false
        paintMic()
        showQuery()
        recognizer!!.startListening(speechIntent())
    } catch (e: Exception) {
        stopped()
        prompt()
    }
}

internal fun SearchPanel.onMicPermission(granted: Boolean) {
    if (granted) listen() else prompt()
}

internal fun SearchPanel.onVoice(data: Intent?) {
    if (data == null) return
    val r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
    if (r != null && !r.isEmpty()) setQuery(r.get(0))
}

internal fun SearchPanel.firstKey(): View? {
    return queryPill
}

internal fun SearchPanel.updateQueryPillStyle(active: Boolean) {
    queryPillBg!!.setColor(if (active) 0x2EFFFFFF else 0x1CFFFFFF)
    queryPillBg.setStroke(
        Math.max(1, dp(if (active) 2f else 1.2f)),
        if (active) -0xd000001 else 0x33FFFFFF,
    )
    queryPill!!
        .animate()!!
        .scaleX(if (active) 1.015f else 1f)
        .scaleY(if (active) 1.015f else 1f)
        .setDuration(150)
        .setInterpolator(MainActivity.LIFT)
        .start()
}

internal fun SearchPanel.release() {
    closed = true
    hideSoftKeyboard()
    if (recognizer != null) {
        recognizer!!.destroy()
        recognizer = null
    }
    host!!.handler()!!.removeCallbacks(fetch)
    Search.cancel()
    net!!.shutdownNow()
    img!!.shutdownNow()
    bitmaps.evictAll()
}
