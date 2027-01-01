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
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.FootballCallback
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.MatchItem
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

internal fun HomeDashboard.showFavoriteTeamsDialog(host: MainActivity?, onUpdated: Runnable?) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 560))

    val title = TextView(host)
    title.setText("★ " + I18n.resourceString(host, R.string.text_football_fav_teams))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    // Custom team input row
    val customRow = LinearLayout(host)
    customRow.setOrientation(LinearLayout.HORIZONTAL)
    customRow.setGravity(Gravity.CENTER_VERTICAL)
    customRow.setClipChildren(false)
    customRow.setClipToPadding(false)
    val crlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    crlp.topMargin = dp(host, 10)

    val input = EditText(host)
    input.setHint(I18n.resourceString(host, R.string.text_enter_any_club_or_national_team))
    input.setHintTextColor(0x77FFFFFF)
    input.setTextColor(Color.WHITE)
    input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    input.setSingleLine(true)
    input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI)
    input.setPadding(dp(host, 12), dp(host, 9), dp(host, 12), dp(host, 9))
    val inBg = GradientDrawable()
    inBg.setCornerRadius(dp(host, 10).toFloat())
    inBg.setColor(0x22FFFFFF)
    inBg.setStroke(dp(host, 1), 0x44FFFFFF)
    input.setBackground(inBg)
    customRow.addView(
        input,
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
    )

    val addBtn = createActionPill(host, "+ " + I18n.resourceString(host, R.string.text_add))
    val ablp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    ablp.leftMargin = dp(host, 8)
    addBtn.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                val t =
                    if (input.getText() != null)
                        input.getText()!!.toString().trim({ it <= ' ' })
                    else ""
                if (!t.isEmpty()) {
                    addCustomFavoriteTeam(host, t)
                    fetchFootballMatches(
                        host,
                        true,
                        object : FootballCallback {
                            public override fun onResult(matches: List<MatchItem?>?) {
                                if (onUpdated != null) onUpdated.run()
                            }
                        },
                    )
                    d.dismiss()
                    showFavoriteTeamsDialog(host, onUpdated)
                }
            }
        }
    )
    customRow.addView(addBtn, ablp)
    panel.addView(customRow, crlp)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val favs = getFavoriteTeams(host)
    val allTeams = ArrayList<String?>()
    for (f in favs) {
        if (!allTeams.contains(f)) allTeams.add(f)
    }
    for (p in POPULAR_TEAMS) {
        if (!allTeams.contains(p)) allTeams.add(p)
    }

    for (team in allTeams) {
        val isFav = favs.contains(team)
        val row = createActionPill(host, (if (isFav) "★  " else "☆  ") + team!!)
        row.setTextColor(if (isFav) -0x21fb9 else Color.WHITE)
        val rlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        rlp.topMargin = dp(host, 6)
        row.setOnClickListener(
            object : View.OnClickListener {
                public override fun onClick(v: View) {
                    toggleFavoriteTeam(host, team)
                    val nowFav = getFavoriteTeams(host).contains(team)
                    row.setText((if (nowFav) "★  " else "☆  ") + team)
                    row.setTextColor(if (nowFav) -0x21fb9 else Color.WHITE)
                    fetchFootballMatches(
                        host,
                        true,
                        object : FootballCallback {
                            public override fun onResult(matches: List<MatchItem?>?) {
                                if (onUpdated != null) onUpdated.run()
                            }
                        },
                    )
                }
            }
        )
        col.addView(row, rlp)
    }

    addModalScrollList(host, panel, col, 270, 10)

    presentNativeGlassDialog(host, d, panel)
}
