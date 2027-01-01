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

internal fun HomeDashboard.isWidgetCricketEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_CRICKET, true)
}

internal fun HomeDashboard.setWidgetCricketEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_CRICKET, en)!!.apply()
}

internal fun HomeDashboard.scoreboardUrl(code: String?, yyyymmdd: String?): String {
    val url =
        "https://site.api.espn.com/apis/site/v2/sports/soccer/" + code + "/scoreboard?limit=100"
    return if (yyyymmdd == null) url else url + "&dates=" + yyyymmdd
}

internal fun HomeDashboard.createCricketWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0xb52180)
    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle =
        WidgetUi.heading(host, I18n.resourceString(host, R.string.text_live_cricket_scores))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    htlp.leftMargin = 0
    head.addView(headerTitle, htlp)

    val badgeTv = TextView(host)
    badgeTv.setTextColor(-0xb52180)
    badgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f)
    badgeTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    head.addView(badgeTv)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val rowsBox = LinearLayout(host)
    rowsBox.setOrientation(LinearLayout.VERTICAL)
    val rblp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    rblp.topMargin = dp(host, 4)
    col.addView(rowsBox, rblp)

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val lastCricketSig = arrayOf<String?>("")
    val bindUi =
        object : Runnable {
            public override fun run() {
                if (sMemCricket.isEmpty()) {
                    if ("EMPTY" == lastCricketSig[0] && rowsBox.getChildCount() > 0) return
                    lastCricketSig[0] = "EMPTY"
                    rowsBox.removeAllViews()
                    val tv = TextView(host)
                    tv.setText(I18n.resourceString(host, R.string.text_loading_cricket_scores))
                    tv.setTextColor(-0x66000001)
                    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    rowsBox.addView(tv)
                    return
                }
                val m = sMemCricket.get(0)
                val sig =
                    (m!!.series +
                        "|" +
                        m.isLive +
                        "|" +
                        m.team1 +
                        "|" +
                        m.score1 +
                        "|" +
                        m.team2 +
                        "|" +
                        m.score2 +
                        "|" +
                        m.status +
                        (if (sMemCricket.size > 1)
                            ("|" +
                                sMemCricket.get(1)!!.team1 +
                                "|" +
                                sMemCricket.get(1)!!.status)
                        else ""))
                if (sig == lastCricketSig[0] && rowsBox.getChildCount() > 0) {
                    return
                }
                lastCricketSig[0] = sig
                rowsBox.removeAllViews()
                badgeTv.setText(if (m.isLive) "● LIVE" else m.series)

                val t1 = TextView(host)
                t1.setText(
                    (m.team1 +
                        (if (m.score1!!.isEmpty()) "" else ("  " + m.score1!!)) +
                        "   vs   " +
                        m.team2 +
                        (if (m.score2!!.isEmpty()) "" else ("  " + m.score2!!)))
                )
                t1.setTextColor(Color.WHITE)
                t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f)
                t1.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                t1.setSingleLine(true)
                t1.setEllipsize(TextUtils.TruncateAt.END)
                rowsBox.addView(t1)

                val st = TextView(host)
                st.setText(m.status)
                st.setTextColor(if (m.isLive) -0xb52180 else -0x47000001)
                st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                st.setSingleLine(true)
                st.setEllipsize(TextUtils.TruncateAt.END)
                rowsBox.addView(st)

                if (sMemCricket.size > 1) {
                    val m2 = sMemCricket.get(1)
                    val sub = TextView(host)
                    sub.setText(m2!!.team1 + " vs " + m2.team2 + " • " + m2.status)
                    sub.setTextColor(-0x77000001)
                    sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.8f)
                    sub.setSingleLine(true)
                    sub.setEllipsize(TextUtils.TruncateAt.END)
                    val slp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    slp.topMargin = dp(host, 2)
                    rowsBox.addView(sub, slp)
                }
            }
        }

    bindUi.run()
    fetchCricketMatches(host, false, bindUi)
    registerCardRefresher(card, { fetchCricketMatches(host, false, bindUi) })
    card.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                showCricketDialog(host, bindUi)
            }
        }
    )
    return card
}

internal fun HomeDashboard.showCricketDialog(host: MainActivity?, onUpdated: Runnable?) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 600))
    val title = TextView(host)
    title.setText(I18n.resourceString(host, R.string.text_live_cricket_scores))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    for (i in sMemCricket.indices) {
        val cm = sMemCricket.get(i)
        val line =
            ("[" +
                cm!!.series +
                "]  " +
                cm.team1 +
                (if (cm.score1!!.isEmpty()) "" else (" " + cm.score1!!)) +
                "  vs  " +
                cm.team2 +
                (if (cm.score2!!.isEmpty()) "" else (" " + cm.score2!!)) +
                "   —   " +
                cm.status)
        val row = createActionPill(host, line)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.topMargin = dp(host, 6)
        col.addView(row, rlp)
    }

    addModalScrollList(host, panel, col, 290, 10)

    val refreshBtn =
        createActionPill(host, "↻ " + I18n.resourceString(host, R.string.text_refresh_scores))
    val rblp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    rblp.topMargin = dp(host, 12)
    refreshBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                fetchCricketMatches(
                    host,
                    true,
                    object : Runnable {
                        public override fun run() {
                            if (onUpdated != null) onUpdated.run()
                            d.dismiss()
                            showCricketDialog(host, onUpdated)
                        }
                    },
                )
            }
        }
    )
    panel.addView(refreshBtn, rblp)

    presentNativeGlassDialog(host, d, panel)
    refreshBtn.requestFocus()
}
