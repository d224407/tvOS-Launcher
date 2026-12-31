package com.techgenius.tvoslauncher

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
import java.util.ArrayList

/**
 * System-wide Control Panel overlay that can be displayed over ANY app using
 * [WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY] when [PowerService] is active, or inside
 * [MainActivity] when on the Home Screen.
 *
 * Layout order:
 * 1. Wi-Fi | 2. Bluetooth
 * 3. Memory | 4. Do Not Disturb
 * 5. Audio | 6. Sleep Timer
 * 7. Ambient Mode | 8. Power Off 9..12. 1x1 Icons: Inputs, Button Mapper, Settings, Search
 */
object ControlPanelOverlay {

    private var activeWm: WindowManager? = null
    private var activeRoot: FrameLayout? = null
    private var activeCells: MutableList<View?> = ArrayList<View?>()
    private var activeMemoryRefresher: Runnable? = null
    private var activeMediaHost: View? = null
    private val MEDIA_PLAY_PAUSE_MAP =
        java.util.WeakHashMap<View?, java.lang.ref.WeakReference<View?>?>()
    private var overlayForegroundPkg: String? = null
    private val SCREENSHOT_EXEC = Ui.newIdlePool(1, 15L, "cp-shot")
    private val MAIN = Handler(Looper.getMainLooper())

    val isShowing: Boolean
        get() {
            return activeRoot != null
        }

    private var weatherOverlayWm: WindowManager? = null
    private var weatherOverlayRoot: FrameLayout? = null

    // ---------------------------------------------------------------- Custom Control Panel Actions
    // & Visibility

    val PREFS_CP = "control_panel"
    val ACTION_WIFI = "wifi"
    val ACTION_BLUETOOTH = "bluetooth"
    val ACTION_SOUND = "sound"
    val ACTION_INPUTS = "inputs"
    val ACTION_AMBIENT = "ambient"
    val ACTION_POWER = "power"

    val AMBIENT_MODE_DEFAULT = "default"
    val AMBIENT_MODE_LOCK_SCREEN = "lock_screen"
    val AMBIENT_MODE_CUSTOM = "custom"

    val POWER_MODE_DEFAULT = "default"
    val POWER_MODE_NATIVE_MENU = "native_menu"
    val POWER_MODE_REBOOT = "reboot"
    val POWER_MODE_SHUTDOWN = "shutdown"
    val POWER_MODE_CUSTOM = "custom"

    val BG_MODE_BLURRY = "blur"
    val BG_MODE_TRANSPARENT = "transparent"

    val ITEM_WIFI = "wifi"
    val ITEM_BLUETOOTH = "bluetooth"
    val ITEM_MEMORY = "memory"
    val ITEM_DND = "dnd"
    val ITEM_AUDIO = "audio"
    val ITEM_TIMER = "timer"
    val ITEM_AMBIENT = "ambient"
    val ITEM_POWER = "power"
    val ITEM_INPUTS = "inputs"
    val ITEM_MAPPER = "mapper"
    val ITEM_SETTINGS = "settings"
    val ITEM_SEARCH = "search"
    val ITEM_WEATHER_PANEL = "weather_panel"
    val ITEM_MEDIA_CONTROLS = "media_controls"
    val ITEM_NOTIFICATIONS_PANEL = "notifications_panel"
    private val KEY_NOTIF_HIDDEN_PKGS = "notif_hidden_pkgs"

    val ALL_CP_ITEMS: Array<ControlPanelItem?> =
        arrayOf<ControlPanelItem?>(
            ControlPanelItem(ITEM_WIFI, R.string.text_wi_fi),
            ControlPanelItem(ITEM_BLUETOOTH, R.string.text_bluetooth),
            ControlPanelItem(ITEM_MEMORY, R.string.control_item_memory),
            ControlPanelItem(ITEM_DND, R.string.text_do_not_disturb),
            ControlPanelItem(ITEM_AUDIO, R.string.control_item_audio),
            ControlPanelItem(ITEM_TIMER, R.string.text_sleep_timer_3ba051),
            ControlPanelItem(ITEM_AMBIENT, R.string.control_item_ambient),
            ControlPanelItem(ITEM_POWER, R.string.control_item_power),
            ControlPanelItem(ITEM_INPUTS, R.string.control_item_inputs),
            ControlPanelItem(ITEM_MAPPER, R.string.control_item_mapper),
            ControlPanelItem(ITEM_SETTINGS, R.string.control_item_settings),
            ControlPanelItem(ITEM_SEARCH, R.string.control_item_search),
            ControlPanelItem(ITEM_WEATHER_PANEL, R.string.control_item_weather_panel),
            ControlPanelItem(ITEM_MEDIA_CONTROLS, R.string.control_item_media_controls),
            ControlPanelItem(ITEM_NOTIFICATIONS_PANEL, R.string.control_item_notifications_panel),
        )

    // ---------------------------------------------------------------- System-Wide Input Panel
    // Overlay (Feature 1 & 10)

    private var inputsOverlayWm: WindowManager? = null
    private var inputsOverlayRoot: FrameLayout? = null
    private var inputsOverlayCells: MutableList<View?> = ArrayList<View?>()

    val isInputsOverlayShowing: Boolean
        get() {
            return inputsOverlayRoot != null
        }

    /**
     * Projector-safe Screen Off (Blackout mode): blanks the entire screen to 100% pure pitch-black
     * (#000000) and pauses active media playback without triggering hardware ACTION_SCREEN_OFF /
     * HDMI-CEC power-down, keeping projectors (such as Wanbo) running. Wakes immediately on any
     * remote key press.
     */
    private var blackoutWm: WindowManager? = null

    private var blackoutView: View? = null
    var screenOffEnterTime = 0L
        private set

    private val blackoutDownKeys = java.util.HashSet<Int?>()

    val isScreenOffShowing: Boolean
        get() {
            return blackoutView != null
        }

    fun interface Status {
        fun get(): String?
    }

    fun toggle(c: Context?) {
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

    fun show(c: Context?) {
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

    fun dismiss() {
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

    private fun dismissAll(c: Context?) {
        dismiss()
        if (c is MainActivity) {
            (c as MainActivity).closeProfilePicker()
        }
    }

    fun interface LiveBlurCallback {
        fun onResult(blurred: android.graphics.Bitmap?)
    }

    fun getOverlayGlassBitmap(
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

    fun captureLiveScreenBlurAsync(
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

    private fun showWindowOverlay(svcCtx: Context) {
        val wm = svcCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) return

        // Snapshot the underlying foreground app BEFORE our overlay window attaches
        val liveTop = PowerService.getTopApplicationWindowPackage(svcCtx)
        val selfPkg = svcCtx.getPackageName()
        if (!liveTop.isEmpty()) {
            overlayForegroundPkg = if (selfPkg == liveTop) null else liveTop
        } else {
            overlayForegroundPkg = getProtectedForegroundAppFromSystem(svcCtx)
        }

        val screen = Ui.screen(svcCtx)
        val screenW = screen.x
        val screenH = screen.y
        val unit = Ui.unit(svcCtx)
        val blurryMode = isBlurryBgMode(svcCtx)

        val layer =
            object : FrameLayout(svcCtx) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(svcCtx, ev!!)
                    val k = ev.getKeyCode()
                    val down = ev.getAction() == KeyEvent.ACTION_DOWN
                    if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                        if (!down) dismiss()
                        return true
                    }
                    if (
                        (k == KeyEvent.KEYCODE_DPAD_UP ||
                            k == KeyEvent.KEYCODE_DPAD_DOWN ||
                            k == KeyEvent.KEYCODE_DPAD_LEFT ||
                            k == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        if (down) moveFocusInOverlay(svcCtx, k)
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        layer.setClickable(true)
        layer.setClipChildren(false)
        layer.setClipToPadding(false)
        layer.setOnClickListener({ v -> dismiss() })

        val liveBlurHolder =
            arrayOf<android.graphics.Bitmap?>(getOverlayGlassBitmap(svcCtx, screenW, screenH))
        // Video is playing underneath (or will be): a static screenshot would freeze it, and DRM /
        // hardware-overlay video captures as pure black. Keep the live video visible instead.
        val videoPlaying = liveBlurHolder[0] == null && isMediaPlaying(svcCtx)
        val blurBg: ImageView?
        if (blurryMode && !videoPlaying) {
            blurBg = ImageView(svcCtx)
            blurBg.setScaleType(ImageView.ScaleType.FIT_XY)
            if (liveBlurHolder[0] != null) {
                blurBg.setImageBitmap(liveBlurHolder[0])
            } else {
                blurBg.setBackgroundColor(0x780B0D14)
            }
            blurBg.setColorFilter(0x74000000, android.graphics.PorterDuff.Mode.SRC_OVER)
            layer.addView(
                blurBg,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        } else if (blurryMode) {
            // Live video stays playing behind; a soft scrim toward the panel keeps tiles legible.
            // FLAG_BLUR_BEHIND (below) additionally blurs the live video on devices that support
            // it.
            blurBg = null
            val shade = View(svcCtx)
            shade.setBackground(
                GradientDrawable(
                    GradientDrawable.Orientation.RIGHT_LEFT,
                    intArrayOf(-0x74000000, 0x4D000000, 0x26000000),
                )
            )
            layer.addView(
                shade,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        } else {
            blurBg = null
            val shade = View(svcCtx)
            shade.setBackgroundColor(0x36000000)
            layer.addView(
                shade,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val overlayBackdrop =
            MainActivity.LiquidGlass.Backdrop {
                if (
                    (MainActivity.activeInstance != null &&
                        MainActivity.activeInstance!!.resumed &&
                        MainActivity.activeInstance!!.glassSource != null &&
                        MainActivity.activeInstance!!.glassSource!!.get() != null)
                ) {
                    return@Backdrop MainActivity.activeInstance!!.glassSource!!.get()
                }
                liveBlurHolder[0]
            }

        val cells = ArrayList<View?>()
        val panel =
            buildControlPanelView(
                svcCtx,
                screenW,
                screenH,
                unit,
                overlayBackdrop,
                cells,
                {
                    dismiss()
                    openInputs(svcCtx, { showInputsOverlay(svcCtx) })
                },
                {
                    dismiss()
                    startExternal(
                        svcCtx,
                        Intent(svcCtx, SettingsActivity::class.java)
                            .putExtra("page", SettingsActivity.BUTTON_MAPPER),
                    )
                },
                {
                    dismiss()
                    showSettingsGearPopupOverlay(svcCtx)
                },
                {
                    val blurSnap = liveBlurHolder[0]
                    dismiss()
                    showSearchOverlay(svcCtx, null, blurSnap)
                },
            )

        val plp = panel.getLayoutParams() as FrameLayout.LayoutParams?
        plp!!.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        plp.topMargin = 0
        plp.bottomMargin = 0
        plp.rightMargin = dp(unit, 24f)
        layer.addView(panel, plp)

        var flags =
            (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        if (blurryMode && android.os.Build.VERSION.SDK_INT >= 31) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            )
        wlp.gravity = Gravity.TOP or Gravity.END
        if (blurryMode && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(unit, 48f))
            } catch (ignored: Throwable) {}
        }

        I18n.keepLtr(svcCtx, layer)
        OverlayTree.install(layer)
        wm.addView(layer, wlp)
        activeWm = wm
        activeRoot = layer
        activeCells = cells

        layer.setAlpha(0f)
        panel.setTranslationY((-Math.round(10 * unit)).toFloat())
        if (!cells.isEmpty()) cells.get(0)!!.requestFocus()

        val revealed = booleanArrayOf(false)
        val revealNow = Runnable {
            if (revealed[0] || activeRoot !== layer) return@Runnable
            revealed[0] = true
            layer.animate()!!.alpha(1f).setDuration(180).start()
            panel
                .animate()!!
                .translationY(0f)
                .setDuration(240)
                .setInterpolator(MainActivity.EASE)
                .start()
        }

        if (
            (blurryMode &&
                !videoPlaying &&
                liveBlurHolder[0] == null &&
                android.os.Build.VERSION.SDK_INT >= 30 &&
                svcCtx is android.accessibilityservice.AccessibilityService)
        ) {
            MAIN.postDelayed(revealNow, 85)
            captureLiveScreenBlurAsync(
                svcCtx as android.accessibilityservice.AccessibilityService,
                screenW,
                screenH,
                { blurred ->
                    if (activeRoot !== layer) {
                        if (blurred != null && !blurred.isRecycled()) blurred.recycle()
                        return@captureLiveScreenBlurAsync
                    }
                    if (blurred != null && blurBg != null && !isMostlyBlack(blurred)) {
                        liveBlurHolder[0] = blurred
                        blurBg.setBackgroundColor(Color.TRANSPARENT)
                        blurBg.setImageBitmap(blurred)
                        for (i in cells.indices) {
                            cells.get(i)!!.invalidate()
                        }
                    } else if (blurBg != null) {
                        // Protected / hardware-overlay video captures as black: show the live video
                        // through a soft scrim instead of covering it with a black frame.
                        if (blurred != null) blurred.recycle()
                        blurBg.setImageDrawable(null)
                        blurBg.clearColorFilter()
                        blurBg.setBackground(
                            GradientDrawable(
                                GradientDrawable.Orientation.RIGHT_LEFT,
                                intArrayOf(-0x74000000, 0x4D000000, 0x26000000),
                            )
                        )
                    }
                    revealNow.run()
                },
            )
        } else {
            revealNow.run()
        }
    }

    /** True when the screen is likely showing video (media session / audio playback active). */
    fun isMediaPlaying(c: Context?): Boolean {
        try {
            val am = c!!.getSystemService(Context.AUDIO_SERVICE) as AudioManager?
            if (am != null && am.isMusicActive()) return true
        } catch (ignored: Throwable) {}

        return false
    }

    /** Screenshots of DRM / secure video surfaces come back black. */
    fun isMostlyBlack(b: android.graphics.Bitmap?): Boolean {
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

    private fun createControlTileBg(
        c: Context?,
        radius: Float,
        unit: Float,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
        screenW: Int,
        screenH: Int,
    ): android.graphics.drawable.Drawable {
        val bgSrc =
            if (glassSource != null) glassSource
            else {
                null
            }
        val glass =
            MainActivity.LiquidGlass(radius, 0x24FFFFFF, bgSrc, screenW, screenH, unit)
                .adaptive()
                .darker(0x59)
        glass.lens = dp(unit, 7f).toFloat()
        return glass
    }

    /**
     * Builds the unified Control Panel view used both by [MainActivity.showControlCenter] and the
     * system-wide Accessibility Overlay.
     */
    fun buildControlPanelView(
        c: Context?,
        screenW: Int,
        screenH: Int,
        unit: Float,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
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

    private class MediaControlsHolder(
        val root: LinearLayout?,
        val focusables: List<View?>?,
        val coverIv: ImageView?,
        val titleTv: TextView?,
        val subTv: TextView?,
        val playPauseBtn: ImageView?,
        val isPlayingRef: BooleanArray?,
        val boundRef: Array<MediaWatchService.ActiveMedia?>?,
        val hostCtx: Context?,
        val unit: Float,
    ) {

        fun bind(am: MediaWatchService.ActiveMedia?) {
            if (am == null) return
            boundRef!![0] = am
            isPlayingRef!![0] = am.playing
            titleTv!!.setText(am.title)
            subTv!!.setText(am.subtitle)
            val iconColor = if (playPauseBtn!!.hasFocus()) -0xeeece8 else Color.WHITE
            playPauseBtn.setImageBitmap(
                Glyphs.get(
                    if (am.playing) "media_pause" else "media_play",
                    dp(unit, 15f),
                    iconColor,
                )
            )

            var art: android.graphics.Bitmap? = am.artwork
            if (art == null && am.pkg != null) {
                if (
                    MainActivity.activeInstance != null &&
                        MainActivity.activeInstance!!.sceneHome != null
                ) {
                    for (e in MainActivity.activeInstance!!.all.values) {
                        if (e != null && am.pkg == e.pkg) {
                            art = MainActivity.activeInstance!!.sceneHome!!.getSquareAppIcon(e)
                            break
                        }
                    }
                }
                if (art == null) {
                    art = SceneHome.loadSquareAppLogoAsset(hostCtx, am.pkg)
                }
                if (art == null) {
                    try {
                        val appIcon = hostCtx!!.getPackageManager()!!.getApplicationIcon(am.pkg)
                        if (appIcon != null) {
                            val tmp = MainActivity.AppEntry()
                            tmp.pkg = am.pkg
                            tmp.key = am.pkg
                            tmp.icon = appIcon
                            tmp.color = MainActivity.tintFrom(appIcon)
                            art = SceneHome.buildFullSquareIcon(tmp)
                        }
                    } catch (ignored: Throwable) {}
                }
            }
            if (art != null && !art.isRecycled()) {
                coverIv!!.setBackground(null)
                coverIv.setScaleType(ImageView.ScaleType.FIT_XY)
                coverIv.setImageDrawable(
                    SceneHome.createSmoothSquircleDrawable(
                        art,
                        dp(unit, 10f).toFloat(),
                        1.0f,
                        -0xe3e1da,
                    )
                )
            } else {
                val fallbackBg = GradientDrawable()
                fallbackBg.setCornerRadius(dp(unit, 10f).toFloat())
                fallbackBg.setColor(0x28FFFFFF)
                coverIv!!.setBackground(fallbackBg)
                coverIv.setScaleType(ImageView.ScaleType.CENTER)
                coverIv.setImageBitmap(Glyphs.get("music", dp(unit, 20f), -0x14000001))
            }
        }
    }

    private fun buildMediaControlBar(
        c: Context?,
        panel: FrameLayout?,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        unit: Float,
        screenW: Int,
        screenH: Int,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
    ): MediaControlsHolder {

        val radius = dp(unit, 18f).toFloat()
        val bar = LinearLayout(c)
        bar.setOrientation(LinearLayout.HORIZONTAL)
        bar.setGravity(Gravity.CENTER_VERTICAL)
        bar.setBackground(createControlTileBg(c, radius, unit, glassSource, screenW, screenH))
        bar.setPadding(dp(unit, 8f), dp(unit, 6f), dp(unit, 8f), dp(unit, 6f))
        bar.setClipChildren(false)
        bar.setClipToPadding(false)

        val boundRef = arrayOfNulls<MediaWatchService.ActiveMedia?>(1)
        val isPlayingRef = BooleanArray(1)

        // Left clickable track info area (cover + title + subtitle)
        val infoBtn = LinearLayout(c)
        infoBtn.setOrientation(LinearLayout.HORIZONTAL)
        infoBtn.setGravity(Gravity.CENTER_VERTICAL)
        infoBtn.setFocusable(true)
        infoBtn.setClickable(true)
        infoBtn.setPadding(dp(unit, 4f), dp(unit, 3f), dp(unit, 6f), dp(unit, 3f))

        val infoFocusBg = GradientDrawable()
        infoFocusBg.setCornerRadius(dp(unit, 12f).toFloat())
        infoFocusBg.setColor(-0x8000001)

        val coverIv = ImageView(c)
        val coverSz = dp(unit, 42f)
        infoBtn.addView(coverIv, LinearLayout.LayoutParams(coverSz, coverSz))

        val textCol = LinearLayout(c)
        textCol.setOrientation(LinearLayout.VERTICAL)
        val tclp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        tclp.leftMargin = dp(unit, 8f)

        val titleTv = TextView(c)
        Ui.textSize(titleTv, 12f)
        titleTv.setTypeface(Ui.font(c, "semibold"))
        titleTv.setTextColor(Color.WHITE)
        titleTv.setSingleLine(true)
        titleTv.setEllipsize(TextUtils.TruncateAt.END)
        textCol.addView(titleTv)

        val subTv = TextView(c)
        Ui.textSize(subTv, 10f)
        subTv.setTypeface(Ui.font(c, "regular"))
        subTv.setTextColor(-0x33000001)
        subTv.setSingleLine(true)
        subTv.setEllipsize(TextUtils.TruncateAt.END)
        textCol.addView(subTv)

        infoBtn.addView(textCol, tclp)
        infoBtn.setOnFocusChangeListener({ v, has ->
            infoBtn.setBackground(if (has) infoFocusBg else null)
            titleTv.setTextColor(if (has) -0xeeece8 else Color.WHITE)
            subTv.setTextColor(if (has) -0x4ceeece8 else -0x33000001)
            v!!
                .animate()!!
                .scaleX(if (has) 1.025f else 1f)
                .scaleY(if (has) 1.025f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
        })
        infoBtn.setOnClickListener({ v ->
            dismissAll(c)
            MediaWatchService.openActiveMediaApp(c, boundRef[0])
        })
        bar.addView(infoBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 3 Circular transport buttons: Prev, Play/Pause, Next
        val prevBtn = makeMediaRoundButton(c, unit, 30, 0x22FFFFFF, "media_prev", 13, null)
        prevBtn.setOnClickListener({ v -> MediaWatchService.mediaPrevious(c, boundRef[0]) })

        val playPauseBtn =
            makeMediaRoundButton(c, unit, 34, 0x38FFFFFF, "media_pause", 15, isPlayingRef)
        playPauseBtn.setOnClickListener({ v ->
            val cur = boundRef[0]
            if (cur == null) return@setOnClickListener
            MediaWatchService.mediaPlayPause(c, cur)
            val nextPlaying = !isPlayingRef[0]
            isPlayingRef[0] = nextPlaying
            val colFg = if (playPauseBtn.hasFocus()) -0xeeece8 else Color.WHITE
            playPauseBtn.setImageBitmap(
                Glyphs.get(if (nextPlaying) "media_pause" else "media_play", dp(unit, 15f), colFg)
            )
        })

        val nextBtn = makeMediaRoundButton(c, unit, 30, 0x22FFFFFF, "media_next", 13, null)
        nextBtn.setOnClickListener({ v -> MediaWatchService.mediaNext(c, boundRef[0]) })

        val btnSizes = intArrayOf(30, 34, 30)
        val mediaBtns = arrayOf<ImageView?>(prevBtn, playPauseBtn, nextBtn)
        for (i in mediaBtns.indices) {
            val sz = dp(unit, btnSizes[i].toFloat())
            val blp = LinearLayout.LayoutParams(sz, sz)
            blp.leftMargin = dp(unit, 4f)
            bar.addView(mediaBtns[i], blp)
        }

        val barLp = FrameLayout.LayoutParams(w, h)
        barLp.leftMargin = x
        barLp.topMargin = y
        panel!!.addView(bar, barLp)

        val focusables = ArrayList<View?>()
        focusables.add(infoBtn)
        focusables.add(prevBtn)
        focusables.add(playPauseBtn)
        focusables.add(nextBtn)
        val ppRef = java.lang.ref.WeakReference<View?>(playPauseBtn)
        for (fv in focusables) {
            MEDIA_PLAY_PAUSE_MAP.put(fv, ppRef)
        }
        bar.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                public override fun onViewAttachedToWindow(v: View) {
                    for (fv in focusables) {
                        MEDIA_PLAY_PAUSE_MAP.put(fv, ppRef)
                    }
                }

                public override fun onViewDetachedFromWindow(v: View) {
                    for (fv in focusables) {
                        MEDIA_PLAY_PAUSE_MAP.remove(fv)
                    }
                }
            }
        )

        return MediaControlsHolder(
            bar,
            focusables,
            coverIv,
            titleTv,
            subTv,
            playPauseBtn,
            isPlayingRef,
            boundRef,
            c,
            unit,
        )
    }

    private fun makeMediaRoundButton(
        c: Context?,
        unit: Float,
        sizeDp: Int,
        idleColor: Int,
        fixedGlyph: String?,
        glyphDp: Int,
        isPlayingRef: BooleanArray?,
    ): ImageView {
        val btn = ImageView(c)
        btn.setScaleType(ImageView.ScaleType.CENTER)
        btn.setFocusable(true)
        btn.setClickable(true)
        val idleBg = GradientDrawable()
        idleBg.setShape(GradientDrawable.OVAL)
        idleBg.setColor(idleColor)
        val focusBg = GradientDrawable()
        focusBg.setShape(GradientDrawable.OVAL)
        focusBg.setColor(-0x8000001)
        btn.setBackground(idleBg)
        btn.setImageBitmap(Glyphs.get(fixedGlyph, dp(unit, glyphDp.toFloat()), Color.WHITE))
        btn.setOnFocusChangeListener({ v, has ->
            btn.setBackground(if (has) focusBg else idleBg)
            val g =
                if (isPlayingRef != null) (if (isPlayingRef[0]) "media_pause" else "media_play")
                else fixedGlyph
            btn.setImageBitmap(
                Glyphs.get(g, dp(unit, glyphDp.toFloat()), if (has) -0xeeece8 else Color.WHITE)
            )
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(150)
                .setInterpolator(MainActivity.EASE)
                .start()
        })
        return btn
    }

    private fun makeWeatherPanelTile(
        c: Context?,
        panel: FrameLayout?,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        unit: Float,
        screenW: Int,
        screenH: Int,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
    ): View {

        val radius = dp(unit, 18f).toFloat()
        val idleBg = createControlTileBg(c, radius, unit, glassSource, screenW, screenH)

        val bar = LinearLayout(c)
        bar.setOrientation(LinearLayout.HORIZONTAL)
        bar.setGravity(Gravity.CENTER_VERTICAL)
        bar.setBackground(idleBg)
        bar.setFocusable(true)
        bar.setClickable(true)
        bar.setPadding(dp(unit, 14f), dp(unit, 8f), dp(unit, 14f), dp(unit, 8f))

        // Left half: Current weather
        val leftBox = LinearLayout(c)
        leftBox.setOrientation(LinearLayout.HORIZONTAL)
        leftBox.setGravity(Gravity.CENTER_VERTICAL)

        val curIcon = Weather.WeatherIconView(c)
        leftBox.addView(curIcon, LinearLayout.LayoutParams(dp(unit, 32f), dp(unit, 32f)))

        val leftTexts = LinearLayout(c)
        leftTexts.setOrientation(LinearLayout.VERTICAL)
        val ltlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        ltlp.leftMargin = dp(unit, 8f)

        val curTitleTv = TextView(c)
        Ui.textSize(curTitleTv, 13f)
        curTitleTv.setTypeface(Ui.font(c, "semibold"))
        curTitleTv.setTextColor(Color.WHITE)
        curTitleTv.setSingleLine(true)
        curTitleTv.setEllipsize(TextUtils.TruncateAt.END)
        leftTexts.addView(curTitleTv)

        val curSubTv = TextView(c)
        Ui.textSize(curSubTv, 10f)
        curSubTv.setTypeface(Ui.font(c, "regular"))
        curSubTv.setTextColor(-0x26000001)
        curSubTv.setSingleLine(true)
        curSubTv.setEllipsize(TextUtils.TruncateAt.END)
        leftTexts.addView(curSubTv)

        leftBox.addView(leftTexts, ltlp)
        bar.addView(leftBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Vertical divider
        val div = View(c)
        div.setBackgroundColor(0x2EFFFFFF)
        val dlp = LinearLayout.LayoutParams(Math.max(1, dp(unit, 1f)), dp(unit, 36f))
        dlp.leftMargin = dp(unit, 10f)
        dlp.rightMargin = dp(unit, 10f)
        bar.addView(div, dlp)

        // Right half: Tomorrow's weather
        val rightBox = LinearLayout(c)
        rightBox.setOrientation(LinearLayout.HORIZONTAL)
        rightBox.setGravity(Gravity.CENTER_VERTICAL)

        val tomIcon = Weather.WeatherIconView(c)
        rightBox.addView(tomIcon, LinearLayout.LayoutParams(dp(unit, 28f), dp(unit, 28f)))

        val rightTexts = LinearLayout(c)
        rightTexts.setOrientation(LinearLayout.VERTICAL)
        val rtlp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        rtlp.leftMargin = dp(unit, 8f)

        val tomTitleTv = TextView(c)
        Ui.textSize(tomTitleTv, 11.5f)
        tomTitleTv.setTypeface(Ui.font(c, "semibold"))
        tomTitleTv.setTextColor(Color.WHITE)
        tomTitleTv.setSingleLine(true)
        tomTitleTv.setEllipsize(TextUtils.TruncateAt.END)
        rightTexts.addView(tomTitleTv)

        val tomSubTv = TextView(c)
        Ui.textSize(tomSubTv, 10f)
        tomSubTv.setTypeface(Ui.font(c, "regular"))
        tomSubTv.setTextColor(-0x26000001)
        tomSubTv.setSingleLine(true)
        tomSubTv.setEllipsize(TextUtils.TruncateAt.END)
        rightTexts.addView(tomSubTv)

        rightBox.addView(rightTexts, rtlp)
        bar.addView(rightBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val bindWeatherData = Runnable {
            val d = Weather.cached(c)
            if (d == null) {
                curIcon.setType(Weather.ICON_PARTLY)
                curTitleTv.setText("--°")
                curSubTv.setText(I18n.resourceString(c, R.string.text_weather_updating))
                tomIcon.setType(Weather.ICON_PARTLY)
                tomTitleTv.setText(I18n.resourceString(c, R.string.text_tomorrow_short))
                tomSubTv.setText("--° / --°")
                return@Runnable
            }
            curIcon.setType(Weather.iconType(d.code))
            val citySuffix =
                if ((d.place != null && !d.place!!.isEmpty())) (" · " + d.place!!) else ""
            curTitleTv.setText(Weather.formatTemp(c, d.temp) + citySuffix)
            curSubTv.setText(Weather.codeText(c, d.code))

            if (d.days != null && d.days.size > 1 && d.days.get(1) != null) {
                val tm = d.days.get(1)
                tomIcon.setType(Weather.iconType(tm!!.code))
                tomTitleTv.setText(
                    (I18n.resourceString(c, R.string.text_tomorrow_short) +
                        "  " +
                        Weather.formatTemp(c, tm.max) +
                        "/" +
                        Weather.formatTemp(c, tm.min))
                )
                tomSubTv.setText(Weather.codeText(c, tm.code))
            } else {
                tomIcon.setType(Weather.iconType(d.code))
                tomTitleTv.setText(I18n.resourceString(c, R.string.text_tomorrow_short))
                tomSubTv.setText(Weather.codeText(c, d.code))
            }
        }
        bindWeatherData.run()
        if (Weather.cached(c) == null) {
            Weather.refresh(c!!, false, { MAIN.post(bindWeatherData) })
        }

        val whiteFocus = GradientDrawable()
        whiteFocus.setCornerRadius(radius)
        whiteFocus.setColor(-0x8000001)

        bar.setOnFocusChangeListener({ v, has ->
            bar.setBackground(if (has) whiteFocus else idleBg)
            curTitleTv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            curSubTv.setTextColor(if (has) -0x4ceeeeec else -0x26000001)
            tomTitleTv.setTextColor(if (has) -0xeeeeec else Color.WHITE)
            tomSubTv.setTextColor(if (has) -0x4ceeeeec else -0x26000001)
            div.setBackgroundColor(if (has) 0x26111114 else 0x2EFFFFFF)
            v!!
                .animate()!!
                .scaleX(if (has) 1.035f else 1f)
                .scaleY(if (has) 1.035f else 1f)
                .setDuration(180)
                .setInterpolator(MainActivity.LIFT)
                .start()
        })

        bar.setOnClickListener({ v ->
            dismissAll(c)
            openFiveDayWeather(c)
        })

        val lp = FrameLayout.LayoutParams(w, h)
        lp.leftMargin = x
        lp.topMargin = y
        panel!!.addView(bar, lp)
        return bar
    }

    fun dismissWeatherOverlay() {
        if (weatherOverlayRoot != null && weatherOverlayWm != null) {
            val r = weatherOverlayRoot
            val wm = weatherOverlayWm
            weatherOverlayRoot = null
            weatherOverlayWm = null
            try {
                wm!!.removeViewImmediate(r)
            } catch (ignored: Exception) {}
        }
    }

    fun openFiveDayWeather(c: Context?) {
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            MainActivity.activeInstance!!.runOnUiThread({
                MainActivity.activeInstance!!.showWeather()
            })
            return
        }
        if (showWeatherOverlay(c)) {
            return
        }
        val i =
            Intent(c, MainActivity::class.java)
                .putExtra("panel", "weather")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        try {
            c!!.startActivity(i)
        } catch (ignored: Exception) {}
    }

    fun showWeatherOverlay(c: Context?): Boolean {
        AllAppsOverlay.dismiss()
        dismiss()
        dismissWeatherOverlay()
        val hostCtx =
            if (PowerService.instance != null) PowerService.instance
            else (if (c is android.app.Activity) c else null)
        if (hostCtx == null) return false
        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) return false
        val screen = Ui.screen(hostCtx)
        val screenW = screen.x
        val screenH = screen.y
        val u = Ui.unit(hostCtx)

        val layer =
            object : FrameLayout(hostCtx) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(hostCtx, ev!!)
                    val k = ev.getKeyCode()
                    if (
                        (k == KeyEvent.KEYCODE_BACK ||
                            k == KeyEvent.KEYCODE_ESCAPE ||
                            k == KeyEvent.KEYCODE_DPAD_CENTER ||
                            k == KeyEvent.KEYCODE_ENTER)
                    ) {
                        if (ev.getAction() == KeyEvent.ACTION_UP) dismissWeatherOverlay()
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        layer.setClickable(true)
        layer.setClipChildren(false)
        layer.setOnClickListener({ v -> dismissWeatherOverlay() })

        val shade = View(hostCtx)
        shade.setBackground(
            GradientDrawable(
                GradientDrawable.Orientation.RIGHT_LEFT,
                intArrayOf(-0x5a000000, 0x4D000000, 0x00000000),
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

        val panel = WeatherView(hostCtx, true, u)
        val glass =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isBlurryBgMode(hostCtx)) intArrayOf(-0x15ddd9cc, -0x21e9e6dc)
                else intArrayOf(-0x6bedebe2, -0x7ff1efe8),
            )
        glass.setCornerRadius(dp(u, 26f).toFloat())
        glass.setStroke(Math.max(1, dp(u, 1f)), 0x38FFFFFF)
        panel.setBackground(glass)
        panel.setFocusable(true)
        val cached = Weather.cached(hostCtx)
        if (cached != null) panel.setData(cached)

        val plp =
            FrameLayout.LayoutParams(
                dp(u, WeatherView.FULL_W),
                dp(u, WeatherView.FULL_H),
                Gravity.TOP or Gravity.END,
            )
        plp.topMargin = dp(u, 24f)
        plp.rightMargin = dp(u, 62f)
        layer.addView(panel, plp)

        val winType =
            if ((hostCtx is PowerService)) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
        var flags =
            (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                winType,
                flags,
                PixelFormat.TRANSLUCENT,
            )
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(u, 36f))
            } catch (ignored: Throwable) {}
        }
        try {
            wm.addView(layer, wlp)
            weatherOverlayWm = wm
            weatherOverlayRoot = layer
            layer.setAlpha(0f)
            panel.setTranslationY((-dp(u, 10f)).toFloat())
            layer.animate()!!.alpha(1f).setDuration(200).start()
            panel
                .animate()!!
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(MainActivity.EASE)
                .start()
            panel.requestFocus()
            Weather.refresh(
                hostCtx,
                false,
                {
                    MAIN.post({
                        val nd = Weather.cached(hostCtx)
                        if (nd != null && panel.isAttachedToWindow()) panel.setData(nd)
                    })
                },
            )
            return true
        } catch (e: Exception) {
            return false
        }
    }

    private fun makeTile(
        c: Context?,
        panel: FrameLayout?,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        unit: Float,
        screenW: Int,
        screenH: Int,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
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

    private fun moveFocusInOverlay(c: Context?, keyCode: Int) {
        if (activeCells == null || activeCells.isEmpty()) return
        var cur: View? = null
        for (v in activeCells) {
            if (v!!.isFocused()) {
                cur = v
                break
            }
        }
        if (cur == null) {
            activeCells.get(0)!!.requestFocus()
            return
        }
        val a = IntArray(2)
        cur.getLocationOnScreen(a)
        val ax = a[0] + cur.getWidth() / 2f
        val ay = a[1] + cur.getHeight() / 2f
        var best: View? = null
        var bestScore = java.lang.Float.MAX_VALUE
        for (v in activeCells) {
            if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
            val b = IntArray(2)
            v.getLocationOnScreen(b)
            val dx = b[0] + v.getWidth() / 2f - ax
            val dy = b[1] + v.getHeight() / 2f - ay
            val main: Float
            val cross: Float
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    main = -dx
                    cross = dy
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    main = dx
                    cross = dy
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    main = -dy
                    cross = dx
                }
                else -> {
                    main = dy
                    cross = dx
                }
            }
            if (main <= 8) continue
            val score = main + Math.abs(cross) * 2.2f
            if (score < bestScore) {
                bestScore = score
                best = v
            }
        }
        if (best == null && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            best = findBottomRowClosest(activeCells, cur, ax, dp(Ui.unit(c), 24f).toFloat())
        }
        best = redirectMediaEntry(cur, best)
        if (best != null) best.requestFocus()
    }

    fun redirectMediaEntry(from: View?, target: View?): View? {
        if (target == null) return null
        val targetRef = MEDIA_PLAY_PAUSE_MAP.get(target)
        val playPause = if (targetRef != null) targetRef.get() else null
        if (playPause == null) return target
        val fromRef = if (from != null) MEDIA_PLAY_PAUSE_MAP.get(from) else null
        if (fromRef != null && fromRef.get() === playPause) return target
        if (playPause.isAttachedToWindow() && playPause.isShown()) return playPause
        return target
    }

    fun findBottomRowClosest(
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

    // ---------------------------------------------------------------- Live States & Actions

    fun wifiState(c: Context?): String? {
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

    fun bluetoothState(c: Context?): String? {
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

    fun memoryUsed(c: Context): Float {
        val am = c.getSystemService(ActivityManager::class.java)
        val mi = ActivityManager.MemoryInfo()
        am!!.getMemoryInfo(mi)
        return if (mi.totalMem > 0) 1f - mi.availMem / mi.totalMem.toFloat() else 0f
    }

    fun memoryState(c: Context): String? {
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

    private fun formatRamBytes(bytes: Long): String {
        var bytes = bytes
        if (bytes < 0L) bytes = 0L
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0)
        }
        return (bytes / (1024L * 1024L)).toString() + " MB"
    }

    private fun isProtectedSystemPackage(pkg: String?, selfPkg: String?): Boolean {
        if (pkg == null || pkg.isEmpty() || pkg == selfPkg) return true
        if (PowerService.isTransientOverlayOrIme(pkg)) return true
        return ("com.google.android.gms" == pkg ||
            "com.google.android.gsf" == pkg ||
            pkg.startsWith("com.android.providers."))
    }

    /**
     * Identifies the external foreground app running underneath the system-wide Control Panel
     * overlay so memory cleanup does NOT stop the app the user is currently using. Returns `null`
     * when the user is on our own launcher / settings screen.
     */
    fun getProtectedForegroundApp(c: Context?): String? {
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

    private fun getProtectedForegroundAppFromSystem(c: Context?): String? {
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

    private class ControlRamRingView(c: Context?, unit: Float) : View(c) {
        private val trackPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val arcPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val arcRect = android.graphics.RectF()
        private var progress = 0f
        private var focusedLightBg = false
        private var anim: android.animation.ValueAnimator? = null

        init {
            val stroke = Math.max(2f, unit * 3.6f)
            trackPaint.setStyle(android.graphics.Paint.Style.STROKE)
            trackPaint.setStrokeWidth(stroke)

            arcPaint.setStyle(android.graphics.Paint.Style.STROKE)
            arcPaint.setStrokeWidth(stroke)
            arcPaint.setStrokeCap(android.graphics.Paint.Cap.ROUND)

            textPaint.setTextAlign(android.graphics.Paint.Align.CENTER)
            textPaint.setTypeface(Ui.font(c, "semibold"))
            textPaint.setTextSize(
                android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                    9.5f,
                    c!!.getResources()!!.getDisplayMetrics(),
                )
            )
            updateColors()
        }

        fun setFocusedLightBg(focused: Boolean) {
            if (focusedLightBg == focused) return
            focusedLightBg = focused
            updateColors()
            invalidate()
        }

        fun setProgress(target: Float, animate: Boolean) {
            val clamped = Math.max(0f, Math.min(1f, target))
            if (Math.abs(clamped - progress) < 0.005f) {
                return
            }
            if (anim != null) {
                anim!!.cancel()
                anim = null
            }
            if (!animate) {
                progress = clamped
                updateColors()
                invalidate()
                return
            }
            anim = android.animation.ValueAnimator.ofFloat(progress, clamped)
            anim!!.setDuration(420L)
            anim!!.addUpdateListener({ a ->
                progress = (a.getAnimatedValue() as Float?)!!
                updateColors()
                invalidate()
            })
            anim!!.start()
        }

        protected override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            if (anim != null) {
                anim!!.cancel()
                anim = null
            }
        }

        private fun updateColors() {
            trackPaint.setColor(if (focusedLightBg) 0x26111114 else 0x35FFFFFF)
            textPaint.setColor(if (focusedLightBg) -0xeeeeec else Color.WHITE)
            if (progress > 0.85f) {
                arcPaint.setColor(if (focusedLightBg) -0x23d9da else -0x78e8f)
            } else if (progress > 0.70f) {
                arcPaint.setColor(if (focusedLightBg) -0x2688fa else -0x440dc)
            } else {
                arcPaint.setColor(if (focusedLightBg) -0xfa6997 else -0xcb2c67)
            }
        }

        protected override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val w = getWidth()
            val h = getHeight()
            if (w <= 0 || h <= 0) return
            val pad = trackPaint.getStrokeWidth() * 0.65f + 1f
            val size = Math.min(w, h) - pad * 2f
            val left = (w - size) * 0.5f
            val top = (h - size) * 0.5f
            arcRect.set(left, top, left + size, top + size)
            canvas.drawOval(arcRect, trackPaint)
            canvas.drawArc(arcRect, -90f, Math.max(6f, 360f * progress), false, arcPaint)
            val pct = Math.round(progress * 100f).toString() + "%"
            val fm = textPaint.getFontMetrics()
            val textY = h * 0.5f - (fm!!.ascent + fm.descent) * 0.5f
            canvas.drawText(pct, w * 0.5f, textY, textPaint)
        }
    }

    /**
     * Circular RAM gauge tile matching the Home RAM Cleanup widget: short tap cleans RAM right in
     * place; long-press (Hold OK) opens Recent Apps.
     */
    private fun makeMemoryRingTile(
        c: Context?,
        panel: FrameLayout,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        unit: Float,
        screenW: Int,
        screenH: Int,
        glassSource: MainActivity.LiquidGlass.Backdrop?,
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

    fun interface CleanCallback {
        fun onCleaned(freedMb: Long)
    }

    fun cleanMemoryWithCallback(c: Context, protectForeground: Boolean, cb: CleanCallback?) {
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

    fun cleanMemory(c: Context?) {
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

    fun dndState(c: Context): String? {
        val nm = c.getSystemService(NotificationManager::class.java)
        return if (
            nm!!.getCurrentInterruptionFilter() > NotificationManager.INTERRUPTION_FILTER_ALL
        )
            I18n.resourceString(c, R.string.status_on)
        else I18n.resourceString(c, R.string.status_off)
    }

    fun toggleDnd(c: Context?) {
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

    fun audioState(c: Context): String? {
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

    fun timerState(c: Context?): String? {
        val left = SleepReceiver.timerLeft(c!!)
        return if (left > 0) left.toString() + I18n.resourceString(c, R.string.text_min_left)
        else I18n.resourceString(c, R.string.status_off)
    }

    fun cycleSleepTimer(c: Context?) {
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

    fun getBgMode(c: Context?): String {
        if (c == null) return BG_MODE_BLURRY
        val m = cpPrefs(c)!!.getString("cp_bg_mode", BG_MODE_BLURRY)
        return if (BG_MODE_TRANSPARENT == m) BG_MODE_TRANSPARENT else BG_MODE_BLURRY
    }

    fun setBgMode(c: Context?, mode: String?) {
        if (c == null) return
        cpPrefs(c)!!
            .edit()!!
            .putString(
                "cp_bg_mode",
                if (BG_MODE_TRANSPARENT == mode) BG_MODE_TRANSPARENT else BG_MODE_BLURRY,
            )!!
            .apply()
    }

    fun cycleBgMode(c: Context?): String {
        val next = if (isBlurryBgMode(c)) BG_MODE_TRANSPARENT else BG_MODE_BLURRY
        setBgMode(c, next)
        return next
    }

    fun isBlurryBgMode(c: Context?): Boolean {
        return BG_MODE_BLURRY == getBgMode(c)
    }

    fun getBgModeLabel(c: Context?): String? {
        return if (isBlurryBgMode(c)) I18n.resourceString(c, R.string.text_cp_bg_blurry)
        else I18n.resourceString(c, R.string.text_cp_bg_transparent)
    }

    class ControlPanelItem(val key: String?, val titleResource: Int)

    fun cpPrefs(c: Context): android.content.SharedPreferences? {
        return c.getSharedPreferences(PREFS_CP, Context.MODE_PRIVATE)
    }

    fun getItemTitle(c: Context?, itemKey: String?): String? {
        for (item in ALL_CP_ITEMS) {
            if (item!!.key == itemKey) {
                return I18n.resourceString(c, item.titleResource)
            }
        }
        return itemKey
    }

    fun isItemEnabled(c: Context?, itemKey: String?): Boolean {
        if (c == null || itemKey == null) return true
        return cpPrefs(c)!!.getBoolean("item_enabled_" + itemKey, true)
    }

    fun setItemEnabled(c: Context?, itemKey: String?, enabled: Boolean) {
        if (c == null || itemKey == null) return
        cpPrefs(c)!!.edit()!!.putBoolean("item_enabled_" + itemKey, enabled)!!.apply()
    }

    fun getHiddenNotificationPackages(c: Context?): MutableSet<String?> {
        if (c == null) return mutableSetOf<String?>()
        val saved = cpPrefs(c)!!.getStringSet(KEY_NOTIF_HIDDEN_PKGS, emptySet<String?>())
        return if (saved != null) java.util.HashSet<String?>(saved)
        else java.util.HashSet<String?>()
    }

    fun isNotificationAppHidden(c: Context?, pkg: String?): Boolean {
        return pkg != null && !pkg.isEmpty() && getHiddenNotificationPackages(c).contains(pkg)
    }

    fun setNotificationAppHidden(c: Context?, pkg: String?, hidden: Boolean) {
        if (c == null || pkg == null || pkg.isEmpty()) return
        val next = getHiddenNotificationPackages(c)
        if (hidden) next.add(pkg) else next.remove(pkg)
        cpPrefs(c)!!.edit()!!.putStringSet(KEY_NOTIF_HIDDEN_PKGS, next)!!.apply()
        MediaWatchService.notifyNotificationsChanged()
    }

    fun clearHiddenNotificationPackages(c: Context?) {
        if (c == null) return
        cpPrefs(c)!!.edit()!!.remove(KEY_NOTIF_HIDDEN_PKGS)!!.apply()
        MediaWatchService.notifyNotificationsChanged()
    }

    fun isAmbientLockScreenMode(c: Context?): Boolean {
        if (c == null) return false
        return AMBIENT_MODE_LOCK_SCREEN ==
            cpPrefs(c)!!.getString("ambient_mode_type", AMBIENT_MODE_DEFAULT)
    }

    fun setAmbientLockScreenMode(c: Context?, lockScreen: Boolean) {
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

    fun getPowerModeType(c: Context?): String? {
        if (c == null) return POWER_MODE_DEFAULT
        return cpPrefs(c)!!.getString("power_mode_type", POWER_MODE_DEFAULT)
    }

    fun setPowerModeType(c: Context?, mode: String?) {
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

    fun isPowerNativeMenuMode(c: Context?): Boolean {
        return POWER_MODE_NATIVE_MENU == getPowerModeType(c)
    }

    fun setPowerNativeMenuMode(c: Context?, nativeMenu: Boolean) {
        setPowerModeType(c, if (nativeMenu) POWER_MODE_NATIVE_MENU else POWER_MODE_DEFAULT)
    }

    fun hasCustomAction(c: Context?, key: String?): Boolean {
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

    fun getCustomPkg(c: Context?, key: String?): String? {
        return cpPrefs(c!!)!!.getString(key!! + "_pkg", "")
    }

    fun getCustomCls(c: Context?, key: String?): String? {
        return cpPrefs(c!!)!!.getString(key!! + "_cls", "")
    }

    private fun getPowerTileSubtitle(c: Context?): String? {
        val pm = getPowerModeType(c)
        if (POWER_MODE_NATIVE_MENU == pm) return I18n.resourceString(c, R.string.text_power_menu)
        if (POWER_MODE_REBOOT == pm) return I18n.resourceString(c, R.string.cp_power_mode_reboot)
        if (POWER_MODE_SHUTDOWN == pm)
            return I18n.resourceString(c, R.string.cp_power_mode_shutdown)
        if (hasCustomAction(c, ACTION_POWER)) return getActionSummary(c, ACTION_POWER)
        return I18n.resourceString(c, R.string.text_screen_off)
    }

    fun getActionSummary(c: Context?, key: String?): String? {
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

    fun setCustomAction(c: Context?, key: String?, pkg: String?, cls: String?, label: String?) {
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

    fun clearCustomAction(c: Context?, key: String?) {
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

    fun clearAllCustomActions(c: Context?) {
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
    fun launchCustomAction(c: Context?, key: String?): Boolean {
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

    fun openWifiSettings(c: Context?) {
        if (launchCustomAction(c, ACTION_WIFI)) return
        startExternal(c!!, Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_SETTINGS))
    }

    /**
     * Opens Bluetooth or Remotes & Accessories / Connected Devices settings on Android TV / Google
     * TV.
     */
    fun openBluetoothSettings(c: Context?) {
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

    fun openSoundSettings(c: Context?) {
        if (launchCustomAction(c, ACTION_SOUND)) return
        startExternal(
            c!!,
            Intent("android.settings.SOUND_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS),
        )
    }

    fun openInputs(c: Context?, defaultFallback: Runnable?) {
        if (launchCustomAction(c, ACTION_INPUTS)) return
        if (defaultFallback != null) defaultFallback.run()
    }

    // ---------------------------------------------------------------- Settings Gear Popup Overlay
    // (Feature 8 & 10)

    fun showSettingsGearPopupOverlay(c: Context?) {
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            MainActivity.activeInstance!!.runOnUiThread({
                MainActivity.activeInstance!!.showSettingsSheet()
            })
            return
        }
        val svc = PowerService.instance
        if (svc == null) {
            startExternal(c!!, Intent(c, SettingsActivity::class.java))
            return
        }
        val wm = svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) {
            startExternal(c!!, Intent(c, SettingsActivity::class.java))
            return
        }
        val u = Ui.unit(svc)
        val rootRef = arrayOfNulls<FrameLayout?>(1)
        val rows = ArrayList<View?>()
        val closeSheet = Runnable {
            if (rootRef[0] != null) {
                try {
                    wm.removeViewImmediate(rootRef[0])
                } catch (ignored: Exception) {}

                rootRef[0] = null
            }
        }

        val backdrop =
            object : FrameLayout(svc) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(svc, ev!!)
                    if (
                        ev.getKeyCode() == KeyEvent.KEYCODE_BACK ||
                            ev.getKeyCode() == KeyEvent.KEYCODE_ESCAPE
                    ) {
                        if (ev.getAction() == KeyEvent.ACTION_UP) closeSheet.run()
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        backdrop.setBackgroundColor(if (isBlurryBgMode(svc)) 0x66000000 else 0x33000000)
        backdrop.setClickable(true)
        backdrop.setOnClickListener({ v -> closeSheet.run() })
        rootRef[0] = backdrop

        val card = LinearLayout(svc)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClipChildren(true)
        card.setClipToPadding(true)
        val pad = dp(u, 8f)
        card.setPadding(pad, pad, pad, pad)
        val sbg =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isBlurryBgMode(svc)) intArrayOf(-0x12dbdfd8, -0x19e5e8e2)
                else intArrayOf(-0x37e3e7e2, -0x47e9ebe6),
            )
        sbg.setCornerRadius(dp(u, 18f).toFloat())
        sbg.setStroke(Math.max(1, dp(u, 1f)), 0x38FFFFFF)
        card.setBackground(sbg)

        val btnHomeSettings =
            makeOverlayGearOptionRow(
                svc,
                u,
                "sliders",
                I18n.resourceString(svc, R.string.text_home_settings_2f49b8),
                I18n.resourceString(svc, R.string.text_language_weather_scenes_apps_and_people),
                {
                    closeSheet.run()
                    startExternal(svc, Intent(svc, SettingsActivity::class.java))
                },
            )
        card.addView(btnHomeSettings)
        rows.add(btnHomeSettings)

        val btnTvSettings =
            makeOverlayGearOptionRow(
                svc,
                u,
                "gear",
                I18n.resourceString(svc, R.string.text_tv_settings_95b137),
                I18n.resourceString(svc, R.string.text_wi_fi_picture_sound_and_the_rest_of_the),
                {
                    closeSheet.run()
                    startExternal(svc, Intent(Settings.ACTION_SETTINGS))
                },
            )
        val tvlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        tvlp.topMargin = dp(u, 2f)
        card.addView(btnTvSettings, tvlp)
        rows.add(btnTvSettings)

        if (CustomMedia.isRedditWallpaperActiveOnCurrentLook(svc)) {
            val btnNextWall =
                makeOverlayGearOptionRow(
                    svc,
                    u,
                    "refresh",
                    I18n.resourceString(svc, R.string.text_next_wallpaper_b7a1c2),
                    I18n.resourceString(svc, R.string.text_skip_to_the_next_reddit_wallpaper),
                    {
                        closeSheet.run()
                        Toast.makeText(
                                svc,
                                I18n.resourceString(
                                    svc,
                                    R.string.text_loading_next_reddit_wallpaper,
                                ),
                                Toast.LENGTH_SHORT,
                            )!!
                            .show()
                        CustomMedia.skipToNextRedditWallpaperOnCurrentLook(svc, null)
                    },
                )
            val nwlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            nwlp.topMargin = dp(u, 2f)
            card.addView(btnNextWall, nwlp)
            rows.add(btnNextWall)
        }

        for (i in rows.indices) {
            val idx = i
            val r = rows.get(i)
            r!!.setOnKeyListener({ v, kc, ev ->
                if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                    rows.get((idx - 1 + rows.size) % rows.size)!!.requestFocus()
                    return@setOnKeyListener true
                }
                if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                    rows.get((idx + 1) % rows.size)!!.requestFocus()
                    return@setOnKeyListener true
                }
                false
            })
        }

        val slp =
            FrameLayout.LayoutParams(
                dp(u, 330f),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        backdrop.addView(card, slp)

        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (isBlurryBgMode(svc) && android.os.Build.VERSION.SDK_INT >= 31) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT,
            )
        if (isBlurryBgMode(svc) && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(u, 32f))
            } catch (ignored: Throwable) {}
        }
        OverlayTree.install(backdrop)
        wm.addView(backdrop, wlp)
        backdrop.setAlpha(0f)
        card.setScaleX(0.94f)
        card.setScaleY(0.94f)
        backdrop.animate()!!.alpha(1f).setDuration(180).start()
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(MainActivity.LIFT)
            .start()
        btnHomeSettings.requestFocus()
    }

    private fun makeOverlayGearOptionRow(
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

    fun toggleInputsOverlay(c: Context?) {
        if (isInputsOverlayShowing) {
            dismissInputsOverlay()
            return
        }
        showInputsOverlay(c)
    }

    @JvmOverloads
    fun showSearchOverlay(
        c: Context?,
        query: String? = null,
        blur: android.graphics.Bitmap? = null,
    ) {
        if (c == null) return
        AllAppsOverlay.dismiss()
        dismiss()
        dismissInputsOverlay()
        RecentAppsOverlay.dismiss()
        if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed) {
            val main = MainActivity.activeInstance
            main!!.runOnUiThread({ main.showSearch(query) })
            return
        }
        val appCtx = c.getApplicationContext()
        val validBlur = if ((blur != null && !blur.isRecycled())) blur else null
        if (
            (validBlur == null &&
                PowerService.instance != null &&
                android.os.Build.VERSION.SDK_INT >= 30 &&
                isBlurryBgMode(c) &&
                !isMediaPlaying(c))
        ) {
            val sz = Ui.screen(PowerService.instance!!)
            val launched = booleanArrayOf(false)
            val launchNow = Runnable {
                if (launched[0]) return@Runnable
                launched[0] = true
                launchSearchOverlayActivity(appCtx, query, null)
            }
            MAIN.postDelayed(launchNow, 160)
            captureLiveScreenBlurAsync(
                PowerService.instance,
                sz.x,
                sz.y,
                { captured ->
                    if (launched[0]) {
                        if (captured != null) captured.recycle()
                        return@captureLiveScreenBlurAsync
                    }
                    launched[0] = true
                    MAIN.removeCallbacks(launchNow)
                    val usable =
                        if ((captured != null && !isMostlyBlack(captured))) captured else null
                    if (captured != null && usable == null) captured.recycle()
                    launchSearchOverlayActivity(appCtx, query, usable)
                },
            )
            return
        }
        launchSearchOverlayActivity(appCtx, query, validBlur)
    }

    private fun launchSearchOverlayActivity(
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

    fun toggleSearchOverlay(c: Context?) {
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

    fun dismissInputsOverlay() {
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

    private fun makeFallbackInput(id: String?, label: String?, type: Int): Inputs.Input {
        val `in` = Inputs.Input()
        `in`.id = id
        `in`.label = label
        `in`.type = type
        `in`.passthrough = "tv_channels" != id
        `in`.disconnected = false
        return `in`
    }

    fun showInputsOverlay(c: Context?) {
        AllAppsOverlay.dismiss()
        dismiss()
        dismissInputsOverlay()
        val hostCtx =
            if (PowerService.instance != null) PowerService.instance
            else
                (if (MainActivity.activeInstance != null && MainActivity.activeInstance!!.resumed)
                    MainActivity.activeInstance
                else c)
        if (!(hostCtx is PowerService) && !(hostCtx is android.app.Activity)) {
            val i =
                Intent(c, MainActivity::class.java)
                    .putExtra("panel", "inputs")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            try {
                c!!.startActivity(i)
            } catch (ignored: Exception) {}

            return
        }

        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) return
        val screen = Ui.screen(hostCtx)
        val screenW = screen.x
        val screenH = screen.y
        val u = Ui.unit(hostCtx)

        val layer =
            object : FrameLayout(hostCtx) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(hostCtx, ev!!)
                    val k = ev.getKeyCode()
                    val down = ev.getAction() == KeyEvent.ACTION_DOWN
                    if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
                        if (!down) dismissInputsOverlay()
                        return true
                    }
                    if (
                        (k == KeyEvent.KEYCODE_DPAD_UP ||
                            k == KeyEvent.KEYCODE_DPAD_DOWN ||
                            k == KeyEvent.KEYCODE_DPAD_LEFT ||
                            k == KeyEvent.KEYCODE_DPAD_RIGHT)
                    ) {
                        if (down) moveFocusInCellList(inputsOverlayCells, k)
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        layer.setClickable(true)
        layer.setClipChildren(false)
        layer.setOnClickListener({ v -> dismissInputsOverlay() })

        val shade = View(hostCtx)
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

        val list = ArrayList<Inputs.Input?>(Inputs.list(hostCtx))
        if (list.isEmpty()) {
            // Direct hardware/passthrough fallbacks so inputs work with the exact same UI even when
            // Google TV Launcher is disabled
            list.add(
                makeFallbackInput(
                    "com.droidlogic.tvinput/.services.Hdmi1InputService/HW5",
                    "HDMI 1",
                    android.media.tv.TvInputInfo.TYPE_HDMI,
                )
            )
            list.add(
                makeFallbackInput(
                    "com.droidlogic.tvinput/.services.Hdmi2InputService/HW6",
                    "HDMI 2",
                    android.media.tv.TvInputInfo.TYPE_HDMI,
                )
            )
            list.add(
                makeFallbackInput(
                    "com.droidlogic.tvinput/.services.Hdmi3InputService/HW7",
                    "HDMI 3",
                    android.media.tv.TvInputInfo.TYPE_HDMI,
                )
            )
            list.add(
                makeFallbackInput(
                    "com.droidlogic.tvinput/.services.Hdmi4InputService/HW8",
                    "HDMI 4",
                    android.media.tv.TvInputInfo.TYPE_HDMI,
                )
            )
            list.add(
                makeFallbackInput(
                    "tv_channels",
                    I18n.resourceString(hostCtx, R.string.text_channels),
                    android.media.tv.TvInputInfo.TYPE_TUNER,
                )
            )
            list.add(
                makeFallbackInput(
                    "com.droidlogic.tvinput/.services.Av1InputService/HW1",
                    "AV",
                    android.media.tv.TvInputInfo.TYPE_COMPOSITE,
                )
            )
        }

        val col = dp(u, 141f)
        val gap = dp(u, 13f)
        val cap = (col - gap) / 2
        val top = dp(u, 26f)

        val panel = FrameLayout(hostCtx)
        panel.setClipChildren(false)

        val title = TextView(hostCtx)
        Ui.textSize(title, 13f)
        title.setTypeface(Ui.font(hostCtx, "semibold"))
        title.setTextColor(-0x40000001)
        title.setShadowLayer(dp(u, 8f).toFloat(), 0f, dp(u, 2f).toFloat(), -0x4d000000)
        title.setText(I18n.resourceString(hostCtx, R.string.text_inputs))
        panel.addView(
            title,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(u, 20f)),
        )

        val glassSrc =
            if (
                ((isBlurryBgMode(hostCtx) &&
                    MainActivity.activeInstance != null &&
                    MainActivity.activeInstance!!.resumed))
            )
                MainActivity.activeInstance!!.glassSource
            else null

        val cells = ArrayList<View?>()
        for (i in list.indices) {
            val `in` = list.get(i)
            val x = (i % 2) * (col + gap)
            val y = top + (i / 2) * (cap + gap)
            val st =
                if (`in`!!.disconnected)
                    Status { I18n.resourceString(hostCtx, R.string.text_not_connected_ebd8d2) }
                else null
            val tile =
                makeTile(
                    hostCtx,
                    panel,
                    x,
                    y,
                    col,
                    cap,
                    u,
                    screenW,
                    screenH,
                    glassSrc,
                    Inputs.glyph(`in`),
                    `in`.label,
                    st,
                    { v ->
                        dismissInputsOverlay()
                        if (!Inputs.open(hostCtx, `in`)) {
                            switchInputFallback(hostCtx, `in`.id, `in`.label)
                        }
                    },
                )
            cells.add(tile)
        }

        val rowsCount = (list.size + 1) / 2
        val plp =
            FrameLayout.LayoutParams(
                2 * col + gap,
                top + rowsCount * cap + Math.max(0, rowsCount - 1) * gap,
                Gravity.TOP or Gravity.END,
            )
        plp.topMargin = dp(u, 72f)
        plp.rightMargin = dp(u, 62f)
        layer.addView(panel, plp)

        val winType =
            if ((hostCtx is PowerService)) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
        var flags =
            (WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                winType,
                flags,
                PixelFormat.TRANSLUCENT,
            )
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(u, 28f))
            } catch (ignored: Throwable) {}
        }
        try {
            OverlayTree.install(layer)
            wm.addView(layer, wlp)
            inputsOverlayWm = wm
            inputsOverlayRoot = layer
            inputsOverlayCells = cells
            layer.setAlpha(0f)
            panel.setTranslationY((-dp(u, 10f)).toFloat())
            layer.animate()!!.alpha(1f).setDuration(200).start()
            panel
                .animate()!!
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(MainActivity.EASE)
                .start()
            if (!cells.isEmpty()) cells.get(0)!!.requestFocus()
        } catch (ignored: Exception) {}
    }

    private fun moveFocusInCellList(cellList: List<View?>?, keyCode: Int) {
        if (cellList == null || cellList.isEmpty()) return
        var cur: View? = null
        for (v in cellList) {
            if (v!!.isFocused()) {
                cur = v
                break
            }
        }
        if (cur == null) {
            cellList.get(0)!!.requestFocus()
            return
        }
        val a = IntArray(2)
        cur.getLocationOnScreen(a)
        val ax = a[0] + cur.getWidth() * cur.getScaleX() / 2f
        val ay = a[1] + cur.getHeight() * cur.getScaleY() / 2f
        val curH = cur.getHeight() * cur.getScaleY()
        val horiz =
            (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)

        if (horiz) {
            val goLeft = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT)
            var sameRowBest: View? = null
            var bestDx = java.lang.Float.MAX_VALUE
            for (v in cellList) {
                if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
                val b = IntArray(2)
                v.getLocationOnScreen(b)
                val bx = b[0] + v.getWidth() * v.getScaleX() / 2f
                val by = b[1] + v.getHeight() * v.getScaleY() / 2f
                val vh = v.getHeight() * v.getScaleY()
                if (Math.abs(by - ay) >= Math.max(curH, vh) * 0.55f) continue
                val dx = if (goLeft) (ax - bx) else (bx - ax)
                if (dx > 8f && dx < bestDx) {
                    bestDx = dx
                    sameRowBest = v
                }
            }
            if (sameRowBest != null) {
                sameRowBest.requestFocus()
            }
            return
        }

        var best: View? = null
        var bestScore = java.lang.Float.MAX_VALUE
        for (v in cellList) {
            if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
            val b = IntArray(2)
            v.getLocationOnScreen(b)
            val dx = b[0] + v.getWidth() * v.getScaleX() / 2f - ax
            val dy = b[1] + v.getHeight() * v.getScaleY() / 2f - ay
            val main = if ((keyCode == KeyEvent.KEYCODE_DPAD_UP)) -dy else dy
            if (main <= 8f) continue
            val score = main + Math.abs(dx) * 2.2f
            if (score < bestScore) {
                bestScore = score
                best = v
            }
        }
        if (best != null) best.requestFocus()
    }

    private fun switchInputFallback(c: Context?, inputId: String?, label: String?) {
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

    private fun buildOverlayPopupRow(
        c: Context?,
        u: Float,
        label: String?,
        onClick: Runnable?,
    ): View {
        val tv = TextView(c)
        tv.setText(label)
        tv.setTextColor(-0x140b0b0a)
        tv.setTypeface(Ui.font(c, "medium"))
        Ui.textSize(tv, 13.5f)
        tv.setPadding(dp(u, 14f), dp(u, 11f), dp(u, 14f), dp(u, 11f))
        tv.setFocusable(true)
        tv.setClickable(true)
        val rbg = GradientDrawable()
        rbg.setCornerRadius(dp(u, 11f).toFloat())
        rbg.setColor(0x00FFFFFF)
        tv.setBackground(rbg)
        tv.setOnFocusChangeListener({ v, has ->
            rbg.setColor(if (has) -0xb0b0a else 0x00FFFFFF)
            tv.setTextColor(if (has) -0xeeeeec else -0x140b0b0a)
        })
        tv.setOnClickListener({ v -> onClick!!.run() })
        val lp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        lp.topMargin = dp(u, 4f)
        tv.setLayoutParams(lp)
        return tv
    }

    /**
     * Returns true if any dedicated Ambient Mode / Backdrop / Dream app is installed on this TV.
     */
    fun hasExternalAmbientApp(c: Context?): Boolean {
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
                val p = ai.packageName!!.toLowerCase(java.util.Locale.ROOT)
                if (p.contains("backdrop") || p.contains("dreamx") || p.contains("ambient")) {
                    return true
                }
            }
        } catch (ignored: Exception) {}

        return false
    }

    /**
     * Launches Lock Screen if configured for Lock Screen mode, or a custom app/activity if
     * configured, or Google Ambient Mode / Android TV Screensaver if an ambient app is installed on
     * the TV; otherwise enters tvOS Launcher's built-in Ambient Mode.
     */
    fun startAmbientMode(c: Context?) {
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

    fun triggerPowerAction(c: Context?) {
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

    /** Reboots the device via paired Local ADB, falling back to the native Android power menu. */
    fun rebootDevice(c: Context?) {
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

    /**
     * Powers off the device via paired Local ADB, falling back to the native Android power menu.
     */
    fun powerOffDevice(c: Context?) {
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

    /**
     * Shows a compact glass popup with Sleep, Reboot, Power Off, and Android Power Menu actions.
     */
    fun showPowerOptionsOverlay(c: Context?) {
        val hostCtx =
            if (PowerService.instance != null) PowerService.instance
            else (if (c is android.app.Activity) c else MainActivity.activeInstance)
        if (hostCtx == null) {
            triggerPowerAction(c)
            return
        }
        val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager?
        if (wm == null) {
            triggerPowerAction(c)
            return
        }
        val u = Ui.unit(hostCtx)
        val rootRef = arrayOfNulls<FrameLayout?>(1)
        val rows = ArrayList<View?>()
        val closeSheet = Runnable {
            if (rootRef[0] != null) {
                try {
                    wm.removeViewImmediate(rootRef[0])
                } catch (ignored: Exception) {}

                rootRef[0] = null
            }
        }

        val backdrop =
            object : FrameLayout(hostCtx) {
                public override fun dispatchKeyEvent(ev: KeyEvent?): Boolean {
                    MainActivity.navSound(hostCtx, ev!!)
                    if (
                        ev.getKeyCode() == KeyEvent.KEYCODE_BACK ||
                            ev.getKeyCode() == KeyEvent.KEYCODE_ESCAPE
                    ) {
                        if (ev.getAction() == KeyEvent.ACTION_UP) closeSheet.run()
                        return true
                    }
                    return super.dispatchKeyEvent(ev)
                }
            }
        backdrop.setBackgroundColor(if (isBlurryBgMode(hostCtx)) 0x66000000 else 0x33000000)
        backdrop.setClickable(true)
        backdrop.setOnClickListener({ v -> closeSheet.run() })
        rootRef[0] = backdrop

        val card = LinearLayout(hostCtx)
        card.setOrientation(LinearLayout.VERTICAL)
        card.setClipChildren(true)
        card.setClipToPadding(true)
        val pad = dp(u, 8f)
        card.setPadding(pad, pad, pad, pad)
        val sbg =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                if (isBlurryBgMode(hostCtx)) intArrayOf(-0x12dbdfd8, -0x19e5e8e2)
                else intArrayOf(-0x37e3e7e2, -0x47e9ebe6),
            )
        sbg.setCornerRadius(dp(u, 18f).toFloat())
        sbg.setStroke(Math.max(1, dp(u, 1f)), 0x38FFFFFF)
        card.setBackground(sbg)

        val glyphs = arrayOf<String?>("moon", "refresh", "power", "gear")
        val titles =
            arrayOf<String?>(
                I18n.resourceString(hostCtx, R.string.text_screen_off),
                I18n.resourceString(hostCtx, R.string.cp_power_mode_reboot),
                I18n.resourceString(hostCtx, R.string.cp_power_mode_shutdown),
                I18n.resourceString(hostCtx, R.string.text_android_power_menu),
            )
        val subs =
            arrayOf<String?>(
                I18n.resourceString(hostCtx, R.string.text_turn_off_screen_put_tv_to_sleep),
                I18n.resourceString(hostCtx, R.string.cp_power_mode_reboot_sub),
                I18n.resourceString(hostCtx, R.string.cp_power_mode_shutdown_sub),
                I18n.resourceString(hostCtx, R.string.text_show_native_android_shutdown_reboot_and),
            )
        val actions =
            arrayOf(
                Runnable { SleepReceiver.sleepNow(hostCtx) },
                Runnable { rebootDevice(hostCtx) },
                Runnable { powerOffDevice(hostCtx) },
                Runnable { openNativePowerMenu(hostCtx) },
            )
        for (i in titles.indices) {
            val act = actions[i]
            val row =
                makeOverlayGearOptionRow(
                    hostCtx,
                    u,
                    glyphs[i],
                    titles[i],
                    subs[i],
                    {
                        closeSheet.run()
                        act.run()
                    },
                )
            val rlp =
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            if (i > 0) rlp.topMargin = dp(u, 2f)
            card.addView(row, rlp)
            rows.add(row)
        }
        for (i in rows.indices) {
            val idx = i
            rows
                .get(i)!!
                .setOnKeyListener({ v, kc, ev ->
                    if (ev!!.getAction() != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                    if (kc == KeyEvent.KEYCODE_DPAD_UP) {
                        rows.get((idx - 1 + rows.size) % rows.size)!!.requestFocus()
                        return@setOnKeyListener true
                    }
                    if (kc == KeyEvent.KEYCODE_DPAD_DOWN) {
                        rows.get((idx + 1) % rows.size)!!.requestFocus()
                        return@setOnKeyListener true
                    }
                    false
                })
        }

        backdrop.addView(
            card,
            FrameLayout.LayoutParams(
                dp(u, 330f),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        val winType =
            if ((hostCtx is PowerService)) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_PANEL
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        val wlp =
            WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                winType,
                flags,
                PixelFormat.TRANSLUCENT,
            )
        if (isBlurryBgMode(hostCtx) && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                wlp.setBlurBehindRadius(dp(u, 32f))
            } catch (ignored: Throwable) {}
        }
        OverlayTree.install(backdrop)
        wm.addView(backdrop, wlp)
        backdrop.setAlpha(0f)
        card.setScaleX(0.94f)
        card.setScaleY(0.94f)
        backdrop.animate()!!.alpha(1f).setDuration(180).start()
        card
            .animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(220)
            .setInterpolator(MainActivity.LIFT)
            .start()
        if (!rows.isEmpty()) rows.get(0)!!.requestFocus()
    }

    fun openNativePowerMenu(c: Context) {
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

    fun showScreenOff(c: Context?): Boolean {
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

    fun dismissScreenOff() {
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

    private fun startExternal(c: Context, vararg intents: Intent?): Boolean {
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

    private fun dp(unit: Float, u: Float): Int {
        return Math.round(u * unit)
    }
}
