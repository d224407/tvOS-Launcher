package com.techgenius.tvoslauncher.controlpanel

import android.app.ActivityManager
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.Status
import com.techgenius.tvoslauncher.ui.ControlTile
import com.techgenius.tvoslauncher.ui.LiquidGlass
import java.util.ArrayList

internal fun ControlPanelOverlay.createControlTileBg(
    c: Context?,
    radius: Float,
    unit: Float,
    glassSource: LiquidGlass.Backdrop?,
    screenW: Int,
    screenH: Int,
): android.graphics.drawable.Drawable {
    val bgSrc =
        if (glassSource != null) glassSource
        else {
            null
        }
    val glass =
        LiquidGlass(radius, 0x24FFFFFF, bgSrc, screenW, screenH, unit)
            .adaptive()
            .darker(0x59)
    glass.lens = dp(unit, 7f).toFloat()
    return glass
}

internal fun ControlPanelOverlay.makeTile(
    c: Context?,
    panel: FrameLayout?,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    unit: Float,
    screenW: Int,
    screenH: Int,
    glassSource: LiquidGlass.Backdrop?,
    glyph: String?,
    title: String?,
    status: Status?,
    click: View.OnClickListener?,
    longClick: View.OnLongClickListener? = null,
): View {

    val iconOnly = title == null
    val radius = if (iconOnly) dp(unit, 16f).toFloat() else h / 2f

    val idleBg = createControlTileBg(c, radius, unit, glassSource, screenW, screenH)

    val t = ControlTile(c!!, glyph!!, title, if (status == null) null else status.get())
    t.setBackground(idleBg)
    val white = GradientDrawable()
    white.setCornerRadius(radius)
    white.setColor(-0x8000001)
    t.setOnFocusChangeListener({ v, has ->
        t.setBackground(if (has) white else idleBg)
        v!!
            .animate()!!
            .scaleX(if (has) 1.05f else 1f)
            .scaleY(if (has) 1.05f else 1f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .start()
    })

    t.setOnClickListener({ v ->
        click!!.onClick(v)
        if (status != null) {
            val value = status.get()
            t.detail = if (value == null) "" else value
        }
    })
    if (longClick != null) {
        t.setLongClickable(true)
        t.setOnLongClickListener(longClick)
    }

    val lp = FrameLayout.LayoutParams(w, h)
    lp.leftMargin = x
    lp.topMargin = y
    panel!!.addView(t, lp)
    return t
}

/**
 * Returns true if any dedicated Ambient Mode / Backdrop / Dream app is installed on this TV.
 */
internal fun ControlPanelOverlay.hasExternalAmbientApp(c: Context?): Boolean {
    try {
        val pm = c!!.getPackageManager()
        val panoSleep = Intent("com.google.android.pano.action.SLEEP")
        val r1 = pm!!.resolveActivity(panoSleep, 0)
        if (
            (r1 != null &&
                r1.activityInfo != null &&
                (r1.activityInfo!!.name == null ||
                    !r1.activityInfo!!.name!!.contains("EmptyStubActivity")))
        ) {
            return true
        }
        val ambientAct = Intent("com.google.android.tv.settings.ambient")
        val r2 = pm.resolveActivity(ambientAct, 0)
        if (
            (r2 != null &&
                r2.activityInfo != null &&
                (r2.activityInfo!!.name == null ||
                    !r2.activityInfo!!.name!!.contains("EmptyStubActivity")))
        ) {
            return true
        }
        if (pm.getLaunchIntentForPackage("com.google.android.backdrop") != null) {
            return true
        }
        for (ai in pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue
            val p = ai.packageName!!.lowercase(java.util.Locale.ROOT)
            if (p.contains("backdrop") || p.contains("dreamx") || p.contains("ambient")) {
                return true
            }
        }
    } catch (ignored: Exception) {}

    return false
}
