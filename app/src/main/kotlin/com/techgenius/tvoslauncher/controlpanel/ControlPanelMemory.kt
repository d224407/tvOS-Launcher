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
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SearchOverlayActivity
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.forceStopPackagesAsync
import com.techgenius.tvoslauncher.adb.runPowerCommandViaAdbAsync
import com.techgenius.tvoslauncher.adb.sendLongPressKeyEventViaAdbAsync
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.CleanCallback
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.ControlRamRingView
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.formatRamBytes
import com.techgenius.tvoslauncher.dashboard.notifyMemoryCleaned
import com.techgenius.tvoslauncher.home.RecentAppsOverlay
import com.techgenius.tvoslauncher.home.availMem
import com.techgenius.tvoslauncher.home.cleanMemory
import com.techgenius.tvoslauncher.home.cycleSleepTimer
import com.techgenius.tvoslauncher.home.dismiss
import com.techgenius.tvoslauncher.home.getRecentPackagesForCleanup
import com.techgenius.tvoslauncher.home.markPackagesCleaned
import com.techgenius.tvoslauncher.home.memoryState
import com.techgenius.tvoslauncher.home.memoryUsed
import com.techgenius.tvoslauncher.home.show
import com.techgenius.tvoslauncher.home.updateMemoryBar
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

internal fun ControlPanelOverlay.memoryUsed(c: Context): Float {
    val am = c.getSystemService(ActivityManager::class.java)
    val mi = ActivityManager.MemoryInfo()
    am!!.getMemoryInfo(mi)
    return if (mi.totalMem > 0) 1f - mi.availMem / mi.totalMem.toFloat() else 0f
}

internal fun ControlPanelOverlay.memoryState(c: Context): String? {
    val am = c.getSystemService(ActivityManager::class.java)
    if (am == null) return ""
    val mi = ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    val total = Math.max(1L, mi.totalMem)
    val avail = Math.max(0L, Math.min(total, mi.availMem))
    val used = Math.max(0L, total - avail)
    return I18n.resourceString(
        c,
        R.string.widget_cleanup_used_of,
        formatRamBytes(used),
        formatRamBytes(total),
    )
}

/**
 * Circular RAM gauge tile matching the Home RAM Cleanup widget: short tap cleans RAM right in
 * place; long-press (Hold OK) opens Recent Apps.
 */
internal fun ControlPanelOverlay.makeMemoryRingTile(
    c: Context?,
    panel: FrameLayout,
    x: Int,
    y: Int,
    w: Int,
    h: Int,
    unit: Float,
    screenW: Int,
    screenH: Int,
    glassSource: LiquidGlass.Backdrop?,
): View {

    val radius = h / 2f
    val idleBg = createControlTileBg(c, radius, unit, glassSource, screenW, screenH)

    val t = LinearLayout(c)
    t.setOrientation(LinearLayout.HORIZONTAL)
    t.setGravity(Gravity.CENTER_VERTICAL)
    t.setBackground(idleBg)
    t.setFocusable(true)
    t.setClickable(true)
    t.setLongClickable(true)
    t.setPadding(dp(unit, 10f), 0, dp(unit, 12f), 0)

    val ring = ControlRamRingView(c, unit)
    val ringSize = dp(unit, 36f)
    t.addView(ring, LinearLayout.LayoutParams(ringSize, ringSize))

    val texts = LinearLayout(c)
    texts.setOrientation(LinearLayout.VERTICAL)
    texts.setGravity(Gravity.START)

    val titleTv = TextView(c)
    Ui.textSize(titleTv, 12f)
    titleTv.setTypeface(Ui.font(c, "semibold"))
    titleTv.setTextColor(Color.WHITE)
    titleTv.setText(I18n.resourceString(c, R.string.text_memory))
    titleTv.setSingleLine(true)
    titleTv.setEllipsize(TextUtils.TruncateAt.END)
    texts.addView(titleTv)

    val subTv = TextView(c)
    Ui.textSize(subTv, 10f)
    subTv.setTypeface(Ui.font(c, "regular"))
    subTv.setTextColor(-0x26000001)
    subTv.setSingleLine(true)
    subTv.setEllipsize(TextUtils.TruncateAt.END)
    texts.addView(subTv)

    val tlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    tlp.leftMargin = dp(unit, 8f)
    t.addView(texts, tlp)

    val white = GradientDrawable()
    white.setCornerRadius(radius)
    white.setColor(-0x8000001)

    val isCleaning = booleanArrayOf(false)
    val statusHighlightUntilMs = longArrayOf(0L)

    val applySubColor = Runnable {
        val focused = t.isFocused()
        val highlighted =
            isCleaning[0] || System.currentTimeMillis() < statusHighlightUntilMs[0]
        if (highlighted) {
            subTv.setTextColor(if (focused) -0xfa6997 else -0xcb2c67)
        } else {
            subTv.setTextColor(if (focused) -0x4ceeeeec else -0x26000001)
        }
    }

    val animateNextRefresh = booleanArrayOf(false)
    val refreshMem = Runnable {
        val doAnim = animateNextRefresh[0]
        animateNextRefresh[0] = false
        try {
            val used = memoryUsed(c!!)
            ring.setProgress(used, doAnim)
            if (!isCleaning[0] && System.currentTimeMillis() >= statusHighlightUntilMs[0]) {
                val st = memoryState(c)
                if (st != subTv.getText()!!.toString()) {
                    subTv.setText(st)
                }
            }
            applySubColor.run()
        } catch (ignored: Throwable) {}
    }

    // Initial instant draw without animation
    ring.setProgress(memoryUsed(c!!), false)
    subTv.setText(memoryState(c))
    activeMemoryRefresher = refreshMem

    val periodicTick =
        object : Runnable {
            public override fun run() {
                if (!t.isAttachedToWindow()) return
                if (!isCleaning[0]) {
                    refreshMem.run()
                }
                MAIN.postDelayed(this, 3000L)
            }
        }
    t.addOnAttachStateChangeListener(
        object : View.OnAttachStateChangeListener {
            public override fun onViewAttachedToWindow(v: View) {
                MAIN.removeCallbacks(periodicTick)
                MAIN.postDelayed(periodicTick, 3000L)
            }

            public override fun onViewDetachedFromWindow(v: View) {
                MAIN.removeCallbacks(periodicTick)
                if (activeMemoryRefresher === refreshMem) {
                    activeMemoryRefresher = null
                }
            }
        }
    )

    t.setOnFocusChangeListener({ v, has ->
        t.setBackground(if (has) white else idleBg)
        ring.setFocusedLightBg(has)
        titleTv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
        applySubColor.run()
        v!!
            .animate()!!
            .scaleX(if (has) 1.05f else 1f)
            .scaleY(if (has) 1.05f else 1f)
            .setDuration(180)
            .setInterpolator(MainActivity.LIFT)
            .start()
    })

    // Short tap -> clean memory right in place (protecting active foreground app when in
    // overlay)
    t.setOnClickListener({ v ->
        if (isCleaning[0]) return@setOnClickListener
        isCleaning[0] = true
        Clicks.select(c)
        subTv.setText(I18n.resourceString(c, R.string.widget_cleanup_cleaning))
        applySubColor.run()

        cleanMemoryWithCallback(
            c,
            true,
            { freedMb ->
                isCleaning[0] = false
                val msg =
                    if (freedMb > 0L)
                        I18n.resourceString(
                            c,
                            R.string.widget_cleanup_freed_mb,
                            freedMb.toInt(),
                        )
                    else I18n.resourceString(c, R.string.widget_cleanup_optimized)
                statusHighlightUntilMs[0] = System.currentTimeMillis() + 3500L
                subTv.setText(msg)
                animateNextRefresh[0] = true
                refreshMem.run()
                Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT)!!.show()
                MAIN.postDelayed(refreshMem, 3600L)
            },
        )
    })

    // Hold OK (Long-press) -> open Recent Apps
    t.setOnLongClickListener({ v ->
        Clicks.select(c)
        dismissAll(c)
        RecentAppsOverlay.show(c)
        true
    })

    val lp = FrameLayout.LayoutParams(w, h)
    lp.leftMargin = x
    lp.topMargin = y
    panel.addView(t, lp)
    return t
}

internal fun ControlPanelOverlay.cleanMemoryWithCallback(c: Context, protectForeground: Boolean, cb: CleanCallback?) {
    val am = c.getSystemService(ActivityManager::class.java)
    var availBefore = 0L
    if (am != null) {
        val miBefore = ActivityManager.MemoryInfo()
        am.getMemoryInfo(miBefore)
        availBefore = miBefore.availMem
    }
    val beforeMem = availBefore
    val selfPkg = c.getPackageName()
    val protectedFgPkg = if (protectForeground) getProtectedForegroundApp(c) else null

    val targets = java.util.LinkedHashSet<String?>()
    for (pkg in RecentAppsOverlay.getRecentPackagesForCleanup(c)) {
        val trimmed = if (pkg != null) pkg.trim({ it <= ' ' }) else ""
        if (
            (!isProtectedSystemPackage(trimmed, selfPkg) &&
                trimmed != protectedFgPkg &&
                Suggestions.installed(c, trimmed))
        ) {
            targets.add(trimmed)
        }
    }
    for (p in
        c.getSharedPreferences("clean", Context.MODE_PRIVATE)!!
            .getString("recent", "")!!
            .split((",").toRegex())
            .dropLastWhile({ it.isEmpty() })
            .toTypedArray()) {
        val trimmed = p.trim({ it <= ' ' })
        if (
            (!isProtectedSystemPackage(trimmed, selfPkg) &&
                trimmed != protectedFgPkg &&
                Suggestions.installed(c, trimmed))
        ) {
            targets.add(trimmed)
        }
    }
    for (p in
        c.getSharedPreferences("recents", Context.MODE_PRIVATE)!!
            .getString("order", "")!!
            .split((",").toRegex())
            .dropLastWhile({ it.isEmpty() })
            .toTypedArray()) {
        val trimmed = p.trim({ it <= ' ' })
        if (
            (!isProtectedSystemPackage(trimmed, selfPkg) &&
                trimmed != protectedFgPkg &&
                Suggestions.installed(c, trimmed))
        ) {
            targets.add(trimmed)
        }
    }
    if (am != null) {
        try {
            val procs = am.getRunningAppProcesses()
            if (procs != null) {
                for (proc in procs) {
                    if (proc == null || proc.pkgList == null) continue
                    for (pkg in proc.pkgList!!) {
                        if (!isProtectedSystemPackage(pkg, selfPkg) && pkg != protectedFgPkg) {
                            targets.add(pkg)
                        }
                    }
                }
            }
        } catch (ignored: Throwable) {}

        for (pkg in targets) {
            try {
                am.killBackgroundProcesses(pkg)
            } catch (ignored: Throwable) {}
        }
    }

    val targetList = ArrayList<String?>(targets)
    if (!targetList.isEmpty()) {
        LocalAdb.forceStopPackagesAsync(c, targetList)
    }
    // Keep Recent Apps completely in sync with cleaned apps (preserving protected foreground
    // app)
    RecentAppsOverlay.markPackagesCleaned(c, targets, protectedFgPkg)

    MAIN.postDelayed(
        {
            var freedMb = 0L
            if (am != null) {
                val miAfter = ActivityManager.MemoryInfo()
                am.getMemoryInfo(miAfter)
                freedMb = Math.max(0L, (miAfter.availMem - beforeMem) / (1024L * 1024L))
            }
            if (MainActivity.activeInstance != null) {
                try {
                    MainActivity.activeInstance!!.updateMemoryBar()
                } catch (ignored: Throwable) {}
            }
            if (activeMemoryRefresher != null) {
                activeMemoryRefresher!!.run()
            }
            try {
                HomeDashboard.notifyMemoryCleaned()
            } catch (ignored: Throwable) {}

            if (cb != null) {
                cb.onCleaned(freedMb)
            }
        },
        650L,
    )
}

internal fun ControlPanelOverlay.cleanMemory(c: Context?) {
    cleanMemoryWithCallback(
        c!!,
        true,
        { freedMb ->
            val msg =
                if (freedMb > 0L)
                    I18n.resourceString(c, R.string.widget_cleanup_freed_mb, freedMb.toInt())
                else I18n.resourceString(c, R.string.widget_cleanup_optimized)
            Toast.makeText(c.getApplicationContext(), msg, Toast.LENGTH_SHORT)!!.show()
        },
    )
}

internal fun ControlPanelOverlay.cycleSleepTimer(c: Context?) {
    val left = SleepReceiver.timerLeft(c!!)
    val steps = intArrayOf(15, 30, 60, 90)
    var next = steps[0]
    if (left > 0) {
        next = 0
        for (st in steps) {
            if (st > left + 1) {
                next = st
                break
            }
        }
    }
    SleepReceiver.setTimer(c, next)
}

internal fun ControlPanelOverlay.getPowerModeType(c: Context?): String? {
    if (c == null) return POWER_MODE_DEFAULT
    return cpPrefs(c)!!.getString("power_mode_type", POWER_MODE_DEFAULT)
}

internal fun ControlPanelOverlay.setPowerModeType(c: Context?, mode: String?) {
    if (c == null) return
    val safe = if (mode != null) mode else POWER_MODE_DEFAULT
    cpPrefs(c)!!
        .edit()!!
        .putString("power_mode_type", safe)!!
        .remove(ACTION_POWER + "_pkg")!!
        .remove(ACTION_POWER + "_cls")!!
        .remove(ACTION_POWER + "_label")!!
        .apply()
}

internal fun ControlPanelOverlay.isPowerNativeMenuMode(c: Context?): Boolean {
    return POWER_MODE_NATIVE_MENU == getPowerModeType(c)
}

internal fun ControlPanelOverlay.setPowerNativeMenuMode(c: Context?, nativeMenu: Boolean) {
    setPowerModeType(c, if (nativeMenu) POWER_MODE_NATIVE_MENU else POWER_MODE_DEFAULT)
}

internal fun ControlPanelOverlay.getPowerTileSubtitle(c: Context?): String? {
    val pm = getPowerModeType(c)
    if (POWER_MODE_NATIVE_MENU == pm) return I18n.resourceString(c, R.string.text_power_menu)
    if (POWER_MODE_REBOOT == pm) return I18n.resourceString(c, R.string.cp_power_mode_reboot)
    if (POWER_MODE_SHUTDOWN == pm)
        return I18n.resourceString(c, R.string.cp_power_mode_shutdown)
    if (hasCustomAction(c, ACTION_POWER)) return getActionSummary(c, ACTION_POWER)
    return I18n.resourceString(c, R.string.text_screen_off)
}

internal fun ControlPanelOverlay.openSoundSettings(c: Context?) {
    if (launchCustomAction(c, ACTION_SOUND)) return
    startExternal(
        c!!,
        Intent("android.settings.SOUND_SETTINGS"),
        Intent(Settings.ACTION_SETTINGS),
    )
}

internal fun ControlPanelOverlay.triggerPowerAction(c: Context?) {
    val pm = getPowerModeType(c)
    if (POWER_MODE_NATIVE_MENU == pm) {
        openNativePowerMenu(c!!)
        return
    }
    if (POWER_MODE_REBOOT == pm) {
        rebootDevice(c)
        return
    }
    if (POWER_MODE_SHUTDOWN == pm) {
        powerOffDevice(c)
        return
    }
    if (launchCustomAction(c, ACTION_POWER)) {
        return
    }
    SleepReceiver.sleepNow(c)
}

/**
 * Powers off the device via paired Local ADB, falling back to the native Android power menu.
 */
internal fun ControlPanelOverlay.powerOffDevice(c: Context?) {
    if (c == null) return
    dismiss()
    RecentAppsOverlay.dismiss()
    SearchOverlayActivity.dismissActive()
    val appCtx = c.getApplicationContext()
    if (LocalAdb.runPowerCommandViaAdbAsync(appCtx, "svc power shutdown || reboot -p")) {
        return
    }
    openNativePowerMenu(c)
}

internal fun ControlPanelOverlay.openNativePowerMenu(c: Context) {
    val appCtx = c.getApplicationContext()
    Handler(Looper.getMainLooper())
        .postDelayed(
            {
                if (PowerService.showPowerDialog()) {
                    return@postDelayed
                }
                if (LocalAdb.sendLongPressKeyEventViaAdbAsync(appCtx, KeyEvent.KEYCODE_POWER)) {
                    return@postDelayed
                }
                Toast.makeText(
                        appCtx,
                        I18n.resourceString(
                            appCtx,
                            R.string.text_enable_accessibility_service_in_settings,
                        ),
                        Toast.LENGTH_LONG,
                    )!!
                    .show()
            },
            80,
        )
}
