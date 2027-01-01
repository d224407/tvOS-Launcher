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
import com.techgenius.tvoslauncher.PowerService
import com.techgenius.tvoslauncher.R
import com.techgenius.tvoslauncher.SearchOverlayActivity
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.runPowerCommandViaAdbAsync
import com.techgenius.tvoslauncher.adb.startActivityViaAdbAsync
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay.LiveBlurCallback
import com.techgenius.tvoslauncher.home.AllAppsOverlay
import com.techgenius.tvoslauncher.home.RecentAppsOverlay
import com.techgenius.tvoslauncher.home.closeProfilePicker
import com.techgenius.tvoslauncher.home.closeSearch
import com.techgenius.tvoslauncher.home.dismiss
import com.techgenius.tvoslauncher.home.dndState
import com.techgenius.tvoslauncher.home.show
import com.techgenius.tvoslauncher.home.showControlCenter
import com.techgenius.tvoslauncher.home.showWindowOverlay
import com.techgenius.tvoslauncher.home.timerState
import com.techgenius.tvoslauncher.home.toggle
import com.techgenius.tvoslauncher.home.toggleDnd
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.Ui
import java.util.ArrayList

internal fun ControlPanelOverlay.toggle(c: Context?) {
    AllAppsOverlay.dismiss()
    if (isShowing) {
        dismiss()
        return
    }
    if (
        (MainActivity.activeInstance != null &&
            MainActivity.activeInstance!!.resumed &&
            MainActivity.activeInstance!!.pickerLayer != null)
    ) {
        MainActivity.activeInstance!!.closeProfilePicker()
        return
    }
    show(c)
}

internal fun ControlPanelOverlay.show(c: Context?) {
    AllAppsOverlay.dismiss()
    if (isShowing) {
        dismiss()
    }
    SearchOverlayActivity.dismissActive()
    if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
        MainActivity.activeInstance!!.runOnUiThread({
            MainActivity.activeInstance!!.showControlCenter()
        })
        return
    }
    val svc = PowerService.instance
    if (svc != null) {
        try {
            showWindowOverlay(svc)
            return
        } catch (ignored: Exception) {
            // Fall back to MainActivity panel
        }
    }
    val i =
        Intent(c, MainActivity::class.java)
            .putExtra("panel", "cc")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    try {
        c!!.startActivity(i)
    } catch (ignored: Exception) {}
}

internal fun ControlPanelOverlay.dismiss() {
    if (activeRoot != null && activeWm != null) {
        val root = activeRoot
        val wm = activeWm
        activeRoot = null
        activeWm = null
        activeCells.clear()
        activeMemoryRefresher = null
        overlayForegroundPkg = null
        try {
            wm!!.removeViewImmediate(root)
        } catch (ignored: Exception) {}

        MainActivity.releaseOverlayTreeResources(root)
    }
}

internal fun ControlPanelOverlay.dismissAll(c: Context?) {
    dismiss()
    if (c is MainActivity) {
        (c as MainActivity).closeProfilePicker()
    }
}

internal fun ControlPanelOverlay.captureLiveScreenBlurAsync(
    svc: android.accessibilityservice.AccessibilityService?,
    screenW: Int,
    screenH: Int,
    cb: LiveBlurCallback?,
) {
    if (android.os.Build.VERSION.SDK_INT < 30 || svc == null) {
        cb!!.onResult(null)
        return
    }
    try {
        svc.takeScreenshot(
            android.view.Display.DEFAULT_DISPLAY,
            SCREENSHOT_EXEC,
            object : android.accessibilityservice.AccessibilityService.TakeScreenshotCallback {
                public override fun onSuccess(
                    res: android.accessibilityservice.AccessibilityService.ScreenshotResult
                ) {
                    var blurred: android.graphics.Bitmap? = null
                    try {
                        val hb = res.getHardwareBuffer()
                        if (hb != null) {
                            val hwBmp =
                                android.graphics.Bitmap.wrapHardwareBuffer(
                                    hb,
                                    res.getColorSpace(),
                                )
                            hb.close()
                            if (hwBmp != null) {
                                val w = Math.max(1, screenW / 4)
                                val h = Math.max(1, screenH / 4)
                                val sw =
                                    hwBmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hwBmp.recycle()
                                if (sw != null) {
                                    val scaled =
                                        android.graphics.Bitmap.createScaledBitmap(
                                            sw,
                                            w,
                                            h,
                                            true,
                                        )
                                    if (scaled != sw) sw.recycle()
                                    blurred = Ui.blur(scaled, w / 2, h / 2, 4, 3)
                                    scaled.recycle()
                                }
                            }
                        }
                    } catch (ignored: Throwable) {}

                    val finalBlurred = blurred
                    MAIN.post({ cb!!.onResult(finalBlurred) })
                }

                public override fun onFailure(errorCode: Int) {
                    MAIN.post({ cb!!.onResult(null) })
                }
            },
        )
    } catch (t: Throwable) {
        cb!!.onResult(null)
    }
}

/** Screenshots of DRM / secure video surfaces come back black. */
internal fun ControlPanelOverlay.isMostlyBlack(b: android.graphics.Bitmap?): Boolean {
    try {
        val w = b!!.getWidth()
        val h = b.getHeight()
        var dark = 0
        var total = 0
        var y = h / 10
        while (y < h) {
            var x = w / 10
            while (x < w) {
                val p = b.getPixel(x, y)
                val lum =
                    (Color.red(p) * 2126 + Color.green(p) * 7152 + Color.blue(p) * 722) / 10000
                if (lum < 10) dark++
                total++
                x += Math.max(1, w / 16)
            }
            y += Math.max(1, h / 12)
        }
        return total > 0 && dark >= total * 0.9f
    } catch (t: Throwable) {
        return false
    }
}

// ---------------------------------------------------------------- Live States & Actions

internal fun ControlPanelOverlay.wifiState(c: Context?): String? {
    try {
        val cm = c!!.getSystemService(ConnectivityManager::class.java)
        val nc = cm!!.getNetworkCapabilities(cm.getActiveNetwork())
        if (nc == null) return I18n.resourceString(c, R.string.text_not_connected_85d0dd)
        if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet"
        if (!nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
            return I18n.resourceString(c, R.string.text_connected)
        val wm = c.getApplicationContext()!!.getSystemService(WifiManager::class.java)
        val ssid = wm!!.getConnectionInfo()!!.getSSID()
        if (ssid == null || ssid.contains("unknown ssid"))
            return I18n.resourceString(c, R.string.text_connected)
        return ssid.replace("\"", "")
    } catch (e: Exception) {
        return I18n.resourceString(c, R.string.text_connected)
    }
}

internal fun ControlPanelOverlay.bluetoothState(c: Context?): String? {
    try {
        val am = c!!.getSystemService(AudioManager::class.java)
        if (am != null) {
            for (d in am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)!!) {
                if (
                    (d!!.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
                ) {
                    val name = d.getProductName()
                    if (name != null && name.length > 0) return name.toString()
                }
            }
        }
        val ba = BluetoothAdapter.getDefaultAdapter()
        if (ba != null) {
            if (!ba.isEnabled()) return I18n.resourceString(c, R.string.status_off)
            try {
                val bonded = ba.getBondedDevices()
                if (bonded != null && !bonded.isEmpty()) {
                    return bonded.size.toString() + I18n.resourceString(c, R.string.text_paired)
                }
            } catch (ignored: SecurityException) {}

            return I18n.resourceString(c, R.string.status_on)
        }
    } catch (ignored: Exception) {}

    return I18n.resourceString(c, R.string.text_settings)
}

internal fun ControlPanelOverlay.formatRamBytes(bytes: Long): String {
    var bytes = bytes
    if (bytes < 0L) bytes = 0L
    if (bytes >= 1024L * 1024L * 1024L) {
        return String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0)
    }
    return (bytes / (1024L * 1024L)).toString() + " MB"
}

internal fun ControlPanelOverlay.isProtectedSystemPackage(pkg: String?, selfPkg: String?): Boolean {
    if (pkg == null || pkg.isEmpty() || pkg == selfPkg) return true
    if (PowerService.isTransientOverlayOrIme(pkg)) return true
    return ("com.google.android.gms" == pkg ||
        "com.google.android.gsf" == pkg ||
        pkg.startsWith("com.android.providers."))
}

internal fun ControlPanelOverlay.dndState(c: Context): String? {
    val nm = c.getSystemService(NotificationManager::class.java)
    return if (
        nm!!.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL
    )
        I18n.resourceString(c, R.string.status_on)
    else I18n.resourceString(c, R.string.status_off)
}

internal fun ControlPanelOverlay.toggleDnd(c: Context?) {
    val svc = MediaWatchService.instance
    if (svc == null) {
        if (c is android.app.Activity) {
            Perms.requestListener(c as android.app.Activity?)
        } else {
            startExternal(c!!, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        return
    }
    val nm = c!!.getSystemService(NotificationManager::class.java)
    val on = nm!!.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL
    svc.requestInterruptionFilter(
        if (on) NotificationListenerService.INTERRUPTION_FILTER_ALL
        else NotificationListenerService.INTERRUPTION_FILTER_PRIORITY
    )
}

internal fun ControlPanelOverlay.audioState(c: Context): String? {
    val am = c.getSystemService(AudioManager::class.java)
    for (d in am!!.getDevices(AudioManager.GET_DEVICES_OUTPUTS)!!) {
        when (d!!.getType()) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> return d.getProductName().toString()
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC -> return "HDMI ARC"
            else -> {}
        }
    }
    return I18n.resourceString(c, R.string.text_tv_speakers)
}

internal fun ControlPanelOverlay.timerState(c: Context?): String? {
    val left = SleepReceiver.timerLeft(c!!)
    return if (left > 0) left.toString() + I18n.resourceString(c, R.string.text_min_left)
    else I18n.resourceString(c, R.string.status_off)
}

internal fun ControlPanelOverlay.getBgMode(c: Context?): String {
    if (c == null) return BG_MODE_BLURRY
    val m = cpPrefs(c)!!.getString("cp_bg_mode", BG_MODE_BLURRY)
    return if (BG_MODE_TRANSPARENT == m) BG_MODE_TRANSPARENT else BG_MODE_BLURRY
}

internal fun ControlPanelOverlay.setBgMode(c: Context?, mode: String?) {
    if (c == null) return
    cpPrefs(c)!!
        .edit()!!
        .putString(
            "cp_bg_mode",
            if (BG_MODE_TRANSPARENT == mode) BG_MODE_TRANSPARENT else BG_MODE_BLURRY,
        )!!
        .apply()
}

internal fun ControlPanelOverlay.cycleBgMode(c: Context?): String {
    val next = if (isBlurryBgMode(c)) BG_MODE_TRANSPARENT else BG_MODE_BLURRY
    setBgMode(c, next)
    return next
}

internal fun ControlPanelOverlay.isBlurryBgMode(c: Context?): Boolean {
    return BG_MODE_BLURRY == getBgMode(c)
}

internal fun ControlPanelOverlay.cpPrefs(c: Context): android.content.SharedPreferences? {
    return c.getSharedPreferences(PREFS_CP, Context.MODE_PRIVATE)
}

internal fun ControlPanelOverlay.getItemTitle(c: Context?, itemKey: String?): String? {
    for (item in ALL_CP_ITEMS) {
        if (item!!.key == itemKey) {
            return I18n.resourceString(c, item.titleResource)
        }
    }
    return itemKey
}

internal fun ControlPanelOverlay.isItemEnabled(c: Context?, itemKey: String?): Boolean {
    if (c == null || itemKey == null) return true
    return cpPrefs(c)!!.getBoolean("item_enabled_" + itemKey, true)
}

internal fun ControlPanelOverlay.setItemEnabled(c: Context?, itemKey: String?, enabled: Boolean) {
    if (c == null || itemKey == null) return
    cpPrefs(c)!!.edit()!!.putBoolean("item_enabled_" + itemKey, enabled)!!.apply()
}

internal fun ControlPanelOverlay.hasCustomAction(c: Context?, key: String?): Boolean {
    if (ACTION_AMBIENT == key && isAmbientLockScreenMode(c)) {
        return false
    }
    if (ACTION_POWER == key) {
        val pm = getPowerModeType(c)
        if (
            (POWER_MODE_NATIVE_MENU == pm ||
                POWER_MODE_REBOOT == pm ||
                POWER_MODE_SHUTDOWN == pm)
        ) {
            return false
        }
    }
    val pkg = cpPrefs(c!!)!!.getString(key!! + "_pkg", "")
    return pkg != null && !pkg.isEmpty()
}

internal fun ControlPanelOverlay.getCustomPkg(c: Context?, key: String?): String? {
    return cpPrefs(c!!)!!.getString(key!! + "_pkg", "")
}

internal fun ControlPanelOverlay.getCustomCls(c: Context?, key: String?): String? {
    return cpPrefs(c!!)!!.getString(key!! + "_cls", "")
}

internal fun ControlPanelOverlay.getActionSummary(c: Context?, key: String?): String? {
    if (ACTION_AMBIENT == key && isAmbientLockScreenMode(c)) {
        return I18n.resourceString(c, R.string.text_lock_screen)
    }
    if (ACTION_POWER == key) {
        val pm = getPowerModeType(c)
        if (POWER_MODE_NATIVE_MENU == pm)
            return I18n.resourceString(c, R.string.text_android_power_menu)
        if (POWER_MODE_REBOOT == pm)
            return I18n.resourceString(c, R.string.cp_power_mode_reboot)
        if (POWER_MODE_SHUTDOWN == pm)
            return I18n.resourceString(c, R.string.cp_power_mode_shutdown)
    }
    val pkg = getCustomPkg(c, key)
    if (pkg == null || pkg.isEmpty()) {
        if (ACTION_POWER == key) {
            return I18n.resourceString(c, R.string.text_default_screen_off)
        }
        return I18n.resourceString(c, R.string.text_default_automatic)
    }
    val label = cpPrefs(c!!)!!.getString(key!! + "_label", "")
    if (label != null && !label.isEmpty()) return label
    val cls = getCustomCls(c, key)
    return if (cls != null && !cls.isEmpty()) (pkg + " · " + cls) else pkg
}

internal fun ControlPanelOverlay.setCustomAction(c: Context?, key: String?, pkg: String?, cls: String?, label: String?) {
    val ed =
        cpPrefs(c!!)!!
            .edit()!!
            .putString(key!! + "_pkg", if (pkg != null) pkg else "")!!
            .putString(key + "_cls", if (cls != null) cls else "")!!
            .putString(key + "_label", if (label != null) label else "")
    if (ACTION_AMBIENT == key) {
        ed!!.putString("ambient_mode_type", AMBIENT_MODE_CUSTOM)
    } else if (ACTION_POWER == key) {
        ed!!.putString("power_mode_type", POWER_MODE_CUSTOM)
    }
    ed!!.apply()
}

internal fun ControlPanelOverlay.clearCustomAction(c: Context?, key: String?) {
    val ed =
        cpPrefs(c!!)!!
            .edit()!!
            .remove(key!! + "_pkg")!!
            .remove(key + "_cls")!!
            .remove(key + "_label")
    if (ACTION_AMBIENT == key) {
        ed!!.putString("ambient_mode_type", AMBIENT_MODE_DEFAULT)
    } else if (ACTION_POWER == key) {
        ed!!.putString("power_mode_type", POWER_MODE_DEFAULT)
    }
    ed!!.apply()
}

internal fun ControlPanelOverlay.clearAllCustomActions(c: Context?) {
    val ed = cpPrefs(c!!)!!.edit()
    for (k in
        arrayOf<String?>(
            ACTION_WIFI,
            ACTION_BLUETOOTH,
            ACTION_SOUND,
            ACTION_INPUTS,
            ACTION_AMBIENT,
            ACTION_POWER,
        )) {
        ed!!.remove(k!! + "_pkg")!!.remove(k + "_cls")!!.remove(k + "_label")
    }
    ed!!.putString("ambient_mode_type", AMBIENT_MODE_DEFAULT)
    ed.putString("power_mode_type", POWER_MODE_DEFAULT)
    ed.apply()
}

/** Launches the user-configured app/activity for a Control Panel item if one is set. */
internal fun ControlPanelOverlay.launchCustomAction(c: Context?, key: String?): Boolean {
    val pkg = getCustomPkg(c, key)
    if (pkg == null || pkg.isEmpty()) return false
    val cls = getCustomCls(c, key)
    try {
        if (cls != null && !cls.isEmpty()) {
            val i = Intent()
            i.setComponent(ComponentName(pkg, cls))
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c!!.startActivity(i)
            return true
        }
        val pm = c!!.getPackageManager()
        var launch = pm!!.getLeanbackLaunchIntentForPackage(pkg)
        if (launch == null) launch = pm.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(launch)
            return true
        }
    } catch (e: Exception) {
        // Unexported OEM activity fallback via local ADB if paired
        if (LocalAdb.startActivityViaAdbAsync(c, pkg, cls)) {
            return true
        }
    }

    return false
}

internal fun ControlPanelOverlay.openWifiSettings(c: Context?) {
    if (launchCustomAction(c, ACTION_WIFI)) return
    startExternal(c!!, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
}

/**
 * Opens Bluetooth or Remotes & Accessories / Connected Devices settings on Android TV / Google
 * TV.
 */
internal fun ControlPanelOverlay.openBluetoothSettings(c: Context?) {
    if (launchCustomAction(c, ACTION_BLUETOOTH)) return
    val connectedDevices = Intent("com.android.tv.settings.CONNECTED_DEVICES")
    val googleBtServices =
        Intent()
            .setComponent(
                ComponentName(
                    "com.droidlogic.android.tv.connecteddevices",
                    "com.google.android.tv.btservices.settings.ConnectedDevicesSettingsActivity",
                )
            )
    val addAccessory =
        Intent()
            .setComponent(
                ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.accessories.AddAccessoryActivity",
                )
            )
    val btSettings = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
    startExternal(
        c!!,
        connectedDevices,
        googleBtServices,
        addAccessory,
        btSettings,
        Intent(Settings.ACTION_SETTINGS),
    )
}

internal fun ControlPanelOverlay.launchSearchOverlayActivity(
    c: Context?,
    query: String?,
    blur: android.graphics.Bitmap?,
) {
    SearchOverlayActivity.pendingBackdropBlur =
        if ((blur != null && !blur.isRecycled())) blur else null
    val i =
        Intent(c, SearchOverlayActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    if (query != null && !query.isEmpty()) i.putExtra("q", query)
    try {
        c!!.startActivity(i)
    } catch (ignored: Throwable) {
        SearchOverlayActivity.pendingBackdropBlur = null
        val fallback =
            Intent(c, MainActivity::class.java)
                .putExtra("panel", "search")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (query != null && !query.isEmpty()) fallback.putExtra("q", query)
        try {
            c!!.startActivity(fallback)
        } catch (ignored2: Throwable) {}
    }
}

internal fun ControlPanelOverlay.toggleSearchOverlay(c: Context?) {
    if (SearchOverlayActivity.isShowing) {
        SearchOverlayActivity.dismissActive()
        return
    }
    if (
        (MainActivity.activeInstance != null &&
            MainActivity.activeInstance!!.resumed &&
            MainActivity.activeInstance!!.search != null)
    ) {
        val main = MainActivity.activeInstance
        main!!.runOnUiThread(Runnable({ main.closeSearch() }))
        return
    }
    showSearchOverlay(c)
}

/**
 * Launches Lock Screen if configured for Lock Screen mode, or a custom app/activity if
 * configured, or Google Ambient Mode / Android TV Screensaver if an ambient app is installed on
 * the TV; otherwise enters tvOS Launcher's built-in Ambient Mode.
 */
internal fun ControlPanelOverlay.startAmbientMode(c: Context?) {
    if (isAmbientLockScreenMode(c)) {
        MainActivity.triggerLockScreen(c)
        return
    }
    if (launchCustomAction(c, ACTION_AMBIENT)) {
        return
    }
    if (hasExternalAmbientApp(c)) {
        val panoSleep = Intent("com.google.android.pano.action.SLEEP")
        if (startExternal(c!!, panoSleep)) return

        val ambientAct = Intent("com.google.android.tv.settings.ambient")
        if (startExternal(c, ambientAct)) return

        val backdrop =
            c.getPackageManager()!!.getLaunchIntentForPackage("com.google.android.backdrop")
        if (backdrop != null && startExternal(c, backdrop)) return

        val somnambulator =
            Intent(Intent.ACTION_MAIN)
                .setComponent(
                    ComponentName("com.android.systemui", "com.android.systemui.Somnambulator")
                )
        if (startExternal(c, somnambulator)) return
    }
    MainActivity.triggerBuiltInAmbient(c)
}

/** Reboots the device via paired Local ADB, falling back to the native Android power menu. */
internal fun ControlPanelOverlay.rebootDevice(c: Context?) {
    if (c == null) return
    dismiss()
    RecentAppsOverlay.dismiss()
    SearchOverlayActivity.dismissActive()
    val appCtx = c.getApplicationContext()
    if (LocalAdb.runPowerCommandViaAdbAsync(appCtx, "svc power reboot || reboot")) {
        return
    }
    openNativePowerMenu(c)
}

internal fun ControlPanelOverlay.showScreenOff(c: Context?): Boolean {
    dismiss()
    dismissScreenOff()
    screenOffEnterTime = android.os.SystemClock.uptimeMillis()
    blackoutDownKeys.clear()

    // Pause any active media playback so video/audio doesn't keep playing in the background
    try {
        val am = c!!.getSystemService(AudioManager::class.java)
        if (am != null && am.isMusicActive()) {
            val now = android.os.SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(
                KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
            )
            am.dispatchMediaKeyEvent(
                KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0)
            )
        }
    } catch (ignored: Exception) {}

    val overlayCtx = if (PowerService.instance != null) PowerService.instance else c
    val wm = overlayCtx!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
    if (wm != null && (PowerService.instance != null || overlayCtx is android.app.Activity)) {
        try {
            val black =
                object : FrameLayout(overlayCtx) {
                    public override fun dispatchKeyEvent(event: KeyEvent?): Boolean {
                        if (event == null) return true
                        val action = event.getAction()
                        val code = event.getKeyCode()
                        if (action == KeyEvent.ACTION_DOWN) {
                            if (
                                (android.os.SystemClock.uptimeMillis() - screenOffEnterTime >
                                    600L && event.getRepeatCount() == 0)
                            ) {
                                blackoutDownKeys.add(code)
                            }
                            return true
                        }
                        if (action == KeyEvent.ACTION_UP) {
                            if (blackoutDownKeys.remove(code)) {
                                dismissScreenOff()
                            }
                            return true
                        }
                        return true
                    }
                }
            black.setBackgroundColor(-0x1000000)
            black.setFocusable(true)
            black.setFocusableInTouchMode(true)
            black.setClickable(true)
            black.setKeepScreenOn(true)
            black.setOnClickListener({ v -> dismissScreenOff() })

            val type =
                if (PowerService.instance != null)
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
            val lp =
                WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_FULLSCREEN or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON),
                    PixelFormat.OPAQUE,
                )
            wm.addView(black, lp)
            black.requestFocus()
            blackoutWm = wm
            blackoutView = black
            return true
        } catch (ignored: Exception) {}
    }
    return false
}

internal fun ControlPanelOverlay.dismissScreenOff() {
    if (blackoutView != null && blackoutWm != null) {
        val v = blackoutView
        val wm = blackoutWm
        blackoutView = null
        blackoutWm = null
        try {
            wm!!.removeViewImmediate(v)
        } catch (ignored: Exception) {}
    }
}

/**
 * Identifies the external foreground app running underneath the system-wide Control Panel
 * overlay so memory cleanup does NOT stop the app the user is currently using. Returns `null`
 * when the user is on our own launcher / settings screen.
 */
internal fun ControlPanelOverlay.getProtectedForegroundApp(c: Context?): String? {
    if (c == null) return null
    if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
        return null
    }
    val selfPkg = c.getPackageName()
    val liveTop = PowerService.getTopApplicationWindowPackage(c)
    if (!liveTop.isEmpty()) {
        return if (selfPkg == liveTop) null else liveTop
    }
    if (
        overlayForegroundPkg != null &&
            !overlayForegroundPkg!!.isEmpty() &&
            selfPkg != overlayForegroundPkg
    ) {
        return overlayForegroundPkg
    }
    return getProtectedForegroundAppFromSystem(c)
}

internal fun ControlPanelOverlay.getProtectedForegroundAppFromSystem(c: Context?): String? {
    if (c == null) return null
    val selfPkg = c.getPackageName()
    val psFg = PowerService.lastForegroundAppPackage
    if (psFg != null && !psFg.isEmpty() && !PowerService.isTransientOverlayOrIme(psFg)) {
        return if (selfPkg == psFg) null else psFg
    }
    try {
        val usm =
            c.getSystemService(Context.USAGE_STATS_SERVICE)
                as android.app.usage.UsageStatsManager?
        if (usm != null) {
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 600000L, now)
            if (events != null) {
                val ev = android.app.usage.UsageEvents.Event()
                var latestPkg: String? = null
                var latestTs = 0L
                while (events.hasNextEvent()) {
                    events.getNextEvent(ev)
                    val t = ev.getEventType()
                    if (
                        (t == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND ||
                            ((android.os.Build.VERSION.SDK_INT >= 29 &&
                                t == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)))
                    ) {
                        val p = ev.getPackageName()
                        if (
                            p != null &&
                                !PowerService.isTransientOverlayOrIme(p) &&
                                ev.getTimeStamp() >= latestTs
                        ) {
                            latestTs = ev.getTimeStamp()
                            latestPkg = p
                        }
                    }
                }
                if (latestPkg != null) {
                    return if (selfPkg == latestPkg) null else latestPkg
                }
            }
        }
    } catch (ignored: Throwable) {}

    try {
        val am = c.getSystemService(ActivityManager::class.java)
        if (am != null) {
            val procs = am.getRunningAppProcesses()
            if (procs != null) {
                for (proc in procs) {
                    if (proc == null || proc.pkgList == null) continue
                    if (
                        proc.importance ==
                            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                    ) {
                        for (p in proc.pkgList!!) {
                            if (selfPkg != p && !PowerService.isTransientOverlayOrIme(p)) {
                                return p
                            }
                        }
                    }
                }
            }
        }
    } catch (ignored: Throwable) {}

    if (isShowing) {
        val ext = PowerService.lastExternalForegroundPackage
        if (
            ext != null &&
                !ext.isEmpty() &&
                selfPkg != ext &&
                !PowerService.isTransientOverlayOrIme(ext)
        ) {
            return ext
        }
    }
    return null
}

internal fun ControlPanelOverlay.getHiddenNotificationPackages(c: Context?): MutableSet<String?> {
    if (c == null) return mutableSetOf<String?>()
    val saved = cpPrefs(c)!!.getStringSet(KEY_NOTIF_HIDDEN_PKGS, emptySet<String?>())
    return if (saved != null) java.util.HashSet<String?>(saved)
    else java.util.HashSet<String?>()
}

internal fun ControlPanelOverlay.isNotificationAppHidden(c: Context?, pkg: String?): Boolean {
    return pkg != null && !pkg.isEmpty() && getHiddenNotificationPackages(c).contains(pkg)
}

internal fun ControlPanelOverlay.setNotificationAppHidden(c: Context?, pkg: String?, hidden: Boolean) {
    if (c == null || pkg == null || pkg.isEmpty()) return
    val next = getHiddenNotificationPackages(c)
    if (hidden) next.add(pkg) else next.remove(pkg)
    cpPrefs(c)!!.edit()!!.putStringSet(KEY_NOTIF_HIDDEN_PKGS, next)!!.apply()
    MediaWatchService.notifyNotificationsChanged()
}

internal fun ControlPanelOverlay.clearHiddenNotificationPackages(c: Context?) {
    if (c == null) return
    cpPrefs(c)!!.edit()!!.remove(KEY_NOTIF_HIDDEN_PKGS)!!.apply()
    MediaWatchService.notifyNotificationsChanged()
}

internal fun ControlPanelOverlay.isAmbientLockScreenMode(c: Context?): Boolean {
    if (c == null) return false
    return AMBIENT_MODE_LOCK_SCREEN ==
        cpPrefs(c)!!.getString("ambient_mode_type", AMBIENT_MODE_DEFAULT)
}

internal fun ControlPanelOverlay.setAmbientLockScreenMode(c: Context?, lockScreen: Boolean) {
    if (c == null) return
    cpPrefs(c)!!
        .edit()!!
        .putString(
            "ambient_mode_type",
            if (lockScreen) AMBIENT_MODE_LOCK_SCREEN else AMBIENT_MODE_DEFAULT,
        )!!
        .remove(ACTION_AMBIENT + "_pkg")!!
        .remove(ACTION_AMBIENT + "_cls")!!
        .remove(ACTION_AMBIENT + "_label")!!
        .apply()
}

internal fun ControlPanelOverlay.openInputs(c: Context?, defaultFallback: Runnable?) {
    if (launchCustomAction(c, ACTION_INPUTS)) return
    if (defaultFallback != null) defaultFallback.run()
}

internal fun ControlPanelOverlay.toggleInputsOverlay(c: Context?) {
    if (isInputsOverlayShowing) {
        dismissInputsOverlay()
        return
    }
    showInputsOverlay(c)
}

internal fun ControlPanelOverlay.dismissInputsOverlay() {
    if (inputsOverlayRoot != null && inputsOverlayWm != null) {
        val r = inputsOverlayRoot
        val wm = inputsOverlayWm
        inputsOverlayRoot = null
        inputsOverlayWm = null
        inputsOverlayCells.clear()
        try {
            wm!!.removeViewImmediate(r)
        } catch (ignored: Exception) {}
    }
}

internal fun ControlPanelOverlay.makeFallbackInput(id: String?, label: String?, type: Int): Inputs.Input {
    val `in` = Inputs.Input()
    `in`.id = id
    `in`.label = label
    `in`.type = type
    `in`.passthrough = "tv_channels" != id
    `in`.disconnected = false
    return `in`
}

internal fun ControlPanelOverlay.switchInputFallback(c: Context?, inputId: String?, label: String?) {
    if (inputId != null && !inputId.isEmpty() && "tv_channels" != inputId) {
        try {
            val uri = android.media.tv.TvContract.buildChannelUriForPassthroughInput(inputId)
            if (startExternal(c!!, Intent(Intent.ACTION_VIEW, uri))) return
        } catch (ignored: Throwable) {}
    }
    val tvView = Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.Channels.CONTENT_URI)
    val setupInputs = Intent("android.media.tv.action.SETUP_INPUTS")
    val oemInputs = Intent("com.android.tv.action.VIEW_INPUT")
    val castSettings = Intent(Settings.ACTION_CAST_SETTINGS)
    if (!startExternal(c!!, oemInputs, setupInputs, tvView, castSettings)) {
        ButtonMapper.sendKeyCode(c, KeyEvent.KEYCODE_TV_INPUT)
    }
}
