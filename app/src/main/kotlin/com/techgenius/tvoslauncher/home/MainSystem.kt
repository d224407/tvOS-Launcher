package com.techgenius.tvoslauncher.home

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import com.techgenius.tvoslauncher.MainActivity
import com.techgenius.tvoslauncher.MainActivity.AppEntry
import com.techgenius.tvoslauncher.MainActivity.Companion.EASE
import com.techgenius.tvoslauncher.MainActivity.NameResult
import com.techgenius.tvoslauncher.MainActivity.Status
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SetupActivity
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.getAdbMode
import com.techgenius.tvoslauncher.adb.grantVolumeLongPressPermissionIfNeeded
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.needsNewsRefresh
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.dashboard.refreshCardsInPlace
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.refreshDashboardInPlace
import com.techgenius.tvoslauncher.scene.refreshKeepWatching
import com.techgenius.tvoslauncher.service.AirPlayGuard
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.setup.list
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.setup.title
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

internal fun MainActivity.audioOutput(): String? {
    val am = getSystemService(android.media.AudioManager::class.java)
    for (d in am!!.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)!!) {
        when (d!!.getType()) {
            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ->
                return d.getProductName().toString()
            android.media.AudioDeviceInfo.TYPE_HDMI_ARC,
            android.media.AudioDeviceInfo.TYPE_HDMI_EARC -> return "HDMI ARC"
            else -> {}
        }
    }
    return I18n.resourceString(this, R.string.text_tv_speakers)
}

// ---------------------------------------------------------------- inputs

/** Input picker under the status row: Control Center capsules, two columns. */
internal fun MainActivity.showInputs(from: View?) {
    val list = Inputs.list(this)
    if (list.isEmpty()) {
        ControlPanelOverlay.showInputsOverlay(this)
        return
    }
    dropPicker()
    stopSway(null)
    popoverReturn = from
    val layer = FrameLayout(this)
    layer.setClickable(true)
    layer.setFocusable(false)
    layer.setClipChildren(false)
    val shade = View(this)
    shade.setBackground(
        GradientDrawable(
            GradientDrawable.Orientation.RIGHT_LEFT,
            intArrayOf(-0x67000000, 0x40000000, 0x00000000),
        )
    )
    layer.addView(
        shade,
        FrameLayout.LayoutParams(
            screenW * 3 / 5,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.END,
        ),
    )

    val col = dp(141f)
    val gap = dp(13f)
    val cap = (col - gap) / 2
    val panel = FrameLayout(this)
    panel.setClipChildren(false)
    val cells = ArrayList<View?>()
    val title = text(13f, Ui.font(this, "semibold"), 0.75f)
    title!!.setText(I18n.resourceString(this, R.string.text_inputs))
    panel.addView(title, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(20f)))
    val top = dp(26f)
    for (i in list.indices) {
        val `in` = list.get(i)
        val x = (i % 2) * (col + gap)
        val y = top + (i / 2) * (cap + gap)
        cells.add(
            ccTile(
                panel,
                x,
                y,
                col,
                cap,
                Inputs.glyph(`in`!!),
                `in`.label,
                if (`in`.disconnected)
                    Status { I18n.resourceString(this, R.string.text_not_connected_ebd8d2) }
                else null,
                false,
                { v ->
                    closeProfilePicker()
                    if (!Inputs.open(this, `in`))
                        toast(
                            I18n.resourceString(
                                this,
                                R.string.message_cannot_switch_input,
                                `in`.label,
                            )
                        )
                },
            )
        )
    }
    val rows = (list.size + 1) / 2
    val plp =
        FrameLayout.LayoutParams(
            2 * col + gap,
            top + rows * cap + (rows - 1) * gap,
            Gravity.TOP or Gravity.END,
        )
    plp.topMargin = dp(72f)
    plp.rightMargin = dockOuter
    layer.addView(panel, plp)

    root!!.addView(layer, match())
    pickerLayer = layer
    pickerCells = cells
    layer.setAlpha(0f)
    panel.setTranslationY((-dp(10f)).toFloat())
    layer.animate()!!.alpha(1f).setDuration(200).start()
    panel.animate()!!.translationY(0f).setDuration(260).setInterpolator(EASE).start()
    cells.get(0)!!.requestFocus()
}

/**
 * Apple-style network symbol, white only: Wi-Fi as a dot-wedge and two bands lit by signal
 * strength (unlit at 30%), or Ethernet; "!" beside it without internet (wifi.exclamationmark)
 * and a slash through dimmed bands with no network (wifi.slash).
 */
internal fun MainActivity.netGlyph(state: Int, eth: Boolean, bars: Int, s: Int): Bitmap? {
    val w = Math.round(s * 1.2f)
    val b = Bitmap.createBitmap(w, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val on = Color.WHITE
    val off = 0x4DFFFFFF
    if (eth && state != 0) drawEthernet(c, s.toFloat(), if (state == 2) on else off)
    else drawWifi(c, s.toFloat(), if (state == 2) bars else 0, on, off)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.setColor(on)
    p.setStrokeCap(Paint.Cap.ROUND)
    if (state == 1) { // exclamation mark to the right
        p.setStrokeWidth(s * 0.13f)
        val x = s * 1.08f
        c.drawLine(x, s * 0.2f, x, s * 0.6f, p)
        c.drawCircle(x, s * 0.82f, s * 0.075f, p)
    } else if (state == 0) { // slash with a clear gap around it
        val cut = Paint(Paint.ANTI_ALIAS_FLAG)
        cut.setXfermode(
            android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        )
        cut.setStrokeCap(Paint.Cap.ROUND)
        cut.setStrokeWidth(s * 0.24f)
        c.drawLine(s * 0.12f, s * 0.1f, s * 0.9f, s * 0.92f, cut)
        p.setStrokeWidth(s * 0.1f)
        c.drawLine(s * 0.12f, s * 0.1f, s * 0.9f, s * 0.92f, p)
    }
    // Soft shadow behind everything, like the time's.
    val out = Bitmap.createBitmap(w, s, Bitmap.Config.ARGB_8888)
    val oc = Canvas(out)
    val sh = Paint(Paint.ANTI_ALIAS_FLAG)
    sh.setColorFilter(
        android.graphics.PorterDuffColorFilter(
            0x40000000,
            android.graphics.PorterDuff.Mode.SRC_IN,
        )
    )
    oc.drawBitmap(b, 0f, s * 0.05f, sh)
    oc.drawBitmap(b, 0f, 0f, null)
    return out
}

/**
 * Refresh button: fetch fresh recommendations and news, reload Continue Watching and weather.
 */
internal fun MainActivity.refreshAll() {
    refreshButton!!.animate()!!.cancel()
    refreshButton!!.setRotation(0f)
    refreshButton!!.animate()!!.rotation(360f).setDuration(700).setInterpolator(EASE).start()
    Suggestions.changed(this)
    lastCwSig = ""
    heroVersion = -1
    heroItems = ArrayList<Suggestions.Item?>()
    loadHero()
    Weather.refresh(this, true, Runnable({ this.updateWeather() }))
    toast(I18n.resourceString(this, R.string.message_refreshing))
}

internal fun MainActivity.syncCaffeineWindowFlag() {
    if (getWindow() == null) return
    if (PowerService.isCaffeineEnabled(this)) {
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

/**
 * The whole Home Screen (artwork, dock, cards, status row) blurred and dimmed behind an
 * overlay: a quarter-size snapshot taken once when the overlay opens, then blurred off the GPU
 * path.
 */
internal fun MainActivity.addBlurredBackdrop(layer: FrameLayout?, dim: Int) {
    val iv = ImageView(this)
    iv.setScaleType(ImageView.ScaleType.FIT_XY)
    var bakedDim = false
    try {
        val w = Math.max(1, screenW / 4)
        val h = Math.max(1, screenH / 4)
        val snap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(snap)
        c.scale(w / screenW.toFloat(), h / screenH.toFloat())
        root!!.draw(c)
        val blurred = Ui.blur(snap, w / 2, h / 2, 4, 3)
        snap.recycle()
        if (blurred != null) {
            Canvas(blurred).drawColor(dim)
            iv.setImageBitmap(blurred)
            bakedDim = true
        }
    } catch (e: Throwable) {
        val bg = glassSource!!.get()
        if (bg != null) iv.setImageBitmap(bg)
    }

    layer!!.addView(iv, match())
    if (!bakedDim) {
        val v = View(this)
        v.setBackgroundColor(dim)
        layer.addView(v, match())
    }
}

internal fun MainActivity.hideUnderOverlay(activeLayer: FrameLayout?) {
    if (pickerLayer !== activeLayer || activeLayer == null) return
    hiddenUnderSearch.clear()
    for (i in 0 until root!!.getChildCount()) {
        val c = root!!.getChildAt(i)
        if (c !== activeLayer && c !== launchOverlay && c!!.getVisibility() == View.VISIBLE) {
            c.setVisibility(View.INVISIBLE)
            hiddenUnderSearch.add(c)
        }
    }
}

internal fun MainActivity.restoreUnderOverlay() {
    unblockUnderPicker()
    for (c in hiddenUnderSearch) {
        if (c != null) c.setVisibility(View.VISIBLE)
    }
    hiddenUnderSearch.clear()
}

internal fun MainActivity.askName(title: String?, current: String?, r: NameResult?) {
    val `in` = android.widget.EditText(this)
    `in`.setSingleLine(true)
    `in`.setText(current)
    `in`.setSelection(`in`.getText()!!.length)
    val box = FrameLayout(this)
    val pad = dp(14f)
    box.setPadding(pad, pad / 2, pad, 0)
    box.addView(`in`)
    val dlg =
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)!!
            .setView(box)!!
            .setPositiveButton(
                I18n.resourceString(this, R.string.text_save),
                { d, w ->
                    val n = `in`.getText()!!.toString().trim({ it <= ' ' })
                    if (!n.isEmpty()) r!!.ok(if (n.length > 20) n.substring(0, 20) else n)
                },
            )!!
            .setNegativeButton(I18n.resourceString(this, R.string.text_cancel), null)!!
            .show()
    Ui.setupDialogEditText(`in`, dlg)
    `in`.requestFocus()
}

internal fun MainActivity.startSafe(i: Intent) {
    try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        toast(I18n.resourceString(this, R.string.message_not_available_on_tv))
    }
}

/**
 * tvOS-style reflow: after the grid is rebuilt in its new order, every card starts at its old
 * on-screen position and glides to its new slot, so neighbours visibly make room.
 */
internal fun MainActivity.slideFrom(before: Map<String?, IntArray?>?) {
    content!!
        .getViewTreeObserver()!!
        .addOnPreDrawListener(
            object : android.view.ViewTreeObserver.OnPreDrawListener {
                public override fun onPreDraw(): Boolean {
                    content!!.getViewTreeObserver()!!.removeOnPreDrawListener(this)
                    for (i in tiles.indices) {
                        val old = before!!.get(shown.get(i)!!.key)
                        if (old == null) continue
                        val t = tiles.get(i)
                        val now = IntArray(2)
                        t!!.getLocationInWindow(now)
                        val dx = (old[0] - now[0]).toFloat()
                        val dy = (old[1] - now[1]).toFloat()
                        if (dx == 0f && dy == 0f) continue
                        if (Math.abs(dy) > tileH / 2f && Math.abs(dx) > tileW * 1.5f) {
                            // Wrapped to another row (end of a row): a slide would streak
                            // across the
                            // whole screen, so settle into the new slot instead, as tvOS does.
                            val cell = t.getParent() as View?
                            cell!!.setAlpha(0f)
                            cell.setScaleX(0.86f)
                            cell.setScaleY(0.86f)
                            cell
                                .animate()!!
                                .alpha(1f)
                                .scaleX(1f)
                                .scaleY(1f)
                                .setDuration(240)
                                .setInterpolator(EASE)
                                .start()
                            continue
                        }
                        t.setTranslationX(dx)
                        t.setTranslationY(dy)
                        t.animate()!!
                            .translationX(0f)
                            .translationY(0f)
                            .setDuration(260)
                            .setInterpolator(EASE)
                            .start()
                    }
                    return true
                }
            }
        )
}

internal fun MainActivity.startWiggle(v: View?) {
    stopWiggle()
    wiggle = ObjectAnimator.ofFloat<View?>(v, View.ROTATION, -1.5f, 1.5f)
    wiggle!!.setDuration(130)
    wiggle!!.setRepeatCount(ValueAnimator.INFINITE)
    wiggle!!.setRepeatMode(ValueAnimator.REVERSE)
    wiggle!!.start()
}

internal fun MainActivity.stopWiggle() {
    if (wiggle != null) {
        wiggle!!.cancel()
        val t = wiggle!!.getTarget()
        if (t is View) (t as View).setRotation(0f)
        wiggle = null
    }
}

internal fun MainActivity.match(): FrameLayout.LayoutParams {
    return FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
}

internal fun MainActivity.toast(s: String?) {
    Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}

internal fun MainActivity.ensureTvListingsPermission() {
    try {
        if (
            checkSelfPermission("android.permission.READ_TV_LISTINGS") ==
                PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        if (
            (LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_PERSISTENT ||
                LocalAdb.getAdbMode(this) == LocalAdb.ADB_MODE_WIFI)
        ) {
            LocalAdb.grantVolumeLongPressPermissionIfNeeded(
                this,
                {
                    if (sceneHome != null && Scenes.isScenesLook(this)) {
                        sceneHome!!.refreshKeepWatching()
                    } else {
                        loadHero()
                    }
                },
            )
            return
        }
        if (
            SetupActivity.done(this) &&
                cwEnabled() &&
                !prefs!!.getBoolean("asked_tv_listings_perm", false)
        ) {
            prefs!!.edit()!!.putBoolean("asked_tv_listings_perm", true)!!.apply()
            requestPermissions(arrayOf<String?>("android.permission.READ_TV_LISTINGS"), 901)
        }
    } catch (ignored: Throwable) {}
}

internal fun MainActivity.updateEmpty() {
    val show = continueMode() && heroItems.isEmpty() && !folderMode
    if (show) {
        shelfEmpty!!.setText(
            if (MediaWatchService.granted(this))
                I18n.resourceString(
                    this,
                    R.string.text_shows_and_movies_you_play_will_appear_he,
                )
            else if (!Perms.listenerSupported(this))
                I18n.resourceString(
                    this,
                    R.string.text_continue_watching_isn_t_available_on_thi,
                )
            else
                I18n.resourceString(
                    this,
                    R.string.text_to_see_what_you_watch_here_allow_it_in_s,
                )
        )
    }
    shelfEmpty!!.animate()!!.alpha(if (show) 0.75f else 0f).setDuration(250).start()
}

internal fun MainActivity.updateShelf(a: AppEntry?) {
    shelfEntry = a
}

internal fun MainActivity.updateNet() {
    if (netIcon == null) return
    val cm = getSystemService(android.net.ConnectivityManager::class.java)
    val nc = cm!!.getNetworkCapabilities(cm.getActiveNetwork())
    val state =
        if (nc == null) 0
        else if (nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) 2
        else 1
    val eth = nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
    var bars = 3
    if (nc != null && !eth) {
        try {
            val wm =
                getApplicationContext()
                    .getSystemService(android.net.wifi.WifiManager::class.java)
            val level =
                android.net.wifi.WifiManager.calculateSignalLevel(
                    wm!!.getConnectionInfo()!!.getRssi(),
                    4,
                )
            bars = if (level <= 1) 1 else if (level == 2) 2 else 3
        } catch (ignored: Exception) {
            // keep full bars
        }
    }
    val wasOffline = netState == 0
    val back = netState == 0 || netState == 1
    if (state == netState && eth == netEthernet && bars == netBars) return
    netState = state
    netEthernet = eth
    netBars = bars
    netIcon!!.setImageBitmap(netGlyph(state, eth, bars, dp(20f)))
    netIcon!!.setContentDescription(
        I18n.resourceString(
            this,
            if (state == 2) R.string.network_online
            else if (state == 1) R.string.network_no_internet else R.string.network_offline,
        )
    )
    // Back online: refresh what needs the internet (including Live News & Home Dashboard
    // widgets!).
    if (state == 2) AirPlayGuard.check(this, back)
    if (state == 2 && back) {
        Weather.refresh(this, true, Runnable({ this.updateWeather() }))
        loadHero()
        if (sceneHome != null) {
            sceneHome!!.refreshDashboardInPlace()
        }
        if (!classicDashboardCards.isEmpty()) {
            HomeDashboard.refreshCardsInPlace(classicDashboardCards)
        }
    } else if (state == 1 && wasOffline && HomeDashboard.needsNewsRefresh(this)) {
        // Wi-Fi associated right after boot: kick off Live News immediately without waiting for
        // captive-portal validation.
        if (sceneHome != null) {
            sceneHome!!.refreshDashboardInPlace()
        }
        if (!classicDashboardCards.isEmpty()) {
            HomeDashboard.refreshCardsInPlace(classicDashboardCards)
        }
    }
}
