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
import com.techgenius.tvoslauncher.SettingsActivity
import com.techgenius.tvoslauncher.SleepReceiver
import com.techgenius.tvoslauncher.home.AllAppsOverlay
import com.techgenius.tvoslauncher.home.RecentAppsOverlay
import com.techgenius.tvoslauncher.home.dismiss
import com.techgenius.tvoslauncher.home.getOverlayGlassBitmap
import com.techgenius.tvoslauncher.home.showSearch
import com.techgenius.tvoslauncher.home.showWindowOverlay
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.closeSheet
import com.techgenius.tvoslauncher.scene.getSquareAppIcon
import com.techgenius.tvoslauncher.settings.row
import com.techgenius.tvoslauncher.settings.u
import com.techgenius.tvoslauncher.ui.Glyphs
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.OverlayTree
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.weather.Weather
import com.techgenius.tvoslauncher.weather.WeatherView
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

    internal var activeWm: WindowManager? = null
    internal var activeRoot: FrameLayout? = null
    internal var activeCells: MutableList<View?> = ArrayList<View?>()
    internal var activeMemoryRefresher: Runnable? = null
    internal var activeMediaHost: View? = null
    internal val MEDIA_PLAY_PAUSE_MAP =
        java.util.WeakHashMap<View?, java.lang.ref.WeakReference<View?>?>()
    internal var overlayForegroundPkg: String? = null
    internal val SCREENSHOT_EXEC = Ui.newIdlePool(1, 15L, "cp-shot")
    internal val MAIN = Handler(Looper.getMainLooper())

    val isShowing: Boolean
        get() {
            return activeRoot != null
        }

    internal var weatherOverlayWm: WindowManager? = null
    internal var weatherOverlayRoot: FrameLayout? = null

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
    internal val KEY_NOTIF_HIDDEN_PKGS = "notif_hidden_pkgs"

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

    internal var inputsOverlayWm: WindowManager? = null
    internal var inputsOverlayRoot: FrameLayout? = null
    internal var inputsOverlayCells: MutableList<View?> = ArrayList<View?>()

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
    internal var blackoutWm: WindowManager? = null

    internal var blackoutView: View? = null
    var screenOffEnterTime = 0L
        internal set

    internal val blackoutDownKeys = java.util.HashSet<Int?>()

    val isScreenOffShowing: Boolean
        get() {
            return blackoutView != null
        }

    fun interface Status {
        fun get(): String?
    }

    fun interface LiveBlurCallback {
        fun onResult(blurred: android.graphics.Bitmap?)
    }

    internal fun showWindowOverlay(svcCtx: Context) {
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
            LiquidGlass.Backdrop {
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

    internal class MediaControlsHolder(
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

    internal class ControlRamRingView(c: Context?, unit: Float) : View(c) {
        internal val trackPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val arcPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        internal val arcRect = android.graphics.RectF()
        internal var progress = 0f
        internal var focusedLightBg = false
        internal var anim: android.animation.ValueAnimator? = null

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

        internal fun updateColors() {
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

    fun interface CleanCallback {
        fun onCleaned(freedMb: Long)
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

    internal fun dp(unit: Float, u: Float): Int {
        return Math.round(u * unit)
    }
}
