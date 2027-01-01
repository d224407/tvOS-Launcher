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
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.cleanMemoryWithCallback
import com.techgenius.tvoslauncher.controlpanel.formatRamBytes
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.dashboard.HomeDashboard.RamRingView
import com.techgenius.tvoslauncher.home.availMem
import com.techgenius.tvoslauncher.scene.WidgetUi
import com.techgenius.tvoslauncher.ui.Clicks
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

internal fun HomeDashboard.notifyMemoryCleaned() {
    MAIN.post(
        object : Runnable {
            public override fun run() {
                for (r in ArrayList<Runnable?>(sCleanupWidgetRefreshers.values)) {
                    if (r != null) {
                        try {
                            r.run()
                        } catch (ignored: Throwable) {}
                    }
                }
            }
        }
    )
}

internal fun HomeDashboard.isWidgetCleanupEnabled(c: Context?): Boolean {
    return prefs(c!!).getBoolean(KEY_W_CLEANUP, true)
}

internal fun HomeDashboard.setWidgetCleanupEnabled(c: Context?, en: Boolean) {
    prefs(c!!).edit()!!.putBoolean(KEY_W_CLEANUP, en)!!.apply()
}

internal fun HomeDashboard.cleanTime(t: String?): String {
    var t = t
    if (t == null) return "00:00"
    val idx = t.indexOf(' ')
    if (idx > 0) t = t.substring(0, idx)
    return t.trim({ it <= ' ' })
}

internal fun HomeDashboard.formatRamBytes(bytes: Long): String {
    var bytes = bytes
    if (bytes < 0L) bytes = 0L
    if (bytes >= 1024L * 1024L * 1024L) {
        return String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
    }
    return (bytes / (1024L * 1024L)).toString() + " MB"
}

internal fun HomeDashboard.createCleanupWidgetCard(host: MainActivity?): View {
    val card = createBaseGlassCard(host, -0xd22b41)

    val col = LinearLayout(host)
    col.setOrientation(LinearLayout.VERTICAL)

    val head = LinearLayout(host)
    head.setOrientation(LinearLayout.HORIZONTAL)
    head.setGravity(Gravity.CENTER_VERTICAL)

    val dot = View(host)
    head.addView(dot, LinearLayout.LayoutParams(dp(host!!, 6), dp(host, 6)))

    dot.setVisibility(View.GONE)
    val headerTitle =
        WidgetUi.heading(host, I18n.resourceString(host, R.string.widget_cleanup_title))
    val htlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    head.addView(headerTitle, htlp)

    val freeBadgeTv = TextView(host)
    freeBadgeTv.setTextColor(-0x66000001)
    freeBadgeTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
    freeBadgeTv.setSingleLine(true)
    freeBadgeTv.setEllipsize(TextUtils.TruncateAt.END)
    head.addView(freeBadgeTv)

    col.addView(
        head,
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ),
    )

    val mid = LinearLayout(host)
    mid.setOrientation(LinearLayout.HORIZONTAL)
    mid.setGravity(Gravity.CENTER_VERTICAL)
    val mlp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    mlp.topMargin = dp(host, 4)

    val ring = RamRingView(host)
    val ringSize = dp(host, 46)
    mid.addView(ring, LinearLayout.LayoutParams(ringSize, ringSize))

    val infoCol = LinearLayout(host)
    infoCol.setOrientation(LinearLayout.VERTICAL)
    infoCol.setGravity(Gravity.CENTER_VERTICAL)
    val iclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    iclp.leftMargin = dp(host, 10)

    val usageTv = TextView(host)
    usageTv.setTextColor(Color.WHITE)
    usageTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
    usageTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
    usageTv.setSingleLine(true)
    usageTv.setEllipsize(TextUtils.TruncateAt.END)
    infoCol.addView(usageTv)

    val statusTv = TextView(host)
    statusTv.setTextColor(-0x44000001)
    statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
    statusTv.setMaxLines(2)
    statusTv.setEllipsize(TextUtils.TruncateAt.END)
    val stlp =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
    stlp.topMargin = dp(host, 2)
    infoCol.addView(statusTv, stlp)

    mid.addView(infoCol, iclp)
    col.addView(mid, mlp)

    card.addView(
        col,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val isCleaning = booleanArrayOf(false)
    val statusOverrideUntilMs = longArrayOf(0L)

    val animateNextBind = booleanArrayOf(false)
    val bindRam =
        object : Runnable {
            public override fun run() {
                val doAnim = animateNextBind[0]
                animateNextBind[0] = false
                try {
                    val am = host.getSystemService(android.app.ActivityManager::class.java)
                    if (am == null) return
                    val mi = android.app.ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    val total = Math.max(1L, mi.totalMem)
                    val avail = Math.max(0L, Math.min(total, mi.availMem))
                    val used = Math.max(0L, total - avail)
                    val frac = used.toFloat() / total.toFloat()
                    ring.setProgress(frac, doAnim)
                    val usageStr =
                        I18n.resourceString(
                            host,
                            R.string.widget_cleanup_used_of,
                            formatRamBytes(used),
                            formatRamBytes(total),
                        )
                    if (usageStr != usageTv.getText()!!.toString()) {
                        usageTv.setText(usageStr)
                    }
                    val freeStr =
                        I18n.resourceString(
                            host,
                            R.string.widget_cleanup_free_short,
                            formatRamBytes(avail),
                        )
                    if (freeStr != freeBadgeTv.getText()!!.toString()) {
                        freeBadgeTv.setText(freeStr)
                    }
                    if (
                        !isCleaning[0] && System.currentTimeMillis() >= statusOverrideUntilMs[0]
                    ) {
                        statusTv.setTextColor(-0x44000001)
                        val hintStr =
                            I18n.resourceString(host, R.string.widget_cleanup_tap_clean)
                        if (hintStr != statusTv.getText()!!.toString()) {
                            statusTv.setText(hintStr)
                        }
                    }
                } catch (ignored: Throwable) {}
            }
        }

    // Initial non-animated bind so card draws crisp immediately
    try {
        val am = host.getSystemService(android.app.ActivityManager::class.java)
        if (am != null) {
            val mi = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val total = Math.max(1L, mi.totalMem)
            val avail = Math.max(0L, Math.min(total, mi.availMem))
            val used = Math.max(0L, total - avail)
            ring.setProgress(used.toFloat() / total.toFloat(), false)
            usageTv.setText(
                I18n.resourceString(
                    host,
                    R.string.widget_cleanup_used_of,
                    formatRamBytes(used),
                    formatRamBytes(total),
                )
            )
            freeBadgeTv.setText(
                I18n.resourceString(
                    host,
                    R.string.widget_cleanup_free_short,
                    formatRamBytes(avail),
                )
            )
            statusTv.setText(I18n.resourceString(host, R.string.widget_cleanup_tap_clean))
        }
    } catch (ignored: Throwable) {}

    registerCardRefresher(card, bindRam)
    sCleanupWidgetRefreshers.put(card, bindRam)

    val periodicTick =
        object : Runnable {
            public override fun run() {
                if (!card.isAttachedToWindow()) return
                if (
                    !isCleaning[0] &&
                        MainActivity.activeInstance != null &&
                        MainActivity.activeInstance!!.resumed
                ) {
                    bindRam.run()
                }
                MAIN.postDelayed(this, 10000L)
            }
        }
    card.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            public override fun onViewAttachedToWindow(v: View) {
                sCleanupWidgetRefreshers.put(card, bindRam)
                MAIN.removeCallbacks(periodicTick)
                MAIN.postDelayed(periodicTick, 10000L)
            }

            public override fun onViewDetachedFromWindow(v: View) {
                sCleanupWidgetRefreshers.remove(card)
                MAIN.removeCallbacks(periodicTick)
            }
        }
    )

    card.setOnClickListener(
        object : View.OnClickListener {
            public override fun onClick(v: View) {
                if (isCleaning[0]) return
                isCleaning[0] = true
                Clicks.select(host)
                statusTv.setTextColor(-0xa1152c)
                statusTv.setText(I18n.resourceString(host, R.string.widget_cleanup_cleaning))

                ControlPanelOverlay.cleanMemoryWithCallback(
                    host,
                    false,
                    object : ControlPanelOverlay.CleanCallback {
                        public override fun onCleaned(freedMb: Long) {
                            isCleaning[0] = false
                            val msg =
                                if (freedMb > 0L)
                                    I18n.resourceString(
                                        host,
                                        R.string.widget_cleanup_freed_mb,
                                        freedMb.toInt(),
                                    )
                                else
                                    I18n.resourceString(host, R.string.widget_cleanup_optimized)
                            statusOverrideUntilMs[0] = System.currentTimeMillis() + 4500L
                            statusTv.setTextColor(-0xcb2c67)
                            statusTv.setText(msg)
                            animateNextBind[0] = true
                            bindRam.run()
                            android.widget.Toast.makeText(
                                    host,
                                    msg,
                                    android.widget.Toast.LENGTH_SHORT,
                                )
                                .show()
                            MAIN.postDelayed(bindRam, 4600L)
                        }
                    },
                )
            }
        }
    )

    return card
}
