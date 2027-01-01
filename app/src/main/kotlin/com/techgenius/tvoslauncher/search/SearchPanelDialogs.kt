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
import com.techgenius.tvoslauncher.home.match
import com.techgenius.tvoslauncher.home.roundedOutline
import com.techgenius.tvoslauncher.home.text
import com.techgenius.tvoslauncher.home.toast
import com.techgenius.tvoslauncher.search.Search.InAppResult
import com.techgenius.tvoslauncher.search.SearchPanel.Companion.REQ_VOICE
import com.techgenius.tvoslauncher.settings.PreferenceItem
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList
import java.util.HashSet
import java.util.LinkedHashMap
import java.util.concurrent.Executors

internal fun SearchPanel.prompt() {
    if (!voice) {
        host!!.toast(
            I18n.resourceString(a, R.string.text_voice_input_isn_t_available_on_this_tv)
        )
        return
    }
    try {
        val i = speechIntent()
        i!!.removeExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS)
        a!!.startActivityForResult(i, REQ_VOICE)
    } catch (e: Exception) {
        host!!.toast(
            I18n.resourceString(a, R.string.text_voice_input_isn_t_available_on_this_tv)
        )
    }
}

// ---------------------------------------------------------------- Searchable Apps filter sheet

internal fun SearchPanel.showSourcesSheet(from: View?) {
    closeSheet()
    sheetReturn = from
    val s = FrameLayout(a!!)
    s.setClickable(true)
    s.setBackgroundColor(0x70000000)
    s.setElevation(dp(36f).toFloat())
    s.setOnClickListener({ v -> closeSheet() })
    s.setFocusable(false)

    val panelW = Math.min(dp(560f), host!!.screenW() - dp(96f))
    val panelH = Math.min(dp(420f), host.screenH() - dp(72f))
    val card = LinearLayout(a)
    card.setOrientation(LinearLayout.VERTICAL)
    card.setClickable(true)
    card.setFocusable(false)
    card.setBackgroundColor(-0xfe8e6de)
    card.setOutlineProvider(roundedOutline(floatArrayOf(dp(22f).toFloat())))
    card.setClipToOutline(true)
    card.setElevation(dp(30f).toFloat())

    val hdr = LinearLayout(a)
    hdr.setOrientation(LinearLayout.HORIZONTAL)
    hdr.setGravity(Gravity.CENTER_VERTICAL)
    hdr.setPadding(dp(22f), dp(16f), dp(18f), dp(12f))

    val title = text(16f, Ui.font(a, "semibold"), 1f)
    title.setText(I18n.resourceString(a, R.string.search_sources_title))
    title.setTextColor(-0x1)
    title.setShadowLayer(0f, 0f, 0f, 0)
    hdr.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

    val resetBtn =
        chip(
            I18n.resourceString(a, R.string.search_reset_defaults),
            {
                Search.resetSearchAppPreferences(a)
                searchableApps = Search.discoverSearchableApps(a)
                inAppCache.clear()
                showSourcesSheet(from)
                changed()
            },
        )
    hdr.addView(resetBtn)
    card.addView(hdr)

    val sub = text(11.5f, Ui.font(a, "regular"), 0.7f)
    sub.setText(I18n.resourceString(a, R.string.search_sources_subtitle))
    sub.setShadowLayer(0f, 0f, 0f, 0)
    sub.setPadding(dp(22f), 0, dp(22f), dp(10f))
    card.addView(sub)

    val div = View(a)
    div.setBackgroundColor(0x1FFFFFFF)
    card.addView(div, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

    val sv = ScrollView(a)
    sv.setVerticalScrollBarEnabled(false)
    val rows = LinearLayout(a)
    rows.setOrientation(LinearLayout.VERTICAL)
    rows.setPadding(dp(16f), dp(10f), dp(16f), dp(16f))

    val allApps = Search.discoverAllSearchableApps(a)
    var firstRowView: View? = null
    for (entry in allApps) {
        val meta =
            (I18n.resourceString(
                a,
                if (entry!!.hasApi) R.string.settings_in_app_tab_api
                else R.string.search_app_shortcut,
            ) + " · " + entry.pkg)
        val row =
            PreferenceItem(
                a,
                entry.label!!,
                meta,
                Search.isSearchAppEnabled(a, entry.pkg),
                PreferenceItem.Style.CHOICE,
            )
        row.setOnClickListener({ v ->
            val next = !Search.isSearchAppEnabled(a, entry.pkg)
            Search.setSearchAppEnabled(a, entry.pkg, next)
            searchableApps = Search.discoverSearchableApps(a)
            inAppCache.clear()
            row.update(meta, next)
            if (q().length >= 2) changed()
        })

        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.bottomMargin = dp(6f)
        rows.addView(row, rlp)
        if (firstRowView == null) firstRowView = row
    }
    if (allApps.isEmpty()) {
        val none = text(13f, Ui.font(a, "regular"), 0.65f)
        none.setText(I18n.resourceString(a, R.string.search_no_searchable_apps_tv))
        none.setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
        rows.addView(none)
    }
    sv.addView(rows)
    card.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

    s.addView(card, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))
    layer!!.addView(s, match())
    sheet = s
    s.setAlpha(0f)
    card.setScaleX(0.95f)
    card.setScaleY(0.95f)
    s.animate()!!.alpha(1f).setDuration(180).start()
    card
        .animate()!!
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(200)
        .setInterpolator(MainActivity.LIFT)
        .start()
    if (firstRowView != null) firstRowView.requestFocus() else resetBtn.requestFocus()
}

// ---------------------------------------------------------------- How to Watch sheet

internal fun SearchPanel.showSheet(t: Search.Title, from: View?) {
    Search.remember(a, q())
    sheetReturn = from
    val s = FrameLayout(a!!)
    s.setClickable(true)
    s.setBackgroundColor(0x66000000)
    s.setElevation(dp(36f).toFloat())
    s.setOnClickListener({ v -> closeSheet() })
    s.setFocusable(false)

    val panelW = Math.min(dp(780f), Math.max(dp(520f), host!!.screenW() - dp(72f)))
    val panelH = Math.min(dp(448f), Math.max(dp(340f), host.screenH() - dp(60f)))
    val card = FrameLayout(a)
    card.setClickable(true)
    card.setFocusable(false)
    card.setBackgroundColor(-0xebe9e2)
    card.setOutlineProvider(roundedOutline(floatArrayOf(dp(24f).toFloat())))
    card.setClipToOutline(true)
    card.setElevation(dp(30f).toFloat())

    val back = ImageView(a)
    back.setScaleType(ImageView.ScaleType.CENTER_CROP)
    card.addView(back, match())
    val scrim = View(a)
    scrim.setBackground(
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(-0xfedebe4, -0x33edebe4, 0x4412141C),
        )
    )
    card.addView(scrim, match())
    val art = if (!t.backdrop!!.isEmpty()) t.backdrop else t.poster
    if (!art!!.isEmpty()) load(back, art, Math.min(1280, panelW), null)

    val col = LinearLayout(a)
    col.setOrientation(LinearLayout.VERTICAL)
    col.setClipChildren(false)
    col.setPadding(dp(30f), dp(28f), dp(30f), dp(24f))
    val title = text(28f, Ui.font(a, "display"), 1f)
    title.setText(t.title)
    title.setMaxLines(2)
    title.setEllipsize(TextUtils.TruncateAt.END)
    col.addView(title, LinearLayout.LayoutParams(dp(480f), ViewGroup.LayoutParams.WRAP_CONTENT))
    val meta = ArrayList<String?>()
    if (!t.year!!.isEmpty()) meta.add(t.year)
    meta.add(
        if (t.type == "tv") I18n.resourceString(a, R.string.text_series)
        else I18n.resourceString(a, R.string.text_movie)
    )
    if (!t.genres!!.isEmpty()) meta.add(t.genres)
    if (t.rating > 0) meta.add(String.format(java.util.Locale.US, "IMDb %.1f", t.rating))
    val m = text(13f, Ui.font(a, "medium"), 0.78f)
    m.setText(android.text.TextUtils.join("  \u00b7  ", meta))
    val mlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    mlp.topMargin = dp(6f)
    col.addView(m, mlp)
    if (!t.overview!!.isEmpty()) {
        val o = text(13.5f, Ui.font(a, "regular"), 0.85f)
        o.setText(t.overview)
        o.setMaxLines(3)
        o.setEllipsize(TextUtils.TruncateAt.END)
        o.setLineSpacing(0f, 1.15f)
        val olp = LinearLayout.LayoutParams(dp(430f), ViewGroup.LayoutParams.WRAP_CONTENT)
        olp.topMargin = dp(10f)
        col.addView(o, olp)
    }
    val how = text(12f, Ui.font(a, "semibold"), 0.72f)
    how.setText(I18n.resourceString(a, R.string.text_how_to_watch))
    how.setLetterSpacing(0.06f)
    val hlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    hlp.topMargin = dp(18f)
    hlp.bottomMargin = dp(8f)
    col.addView(how, hlp)
    val buttons = ArrayList<View?>()
    for (o in t.offers) {
        if (buttons.size >= 4) break
        val b = offerButton(t, o!!)
        val blp = LinearLayout.LayoutParams(dp(360f), dp(38f))
        blp.bottomMargin = dp(8f)
        col.addView(b, blp)
        buttons.add(b)
    }
    if (buttons.isEmpty()) {
        val none = text(14f, Ui.font(a, "regular"), 0.7f)
        none.setText(I18n.resourceString(a, R.string.text_not_streaming_right_now))
        col.addView(none)
    }
    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val border = View(a)
    val bdr = GradientDrawable()
    bdr.setCornerRadius(dp(24f).toFloat())
    bdr.setColor(Color.TRANSPARENT)
    bdr.setStroke(Math.max(1, dp(1f)), 0x33FFFFFF)
    border.setBackground(bdr)
    card.addView(border, match())

    s.addView(card, FrameLayout.LayoutParams(panelW, panelH, Gravity.CENTER))
    layer!!.addView(s, match())
    sheet = s
    s.setAlpha(0f)
    card.setScaleX(0.95f)
    card.setScaleY(0.95f)
    s.animate()!!.alpha(1f).setDuration(200).start()
    card
        .animate()!!
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(210)
        .setInterpolator(MainActivity.LIFT)
        .start()
    if (!buttons.isEmpty()) buttons.get(0)!!.requestFocus() else s.setFocusable(true)
    if (buttons.isEmpty()) s.requestFocus()
}

internal fun SearchPanel.closeSheet() {
    val s = sheet
    sheet = null
    if (s == null) return
    s.animate()!!.alpha(0f).setDuration(180).withEndAction({ layer!!.removeView(s) }).start()
    if (sheetReturn != null && sheetReturn!!.isAttachedToWindow()) sheetReturn!!.requestFocus()
    else queryPill!!.requestFocus()
}
