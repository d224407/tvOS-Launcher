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
import com.techgenius.tvoslauncher.home.noteLaunched
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.search.Search.InAppResult
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.concurrent.Executors

internal fun SearchPanel.wireHeaderFocus() {
    val hasClear = clearBtn!!.getVisibility() == View.VISIBLE
    val afterPill = if (hasClear) clearBtn else (if (mic != null) mic else sourcesBtn)
    queryPill!!.setNextFocusLeftId(queryPill.getId())
    queryPill.setNextFocusUpId(queryPill.getId())
    queryPill.setNextFocusRightId(afterPill!!.getId())

    if (hasClear) {
        clearBtn!!.setNextFocusLeftId(queryPill.getId())
        clearBtn!!.setNextFocusUpId(clearBtn!!.getId())
        clearBtn!!.setNextFocusRightId(if (mic != null) mic!!.getId() else sourcesBtn!!.getId())
    }
    if (mic != null) {
        mic!!.setNextFocusLeftId(if (hasClear) clearBtn!!.getId() else queryPill.getId())
        mic!!.setNextFocusUpId(mic!!.getId())
        mic!!.setNextFocusRightId(sourcesBtn!!.getId())
    }
    sourcesBtn!!.setNextFocusLeftId(
        if (mic != null) mic!!.getId()
        else (if (hasClear) clearBtn!!.getId() else queryPill.getId())
    )
    sourcesBtn!!.setNextFocusUpId(sourcesBtn!!.getId())
    sourcesBtn!!.setNextFocusRightId(sourcesBtn!!.getId())
}

internal fun SearchPanel.offerButton(t: Search.Title?, o: Search.Offer): View {
    val b = LinearLayout(a)
    b.setOrientation(LinearLayout.HORIZONTAL)
    b.setGravity(Gravity.CENTER_VERTICAL)
    b.setFocusable(true)
    b.setClickable(true)
    b.setPadding(dp(8f), 0, dp(16f), 0)
    val bg = GradientDrawable()
    bg.setCornerRadius(dp(20f).toFloat())
    bg.setColor(0x33FFFFFF)
    b.setBackground(bg)
    val logo = ImageView(a)
    logo.setScaleType(ImageView.ScaleType.FIT_CENTER)
    round(logo, dp(6f))
    val llp = LinearLayout.LayoutParams(dp(26f), dp(26f))
    llp.rightMargin = dp(10f)
    b.addView(logo, llp)
    if (!o.icon!!.isEmpty()) load(logo, o.icon, dp(26f), null)
    else logo.setImageBitmap(Glyphs.get("present", dp(26f), Color.WHITE))
    val name = text(15f, Ui.font(a, "semibold"), 1f)
    name.setShadowLayer(0f, 0f, 0f, 0)
    name.setSingleLine(true)
    name.setEllipsize(TextUtils.TruncateAt.END)
    val have = o.installed()
    name.setText(
        I18n.resourceString(
            a,
            if (have) R.string.search_open_in else R.string.search_get_app,
            o.service,
        )
    )
    b.addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    val kind = text(12f, Ui.font(a, "medium"), 0.7f)
    kind.setShadowLayer(0f, 0f, 0f, 0)
    val notInstalled = I18n.resourceString(a, R.string.text_not_installed)
    val kindLabel = o.label(a)
    kind.setText(
        if (have) kindLabel
        else if (kindLabel!!.isEmpty()) notInstalled
        else kindLabel + "  \u00b7  " + notInstalled
    )
    b.addView(kind)
    b.setOnFocusChangeListener({ v, has ->
        bg.setColor(if (has) Color.WHITE else 0x33FFFFFF)
        name.setTextColor(if (has) -0xeeeeec else Color.WHITE)
        kind.setTextColor(if (has) -0xeeeeec else Color.WHITE)
        v!!
            .animate()!!
            .scaleX(if (has) 1.05f else 1f)
            .scaleY(if (has) 1.05f else 1f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .start()
    })
    b.setPivotX(0f)
    b.setOnClickListener({ v ->
        if (o.installed()) {
            host!!.noteLaunched(o.pkg)
            Search.open(a, t, o)
            host.onExternalLaunched()
        } else {
            Search.get(a, o)
            host!!.onExternalLaunched()
        }
    })
    return b
}

// ---------------------------------------------------------------- per-app grouping & tabs

internal fun SearchPanel.groupInAppByPkg(
    items: List<Search.InAppResult?>?
): Map<String?, List<Search.InAppResult?>?> {
    val byPkg = LinkedHashMap<String?, MutableList<Search.InAppResult?>?>()
    if (items == null) return byPkg
    for (r in items) {
        if (r == null || r.pkg == null || r.pkg!!.isEmpty()) continue
        if (!Search.isSearchAppEnabled(a, r.pkg)) continue
        var bucket: MutableList<Search.InAppResult?>? = byPkg[r.pkg]
        if (bucket == null) {
            bucket = ArrayList<InAppResult?>()
            byPkg.put(r.pkg, bucket)
        }
        bucket.add(r)
    }
    return byPkg
}

internal fun SearchPanel.renderSingleAppTab(q: String?, pkg: String?, appItems: List<Search.InAppResult?>?) {
    // Optional quick-open chip for full search inside this app
    var matchTarget: Search.AppSearchTarget? = null
    for (t in Search.appSearchTargets(searchableApps, q)) {
        if (pkg == t!!.pkg) {
            matchTarget = t
            break
        }
    }
    if (appItems == null || appItems.isEmpty()) {
        addNote(I18n.resourceString(a, R.string.search_no_results_in_app))
        if (matchTarget != null) {
            val ft = matchTarget
            val chips = ArrayList<View?>()
            chips.add(
                chip(
                    I18n.resourceString(a, R.string.search_open_search_in_app, ft.label),
                    { if (Search.openAppSearch(a, ft)) host!!.onExternalLaunched() },
                )
            )
            addRow(ft.label, chips, dp(40f))
        }
        return
    }
    val landscape = appItems.get(0)!!.landscape
    val appName = appItems.get(0)!!.appName
    val perRow = if (landscape) 4 else 6
    val rowH = if (landscape) dp(134f) else dp(162f)
    var start = 0
    while (start < appItems.size) {
        val cards = ArrayList<View?>()
        val end = Math.min(appItems.size, start + perRow)
        for (i in start until end) {
            cards.add(inAppCard(appItems.get(i)!!))
        }
        val header = if (start == 0) appName else ""
        addRow(header, cards, rowH)
        start += perRow
    }
    if (matchTarget != null) {
        val ft = matchTarget
        val chips = ArrayList<View?>()
        chips.add(
            chip(
                I18n.resourceString(a, R.string.search_open_full_search_in_app, ft.label),
                { if (Search.openAppSearch(a, ft)) host!!.onExternalLaunched() },
            )
        )
        addRow("", chips, dp(40f))
    }
}

internal fun SearchPanel.appIcon(pkg: String?, size: Int): Bitmap? {
    try {
        val d = a!!.getPackageManager()!!.getApplicationIcon(pkg!!)
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(android.graphics.Canvas(b))
        return b
    } catch (e: Exception) {
        return null
    }
}

/** Before typing: recent searches and what is trending in the carousel. */
internal fun SearchPanel.renderSuggestions() {
    val recent = Search.recent(a)
    if (!recent.isEmpty()) {
        val chips = ArrayList<View?>()
        for (r in recent) chips.add(chip(r, { setQuery(r) }))
        chips.add(
            chip(
                I18n.resourceString(a, R.string.text_clear_aeec76),
                {
                    Search.clearRecent(a)
                    render()
                    queryPill!!.requestFocus()
                },
            )
        )
        addRow(I18n.resourceString(a, R.string.text_recent_searches), chips, dp(44f))
    }
    val trend = ArrayList<View?>()
    val seen = HashSet<String?>()
    var items: List<Suggestions.Item?>? = host!!.heroItems()
    if (items == null || items.isEmpty()) items = Suggestions.cached(a, true)
    if (items != null) {
        for (it in items) {
            if (
                "news" == it!!.type ||
                    it.title == null ||
                    it.title!!.isEmpty() ||
                    !seen.add(it.title)
            )
                continue
            if (!it.pkg!!.isEmpty()) continue
            trend.add(chip(it.title, { setQuery(it.title) }))
            if (trend.size >= 10) break
        }
    }
    if (!trend.isEmpty()) addRow(I18n.resourceString(a, R.string.text_trending), trend, dp(44f))
    if (recent.isEmpty() && trend.isEmpty()) {
        addNote(I18n.resourceString(a, R.string.search_empty_hint))
    }
}
