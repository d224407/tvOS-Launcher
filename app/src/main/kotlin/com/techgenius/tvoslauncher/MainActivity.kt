package com.techgenius.tvoslauncher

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
import com.techgenius.tvoslauncher.adb.AdbWifi
import com.techgenius.tvoslauncher.adb.LocalAdb
import com.techgenius.tvoslauncher.adb.checkAndRepairPermissionsIfNeeded
import com.techgenius.tvoslauncher.adb.dismissPairingOverlay
import com.techgenius.tvoslauncher.adb.ensureKeepAliveWatchdog
import com.techgenius.tvoslauncher.adb.prefs
import com.techgenius.tvoslauncher.adb.scheduleKeepAliveRepair
import com.techgenius.tvoslauncher.controlpanel.ControlPanelOverlay
import com.techgenius.tvoslauncher.controlpanel.Inputs
import com.techgenius.tvoslauncher.controlpanel.NotificationsPanel
import com.techgenius.tvoslauncher.controlpanel.dismiss
import com.techgenius.tvoslauncher.controlpanel.show
import com.techgenius.tvoslauncher.dashboard.HomeDashboard
import com.techgenius.tvoslauncher.dashboard.NotesCalendarWidgets
import com.techgenius.tvoslauncher.dashboard.clearImageCaches
import com.techgenius.tvoslauncher.dashboard.dismissActiveDialog
import com.techgenius.tvoslauncher.dashboard.notifyMemoryCleaned
import com.techgenius.tvoslauncher.dashboard.prefs
import com.techgenius.tvoslauncher.dashboard.refreshCardsInPlace
import com.techgenius.tvoslauncher.dashboard.refreshHostDashboardAndFocus
import com.techgenius.tvoslauncher.dashboard.showCalendarModal
import com.techgenius.tvoslauncher.home.AllAppsOverlay
import com.techgenius.tvoslauncher.home.RecentAppsOverlay
import com.techgenius.tvoslauncher.home.ShelfTabs
import com.techgenius.tvoslauncher.home.applyLookMode
import com.techgenius.tvoslauncher.home.applyTabs
import com.techgenius.tvoslauncher.home.buildChrome
import com.techgenius.tvoslauncher.home.buildGrid
import com.techgenius.tvoslauncher.home.clearCaches
import com.techgenius.tvoslauncher.home.clearLaunchDim
import com.techgenius.tvoslauncher.home.closeMenu
import com.techgenius.tvoslauncher.home.closeProfilePicker
import com.techgenius.tvoslauncher.home.currentKey
import com.techgenius.tvoslauncher.home.detachNotificationsPanel
import com.techgenius.tvoslauncher.home.dismiss
import com.techgenius.tvoslauncher.home.endMove
import com.techgenius.tvoslauncher.home.enforceBootProfilePinIfNeeded
import com.techgenius.tvoslauncher.home.ensureTvListingsPermission
import com.techgenius.tvoslauncher.home.enterAmbientShowcase
import com.techgenius.tvoslauncher.home.enterIdle
import com.techgenius.tvoslauncher.home.enterLockScreen
import com.techgenius.tvoslauncher.home.exitAmbientShowcase
import com.techgenius.tvoslauncher.home.exitFolder
import com.techgenius.tvoslauncher.home.exitIdle
import com.techgenius.tvoslauncher.home.finishLaunchReturn
import com.techgenius.tvoslauncher.home.focusIndex
import com.techgenius.tvoslauncher.home.goTop
import com.techgenius.tvoslauncher.home.grain
import com.techgenius.tvoslauncher.home.heroKeys
import com.techgenius.tvoslauncher.home.heroStep
import com.techgenius.tvoslauncher.home.holdBackSearch
import com.techgenius.tvoslauncher.home.keyboardSearch
import com.techgenius.tvoslauncher.home.loadApps
import com.techgenius.tvoslauncher.home.loadHero
import com.techgenius.tvoslauncher.home.makeWallpaper
import com.techgenius.tvoslauncher.home.openAllAppsFromShortcut
import com.techgenius.tvoslauncher.home.pickerMove
import com.techgenius.tvoslauncher.home.profileMenu
import com.techgenius.tvoslauncher.home.recomputeClassicTileGeometry
import com.techgenius.tvoslauncher.home.refreshAvatar
import com.techgenius.tvoslauncher.home.refreshClassicDashboard
import com.techgenius.tvoslauncher.home.registerPackageReceiver
import com.techgenius.tvoslauncher.home.releaseSearch
import com.techgenius.tvoslauncher.home.reload
import com.techgenius.tvoslauncher.home.resetIdle
import com.techgenius.tvoslauncher.home.saveOrder
import com.techgenius.tvoslauncher.home.scheduleAdvance
import com.techgenius.tvoslauncher.home.setWallpaper
import com.techgenius.tvoslauncher.home.show
import com.techgenius.tvoslauncher.home.showControlCenter
import com.techgenius.tvoslauncher.home.showInActivity
import com.techgenius.tvoslauncher.home.showOptions
import com.techgenius.tvoslauncher.home.showProfilePicker
import com.techgenius.tvoslauncher.home.showSearch
import com.techgenius.tvoslauncher.home.showWeather
import com.techgenius.tvoslauncher.home.slideFrom
import com.techgenius.tvoslauncher.home.startWiggle
import com.techgenius.tvoslauncher.home.statusFocused
import com.techgenius.tvoslauncher.home.stopSway
import com.techgenius.tvoslauncher.home.syncClassicClockAndWeatherUi
import com.techgenius.tvoslauncher.home.tilePositions
import com.techgenius.tvoslauncher.home.updateNet
import com.techgenius.tvoslauncher.home.updateShelf
import com.techgenius.tvoslauncher.home.updateStatusClockFormat
import com.techgenius.tvoslauncher.home.updateWeather
import com.techgenius.tvoslauncher.home.weatherAlpha
import com.techgenius.tvoslauncher.media.Suggestions
import com.techgenius.tvoslauncher.present.Presenter
import com.techgenius.tvoslauncher.profile.PinLock
import com.techgenius.tvoslauncher.profile.Profiles
import com.techgenius.tvoslauncher.scene.SceneHome
import com.techgenius.tvoslauncher.scene.Scenes
import com.techgenius.tvoslauncher.scene.clearTransientMemory
import com.techgenius.tvoslauncher.scene.closeSheet
import com.techgenius.tvoslauncher.scene.dispatchKey
import com.techgenius.tvoslauncher.scene.focusDock
import com.techgenius.tvoslauncher.scene.getLook
import com.techgenius.tvoslauncher.scene.isClassicCompactDockEnabled
import com.techgenius.tvoslauncher.scene.isScenesLook
import com.techgenius.tvoslauncher.scene.onWatchPopupsPause
import com.techgenius.tvoslauncher.scene.onWatchPopupsResume
import com.techgenius.tvoslauncher.scene.prefs
import com.techgenius.tvoslauncher.scene.rebuildDock
import com.techgenius.tvoslauncher.scene.refreshDashboard
import com.techgenius.tvoslauncher.scene.refreshDashboardInPlace
import com.techgenius.tvoslauncher.scene.refreshKeepWatching
import com.techgenius.tvoslauncher.scene.refreshMoonBtn
import com.techgenius.tvoslauncher.scene.refreshSearchBtn
import com.techgenius.tvoslauncher.scene.refreshWeatherBtn
import com.techgenius.tvoslauncher.scene.refreshWhoBar
import com.techgenius.tvoslauncher.scene.release
import com.techgenius.tvoslauncher.scene.setDockScalePercent
import com.techgenius.tvoslauncher.scene.updateShelfAndDashboardTopMargin
import com.techgenius.tvoslauncher.search.SearchPanel
import com.techgenius.tvoslauncher.search.changed
import com.techgenius.tvoslauncher.search.closeSheet
import com.techgenius.tvoslauncher.search.dispatch
import com.techgenius.tvoslauncher.search.listen
import com.techgenius.tvoslauncher.search.onMicPermission
import com.techgenius.tvoslauncher.search.onVoice
import com.techgenius.tvoslauncher.search.q
import com.techgenius.tvoslauncher.search.release
import com.techgenius.tvoslauncher.search.round
import com.techgenius.tvoslauncher.search.settings
import com.techgenius.tvoslauncher.service.AirPlayGuard
import com.techgenius.tvoslauncher.service.ButtonMapper
import com.techgenius.tvoslauncher.settings.Perms
import com.techgenius.tvoslauncher.settings.isDescendantOf
import com.techgenius.tvoslauncher.setup.list
import com.techgenius.tvoslauncher.setup.show
import com.techgenius.tvoslauncher.setup.weather
import com.techgenius.tvoslauncher.ui.Clicks
import com.techgenius.tvoslauncher.ui.I18n
import com.techgenius.tvoslauncher.ui.LiquidGlass
import com.techgenius.tvoslauncher.ui.Ui
import com.techgenius.tvoslauncher.update.checkAutoUpdateIfNeeded
import com.techgenius.tvoslauncher.update.cleanupUpdatesFolderOnStartup
import com.techgenius.tvoslauncher.update.prefs
import com.techgenius.tvoslauncher.wallpaper.CustomMedia
import com.techgenius.tvoslauncher.wallpaper.clearTransientCaches
import com.techgenius.tvoslauncher.wallpaper.fetchNextRedditWallpaperAsync
import com.techgenius.tvoslauncher.wallpaper.getCustomWallpaperSubMode
import com.techgenius.tvoslauncher.wallpaper.isCustomWallpaperEnabled
import com.techgenius.tvoslauncher.wallpaper.isRedditChangeDue
import com.techgenius.tvoslauncher.wallpaper.onActivityResult
import com.techgenius.tvoslauncher.wallpaper.prefs
import com.techgenius.tvoslauncher.weather.Weather
import com.techgenius.tvoslauncher.weather.WeatherView
import java.util.ArrayList
import java.util.Arrays
import java.util.Collections
import java.util.HashSet
import java.util.LinkedHashMap

/** tvOS-style home screen: blurred backdrop, top shelf title, rounded app tile grid. */
class MainActivity : androidx.activity.ComponentActivity() {

    var prefs: SharedPreferences? = null
    val all: MutableMap<String?, AppEntry?> = LinkedHashMap<String?, AppEntry?>()
    /** Visible home apps, in user order. */
    val apps: MutableList<AppEntry?> = ArrayList<AppEntry?>()
    /**
     * Apps moved to "Other Apps" (not on first dock row / main grid, reachable from Other Apps
     * button).
     */
    val otherApps: MutableList<AppEntry?> = ArrayList<AppEntry?>()
    /** Other apps including any dock overflow when the dock is enlarged (> 100%). */
    val effectiveOtherApps: MutableList<AppEntry?> = ArrayList<AppEntry?>()
    var currentDockCols = COLS
    var lastClassicCompactDock = false
    /** Apps the user hid; reachable through Launcher Settings > Apps > Hidden apps. */
    val hiddenApps: MutableList<AppEntry?> = ArrayList<AppEntry?>()
    /** What the grid currently shows: home apps (+ folder tile) or the folder's contents. */
    val shown: MutableList<AppEntry?> = ArrayList<AppEntry?>()
    val tiles: MutableList<View?> = ArrayList<View?>()
    val handler = Handler(Looper.getMainLooper())

    var root: FrameLayout? = null
    var wallView: ImageView? = null
    /** Top shelf carousel: two crossfading backdrops + info panel. */
    var heroBack: ImageView? = null
    var heroFront: ImageView? = null
    var heroScrim: View? = null
    var shade: View? = null
    var shelfView: FrameLayout? = null
    var heroInfo: LinearLayout? = null
    var heroDots: LinearLayout? = null
    var heroLogo: ImageView? = null
    var heroTitle: TextView? = null
    var heroMeta: TextView? = null
    var heroOverview: TextView? = null
    var heroRemove: TextView? = null
    var heroRemoveBg: GradientDrawable? = null
    var removeSelected: Boolean = false
    /** tvOS-style capsule button: glass when idle, solid white with dark text when focused. */
    var heroButton: LinearLayout? = null
    var heroBtnText: TextView? = null
    var heroBtnIcon: ImageView? = null
    var heroProvider: ImageView? = null
    var heroBtnBg: GradientDrawable? = null
    @JvmField var heroItems: List<Suggestions.Item?> = ArrayList<Suggestions.Item?>()
    var heroIndex: Int = 0
    @JvmField var heroShown: Boolean = false // carousel currently forms the background
    var heroVersion = -1 // Suggestions.version() the items were loaded for
    var wallStyle: String? = null
    /** What Liquid Glass samples: a blurred copy of the wallpaper or of the carousel artwork. */
    var wallBlur: Bitmap? = null
    var heroBlur: Bitmap? = null
    var glassBg: Bitmap? = null
    val glassSource: LiquidGlass.Backdrop? = LiquidGlass.Backdrop { glassBg }
    var dockRow: View? = null
    var returningFromSettings: Boolean = false
    val io = Ui.newIdlePool(1, 20L, "home-io")
    val heroAdvance: Runnable = Runnable {
        if (this.search != null) scheduleAdvance() // nothing to see under search; keep the slot
        else heroStep(1, false)
    }
    var scroll: ShelfScrollView? = null
    var content: LinearLayout? = null
    var clockBox: LinearLayout? = null
    var titleBox: LinearLayout? = null
    var chevron: View? = null
    var shelfTitle: TextView? = null
    var shelfHint: TextView? = null
    var unit = 2f
    var screenW: Int = 0
    var screenH: Int = 0
    var tileW: Int = 0
    var tileH: Int = 0
    var gap: Int = 0
    var side: Int = 0
    var shelfH: Int = 0
    var labelH: Int = 0
    var radius: Int = 0
    var dockPadV: Int = 0
    var dockInset: Int = 0
    var dockOuter: Int = 0
    var focusedIndex = 0
    var moveIndex = -1
    var folderMode: Boolean = false
    var bootLockActive: Boolean = false
    var resumed: Boolean = false
    /** Package of the last app the launcher opened; read and cleared on the next resume. */
    var lastLaunchedPkg: String? = null
    var wiggle: ObjectAnimator? = null
    var shelfEntry: AppEntry? = null
    var pkgReceiver: BroadcastReceiver? = null

    /** Full-screen card that zooms out of a tile when an app is launched. */
    var launchOverlay: View? = null
    var launchTile: View? = null
    var sceneHome: SceneHome? = null
    var activeLang: String? = null
    var activeLook: String? = null

    val shelfUpdate: Runnable = Runnable {
        if (focusedIndex >= 0 && focusedIndex < shown.size) {
            updateShelf(shown.get(focusedIndex))
            if (!folderMode && prefs != null) {
                prefs!!.edit()!!.putInt("last_classic_idx", focusedIndex)!!.apply()
            }
        }
    }
    val reloadRun: Runnable = Runnable { reload(currentKey()) }

    internal var scenesSyncedOnCreate: Boolean = false
    internal var wasStopped: Boolean = false
    internal var fromHomeNewIntent: Boolean = false

    /** tvOS-style ambient colour field: soft glows of indigo, teal, magenta and amber on navy. */
    var wallPrefetch: java.util.concurrent.FutureTask<Bitmap?>? = null
    var wallPrefetchStyle: String? = null

    var grainBitmap: Bitmap? = null

    /**
     * Loads cached suggestions at once and refreshes them in the background when stale or
     * reconfigured.
     */
    var lastCwSig: String? = ""

    /**
     * Carousel focused: the dock slides away and the artwork takes the whole screen (tvOS Top
     * Shelf).
     */
    var heroRequested: Boolean = false

    var avatarView: ImageView? = null
    var ccButton: ImageView? = null
    var refreshButton: ImageView? = null
    var searchButton: ImageView? = null
    var classicWeatherButton: ImageView? = null
    var netIcon: ImageView? = null
    var timeChipView: View? = null
    var statusClock: TextClock? = null

    var classicCwBox: LinearLayout? = null
    var classicCwRow: LinearLayout? = null
    var classicCwHeader: TextView? = null
    var classicCwScroll: android.widget.HorizontalScrollView? = null
    val classicCwCards: MutableList<View?> = ArrayList<View?>()
    var classicDashboardBox: FrameLayout? = null
    val classicDashboardCards: MutableList<View?> = ArrayList<View?>()
    var focusedClassicDashboardIdx = 0
    var activeClassicCwPkg: String? = null
    var classicCwLoadGen = 0
    var pendingClassicCwFocusSlot = -1
    /**
     * The search screen while it is open (its layer is also pickerLayer, so Home and idle treat it
     * as an overlay).
     */
    var search: SearchPanel? = null
    var netCallback: android.net.ConnectivityManager.NetworkCallback? = null
    var weatherCard: WeatherView? = null
    var weatherGlass: LiquidGlass? = null
    var avatarSize: Int = 0
    var pickerLayer: FrameLayout? = null
    var activeNotificationsPanel: NotificationsPanel? = null
    var wakeReceiver: BroadcastReceiver? = null

    /** Top shelf content: "suggest" (carousel) or "continue" (Continue Watching). */
    @JvmField var shelfMode: String? = null
    internal var switcher: ShelfTabs? = null
    var heroStrip: LinearLayout? = null
    var shelfEmpty: TextView? = null

    // ---------------------------------------------------------------- focus sway

    var sway: ValueAnimator? = null
    var swayView: View? = null

    // ---------------------------------------------------------------- launch

    var launchDimView: View? = null

    // ---------------------------------------------------------------- focus & shelf

    var scrollAnim: ObjectAnimator? = null

    var inputs: List<Inputs.Input?> = ArrayList<Inputs.Input?>()

    var memBarFill: View? = null

    var netState = -1
    var netBars = -1
    var netEthernet: Boolean = false

    // ---------------------------------------------------------------- built-in ambient mode & idle
    // carousel

    var ambientShowcase: Boolean = false
    var lockScreenActive: Boolean = false
    var lockScreenFromExternal: Boolean = false
    var ambientEnterTime: Long = 0
    val ambientDownKeys: MutableSet<Int?> = HashSet<Int?>()
    var idle: Boolean = false
    var swallowUp: Boolean = false
    var idleScrollY: Float = 0.toFloat()
    var idleInfoY: Float = 0.toFloat()
    var idleDotsY: Float = 0.toFloat()
    var idleOverviewShown: Boolean = false

    val idleRunnable: Runnable = Runnable({ this.enterIdle() })
    val lockIdleRunnable: Runnable = Runnable {
        if (resumed && !ambientShowcase) {
            enterLockScreen(false)
        }
    }

    // ---------------------------------------------------------------- weather

    /**
     * Once a minute: fetch when the forecast is due (every 15 minutes by default), move "Now" on,
     * and pick up Wi-Fi signal changes.
     */
    var tickCount: Int = 0
    val weatherTick: Runnable =
        object : Runnable {
            public override fun run() {
                Weather.refresh(
                    this@MainActivity,
                    false,
                    Runnable({ this@MainActivity.updateWeather() }),
                )
                updateWeather()
                // Carousel content rotates even if Home stays open for hours (fetches only when
                // stale).
                if (++tickCount % 5 == 0 && !shelfView!!.hasFocus()) loadHero()
                if (!Scenes.isScenesLook(this@MainActivity)) {
                    if (
                        CustomMedia.isCustomWallpaperEnabled(
                            this@MainActivity,
                            CustomMedia.SCOPE_CLASSIC,
                        )
                    ) {
                        val cm =
                            CustomMedia.getCustomWallpaperSubMode(
                                this@MainActivity,
                                CustomMedia.SCOPE_CLASSIC,
                            )
                        if (cm == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE) {
                            setWallpaper(wallStyle)
                        } else if (
                            (cm == CustomMedia.CUSTOM_MODE_REDDIT &&
                                CustomMedia.isRedditChangeDue(
                                    this@MainActivity,
                                    CustomMedia.SCOPE_CLASSIC,
                                ))
                        ) {
                            CustomMedia.fetchNextRedditWallpaperAsync(
                                this@MainActivity,
                                CustomMedia.SCOPE_CLASSIC,
                                { setWallpaper(wallStyle) },
                            )
                        }
                    } else if (FOLDER_SHUFFLE_WALL_KEY == wallStyle) {
                        setWallpaper(wallStyle)
                    }
                }
                if (tickCount % 15 == 0) AirPlayGuard.check(this@MainActivity, false)
                LocalAdb.checkAndRepairPermissionsIfNeeded(this@MainActivity, false)
                updateNet()
                handler.postDelayed(this, 60 * 1000L)
            }
        }

    var weatherOpen: Boolean = false
    var controlCenterOpen: Boolean = false

    // ---------------------------------------------------------------- profiles

    var pickerCells: MutableList<View?> = ArrayList<View?>()

    /**
     * tvOS 26 profile switcher (per Apple's UI): a popover under the top-right status area with a
     * two-column grid of round avatars, names in soft grey, a green check on the current profile,
     * and a glass "+" Add User. Content stays visible behind it.
     */
    var profileAvatarSize: Int = 0

    /** Back pressed on Home and held for BACK_HOLD_MS: open Search (the release is swallowed). */
    val backHold: Runnable = Runnable {
        backDown = null
        swallowUp = true
        showSearch(null)
    }
    var backDown: KeyEvent? = null
    var replayingBack: Boolean = false

    val hiddenUnderSearch: MutableList<View?> = ArrayList<View?>()

    val blockedUnderPicker: MutableList<ViewGroup?> = ArrayList<ViewGroup?>()

    var popoverReturn: View? = null

    // ---------------------------------------------------------------- tvOS context menu

    var menuLayer: FrameLayout? = null
    var menuReturnFocus: View? = null

    class AppEntry {
        var key: String? = null
        var pkg: String? = null
        var label: String? = null
        var defaultLabel: String? = null
        var banner: Drawable? = null
        var icon: Drawable? = null
        var launch: Intent? = null
        var color: Int = 0
        var system: Boolean = false
    }

    /** Scroll position is driven by focus changes, not by ScrollView's own key handling. */
    class ShelfScrollView(c: Context?) : ScrollView(c) {
        protected override fun computeScrollDeltaToGetChildRectOnScreen(r: Rect?): Int {
            return 0
        }

        public override fun executeKeyEvent(e: KeyEvent?): Boolean {
            return false
        }
    }

    protected override fun attachBaseContext(base: android.content.Context?) {
        super.attachBaseContext(I18n.wrap(base))
    }

    protected override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val prev = activeInstance
        if (prev != null && prev !== this && !prev.isFinishing()) {
            prev.finish()
        }
        activeInstance = this
        LiquidGlass.lowRamMode = isLowRam1Gb(this)
        // The wallpaper/artwork always covers the screen: skip the window's own full-screen fill
        // (this Mali-450 GPU is fill-rate bound, so every hidden full-screen layer costs frames).
        getWindow().setBackgroundDrawable(null)
        prefs = Profiles.homePrefs(this)
        val initLang = if (getIntent() != null) getIntent().getStringExtra("lang") else null
        if (initLang != null && !initLang.isEmpty()) {
            I18n.setLang(this, initLang)
        }
        focusedIndex = Math.max(0, prefs!!.getInt("last_classic_idx", 0))
        activeLang = I18n.getLang(this)
        activeLook = Scenes.getLook(this)

        val size = Ui.screen(this)
        screenW = size.x
        screenH = size.y
        unit = Ui.unit(this)
        // Apple tvOS style geometry: slightly larger app cards and rounder squircle-like corners
        // for both app icons (~16% of card width) and the frosted glass dock, with symmetrical
        // horizontal and vertical padding so focused edge cards never crowd the dock rim.
        dockOuter = dp(18f)
        dockInset = dp(24f)
        side = dockOuter + dockInset
        recomputeClassicTileGeometry()
        dockPadV = dp(19f)
        lastClassicCompactDock = Scenes.isClassicCompactDockEnabled(this)

        Clicks.init(this)
        // Startup: the app list (package manager, banners, icon colours) and the wallpaper are
        // prepared in the background while the window's views are built (~250 ms saved on 1 GHz
        // TVs).
        val appsTask = io.submit(Runnable({ this.loadApps() }))
        if (!Scenes.isScenesLook(this)) {
            val wall = prefs!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
            wallPrefetch = java.util.concurrent.FutureTask<Bitmap?>({ makeWallpaper(wall) })
            wallPrefetchStyle = wall
            Thread(wallPrefetch as Runnable?, "tvos-wallpaper").start()
        }
        // After an update that changes what the top shelf holds, start from a fresh carousel.
        if (Suggestions.prefs(this)!!.getInt("cache_format", 0) != 3) {
            Suggestions.changed(this)
            Suggestions.prefs(this)!!.edit()!!.putInt("cache_format", 3)!!.apply()
        }
        buildChrome()
        try {
            appsTask!!.get()
        } catch (e: Exception) {
            loadApps()
        }

        if (!Scenes.isScenesLook(this)) {
            buildGrid()
        }
        applyLookMode()
        scenesSyncedOnCreate = Scenes.isScenesLook(this)
        registerPackageReceiver()
        // Presentation mode: run the admin server if enabled, and honour "Start on boot".
        com.techgenius.tvoslauncher.present.Presenter.ensureRunning(this)
        if (
            com.techgenius.tvoslauncher.present.Presenter.justBooted() &&
                !PinLock.needsBootUnlock(this)
        ) {
            handler.postDelayed(
                { com.techgenius.tvoslauncher.present.Presenter.openOnBootOnce(this) },
                1500,
            )
        }
        wakeReceiver =
            object : BroadcastReceiver() {
                public override fun onReceive(c: Context?, i: Intent?) {
                    AirPlayGuard.check(c!!, true)
                    LocalAdb.scheduleKeepAliveRepair(c, 1500L)
                    if (PinLock.needsBootUnlock(c)) return
                    if (!Profiles.askOnWake(c) || Profiles.list(c).size < 2) return
                    if (resumed) {
                        showProfilePicker(true)
                    } else {
                        startActivity(
                            Intent(c, MainActivity::class.java)
                                .putExtra("pick_profile", true)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            }
        registerReceiver(wakeReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        LocalAdb.ensureKeepAliveWatchdog(this)
        AppUpdater.cleanupUpdatesFolderOnStartup(this)
    }

    protected override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra("dock_scale")) {
            Scenes.setDockScalePercent(this, intent.getIntExtra("dock_scale", 100))
        }
        val lang = intent.getStringExtra("lang")
        if (lang != null && !lang.isEmpty()) {
            I18n.setLang(this, lang)
            activeLang = I18n.getLang(this)
            recreate()
            return
        }
        if (PinLock.needsBootUnlock(this)) {
            if (!PinLock.isShowing && !bootLockActive) {
                handler.post(Runnable({ this.enforceBootProfilePinIfNeeded() }))
            }
            return
        }
        if (intent.getBooleanExtra("pick_profile", false)) {
            closeMenu()
            if (launchOverlay != null) finishLaunchReturn()
            showProfilePicker(true)
            return
        }
        // adb perf probe: --es perf weather|status|hero|dockglass|shadows hides one layer to
        // measure its GPU cost.
        val perf = intent.getStringExtra("perf")
        if (perf != null) {
            when (perf) {
                "weather" -> weatherCard!!.setVisibility(View.GONE)
                "status" -> clockBox!!.setVisibility(View.GONE)
                "hero" -> {
                    heroFront!!.setVisibility(View.GONE)
                    heroBack!!.setVisibility(View.GONE)
                }
                "dockglass" -> if (dockRow != null) dockRow!!.setBackground(null)
                "shadows" -> for (t in tiles) t!!.setElevation(0f)
                else -> recreate()
            }
            return
        }
        // adb hook for screenshots: am start -n com.techgenius.tvoslauncher/.MainActivity --es
        // panel cc|inputs|weather|recents
        val panel = intent.getStringExtra("panel")
        if (panel != null) {
            closeMenu()
            HomeDashboard.dismissActiveDialog()
            RecentAppsOverlay.dismiss()
            ControlPanelOverlay.dismiss()
            if (panel == "cc") showControlCenter()
            else if (panel == "recents") RecentAppsOverlay.showInActivity(this)
            else if (panel == "inputs") ControlPanelOverlay.showInputsOverlay(this)
            else if (panel == "weather") showWeather()
            else if (panel == "present") com.techgenius.tvoslauncher.present.Presenter.open(this)
            else if (panel == "all_apps") openAllAppsFromShortcut()
            else if (panel == "search") showSearch(intent.getStringExtra("q"))
            else if (panel == "ambient") {
                setIntent(intent)
                enterAmbientShowcase()
            } else if (panel == "lock") {
                val ext = intent.getBooleanExtra("lock_from_external", false)
                setIntent(intent)
                enterLockScreen(ext)
            }
            return
        }
        val wasAmbient = ambientShowcase
        if (ambientShowcase) exitAmbientShowcase()
        if (idle) exitIdle()
        resetIdle()
        HomeDashboard.dismissActiveDialog()
        RecentAppsOverlay.dismiss()
        ControlPanelOverlay.dismiss()
        AllAppsOverlay.dismiss()
        PinLock.dismissActive()
        AdbWifi.dismissPairingOverlay()
        // Home always lands on the first app in the dock: close any overlay first
        // (Control Center, profiles, Inputs, weather forecast, menus, move mode, folder).
        if (pickerLayer != null) {
            detachNotificationsPanel()
            popoverReturn = null
            val l = pickerLayer
            releaseSearch()
            pickerLayer = null
            weatherOpen = false
            controlCenterOpen = false
            root!!.removeView(l)
            releaseOverlayTreeResources(l)
            weatherCard!!.setAlpha(weatherAlpha())
        }
        closeMenu()
        if (sceneHome != null && sceneHome!!.isSheetOpen) sceneHome!!.closeSheet()
        // Home pressed while already on the home screen: jump back to the top of the home grid.
        if (moveIndex >= 0) endMove()
        if (folderMode) {
            folderMode = false
            switcher!!.setAlpha(1f)
            weatherCard!!.setAlpha(weatherAlpha())
            launchTile = null
            buildGrid()
            shelfEntry = null
            scroll!!.scrollTo(0, 0)
            focusIndex(0)
        } else if (launchOverlay == null) {
            closeMenu()
            fromHomeNewIntent = !wasAmbient
            goTop()
        }
    }

    /** A different display, resolution or density: rebuild so every size is recomputed. */
    public override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        val size = Ui.screen(this)
        if (size.x != screenW || size.y != screenH || Ui.unit(this) != unit) recreate()
    }

    protected override fun onResume() {
        super.onResume()
        if (I18n.getLang(this) != activeLang || Scenes.getLook(this) != activeLook) {
            recreate()
            return
        }
        resumed = true
        activeInstance = this
        clearLaunchDim()
        val resumedFromBackground = wasStopped
        wasStopped = false
        val wasReturningFromSettings = returningFromSettings
        val quickHomePress =
            !resumedFromBackground && !wasReturningFromSettings && fromHomeNewIntent
        fromHomeNewIntent = false
        if (quickHomePress) {
            scenesSyncedOnCreate = false
            if (Scenes.isScenesLook(this) && sceneHome != null) {
                sceneHome!!.sceneView!!.start()
            }
            if (launchOverlay != null) finishLaunchReturn()
            resetIdle()
            handler.removeCallbacks(weatherTick)
            handler.postDelayed(weatherTick, 60_000L)
            return
        }
        if (!Scenes.isScenesLook(this)) {
            val ws =
                Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
            if (ws != wallStyle || wallView!!.getDrawable() == null || wasReturningFromSettings) {
                wallStyle = ws
                setWallpaper(ws)
            }
            syncClassicClockAndWeatherUi()
        }
        if (returningFromSettings && !folderMode && launchOverlay == null && moveIndex < 0)
            reload(currentKey())
        returningFromSettings = false
        updateStatusClockFormat()
        if (avatarView != null) {
            avatarView!!.setImageBitmap(Profiles.avatar(this, Profiles.current(this)!!, avatarSize))
            avatarView!!.setVisibility(
                if (Profiles.list(this).size > 1) View.VISIBLE else View.GONE
            )
        }
        // Signed in to Nuvio/Stremio: refresh continue watching in the background. Signed out:
        // no-op.
        ensureTvListingsPermission()
        MediaWatchService.ensureSessionTracking(this)
        // Back from an app the launcher opened: Nuvio/Stremio reload their row right away.
        val returnedFrom = lastLaunchedPkg
        lastLaunchedPkg = null
        if (sceneHome != null) sceneHome!!.onWatchPopupsResume(returnedFrom)
        if (Scenes.isScenesLook(this) && sceneHome != null) {
            val skipInitialSync = scenesSyncedOnCreate && !wasReturningFromSettings
            scenesSyncedOnCreate = false
            if (!skipInitialSync) {
                sceneHome!!.sceneView!!.isClassicClockOnlyMode = false
                sceneHome!!.sceneView!!.syncSettings()
                sceneHome!!.sceneView!!.start()
                sceneHome!!.refreshWhoBar()
                sceneHome!!.refreshWeatherBtn()
                sceneHome!!.refreshSearchBtn()
                sceneHome!!.refreshMoonBtn()
                sceneHome!!.refreshKeepWatching()
                if (wasReturningFromSettings) {
                    sceneHome!!.refreshDashboard()
                } else {
                    sceneHome!!.refreshDashboardInPlace()
                }
                if (wasReturningFromSettings || sceneHome!!.dockTiles.isEmpty()) {
                    sceneHome!!.rebuildDock()
                } else {
                    sceneHome!!.updateShelfAndDashboardTopMargin()
                }
                if (pickerLayer == null && menuLayer == null && !sceneHome!!.isSheetOpen) {
                    sceneHome!!.focusDock(sceneHome!!.focusedDockIdx)
                }
            }
        } else {
            scenesSyncedOnCreate = false
            loadHero()
            val compactNow = Scenes.isClassicCompactDockEnabled(this)
            if (wasReturningFromSettings && compactNow != lastClassicCompactDock) {
                lastClassicCompactDock = compactNow
                buildGrid()
            }
            if (wasReturningFromSettings) refreshClassicDashboard()
            else {
                HomeDashboard.notifyMemoryCleaned()
                if (!classicDashboardCards.isEmpty()) {
                    HomeDashboard.refreshCardsInPlace(classicDashboardCards)
                }
            }
            if (
                (pickerLayer == null &&
                    menuLayer == null &&
                    (sceneHome == null || !sceneHome!!.isSheetOpen) &&
                    !statusFocused() &&
                    !shelfView!!.hasFocus() &&
                    !classicDashboardCards.contains(getCurrentFocus()) &&
                    !classicCwCards.contains(getCurrentFocus()))
            ) {
                focusIndex(focusedIndex)
            }
        }
        if (launchOverlay != null) finishLaunchReturn()
        // Setup not finished (e.g. Home was pressed during it): pick it up again.
        if (!SetupActivity.done(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
            return
        }
        handler.post(Runnable({ this.enforceBootProfilePinIfNeeded() }))
        // Screensaver & Caffeine Mode: keep screen on when Caffeine Mode is enabled or screensaver
        // is disallowed.
        PowerService.syncCaffeine(this)
        if (
            PowerService.isCaffeineEnabled(this) ||
                !getSharedPreferences("screensaver", MODE_PRIVATE).getBoolean("allow", true)
        ) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        updateWeather()
        refreshAvatar()
        applyTabs()
        resetIdle()
        // Opened from the app list while another launcher is the home screen: offer once to take
        // over.
        if (
            SetupActivity.done(this) &&
                !PinLock.needsBootUnlock(this) &&
                !Perms.isDefaultHome(this) &&
                !prefs!!.getBoolean("asked_default_home", false)
        ) {
            prefs!!.edit()!!.putBoolean("asked_default_home", true)!!.apply()
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(
                    I18n.resourceString(this, R.string.text_make_tvos_launcher_your_home_screen)
                )!!
                .setMessage(
                    I18n.resourceString(this, R.string.text_the_home_button_on_the_remote_will_open)
                )!!
                .setPositiveButton(
                    I18n.resourceString(this, R.string.text_make_home_screen),
                    { d, w -> Perms.requestDefaultHome(this) },
                )!!
                .setNegativeButton(I18n.resourceString(this, R.string.text_not_now), null)!!
                .show()
        }
        handler.removeCallbacks(weatherTick)
        handler.post(weatherTick)
        LocalAdb.ensureKeepAliveWatchdog(this)
        LocalAdb.scheduleKeepAliveRepair(this, 1000L)
        AppUpdater.checkAutoUpdateIfNeeded(this)
        if (
            ambientShowcase ||
                (getIntent() != null && "ambient" == getIntent().getStringExtra("panel"))
        ) {
            if (getIntent() != null) getIntent().removeExtra("panel")
            enterAmbientShowcase()
        } else if (getIntent() != null && "lock" == getIntent().getStringExtra("panel")) {
            val ext = getIntent().getBooleanExtra("lock_from_external", false)
            getIntent().removeExtra("panel")
            getIntent().removeExtra("lock_from_external")
            enterLockScreen(ext)
        } else if (getIntent() != null && "all_apps" == getIntent().getStringExtra("panel")) {
            getIntent().removeExtra("panel")
            openAllAppsFromShortcut()
        }
    }

    protected override fun onPause() {
        super.onPause()
        resumed = false
        if (ambientShowcase && (android.os.SystemClock.uptimeMillis() - ambientEnterTime > 1000L)) {
            exitAmbientShowcase()
        }
        if (sceneHome != null && !ambientShowcase) sceneHome!!.sceneView!!.stop()
        if (sceneHome != null) sceneHome!!.onWatchPopupsPause()
        handler.removeCallbacks(heroAdvance)
        handler.removeCallbacks(weatherTick)
        handler.removeCallbacks(idleRunnable)
        handler.removeCallbacks(lockIdleRunnable)
        if (idle) exitIdle()
    }

    protected override fun onStop() {
        super.onStop()
        wasStopped = true
    }

    public override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            if (Scenes.isScenesLook(this)) {
                if (wallView != null && wallView!!.getDrawable() is BitmapDrawable) {
                    val wb = (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
                    wallView!!.setImageDrawable(null)
                    if (wb != null && !wb.isRecycled()) wb.recycle()
                }
            }
            if (sceneHome != null) {
                sceneHome!!.sceneView!!.releaseCache()
                sceneHome!!.clearTransientMemory()
            }
            HomeDashboard.clearImageCaches()
            RecentAppsOverlay.clearCaches()
            LiquidGlass.clearBakedCaches()
            SettingsActivity.clearPrewarmCache()
            CustomMedia.clearTransientCaches()
        }
        if (level >= TRIM_MEMORY_BACKGROUND && !resumed && sceneHome != null) {
            sceneHome!!.sceneView!!.releaseCache()
        }
    }

    protected override fun onDestroy() {
        super.onDestroy()
        detachNotificationsPanel()
        AllAppsOverlay.dismiss()
        PinLock.dismissActive()
        if (activeInstance === this) activeInstance = null
        if (pkgReceiver != null) unregisterReceiver(pkgReceiver)
        if (netCallback != null) {
            try {
                getSystemService(android.net.ConnectivityManager::class.java)
                    .unregisterNetworkCallback(netCallback!!)
            } catch (ignored: Exception) {
                // already unregistered
            }
        }
        if (wakeReceiver != null) unregisterReceiver(wakeReceiver)
        handler.removeCallbacksAndMessages(null)
        stopSway(null)
        io.shutdownNow()
        if (sceneHome != null) {
            sceneHome!!.sceneView!!.releaseCache()
            sceneHome!!.release()
        }
        if (wallView != null) {
            wallView!!.setImageDrawable(null)
        }
        if (root != null) {
            root!!.removeAllViews()
        }
        LiquidGlass.clearBakedCaches()
    }

    /**
     * Frosted Liquid Glass surface: tinted luminosity lift, fine frost grain, a soft inner glow at
     * the top, gentle shade at the bottom, and a rim that catches light on the top edge and fades
     * down the sides (no uniform outline).
     */
    class FrostedGlass(val r: Float, val tint: Int, grain: Bitmap?, val density: Float) :
        Drawable() {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = android.graphics.RectF()
        val clip = android.graphics.Path()
        /** 1 = full light-catching rim (dock); lower for small controls like the capsule. */
        var rimStrength = 1f

        init {
            fill.setColor(tint)
            grainPaint.setShader(
                android.graphics.BitmapShader(
                    grain!!,
                    Shader.TileMode.REPEAT,
                    Shader.TileMode.REPEAT,
                )
            )
            rim.setStyle(Paint.Style.STROKE)
            rim.setStrokeWidth(1.2f * density)
        }

        protected override fun onBoundsChange(b: Rect) {
            box.set(b)
            clip.reset()
            clip.addRoundRect(box, r, r, android.graphics.Path.Direction.CW)
            val h = box.height()
            glow.setShader(
                LinearGradient(
                    0f,
                    box.top,
                    0f,
                    box.top + h * 0.45f,
                    0x24FFFFFF,
                    0x00FFFFFF,
                    Shader.TileMode.CLAMP,
                )
            )
            shade.setShader(
                LinearGradient(
                    0f,
                    box.bottom - h * 0.4f,
                    0f,
                    box.bottom,
                    0x00000000,
                    0x1F000000,
                    Shader.TileMode.CLAMP,
                )
            )
            rim.setShader(
                LinearGradient(
                    0f,
                    box.top,
                    0f,
                    box.bottom,
                    intArrayOf(rimA(0x8C), rimA(0x26), rimA(0x0D), rimA(0x1F)),
                    floatArrayOf(0f, 0.25f, 0.75f, 1f),
                    Shader.TileMode.CLAMP,
                )
            )
        }

        fun rimA(a: Int): Int {
            return (Math.round(a * rimStrength) shl 24) or 0xFFFFFF
        }

        public override fun draw(c: Canvas) {
            c.save()
            c.clipPath(clip)
            c.drawRect(box, fill)
            c.drawRect(box, grainPaint)
            c.drawRect(box, glow)
            c.drawRect(box, shade)
            c.restore()
            val inset = rim.getStrokeWidth() / 2f
            c.drawRoundRect(
                box.left + inset,
                box.top + inset,
                box.right - inset,
                box.bottom - inset,
                r - inset,
                r - inset,
                rim,
            )
        }

        /** Focused: brighter glass (tvOS lifts and lightens focused glass controls). */
        fun setLit(lit: Boolean) {
            fill.setColor(if (lit) 0x59FFFFFF else tint)
            invalidateSelf()
        }

        public override fun setAlpha(a: Int) {}

        public override fun setColorFilter(cf: android.graphics.ColorFilter?) {}

        public override fun getOpacity(): Int {
            return android.graphics.PixelFormat.TRANSLUCENT
        }

        public override fun getPadding(padding: Rect): Boolean {
            padding.set(0, 0, 0, 0)
            return false
        }
    }

    /**
     * The launch card, drawn in one pass so nothing distorts: a rounded rect that grows from the
     * card's on-screen rect to full screen while its corners flatten. Banner apps draw the banner
     * centre-cropped exactly like the card, with its edge pixels clamped outward, so the whole
     * screen continues the card's own background; the logo settles at ~42% of the screen.
     */
    class LaunchCard(
        val card: RectF?,
        val r0: Float,
        val art: Bitmap?,
        val icon: Drawable?,
        val color0: Int,
        val color1: Int,
    ) : Drawable() {
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = android.graphics.Matrix()
        val clip = android.graphics.Path()
        val o = RectF()
        val br = RectF()
        var f: Float = 0.toFloat()

        init {
            if (art != null) {
                artPaint.setShader(
                    android.graphics.BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                )
            }
        }

        fun setProgress(f: Float) {
            this.f = f
            invalidateSelf()
        }

        public override fun draw(c: Canvas) {
            val b = getBounds()
            val W = b.width().toFloat()
            val H = b.height().toFloat()
            o.set(
                lerp(card!!.left, 0f, f),
                lerp(card.top, 0f, f),
                lerp(card.right, W, f),
                lerp(card.bottom, H, f),
            )
            val rad = r0 * (1f - f)
            if (art != null) {
                // Banner rect: starts as the card itself, ends centred at 42% of the screen.
                val bw = lerp(card.width(), W * 0.42f, f)
                val bh = lerp(card.height(), H * 0.42f, f)
                br.set(
                    o.centerX() - bw / 2,
                    o.centerY() - bh / 2,
                    o.centerX() + bw / 2,
                    o.centerY() + bh / 2,
                )
                val scale = Math.max(br.width() / art.getWidth(), br.height() / art.getHeight())
                m.setScale(scale, scale)
                m.postTranslate(
                    br.centerX() - art.getWidth() * scale / 2,
                    br.centerY() - art.getHeight() * scale / 2,
                )
                artPaint.getShader()!!.setLocalMatrix(m)
                c.drawRoundRect(o, rad, rad, artPaint)
            } else {
                val t = Math.max(0f, Math.min(1f, (f - 0.55f) / 0.45f))
                fill.setColor(blend(color0, color1, t))
                c.drawRoundRect(o, rad, rad, fill)
                if (icon != null) {
                    val s = lerp(card.height() * 0.55f, H * 0.27f, f)
                    val old = icon.copyBounds()
                    icon.setBounds(
                        (o.centerX() - s / 2).toInt(),
                        (o.centerY() - s / 2).toInt(),
                        (o.centerX() + s / 2).toInt(),
                        (o.centerY() + s / 2).toInt(),
                    )
                    icon.draw(c)
                    icon.setBounds(old)
                }
            }
        }

        public override fun setAlpha(a: Int) {}

        public override fun setColorFilter(cf: android.graphics.ColorFilter?) {}

        public override fun getOpacity(): Int {
            return android.graphics.PixelFormat.TRANSLUCENT
        }

        companion object {

            fun lerp(a: Float, b: Float, t: Float): Float {
                return a + (b - a) * t
            }
        }
    }

    // ---------------------------------------------------------------- keys

    override fun dispatchKeyEvent(ev: KeyEvent): Boolean {
        if (ambientShowcase) {
            if (ev == null) return true
            val action = ev.getAction()
            val code = ev.getKeyCode()
            if (action == KeyEvent.ACTION_DOWN) {
                if (
                    (android.os.SystemClock.uptimeMillis() - ambientEnterTime > 600L &&
                        ev.getRepeatCount() == 0)
                ) {
                    ambientDownKeys.add(code)
                }
                return true
            }
            if (action == KeyEvent.ACTION_UP) {
                if (ambientDownKeys.remove(code)) {
                    exitAmbientShowcase()
                }
                return true
            }
            return true
        }
        if (PowerService.instance == null && ButtonMapper.handleKeyEvent(this, ev)) {
            return true
        }
        if (launchOverlay != null) return true
        // Idle full-screen carousel: the first press only brings the Home Screen back.
        if (idle) {
            if (ev!!.getAction() == KeyEvent.ACTION_DOWN) {
                exitIdle()
                swallowUp = true
            }
            return true
        }
        if (swallowUp && ev!!.getAction() == KeyEvent.ACTION_UP) {
            swallowUp = false
            return true
        }
        resetIdle()
        if (!replayingBack) navSound(this, ev!!) // a replayed Back already clicked
        if (search != null && pickerLayer === search!!.layer && menuLayer == null) {
            return search!!.dispatch(ev!!) || super.dispatchKeyEvent(ev)
        }
        if (AllAppsOverlay.isShowing) {
            return AllAppsOverlay.handleActivityKeyEvent(ev) || super.dispatchKeyEvent(ev!!)
        }
        if (pickerLayer == null && menuLayer == null && PinLock.needsBootUnlock(this)) {
            enforceBootProfilePinIfNeeded()
            return true
        }
        if (pickerLayer == null && menuLayer == null && moveIndex < 0 && keyboardSearch(ev!!))
            return true
        if (pickerLayer == null && menuLayer == null && moveIndex < 0 && holdBackSearch(ev!!))
            return true
        if (
            ev!!.getKeyCode() == KeyEvent.KEYCODE_SEARCH &&
                pickerLayer == null &&
                menuLayer == null &&
                moveIndex < 0
        ) {
            // The remote's search/mic button: open Search and start listening, like tvOS's Siri
            // button.
            if (ev.getAction() == KeyEvent.ACTION_UP) {
                showSearch(null)
                if (search!!.mic != null) search!!.mic!!.requestFocus()
                search!!.listen()
            }
            return true
        }
        if (pickerLayer != null && menuLayer == null) {
            val pk = ev.getKeyCode()
            val pd = ev.getAction() == KeyEvent.ACTION_DOWN
            if (pk == KeyEvent.KEYCODE_BACK) {
                if (!pd && !bootLockActive) closeProfilePicker()
                return true
            }
            if (
                pk == KeyEvent.KEYCODE_MENU ||
                    pk == KeyEvent.KEYCODE_DEL ||
                    pk == KeyEvent.KEYCODE_FORWARD_DEL
            ) {
                if (!pd) {
                    if (
                        (activeNotificationsPanel != null &&
                            activeNotificationsPanel!!.handleMenuOrDeleteKey(getCurrentFocus(), pk))
                    ) {
                        return true
                    }
                    if (pk == KeyEvent.KEYCODE_MENU && !bootLockActive)
                        profileMenu(getCurrentFocus())
                }
                return true
            }
            if (
                (pk == KeyEvent.KEYCODE_DPAD_UP ||
                    pk == KeyEvent.KEYCODE_DPAD_DOWN ||
                    pk == KeyEvent.KEYCODE_DPAD_LEFT ||
                    pk == KeyEvent.KEYCODE_DPAD_RIGHT)
            ) {
                if (
                    (pk == KeyEvent.KEYCODE_DPAD_LEFT &&
                        ev.getRepeatCount() > 0 &&
                        activeNotificationsPanel != null &&
                        activeNotificationsPanel!!.isNotificationCardFocused(getCurrentFocus()))
                ) {
                    return true
                }
                if (pd) {
                    if (
                        activeNotificationsPanel != null &&
                            activeNotificationsPanel!!.handleDpadKey(getCurrentFocus(), pk)
                    ) {
                        return true
                    }
                    pickerMove(pk)
                }
                return true
            }
            if (
                pk == KeyEvent.KEYCODE_DPAD_CENTER ||
                    pk == KeyEvent.KEYCODE_ENTER ||
                    pk == KeyEvent.KEYCODE_NUMPAD_ENTER
            ) {
                val curF = getCurrentFocus()
                if (curF == null || !isDescendantOf(curF, pickerLayer)) {
                    if (pd && !pickerCells.isEmpty()) pickerCells.get(0)!!.requestFocus()
                    return true
                }
            }
            return super.dispatchKeyEvent(ev)
        }
        if (menuLayer != null) {
            val mk = ev.getKeyCode()
            if (
                mk == KeyEvent.KEYCODE_BACK ||
                    mk == KeyEvent.KEYCODE_MENU ||
                    mk == KeyEvent.KEYCODE_ESCAPE
            ) {
                if (ev.getAction() == KeyEvent.ACTION_UP) closeMenu()
                return true
            }
            if (!menuLayer!!.hasFocus() && isModalNavigation(mk)) {
                menuLayer!!.requestFocus()
                return true
            }
            return super.dispatchKeyEvent(ev)
        }
        if (sceneHome != null && sceneHome!!.isSheetOpen) {
            if (!sceneHome!!.sheetLayer!!.hasFocus() && isModalNavigation(ev.getKeyCode())) {
                sceneHome!!.sheetLayer!!.requestFocus()
                return true
            }
            if (sceneHome!!.dispatchKey(ev)) return true
            return super.dispatchKeyEvent(ev)
        }
        if (Scenes.isScenesLook(this) && sceneHome != null) {
            if (sceneHome!!.dispatchKey(ev)) return true
            return super.dispatchKeyEvent(ev)
        }
        if (heroKeys(ev)) return true
        val k = ev.getKeyCode()
        val down = ev.getAction() == KeyEvent.ACTION_DOWN

        if (moveIndex >= 0) {
            val cols = Math.max(1, currentDockCols)
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) moveTo(moveIndex - 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) moveTo(moveIndex + 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down) moveTo(moveIndex - cols)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) moveTo(moveIndex + cols)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE -> {
                    if (down) endMove()
                    return true
                }
                else -> return super.dispatchKeyEvent(ev)
            }
        }
        if (k == KeyEvent.KEYCODE_MENU) {
            if (!down) {
                val i = tiles.indexOf(getCurrentFocus())
                if (i >= 0 && FOLDER_KEY != shown.get(i)!!.key) showOptions(i)
            }
            return true
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!down) {
                if (folderMode) exitFolder() else goTop()
            }
            return true
        }
        return super.dispatchKeyEvent(ev)
    }

    fun interface Status {
        fun get(): String?
    }

    protected override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (CustomMedia.onActivityResult(req, res, data)) return
        if (req == SearchPanel.REQ_VOICE && res == RESULT_OK && search != null)
            search!!.onVoice(data)
    }

    public override fun onRequestPermissionsResult(
        req: Int,
        perms: Array<String>,
        results: IntArray,
    ) {
        super.onRequestPermissionsResult(req, perms, results)
        if (req == SearchPanel.REQ_MIC && search != null) {
            search!!.onMicPermission(
                results.size > 0 && results[0] == PackageManager.PERMISSION_GRANTED
            )
        } else if (req == NotesCalendarWidgets.REQ_CALENDAR_PERM) {
            HomeDashboard.refreshHostDashboardAndFocus(this, HomeDashboard.WIDGET_CALENDAR)
            if (results.size > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                NotesCalendarWidgets.showCalendarModal(this)
            }
        } else if (req == 901) {
            if (sceneHome != null && Scenes.isScenesLook(this)) {
                sceneHome!!.refreshKeepWatching()
            } else {
                loadHero()
            }
        }
    }

    fun interface NameResult {
        fun ok(name: String?)
    }

    fun moveTo(to: Int) {
        var to = to
        val cols = Math.max(1, currentDockCols)
        val last = apps.size - 1 // the folder tile always stays at the end
        if (to > last && moveIndex / cols < last / cols) to = last
        if (to < 0 || to > last || to == moveIndex) return
        val before = tilePositions()
        val e = apps.removeAt(moveIndex)
        apps.add(to, e)
        moveIndex = to
        saveOrder()
        buildGrid()
        focusIndex(to)
        startWiggle(tiles.get(to))
        slideFrom(before)
    }

    /** Design units (1/960 of the screen width), so layout follows the display's resolution. */
    fun dp(v: Float): Int {
        return Math.round(v * unit)
    }

    companion object {

        val COLS = 6
        val SETTINGS_KEY = "special:settings"
        val PRESENT_KEY = "special:present"
        val INPUTS_KEY = "special:inputs"
        val FOLDER_KEY = "special:folder"
        val PREF_ORDER = "order"
        val PREF_HIDDEN = "hidden"
        val PREF_OTHER = "other_apps"
        val TV_SETTINGS = "com.android.tv.settings"

        /** Packages placed first (in this order) until the user rearranges the grid. */
        val DEFAULT_ORDER =
            Arrays.asList<String?>(
                "com.netflix.ninja",
                "com.amazon.amazonvideo.livingroom",
                "org.smarttube.stable",
                "in.startv.hotstar",
                "com.apple.atve.androidtv.appletv",
                "com.spotify.tv.android",
                "com.mitv.tvhome.mitvplus",
                "com.google.android.youtube.tv",
                "org.videolan.vlc",
                "io.github.jqssun.airplay",
            )

        val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
        /**
         * tvOS focused icon is ~1.2x its resting size (303x183 vs 248x148 px in Apple's reference).
         */
        val FOCUS_SCALE = 1.2f
        /** Focus lift with a slight spring, like tvOS. */
        val LIFT = android.view.animation.OvershootInterpolator(1.3f)

        fun customNamePrefs(c: Context): SharedPreferences? {
            return c.getSharedPreferences("app_custom_names", Context.MODE_PRIVATE)
        }

        fun getCustomAppName(c: Context?, key: String?, pkg: String?, fallback: String?): String? {
            val sp = customNamePrefs(c!!)
            if (key != null && !key.isEmpty()) {
                val byKey = sp!!.getString("key:" + key, null)
                if (byKey != null && !byKey.trim({ it <= ' ' }).isEmpty())
                    return byKey.trim({ it <= ' ' })
            }
            if (pkg != null && !pkg.isEmpty()) {
                val byPkg = sp!!.getString("pkg:" + pkg, null)
                if (byPkg != null && !byPkg.trim({ it <= ' ' }).isEmpty())
                    return byPkg.trim({ it <= ' ' })
            }
            return fallback
        }

        fun hasCustomAppName(c: Context?, key: String?, pkg: String?): Boolean {
            val sp = customNamePrefs(c!!)
            if (key != null && !key.isEmpty() && sp!!.contains("key:" + key)) return true
            return pkg != null && !pkg.isEmpty() && sp!!.contains("pkg:" + pkg)
        }

        fun setCustomAppName(c: Context?, key: String?, pkg: String?, customName: String?) {
            val ed = customNamePrefs(c!!)!!.edit()
            val trimmed = if (customName == null) "" else customName.trim({ it <= ' ' })
            if (trimmed.isEmpty()) {
                if (key != null && !key.isEmpty()) ed!!.remove("key:" + key)
                if (pkg != null && !pkg.isEmpty()) ed!!.remove("pkg:" + pkg)
            } else {
                if (key != null && !key.isEmpty()) ed!!.putString("key:" + key, trimmed)
                if (pkg != null && !pkg.isEmpty() && pkg != c.getPackageName()) {
                    ed!!.putString("pkg:" + pkg, trimmed)
                }
            }
            ed!!.apply()
        }

        var activeInstance: MainActivity? = null

        @Volatile var sLowRam1Gb: Boolean? = null

        fun isLowRam1Gb(c: Context?): Boolean {
            if (sLowRam1Gb != null) return sLowRam1Gb!!
            var low = false
            try {
                if (c != null) {
                    val am =
                        c.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager?
                    if (am != null) {
                        val mi = android.app.ActivityManager.MemoryInfo()
                        am.getMemoryInfo(mi)
                        low = mi.totalMem > 0 && mi.totalMem <= 1_100_000_000L
                    }
                }
            } catch (ignored: Throwable) {}

            sLowRam1Gb = low
            return low
        }

        val WALL_KEYS: Array<String?> =
            arrayOf<String?>(
                "photo:tessellated-pavement.jpg",
                "photo:grose-valley.jpg",
                "photo:albury-storm.jpg",
                "photo:aresquiers-beach.jpg",
                "photo:vang-vieng-sunset.jpg",
                "aurora",
                "midnight",
                "sunset",
                "ocean",
                "graphite",
            )
        val WALL_NAME_RESOURCES: IntArray =
            intArrayOf(
                R.string.wallpaper_tessellated_pavement,
                R.string.wallpaper_grose_valley,
                R.string.wallpaper_albury_storm,
                R.string.wallpaper_aresquiers_beach,
                R.string.wallpaper_vang_vieng_sunset,
                R.string.wallpaper_aurora,
                R.string.wallpaper_midnight,
                R.string.wallpaper_sunset,
                R.string.wallpaper_ocean,
                R.string.wallpaper_graphite,
            )

        fun wallName(c: Context?, i: Int): String? {
            if (i < 0 || i >= WALL_NAME_RESOURCES.size) return ""
            return I18n.resourceString(c, WALL_NAME_RESOURCES[i])
        }

        val CUSTOM_WALL_KEY = "custom"
        val FOLDER_SHUFFLE_WALL_KEY = "folder_shuffle"

        /** The bottom darkening that keeps the dock and labels legible, painted into the image. */
        fun bakeShade(b: Bitmap): Bitmap {
            val p = Paint(Paint.DITHER_FLAG)
            p.setShader(
                LinearGradient(
                    0f,
                    0f,
                    0f,
                    b.getHeight().toFloat(),
                    intArrayOf(0x14000000, 0x40000000, -0x4d000000),
                    null,
                    Shader.TileMode.CLAMP,
                )
            )
            Canvas(b).drawRect(0f, 0f, b.getWidth().toFloat(), b.getHeight().toFloat(), p)
            return b
        }

        fun makeWallpaperBase(style: String): Bitmap? {
            val w = 192
            val h = 108
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val base: Int
            val colors: IntArray?
            when (style) {
                "midnight" -> {
                    base = -0xfbf9f1
                    colors = intArrayOf(-0xe4d595, -0xf0c29d, -0xd4e4a2, -0xebdab1, -0xddcf92)
                }
                "sunset" -> {
                    base = -0xebf7ee
                    colors = intArrayOf(-0x4fbed2, -0x71d392, -0x2f75d2, -0x94d572, -0x3fa9c6)
                }
                "ocean" -> {
                    base = -0xfcebe8
                    colors = intArrayOf(-0xf3917a, -0xf4738a, -0xe5b060, -0xf1a192, -0xd58050)
                }
                "graphite" -> {
                    base = -0xf3f3f2
                    colors = intArrayOf(-0xc5c5be, -0xd5d3cc, -0xb5b5ae, -0xd9d9d4, -0xcbc9c2)
                }
                else -> {
                    base = -0xf7f3e2
                    colors = intArrayOf(-0xb4d250, -0xf48074, -0x4fd092, -0x3d85d4, -0xdeaf40)
                }
            }
            c.drawColor(base)
            val blobs =
                arrayOf<FloatArray?>( // centre x, centre y, radius (fractions of width)
                    floatArrayOf(0.14f, 0.18f, 0.62f),
                    floatArrayOf(0.88f, 0.22f, 0.50f),
                    floatArrayOf(0.72f, 0.92f, 0.55f),
                    floatArrayOf(0.20f, 0.95f, 0.42f),
                    floatArrayOf(0.50f, 0.45f, 0.38f),
                )
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
            for (i in colors.indices) {
                val col = colors[i]
                p.setShader(
                    RadialGradient(
                        blobs[i]!![0] * w,
                        blobs[i]!![1] * h,
                        blobs[i]!![2] * w,
                        intArrayOf(col and -0x26000001, col and 0x59FFFFFF, col and 0x00FFFFFF),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
            }
            return b
        }

        /** System/utility apps that get a drawn tvOS-style card instead of their Android art. */
        val TVOS_CARD_PKGS: Set<String?> =
            HashSet<String?>(
                Arrays.asList<String?>(
                    TV_SETTINGS,
                    "com.android.vending",
                    "com.mitv.dream",
                    "com.spotify.tv.android",
                    "com.spotify.music",
                )
            )

        /** tvOS Settings-style gear: toothed ring with a hollow centre. */
        fun drawGear(c: Canvas?, cx: Float, cy: Float, r: Float, color: Int, holeColor: Int) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.setColor(color)
            val teeth = 12
            val tw = r * 0.30f
            val th = r * 0.30f
            for (i in 0 until teeth) {
                c!!.save()
                c.rotate(i * 360f / teeth, cx, cy)
                c.drawRoundRect(
                    cx - tw / 2,
                    cy - r - th * 0.55f,
                    cx + tw / 2,
                    cy - r + th,
                    tw * 0.25f,
                    tw * 0.25f,
                    p,
                )
                c.restore()
            }
            c!!.drawCircle(cx, cy, r, p)
            p.setColor(holeColor)
            c.drawCircle(cx, cy, r * 0.42f, p)
            p.setColor(color)
            p.setStyle(Paint.Style.STROKE)
            p.setStrokeWidth(r * 0.08f)
            c.drawCircle(cx, cy, r * 0.62f, p)
        }

        /**
         * A soft shade along the top so the time and status icons stay legible over bright artwork.
         */
        fun topShade(c: Canvas, w: Int, h: Int) {
            val p = Paint(Paint.DITHER_FLAG)
            p.setShader(
                LinearGradient(0f, 0f, 0f, h * 0.2f, 0x66000000, 0x00000000, Shader.TileMode.CLAMP)
            )
            c.drawRect(0f, 0f, w.toFloat(), h * 0.2f, p)
        }

        /**
         * Resume first: up to six recent Continue Watching titles, then news and recommendations.
         */
        fun mixContinue(
            base: List<Suggestions.Item?>?,
            cw: List<Suggestions.Item?>,
        ): List<Suggestions.Item?> {
            val out = ArrayList<Suggestions.Item?>(cw.subList(0, Math.min(6, cw.size)))
            if (base != null) out.addAll(base)
            return out
        }

        fun colorDistance(x: Int, y: Int): Int {
            return (Math.abs(Color.red(x) - Color.red(y)) +
                Math.abs(Color.green(x) - Color.green(y)) +
                Math.abs(Color.blue(x) - Color.blue(y)))
        }

        fun blendArgb(x: Int, y: Int, t: Float): Int {
            return Color.argb(
                (Color.alpha(x) + (Color.alpha(y) - Color.alpha(x)) * t).toInt(),
                (Color.red(x) + (Color.red(y) - Color.red(x)) * t).toInt(),
                (Color.green(x) + (Color.green(y) - Color.green(x)) * t).toInt(),
                (Color.blue(x) + (Color.blue(y) - Color.blue(x)) * t).toInt(),
            )
        }

        fun blend(x: Int, y: Int, t: Float): Int {
            return Color.rgb(
                (Color.red(x) + (Color.red(y) - Color.red(x)) * t).toInt(),
                (Color.green(x) + (Color.green(y) - Color.green(x)) * t).toInt(),
                (Color.blue(x) + (Color.blue(y) - Color.blue(x)) * t).toInt(),
            )
        }

        /** Average colour of the icon, darkened so white logos stay readable on top of it. */
        fun tintFrom(d: Drawable?): Int {
            if (d == null) return -0xd3d3d2
            val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            val old = d.copyBounds()
            d.setBounds(0, 0, 16, 16)
            d.draw(Canvas(b))
            d.setBounds(old)
            var r: Long = 0
            var g: Long = 0
            var bl: Long = 0
            var n: Long = 0
            for (x in 0..15) {
                for (y in 0..15) {
                    val p = b.getPixel(x, y)
                    if (Color.alpha(p) < 128) continue
                    r += Color.red(p).toLong()
                    g += Color.green(p).toLong()
                    bl += Color.blue(p).toLong()
                    n++
                }
            }
            b.recycle()
            if (n == 0L) return -0xd3d3d2
            val hsv = FloatArray(3)
            Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (bl / n).toInt(), hsv)
            hsv[1] = Math.min(hsv[1], 0.8f)
            hsv[2] = Math.min(hsv[2], 0.5f)
            return Color.HSVToColor(hsv)
        }

        fun loadVisibleAppsForOverlay(c: Context?): List<AppEntry?> {
            if (c == null) return emptyList<AppEntry?>()
            val selfPkg = c.getPackageName()
            val homePrefs = Profiles.homePrefs(c)
            val hidden = homePrefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())
            val orderStr = homePrefs.getString(PREF_ORDER, "")

            val pool = LinkedHashMap<String?, AppEntry?>()
            val inst = activeInstance
            if (inst != null && !inst.all.isEmpty()) {
                for (e in inst.all.values) {
                    if (e != null && e.key != null) pool.put(e.key, e)
                }
            } else {
                val pm = c.getPackageManager()
                val pkgs = HashSet<String?>()
                val cats =
                    arrayOf<String?>(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
                for (ci in cats.indices) {
                    val lb = (ci == 0)
                    val q = Intent(Intent.ACTION_MAIN).addCategory(cats[ci])
                    for (ri in pm!!.queryIntentActivities(q, 0)) {
                        val ai = ri!!.activityInfo
                        if (
                            ai == null || selfPkg == ai.packageName || pkgs.contains(ai.packageName)
                        )
                            continue
                        val e = AppEntry()
                        val cn = ComponentName(ai.packageName, ai.name)
                        e.pkg = ai.packageName
                        e.key = cn.flattenToShortString()
                        e.defaultLabel =
                            if (TV_SETTINGS == e.pkg) I18n.resourceString(c, R.string.text_settings)
                            else ri.loadLabel(pm).toString()
                        e.label = getCustomAppName(c, e.key, e.pkg, e.defaultLabel)
                        e.icon = ri.loadIcon(pm)
                        e.color = tintFrom(e.icon)
                        e.system = (ai.applicationInfo!!.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                        val launch =
                            Intent(Intent.ACTION_MAIN)
                                .setComponent(cn)
                                .addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                                )
                        if (lb) launch.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                        e.launch = launch
                        pool.put(e.key, e)
                        pkgs.add(e.pkg)
                    }
                }
                if (!pkgs.contains(TV_SETTINGS)) {
                    val si = pm!!.getLaunchIntentForPackage(TV_SETTINGS)
                    if (si != null) {
                        si.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                        )
                        val s = AppEntry()
                        s.pkg = TV_SETTINGS
                        s.key = SETTINGS_KEY
                        s.defaultLabel = I18n.resourceString(c, R.string.text_settings)
                        s.label = getCustomAppName(c, s.key, s.pkg, s.defaultLabel)
                        s.system = true
                        s.color = -0xc5c5c4
                        s.launch = si
                        try {
                            val ai = pm.getApplicationInfo(TV_SETTINGS, 0)
                            s.icon = ai.loadIcon(pm)
                            s.color = tintFrom(s.icon)
                        } catch (ignored: Throwable) {}

                        pool.put(s.key, s)
                    }
                }
            }

            val result = ArrayList<AppEntry?>()
            val seenKeys = HashSet<String?>()
            val seenPkgs = HashSet<String?>()
            if (orderStr != null && !orderStr.isEmpty()) {
                for (key in
                    orderStr
                        .split((",").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()) {
                    if (key == null || key.isEmpty()) continue
                    val e = pool.get(key)
                    if (e == null || seenKeys.contains(key)) continue
                    if (INPUTS_KEY == e.key || selfPkg == e.pkg) continue
                    if (hidden!!.contains(e.key) || (e.pkg != null && hidden.contains(e.pkg)))
                        continue
                    if (e.pkg != null && seenPkgs.contains(e.pkg)) continue
                    seenKeys.add(key)
                    if (e.pkg != null) seenPkgs.add(e.pkg)
                    result.add(e)
                }
            }

            val rest = ArrayList<AppEntry?>()
            for (e in pool.values) {
                if (e == null || e.key == null || seenKeys.contains(e.key)) continue
                if (INPUTS_KEY == e.key || selfPkg == e.pkg) continue
                if (hidden!!.contains(e.key) || (e.pkg != null && hidden.contains(e.pkg))) continue
                if (e.pkg != null && seenPkgs.contains(e.pkg)) continue
                seenKeys.add(e.key)
                if (e.pkg != null) seenPkgs.add(e.pkg)
                rest.add(e)
            }
            Collections.sort<AppEntry?>(
                rest,
                { a, b ->
                    val aSettings = SETTINGS_KEY == a!!.key || TV_SETTINGS == a.pkg
                    val bSettings = SETTINGS_KEY == b!!.key || TV_SETTINGS == b.pkg
                    val pa =
                        if (aSettings) 2000
                        else
                            (if (DEFAULT_ORDER.contains(a.pkg)) DEFAULT_ORDER.indexOf(a.pkg)
                            else 1000)
                    val pb =
                        if (bSettings) 2000
                        else
                            (if (DEFAULT_ORDER.contains(b.pkg)) DEFAULT_ORDER.indexOf(b.pkg)
                            else 1000)
                    if (pa != pb) return@sort pa - pb
                    val la = if (a.label != null) a.label else ""
                    val lbStr = if (b.label != null) b.label else ""
                    la!!.compareTo(lbStr!!, ignoreCase = true)
                },
            )
            result.addAll(rest)
            return result
        }

        /**
         * Android TV's system click on D-pad moves, select and Back (Settings -> Home -> Navigation
         * sounds).
         */
        fun navSound(c: Context?, ev: KeyEvent) {
            if (ev.getAction() != KeyEvent.ACTION_DOWN) return
            when (ev.getKeyCode()) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> Clicks.move(c, ev.getKeyCode())
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> if (ev.getRepeatCount() == 0) Clicks.select(c)
                KeyEvent.KEYCODE_BACK -> if (ev.getRepeatCount() == 0) Clicks.back(c)
                else -> {}
            }
        }

        fun triggerBuiltInAmbient(c: Context?) {
            if (activeInstance != null && activeInstance!!.resumed) {
                activeInstance!!.runOnUiThread({
                    activeInstance!!.lockScreenActive = false
                    activeInstance!!.lockScreenFromExternal = false
                    if (activeInstance!!.sceneHome != null) {
                        activeInstance!!.sceneHome!!.sceneView!!.isLockScreenMode = false
                    }
                    activeInstance!!.enterAmbientShowcase()
                })
                return
            }
            try {
                val i =
                    Intent(c, MainActivity::class.java)
                        .putExtra("panel", "ambient")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                c!!.startActivity(i)
            } catch (ignored: Exception) {}
        }

        /**
         * Opens the All Apps / App Library overlay in Night Scenes, or Other Apps / app grid in
         * Classic Mode.
         */
        fun triggerAllApps(c: Context?) {
            if (c == null) return
            if (activeInstance != null && activeInstance!!.resumed) {
                activeInstance!!.runOnUiThread({ activeInstance!!.openAllAppsFromShortcut() })
                return
            }
            try {
                val i =
                    Intent(c, MainActivity::class.java)
                        .putExtra("panel", "all_apps")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                c.startActivity(i)
            } catch (ignored: Exception) {}
        }

        fun triggerLockScreen(c: Context?) {
            if (activeInstance != null && activeInstance!!.resumed) {
                activeInstance!!.runOnUiThread({ activeInstance!!.enterLockScreen(false) })
                return
            }
            try {
                val i =
                    Intent(c, MainActivity::class.java)
                        .putExtra("panel", "lock")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                c!!.startActivity(i)
            } catch (ignored: Exception) {}
        }

        /** How long Back is held on Home to open Search. */
        val BACK_HOLD_MS: Long = 1000

        // During first composition, never pass a held OK through to a tile behind a modal.
        internal fun isModalNavigation(code: Int): Boolean {
            return ((code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_CENTER) ||
                code == KeyEvent.KEYCODE_ENTER ||
                code == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                code == KeyEvent.KEYCODE_BUTTON_A)
        }

        fun isDescendantOf(v: View?, ancestor: ViewGroup?): Boolean {
            if (v == null || ancestor == null) return false
            var p: android.view.ViewParent? = v.getParent()
            while (p != null) {
                if (p === ancestor) return true
                p = p.getParent()
            }
            return false
        }

        fun releaseOverlayTreeResources(v: View?) {
            if (v == null) return
            try {
                val bg = v.getBackground()
                if (bg is LiquidGlass) {
                    (bg as LiquidGlass).releaseBake()
                }
                if (v is ImageView) {
                    (v as ImageView).setImageDrawable(null)
                }
                if (v is ViewGroup) {
                    val vg = v as ViewGroup?
                    for (i in 0 until vg!!.getChildCount()) {
                        releaseOverlayTreeResources(vg.getChildAt(i))
                    }
                }
            } catch (ignored: Throwable) {}
        }
    }
}
