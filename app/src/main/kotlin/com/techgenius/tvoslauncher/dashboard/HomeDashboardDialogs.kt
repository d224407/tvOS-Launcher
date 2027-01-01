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
import com.techgenius.tvoslauncher.home.addBlurredBackdrop
import com.techgenius.tvoslauncher.home.showMenu
import com.techgenius.tvoslauncher.media.Suggestions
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

internal fun HomeDashboard.showWidgetLongPressMenu(host: MainActivity?, anchorCard: View?, widgetId: String?) {
    val labels = ArrayList<String?>()
    val actions = ArrayList<Runnable?>()
    labels.add(I18n.resourceString(host, R.string.text_move))
    actions.add(
        object : Runnable {
            public override fun run() {
                startMovingWidget(host, widgetId)
            }
        }
    )
    labels.add(I18n.resourceString(host, R.string.text_disable))
    actions.add(
        object : Runnable {
            public override fun run() {
                setWidgetEnabledById(host, widgetId, false)
                refreshHostDashboardAndFocus(host, null)
            }
        }
    )
    host!!.showMenu(anchorCard, getWidgetTitleById(host, widgetId), labels, actions, 1)
}

internal fun HomeDashboard.showReleasesDialog(
    host: MainActivity?,
    items: List<Suggestions.Item?>,
    onCycle: Runnable?,
) {
    val d = createNativeGlassDialog(host)

    val panel = createModalContainer(host, dp(host!!, 560))

    val title = TextView(host)
    title.setText(I18n.resourceString(host, R.string.text_dash_latest_releases))
    title.setTextColor(Color.WHITE)
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
    title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    panel.addView(title)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    for (i in 0 until Math.min(20, items.size)) {
        val idx = i
        val it = items.get(i)
        val label =
            (it!!.title +
                (if (it.year != null && !it.year!!.isEmpty()) (" (" + it.year + ")") else "") +
                (if (it.rating > 0) String.format(Locale.US, "  ★ %.1f", it.rating) else ""))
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
                    sReleaseIdx = idx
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

internal fun HomeDashboard.dismissActiveDialog() {
    val d = sActiveDialog
    sActiveDialog = null
    if (d != null) {
        try {
            if (d.isShowing()) d.dismiss()
        } catch (ignored: Throwable) {}
    }
}

internal fun HomeDashboard.clearActiveDialogRef(d: Dialog?) {
    if (sActiveDialog === d) sActiveDialog = null
}

internal fun HomeDashboard.createNativeGlassDialog(host: MainActivity?): Dialog {
    val d = Dialog(host!!, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    if (d.getWindow() != null) {
        d.getWindow()!!.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.getWindow()!!.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        d.getWindow()!!.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        d.getWindow()!!.setSoftInputMode(
            (android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
        )
    }
    return d
}

internal fun HomeDashboard.presentNativeGlassDialog(host: MainActivity?, d: Dialog, panel: LinearLayout) {
    dismissActiveDialog()
    sActiveDialog = d
    d.setOnDismissListener({ dialog -> if (sActiveDialog === dialog) sActiveDialog = null })
    d.setOnKeyListener({ dialog, keyCode, event ->
        if (keyCode == KeyEvent.KEYCODE_HOME) {
            if (event!!.getAction() == KeyEvent.ACTION_UP) dialog!!.dismiss()
            return@setOnKeyListener true
        }
        false
    })

    val layer = FrameLayout(host!!)
    layer.setClickable(true)
    host.addBlurredBackdrop(layer, 0x66000000)
    layer.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                d.dismiss()
            }
        }
    )

    val widthPx = if ((panel.getTag() is Int)) panel.getTag() as Int? else dp(host, 560)
    val maxW = Math.min(widthPx!!, Math.max(dp(host, 360), host.screenW - dp(host, 64)))
    val plp =
        FrameLayout.LayoutParams(maxW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
    plp.topMargin = dp(host, 24)
    plp.bottomMargin = dp(host, 24)
    layer.addView(panel, plp)

    d.setContentView(layer)
    d.show()

    layer.setAlpha(0f)
    panel.setScaleX(0.94f)
    panel.setScaleY(0.94f)
    layer.animate()!!.alpha(1f).setDuration(180).start()
    panel
        .animate()!!
        .scaleX(1f)
        .scaleY(1f)
        .setDuration(220)
        .setInterpolator(MainActivity.LIFT)
        .start()
}
