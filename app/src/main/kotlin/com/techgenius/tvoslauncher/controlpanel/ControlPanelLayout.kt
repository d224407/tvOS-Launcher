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
import com.techgenius.tvoslauncher.MediaWatchService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.Status
import com.techgenius.tvoslauncher.home.cycleSleepTimer
import com.techgenius.tvoslauncher.home.dndState
import com.techgenius.tvoslauncher.home.memoryState
import com.techgenius.tvoslauncher.home.timerState
import com.techgenius.tvoslauncher.home.toggleDnd
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.OverlayOption
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

internal fun ControlPanelOverlay.getOverlayGlassBitmap(
    svcCtx: Context?,
    screenW: Int,
    screenH: Int,
): android.graphics.Bitmap? {
    try {
        if (
            (MainActivity.activeInstance != null &&
                MainActivity.activeInstance!!.resumed &&
                MainActivity.activeInstance!!.root != null)
        ) {
            val w = Math.max(1, screenW / 4)
            val h = Math.max(1, screenH / 4)
            val snap =
                android.graphics.Bitmap.createBitmap(
                    w,
                    h,
                    android.graphics.Bitmap.Config.ARGB_8888,
                )
            val cv = android.graphics.Canvas(snap)
            cv.scale(w / screenW.toFloat(), h / screenH.toFloat())
            MainActivity.activeInstance!!.root!!.draw(cv)
            val blurred = Ui.blur(snap, w / 2, h / 2, 4, 3)
            snap.recycle()
            if (blurred != null) return blurred
        }
    } catch (ignored: Throwable) {}

    return null
}

/**
 * Builds the unified Control Panel view used both by [MainActivity.showControlCenter] and the
 * system-wide Accessibility Overlay.
 */
internal fun ControlPanelOverlay.buildControlPanelView(
    c: Context?,
    screenW: Int,
    screenH: Int,
    unit: Float,
    glassSource: LiquidGlass.Backdrop?,
    outCells: MutableList<View?>?,
    onInputs: Runnable?,
    onButtonMapper: Runnable?,
    onSettings: Runnable?,
    onSearch: Runnable?,
): FrameLayout {

    val col = dp(unit, 141f)
    val gap = dp(unit, 11f)
    val cap = dp(unit, 56f)
    val small = (2 * col + gap - 3 * gap) / 4
    val w = 2 * col + gap
    val pad = 0

    if (MediaWatchService.granted(c)) {
        MediaWatchService.ensureSessionTracking(c)
    }

    val panel = FrameLayout(c!!)
    panel.setClipChildren(false)
    panel.setClipToPadding(false)

    class CapsuleSpec(
        val glyph: String?,
        val title: String?,
        val status: Status?,
        val click: View.OnClickListener?,
        val longClick: View.OnLongClickListener?,
        val isMemory: Boolean,
    ) {

        constructor(
            glyph: String?,
            title: String?,
            status: Status?,
            click: View.OnClickListener?,
            isMemory: Boolean,
        ) : this(glyph, title, status, click, null, isMemory) {}
    }

    val capsules = ArrayList<CapsuleSpec?>()
    if (isItemEnabled(c, ITEM_WIFI)) {
        capsules.add(
            CapsuleSpec(
                "wifi",
                "Wi-Fi",
                { wifiState(c) },
                { v ->
                    dismissAll(c)
                    openWifiSettings(c)
                },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_BLUETOOTH)) {
        capsules.add(
            CapsuleSpec(
                "bluetooth",
                "Bluetooth",
                { bluetoothState(c) },
                { v ->
                    dismissAll(c)
                    openBluetoothSettings(c)
                },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_MEMORY)) {
        capsules.add(
            CapsuleSpec(
                "memory",
                I18n.resourceString(c, R.string.widget_cleanup_title),
                { memoryState(c) },
                null,
                true,
            )
        )
    }
    if (isItemEnabled(c, ITEM_DND)) {
        capsules.add(
            CapsuleSpec(
                "moon",
                I18n.resourceString(c, R.string.text_do_not_disturb),
                { dndState(c) },
                { v -> toggleDnd(c) },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_AUDIO)) {
        capsules.add(
            CapsuleSpec(
                "audio",
                I18n.resourceString(c, R.string.text_audio),
                { audioState(c) },
                { v ->
                    dismissAll(c)
                    openSoundSettings(c)
                },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_TIMER)) {
        capsules.add(
            CapsuleSpec(
                "timer",
                I18n.resourceString(c, R.string.text_sleep_timer_3ba051),
                { timerState(c) },
                { v -> cycleSleepTimer(c) },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_AMBIENT)) {
        val lockMode = isAmbientLockScreenMode(c)
        capsules.add(
            CapsuleSpec(
                "ambient",
                if (lockMode) I18n.resourceString(c, R.string.text_lock_screen)
                else I18n.resourceString(c, R.string.text_ambient_mode),
                {
                    if (lockMode) I18n.resourceString(c, R.string.text_lock_now)
                    else I18n.resourceString(c, R.string.text_screensaver)
                },
                { v ->
                    dismissAll(c)
                    startAmbientMode(c)
                },
                false,
            )
        )
    }
    if (isItemEnabled(c, ITEM_POWER)) {
        capsules.add(
            CapsuleSpec(
                "power",
                I18n.resourceString(c, R.string.text_power_off),
                { getPowerTileSubtitle(c) },
                { v ->
                    dismissAll(c)
                    triggerPowerAction(c)
                },
                { v ->
                    dismissAll(c)
                    showPowerOptionsOverlay(c)
                    true
                },
                false,
            )
        )
    }

    val mediaH = dp(unit, 62f)
    val mediaEnabled = isItemEnabled(c, ITEM_MEDIA_CONTROLS)
    val initialMedia = if (mediaEnabled) MediaWatchService.getActiveMedia(c) else null

    for (i in capsules.indices) {
        val cs = capsules.get(i)
        val colIdx = i % 2
        val rowIdx = i / 2
        val x = pad + colIdx * (col + gap)
        val y = pad + rowIdx * (cap + gap)
        val tile =
            if (cs!!.isMemory)
                makeMemoryRingTile(
                    c,
                    panel,
                    x,
                    y,
                    col,
                    cap,
                    unit,
                    screenW,
                    screenH,
                    glassSource,
                )
            else
                makeTile(
                    c,
                    panel,
                    x,
                    y,
                    col,
                    cap,
                    unit,
                    screenW,
                    screenH,
                    glassSource,
                    cs.glyph,
                    cs.title,
                    cs.status,
                    cs.click,
                    cs.longClick,
                )
        outCells!!.add(tile)
    }

    val capsuleRows = (capsules.size + 1) / 2
    val y4Raw = if (capsuleRows > 0) capsuleRows * (cap + gap) else 0

    val itemKeys = arrayOf<String?>(ITEM_INPUTS, ITEM_MAPPER, ITEM_SETTINGS, ITEM_SEARCH)
    val icons = arrayOf<String?>("input", "remote", "gear", "search")
    val actions = arrayOf<Runnable?>(onInputs, onButtonMapper, onSettings, onSearch)
    val enabledSmallIdx = ArrayList<Int?>()
    for (i in itemKeys.indices) {
        if (isItemEnabled(c, itemKeys[i])) {
            enabledSmallIdx.add(i)
        }
    }
    if (capsules.isEmpty() && enabledSmallIdx.isEmpty()) {
        // Never allow a completely empty panel; keep Settings accessible
        enabledSmallIdx.add(2)
    }
    val smallCount = enabledSmallIdx.size
    if (smallCount > 0) {
        val totalGaps = Math.max(0, smallCount - 1) * gap
        val btnW = (w - totalGaps) / smallCount
        val rem = (w - totalGaps) - btnW * smallCount
        var curX = pad
        for (sIdx in 0 until smallCount) {
            val i = enabledSmallIdx.get(sIdx)!!
            val thisW = btnW + (if (sIdx < rem) 1 else 0)
            val act = actions[i]
            outCells!!.add(
                makeTile(
                    c,
                    panel,
                    curX,
                    pad + y4Raw,
                    thisW,
                    small,
                    unit,
                    screenW,
                    screenH,
                    glassSource,
                    icons[i],
                    null,
                    null,
                    { v -> if (act != null) act.run() },
                )
            )
            curX += thisW + gap
        }
    }

    var baseH =
        if (!enabledSmallIdx.isEmpty()) (y4Raw + small)
        else Math.max(0, capsuleRows * (cap + gap) - gap)

    if (isItemEnabled(c, ITEM_WEATHER_PANEL)) {
        val yWeatherRaw = if (baseH > 0) (baseH + gap) else 0
        val weatherH = dp(unit, 66f)
        val weatherTile =
            makeWeatherPanelTile(
                c,
                panel,
                pad,
                pad + yWeatherRaw,
                w,
                weatherH,
                unit,
                screenW,
                screenH,
                glassSource,
            )
        outCells!!.add(weatherTile)
        baseH = yWeatherRaw + weatherH
    }
    val finalBaseH = if (baseH > 0) baseH else cap
    val yMediaRaw = if (baseH > 0) (baseH + gap) else 0

    if (mediaEnabled) {
        val mediaHolder =
            buildMediaControlBar(
                c,
                panel,
                pad,
                pad + yMediaRaw,
                w,
                mediaH,
                unit,
                screenW,
                screenH,
                glassSource,
            )
        outCells!!.addAll(mediaHolder.focusables!!)
        val showingMedia = booleanArrayOf(initialMedia != null)
        if (initialMedia != null) {
            mediaHolder.bind(initialMedia)
            mediaHolder.root!!.setVisibility(View.VISIBLE)
        } else {
            mediaHolder.root!!.setVisibility(View.GONE)
        }

        val totalH = if (showingMedia[0]) (yMediaRaw + mediaH) else finalBaseH
        val plp =
            FrameLayout.LayoutParams(
                w + 2 * pad,
                totalH + 2 * pad,
                Gravity.CENTER_VERTICAL or Gravity.END,
            )
        plp.topMargin = 0
        plp.bottomMargin = 0
        plp.rightMargin = dp(unit, 28f)
        panel.setLayoutParams(plp)

        val mediaListener =
            MediaWatchService.ActiveMediaListener {
                val latest = MediaWatchService.getActiveMedia(c)
                val shouldShow = (latest != null)
                val wasShowing = showingMedia[0]
                if (shouldShow) {
                    mediaHolder.bind(latest)
                }
                if (shouldShow != wasShowing) {
                    showingMedia[0] = shouldShow
                    mediaHolder.root.setVisibility(if (shouldShow) View.VISIBLE else View.GONE)
                    if (!shouldShow) {
                        var mediaHadFocus = false
                        for (fv in mediaHolder.focusables) {
                            if (fv!!.hasFocus()) mediaHadFocus = true
                        }
                        if (mediaHadFocus && !outCells.isEmpty()) {
                            outCells.get(0)!!.requestFocus()
                        }
                    }
                    val curPlp = panel.getLayoutParams()
                    if (curPlp != null) {
                        curPlp.height =
                            (if (shouldShow) (yMediaRaw + mediaH) else finalBaseH) + 2 * pad
                        panel.setLayoutParams(curPlp)
                    }
                }
            }
        activeMediaHost = panel
        MediaWatchService.setActiveMediaListener(mediaListener)
        panel.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    activeMediaHost = panel
                    MediaWatchService.setActiveMediaListener(mediaListener)
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    if (activeMediaHost === panel) {
                        activeMediaHost = null
                        MediaWatchService.setActiveMediaListener(null)
                    }
                }
            }
        )
    } else {
        val plp =
            FrameLayout.LayoutParams(
                w + 2 * pad,
                finalBaseH + 2 * pad,
                Gravity.CENTER_VERTICAL or Gravity.END,
            )
        plp.topMargin = 0
        plp.bottomMargin = 0
        plp.rightMargin = dp(unit, 28f)
        panel.setLayoutParams(plp)
    }
    return panel
}

internal fun ControlPanelOverlay.findBottomRowClosest(
    cells: List<View?>?,
    cur: View?,
    curCenterX: Float,
    rowTolerancePx: Float,
): View? {
    if (cells == null || cells.isEmpty()) return null
    var maxY = -java.lang.Float.MAX_VALUE
    val loc = IntArray(2)
    for (v in cells) {
        if (v == null || v === cur || !v.isAttachedToWindow() || !v.isShown()) continue
        v.getLocationOnScreen(loc)
        val cy = loc[1] + v.getHeight() * v.getScaleY() / 2f
        if (cy > maxY) maxY = cy
    }
    if (maxY == -java.lang.Float.MAX_VALUE) return null
    var best: View? = null
    var bestDx = java.lang.Float.MAX_VALUE
    for (v in cells) {
        if (v == null || v === cur || !v.isAttachedToWindow() || !v.isShown()) continue
        v.getLocationOnScreen(loc)
        val cx = loc[0] + v.getWidth() * v.getScaleX() / 2f
        val cy = loc[1] + v.getHeight() * v.getScaleY() / 2f
        if (Math.abs(cy - maxY) > rowTolerancePx) continue
        val dx = Math.abs(cx - curCenterX)
        if (dx < bestDx) {
            bestDx = dx
            best = v
        }
    }
    return best
}

internal fun ControlPanelOverlay.getBgModeLabel(c: Context?): String? {
    return if (isBlurryBgMode(c)) I18n.resourceString(c, R.string.text_cp_bg_blurry)
    else I18n.resourceString(c, R.string.text_cp_bg_transparent)
}

internal fun ControlPanelOverlay.makeOverlayGearOptionRow(
    c: Context?,
    u: Float,
    glyphName: String?,
    title: String?,
    sub: String?,
    onClick: Runnable?,
): View {
    val row = OverlayOption(c!!, glyphName!!, title!!, sub)
    row.setOnClickListener({ v -> onClick!!.run() })
    return row
}

internal fun ControlPanelOverlay.startExternal(c: Context, vararg intents: Intent?): Boolean {
    val pm = c.getPackageManager()
    for (i in intents) {
        if (i == null) continue
        try {
            val ri = pm!!.resolveActivity(i, 0)
            if (ri == null || ri.activityInfo == null) continue
            if (
                ri.activityInfo!!.name != null &&
                    ri.activityInfo!!.name!!.contains("EmptyStubActivity")
            ) {
                continue // Skip Android TV stub activities that immediately exit
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
            return true
        } catch (ignored: Exception) {}
    }
    return false
}
