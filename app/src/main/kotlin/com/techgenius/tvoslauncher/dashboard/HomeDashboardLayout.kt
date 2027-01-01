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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.NavBridge
import com.techgenius.tvoslauncher.ui.LiquidGlass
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

internal fun HomeDashboard.registerCardRefresher(card: View?, refresher: Runnable?) {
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

internal fun HomeDashboard.refreshCardsInPlace(cards: List<View?>?) {
    if (cards == null) return
    for (i in cards.indices) {
        val card = cards.get(i)
        if (card == null) continue
        val r = sCardRefreshers.get(card)
        if (r != null) r.run()
    }
}

/** Builds the 4-widget horizontal dashboard row. */
internal fun HomeDashboard.buildDashboardView(
    host: MainActivity?,
    glassSource: LiquidGlass.Backdrop?,
    screenW: Int,
    screenH: Int,
    unit: Float,
    outCards: MutableList<View?>?,
): View {
    return buildDashboardViewInternal(host, outCards, null)
}

internal fun HomeDashboard.buildRow(
    host: MainActivity?,
    unit: Float,
    screenW: Int,
    side: Int,
    outCards: MutableList<View?>?,
    glassSource: LiquidGlass.Backdrop?,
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

internal fun HomeDashboard.buildDashboardView(host: MainActivity?, nav: NavBridge?): View {
    return buildDashboardViewInternal(host, null, nav)
}

internal fun HomeDashboard.buildDashboardViewInternal(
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

internal fun HomeDashboard.createWidgetCardById(host: MainActivity?, id: String?, nav: NavBridge?): View? {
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
