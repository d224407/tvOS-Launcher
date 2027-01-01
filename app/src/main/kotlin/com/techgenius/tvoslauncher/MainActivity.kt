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

    private var scenesSyncedOnCreate: Boolean = false
    private var wasStopped: Boolean = false
    private var fromHomeNewIntent: Boolean = false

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

    private fun ensureTvListingsPermission() {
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

    // ---------------------------------------------------------------- layout

    fun buildChrome() {
        root = FrameLayout(this)
        root!!.setBackground(null)

        // One ambient wallpaper for every app. It is drawn tiny and upscaled, so it is already
        // soft; a slow drift keeps it alive without a per-frame blur on this weak GPU.
        wallView = ImageView(this)
        wallView!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
        wallStyle =
            Profiles.homePrefs(this)!!.getString("wallpaper", "photo:tessellated-pavement.jpg")
        if (!Scenes.isScenesLook(this)) {
            setWallpaper(wallStyle)
        }
        root!!.addView(wallView, match())

        sceneHome = SceneHome(this)
        root!!.addView(sceneHome!!.sceneView, match())

        heroBack = heroLayer()
        heroFront = heroLayer()
        root!!.addView(heroBack, match())
        root!!.addView(heroFront, match())

        shade = View(this)
        shade!!.setBackground(
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x14000000, 0x40000000, -0x4d000000),
            )
        )
        root!!.addView(shade, match())
        shade!!.setVisibility(View.GONE) // baked into wallpaper + artwork instead

        // Left-side scrim so the carousel's title and text stay legible over any artwork.
        heroScrim = View(this)
        heroScrim!!.setBackground(
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(-0x34000000, 0x66000000, 0x00000000),
            )
        )
        heroScrim!!.setAlpha(0f)
        heroScrim!!.setVisibility(View.GONE)
        root!!.addView(
            heroScrim,
            FrameLayout.LayoutParams(screenW * 3 / 4, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        scroll = ShelfScrollView(this)
        scroll!!.setVerticalScrollBarEnabled(false)
        scroll!!.setOverScrollMode(View.OVER_SCROLL_NEVER)
        scroll!!.setClipChildren(false)
        scroll!!.setFillViewport(true)
        scroll!!.setOnScrollChangeListener({ v, x, y, ox, oy ->
            if (y == oy) return@setOnScrollChangeListener
            val ca = clockAlpha()
            if (
                launchOverlay == null &&
                    !statusFocused() &&
                    Math.abs(clockBox!!.getAlpha() - ca) > 0.005f
            ) {
                clockBox!!.setAlpha(ca)
            }
            if (
                launchOverlay == null &&
                    !Scenes.isScenesLook(this) &&
                    Scenes.isClassicBigClockEnabled(this) &&
                    sceneHome != null
            ) {
                sceneHome!!.sceneView!!.setAlpha(if (folderMode) 0f else ca)
            }
            if (launchOverlay == null && !switcher!!.isFocused()) {
                val sa = if (folderMode) 0f else ca
                if (Math.abs(switcher!!.getAlpha() - sa) > 0.005f) switcher!!.setAlpha(sa)
            }
            if (launchOverlay == null && weatherCard != null && !weatherCard!!.isFocused()) {
                val wa = weatherAlpha()
                if (Math.abs(weatherCard!!.getAlpha() - wa) > 0.005f) weatherCard!!.setAlpha(wa)
            }
            val dockMaxY = shelfH + tileH + 2 * dockPadV
            if (dockRow != null && (y < dockMaxY || oy < dockMaxY)) {
                dockRow!!.invalidate()
            }
        })

        content = LinearLayout(this)
        content!!.setOrientation(LinearLayout.VERTICAL)
        content!!.setClipChildren(false)
        content!!.setClipToPadding(false)
        content!!.setPadding(0, 0, 0, dp(80f))
        scroll!!.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root!!.addView(scroll, match())

        // Top shelf: header shown only inside the More Apps folder.
        val shelf = FrameLayout(this)
        shelf.setClipChildren(false)
        shelf.setClipToPadding(false)
        shelfView = shelf
        buildHeroInfo(shelf)
        buildClassicShelfOverlays(shelf)
        titleBox = LinearLayout(this)
        titleBox!!.setOrientation(LinearLayout.VERTICAL)
        titleBox!!.setPadding(side, 0, side, dp(26f))
        shelfTitle = text(46f, Ui.font(this, "display"), 1f)
        shelfTitle!!.setSingleLine(true)
        shelfTitle!!.setEllipsize(TextUtils.TruncateAt.END)
        shelfHint = text(15f, Ui.font(this, "regular"), 0.6f)
        titleBox!!.addView(shelfTitle)
        titleBox!!.addView(shelfHint)
        shelf.addView(
            titleBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM,
            ),
        )
        // Wide, thin chevron above the dock, as on tvOS.
        val cw = dp(30f)
        val ch = dp(9f)
        val cb = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888)
        val cp = Paint(Paint.ANTI_ALIAS_FLAG)
        cp.setColor(-0x33000001)
        cp.setStyle(Paint.Style.STROKE)
        cp.setStrokeWidth(dp(2f).toFloat())
        cp.setStrokeCap(Paint.Cap.ROUND)
        cp.setStrokeJoin(Paint.Join.ROUND)
        val cpath = android.graphics.Path()
        val pad = dp(2f).toFloat()
        cpath.moveTo(pad, ch - pad)
        cpath.lineTo(cw / 2f, pad)
        cpath.lineTo(cw - pad, ch - pad)
        Canvas(cb).drawPath(cpath, cp)
        val chevronView = ImageView(this)
        chevronView.setImageBitmap(cb)
        chevron = chevronView
        val chp = FrameLayout.LayoutParams(cw, ch, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        chp.bottomMargin = dp(14f)
        shelf.addView(chevron, chp)
        content!!.addView(
            shelf,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, shelfH),
        )

        // tvOS 26 status row (per Apple's Control Center reference): plain time, then a glass
        // Control Center button and the profile avatar; each turns white/lifts when focused.
        val btn = dp(34f)
        clockBox = LinearLayout(this)
        clockBox!!.setOrientation(LinearLayout.HORIZONTAL)
        clockBox!!.setGravity(Gravity.CENTER_VERTICAL)
        clockBox!!.setClipChildren(false)
        val time = TextClock(this)
        statusClock = time
        Ui.textSize(time, 16f)
        time.setTypeface(Ui.font(this, "medium"))
        time.setTextColor(Color.WHITE)
        time.setShadowLayer(dp(6f).toFloat(), 0f, dp(1f).toFloat(), 0x66000000)
        updateStatusClockFormat()
        time.setAllCaps(true)
        // Internet status, left of the time: white when online, orange when there is no internet.
        netIcon = ImageView(this)
        val nlp = LinearLayout.LayoutParams(dp(24f), dp(20f))
        nlp.rightMargin = dp(8f)
        // Liquid Glass capsule behind the network icon and time, matching the top-right glass
        // buttons.
        val timeChip = LinearLayout(this)
        timeChip.setOrientation(LinearLayout.HORIZONTAL)
        timeChip.setGravity(Gravity.CENTER_VERTICAL)
        timeChip.setPadding(dp(12f), 0, dp(14f), 0)
        val chipGlass =
            LiquidGlass(btn / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        chipGlass.lens = dp(4f).toFloat()
        timeChip.setBackground(chipGlass)
        timeChipView = timeChip
        time.setShadowLayer(dp(8f).toFloat(), 0f, dp(1f).toFloat(), -0x67000000)
        timeChip.addView(netIcon, nlp)
        timeChip.addView(time)
        clockBox!!.addView(
            timeChip,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, btn),
        )

        // Classic Big Clock Weather Shortcut button in top-right status row (when Big Clock is
        // enabled on Classic look)
        classicWeatherButton = ImageView(this)
        classicWeatherButton!!.setScaleType(ImageView.ScaleType.CENTER)
        classicWeatherButton!!.setImageBitmap(Glyphs.get("cloud", dp(19f), Color.WHITE))
        val cwxGlass =
            LiquidGlass(btn / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        cwxGlass.lens = dp(4f).toFloat()
        classicWeatherButton!!.setBackground(cwxGlass)
        classicWeatherButton!!.setFocusable(true)
        classicWeatherButton!!.setClickable(true)
        val cwxlp = LinearLayout.LayoutParams(btn, btn)
        cwxlp.leftMargin = dp(12f)
        clockBox!!.addView(classicWeatherButton, cwxlp)
        val cwxLit = GradientDrawable()
        cwxLit.setShape(GradientDrawable.OVAL)
        cwxLit.setColor(Color.WHITE)
        classicWeatherButton!!.setOnFocusChangeListener({ v, has ->
            classicWeatherButton!!.setBackground(if (has) cwxLit else cwxGlass)
            classicWeatherButton!!.setImageBitmap(
                Glyphs.get("cloud", dp(19f), if (has) -0xeeeeec else Color.WHITE)
            )
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
            if (has) onClassicNonAppFocused()
        })
        classicWeatherButton!!.setOnClickListener({ v -> showWeather() })

        // Refresh: reloads every part of the carousel (recommendations, news, Continue Watching)
        // and weather.
        refreshButton = ImageView(this)
        refreshButton!!.setScaleType(ImageView.ScaleType.CENTER)
        refreshButton!!.setImageBitmap(Glyphs.get("refresh", dp(20f), Color.WHITE))
        val rfGlass =
            LiquidGlass(btn / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        rfGlass.lens = dp(4f).toFloat()
        refreshButton!!.setBackground(rfGlass)
        refreshButton!!.setFocusable(true)
        refreshButton!!.setClickable(true)
        val rblp = LinearLayout.LayoutParams(btn, btn)
        rblp.leftMargin = dp(12f)
        clockBox!!.addView(refreshButton, rblp)
        val rfLit = GradientDrawable()
        rfLit.setShape(GradientDrawable.OVAL)
        rfLit.setColor(Color.WHITE)
        refreshButton!!.setOnFocusChangeListener({ v, has ->
            refreshButton!!.setBackground(if (has) rfLit else rfGlass)
            refreshButton!!.setImageBitmap(
                Glyphs.get("refresh", dp(20f), if (has) -0xeeeeec else Color.WHITE)
            )
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
            if (has) onClassicNonAppFocused()
        })
        refreshButton!!.setOnClickListener({ v -> refreshAll() })

        // Search, beside Control Center: apps, settings, and movies and shows on every service.
        searchButton = ImageView(this)
        searchButton!!.setScaleType(ImageView.ScaleType.CENTER)
        searchButton!!.setImageBitmap(Glyphs.get("search", dp(20f), Color.WHITE))
        val seGlass =
            LiquidGlass(btn / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        seGlass.lens = dp(4f).toFloat()
        searchButton!!.setBackground(seGlass)
        searchButton!!.setFocusable(true)
        searchButton!!.setClickable(true)
        val sblp = LinearLayout.LayoutParams(btn, btn)
        sblp.leftMargin = dp(12f)
        clockBox!!.addView(searchButton, sblp)
        val seLit = GradientDrawable()
        seLit.setShape(GradientDrawable.OVAL)
        seLit.setColor(Color.WHITE)
        searchButton!!.setOnFocusChangeListener({ v, has ->
            searchButton!!.setBackground(if (has) seLit else seGlass)
            searchButton!!.setImageBitmap(
                Glyphs.get("search", dp(20f), if (has) -0xeeeeec else Color.WHITE)
            )
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
            if (has) onClassicNonAppFocused()
        })
        searchButton!!.setOnClickListener({ v -> showSearch(null) })
        searchButton!!.setVisibility(
            if (SceneHome.isSearchShortcutEnabled(this)) View.VISIBLE else View.GONE
        )

        ccButton = ImageView(this)
        ccButton!!.setScaleType(ImageView.ScaleType.CENTER)
        ccButton!!.setImageBitmap(Glyphs.get("controls", dp(20f), Color.WHITE))
        val ccGlass =
            LiquidGlass(btn / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        ccGlass.lens = dp(4f).toFloat()
        ccButton!!.setBackground(ccGlass)
        ccButton!!.setFocusable(true)
        ccButton!!.setClickable(true)
        val cblp = LinearLayout.LayoutParams(btn, btn)
        cblp.leftMargin = dp(12f)
        clockBox!!.addView(ccButton, cblp)
        val ccLit = GradientDrawable()
        ccLit.setShape(GradientDrawable.OVAL)
        ccLit.setColor(Color.WHITE)
        ccButton!!.setOnFocusChangeListener({ v, has ->
            ccButton!!.setBackground(if (has) ccLit else ccGlass)
            ccButton!!.setImageBitmap(
                Glyphs.get("controls", dp(20f), if (has) -0xeeeeec else Color.WHITE)
            )
            v!!
                .animate()!!
                .scaleX(if (has) 1.12f else 1f)
                .scaleY(if (has) 1.12f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
            if (has) onClassicNonAppFocused()
        })
        ccButton!!.setOnClickListener({ v -> showControlCenter() })

        val av = btn
        val avatar = ImageView(this)
        avatar.setImageBitmap(Profiles.avatar(this, Profiles.current(this)!!, av))
        avatar.setFocusable(true)
        avatar.setClickable(true)
        avatar.setOutlineProvider(
            object : ViewOutlineProvider() {
                public override fun getOutline(v: View?, o: Outline?) {
                    o!!.setOval(0, 0, v!!.getWidth(), v.getHeight())
                }
            }
        )
        avatar.setClipToOutline(true)
        avatarView = avatar
        avatarSize = av
        avatar.setVisibility(if (Profiles.list(this).size > 1) View.VISIBLE else View.GONE)
        val alp = LinearLayout.LayoutParams(av, av)
        alp.leftMargin = dp(12f)
        clockBox!!.addView(avatar, alp)
        val avRing = GradientDrawable()
        avRing.setShape(GradientDrawable.OVAL)
        avRing.setColor(Color.TRANSPARENT)
        avRing.setStroke(dp(2f), Color.WHITE)
        avatar.setOnFocusChangeListener({ v, has ->
            avatar.setForeground(if (has) avRing else null)
            v!!
                .animate()!!
                .withLayer()
                .scaleX(if (has) 1.14f else 1f)
                .scaleY(if (has) 1.14f else 1f)
                .setDuration(180)
                .setInterpolator(LIFT)
                .start()
            if (has) onClassicNonAppFocused()
        })
        avatar.setOnClickListener({ v -> showProfilePicker(false) })

        // Room around the buttons for their focus growth (1.12x / 1.18x) so nothing is clipped;
        // the margins shrink by the same amount, so the row sits exactly where it did.
        val grow = dp(6f)
        clockBox!!.setPadding(grow, grow, grow, grow)
        clockBox!!.setClipToPadding(false)
        val clp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                btn + 2 * grow,
                Gravity.TOP or Gravity.END,
            )
        clp.topMargin = dp(24f) - grow
        clp.rightMargin = dockOuter - grow
        root!!.addView(clockBox, clp)
        watchNetwork()

        // Weather overview in the top-left corner, over the top shelf; OK opens the forecast.
        weatherCard = WeatherView(this, false, unit)
        weatherGlass =
            LiquidGlass(
                    dp(WeatherView.COMPACT_H) / 2f,
                    0x2E000000,
                    glassSource,
                    screenW,
                    screenH,
                    unit,
                )
                .adaptive()
        weatherGlass!!.lens = dp(6f).toFloat()
        weatherCard!!.setBackground(weatherGlass)
        weatherCard!!.setFocusable(true)
        weatherCard!!.setClickable(true)
        weatherCard!!.setOnFocusChangeListener({ v, has ->
            weatherGlass!!.setLit(has)
            if (has) {
                v!!.setAlpha(1f)
                onClassicNonAppFocused()
            }
            v!!
                .animate()!!
                .scaleX(if (has) 1.05f else 1f)
                .scaleY(if (has) 1.05f else 1f)
                .translationZ((if (has) dp(10f) else 0).toFloat())
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
        })
        weatherCard!!.setPivotX(0f)
        weatherCard!!.setPivotY(0f)
        weatherCard!!.setOnClickListener({ v -> showWeather() })
        // Top left, level with the status row and inside the same 48 px edge margin.
        val wlp =
            FrameLayout.LayoutParams(
                dp(WeatherView.COMPACT_W),
                dp(WeatherView.COMPACT_H),
                Gravity.TOP or Gravity.START,
            )
        wlp.topMargin = dp(24f)
        wlp.leftMargin = dockOuter
        root!!.addView(weatherCard, wlp)
        root!!.addView(sceneHome!!.overlay, match())

        launchDimView =
            object : View(this) {
                public override fun hasOverlappingRendering(): Boolean {
                    return false
                }
            }
        launchDimView!!.setBackgroundColor(-0x1000000)
        launchDimView!!.setAlpha(0f)
        launchDimView!!.setVisibility(View.GONE)
        root!!.addView(launchDimView, match())

        updateWeather()

        I18n.keepLtr(this, root)
        setContentView(root)
    }

    fun syncClassicClockAndWeatherUi() {
        val scenes = Scenes.isScenesLook(this)
        if (scenes) {
            if (sceneHome != null) sceneHome!!.sceneView!!.isClassicClockOnlyMode = false
            if (classicWeatherButton != null) classicWeatherButton!!.setVisibility(View.GONE)
            return
        }
        val bigClock = Scenes.isClassicBigClockEnabled(this)
        if (timeChipView != null) {
            timeChipView!!.setVisibility(if (bigClock) View.GONE else View.VISIBLE)
        }
        val showWxShortcut =
            bigClock && SceneHome.isWeatherShortcutEnabled(this) && Weather.enabled(this)
        if (classicWeatherButton != null) {
            classicWeatherButton!!.setVisibility(if (showWxShortcut) View.VISIBLE else View.GONE)
        }
        if (searchButton != null) {
            searchButton!!.setVisibility(
                if (SceneHome.isSearchShortcutEnabled(this)) View.VISIBLE else View.GONE
            )
        }
        if (weatherCard != null) {
            val showCard =
                (!bigClock &&
                    SceneHome.isWeatherShortcutEnabled(this) &&
                    Weather.enabled(this) &&
                    Weather.cached(this) != null)
            if (!showCard && weatherCard!!.isFocused()) focusTop()
            weatherCard!!.setVisibility(if (showCard) View.VISIBLE else View.GONE)
        }
        if (sceneHome != null) {
            if (wallView != null && wallView!!.getDrawable() is BitmapDrawable) {
                sceneHome!!
                    .sceneView!!
                    .setClassicWallpaperBitmap(
                        (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
                    )
            }
            sceneHome!!.sceneView!!.isClassicClockOnlyMode = bigClock
            sceneHome!!.sceneView!!.setVisibility(if (bigClock) View.VISIBLE else View.GONE)
            if (bigClock) {
                sceneHome!!.sceneView!!.syncSettings()
                sceneHome!!.sceneView!!.start()
                sceneHome!!.sceneView!!.setAlpha(if (folderMode) 0f else clockAlpha())
            } else {
                sceneHome!!.sceneView!!.stop()
                sceneHome!!.sceneView!!.releaseCache()
            }
        }
    }

    fun applyLookMode() {
        val scenes = Scenes.isScenesLook(this)
        if (sceneHome != null) {
            sceneHome!!.overlay!!.setVisibility(if (scenes) View.VISIBLE else View.GONE)
            if (scenes) {
                sceneHome!!.sceneView!!.isClassicClockOnlyMode = false
                sceneHome!!.sceneView!!.setVisibility(View.VISIBLE)
                sceneHome!!.sceneView!!.setAlpha(1f)
                sceneHome!!.sceneView!!.syncSettings()
                sceneHome!!.sceneView!!.start()
                sceneHome!!.refreshWhoBar()
                sceneHome!!.refreshMoonBtn()
                sceneHome!!.refreshKeepWatching()
                sceneHome!!.refreshDashboard()
                sceneHome!!.rebuildDock()
            }
        }
        if (scenes) {
            if (wallView!!.getDrawable() is BitmapDrawable) {
                val wb = (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
                wallView!!.setImageDrawable(null)
                if (wb != null && !wb.isRecycled()) wb.recycle()
            }
            if (wallBlur != null && !wallBlur!!.isRecycled()) {
                wallBlur!!.recycle()
                wallBlur = null
            }
            if (content != null) {
                while (content!!.getChildCount() > 1) {
                    val child = content!!.getChildAt(1)
                    content!!.removeViewAt(1)
                    releaseOverlayTreeResources(child)
                }
            }
            tiles.clear()
            dockRow = null
            if (classicDashboardBox != null) {
                val p = classicDashboardBox!!.getParent() as ViewGroup?
                if (p != null) p.removeView(classicDashboardBox)
                releaseOverlayTreeResources(classicDashboardBox)
                classicDashboardBox = null
            }
            classicDashboardCards.clear()
        } else {
            if (sceneHome != null) sceneHome!!.clearTransientMemory()
            if (wallView!!.getDrawable() == null) {
                setWallpaper(wallStyle)
            }
            if (tiles.isEmpty()) {
                buildGrid()
            }
            if (classicDashboardBox == null) {
                refreshClassicDashboard()
            }
        }
        wallView!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
        heroBack!!.setVisibility(View.GONE)
        heroFront!!.setVisibility(View.GONE)
        scroll!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
        heroInfo!!.setVisibility(View.GONE)
        heroDots!!.setVisibility(View.GONE)
        if (switcher != null) switcher!!.setVisibility(View.GONE)
        clockBox!!.setVisibility(if (scenes) View.GONE else View.VISIBLE)
        syncClassicClockAndWeatherUi()
        if (scenes && sceneHome != null) {
            sceneHome!!.focusDock(sceneHome!!.focusedDockIdx)
        } else {
            focusIndex(focusedIndex)
        }
    }

    fun recomputeClassicTileGeometry() {
        val compact = Scenes.isClassicCompactDockEnabled(this)
        if (compact) {
            gap = dp(14f)
            tileW = dp(64f)
            tileH = dp(64f)
            radius = dp(15f)
            labelH = dp(26f)
            currentDockCols = Math.min(10, Math.max(6, (screenW - 2 * side + gap) / (tileW + gap)))
            shelfH = (screenH * 0.77f).toInt()
        } else {
            gap = dp(24f)
            tileW = (screenW - 2 * side - (COLS - 1) * gap) / COLS
            tileH = tileW * 3 / 5
            labelH = dp(30f)
            radius = Math.round(tileW * 0.118f)
            currentDockCols = COLS
            shelfH = (screenH * 0.72f).toInt()
        }
        val shelfChild =
            if ((content != null && content!!.getChildCount() > 0)) content!!.getChildAt(0)
            else null
        if (
            shelfChild != null &&
                shelfChild.getLayoutParams() != null &&
                shelfChild.getLayoutParams()!!.height != shelfH
        ) {
            shelfChild.getLayoutParams()!!.height = shelfH
            shelfChild.requestLayout()
        }
    }

    fun buildGrid() {
        stopWiggle()
        recomputeClassicTileGeometry()
        shown.clear()
        effectiveOtherApps.clear()

        val cols = Math.max(1, currentDockCols)
        val focusGrowX = Math.round(tileW * (FOCUS_SCALE - 1f) / 2f)
        val focusGrowY = Math.round(tileH * (FOCUS_SCALE - 1f) / 2f)
        val focusedRimMargin = dp(12f)
        val dockPadH = focusGrowX + focusedRimMargin
        val dockPadVScaled = focusGrowY + focusedRimMargin

        effectiveOtherApps.addAll(otherApps)
        if (folderMode && effectiveOtherApps.isEmpty()) {
            folderMode = false
        }
        if (folderMode) {
            shown.addAll(effectiveOtherApps)
        } else {
            shown.addAll(apps)
            if (!effectiveOtherApps.isEmpty()) shown.add(folderEntry())
        }
        // Like tvOS, the home grid has no big title; only the folder gets a header.
        titleBox!!.setVisibility(if (folderMode) View.VISIBLE else View.GONE)
        chevron!!.setVisibility(if (folderMode) View.GONE else View.VISIBLE)
        shelfTitle!!.setText(I18n.resourceString(this, R.string.text_other_apps_bdcc9c))
        shelfHint!!.setText(
            I18n.resourceString(this, R.string.text_back_to_return_hold_ok_for_options)
        )

        // Removing the focused card would make Android hand focus to the first card (and scroll
        // to the top); block that while rebuilding \u2014 callers focus the right card afterwards.
        content!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        while (content!!.getChildCount() > 1) content!!.removeViewAt(1)
        tiles.clear()
        var row: LinearLayout? = null
        val rowInnerW = cols * tileW + (cols - 1) * gap
        for (i in shown.indices) {
            val inDockRow = hasDock() && i < cols
            val startNewRow = (i % cols == 0)
            if (startNewRow) {
                row = LinearLayout(this)
                row.setOrientation(LinearLayout.HORIZONTAL)
                row.setClipChildren(false)
                row.setClipToPadding(false)
                if (i == 0 && hasDock()) {
                    // tvOS dock: the top row sits on one frosted glass panel, centered with
                    // symmetrical focus margins.
                    row.setPadding(dockPadH, dockPadVScaled, dockPadH, dockPadVScaled)
                    val rlp =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    rlp.gravity = Gravity.CENTER_HORIZONTAL
                    rlp.bottomMargin = dockGapBelow()
                    row.setBackground(dockBackground())
                    dockRow = row
                    content!!.addView(row, rlp)
                } else {
                    row.setPadding(dockPadH, 0, dockPadH, 0)
                    val rlp =
                        LinearLayout.LayoutParams(
                            rowInnerW + 2 * dockPadH,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        )
                    rlp.gravity = Gravity.CENTER_HORIZONTAL
                    rlp.bottomMargin = gap / 2
                    content!!.addView(row, rlp)
                }
            }
            val lp = LinearLayout.LayoutParams(tileW, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (!startNewRow) lp.leftMargin = gap
            row!!.addView(
                makeCell(shown.get(i), i, inDockRow, tileW, tileH, radius.toFloat(), labelH),
                lp,
            )
        }
        content!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
    }

    fun makeCell(
        a: AppEntry?,
        index: Int,
        inDock: Boolean,
        cardW: Int,
        cardH: Int,
        cardRadius: Float,
        cellLabelH: Int,
    ): View? {
        val cell = LinearLayout(this)
        cell.setOrientation(LinearLayout.VERTICAL)
        cell.setClipChildren(false)

        val tile = HomeTiles.tile(this, a!!, cardW == cardH, cardRadius)
        val label = HomeTiles.caption(this, a.label!!)
        label.setAlpha(0f)
        cell.addView(tile, LinearLayout.LayoutParams(cardW, cardH))
        if (!inDock) cell.addView(label, LinearLayout.LayoutParams(cardW, cellLabelH))

        tile.setOnFocusChangeListener({ v, has ->
            if (has) {
                cell.setTranslationZ(dp(10f).toFloat())
                if (moveIndex >= 0) {
                    // Rebuilt while moving: appear already lifted, or every step would "pop".
                    v!!.setScaleX(FOCUS_SCALE)
                    v.setScaleY(FOCUS_SCALE)
                    label.setAlpha(1f)
                    label.setTranslationY(cardH * (FOCUS_SCALE - 1f) / 2f)
                } else {
                    v!!
                        .animate()!!
                        .scaleX(FOCUS_SCALE)
                        .scaleY(FOCUS_SCALE)
                        .setDuration(180)
                        .setInterpolator(LIFT)
                        .start()
                    label
                        .animate()!!
                        .alpha(1f)
                        .translationY(cardH * (FOCUS_SCALE - 1f) / 2f)
                        .setDuration(160)
                        .start()
                }
                onTileFocused(index)
            } else {
                cell.setTranslationZ(0f)
                stopSway(v)
                v!!.animate()!!.scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(EASE).start()
                label.animate()!!.alpha(0f).translationY(0f).setDuration(120).start()
            }
        })
        tile.setCameraDistance(9000 * unit)
        tile.setOnClickListener({ v ->
            if (moveIndex >= 0 || launchOverlay != null) return@setOnClickListener
            stopSway(v)
            if (FOLDER_KEY == a.key) {
                enterFolder()
            } else if (SETTINGS_KEY == a.key || TV_SETTINGS == a.pkg) {
                if (sceneHome != null) sceneHome!!.showGearSheet(v) else launchAnimated(v, a)
            } else {
                launchAnimated(v, a)
            }
        })
        tile.setOnLongClickListener({ v ->
            if (moveIndex < 0 && FOLDER_KEY != a.key) showOptions(index)
            true
        })
        tiles.add(tile)
        return cell
    }

    fun setWallpaper(style: String?) {
        var wp: Bitmap? = null
        if (wallPrefetch != null && style == wallPrefetchStyle) {
            try {
                wp = wallPrefetch!!.get()
            } catch (ignored: Exception) {
                // generate below
            }
        }
        wallPrefetch = null
        if (wp == null) wp = makeWallpaper(style)
        val oldWp =
            if (wallView!!.getDrawable() is BitmapDrawable)
                (wallView!!.getDrawable() as BitmapDrawable).getBitmap()
            else null
        wallView!!.setImageBitmap(wp)
        if (sceneHome != null) {
            sceneHome!!.sceneView!!.setClassicWallpaperBitmap(wp)
        }
        if (oldWp != null && oldWp != wp && !oldWp.isRecycled()) oldWp.recycle()
        val oldBlur = wallBlur
        wallBlur = Ui.glassBackdrop(wp, 192, 108)
        if (!Scenes.isScenesLook(this) && (!heroShown || heroBlur == null)) glassBg = wallBlur
        if (oldBlur != null && oldBlur != wallBlur && !oldBlur.isRecycled()) oldBlur.recycle()
        invalidateGlass()
    }

    fun invalidateGlass() {
        if (dockRow != null) dockRow!!.invalidate()
        if (clockBox != null) clockBox!!.invalidate()
        if (timeChipView != null) timeChipView!!.invalidate()
        if (classicWeatherButton != null) classicWeatherButton!!.invalidate()
        if (refreshButton != null) refreshButton!!.invalidate()
        if (searchButton != null) searchButton!!.invalidate()
        if (ccButton != null) ccButton!!.invalidate()
        if (weatherCard != null) weatherCard!!.invalidate()
        for (c in classicCwCards) c!!.invalidate()
        for (c in classicDashboardCards) c!!.invalidate()
        if (sceneHome != null) sceneHome!!.invalidateSceneGlass()
        if (menuLayer != null && menuLayer!!.getChildCount() > 0)
            menuLayer!!.getChildAt(0)!!.invalidate()
    }

    fun makeWallpaper(style: String?): Bitmap {
        val wb = CustomMedia.getPreferredWallpaperBounds(this)
        val reqW = wb[0]
        val reqH = wb[1]
        if (CustomMedia.isCustomWallpaperEnabled(this, CustomMedia.SCOPE_CLASSIC)) {
            val subMode = CustomMedia.getCustomWallpaperSubMode(this, CustomMedia.SCOPE_CLASSIC)
            if (subMode == CustomMedia.CUSTOM_MODE_REDDIT || Scenes.REDDIT_WALLPAPER_ID == style) {
                val rb =
                    CustomMedia.getRedditWallpaperBitmap(
                        this,
                        CustomMedia.SCOPE_CLASSIC,
                        reqW,
                        reqH,
                    )
                if (rb != null && !rb.isRecycled()) {
                    val copy = rb.copy(Bitmap.Config.ARGB_8888, true)
                    if (copy != rb) rb.recycle()
                    return bakeShade(copy!!)
                } else {
                    CustomMedia.fetchNextRedditWallpaperAsync(
                        this,
                        CustomMedia.SCOPE_CLASSIC,
                        { if (!Scenes.isScenesLook(this)) setWallpaper(wallStyle) },
                    )
                }
            } else if (
                subMode == CustomMedia.CUSTOM_MODE_FOLDER_SHUFFLE ||
                    FOLDER_SHUFFLE_WALL_KEY == style
            ) {
                val folderBmp =
                    CustomMedia.getNextShuffledFolderBitmap(
                        this,
                        CustomMedia.SCOPE_CLASSIC,
                        reqW,
                        reqH,
                        true,
                    )
                if (folderBmp != null && !folderBmp.isRecycled()) {
                    val copy = folderBmp.copy(Bitmap.Config.ARGB_8888, true)
                    if (copy != folderBmp) folderBmp.recycle()
                    return bakeShade(copy!!)
                }
            } else {
                val custom = CustomMedia.getCustomClassicWallpaper(this)
                if (custom != null && !custom.isRecycled()) {
                    val copy = custom.copy(Bitmap.Config.ARGB_8888, true)
                    return bakeShade(copy!!)
                }
            }
        }
        if (FOLDER_SHUFFLE_WALL_KEY == style) {
            val folderBmp =
                CustomMedia.getNextShuffledFolderBitmap(
                    this,
                    CustomMedia.SCOPE_CLASSIC,
                    reqW,
                    reqH,
                    true,
                )
            if (folderBmp != null && !folderBmp.isRecycled()) {
                val copy = folderBmp.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != folderBmp) folderBmp.recycle()
                return bakeShade(copy!!)
            }
        }
        if (CUSTOM_WALL_KEY == style) {
            val custom = CustomMedia.getCustomClassicWallpaper(this)
            if (custom != null && !custom.isRecycled()) {
                val copy = custom.copy(Bitmap.Config.ARGB_8888, true)
                return bakeShade(copy!!)
            }
        }
        if (style != null && style.startsWith("photo:")) {
            val pW = if (CustomMedia.isMaxResolutionWallpaperEnabled(this)) reqW else 1280
            val pH = if (CustomMedia.isMaxResolutionWallpaperEnabled(this)) reqH else 720
            val ph = Scenes.loadAssetBitmap(this, "backgrounds/" + style.substring(6), pW, pH)
            if (ph != null) {
                val copy = ph.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != ph) ph.recycle()
                return bakeShade(copy!!)
            }
        }
        return bakeShade(makeWallpaperBase(if (style != null) style else "aurora")!!)
    }

    fun startWallpaperDrift() {
        val dx =
            ObjectAnimator.ofFloat(
                wallView,
                View.TRANSLATION_X,
                -dp(60f).toFloat(),
                dp(60f).toFloat(),
            )
        dx!!.setDuration(38000)
        val dy =
            ObjectAnimator.ofFloat(
                wallView,
                View.TRANSLATION_Y,
                dp(30f).toFloat(),
                -dp(30f).toFloat(),
            )
        dy!!.setDuration(29000)
        for (an in arrayOf<ObjectAnimator?>(dx, dy)) {
            an!!.setRepeatCount(ValueAnimator.INFINITE)
            an.setRepeatMode(ValueAnimator.REVERSE)
            an.setInterpolator(PathInterpolator(0.45f, 0f, 0.55f, 1f))
            an.start()
        }
    }

    /** Round profile avatar: indigo-to-pink gradient with a person glyph. */
    fun avatarBitmap(size: Int): Bitmap? {
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setShader(
            LinearGradient(0f, 0f, 0f, size.toFloat(), -0x575750, -0x7c7c77, Shader.TileMode.CLAMP)
        )
        val r = size / 2f
        c.drawCircle(r, r, r, p)
        p.setShader(null)
        p.setColor(-0xd000001)
        c.drawCircle(r, size * 0.40f, size * 0.17f, p)
        c.save()
        val clip = android.graphics.Path()
        clip.addCircle(r, r, r, android.graphics.Path.Direction.CW)
        c.clipPath(clip)
        c.drawOval(size * 0.20f, size * 0.64f, size * 0.80f, size * 1.10f, p)
        c.restore()
        return b
    }

    /**
     * tvOS-style card: soft vertical gradient with a top sheen and the app's glyph centred.
     * Settings gets the silver card with a drawn gear, like tvOS.
     */
    fun tvosCard(e: AppEntry): Bitmap? {
        val w = 360
        val h = 216
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val settings = TV_SETTINGS == e.pkg
        val playStore = "com.android.vending" == e.pkg
        val spotify = "com.spotify.tv.android" == e.pkg || "com.spotify.music" == e.pkg
        val top: Int
        val bottom: Int
        if (settings) { // tvOS Settings: silver
            top = -0x161612
            bottom = -0x505048
        } else if (playStore) { // Play Store: clean white background
            top = -0x1
            bottom = -0xd0d09
        } else if (spotify) { // Spotify: inverted dark background + green logo
            top = -0xe1e1de
            bottom = -0xededec
        } else { // vivid gradient in the app's own hue
            val hsv = FloatArray(3)
            Color.colorToHSV(e.color, hsv)
            val sat = if (hsv[1] < 0.15f) 0.12f else 0.7f // greys stay neutral
            top = Color.HSVToColor(floatArrayOf(hsv[0], sat * 0.85f, 0.92f))
            bottom =
                Color.HSVToColor(
                    floatArrayOf(
                        (hsv[0] + 8f) % 360f,
                        Math.min(1f, sat * 1.15f),
                        if (sat < 0.2f) 0.42f else 0.68f,
                    )
                )
        }
        p.setShader(LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP))
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.setShader(null)

        if (settings) {
            drawGear(c, w / 2f, h / 2f, h * 0.27f, -0xb5b5ae, -0x2d2d27)
            return b
        }
        if (playStore) {
            if (
                Build.VERSION.SDK_INT >= 26 &&
                    e.icon is android.graphics.drawable.AdaptiveIconDrawable
            ) {
                val fg = (e.icon as android.graphics.drawable.AdaptiveIconDrawable).getForeground()
                if (fg != null) {
                    val sz = (h * 0.82f).toInt()
                    val old = fg.copyBounds()
                    fg.setBounds((w - sz) / 2, (h - sz) / 2, (w + sz) / 2, (h + sz) / 2)
                    fg.draw(c)
                    fg.setBounds(old)
                    return b
                }
            }
            if (e.icon != null) {
                val sz = (h * 0.50f).toInt()
                val old = e.icon!!.copyBounds()
                e.icon!!.setBounds((w - sz) / 2, (h - sz) / 2, (w + sz) / 2, (h + sz) / 2)
                e.icon!!.draw(c)
                e.icon!!.setBounds(old)
            }
            return b
        }
        if (spotify) {
            val spLogo =
                Scenes.loadAssetBitmap(this, "app-logos/com.spotify.tv.android.png", 192, 192)
            if (spLogo != null) {
                val sz = (h * 0.54f).toInt()
                val left = (w - sz) / 2f
                val topY = (h - sz) / 2f
                c.save()
                val oval = android.graphics.Path()
                oval.addOval(left, topY, left + sz, topY + sz, android.graphics.Path.Direction.CW)
                c.clipPath(oval)
                c.drawBitmap(
                    spLogo,
                    null,
                    RectF(left, topY, left + sz, topY + sz),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG),
                )
                c.restore()
                spLogo.recycle()
                return b
            }
        }
        val glyph = whiteGlyph(e, (h * 0.5f).toInt())
        if (glyph != null) {
            // Soft drop shadow under the glyph, like tvOS system icons.
            val sp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            sp.setColorFilter(
                android.graphics.PorterDuffColorFilter(
                    0x38000000,
                    android.graphics.PorterDuff.Mode.SRC_IN,
                )
            )
            sp.setMaskFilter(
                android.graphics.BlurMaskFilter(
                    h * 0.025f,
                    android.graphics.BlurMaskFilter.Blur.NORMAL,
                )
            )
            val x = (w - glyph.getWidth()) / 2f
            val y = (h - glyph.getHeight()) / 2f
            c.drawBitmap(glyph.extractAlpha(), x, y + h * 0.015f, sp)
            c.drawBitmap(glyph, x, y, Paint(Paint.FILTER_BITMAP_FLAG))
        } else if (e.icon != null) {
            val sz = (h * 0.46f).toInt()
            val old = e.icon!!.copyBounds()
            e.icon!!.setBounds((w - sz) / 2, (h - sz) / 2, (w + sz) / 2, (h + sz) / 2)
            e.icon!!.draw(c)
            e.icon!!.setBounds(old)
        }
        return b
    }

    /**
     * The app's glyph as a flat white shape (tvOS system-icon style): uses the adaptive icon's
     * foreground layer when there is one. Returns null for full-bleed artwork that can't be reduced
     * to a glyph, so it is shown as-is instead of becoming a white blob.
     */
    fun whiteGlyph(e: AppEntry, size: Int): Bitmap? {
        if (e.icon == null) return null
        var d = e.icon
        var zoom = 1f
        if (Build.VERSION.SDK_INT >= 26 && d is android.graphics.drawable.AdaptiveIconDrawable) {
            val fg = (d as android.graphics.drawable.AdaptiveIconDrawable).getForeground()
            if (fg != null) {
                d = fg
                zoom = 1.5f // adaptive foregrounds keep the glyph in the centre 2/3
            }
        }
        val big = Math.round(size * zoom)
        val full = Bitmap.createBitmap(big, big, Bitmap.Config.ARGB_8888)
        val old = d!!.copyBounds()
        d.setBounds(0, 0, big, big)
        d.draw(Canvas(full))
        d.setBounds(old)
        val g = Bitmap.createBitmap(full, (big - size) / 2, (big - size) / 2, size, size)
        val px = IntArray(size * size)
        g.getPixels(px, 0, size, 0, 0, size, size)
        var solid = 0
        for (v in px) if (Color.alpha(v) > 128) solid++
        if (solid > px.size * 0.6f || solid < px.size * 0.02f) return null
        for (i in px.indices) px[i] = (Color.alpha(px[i]) shl 24) or 0xFFFFFF
        val out = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
        if (g != full) g.recycle()
        full.recycle()
        return out
    }

    fun hasDock(): Boolean {
        return !folderMode
    }

    fun dockGapBelow(): Int {
        return dp(20f)
    }

    /** Frosted glass dock (tvOS): lush rounded corner radius, translucent fill, sheen and rim. */
    fun dockBackground(): Drawable {
        val compact = Scenes.isClassicCompactDockEnabled(this)
        val dockRad =
            (if (compact) (radius + dp(12f)) else Math.min(dp(30f), radius + dp(14f))).toFloat()
        val g = LiquidGlass(dockRad, 0x16FFFFFF, glassSource, screenW, screenH, unit)
        g.clearDockGlass = true
        g.lens = dp(15f).toFloat()
        g.rimStrength = 0.82f
        return g
    }

    /** Fine monochrome noise, tiled over glass to give it a frosted texture. */
    fun grain(): Bitmap {
        if (grainBitmap != null) return grainBitmap!!
        val n = 96
        val px = IntArray(n * n)
        val rnd = java.util.Random(7)
        for (i in px.indices) {
            val a = rnd.nextInt(14)
            px[i] = if (rnd.nextBoolean()) Color.argb(a, 255, 255, 255) else Color.argb(a, 0, 0, 0)
        }
        grainBitmap = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        return grainBitmap!!
    }

    /**
     * Liquid Glass (iOS/tvOS 26), drawn from what is actually behind the surface: a blurred,
     * colour-boosted copy of the backdrop aligned to the surface's screen position; a band along
     * the edges that magnifies it (lensing, like thick glass); a light tint; and a specular rim
     * that is bright top-left and softer bottom-right. No grain.
     */
    class LiquidGlass(
        val r: Float,
        val baseTint: Int,
        val backdrop: Backdrop?,
        val screenW: Int,
        val screenH: Int,
        val density: Float,
    ) : Drawable() {
        var lens: Float = 0.toFloat()
        var rimStrength = 1f
        // Every layer is a single rounded-rect draw (shader-filled), which the GPU does cheaply;
        // there is no clipping and no off-screen/software rendering at draw time.
        val body = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val lens1 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val lens2 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        val rim = Paint(Paint.ANTI_ALIAS_FLAG)
        val dockRimV = Paint(Paint.ANTI_ALIAS_FLAG)
        val dockOuterShadow = Paint(Paint.ANTI_ALIAS_FLAG)
        val dockDepth = Paint(Paint.ANTI_ALIAS_FLAG)
        val box = android.graphics.RectF()
        val tmp = android.graphics.RectF()
        val m = android.graphics.Matrix()
        val loc = IntArray(2)
        var shaderFor: Bitmap? = null
        var shader1: android.graphics.BitmapShader? = null
        var shader2: android.graphics.BitmapShader? = null
        var shader3: android.graphics.BitmapShader? = null

        @JvmField var lit: Boolean = false
        var adaptive: Boolean = false
        var clearDockGlass: Boolean = false
        var adaptiveTint: Int = 0
        var minBlack: Int = 0
        var lumFor: Bitmap? = null
        var matFor: Bitmap? = null
        var lumX = Integer.MIN_VALUE
        var lumY: Int = 0
        var matLocX = Integer.MIN_VALUE
        var matLocY = Integer.MIN_VALUE
        var matBoxW = -1f
        var matBoxH = -1f
        private var bakedBmp: Bitmap? = null
        private var bakedFor: Bitmap? = null
        private var bakedLocX = Integer.MIN_VALUE
        private var bakedLocY = Integer.MIN_VALUE
        private var bakedW = -1f
        private var bakedH = -1f
        private var bakedLit: Boolean = false
        private var bakedTint: Int = 0
        private var stableDraws: Int = 0
        val sample = IntArray(64)

        fun interface Backdrop {
            fun get(): Bitmap?
        }

        init {
            fill.setColor(baseTint)
            lens1.setStyle(Paint.Style.STROKE)
            lens2.setStyle(Paint.Style.STROKE)
            lens1.setAlpha(150)
            lens2.setAlpha(150)
            rim.setStyle(Paint.Style.STROKE)
            rim.setStrokeWidth(1.1f * density)
            dockRimV.setStyle(Paint.Style.STROKE)
            dockRimV.setStrokeWidth(1.15f * density)
            dockOuterShadow.setStyle(Paint.Style.STROKE)
            dockOuterShadow.setStrokeWidth(0.85f * density)
            dockOuterShadow.setColor(0x34000000)
        }

        fun releaseBake() {
            bakedBmp = null
            bakedFor = null
            bakedW = -1f
            bakedH = -1f
            stableDraws = 0
        }

        /** Never lighter than this much black: for text-heavy tiles (Control Center). */
        fun darker(alpha: Int): LiquidGlass {
            minBlack = alpha
            if (!lit && (backdrop == null || backdrop.get() == null)) {
                fill.setColor((alpha shl 24) or 0x161822)
            }
            return this
        }

        /**
         * Glass for small controls (Liquid Glass "regular"): the tint follows the brightness behind
         * it \u2014 darker over bright artwork so white text stays legible, a light frost over dark
         * artwork so the control stays visible.
         */
        fun adaptive(): LiquidGlass {
            adaptive = true
            return this
        }

        fun setLit(lit: Boolean) {
            this.lit = lit
            fill.setColor(
                if (lit) 0x52FFFFFF
                else if (adaptive && adaptiveTint != 0) adaptiveTint else baseTint
            )
            invalidateSelf()
        }

        /** Average luminance (0..1) of the backdrop under this surface, from 4x4 samples. */
        fun luminanceBehind(b: Bitmap): Float {
            val sx = b.getWidth() / screenW.toFloat()
            val sy = b.getHeight() / screenH.toFloat()
            val x0 = Math.max(0, ((loc[0] + box.left) * sx).toInt())
            val y0 = Math.max(0, ((loc[1] + box.top) * sy).toInt())
            val x1 = Math.min(b.getWidth() - 1, ((loc[0] + box.right) * sx).toInt())
            val y1 = Math.min(b.getHeight() - 1, ((loc[1] + box.bottom) * sy).toInt())
            if (x1 < x0 || y1 < y0) return 0.3f
            var sum = 0f
            for (j in 0..3) {
                val py = y0 + (y1 - y0) * j / 3
                for (i in 0..3) {
                    val px = b.getPixel(x0 + (x1 - x0) * i / 3, py)
                    sum +=
                        (0.2126f * Color.red(px) +
                            0.7152f * Color.green(px) +
                            0.0722f * Color.blue(px)) / 255f
                }
            }
            return sum / 16f
        }

        fun rimA(a: Int): Int {
            return (Math.round(a * rimStrength) shl 24) or 0xFFFFFF
        }

        protected override fun onBoundsChange(b: Rect) {
            box.set(b)
            matBoxW = -1f
            releaseBake()
            val h = box.height()
            if (clearDockGlass) {
                glow.setShader(
                    LinearGradient(
                        0f,
                        box.top,
                        0f,
                        box.top + h * 0.45f,
                        intArrayOf(0x26FFFFFF, 0x08FFFFFF, 0x00FFFFFF),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                dockDepth.setShader(
                    LinearGradient(
                        0f,
                        box.top + h * 0.50f,
                        0f,
                        box.bottom,
                        0x00000000,
                        0x1C000000,
                        Shader.TileMode.CLAMP,
                    )
                )
                rim.setShader(
                    LinearGradient(
                        box.left,
                        box.top,
                        box.right,
                        box.bottom,
                        intArrayOf(rimA(0xE8), rimA(0x52), rimA(0x1C), rimA(0x36), rimA(0xB8)),
                        floatArrayOf(0f, 0.20f, 0.50f, 0.80f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                dockRimV.setShader(
                    LinearGradient(
                        0f,
                        box.top,
                        0f,
                        box.bottom,
                        intArrayOf(rimA(0x96), rimA(0x18), rimA(0x10), rimA(0x52)),
                        floatArrayOf(0f, 0.22f, 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                val l = Math.min(lens, Math.min(box.width(), box.height()) / 2.6f)
                lens1.setStrokeWidth(l)
                lens1.setAlpha(190)
            } else {
                glow.setShader(
                    LinearGradient(
                        0f,
                        box.top,
                        0f,
                        box.top + h * 0.5f,
                        0x1FFFFFFF,
                        0x00FFFFFF,
                        Shader.TileMode.CLAMP,
                    )
                )
                rim.setShader(
                    LinearGradient(
                        box.left,
                        box.top,
                        box.right,
                        box.bottom,
                        intArrayOf(rimA(0xD9), rimA(0x40), rimA(0x14), rimA(0x26), rimA(0x8C)),
                        floatArrayOf(0f, 0.22f, 0.5f, 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                )
                val l = Math.min(lens, Math.min(box.width(), box.height()) / 3f)
                lens1.setStrokeWidth(l)
            }
        }

        /**
         * Maps the full-screen backdrop onto this surface's on-screen spot, optionally magnified.
         */
        fun place(sh: android.graphics.BitmapShader?, b: Bitmap, zoom: Float) {
            m.reset()
            m.setScale(screenW / b.getWidth().toFloat(), screenH / b.getHeight().toFloat())
            m.postTranslate(box.left - loc[0], box.top - loc[1])
            if (zoom != 1f) m.postScale(zoom, zoom, box.centerX(), box.centerY())
            sh!!.setLocalMatrix(m)
        }

        public override fun draw(c: Canvas) {
            val b = if (backdrop != null) backdrop.get() else null
            val cb = getCallback()
            var animatingView = false
            if (cb is View) {
                val vw = cb as View?
                vw!!.getLocationOnScreen(loc)
                animatingView =
                    ((vw.getScaleX() != 1f ||
                        vw.getScaleY() != 1f ||
                        vw.getTranslationX() != 0f ||
                        vw.getTranslationY() != 0f))
            }
            if (
                (bakedBmp != null &&
                    !bakedBmp!!.isRecycled() &&
                    b == bakedFor &&
                    box.width() == bakedW &&
                    box.height() == bakedH &&
                    lit == bakedLit &&
                    fill.getColor() == bakedTint &&
                    Math.abs(loc[0] - bakedLocX) <= 32 &&
                    Math.abs(loc[1] - bakedLocY) <= 32)
            ) {
                c.drawBitmap(bakedBmp!!, box.left, box.top, null)
                return
            }
            if (b != null && !b.isRecycled()) {
                if (b != shaderFor) {
                    shader1 =
                        android.graphics.BitmapShader(
                            b,
                            Shader.TileMode.CLAMP,
                            Shader.TileMode.CLAMP,
                        )
                    if (!adaptive && !lowRamMode && lens > 0) {
                        shader2 =
                            android.graphics.BitmapShader(
                                b,
                                Shader.TileMode.CLAMP,
                                Shader.TileMode.CLAMP,
                            )
                        lens1.setShader(shader2)
                    }
                    body.setShader(shader1)
                    shaderFor = b
                    matFor = null
                }
                if (
                    adaptive &&
                        (b != lumFor ||
                            Math.abs(loc[0] - lumX) > 32 ||
                            Math.abs(loc[1] - lumY) > 32)
                ) {
                    lumFor = b
                    lumX = loc[0]
                    lumY = loc[1]
                    var t = tintFor(luminanceBehind(b))
                    if (minBlack > 0) {
                        val black = (t and 0xFFFFFF) == 0
                        t = (if (black) Math.max(t.ushr(24), minBlack) else minBlack) shl 24
                    }
                    if (t != adaptiveTint) {
                        adaptiveTint = t
                        if (!lit) fill.setColor(t)
                    }
                }
                if (
                    (b != matFor ||
                        loc[0] != matLocX ||
                        loc[1] != matLocY ||
                        box.width() != matBoxW ||
                        box.height() != matBoxH)
                ) {
                    matFor = b
                    matLocX = loc[0]
                    matLocY = loc[1]
                    matBoxW = box.width()
                    matBoxH = box.height()
                    place(shader1, b, 1f)
                    if (!adaptive && !lowRamMode && lens > 0 && shader2 != null) {
                        place(shader2, b, if (clearDockGlass) 1.07f else 1.04f)
                    }
                }
            } else if (!lit && minBlack > 0) {
                fill.setColor((minBlack shl 24) or 0x161822)
            }

            val curTint = fill.getColor()
            val sameState =
                ((b == bakedFor &&
                    loc[0] == bakedLocX &&
                    loc[1] == bakedLocY &&
                    box.width() == bakedW &&
                    box.height() == bakedH &&
                    lit == bakedLit &&
                    curTint == bakedTint))
            if (sameState) {
                if (bakedBmp != null && !bakedBmp!!.isRecycled()) {
                    c.drawBitmap(bakedBmp!!, box.left, box.top, null)
                    return
                }
                if (!lowRamMode && !animatingView && stableDraws >= 1) {
                    val nowNs = System.nanoTime()
                    if (nowNs - lastBakeNs >= 14_000_000L) {
                        val bw = Math.round(box.width())
                        val bh = Math.round(box.height())
                        if (bw > 0 && bh > 0 && bw.toLong() * bh <= 600_000L) {
                            try {
                                val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                                val bc = Canvas(bmp)
                                if (box.left != 0f || box.top != 0f)
                                    bc.translate(-box.left, -box.top)
                                drawLayers(bc, b)
                                bakedBmp = bmp
                                lastBakeNs = nowNs
                                synchronized(BAKED_INSTANCES) { BAKED_INSTANCES.add(this) }
                                c.drawBitmap(bakedBmp!!, box.left, box.top, null)
                                return
                            } catch (ignored: Throwable) {
                                bakedBmp = null
                            }
                        }
                    }
                }
                stableDraws++
            } else {
                bakedBmp = null
                bakedFor = b
                bakedLocX = loc[0]
                bakedLocY = loc[1]
                bakedW = box.width()
                bakedH = box.height()
                bakedLit = lit
                bakedTint = curTint
                stableDraws = if (animatingView) 0 else 1
            }
            drawLayers(c, b)
        }

        private fun drawLayers(c: Canvas?, b: Bitmap?) {
            if (b != null && !b.isRecycled()) {
                body.setAlpha(if (clearDockGlass) 155 else 255)
                c!!.drawRoundRect(box, r, r, body)
                if (!adaptive && !lowRamMode && lens > 0 && shader2 != null) {
                    val w1 = lens1.getStrokeWidth()
                    tmp.set(
                        box.left + w1 / 2,
                        box.top + w1 / 2,
                        box.right - w1 / 2,
                        box.bottom - w1 / 2,
                    )
                    c.drawRoundRect(tmp, Math.max(0f, r - w1 / 2), Math.max(0f, r - w1 / 2), lens1)
                }
            }
            c!!.drawRoundRect(box, r, r, fill)
            if (clearDockGlass) {
                c.drawRoundRect(box, r, r, dockDepth)
            }
            c.drawRoundRect(box, r, r, glow)
            if (clearDockGlass) {
                val oin = dockOuterShadow.getStrokeWidth() / 2f
                c.drawRoundRect(
                    box.left + oin,
                    box.top + oin,
                    box.right - oin,
                    box.bottom - oin,
                    Math.max(0f, r - oin),
                    Math.max(0f, r - oin),
                    dockOuterShadow,
                )
                val `in` = rim.getStrokeWidth() / 2f
                c.drawRoundRect(
                    box.left + `in`,
                    box.top + `in`,
                    box.right - `in`,
                    box.bottom - `in`,
                    Math.max(0f, r - `in`),
                    Math.max(0f, r - `in`),
                    dockRimV,
                )
                c.drawRoundRect(
                    box.left + `in`,
                    box.top + `in`,
                    box.right - `in`,
                    box.bottom - `in`,
                    Math.max(0f, r - `in`),
                    Math.max(0f, r - `in`),
                    rim,
                )
            } else {
                val `in` = rim.getStrokeWidth() / 2f
                c.drawRoundRect(
                    box.left + `in`,
                    box.top + `in`,
                    box.right - `in`,
                    box.bottom - `in`,
                    r - `in`,
                    r - `in`,
                    rim,
                )
            }
        }

        public override fun setAlpha(a: Int) {}

        public override fun setColorFilter(cf: android.graphics.ColorFilter?) {}

        public override fun getOpacity(): Int {
            return android.graphics.PixelFormat.TRANSLUCENT
        }

        companion object {
            var lowRamMode: Boolean = false

            private val BAKED_INSTANCES =
                java.util.Collections.newSetFromMap<LiquidGlass?>(
                    java.util.WeakHashMap<LiquidGlass?, Boolean?>()
                )
            private var lastBakeNs: Long = 0

            fun clearBakedCaches() {
                synchronized(BAKED_INSTANCES) {
                    for (lg in BAKED_INSTANCES) {
                        if (lg != null) lg.releaseBake()
                    }
                    BAKED_INSTANCES.clear()
                }
            }

            fun tintFor(lum: Float): Int {
                if (lum >= 0.45f) { // bright: darken, up to 36% black
                    val a = Math.round(0x1F + (Math.min(lum, 0.85f) - 0.45f) / 0.4f * (0x5C - 0x1F))
                    return a shl 24
                }
                val a =
                    Math.round((0.45f - Math.max(lum, 0.05f)) / 0.4f * 0x24) // dark: light frost
                return (a shl 24) or 0xFFFFFF
            }
        }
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

    /** Liquid-glass surface: translucent fill, top sheen and a bright hairline rim. */
    fun glassBackground(fill: GradientDrawable): LayerDrawable? {
        fill.setCornerRadius(radius.toFloat())
        fill.setColor(0x26FFFFFF)
        val sheen =
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x38FFFFFF, 0x08FFFFFF, 0x00FFFFFF),
            )
        sheen.setCornerRadius(radius.toFloat())
        val rim = GradientDrawable()
        rim.setCornerRadius(radius.toFloat())
        rim.setColor(Color.TRANSPARENT)
        rim.setStroke(Math.max(1, dp(1f)), 0x66FFFFFF)
        return LayerDrawable(arrayOf<Drawable?>(fill, sheen, rim))
    }

    /** Outline whose corner radius can be changed while animating (radius[0]). */
    fun roundedOutline(r: FloatArray?): ViewOutlineProvider {
        return object : ViewOutlineProvider() {
            public override fun getOutline(v: View?, o: Outline?) {
                o!!.setRoundRect(0, 0, v!!.getWidth(), v.getHeight(), r!![0])
            }
        }
    }

    // ---------------------------------------------------------------- suggestions carousel

    fun heroLayer(): ImageView? {
        val v = ImageView(this)
        v.setScaleType(ImageView.ScaleType.CENTER_CROP)
        v.setAlpha(0f)
        return v
    }

    /**
     * Title logo (or title), meta line, overview, "Open in \u2026" capsule and page dots,
     * bottom-left of the shelf.
     */
    fun buildHeroInfo(shelf: FrameLayout) {
        heroInfo = LinearLayout(this)
        heroInfo!!.setOrientation(LinearLayout.VERTICAL)
        heroInfo!!.setClipChildren(false)
        heroInfo!!.setClipToPadding(false)
        heroInfo!!.setAlpha(0f)
        heroProvider = ImageView(this)
        heroProvider!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
        heroProvider!!.setOutlineProvider(roundedOutline(floatArrayOf(dp(7f).toFloat())))
        heroProvider!!.setClipToOutline(true)
        heroProvider!!.setElevation(dp(2f).toFloat())
        val pvlp = LinearLayout.LayoutParams(dp(30f), dp(30f))
        pvlp.bottomMargin = dp(12f)
        heroInfo!!.addView(heroProvider, pvlp)
        heroLogo = ImageView(this)
        heroLogo!!.setAdjustViewBounds(true)
        heroLogo!!.setScaleType(ImageView.ScaleType.FIT_START)
        heroLogo!!.setMaxWidth(dp(260f))
        heroLogo!!.setMaxHeight(dp(90f))
        heroInfo!!.addView(
            heroLogo,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        heroTitle = text(36f, Ui.font(this, "display"), 1f)
        heroTitle!!.setLetterSpacing(-0.02f)
        heroTitle!!.setIncludeFontPadding(false)
        heroTitle!!.setMaxLines(2)
        heroTitle!!.setEllipsize(TextUtils.TruncateAt.END)
        heroInfo!!.addView(
            heroTitle,
            LinearLayout.LayoutParams(dp(420f), ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        heroMeta = text(12.5f, Ui.font(this, "medium"), 0.8f)
        val mlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        mlp.topMargin = dp(10f)
        heroInfo!!.addView(heroMeta, mlp)
        heroOverview = text(12.5f, Ui.font(this, "regular"), 0.8f)
        heroOverview!!.setMaxLines(2)
        heroOverview!!.setEllipsize(TextUtils.TruncateAt.END)
        heroOverview!!.setLineSpacing(0f, 1.15f)
        val olp = LinearLayout.LayoutParams(dp(380f), ViewGroup.LayoutParams.WRAP_CONTENT)
        olp.topMargin = dp(6f)
        heroInfo!!.addView(heroOverview, olp)
        heroButton = LinearLayout(this)
        heroButton!!.setOrientation(LinearLayout.HORIZONTAL)
        heroButton!!.setGravity(Gravity.CENTER_VERTICAL)
        heroButton!!.setPadding(dp(18f), 0, dp(20f), 0)
        heroBtnBg = GradientDrawable()
        heroBtnBg!!.setCornerRadius(dp(16f).toFloat())
        heroBtnBg!!.setColor(0x47FFFFFF)
        heroButton!!.setBackground(heroBtnBg)
        heroBtnText = text(13f, Ui.font(this, "semibold"), 1f)
        heroBtnText!!.setShadowLayer(0f, 0f, 0f, 0)
        heroButton!!.addView(heroBtnText)
        heroBtnIcon = ImageView(this)
        heroBtnIcon!!.setScaleType(ImageView.ScaleType.CENTER_CROP)
        heroBtnIcon!!.setOutlineProvider(roundedOutline(floatArrayOf(dp(5f).toFloat())))
        heroBtnIcon!!.setClipToOutline(true)
        val iclp = LinearLayout.LayoutParams(dp(22f), dp(22f))
        iclp.leftMargin = dp(9f)
        heroButton!!.addView(heroBtnIcon, iclp)
        // Resume / Open capsule, plus a Remove capsule on Continue Watching items (Right reaches
        // it).
        val btnRow = LinearLayout(this)
        btnRow.setOrientation(LinearLayout.HORIZONTAL)
        btnRow.setClipChildren(false)
        btnRow.addView(
            heroButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)),
        )
        heroRemove = text(13f, Ui.font(this, "semibold"), 1f)
        heroRemove!!.setShadowLayer(0f, 0f, 0f, 0)
        heroRemove!!.setText("\u2715  " + I18n.resourceString(this, R.string.text_remove_8d75c6))
        heroRemove!!.setGravity(Gravity.CENTER)
        heroRemove!!.setPadding(dp(16f), 0, dp(18f), 0)
        heroRemoveBg = GradientDrawable()
        heroRemoveBg!!.setCornerRadius(dp(16f).toFloat())
        heroRemoveBg!!.setColor(0x47FFFFFF)
        heroRemove!!.setBackground(heroRemoveBg)
        heroRemove!!.setVisibility(View.GONE)
        val rlp2 = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f))
        rlp2.leftMargin = dp(10f)
        btnRow.addView(heroRemove, rlp2)
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f))
        blp.topMargin = dp(14f)
        heroInfo!!.addView(btnRow, blp)
        // Overview and button only show while the carousel itself is focused (tvOS).
        heroOverview!!.setAlpha(0f)
        heroButton!!.setAlpha(0f)
        heroOverview!!.setVisibility(View.GONE)
        heroButton!!.setVisibility(View.GONE)
        val ilp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            )
        val room = dp(12f)
        heroInfo!!.setPadding(room, room, room, room)
        ilp.leftMargin = side - room
        ilp.bottomMargin = dp(40f) - room
        root!!.addView(heroInfo, ilp)
        heroInfo!!.setTranslationY(heroInfoRestY())

        heroDots = LinearLayout(this)
        heroDots!!.setOrientation(LinearLayout.HORIZONTAL)
        heroDots!!.setAlpha(0f)
        val dlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            )
        dlp.bottomMargin = dp(22f)
        root!!.addView(heroDots, dlp)
        heroDots!!.setTranslationY(heroDotsRestY())

        // Up Next strip (Continue Watching): thumbnails with progress, shown while the shelf is
        // focused.
        heroStrip = LinearLayout(this)
        heroStrip!!.setOrientation(LinearLayout.HORIZONTAL)
        heroStrip!!.setClipChildren(false)
        heroStrip!!.setClipToPadding(false)
        heroStrip!!.setVisibility(View.GONE)
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(64f))
        slp.topMargin = dp(16f)
        heroInfo!!.addView(heroStrip, slp)

        // Empty state for Continue Watching.
        shelfEmpty = text(15f, Ui.font(this, "medium"), 0f)
        shelfEmpty!!.setGravity(Gravity.CENTER)
        val elp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        shelf.addView(shelfEmpty, elp)

        buildSwitcher()

        // The shelf itself is the carousel's focus target (UP from the dock).
        shelf.setFocusable(false)
        shelf.setOnFocusChangeListener({ v, has -> heroFocused(has) })
    }

    /**
     * Darkening for legibility (left side for the text, bottom for the dock), painted into the
     * artwork once when it loads, so the GPU draws one full-screen image instead of three layers.
     */
    fun bakeScrims(src: Bitmap?): Bitmap? {
        if (src == null) return null
        val b = if (src.isMutable()) src else src.copy(Bitmap.Config.ARGB_8888, true)
        if (b != src) src.recycle()
        val w = b!!.getWidth()
        val h = b.getHeight()
        val c = Canvas(b)
        val p = Paint(Paint.DITHER_FLAG)
        p.setShader(
            LinearGradient(
                0f,
                0f,
                w * 0.75f,
                0f,
                intArrayOf(-0x34000000, 0x66000000, 0x00000000),
                null,
                Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(0f, 0f, w * 0.75f, h.toFloat(), p)
        p.setShader(
            LinearGradient(
                0f,
                0f,
                0f,
                h.toFloat(),
                intArrayOf(0x14000000, 0x40000000, -0x4d000000),
                null,
                Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        topShade(c, w, h)
        return b
    }

    /**
     * News layout (editorial, built for reading): a blurred, darkened copy of the photo fills the
     * screen, the photo itself sits sharp on the right ~60% and fades in from the left, and the
     * left side is a near-solid dark panel for the headline and summary. Baked once per story.
     */
    fun bakeNews(src: Bitmap?): Bitmap? {
        if (src == null) return null
        val tw = Math.min(1280, screenW)
        val th = tw * screenH / screenW
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        // Background: the photo shrunk to a few dozen pixels and stretched back (a cheap blur),
        // darkened.
        val tiny =
            Bitmap.createScaledBitmap(
                src,
                32,
                Math.max(1, 32 * src.getHeight() / src.getWidth()),
                true,
            )
        c.drawBitmap(tiny, null, android.graphics.RectF(0f, 0f, tw.toFloat(), th.toFloat()), p)
        tiny.recycle()
        c.drawColor(-0x4cf4f4f0)
        // The photo, centre-cropped into the right 60%, with a soft left edge.
        val dst = android.graphics.RectF(tw * 0.4f, 0f, tw.toFloat(), th.toFloat())
        val scale = Math.max(dst.width() / src.getWidth(), dst.height() / src.getHeight())
        val sw = dst.width() / scale
        val sh = dst.height() / scale
        val from =
            Rect(
                ((src.getWidth() - sw) / 2).toInt(),
                ((src.getHeight() - sh) / 2).toInt(),
                ((src.getWidth() + sw) / 2).toInt(),
                ((src.getHeight() + sh) / 2).toInt(),
            )
        val layer = c.saveLayer(dst, null)
        c.drawBitmap(src, from, dst, p)
        val mask = Paint()
        mask.setXfermode(
            android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        )
        mask.setShader(
            LinearGradient(
                dst.left,
                0f,
                dst.left + dst.width() * 0.35f,
                0f,
                0x00000000,
                -0x1000000,
                Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(dst, mask)
        c.restoreToCount(layer)
        src.recycle()
        // Reading panel on the left, then the usual bottom shade for the dock.
        p.setShader(
            LinearGradient(
                0f,
                0f,
                tw * 0.62f,
                0f,
                intArrayOf(-0xdf4f4f0, -0x26f4f4f0, 0x000B0B10),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(0f, 0f, tw * 0.62f, th.toFloat(), p)
        p.setShader(
            LinearGradient(
                0f,
                0f,
                0f,
                th.toFloat(),
                intArrayOf(0x00000000, 0x26000000, -0x4d000000),
                null,
                Shader.TileMode.CLAMP,
            )
        )
        c.drawRect(0f, 0f, tw.toFloat(), th.toFloat(), p)
        topShade(c, tw, th)
        return out
    }

    /** Info block sits just above the dock while a dock app is focused... */
    fun heroInfoRestY(): Float {
        return (-(screenH - shelfH) + dp(40f) - dp(36f)).toFloat()
    }

    /** ...and the page dots sit centred between the info and the dock. */
    fun heroDotsRestY(): Float {
        return (-(screenH - shelfH) + dp(22f) - dp(12f)).toFloat()
    }

    /** tvOS-style top tab bar: a glass capsule, top centre, with two text tabs. */
    fun buildSwitcher() {
        shelfMode = Profiles.homePrefs(this)!!.getString("shelf_mode", "suggest")
        switcher = ShelfTabs(this)
        val h = dp(30f)
        val g = LiquidGlass(h / 2f, 0x1F000000, glassSource, screenW, screenH, unit).adaptive()
        g.rimStrength = 0.6f
        g.lens = dp(5f).toFloat()
        switcher!!.setBackground(g)
        switcher!!.setFocusable(true)
        val lp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                h,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            )
        lp.topMargin = dp(26f)
        root!!.addView(switcher, lp)
        switcher!!.setOnFocusChangeListener({ v, has ->
            styleTabs()
            v!!
                .animate()!!
                .scaleX(if (has) 1.08f else 1f)
                .scaleY(if (has) 1.08f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
            if (has) setHeroShown(!heroItems.isEmpty())
        })
        styleTabs()
    }

    fun styleTabs() {
        switcher!!.selectContinue("continue" == shelfMode)
    }

    fun setShelfMode(mode: String) {
        if (mode == shelfMode) return
        shelfMode = mode
        Profiles.homePrefs(this)!!.edit()!!.putString("shelf_mode", mode)!!.apply()
        styleTabs()
        heroItems = ArrayList<Suggestions.Item?>()
        heroIndex = 0
        heroVersion = -1
        heroFront!!.setImageDrawable(null)
        heroBack!!.setImageDrawable(null)
        setHeroShown(false)
        loadHero()
    }

    /**
     * Continue Watching can be switched off per profile (Settings -> Continue Watching); on by
     * default.
     */
    fun cwEnabled(): Boolean {
        return Profiles.homePrefs(this)!!.getBoolean("cw_enabled", true)
    }

    /** The tab bar only appears when there are two things to switch between. */
    fun tabsShown(): Boolean {
        return false // one carousel mixes everything; no Suggestions / Continue Watching tabs
    }

    /** Applies the profile's choices: hides the tab bar and picks the one remaining mode. */
    fun applyTabs() {
        if (switcher == null) return
        if ("suggest" != shelfMode) setShelfMode("suggest")
        val show = tabsShown()
        if (!show && switcher!!.isFocused()) ccButton!!.requestFocus()
        switcher!!.setVisibility(if (show) View.VISIBLE else View.GONE)
    }

    /**
     * Down from the status row: the tab bar, or (when it's hidden) the dashboard/CW shelf or the
     * dock.
     */
    fun focusBelowStatus() {
        if (switcher != null && switcher!!.getVisibility() == View.VISIBLE) {
            switcher!!.requestFocus()
        } else if (
            (!folderMode &&
                classicDashboardBox != null &&
                classicDashboardBox!!.getVisibility() == View.VISIBLE &&
                !classicDashboardCards.isEmpty())
        ) {
            focusRememberedClassicDashboardCard()
        } else if (
            (!folderMode &&
                classicCwBox != null &&
                classicCwBox!!.getVisibility() == View.VISIBLE &&
                !classicCwCards.isEmpty())
        ) {
            classicCwCards.get(0)!!.requestFocus()
        } else if (shelfView!!.isFocusable() && !folderMode) {
            heroRequested = true
            shelfView!!.requestFocus()
        } else {
            focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
        }
    }

    /** Up from the shelf/dock: the tab bar, or the status row when the tab bar is hidden. */
    fun focusTop() {
        if (switcher != null && switcher!!.getVisibility() == View.VISIBLE) {
            switcher!!.requestFocus()
        } else if (
            classicWeatherButton != null && classicWeatherButton!!.getVisibility() == View.VISIBLE
        ) {
            classicWeatherButton!!.requestFocus()
        } else {
            ccButton!!.requestFocus()
        }
    }

    fun continueMode(): Boolean {
        return "continue" == shelfMode
    }

    /**
     * Classic Appearance top shelf now behaves like Night Scenes:
     * - When an app with Continue Watching content is focused, shows the Continue Watching card
     *   row.
     * - When an app without Continue Watching content is focused, shows the clean wallpaper (+ Big
     *   Clock).
     * - When Settings / Other Apps / Inputs / top bar / no app is focused, shows the 4-widget Home
     *   Dashboard.
     */
    fun loadHero() {
        if (shelfEmpty != null) shelfEmpty!!.setAlpha(0f)
        heroItems = ArrayList<Suggestions.Item?>()
        if (shelfView != null) shelfView!!.setFocusable(false)
        setHeroShown(false)
        activeClassicCwPkg = null
        if (!Scenes.isScenesLook(this)) {
            syncClassicTopShelfForIndex(focusedIndex)
        }
    }

    fun updateEmpty() {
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

    fun setHeroItems(items: List<Suggestions.Item?>) {
        var items = items
        // Keep the carousel where it was when the list is refreshed (same title -> same position).
        val curTitle =
            if (heroItems.isEmpty()) null
            else heroItems.get(Math.min(heroIndex, heroItems.size - 1))!!.title
        val same = curTitle != null && heroFront!!.getDrawable() != null
        if (items.size > 24) items = ArrayList<Suggestions.Item?>(items.subList(0, 24))
        heroItems = items
        var keep = 0
        run({
            var i = 0
            while (curTitle != null && i < items.size) {
                if (items.get(i)!!.title == curTitle) keep = i
                i++
            }
        })
        heroIndex = keep
        shelfView!!.setFocusable(!items.isEmpty())
        heroDots!!.removeAllViews()
        run({
            var i = 0
            while (i < items.size && items.size > 1 && !continueMode()) {
                val d = View(this)
                val g = GradientDrawable()
                g.setShape(GradientDrawable.OVAL)
                g.setColor(Color.WHITE)
                d.setBackground(g)
                val lp = LinearLayout.LayoutParams(dp(5f), dp(5f))
                lp.rightMargin = dp(5f)
                heroDots!!.addView(d, lp)
                i++
            }
        })
        buildStrip(items)
        if (items.isEmpty()) {
            setHeroShown(false)
            return
        }
        val f = getCurrentFocus()
        val i = tiles.indexOf(f)
        val dock = f === shelfView || (hasDock() && i >= 0 && i < Math.max(1, currentDockCols))
        setHeroShown(dock)
        if (!(same && items.get(keep)!!.title == curTitle)) showHero(keep, 0)
        else
            for (j in 0 until heroDots!!.getChildCount()) heroDots!!
                .getChildAt(j)!!
                .setAlpha(if (j == keep) 1f else 0.35f)
        val pre = items
        io.execute({
            for (it in pre) {
                Suggestions.image(
                    this,
                    it!!.backdrop,
                    "w1280",
                    64,
                ) // downloads to disk; tiny decode
                Suggestions.logoFor(this, it)
            }
        })
    }

    /** Carousel vs launcher background: crossfade between them. */
    fun setHeroShown(show: Boolean) {
        var show = show
        show = show && !heroItems.isEmpty() && !folderMode
        if (show == heroShown) return
        heroShown = show
        if (!Scenes.isScenesLook(this)) {
            glassBg = if (show && heroBlur != null) heroBlur else wallBlur
            invalidateGlass()
        }
        val a = if (show) 1f else 0f
        if (show) {
            heroFront!!.setVisibility(View.VISIBLE)
        } else {
            wallView!!.setVisibility(View.VISIBLE)
        }
        val dur = if (show) 360 else 220
        heroFront!!
            .animate()!!
            .alpha(a)
            .setDuration(dur.toLong())
            .withEndAction({
                if (heroShown && heroFront!!.getAlpha() >= 1f) {
                    wallView!!.setVisibility(View.INVISIBLE)
                } else if (!heroShown && heroFront!!.getAlpha() <= 0f) {
                    heroFront!!.setVisibility(View.GONE)
                    heroBack!!.setVisibility(View.GONE)
                }
            })
            .start()
        heroScrim!!.setVisibility(View.GONE)

        heroInfo!!.animate()!!.alpha(a).setDuration(dur.toLong()).start()
        heroDots!!.animate()!!.alpha(a).setDuration(dur.toLong()).start()
        chevron!!.animate()!!.alpha(1f - a).setDuration(dur.toLong()).start()
        heroBack!!.animate()!!.alpha(0f).setDuration(dur.toLong()).start()
        handler.removeCallbacks(heroAdvance)
        if (show) scheduleAdvance()
    }

    fun scheduleAdvance() {
        handler.removeCallbacks(heroAdvance)
        if (continueMode()) return // Up Next stays put
        var sec = Suggestions.advanceSeconds(this)
        if (sec > 0 && heroIsNews()) sec = Math.max(sec, 15) // time to read a story
        if (sec > 0 && heroShown && resumed) handler.postDelayed(heroAdvance, sec * 1000L)
    }

    fun heroStep(dir: Int, user: Boolean) {
        if (heroItems.size < 2) return
        showHero((heroIndex + dir + heroItems.size) % heroItems.size, dir)
        if (!user || !shelfView!!.hasFocus()) scheduleAdvance()
    }

    /** dir: +1 next, -1 previous, 0 first show (no slide). */
    fun showHero(index: Int, dir: Int) {
        heroIndex = index
        val it = heroItems.get(index)
        for (i in 0 until heroDots!!.getChildCount()) {
            heroDots!!
                .getChildAt(i)!!
                .animate()!!
                .alpha(if (i == index) 1f else 0.35f)
                .setDuration(250)
                .start()
        }
        val want = index
        io.execute({
            val raw = Suggestions.image(this, it!!.backdrop, "w1280", Math.min(1280, screenW))
            val bd = if ("news" == it.type) bakeNews(raw) else bakeScrims(raw)
            val bdBlur = Ui.glassBackdrop(bd, 160, 90)
            val logoPath = Suggestions.logoFor(this, it)
            val logo =
                if (logoPath.isEmpty()) null else Suggestions.image(this, logoPath, "w500", 500)
            handler.post({
                if (heroIndex != want || heroItems.isEmpty()) return@post
                applyHeroInfo(it, logo, dir)
                if (bd != null) crossfadeHero(bd, dir)
                if (bdBlur != null) {
                    heroBlur = bdBlur
                    if (heroShown) {
                        glassBg = heroBlur
                        invalidateGlass()
                    }
                }
            })
        })
    }

    /** Title/meta/overview for an item, applied in the same frame as its artwork. */
    fun applyHeroInfo(it: Suggestions.Item, logo: Bitmap?, dir: Int) {
        val news = "news" == it.type
        if (removeSelected) selectRemove(false)
        heroRemove!!.setVisibility(
            if (!it.pkg!!.isEmpty() && shelfView!!.isFocused()) View.VISIBLE else View.GONE
        )
        if (shelfView!!.isFocused()) {
            heroButton!!.setVisibility(if (news) View.GONE else View.VISIBLE)
            if (!news) heroButton!!.setAlpha(1f)
        }
        Ui.textSize(
            heroTitle!!,
            (if (news) 26 else 36).toFloat(),
        ) // headlines are long: smaller, up to four lines
        heroTitle!!.setMaxLines(if (news) 4 else 2)
        if (!news) {
            heroOverview!!.setMaxLines(2)
            Ui.textSize(heroOverview!!, 12.5f)
            if (
                !shelfView!!.isFocused()
            ) { // titles keep tvOS behaviour: overview only when focused
                heroOverview!!.animate()!!.cancel()
                heroOverview!!.setAlpha(0f)
                heroOverview!!.setVisibility(View.GONE)
            }
        }
        heroTitle!!.setText(it.title)
        heroTitle!!.setVisibility(View.VISIBLE)
        heroLogo!!.setImageDrawable(null)
        heroLogo!!.setVisibility(View.GONE)
        selectStrip(heroIndex)
        if (!it.pkg!!.isEmpty()) { // Continue Watching entry
            val meta = ArrayList<String?>()
            meta.add(appLabel(it.pkg))
            if (it.remainingMin > 0)
                meta.add(
                    if (it.remainingMin >= 60)
                        I18n.resourceString(
                            this,
                            R.string.remaining_hours_minutes,
                            it.remainingMin / 60,
                            it.remainingMin % 60,
                        )
                    else I18n.resourceString(this, R.string.remaining_minutes, it.remainingMin)
                )
            heroMeta!!.setText(android.text.TextUtils.join("  \u00B7  ", meta))
            heroOverview!!.setText(it.overview)
            heroBtnText!!.setText(
                "\u25B6  " + I18n.resourceString(this, R.string.text_resume_06852b)
            )
            try {
                heroProvider!!.setImageDrawable(getPackageManager().getApplicationIcon(it.pkg!!))
                heroProvider!!.setVisibility(View.VISIBLE)
            } catch (e: PackageManager.NameNotFoundException) {
                heroProvider!!.setVisibility(View.GONE)
            }

            heroBtnIcon!!.setVisibility(View.GONE)
            if (heroShown && dir != 0) {
                heroInfo!!.animate()!!.cancel()
                heroInfo!!.setAlpha(0f)
                heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
                heroInfo!!
                    .animate()!!
                    .withLayer()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(520)
                    .setInterpolator(EASE)
                    .start()
            }
            return
        }
        if ("news" == it.type) {
            // News: section and newsroom, how long ago. No button: stories are read on the shelf.
            val age = News.age(this, it.published)
            heroMeta!!.setText(it.genres!! + (if (age!!.isEmpty()) "" else "  \u00B7  " + age))
            heroOverview!!.setText(it.overview)
            // Stories are for reading: the summary stays visible, up to four lines.
            heroOverview!!.setMaxLines(4)
            Ui.textSize(heroOverview!!, 13.5f)
            heroOverview!!.animate()!!.cancel()
            heroOverview!!.setVisibility(if (it.overview!!.isEmpty()) View.GONE else View.VISIBLE)
            heroOverview!!.setAlpha(0.85f)
            heroProvider!!.setVisibility(View.GONE)
            heroBtnIcon!!.setVisibility(View.GONE)
            if (heroShown && dir != 0) {
                heroInfo!!.animate()!!.cancel()
                heroInfo!!.setAlpha(0f)
                heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
                heroInfo!!
                    .animate()!!
                    .withLayer()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(520)
                    .setInterpolator(EASE)
                    .start()
            }
            return
        }
        val meta = ArrayList<String?>()
        if (!it.year!!.isEmpty()) meta.add(it.year)
        meta.add(if (it.type == "tv") "Series" else "Movie")
        if (!it.genres!!.isEmpty()) meta.add(it.genres)
        if (it.rating > 0) meta.add(String.format(java.util.Locale.US, "\u2605 %.1f", it.rating))
        heroMeta!!.setText(meta.joinToString("  \u00B7  "))
        heroOverview!!.setText(it.overview)
        val p = it.provider(this)
        heroBtnText!!.setText(
            if (p != null && !Suggestions.installed(this, p.pkg))
                I18n.resourceString(this, R.string.text_get)
            else "\u25B6  " + I18n.resourceString(this, R.string.text_open_55abf9)
        )
        val icon =
            if (p == null) 0
            else
                getResources()
                    .getIdentifier("provider_" + p.jwShort!!, "drawable", getPackageName())
        heroProvider!!.setImageResource(icon)
        heroProvider!!.setVisibility(if (icon == 0) View.GONE else View.VISIBLE)
        heroBtnIcon!!.setVisibility(View.GONE)
        if (logo != null) {
            heroLogo!!.setImageBitmap(logo)
            heroLogo!!.setVisibility(View.VISIBLE)
            heroTitle!!.setVisibility(View.GONE)
        }
        if (heroShown && dir != 0) {
            // Text glides in from the side you pressed, like the artwork.
            heroInfo!!.animate()!!.cancel()
            heroInfo!!.setAlpha(0f)
            heroInfo!!.setTranslationX((dp(28f) * dir).toFloat())
            heroInfo!!
                .animate()!!
                .withLayer()
                .alpha(1f)
                .translationX(0f)
                .setDuration(520)
                .setInterpolator(EASE)
                .start()
        }
    }

    /**
     * Artwork transition (tvOS carousel): the new image slides in from the side you pressed and
     * fades up over the old one, which drifts the other way and fades out.
     */
    fun crossfadeHero(bd: Bitmap?, dir: Int) {
        val next = heroBack
        heroBack = heroFront
        heroFront = next
        val old = heroBack
        next!!.animate()!!.cancel()
        next.setImageBitmap(bd)
        val target = if (heroShown) 1f else 0f
        if (dir == 0 || !heroShown) {
            next.setTranslationX(0f)
            next.setAlpha(target)
            old!!.setAlpha(0f)
            return
        }
        next.setTranslationX(screenW.toFloat() * 0.12f * dir.toFloat())
        next.setAlpha(0f)
        next.animate()!!.translationX(0f).alpha(1f).setDuration(650).setInterpolator(EASE).start()
        old!!.animate()!!.cancel()
        old.animate()!!
            .translationX((-screenW).toFloat() * 0.06f * dir.toFloat())
            .alpha(0f)
            .setDuration(650)
            .setInterpolator(EASE)
            .withEndAction({ old.setTranslationX(0f) })
            .start()
    }

    fun buildClassicShelfOverlays(shelf: FrameLayout?) {
        if (shelf == null) return
        classicCwBox = LinearLayout(this)
        classicCwBox!!.setOrientation(LinearLayout.VERTICAL)
        classicCwBox!!.setClipChildren(false)
        classicCwBox!!.setClipToPadding(false)
        classicCwBox!!.setVisibility(View.GONE)
        classicCwBox!!.setAlpha(0f)

        classicCwHeader = text(12f, Ui.font(this, "semibold"), 0.88f)
        classicCwHeader!!.setText(I18n.resourceString(this, R.string.text_continue_watching_5df929))
        classicCwHeader!!.setLetterSpacing(0.01f)
        classicCwHeader!!.setShadowLayer(dp(8f).toFloat(), 0f, dp(2f).toFloat(), -0x34000000)
        val hlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        hlp.leftMargin = dp(14f)
        hlp.bottomMargin = dp(4f)
        classicCwBox!!.addView(classicCwHeader, hlp)

        classicCwScroll =
            object : android.widget.HorizontalScrollView(this) {
                public override fun executeKeyEvent(event: KeyEvent?): Boolean {
                    return false
                }
            }
        classicCwScroll!!.setHorizontalScrollBarEnabled(false)
        classicCwScroll!!.setOverScrollMode(View.OVER_SCROLL_NEVER)
        classicCwScroll!!.setClipChildren(false)
        classicCwScroll!!.setClipToPadding(false)

        classicCwRow = LinearLayout(this)
        classicCwRow!!.setOrientation(LinearLayout.HORIZONTAL)
        classicCwRow!!.setClipChildren(false)
        classicCwRow!!.setClipToPadding(false)
        val padH = dp(14f)
        val padTop = dp(10f)
        val padBot = dp(16f)
        classicCwRow!!.setPadding(padH, padTop, side, padBot)
        classicCwScroll!!.addView(
            classicCwRow,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        classicCwBox!!.addView(
            classicCwScroll,
            LinearLayout.LayoutParams(screenW - (side - padH), ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val wlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            )
        wlp.leftMargin = side - padH
        wlp.bottomMargin = dp(14f)
        shelf.addView(classicCwBox, wlp)

        if (!Scenes.isScenesLook(this)) {
            rebuildClassicDashboardBox(shelf)
        }
    }

    fun rebuildClassicDashboardBox(shelf: FrameLayout?) {
        if (shelf == null) return
        if (classicDashboardBox != null) {
            shelf.removeView(classicDashboardBox)
        }
        classicDashboardBox =
            HomeDashboard.buildRow(this, unit, screenW, side, classicDashboardCards, glassSource)
        for (i in classicDashboardCards.indices) {
            val cardIdx = i
            val card = classicDashboardCards.get(i)
            val prev = card!!.getOnFocusChangeListener()
            card.setOnFocusChangeListener({ v, has ->
                if (has) focusedClassicDashboardIdx = cardIdx
                if (prev != null) prev.onFocusChange(v, has)
            })
        }
        if (focusedClassicDashboardIdx >= classicDashboardCards.size) {
            focusedClassicDashboardIdx = Math.max(0, classicDashboardCards.size - 1)
        }
        classicDashboardBox!!.setVisibility(View.GONE)
        classicDashboardBox!!.setAlpha(0f)
        val dlp =
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START,
            )
        dlp.bottomMargin = dp(16f)
        shelf.addView(classicDashboardBox, dlp)
    }

    fun focusRememberedClassicDashboardCard() {
        if (classicDashboardCards.isEmpty()) return
        val idx = Math.max(0, Math.min(focusedClassicDashboardIdx, classicDashboardCards.size - 1))
        focusedClassicDashboardIdx = idx
        val target = classicDashboardCards.get(idx)
        if (idx == 0) {
            var p: android.view.ViewParent? = target!!.getParent()
            while (p is View) {
                if (p is android.widget.HorizontalScrollView) {
                    (p as android.widget.HorizontalScrollView).smoothScrollTo(0, 0)
                    break
                }
                p = p.getParent()
            }
        }
        target!!.requestFocus()
    }

    fun refreshClassicDashboard() {
        if (shelfView != null) {
            rebuildClassicDashboardBox(shelfView)
            syncClassicTopShelfForIndex(focusedIndex)
        }
    }

    fun onClassicNonAppFocused() {
        if (Scenes.isScenesLook(this) || folderMode) return
        activeClassicCwPkg = null
        hideClassicCw()
        showClassicDashboard()
    }

    fun syncClassicTopShelfForIndex(index: Int) {
        if (Scenes.isScenesLook(this) || folderMode) {
            activeClassicCwPkg = null
            hideClassicCw()
            hideClassicDashboard()
            return
        }
        if (statusFocused() || (weatherCard != null && weatherCard!!.isFocused())) {
            onClassicNonAppFocused()
            return
        }
        // Do not show Continue Watching for apps below the dock row
        if (index >= Math.max(1, currentDockCols)) {
            activeClassicCwPkg = null
            hideClassicCw()
            if (HomeDashboard.isShowWhenNoCw(this)) {
                showClassicDashboard()
            } else {
                hideClassicDashboard()
            }
            return
        }
        val a = if ((index >= 0 && index < shown.size)) shown.get(index) else null
        if (
            (a == null ||
                isSettings(a) ||
                FOLDER_KEY == a.key ||
                INPUTS_KEY == a.key ||
                a.pkg == null ||
                a.pkg!!.isEmpty())
        ) {
            onClassicNonAppFocused()
            return
        }
        if (!cwEnabled()) {
            activeClassicCwPkg = null
            hideClassicCw()
            if (HomeDashboard.isShowWhenNoCw(this)) {
                showClassicDashboard()
            } else {
                hideClassicDashboard()
            }
            return
        }
        showClassicCwForPackage(a.pkg)
    }

    fun showClassicDashboard() {
        if (!HomeDashboard.isAnyEnabled(this) || folderMode) {
            hideClassicDashboard()
            return
        }
        if ((classicDashboardBox == null || classicDashboardCards.isEmpty()) && shelfView != null) {
            rebuildClassicDashboardBox(shelfView)
        }
        if (classicDashboardBox == null || classicDashboardCards.isEmpty()) return
        classicDashboardBox!!.animate()!!.cancel()
        if (classicDashboardBox!!.getVisibility() != View.VISIBLE) {
            classicDashboardBox!!.setVisibility(View.VISIBLE)
            classicDashboardBox!!.setAlpha(0f)
            classicDashboardBox!!.setTranslationY(dp(8f).toFloat())
        }
        classicDashboardBox!!
            .animate()!!
            .alpha(1f)
            .translationY(0f)
            .setDuration(210)
            .setInterpolator(EASE)
            .start()
    }

    fun hideClassicDashboard() {
        if (classicDashboardBox == null || classicDashboardBox!!.getVisibility() != View.VISIBLE)
            return
        classicDashboardBox!!.animate()!!.cancel()
        classicDashboardBox!!.setAlpha(0f)
        classicDashboardBox!!.setVisibility(View.GONE)
    }

    fun hideClassicCw() {
        classicCwLoadGen++
        if (classicCwBox == null || classicCwBox!!.getVisibility() != View.VISIBLE) return
        classicCwBox!!.animate()!!.cancel()
        classicCwBox!!.setAlpha(0f)
        classicCwBox!!.setVisibility(View.GONE)
    }

    fun showClassicCwForPackage(pkg: String?) {
        if (sceneHome == null || classicCwBox == null || pkg == null || pkg.isEmpty()) {
            hideClassicCw()
            if (HomeDashboard.isShowWhenNoCw(this)) showClassicDashboard()
            else hideClassicDashboard()
            return
        }
        if (!cwEnabled()) {
            activeClassicCwPkg = null
            hideClassicCw()
            if (HomeDashboard.isShowWhenNoCw(this)) showClassicDashboard()
            else hideClassicDashboard()
            return
        }
        if (
            pkg == activeClassicCwPkg &&
                classicCwBox!!.getVisibility() == View.VISIBLE &&
                !classicCwCards.isEmpty()
        ) {
            hideClassicDashboard()
            return
        }
        if (!HomeDashboard.isShowWhenNoCw(this)) {
            hideClassicDashboard()
        }
        activeClassicCwPkg = pkg
        val gen = ++classicCwLoadGen
        io.execute({
            val list = sceneHome!!.loadWatchCardsForPackage(pkg)
            handler.post({
                if (
                    gen != classicCwLoadGen ||
                        pkg != activeClassicCwPkg ||
                        folderMode ||
                        Scenes.isScenesLook(this)
                ) {
                    return@post
                }
                val restoreSlot = pendingClassicCwFocusSlot
                pendingClassicCwFocusSlot = -1
                classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
                classicCwRow!!.removeAllViews()
                classicCwCards.clear()
                if (list.isEmpty()) {
                    classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
                    classicCwBox!!.animate()!!.cancel()
                    classicCwBox!!.setAlpha(0f)
                    classicCwBox!!.setVisibility(View.GONE)
                    if (HomeDashboard.isShowWhenNoCw(this)) {
                        showClassicDashboard()
                    } else {
                        hideClassicDashboard()
                    }
                    if (restoreSlot >= 0) {
                        focusIndex(focusedIndex)
                    }
                    return@post
                }
                hideClassicDashboard()
                if (classicCwHeader != null) {
                    classicCwHeader!!.setText(
                        I18n.resourceString(this, R.string.text_continue_watching_5df929)
                    )
                }
                val cardW = dp(SceneHome.SHELF_CARD_W_DP)
                val cardH = dp(SceneHome.SHELF_CARD_H_DP)
                val cardGap = dp(SceneHome.SHELF_CARD_GAP_DP)
                var idx = 0
                while (idx < list.size && idx < SceneHome.MAX_SHELF_ITEMS) {
                    val cardIndex = idx
                    val item = list.get(idx)
                    val card =
                        sceneHome!!.buildWatchCard(
                            item,
                            cardIndex,
                            cardW,
                            cardH,
                            { v, has ->
                                if (has && classicCwScroll != null) {
                                    val scrollX = Math.max(0, v!!.getLeft() - dp(32f))
                                    classicCwScroll!!.smoothScrollTo(scrollX, 0)
                                }
                            },
                        )
                    val clp = LinearLayout.LayoutParams(cardW, cardH)
                    if (idx > 0) clp.leftMargin = cardGap
                    classicCwRow!!.addView(card, clp)
                    classicCwCards.add(card)
                    idx++
                }
                if (classicCwScroll != null) classicCwScroll!!.scrollTo(0, 0)
                classicCwRow!!.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
                if (restoreSlot >= 0 && !classicCwCards.isEmpty()) {
                    classicCwCards
                        .get(Math.min(restoreSlot, classicCwCards.size - 1))!!
                        .requestFocus()
                }
                classicCwBox!!.animate()!!.cancel()
                if (classicCwBox!!.getVisibility() != View.VISIBLE) {
                    classicCwBox!!.setVisibility(View.VISIBLE)
                    classicCwBox!!.setAlpha(0f)
                    classicCwBox!!.setTranslationY(dp(8f).toFloat())
                }
                classicCwBox!!
                    .animate()!!
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(210)
                    .setInterpolator(EASE)
                    .start()
            })
        })
    }

    fun refreshClassicCwAfterRemove(pkg: String?, focusSlot: Int) {
        activeClassicCwPkg = null
        pendingClassicCwFocusSlot = Math.max(0, focusSlot)
        syncClassicTopShelfForIndex(focusedIndex)
    }

    fun updateStatusClockFormat() {
        if (statusClock == null) return
        val fmt = if (Scenes.isClock24h(this)) "H:mm" else "h:mm a"
        statusClock!!.setFormat12Hour(fmt)
        statusClock!!.setFormat24Hour(fmt)
    }

    fun detachNotificationsPanel() {
        if (activeNotificationsPanel != null) {
            activeNotificationsPanel!!.detach()
            activeNotificationsPanel = null
        }
    }

    fun heroFocused(has: Boolean) {
        if (has && !heroRequested) {
            // Android parked focus here on its own (startup/rebuild): hand it back to the dock.
            handler.post({ focusIndex(Math.min(focusedIndex, Math.max(0, tiles.size - 1))) })
            return
        }
        if (!has) heroRequested = false
        if (has) {
            setHeroShown(true)
            heroButton!!
                .animate()!!
                .scaleX(1.08f)
                .scaleY(1.08f)
                .setDuration(220)
                .setInterpolator(LIFT)
                .start()
            heroButton!!.setElevation(dp(10f).toFloat())
            heroBtnBg!!.setColor(-0x1)
            heroBtnText!!.setTextColor(-0xeeeeec)
            scroll!!.smoothScrollTo(0, 0)
            scroll!!
                .animate()!!
                .translationY((screenH - shelfH + dp(30f)).toFloat())
                .setDuration(380)
                .setInterpolator(EASE)
                .setUpdateListener(null)
                .withEndAction(Runnable({ this.invalidateGlass() }))
                .start()
            heroInfo!!.animate()!!.translationY(0f).setDuration(380).setInterpolator(EASE).start()
            heroDots!!.animate()!!.translationY(0f).setDuration(380).setInterpolator(EASE).start()
            heroOverview!!.setVisibility(View.VISIBLE)
            heroButton!!.setVisibility(if (heroIsNews()) View.GONE else View.VISIBLE)
            heroRemove!!.setVisibility(if (heroIsContinue()) View.VISIBLE else View.GONE)
            heroRemove!!.setAlpha(1f)
            if (continueMode() && heroStrip!!.getChildCount() > 0)
                heroStrip!!.setVisibility(View.VISIBLE)
            heroOverview!!.animate()!!.alpha(0.85f).setDuration(320).setStartDelay(80).start()
            heroButton!!.animate()!!.alpha(1f).setDuration(320).setStartDelay(80).start()
            handler.removeCallbacks(heroAdvance)
        } else {
            heroButton!!.animate()!!.scaleX(1f).scaleY(1f).setDuration(180).start()
            heroButton!!.setElevation(0f)
            heroBtnBg!!.setColor(0x47FFFFFF)
            heroBtnText!!.setTextColor(Color.WHITE)
            scroll!!
                .animate()!!
                .translationY(0f)
                .setDuration(340)
                .setInterpolator(EASE)
                .setUpdateListener(null)
                .withEndAction(Runnable({ this.invalidateGlass() }))
                .start()
            heroInfo!!
                .animate()!!
                .translationY(heroInfoRestY())
                .setDuration(340)
                .setInterpolator(EASE)
                .start()
            heroDots!!
                .animate()!!
                .translationY(heroDotsRestY())
                .setDuration(340)
                .setInterpolator(EASE)
                .start()
            if (!heroIsNews()) {
                heroOverview!!
                    .animate()!!
                    .alpha(0f)
                    .setDuration(160)
                    .setStartDelay(0)
                    .withEndAction({ heroOverview!!.setVisibility(View.GONE) })
                    .start()
            }
            heroButton!!
                .animate()!!
                .alpha(0f)
                .setDuration(160)
                .setStartDelay(0)
                .withEndAction({ heroButton!!.setVisibility(View.GONE) })
                .start()
            if (removeSelected) selectRemove(false)
            heroRemove!!.setVisibility(View.GONE)
            heroStrip!!.setVisibility(View.GONE)
            scheduleAdvance()
        }
    }

    fun heroIsContinue(): Boolean {
        return heroIndex >= 0 &&
            heroIndex < heroItems.size &&
            !heroItems.get(heroIndex)!!.pkg!!.isEmpty()
    }

    /** Moves the highlight between Resume and Remove (the carousel keeps focus). */
    fun selectRemove(on: Boolean) {
        removeSelected = on
        heroBtnBg!!.setColor(if (on) 0x47FFFFFF else -0x1)
        heroBtnText!!.setTextColor(if (on) Color.WHITE else -0xeeeeec)
        heroRemoveBg!!.setColor(if (on) -0x1 else 0x47FFFFFF)
        heroRemove!!.setTextColor(if (on) -0xeeeeec else Color.WHITE)
        heroButton!!
            .animate()!!
            .scaleX(if (on) 1f else 1.08f)
            .scaleY(if (on) 1f else 1.08f)
            .setDuration(180)
            .start()
        heroRemove!!
            .animate()!!
            .scaleX(if (on) 1.08f else 1f)
            .scaleY(if (on) 1.08f else 1f)
            .setDuration(180)
            .start()
    }

    fun removeHeroItem(it: Suggestions.Item) {
        MediaWatchService.Store.remove(this, it.key)
        selectRemove(false)
        lastCwSig = ""
        heroVersion = -1
        toast(I18n.resourceString(this, R.string.message_removed, it.title))
        loadHero()
    }

    /** News stories have no button: they are read right on the shelf. */
    fun heroIsNews(): Boolean {
        return heroIndex >= 0 &&
            heroIndex < heroItems.size &&
            "news" == heroItems.get(heroIndex)!!.type
    }

    /**
     * Carousel and capsule navigation: LEFT/RIGHT browse, OK opens, UP/DOWN move between capsule,
     * carousel and dock.
     */
    fun heroKeys(ev: KeyEvent?): Boolean {
        if (moveIndex >= 0) return false
        val k = ev!!.getKeyCode()
        val down = ev.getAction() == KeyEvent.ACTION_DOWN
        val f = getCurrentFocus()
        val heroActive = shelfView!!.isFocusable() && !folderMode
        if (f === shelfView) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) {
                        if (removeSelected) selectRemove(false) else heroStep(-1, true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) {
                        if (!removeSelected && heroIsContinue()) selectRemove(true)
                        else heroStep(1, true)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!down && !heroItems.isEmpty()) {
                        if (removeSelected) removeHeroItem(heroItems.get(heroIndex)!!)
                        else openHeroItem(heroItems.get(heroIndex)!!)
                    }
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    if (
                        !down && !heroItems.isEmpty() && !heroItems.get(heroIndex)!!.pkg!!.isEmpty()
                    ) {
                        val it = heroItems.get(heroIndex)
                        val l = ArrayList<String?>()
                        val act = ArrayList<Runnable?>()
                        l.add(I18n.resourceString(this, R.string.text_resume_06852b))
                        act.add({ openHeroItem(it!!) })
                        l.add(
                            I18n.resourceString(this, R.string.text_remove_from_continue_watching)
                        )
                        act.add({
                            MediaWatchService.Store.remove(this, it!!.key)
                            heroItems = ArrayList<Suggestions.Item?>()
                            loadHero()
                        })
                        showMenu(heroButton, it!!.title, l, act, 1)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down) focusTop()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_BACK -> {
                    if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                    return true
                }
                else -> return false
            }
        }
        if (f === switcher) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) {
                        if (continueMode()) setShelfMode("suggest")
                        else if (weatherShown()) weatherCard!!.requestFocus()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    // Past the last tab, Right continues to the status row (Control Center).
                    if (down) {
                        if (continueMode()) ccButton!!.requestFocus() else setShelfMode("continue")
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (!down) setShelfMode(if (continueMode()) "suggest" else "continue")
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down) ccButton!!.requestFocus()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_BACK -> {
                    if (down) {
                        if (heroActive) {
                            heroRequested = true
                            shelfView!!.requestFocus()
                        } else {
                            focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                        }
                    }
                    return true
                }
                else -> return false
            }
        }
        if (
            f === classicWeatherButton ||
                f === refreshButton ||
                f === searchButton ||
                f === ccButton ||
                f === avatarView
        ) {
            // Status row, left to right: Weather (if Big Clock), Refresh, Search, Control Center,
            // profile.
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down) {
                    if (f === avatarView) ccButton!!.requestFocus()
                    else if (f === ccButton) {
                        if (
                            searchButton != null && searchButton!!.getVisibility() == View.VISIBLE
                        ) {
                            searchButton!!.requestFocus()
                        } else {
                            refreshButton!!.requestFocus()
                        }
                    } else if (f === searchButton) refreshButton!!.requestFocus()
                    else if (
                        f === refreshButton &&
                            classicWeatherButton != null &&
                            classicWeatherButton!!.getVisibility() == View.VISIBLE
                    ) {
                        classicWeatherButton!!.requestFocus()
                    } else if (switcher!!.getVisibility() == View.VISIBLE) switcher!!.requestFocus()
                    else if (weatherShown()) weatherCard!!.requestFocus()
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) {
                    if (f === classicWeatherButton) refreshButton!!.requestFocus()
                    else if (f === refreshButton) {
                        if (
                            searchButton != null && searchButton!!.getVisibility() == View.VISIBLE
                        ) {
                            searchButton!!.requestFocus()
                        } else {
                            ccButton!!.requestFocus()
                        }
                    } else if (f === searchButton) ccButton!!.requestFocus()
                    else if (
                        f === ccButton &&
                            avatarView != null &&
                            avatarView!!.getVisibility() == View.VISIBLE
                    )
                        avatarView!!.requestFocus()
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
                if (down) focusBelowStatus()
                return true
            }
            return k == KeyEvent.KEYCODE_DPAD_UP
        }
        if (f === weatherCard) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) focusTop()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_BACK -> {
                    if (down) {
                        focusBelowStatus()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_LEFT -> return true
                else -> return false
            }
        }
        val dashIdx = classicDashboardCards.indexOf(f)
        if (dashIdx >= 0) {
            if (HomeDashboard.isMovingWidget) {
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (down) HomeDashboard.moveActiveWidget(this, -1)
                    return true
                }
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    if (down) HomeDashboard.moveActiveWidget(this, 1)
                    return true
                }
                if (
                    k == KeyEvent.KEYCODE_BACK ||
                        k == KeyEvent.KEYCODE_DPAD_UP ||
                        k == KeyEvent.KEYCODE_DPAD_DOWN
                ) {
                    if (down) HomeDashboard.endMovingWidget(this)
                    return true
                }
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && dashIdx > 0) classicDashboardCards.get(dashIdx - 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && dashIdx + 1 < classicDashboardCards.size)
                    classicDashboardCards.get(dashIdx + 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) focusTop()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
                if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                return true
            }
            return false
        }
        val cwIdx = classicCwCards.indexOf(f)
        if (cwIdx >= 0) {
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && cwIdx > 0) classicCwCards.get(cwIdx - 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && cwIdx + 1 < classicCwCards.size)
                    classicCwCards.get(cwIdx + 1)!!.requestFocus()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) focusTop()
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_BACK) {
                if (down) focusIndex(Math.min(focusedIndex, Math.max(1, currentDockCols) - 1))
                return true
            }
            if (k == KeyEvent.KEYCODE_MENU) {
                if (!down && sceneHome != null && f!!.getTag() is SceneHome.WatchCardData) {
                    val item = f.getTag() as SceneHome.WatchCardData?
                    sceneHome!!.showWatchCardMenu(f, item!!)
                    activeClassicCwPkg = null
                }
                return true
            }
            return false
        }
        val i = tiles.indexOf(f)
        if (i >= 0) {
            val cols = Math.max(1, currentDockCols)
            if (k == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (down && i > 0) focusIndex(i - 1)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down && i + 1 < tiles.size) focusIndex(i + 1)
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP) {
                if (down) {
                    if (i < cols) {
                        if (
                            (!folderMode &&
                                classicDashboardBox != null &&
                                classicDashboardBox!!.getVisibility() == View.VISIBLE &&
                                !classicDashboardCards.isEmpty())
                        ) {
                            focusRememberedClassicDashboardCard()
                        } else if (
                            (!folderMode &&
                                classicCwBox != null &&
                                classicCwBox!!.getVisibility() == View.VISIBLE &&
                                !classicCwCards.isEmpty())
                        ) {
                            classicCwCards.get(0)!!.requestFocus()
                        } else if (heroActive) {
                            heroRequested = true
                            shelfView!!.requestFocus()
                        } else {
                            focusTop()
                        }
                    } else {
                        focusIndex(i - cols)
                    }
                }
                return true
            }
            if (k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (down) {
                    val curGridRow = i / cols
                    val totalGridRows = (tiles.size + cols - 1) / cols
                    if (curGridRow + 1 < totalGridRows) {
                        focusIndex(Math.min(i + cols, tiles.size - 1))
                    }
                }
                return true
            }
        }
        return false
    }

    fun openHeroItem(it: Suggestions.Item) {
        if ("news" == it.type) return // news is read on the shelf; there is nothing to open
        if (it.pkg!!.isEmpty()) {
            Suggestions.open(this, it)
            return
        }
        MediaWatchService.Store.openContinueItem(
            this,
            it,
            {
                for (e in all.values) {
                    if (it.pkg == e!!.pkg && e.launch != null) {
                        launchAnimated(heroButton, e)
                        return@openContinueItem
                    }
                }
                var i = getPackageManager().getLeanbackLaunchIntentForPackage(it.pkg!!)
                if (i == null) i = getPackageManager().getLaunchIntentForPackage(it.pkg!!)
                if (i != null) {
                    showLaunchDim()
                    Suggestions.start(this, i)
                    overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
                    val pkg = it.pkg
                    io.execute({ noteLaunched(pkg) })
                }
            },
        )
    }

    /** Slow elliptical tilt of the focused card with the highlight drifting against it. */
    fun startSway(v: View?, glare: View?) {
        if (moveIndex >= 0 || !v!!.hasFocus() && !v.isFocused()) return
        stopSway(swayView)
        swayView = v
        sway = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat())
        sway!!.setDuration(5200)
        sway!!.setRepeatCount(ValueAnimator.INFINITE)
        sway!!.setInterpolator(android.view.animation.LinearInterpolator())
        sway!!.addUpdateListener({ an ->
            val t = an.getAnimatedValue() as Float
            val sin = Math.sin(t.toDouble()).toFloat()
            val cos = Math.cos(t.toDouble()).toFloat()
            v.setRotationY(2.2f * sin)
            v.setRotationX(-1.4f * cos)
        })
        sway!!.start()
    }

    fun stopSway(v: View?) {
        if (sway != null && (v == null || v === swayView)) {
            sway!!.cancel()
            sway = null
            if (swayView != null) {
                swayView!!.animate()!!.rotationX(0f).rotationY(0f).setDuration(160).start()
            }
            swayView = null
        }
    }

    /**
     * Immediately halts all launcher animations and timers before starting an external app
     * (cleanyourtv style) so 100% of CPU/GPU goes to the opening app and WindowManager transition.
     */
    fun prepareForAppLaunch() {
        stopSway(null)
        if (!folderMode && prefs != null) {
            prefs!!.edit()!!.putInt("last_classic_idx", focusedIndex)!!.apply()
        }
        if (sceneHome != null) sceneHome!!.sceneView!!.stop()
        if (scroll != null) scroll!!.animate()!!.cancel()
        if (heroFront != null) heroFront!!.animate()!!.cancel()
        if (heroBack != null) heroBack!!.animate()!!.cancel()
        if (heroInfo != null) heroInfo!!.animate()!!.cancel()
        if (heroDots != null) heroDots!!.animate()!!.cancel()
        if (chevron != null) chevron!!.animate()!!.cancel()
        handler.removeCallbacks(shelfUpdate)
        handler.removeCallbacks(heroAdvance)
        handler.removeCallbacks(weatherTick)
        handler.removeCallbacks(idleRunnable)
    }

    fun showLaunchDim() {
        prepareForAppLaunch()
        if (launchDimView != null) {
            launchDimView!!.animate()!!.cancel()
            launchDimView!!.setVisibility(View.VISIBLE)
            launchDimView!!.setAlpha(0f)
            launchDimView!!
                .animate()!!
                .withLayer()
                .alpha(1f)
                .setDuration(150)
                .setInterpolator(EASE)
                .start()
        }
    }

    fun clearLaunchDim() {
        if (launchDimView != null) {
            launchDimView!!.animate()!!.cancel()
            launchDimView!!.setAlpha(0f)
            launchDimView!!.setVisibility(View.GONE)
        }
    }

    /** Launches the selected app with a fast 60fps zoom-out + screen dim transition. */
    fun launchAnimated(tile: View?, a: AppEntry) {
        if (INPUTS_KEY == a.key) {
            ControlPanelOverlay.openInputs(this, { showInputs(tile) })
            return
        }
        if (a == null || a.launch == null) return
        PinLock.guardAppLaunch(this, a.pkg, a.label, { performLaunchAnimated(tile, a) })
    }

    private fun performLaunchAnimated(tile: View?, a: AppEntry?) {
        if (a == null || a.launch == null) return
        try {
            showLaunchDim()
            startActivity(a.launch)
            overridePendingTransition(R.anim.app_open_enter, R.anim.app_open_exit)
            val pkg = a.pkg
            lastLaunchedPkg = pkg
            io.execute({ noteLaunched(pkg) })
        } catch (e: ActivityNotFoundException) {
            clearLaunchDim()
            if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.sceneView!!.start()
            toast(I18n.resourceString(this, R.string.message_cannot_open_app, a.label))
        } catch (e: SecurityException) {
            clearLaunchDim()
            if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.sceneView!!.start()
            toast(I18n.resourceString(this, R.string.message_cannot_open_app, a.label))
        }
    }

    /** Coming back to Home after a launch: the card fades away and the grid zooms back in. */
    fun finishLaunchReturn() {
        val ov = launchOverlay
        val tile = launchTile
        launchOverlay = null
        launchTile = null
        if (ov == null) return
        handler.removeCallbacksAndMessages(null)

        scroll!!.setScaleX(1.06f)
        scroll!!.setScaleY(1.06f)
        scroll!!
            .animate()!!
            .withLayer()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(420)
            .setInterpolator(EASE)
            .setUpdateListener(null)
            .withEndAction(Runnable({ this.invalidateGlass() }))
            .start()
        clockBox!!.animate()!!.alpha(clockAlpha()).setDuration(420).start()
        switcher!!.animate()!!.alpha(if (folderMode) 0f else clockAlpha()).setDuration(420).start()
        weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(420).start()
        if (tile != null) tile.animate()!!.alpha(1f).setDuration(300).start()
        ov.animate()!!
            .withLayer()
            .alpha(0f)
            .scaleX(0.96f)
            .scaleY(0.96f)
            .setDuration(300)
            .setListener(
                object : AnimatorListenerAdapter() {
                    public override fun onAnimationEnd(animation: Animator) {
                        root!!.removeView(ov)
                    }
                }
            )
            .start()
        if (tile != null) tile.requestFocus()
    }

    /**
     * The colour the app paints first: its Android 12 splash background, else its window
     * background. Ending the zoom on this colour makes the handoff to the app seamless.
     */
    fun launchBackground(a: AppEntry, fallback: Int): Int {
        val cn = a.launch!!.getComponent()
        if (cn == null) return fallback
        try {
            val ai = getPackageManager().getActivityInfo(cn, 0)
            val pc = createPackageContext(cn.getPackageName(), 0)
            val theme = pc!!.getResources()!!.newTheme()
            theme!!.applyStyle(ai.getThemeResource(), true)
            val attrs =
                if (Build.VERSION.SDK_INT >= 31)
                    intArrayOf(
                        android.R.attr.windowSplashScreenBackground,
                        android.R.attr.windowBackground,
                    )
                else intArrayOf(android.R.attr.windowBackground)
            val ta = theme.obtainStyledAttributes(attrs)
            try {
                for (i in attrs.indices) {
                    val v = ta.peekValue(i)
                    if (v == null) continue
                    var color = 0
                    if (
                        v.type >= TypedValue.TYPE_FIRST_COLOR_INT &&
                            v.type <= TypedValue.TYPE_LAST_COLOR_INT
                    ) {
                        color = v.data
                    } else {
                        val d = ta.getDrawable(i)
                        if (d is ColorDrawable) color = (d as ColorDrawable).getColor()
                    }
                    if (Color.alpha(color) > 200) return color or -0x1000000
                }
            } finally {
                ta.recycle()
            }
        } catch (e: Exception) {
            // Theme unreadable: keep the banner colour.
        }

        return fallback
    }

    /** Colour along the banner's edges, so the zoomed card blends with the banner art. */
    fun edgeColor(a: AppEntry?): Int {
        val b = backdropSharp(a!!, 96, 54)
        val w = b!!.getWidth() - 3
        val h = b.getHeight() - 3
        val px =
            intArrayOf(
                b.getPixel(2, 2),
                b.getPixel(w, 2),
                b.getPixel(2, h),
                b.getPixel(w, h),
                b.getPixel(w / 2, 2),
                b.getPixel(w / 2, h),
            )
        var r = 0
        var g = 0
        var bl = 0
        for (p in px) {
            r += Color.red(p)
            g += Color.green(p)
            bl += Color.blue(p)
        }
        b.recycle()
        return Color.rgb(r / px.size, g / px.size, bl / px.size)
    }

    fun appLabel(pkg: String?): String? {
        var e: AppEntry? = null
        for (a in all.values) if (pkg == a!!.pkg) e = a
        if (e != null) return e.label
        try {
            return getPackageManager()
                .getApplicationLabel(getPackageManager().getApplicationInfo(pkg!!, 0))
                .toString()
        } catch (ex: PackageManager.NameNotFoundException) {
            return pkg
        }
    }

    /** Up Next strip: one thumbnail per entry with a progress bar; the current one is lifted. */
    fun buildStrip(items: List<Suggestions.Item?>?) {
        heroStrip!!.removeAllViews()
        if (!continueMode()) return
        var i = 0
        while (i < items!!.size && i < 8) {
            val it = items.get(i)
            val th = FrameLayout(this)
            val tbg = GradientDrawable()
            tbg.setCornerRadius(dp(6f).toFloat())
            tbg.setColor(0x33FFFFFF)
            th.setBackground(tbg)
            th.setOutlineProvider(roundedOutline(floatArrayOf(dp(6f).toFloat())))
            th.setClipToOutline(true)
            val iv = ImageView(this)
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP)
            th.addView(iv, match())
            if (it!!.progress >= 0) {
                val track = View(this)
                track.setBackgroundColor(0x4DFFFFFF)
                val tlp =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(3f),
                        Gravity.BOTTOM,
                    )
                tlp.setMargins(dp(6f), 0, dp(6f), dp(5f))
                th.addView(track, tlp)
                val bar = View(this)
                bar.setBackgroundColor(Color.WHITE)
                val blp =
                    FrameLayout.LayoutParams(
                        Math.max(dp(3f), Math.round((dp(100f) - dp(12f)) * it.progress)),
                        dp(3f),
                        Gravity.BOTTOM or Gravity.START,
                    )
                blp.setMargins(dp(6f), 0, 0, dp(5f))
                th.addView(bar, blp)
            }
            val lp = LinearLayout.LayoutParams(dp(100f), dp(56f))
            lp.rightMargin = dp(10f)
            heroStrip!!.addView(th, lp)
            io.execute({
                val b = Suggestions.image(this, it.backdrop, "w300", 240)
                if (b != null) handler.post({ iv.setImageBitmap(b) })
            })
            i++
        }
    }

    fun selectStrip(index: Int) {
        for (i in 0 until heroStrip!!.getChildCount()) {
            val v = heroStrip!!.getChildAt(i)
            val on = i == index
            v!!
                .animate()!!
                .scaleX(if (on) 1.12f else 1f)
                .scaleY(if (on) 1.12f else 1f)
                .alpha(if (on) 1f else 0.6f)
                .setDuration(220)
                .setInterpolator(LIFT)
                .start()
        }
    }

    /** Banner rendered sharp, minus a hairline border so anti-aliased edges don't get extended. */
    fun bannerArt(a: AppEntry?): Bitmap? {
        val w = 640
        val h = 360
        val `in` = 3
        val full = backdropSharp(a!!, w, h)
        val art = Bitmap.createBitmap(full!!, `in`, `in`, w - 2 * `in`, h - 2 * `in`)
        if (art != full) full.recycle()
        return art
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

    fun copyOf(d: Drawable): Drawable? {
        val cs = d.getConstantState()
        return if (cs != null) cs.newDrawable(getResources()).mutate() else d
    }

    fun clockAlpha(): Float {
        return Math.max(0f, 1f - scroll!!.getScrollY() / (shelfH * 0.4f))
    }

    fun onTileFocused(index: Int) {
        focusedIndex = index
        val cols = Math.max(1, currentDockCols)
        setHeroShown(false)
        syncClassicTopShelfForIndex(index)
        val row = index / cols
        scrollToRow(row)
        handler.removeCallbacks(shelfUpdate)
        handler.postDelayed(shelfUpdate, 90)
    }

    /**
     * Row tops come from the fixed grid geometry rather than getTop(), so this also works right
     * after buildGrid() (e.g. while moving a card), before the new rows have been laid out. Uses an
     * explicit ObjectAnimator on scrollY instead of ScrollView.smoothScrollTo because Android's
     * ScrollView aborts smooth scroll and jumps immediately if called twice within 250ms.
     */
    fun scrollToRow(row: Int) {
        val focusGrowY = Math.round(tileH * (FOCUS_SCALE - 1f) / 2f)
        val dockPadVScaled = focusGrowY + dp(12f)
        val rowH = tileH + labelH + gap / 2
        val rowTop =
            if (!hasDock()) shelfH + row * rowH
            else if (row == 0) shelfH
            else shelfH + tileH + 2 * dockPadVScaled + dockGapBelow() + (row - 1) * rowH
        val target = Math.max(0, if (row == 0) 0 else rowTop - (screenH * 0.30f).toInt())
        val cur = scroll!!.getScrollY()
        if (scrollAnim != null) {
            scrollAnim!!.cancel()
            scrollAnim = null
        }
        if (Math.abs(cur - target) <= 2) {
            scroll!!.scrollTo(0, target)
            return
        }
        scrollAnim = ObjectAnimator.ofInt(scroll, "scrollY", cur, target)
        scrollAnim!!.setDuration(380)
        scrollAnim!!.setInterpolator(EASE)
        scrollAnim!!.start()
    }

    fun updateShelf(a: AppEntry?) {
        shelfEntry = a
    }

    fun focusIndex(i: Int) {
        var i = i
        if (tiles.isEmpty()) return
        i = Math.max(0, Math.min(i, tiles.size - 1))
        tiles.get(i)!!.requestFocus()
        focusedIndex = i
        updateShelf(shown.get(i))
        val cols = Math.max(1, currentDockCols)
        val row = i / cols
        if (content!!.isLayoutRequested()) {
            scroll!!.post({ scrollToRow(row) })
        }
    }

    fun goTop() {
        if (Scenes.isScenesLook(this) && sceneHome != null) {
            if (sceneHome!!.isSheetOpen) sceneHome!!.closeSheet()
            sceneHome!!.focusDockPreserveState(sceneHome!!.focusedDockIdx)
            return
        }
        focusIndex(focusedIndex)
    }

    fun currentKey(): String? {
        return if (focusedIndex >= 0 && focusedIndex < shown.size) shown.get(focusedIndex)!!.key
        else null
    }

    fun indexOfKey(key: String?): Int {
        for (j in shown.indices) if (shown.get(j)!!.key == key) return j
        return -1
    }

    // ---------------------------------------------------------------- folder of hidden apps

    fun folderEntry(): AppEntry {
        val f = AppEntry()
        f.key = FOLDER_KEY
        f.label = I18n.resourceString(this, R.string.text_other_apps_bdcc9c)
        f.color = -0xc5c5c4
        f.banner = BitmapDrawable(getResources(), folderArt())
        f.icon = f.banner
        return f
    }

    /** Folder card: dark glass gradient, 3x3 app-grid glyph, title and hidden-app count. */
    fun folderArt(): Bitmap? {
        val w = 360
        val h = 216
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        // tvOS system-icon style: a vivid vertical gradient, white glyph, no words.
        p.setShader(
            LinearGradient(0f, 0f, 0f, h.toFloat(), -0x91840e, -0xc5c038, Shader.TileMode.CLAMP)
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.setShader(null)

        val cell = 28
        val gapPx = 11
        val grid = cell * 3 + gapPx * 2
        val gx = (w - grid) / 2f
        val gy = (h - grid) / 2f
        val sh = Paint(Paint.ANTI_ALIAS_FLAG)
        sh.setColor(0x33000000)
        sh.setMaskFilter(
            android.graphics.BlurMaskFilter(6f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        )
        p.setColor(Color.WHITE)
        for (i in 0..8) {
            val x = gx + (i % 3) * (cell + gapPx)
            val y = gy + (i / 3) * (cell + gapPx)
            c.drawRoundRect(x, y + 3, x + cell, y + cell.toFloat() + 3f, 8f, 8f, sh)
            c.drawRoundRect(x, y, x + cell, y + cell, 8f, 8f, p)
        }
        return b
    }

    fun backdropSharp(e: AppEntry, w: Int, h: Int): Bitmap? {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(if (e.banner != null) -0xe3e3e2 else e.color)
        val d = if (e.banner != null) e.banner else e.icon
        if (d != null) {
            val old = d.copyBounds()
            if (e.banner != null) {
                d.setBounds(0, 0, w, h)
            } else {
                val s = h * 6 / 10
                d.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
            }
            d.draw(c)
            d.setBounds(old)
        }
        return b
    }

    fun enterFolder() {
        if (effectiveOtherApps.isEmpty()) return
        animateGridSwap({
            folderMode = true
            setHeroShown(false)
            hideClassicCw()
            hideClassicDashboard()
            if (
                !Scenes.isScenesLook(this) &&
                    Scenes.isClassicBigClockEnabled(this) &&
                    sceneHome != null
            ) {
                sceneHome!!.sceneView!!.setAlpha(0f)
            }
            switcher!!.setAlpha(0f)
            weatherCard!!.setAlpha(0f)
            shelfEmpty!!.setAlpha(0f)
            buildGrid()
            shelfEntry = null
            scroll!!.scrollTo(0, 0)
            focusIndex(0)
        })
    }

    fun exitFolder() {
        animateGridSwap({
            folderMode = false
            if (
                !Scenes.isScenesLook(this) &&
                    Scenes.isClassicBigClockEnabled(this) &&
                    sceneHome != null
            ) {
                sceneHome!!.sceneView!!.animate()!!.alpha(clockAlpha()).setDuration(250).start()
            }
            switcher!!.animate()!!.alpha(1f).setDuration(250).start()
            weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(250).start()
            buildGrid()
            shelfEntry = null
            val i = indexOfKey(FOLDER_KEY)
            focusIndex(if (i >= 0) i else 0)
            syncClassicTopShelfForIndex(focusedIndex)
        })
    }

    /** Quick zoom-through between home and folder, so it reads as "opening" the folder. */
    fun animateGridSwap(swap: Runnable?) {
        scroll!!
            .animate()!!
            .alpha(0f)
            .scaleX(0.94f)
            .scaleY(0.94f)
            .setDuration(140)
            .setInterpolator(EASE)
            .withEndAction({
                swap!!.run()
                scroll!!.setScaleX(1.04f)
                scroll!!.setScaleY(1.04f)
                scroll!!
                    .animate()!!
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(260)
                    .setInterpolator(EASE)
                    .withEndAction(null)
                    .start()
            })
            .start()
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

    // ---------------------------------------------------------------- apps

    fun loadApps() {
        all.clear()
        apps.clear()
        otherApps.clear()
        hiddenApps.clear()
        val scenesLook = Scenes.isScenesLook(this)
        val pm = getPackageManager()
        val pkgs = HashSet<String?>()
        addResolved(pm!!, Intent.CATEGORY_LEANBACK_LAUNCHER, pkgs, true, scenesLook)
        addResolved(pm, Intent.CATEGORY_LAUNCHER, pkgs, false, scenesLook)
        if (!pkgs.contains(TV_SETTINGS)) addSettingsEntry(pm)
        if (com.techgenius.tvoslauncher.present.Presenter.enabled(this)) addPresentEntry()
        inputs = Inputs.list(this)
        if (
            Inputs.showCard(this) &&
                (!inputs.isEmpty() ||
                    ControlPanelOverlay.hasCustomAction(this, ControlPanelOverlay.ACTION_INPUTS))
        ) {
            addInputsEntry()
        }
        for (e in all.values) {
            if (CustomMedia.hasCustomAppIcon(this, e!!.key, e.pkg)) {
                val cIcon = CustomMedia.getCustomAppIcon(this, e.key, e.pkg)
                if (cIcon != null && !cIcon.isRecycled()) {
                    e.icon = BitmapDrawable(getResources(), cIcon)
                    if (!scenesLook) {
                        e.banner =
                            BitmapDrawable(
                                getResources(),
                                CustomMedia.buildClassicBannerFromCustomIcon(cIcon, e.color),
                            )
                    }
                    continue
                }
            }
            if (!scenesLook && (e.banner == null || TVOS_CARD_PKGS.contains(e.pkg))) {
                e.banner = BitmapDrawable(getResources(), tvosCard(e))
            }
        }

        val hidden = prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())
        val other = prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())
        val pool = LinkedHashMap<String?, AppEntry?>()
        for (e in all.values) {
            if (hidden!!.contains(e!!.key) || (e.pkg != null && hidden.contains(e.pkg))) {
                hiddenApps.add(e)
            } else if (other!!.contains(e.key) || (e.pkg != null && other.contains(e.pkg))) {
                otherApps.add(e)
            } else {
                pool.put(e.key, e)
            }
        }
        Collections.sort<AppEntry?>(
            hiddenApps,
            { x, y -> x!!.label!!.compareTo(y!!.label!!, ignoreCase = true) },
        )
        Collections.sort<AppEntry?>(
            otherApps,
            { x, y -> x!!.label!!.compareTo(y!!.label!!, ignoreCase = true) },
        )

        for (key in
            prefs!!
                .getString(PREF_ORDER, "")!!
                .split((",").toRegex())
                .dropLastWhile({ it.isEmpty() })
                .toTypedArray()) {
            val e = pool.remove(key)
            if (e != null) apps.add(e)
        }
        val rest = ArrayList<AppEntry?>(pool.values)
        Collections.sort<AppEntry?>(
            rest,
            { x, y ->
                val px = priority(x!!)
                val py = priority(y!!)
                if (px != py) Integer.compare(px, py)
                else x.label!!.compareTo(y.label!!, ignoreCase = true)
            },
        )
        apps.addAll(rest)
        // Inputs starts as the first card in the dock until it is moved.
        if (
            !Arrays.asList<String?>(
                    *prefs!!
                        .getString(PREF_ORDER, "")!!
                        .split((",").toRegex())
                        .dropLastWhile({ it.isEmpty() })
                        .toTypedArray()
                )
                .contains(INPUTS_KEY)
        ) {
            for (i in apps.indices) {
                if (INPUTS_KEY == apps.get(i)!!.key) {
                    apps.add(0, apps.removeAt(i))
                    break
                }
            }
        }
    }

    /** Fallback Settings tile for TVs whose settings app has no launcher entry. */
    fun addSettingsEntry(pm: PackageManager) {
        val s = AppEntry()
        s.key = SETTINGS_KEY
        s.pkg = TV_SETTINGS
        s.defaultLabel = I18n.resourceString(this, R.string.text_settings)
        s.label = getCustomAppName(this, s.key, s.pkg, s.defaultLabel)
        s.system = true
        s.launch = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            s.banner = pm.getApplicationBanner(s.pkg!!)
            s.icon = pm.getApplicationIcon(s.pkg!!)
        } catch (e: PackageManager.NameNotFoundException) {
            s.icon = getDrawable(android.R.drawable.ic_menu_preferences)
        }

        s.color = -0xc5c5c4
        all.put(s.key, s)
    }

    fun priority(e: AppEntry): Int {
        if (INPUTS_KEY == e.key) return -1
        if (isSettings(e)) return 2000
        if (PRESENT_KEY == e.key) return 1999
        val i = DEFAULT_ORDER.indexOf(e.pkg)
        return if (i >= 0) i else 1000
    }

    fun isSettings(e: AppEntry): Boolean {
        return SETTINGS_KEY == e.key || TV_SETTINGS == e.pkg || PRESENT_KEY == e.key
    }

    /** Inputs card: a graphite tvOS-style card with the input glyph; OK opens the input picker. */
    fun addInputsEntry() {
        val e = AppEntry()
        e.key = INPUTS_KEY
        e.pkg = getPackageName()
        e.defaultLabel = I18n.resourceString(this, R.string.text_inputs)
        e.label = getCustomAppName(this, e.key, null, e.defaultLabel)
        e.system = true
        e.color = -0xb7b7b6
        val w = 360
        val h = 216
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.setShader(
            LinearGradient(0f, 0f, 0f, h.toFloat(), -0x91918d, -0xd3d3d2, Shader.TileMode.CLAMP)
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val g = Glyphs.get("input", (h * 0.5f).toInt(), Color.WHITE)
        c.drawBitmap(g!!, (w - g.getWidth()) / 2f, (h - g.getHeight()) / 2f, null)
        e.banner = BitmapDrawable(getResources(), b)
        e.icon = e.banner
        all.put(e.key, e)
    }

    /** Presentation tile (shown while Presentation mode is on): tvOS-style card. */
    fun addPresentEntry() {
        val e = AppEntry()
        e.key = PRESENT_KEY
        e.pkg = getPackageName()
        e.defaultLabel = I18n.resourceString(this, R.string.text_presentation)
        e.label = getCustomAppName(this, e.key, null, e.defaultLabel)
        e.system = true
        e.color = -0xbc8f01
        e.launch =
            Intent(this, com.techgenius.tvoslauncher.present.PresentationActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val b = com.techgenius.tvoslauncher.present.PresentIcon.banner(360, 216)
        e.banner = BitmapDrawable(getResources(), b)
        e.icon = e.banner
        all.put(e.key, e)
    }

    fun addResolved(
        pm: PackageManager,
        category: String?,
        pkgs: MutableSet<String?>?,
        leanback: Boolean,
        scenesLook: Boolean,
    ) {
        val q = Intent(Intent.ACTION_MAIN).addCategory(category)
        for (ri in pm.queryIntentActivities(q, 0)) {
            val ai = ri!!.activityInfo
            if (ai!!.packageName == getPackageName() || pkgs!!.contains(ai.packageName)) continue
            val e = AppEntry()
            val cn = ComponentName(ai.packageName, ai.name)
            e.pkg = ai.packageName
            e.key = cn.flattenToShortString()
            e.defaultLabel =
                if (TV_SETTINGS == e.pkg) I18n.resourceString(this, R.string.text_settings)
                else ri.loadLabel(pm).toString()
            e.label = getCustomAppName(this, e.key, e.pkg, e.defaultLabel)
            e.banner = if ((leanback && !scenesLook)) ai.loadBanner(pm) else null
            e.icon = ri.loadIcon(pm)
            e.color = tintFrom(e.icon)
            e.system = (ai.applicationInfo!!.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val launch =
                Intent(Intent.ACTION_MAIN)
                    .setComponent(cn)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                    )
            if (leanback) launch.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            e.launch = launch
            all.put(e.key, e)
            pkgs.add(e.pkg)
        }
    }

    fun reload(focusKey: String?) {
        loadApps()
        if (folderMode && otherApps.isEmpty()) folderMode = false
        if (!Scenes.isScenesLook(this)) {
            buildGrid()
        }
        if (sceneHome != null) sceneHome!!.rebuildDock()
        shelfEntry = null
        if (Scenes.isScenesLook(this) && sceneHome != null) {
            sceneHome!!.focusDock(
                Math.min(sceneHome!!.focusedDockIdx, Math.max(0, sceneHome!!.dockTiles.size - 1))
            )
        } else {
            val i = if (focusKey == null) -1 else indexOfKey(focusKey)
            focusIndex(if (i >= 0) i else Math.min(focusedIndex, Math.max(0, shown.size - 1)))
        }
    }

    fun saveOrder() {
        val sb = StringBuilder()
        for (e in apps) {
            if (sb.length > 0) sb.append(',')
            sb.append(e!!.key)
        }
        prefs!!.edit()!!.putString(PREF_ORDER, sb.toString())!!.apply()
    }

    fun setOtherApp(a: AppEntry?, toOther: Boolean) {
        if (a == null) return
        val other = HashSet<String?>(prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())!!)
        val hidden = HashSet<String?>(prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())!!)
        if (toOther) {
            other.add(a.key)
            hidden.remove(a.key)
            if (a.pkg != null) hidden.remove(a.pkg)
        } else {
            other.remove(a.key)
            if (a.pkg != null) other.remove(a.pkg)
            hidden.remove(a.key)
            if (a.pkg != null) hidden.remove(a.pkg)
        }
        prefs!!
            .edit()!!
            .putStringSet(PREF_OTHER, other)!!
            .putStringSet(PREF_HIDDEN, hidden)!!
            .apply()
        val i = focusedIndex
        loadApps()
        if (!toOther) {
            // Ensure restored app sits in the first dock row (top 10 non-settings apps)
            ensureInFirstDockRow(a.key)
        }
        if (folderMode && otherApps.isEmpty()) folderMode = false
        buildGrid()
        shelfEntry = null
        if (!Scenes.isScenesLook(this)) {
            focusIndex(Math.min(i, Math.max(0, shown.size - 1)))
        }
        toast(
            if (toOther)
                I18n.resourceString(this, R.string.message_app_moved_to_other_apps, a.label)
            else I18n.resourceString(this, R.string.message_app_back_home, a.label)
        )
    }

    fun ensureInFirstDockRow(key: String?) {
        if (key == null) return
        var curIdx = -1
        var dockPos = 0
        var tenthRealIdx = -1
        for (idx in apps.indices) {
            val e = apps.get(idx)
            if (SETTINGS_KEY == e!!.key || TV_SETTINGS == e.pkg) continue
            if (dockPos == 9) tenthRealIdx = idx
            if (key == e.key) {
                curIdx = idx
                if (dockPos < 10) return // Already on first dock row!
            }
            dockPos++
        }
        if (curIdx >= 0 && tenthRealIdx >= 0 && curIdx > tenthRealIdx) {
            val moved = apps.removeAt(curIdx)
            apps.add(tenthRealIdx, moved)
            saveOrder()
        }
    }

    fun setHidden(a: AppEntry?, hide: Boolean) {
        if (a == null) return
        val hidden = HashSet<String?>(prefs!!.getStringSet(PREF_HIDDEN, emptySet<String?>())!!)
        val other = HashSet<String?>(prefs!!.getStringSet(PREF_OTHER, emptySet<String?>())!!)
        if (hide) {
            hidden.add(a.key)
            other.remove(a.key)
            if (a.pkg != null) other.remove(a.pkg)
        } else {
            hidden.remove(a.key)
            if (a.pkg != null) hidden.remove(a.pkg)
            other.remove(a.key)
            if (a.pkg != null) other.remove(a.pkg)
        }
        prefs!!
            .edit()!!
            .putStringSet(PREF_HIDDEN, hidden)!!
            .putStringSet(PREF_OTHER, other)!!
            .apply()
        val i = focusedIndex
        loadApps()
        if (folderMode && otherApps.isEmpty()) folderMode = false
        buildGrid()
        shelfEntry = null
        if (!Scenes.isScenesLook(this)) {
            focusIndex(Math.min(i, Math.max(0, shown.size - 1)))
        }
        toast(
            if (hide) I18n.resourceString(this, R.string.message_app_hidden, a.label)
            else I18n.resourceString(this, R.string.message_app_back_home, a.label)
        )
    }

    fun registerPackageReceiver() {
        pkgReceiver =
            object : BroadcastReceiver() {
                public override fun onReceive(c: Context?, i: Intent?) {
                    handler.removeCallbacks(reloadRun)
                    handler.postDelayed(reloadRun, 600)
                }
            }
        val f = IntentFilter()
        f.addAction(Intent.ACTION_PACKAGE_ADDED)
        f.addAction(Intent.ACTION_PACKAGE_REMOVED)
        f.addAction(Intent.ACTION_PACKAGE_CHANGED)
        f.addAction(Intent.ACTION_PACKAGE_REPLACED)
        f.addDataScheme("package")
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(pkgReceiver, f)
        }
    }

    // ---------------------------------------------------------------- options

    fun promptRenameApp(a: AppEntry?, onDone: Runnable?) {
        if (a == null) return
        val `in` = android.widget.EditText(this)
        `in`.setSingleLine(true)
        `in`.setText(if (a.label != null) a.label else "")
        `in`.setSelection(`in`.getText()!!.length)
        val box = FrameLayout(this)
        val pad = dp(16f)
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(`in`)

        val fallback =
            if ((a.defaultLabel != null && !a.defaultLabel!!.isEmpty())) a.defaultLabel else a.label
        val b =
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(I18n.resourceString(this, R.string.text_rename_app))!!
                .setView(box)!!
                .setPositiveButton(
                    I18n.resourceString(this, R.string.text_save),
                    { d, w ->
                        var n: String? = `in`.getText()!!.toString().trim({ it <= ' ' })
                        if (n!!.length > 32) n = n.substring(0, 32)
                        if (n.isEmpty() || (fallback != null && n == fallback)) {
                            setCustomAppName(this, a.key, a.pkg, "")
                            a.label = fallback
                        } else {
                            setCustomAppName(this, a.key, a.pkg, n)
                            a.label = n
                        }
                        if (onDone != null) onDone.run()
                    },
                )!!
                .setNegativeButton(
                    I18n.resourceString(this, R.string.text_cancel),
                    { d, w -> if (onDone != null) onDone.run() },
                )!!
                .setOnCancelListener({ d -> if (onDone != null) onDone.run() })

        if (hasCustomAppName(this, a.key, a.pkg)) {
            b!!.setNeutralButton(
                I18n.resourceString(this, R.string.text_reset_a1f27d),
                { d, w ->
                    setCustomAppName(this, a.key, a.pkg, "")
                    if (fallback != null) a.label = fallback
                    if (onDone != null) onDone.run()
                },
            )
        }

        val dlg = b!!.show()
        Ui.setupDialogEditText(`in`, dlg)
        val btnIds =
            intArrayOf(
                android.content.DialogInterface.BUTTON_POSITIVE,
                android.content.DialogInterface.BUTTON_NEUTRAL,
                android.content.DialogInterface.BUTTON_NEGATIVE,
            )
        val hMargin = dp(6f)
        val vMargin = dp(5f)
        for (id in btnIds) {
            val btn = dlg!!.getButton(id)
            if (btn != null) {
                btn.setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
                val lp = btn.getLayoutParams()
                if (lp is ViewGroup.MarginLayoutParams) {
                    val mlp = lp as ViewGroup.MarginLayoutParams?
                    mlp!!.leftMargin = hMargin
                    mlp.rightMargin = hMargin
                    mlp.topMargin = vMargin
                    mlp.bottomMargin = vMargin
                    btn.setLayoutParams(mlp)
                }
            }
        }
        `in`.requestFocus()
    }

    fun promptChangeAppIcon(a: AppEntry?, onDone: Runnable?) {
        if (a == null) return
        val hasCustom = CustomMedia.hasCustomAppIcon(this, a.key, a.pkg)
        val resetLabel =
            if (hasCustom) I18n.resourceString(this, R.string.text_reset_to_default_icon) else null
        val onReset =
            if (hasCustom)
                Runnable {
                    CustomMedia.clearCustomAppIcon(this, a.key, a.pkg)
                    if (sceneHome != null) sceneHome!!.invalidateAppLogoCache(a)
                    toast(I18n.resourceString(this, R.string.text_app_icon_reset_to_default))
                    if (onDone != null) onDone.run()
                }
            else null

        CustomMedia.showImageFilePicker(
            this,
            I18n.resourceString(this, R.string.text_change_app_icon) + " — " + a.label,
            true,
            512,
            512,
            resetLabel,
            onReset,
            { bmp ->
                CustomMedia.showAppIconEditor(
                    this,
                    a.label,
                    bmp,
                    a.color,
                    { editedBmp ->
                        if (CustomMedia.setCustomAppIcon(this, a.key, a.pkg, editedBmp)) {
                            if (sceneHome != null) sceneHome!!.invalidateAppLogoCache(a)
                            toast(I18n.resourceString(this, R.string.text_app_icon_updated))
                            if (onDone != null) onDone.run()
                        }
                    },
                )
            },
        )
    }

    fun showOptions(index: Int) {
        val a = shown.get(index)
        val tile = tiles.get(index)
        val labels = ArrayList<String?>()
        val actions = ArrayList<Runnable?>()
        labels.add(I18n.resourceString(this, R.string.text_open_4f0000))
        actions.add({ launchAnimated(tile, a!!) })
        if (FOLDER_KEY != a!!.key) {
            labels.add(I18n.resourceString(this, R.string.text_rename_f9a6a6))
            actions.add({ promptRenameApp(a, { reload(a.key) }) })
            labels.add(I18n.resourceString(this, R.string.text_change_app_icon))
            actions.add({ promptChangeAppIcon(a, { reload(a.key) }) })
        }
        if (folderMode) {
            labels.add(I18n.resourceString(this, R.string.text_show_on_home_screen))
            actions.add({ setOtherApp(a, false) })
            if (!isSettings(a)) {
                labels.add(I18n.resourceString(this, R.string.text_hide))
                actions.add({ setHidden(a, true) })
            }
        } else {
            labels.add(I18n.resourceString(this, R.string.text_move))
            actions.add({ startMove(index) })
            if (!isSettings(a)) {
                labels.add(I18n.resourceString(this, R.string.text_move_to_other_apps))
                actions.add({ setOtherApp(a, true) })
                labels.add(I18n.resourceString(this, R.string.text_hide))
                actions.add({ setHidden(a, true) })
            }
        }
        val uninstLabel = I18n.resourceString(this, R.string.text_uninstall_3fd78c)
        if (!isSettings(a) && INPUTS_KEY != a.key) {
            labels.add(I18n.resourceString(this, R.string.text_app_info_c575c9))
            actions.add({
                startSafe(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + a.pkg!!),
                    )
                )
            })
            if (!a.system) {
                labels.add(uninstLabel)
                actions.add({
                    startSafe(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg!!)))
                })
            }
        }
        if (!folderMode) {
            labels.add(I18n.resourceString(this, R.string.text_reset_layout))
            actions.add({
                prefs!!.edit()!!.remove(PREF_ORDER)!!.apply()
                reload(a.key)
            })
        }
        showMenu(tile, a.label, labels, actions, labels.indexOf(uninstLabel))
    }

    // ---------------------------------------------------------------- Control Center

    /**
     * tvOS 26 Control Center (per Apple's reference): glass tiles under the status row \u2014 a
     * square Power tile, Wi-Fi and Do Not Disturb capsules, Audio and Sleep Timer capsules, and a
     * row of round shortcuts. Geometry in design units: 141-wide columns, 13 gaps.
     */
    fun showControlCenter() {
        ControlPanelOverlay.dismiss()
        dropPicker()
        stopSway(null)
        popoverReturn =
            if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.moonBtn else ccButton
        val layer = FrameLayout(this)
        layer.setClickable(true)
        layer.setFocusable(false)
        layer.setClipChildren(false)
        val blurryBg = ControlPanelOverlay.isBlurryBgMode(this)
        if (blurryBg) {
            addBlurredBackdrop(layer, -0x80000000)
        } else {
            val dim = View(this)
            dim.setBackgroundColor(0x38000000)
            layer.addView(dim, match())
        }

        val cells = ArrayList<View?>()
        val panel =
            ControlPanelOverlay.buildControlPanelView(
                this,
                screenW,
                screenH,
                unit,
                glassSource,
                cells,
                {
                    closeProfilePicker()
                    ControlPanelOverlay.openInputs(
                        this,
                        { showInputs(if (popoverReturn != null) popoverReturn else ccButton) },
                    )
                },
                {
                    dropPicker()
                    pickerLayer = null
                    popoverReturn = null
                    weatherOpen = false
                    controlCenterOpen = false
                    returningFromSettings = true
                    startActivity(
                        Intent(this, SettingsActivity::class.java)
                            .putExtra("page", SettingsActivity.BUTTON_MAPPER)
                    )
                },
                {
                    val ret = if (popoverReturn != null) popoverReturn else ccButton
                    dropPicker()
                    pickerLayer = null
                    popoverReturn = null
                    weatherOpen = false
                    controlCenterOpen = false
                    if (sceneHome != null) {
                        sceneHome!!.showGearSheet(ret)
                    } else {
                        returningFromSettings = true
                        startActivity(Intent(this, SettingsActivity::class.java))
                    }
                },
                {
                    closeProfilePicker()
                    showSearch(null)
                },
            )

        val plp = panel.getLayoutParams() as FrameLayout.LayoutParams?
        val centeredTop = Math.max(dp(16f), (screenH - Math.max(plp!!.height, dp(360f))) / 2)
        plp.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        plp.topMargin = 0
        plp.bottomMargin = 0
        plp.rightMargin = dockOuter
        layer.addView(panel, plp)

        val panelW = if (plp.width > 0) plp.width else dp(293f)
        val showNotifs =
            ControlPanelOverlay.isItemEnabled(this, ControlPanelOverlay.ITEM_NOTIFICATIONS_PANEL)
        val notifPanel: NotificationsPanel?
        if (showNotifs) {
            val notifW =
                Math.min(dp(390f), Math.max(dp(260f), screenW - panelW - dockOuter * 2 - dp(36f)))
            val notifMaxH = Math.max(dp(280f), screenH - centeredTop * 2)
            val rightCells = ArrayList<View?>(cells)
            notifPanel = NotificationsPanel(this, notifW, notifMaxH, blurryBg, rightCells, cells)
            val nlp =
                FrameLayout.LayoutParams(
                    notifW,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START,
                )
            nlp.topMargin = centeredTop
            nlp.leftMargin = dockOuter
            layer.addView(notifPanel.rootView, nlp)
            activeNotificationsPanel = notifPanel
            MediaWatchService.setNotificationsListener({
                if (pickerLayer === layer && activeNotificationsPanel == notifPanel) {
                    notifPanel.refresh(true)
                }
            })
        } else {
            notifPanel = null
            activeNotificationsPanel = null
        }

        root!!.addView(layer, match())
        pickerLayer = layer
        pickerCells = cells
        controlCenterOpen = true
        layer.setAlpha(0f)
        panel.setTranslationY((-dp(10f)).toFloat())
        if (notifPanel != null) notifPanel.rootView!!.setTranslationY((-dp(10f)).toFloat())
        layer
            .animate()!!
            .alpha(1f)
            .setDuration(200)
            .withEndAction({ if (blurryBg) hideUnderOverlay(layer) })
            .start()
        panel.animate()!!.translationY(0f).setDuration(260).setInterpolator(EASE).start()
        if (notifPanel != null) {
            notifPanel.rootView!!
                .animate()!!
                .translationY(0f)
                .setDuration(260)
                .setInterpolator(EASE)
                .start()
        }
        if (!cells.isEmpty()) cells.get(0)!!.requestFocus()
    }

    fun interface Status {
        fun get(): String?
    }

    /**
     * One Control Center tile: glass with glyph (+ title / live status). Square tiles stack the
     * glyph over the title; capsules put the glyph left of two lines; circles are glyph-only.
     * Focus: the glass lights up and the tile lifts.
     */
    fun ccTile(
        panel: FrameLayout?,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        glyph: String?,
        title: String?,
        status: Status?,
        square: Boolean,
        click: View.OnClickListener?,
    ): View? {
        val circle = title == null
        val radius = if (circle) h / 2f else if (square) dp(26f).toFloat() else h / 2f
        val glass =
            LiquidGlass(radius, 0x24FFFFFF, glassSource, screenW, screenH, unit)
                .adaptive()
                .darker(0x59)
        glass.lens = dp(7f).toFloat()
        val t = LinearLayout(this)
        t.setOrientation(if (square) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL)
        t.setGravity(Gravity.CENTER)
        t.setBackground(glass)
        t.setFocusable(true)
        t.setClickable(true)
        t.setPadding(if (circle) 0 else dp(16f), 0, if (circle) 0 else dp(14f), 0)
        val gs = if (square) dp(54f) else if (circle) dp(30f) else dp(28f)
        val gi = ImageView(this)
        gi.setImageBitmap(Glyphs.get(glyph, gs, if (glyph == "wifi") -0xf57b01 else Color.WHITE))
        t.addView(gi, LinearLayout.LayoutParams(gs, gs))
        var sub: TextView? = null
        val titleRef = arrayOf<TextView?>(null)
        if (!circle) {
            val texts = LinearLayout(this)
            texts.setOrientation(LinearLayout.VERTICAL)
            texts.setGravity(if (square) Gravity.CENTER_HORIZONTAL else Gravity.START)
            val tt = text(if (square) 13.5f else 13f, Ui.font(this, "medium"), 1f)
            titleRef[0] = tt
            tt!!.setText(title)
            tt.setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), -0x67000000)
            tt.setMaxLines(2)
            texts.addView(tt)
            if (status != null) {
                sub = text(11.5f, Ui.font(this, "regular"), 0.85f)
                sub!!.setShadowLayer(dp(4f).toFloat(), 0f, dp(1f).toFloat(), -0x67000000)
                sub.setText(status.get())
                sub.setSingleLine(true)
                sub.setEllipsize(TextUtils.TruncateAt.END)
                texts.addView(sub)
            }
            val tlp =
                LinearLayout.LayoutParams(
                    if (square) ViewGroup.LayoutParams.WRAP_CONTENT else 0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    if (square) 0f else 1f,
                )
            if (square) tlp.topMargin = dp(12f) else tlp.leftMargin = dp(10f)
            t.addView(texts, tlp)
        }
        val subRef = sub
        // Focused (tvOS): the tile turns solid white with a dark glyph and text.
        val white = GradientDrawable()
        white.setCornerRadius(radius)
        white.setColor(-0x8000001)
        val glyphColor = if (glyph == "wifi") -0xf57b01 else Color.WHITE
        t.setOnFocusChangeListener({ v, has ->
            t.setBackground(if (has) white else glass)
            gi.setImageBitmap(
                Glyphs.get(
                    glyph,
                    gs,
                    if (has) (if (glyph == "wifi") -0xf57b01 else -0xeeeeec) else glyphColor,
                )
            )
            val tt = titleRef[0]
            if (tt != null) {
                tt.setTextColor(if (has) -0xeeeeec else Color.WHITE)
                tt.setShadowLayer(
                    (if (has) 0 else dp(4f)).toFloat(),
                    0f,
                    (if (has) 0 else dp(1f)).toFloat(),
                    -0x67000000,
                )
            }
            if (subRef != null) {
                subRef.setTextColor(if (has) -0x4ceeeeec else Color.WHITE)
                subRef.setShadowLayer(
                    (if (has) 0 else dp(4f)).toFloat(),
                    0f,
                    (if (has) 0 else dp(1f)).toFloat(),
                    -0x67000000,
                )
            }
            if (
                memBarFill != null &&
                    memBarFill!!.getParent() != null &&
                    v === (memBarFill!!.getParent() as View).getParent()!!.getParent()
            ) {
                ((memBarFill!!.getParent() as View).getBackground() as GradientDrawable).setColor(
                    if (has) 0x33111114 else 0x40FFFFFF
                )
                (memBarFill!!.getBackground() as GradientDrawable).setColor(
                    if (has) -0xeeeeec else (if (memoryUsed() > 0.85f) -0x60f6 else Color.WHITE)
                )
            }
            v!!
                .animate()!!
                .scaleX(if (has) 1.06f else 1f)
                .scaleY(if (has) 1.06f else 1f)
                .setDuration(200)
                .setInterpolator(LIFT)
                .start()
        })
        t.setOnClickListener({ v ->
            click!!.onClick(v)
            if (subRef != null && status != null) subRef.setText(status.get())
        })
        val lp = FrameLayout.LayoutParams(w, h)
        lp.leftMargin = x
        lp.topMargin = y
        panel!!.addView(t, lp)
        return t
    }

    // ---------------------------------------------------------------- memory

    fun memoryUsed(): Float {
        val am = getSystemService(android.app.ActivityManager::class.java)
        val mi = android.app.ActivityManager.MemoryInfo()
        am!!.getMemoryInfo(mi)
        return if (mi.totalMem > 0) 1f - mi.availMem / mi.totalMem.toFloat() else 0f
    }

    fun memoryState(): String? {
        return Math.round(memoryUsed() * 100).toString() +
            I18n.resourceString(this, R.string.text_used_clean)
    }

    /** A thin usage bar under the Memory tile's text. */
    fun addMemoryBar(tile: View?) {
        if (!(tile is LinearLayout) || (tile as LinearLayout).getChildCount() < 2) return
        val texts = (tile as LinearLayout).getChildAt(1)
        if (!(texts is LinearLayout)) return
        val track = FrameLayout(this)
        val tb = GradientDrawable()
        tb.setCornerRadius(dp(2f).toFloat())
        tb.setColor(0x40FFFFFF)
        track.setBackground(tb)
        memBarFill = View(this)
        val fb = GradientDrawable()
        fb.setCornerRadius(dp(2f).toFloat())
        fb.setColor(Color.WHITE)
        memBarFill!!.setBackground(fb)
        track.addView(memBarFill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        val lp = LinearLayout.LayoutParams(dp(78f), dp(4f))
        lp.topMargin = dp(4f)
        (texts as LinearLayout).addView(track, lp)
        track.post(Runnable({ this.updateMemoryBar() }))
    }

    fun updateMemoryBar() {
        if (memBarFill == null || memBarFill!!.getParent() == null) return
        val track = memBarFill!!.getParent() as View?
        val used = memoryUsed()
        val lp = memBarFill!!.getLayoutParams()
        lp!!.width = Math.round(track!!.getWidth() * used)
        memBarFill!!.setLayoutParams(lp)
        (memBarFill!!.getBackground() as GradientDrawable).setColor(
            if (used > 0.85f) -0x60f6 else Color.WHITE
        )
    }

    /** Apps opened from Home recently, newest first (Android hides other apps' processes). */
    fun noteLaunched(pkg: String?) {
        if (pkg == null || pkg == getPackageName()) return
        RecentAppsOverlay.recordAppUsed(this, pkg)
        val l =
            getSharedPreferences("clean", MODE_PRIVATE)
                .getString("recent", "")
                .orEmpty()
                .split(",")
                .toMutableList()
        l.remove(pkg)
        l.remove("")
        l.add(0, pkg)
        while (l.size > 12) l.removeAt(l.size - 1)
        getSharedPreferences("clean", MODE_PRIVATE)
            .edit()
            .putString("recent", android.text.TextUtils.join(",", l))
            .apply()
    }

    fun recentApps(): List<String?>? {
        val l = ArrayList<String?>()
        for (p in
            getSharedPreferences("clean", MODE_PRIVATE).getString("recent", "")!!.split(",")) {
            if (!p.isEmpty() && Suggestions.installed(this, p)) l.add(p)
        }
        return l
    }

    /**
     * Clean: close the apps you've opened since the last clean. With tvOS Launcher's accessibility
     * switch on, it presses Force stop on each app's info page (what you'd do by hand); otherwise
     * Android is asked to drop their background processes. The memory freed is measured.
     */
    fun cleanMemory() {
        val am = getSystemService(android.app.ActivityManager::class.java)
        val apps = recentApps()
        if (apps!!.isEmpty()) {
            toast(I18n.resourceString(this, R.string.text_no_apps_to_close))
            return
        }
        val before = availMem(am!!)
        for (pkg in apps) {
            try {
                am.killBackgroundProcesses(pkg)
            } catch (ignored: Exception) {
                // not allowed for this one
            }
        }
        val done = Runnable {
            RecentAppsOverlay.markPackagesCleaned(this, apps, null)
            val freed = Math.max(0, availMem(am) - before) / (1024 * 1024)
            updateMemoryBar()
            HomeDashboard.notifyMemoryCleaned()
            toast(
                I18n.resourceQuantityString(
                    this,
                    if (freed > 0) R.plurals.message_closed_apps_freed
                    else R.plurals.message_closed_apps,
                    apps.size,
                    apps.size,
                    freed,
                )
            )
        }
        if (PowerService.instance != null) {
            closeProfilePicker()
            PowerService.forceStop(this, apps, { handler.postDelayed(done, 600) })
        } else {
            handler.postDelayed(done, 800)
        }
    }

    fun availMem(am: android.app.ActivityManager): Long {
        val mi = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    fun wifiName(): String? {
        try {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            val nc = cm!!.getNetworkCapabilities(cm.getActiveNetwork())
            if (nc == null) return I18n.resourceString(this, R.string.text_not_connected_85d0dd)
            if (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET))
                return "Ethernet"
            if (!nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI))
                return I18n.resourceString(this, R.string.text_connected)
            val wm =
                getApplicationContext().getSystemService(android.net.wifi.WifiManager::class.java)
            val ssid = wm!!.getConnectionInfo()!!.getSSID()
            if (ssid == null || ssid.contains("unknown ssid"))
                return I18n.resourceString(this, R.string.text_connected)
            return ssid.replace("\"", "")
        } catch (e: Exception) {
            return I18n.resourceString(this, R.string.text_connected)
        }
    }

    fun dndState(): String? {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        return if (
            nm!!.getCurrentInterruptionFilter() >
                android.app.NotificationManager.INTERRUPTION_FILTER_ALL
        )
            I18n.resourceString(this, R.string.status_on)
        else I18n.resourceString(this, R.string.status_off)
    }

    fun toggleDnd() {
        val svc = MediaWatchService.instance
        if (svc == null) {
            Perms.requestListener(this)
            return
        }
        val nm = getSystemService(android.app.NotificationManager::class.java)
        val on =
            nm!!.getCurrentInterruptionFilter() >
                android.app.NotificationManager.INTERRUPTION_FILTER_ALL
        svc.requestInterruptionFilter(
            if (on) NotificationListenerService.INTERRUPTION_FILTER_ALL
            else NotificationListenerService.INTERRUPTION_FILTER_PRIORITY
        )
    }

    fun audioOutput(): String? {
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

    fun timerState(): String? {
        val left = SleepReceiver.timerLeft(this)
        return if (left > 0) left.toString() + I18n.resourceString(this, R.string.text_min_left)
        else I18n.resourceString(this, R.string.status_off)
    }

    /** Off \u2192 15 \u2192 30 \u2192 60 \u2192 90 \u2192 Off. */
    fun cycleSleepTimer() {
        val left = SleepReceiver.timerLeft(this)
        val steps = intArrayOf(15, 30, 60, 90)
        var next = steps[0]
        if (left > 0) {
            next = 0
            for (st in steps) if (st > left + 1) {
                next = st
                break
            }
        }
        SleepReceiver.setTimer(this, next)
        if (sceneHome != null) sceneHome!!.refreshMoonBtn()
    }

    // ---------------------------------------------------------------- inputs

    /** Input picker under the status row: Control Center capsules, two columns. */
    fun showInputs(from: View?) {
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

    // ---------------------------------------------------------------- internet status

    /** Follows the default network; Android marks it "validated" once the internet is reachable. */
    fun watchNetwork() {
        updateNet()
        if (netCallback != null) return
        netCallback =
            object : android.net.ConnectivityManager.NetworkCallback() {
                public override fun onAvailable(n: android.net.Network) {
                    handler.post(Runnable({ this@MainActivity.updateNet() }))
                }

                public override fun onLost(n: android.net.Network) {
                    handler.post(Runnable({ this@MainActivity.updateNet() }))
                }

                public override fun onCapabilitiesChanged(
                    n: android.net.Network,
                    nc: android.net.NetworkCapabilities,
                ) {
                    handler.post(Runnable({ this@MainActivity.updateNet() }))
                }
            }
        try {
            val cm = getSystemService(android.net.ConnectivityManager::class.java)
            if (cm != null) {
                if (android.os.Build.VERSION.SDK_INT >= 24) {
                    cm.registerDefaultNetworkCallback(netCallback!!)
                } else {
                    cm.registerNetworkCallback(
                        android.net.NetworkRequest.Builder().build(),
                        netCallback!!,
                    )
                }
            }
        } catch (e: Exception) {
            netCallback = null
        }
    }

    fun updateNet() {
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

    /**
     * Apple-style network symbol, white only: Wi-Fi as a dot-wedge and two bands lit by signal
     * strength (unlit at 30%), or Ethernet; "!" beside it without internet (wifi.exclamationmark)
     * and a slash through dimmed bands with no network (wifi.slash).
     */
    fun netGlyph(state: Int, eth: Boolean, bars: Int, s: Int): Bitmap? {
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
     * SF-style Wi-Fi: a wedge and two equal bands fanning 90 degrees from a point near the bottom.
     */
    fun drawWifi(c: Canvas?, s: Float, lit: Int, on: Int, off: Int) {
        val cx = s * 0.5f
        val cy = s * 0.88f
        val rw = s * 0.24f
        val t = s * 0.15f
        val gap = s * 0.075f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setStrokeJoin(Paint.Join.ROUND)
        p.setStrokeWidth(s * 0.05f)
        p.setStyle(Paint.Style.FILL_AND_STROKE)
        val r = RectF()
        for (i in 0..2) {
            val path = android.graphics.Path()
            if (i == 0) {
                path.moveTo(cx, cy)
                r.set(cx - rw, cy - rw, cx + rw, cy + rw)
                path.arcTo(r, -135f, 90f)
            } else {
                val inner = rw + gap + (i - 1) * (t + gap)
                val outer = inner + t
                r.set(cx - outer, cy - outer, cx + outer, cy + outer)
                path.arcTo(r, -135f, 90f, true)
                r.set(cx - inner, cy - inner, cx + inner, cy + inner)
                path.arcTo(r, -45f, -90f)
            }
            path.close()
            // Unlit bands: drawn opaque on a faded layer so fill and rounded edge don't overlap.
            val dim = i >= lit
            if (dim)
                c!!.saveLayerAlpha(
                    0f,
                    0f,
                    c.getWidth().toFloat(),
                    c.getHeight().toFloat(),
                    Color.alpha(off),
                )
            p.setColor(if (dim) (off or -0x1000000) else on)
            c!!.drawPath(path, p)
            if (dim) c.restore()
        }
    }

    /** Ethernet: three solid nodes joined by lines, drawn bolder to match the Wi-Fi weight. */
    fun drawEthernet(c: Canvas, s: Float, col: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.setColor(col)
        p.setStrokeWidth(s * 0.09f)
        p.setStrokeCap(Paint.Cap.ROUND)
        val m = s * 0.5f
        c.drawLine(m, s * 0.36f, m, s * 0.52f, p)
        c.drawLine(s * 0.24f, s * 0.52f, s * 0.76f, s * 0.52f, p)
        c.drawLine(s * 0.24f, s * 0.52f, s * 0.24f, s * 0.64f, p)
        c.drawLine(s * 0.76f, s * 0.52f, s * 0.76f, s * 0.64f, p)
        val r = RectF(m - s * 0.15f, s * 0.08f, m + s * 0.15f, s * 0.36f)
        c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
        r.set(s * 0.09f, s * 0.62f, s * 0.39f, s * 0.9f)
        c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
        r.set(s * 0.61f, s * 0.62f, s * 0.91f, s * 0.9f)
        c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
    }

    /**
     * Refresh button: fetch fresh recommendations and news, reload Continue Watching and weather.
     */
    fun refreshAll() {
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

    fun openAllAppsFromShortcut() {
        AllAppsOverlay.showInActivity(this)
    }

    fun enterLockScreen(fromExternal: Boolean) {
        lockScreenActive = true
        lockScreenFromExternal = fromExternal
        if (sceneHome != null) {
            sceneHome!!.sceneView!!.isLockScreenMode = true
        }
        enterAmbientShowcase()
    }

    /**
     * Built-in Ambient Mode fallback when the TV has no external Ambient Mode app installed: hides
     * the dock and Control Panel icon so the background scene, giant glass clock, date, weather,
     * and greeting are showcased full-screen. Any key press restores the UI.
     */
    fun enterAmbientShowcase() {
        ControlPanelOverlay.dismiss()
        closeProfilePicker()
        closeMenu()
        if (sceneHome != null && sceneHome!!.isSheetOpen) sceneHome!!.closeSheet()
        if (idle) exitIdle()
        handler.removeCallbacks(idleRunnable)
        handler.removeCallbacks(lockIdleRunnable)
        ambientShowcase = true
        ambientEnterTime = android.os.SystemClock.uptimeMillis()
        ambientDownKeys.clear()
        if (root != null) root!!.setKeepScreenOn(true)

        if (sceneHome != null) {
            sceneHome!!.sceneView!!.setVisibility(View.VISIBLE)
            sceneHome!!.sceneView!!.syncSettings()
            sceneHome!!.sceneView!!.start()
            updateWeather()
            sceneHome!!.overlay!!.animate()!!.cancel()
            sceneHome!!
                .overlay!!
                .animate()!!
                .alpha(0f)
                .setDuration(320)
                .setInterpolator(EASE)
                .withEndAction({
                    if (ambientShowcase && sceneHome != null) {
                        sceneHome!!.overlay!!.setVisibility(View.INVISIBLE)
                    }
                })
                .start()
        }
        if (!Scenes.isScenesLook(this)) {
            scroll!!.setVisibility(View.GONE)
            clockBox!!.setVisibility(View.GONE)
            if (weatherCard != null) weatherCard!!.setVisibility(View.GONE)
            if (switcher != null) switcher!!.setVisibility(View.GONE)
            heroInfo!!.setVisibility(View.GONE)
            heroDots!!.setVisibility(View.GONE)
            heroFront!!.setVisibility(View.GONE)
            heroBack!!.setVisibility(View.GONE)
        }
    }

    fun exitAmbientShowcase() {
        if (!ambientShowcase) return
        ambientShowcase = false
        val wasLock = lockScreenActive
        val wasExternal = lockScreenFromExternal
        lockScreenActive = false
        lockScreenFromExternal = false
        if (sceneHome != null && wasLock) {
            sceneHome!!.sceneView!!.isLockScreenMode = false
        }
        if (root != null) root!!.setKeepScreenOn(false)
        if (Scenes.isScenesLook(this)) {
            if (sceneHome != null) {
                sceneHome!!.overlay!!.animate()!!.cancel()
                sceneHome!!.overlay!!.setVisibility(View.VISIBLE)
                sceneHome!!.overlay!!.setAlpha(0f)
                sceneHome!!
                    .overlay!!
                    .animate()!!
                    .alpha(1f)
                    .setDuration(260)
                    .setInterpolator(EASE)
                    .start()
                sceneHome!!.focusDock(sceneHome!!.focusedDockIdx)
            }
        } else {
            if (sceneHome != null) {
                sceneHome!!.overlay!!.animate()!!.cancel()
                sceneHome!!.overlay!!.setAlpha(1f)
            }
            applyLookMode()
        }
        resetIdle()
        if (wasLock && wasExternal) {
            moveTaskToBack(true)
        }
    }

    /** Seconds without input before the dock slides away (Settings -> Home); 0 = never. */
    fun idleSeconds(): Int {
        var sec = Profiles.homePrefs(this)!!.getInt("idle_sec", 20)
        // tvOS Launcher carousel chosen as the screensaver: it always takes over when idle.
        if (
            sec == 0 && !getSharedPreferences("screensaver", MODE_PRIVATE).getBoolean("allow", true)
        )
            sec = 20
        return sec
    }

    fun resetIdle() {
        handler.removeCallbacks(idleRunnable)
        handler.removeCallbacks(lockIdleRunnable)
        val sec = idleSeconds()
        if (sec > 0 && resumed) handler.postDelayed(idleRunnable, sec * 1000L)
        val lockMin = Scenes.getLockIdleMinutes(this)
        if (lockMin > 0 && resumed && !ambientShowcase) {
            handler.postDelayed(lockIdleRunnable, lockMin * 60_000L)
        }
    }

    /**
     * No input for a while: the dock and grid slide down off screen, the weather card and tab bar
     * fade, and the carousel keeps playing full screen with its title and summary at the bottom.
     */
    fun enterIdle() {
        if (
            (idle ||
                !resumed ||
                !heroShown ||
                heroItems.isEmpty() ||
                continueMode() ||
                folderMode ||
                launchOverlay != null ||
                pickerLayer != null ||
                menuLayer != null ||
                moveIndex >= 0)
        ) {
            resetIdle()
            return
        }
        idle = true
        idleScrollY = scroll!!.getTranslationY()
        idleInfoY = heroInfo!!.getTranslationY()
        idleDotsY = heroDots!!.getTranslationY()
        idleOverviewShown = heroOverview!!.getVisibility() == View.VISIBLE
        scroll!!.animate()!!.cancel()
        scroll!!
            .animate()!!
            .withLayer()
            .translationY(screenH.toFloat())
            .alpha(0f)
            .setDuration(900)
            .setInterpolator(EASE)
            .setUpdateListener(null)
            .start()
        heroInfo!!
            .animate()!!
            .withLayer()
            .translationY(0f)
            .setDuration(900)
            .setInterpolator(EASE)
            .start()
        heroDots!!
            .animate()!!
            .withLayer()
            .translationY(dp(4f).toFloat())
            .setDuration(900)
            .setInterpolator(EASE)
            .start()
        weatherCard!!.animate()!!.alpha(0f).setDuration(500).start()
        switcher!!.animate()!!.alpha(0f).setDuration(500).start()
        heroButton!!.animate()!!.alpha(0f).setDuration(300).start()
        heroOverview!!.animate()!!.cancel()
        heroOverview!!.setVisibility(
            if (heroOverview!!.getText()!!.length > 0) View.VISIBLE else View.GONE
        )
        heroOverview!!.animate()!!.alpha(0.85f).setDuration(600).start()
        handler.removeCallbacks(heroAdvance)
        scheduleAdvance()
    }

    fun exitIdle() {
        if (!idle) return
        idle = false
        scroll!!.animate()!!.cancel()
        scroll!!
            .animate()!!
            .withLayer()
            .translationY(idleScrollY)
            .alpha(1f)
            .setDuration(450)
            .setInterpolator(EASE)
            .setUpdateListener(null)
            .withEndAction(Runnable({ this.invalidateGlass() }))
            .start()
        heroInfo!!
            .animate()!!
            .withLayer()
            .translationY(idleInfoY)
            .setDuration(450)
            .setInterpolator(EASE)
            .start()
        heroDots!!
            .animate()!!
            .withLayer()
            .translationY(idleDotsY)
            .setDuration(450)
            .setInterpolator(EASE)
            .start()
        weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(350).start()
        switcher!!.animate()!!.alpha(if (folderMode) 0f else clockAlpha()).setDuration(350).start()
        if (shelfView!!.isFocused()) {
            heroButton!!.animate()!!.alpha(1f).setDuration(300).start()
            handler.removeCallbacks(heroAdvance) // browsing by hand: no auto-advance
        }
        if (!idleOverviewShown && !heroIsNews()) {
            heroOverview!!
                .animate()!!
                .alpha(0f)
                .setDuration(200)
                .withEndAction({ heroOverview!!.setVisibility(View.GONE) })
                .start()
        }
        resetIdle()
    }

    fun weatherShown(): Boolean {
        return weatherCard != null &&
            weatherCard!!.getVisibility() == View.VISIBLE &&
            weatherAlpha() > 0.5f
    }

    fun showSettingsSheet() {
        if (sceneHome != null) {
            sceneHome!!.showGearSheet(ccButton)
        } else {
            returningFromSettings = true
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    fun syncCaffeineWindowFlag() {
        if (getWindow() == null) return
        if (PowerService.isCaffeineEnabled(this)) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun weatherAlpha(): Float {
        return if (folderMode || weatherOpen) 0f else clockAlpha()
    }

    /** Shows the cached forecast (hidden when weather is off or nothing has loaded yet). */
    fun updateWeather() {
        if (weatherCard == null) return
        val d = if (Weather.enabled(this)) Weather.cached(this) else null
        if (sceneHome != null) {
            sceneHome!!.refreshWeatherBtn()
            if (d != null) {
                sceneHome!!
                    .sceneView!!
                    .setWeather(
                        d.temp.toString() + "\u00b0",
                        Weather.describe(this, d.code, d.day),
                        d.code,
                    )
            } else {
                sceneHome!!.sceneView!!.setWeather(null, null, -1)
            }
        }
        val bigClock = !Scenes.isScenesLook(this) && Scenes.isClassicBigClockEnabled(this)
        if (classicWeatherButton != null) {
            val showShortcut =
                bigClock && SceneHome.isWeatherShortcutEnabled(this) && Weather.enabled(this)
            classicWeatherButton!!.setVisibility(if (showShortcut) View.VISIBLE else View.GONE)
        }
        val show =
            (d != null &&
                !Scenes.isScenesLook(this) &&
                !bigClock &&
                SceneHome.isWeatherShortcutEnabled(this))
        if (!show && weatherCard!!.isFocused()) focusTop()
        weatherCard!!.setVisibility(if (show) View.VISIBLE else View.GONE)
        weatherCard!!.setData(d)
        if (show && !weatherCard!!.isFocused() && launchOverlay == null)
            weatherCard!!.setAlpha(weatherAlpha())
    }

    /**
     * The full forecast: a glass panel opening from the weather card in the top-left corner (or
     * top-right weather shortcut in Night Scenes / Classic Big Clock).
     */
    fun showWeather() {
        val d = Weather.cached(this)
        if (d == null) {
            if (Weather.enabled(this)) {
                Weather.refresh(
                    this,
                    true,
                    {
                        updateWeather()
                        if (Weather.cached(this) != null) {
                            showWeather()
                        }
                    },
                )
            }
            return
        }
        dropPicker()
        stopSway(null)
        var rightSide = false
        if (
            (Scenes.isScenesLook(this) &&
                sceneHome != null &&
                sceneHome!!.weatherBtn != null &&
                sceneHome!!.weatherBtn!!.getVisibility() == View.VISIBLE)
        ) {
            popoverReturn = sceneHome!!.weatherBtn
            rightSide = true
        } else if (
            (!Scenes.isScenesLook(this) &&
                classicWeatherButton != null &&
                classicWeatherButton!!.getVisibility() == View.VISIBLE)
        ) {
            popoverReturn = classicWeatherButton
            rightSide = true
        } else {
            popoverReturn = weatherCard
        }
        val layer = FrameLayout(this)
        layer.setClickable(true)
        layer.setFocusable(false)
        layer.setClipChildren(false)
        val shade = View(this)
        shade.setBackground(
            GradientDrawable(
                if (rightSide) GradientDrawable.Orientation.RIGHT_LEFT
                else GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(-0x5a000000, 0x4D000000, 0x00000000),
            )
        )
        layer.addView(
            shade,
            FrameLayout.LayoutParams(
                screenW * 3 / 5,
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (rightSide) Gravity.END else Gravity.START,
            ),
        )

        val panel = WeatherView(this, true, unit)
        val glass =
            LiquidGlass(dp(26f).toFloat(), 0x33000000, glassSource, screenW, screenH, unit)
                .adaptive()
        glass.lens = dp(7f).toFloat()
        panel.setBackground(glass)
        panel.setFocusable(true)
        panel.setData(d)
        val plp =
            FrameLayout.LayoutParams(
                dp(WeatherView.FULL_W),
                dp(WeatherView.FULL_H),
                Gravity.TOP or (if (rightSide) Gravity.END else Gravity.START),
            )
        plp.topMargin = dp(24f)
        if (rightSide) plp.rightMargin = dockOuter else plp.leftMargin = dockOuter
        layer.addView(panel, plp)

        root!!.addView(layer, match())
        pickerLayer = layer
        pickerCells = ArrayList<View?>()
        pickerCells.add(panel)
        weatherOpen = true
        weatherCard!!.animate()!!.alpha(0f).setDuration(150).start()
        layer.setAlpha(0f)
        panel.setTranslationY((-dp(10f)).toFloat())
        layer.animate()!!.alpha(1f).setDuration(200).start()
        panel.animate()!!.translationY(0f).setDuration(260).setInterpolator(EASE).start()
        panel.requestFocus()
        Weather.refresh(
            this,
            false,
            {
                val nd = Weather.cached(this)
                if (nd != null && panel.isAttachedToWindow()) panel.setData(nd)
                updateWeather()
            },
        )
    }

    /**
     * The whole Home Screen (artwork, dock, cards, status row) blurred and dimmed behind an
     * overlay: a quarter-size snapshot taken once when the overlay opens, then blurred off the GPU
     * path.
     */
    fun addBlurredBackdrop(layer: FrameLayout?, dim: Int) {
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

    fun enforceBootProfilePinIfNeeded() {
        if (!resumed || isFinishing() || isDestroyed()) return
        if (!SetupActivity.done(this)) return
        if (!PinLock.needsBootUnlock(this)) {
            bootLockActive = false
            return
        }
        if (PinLock.isShowing || bootLockActive) return
        val cur = Profiles.current(this)
        if (cur == null || !PinLock.hasProfilePin(this, cur.id)) return
        val multi = Profiles.list(this).size > 1
        val name = I18n.profileName(this, cur.name)
        val title = I18n.resourceString(this, R.string.profile_unlock_title, name)
        val sub = I18n.resourceString(this, R.string.pin_enter_to_switch_profile)
        PinLock.promptVerifyPin(
            this,
            title,
            sub,
            multi,
            { pin -> PinLock.verifyProfilePin(this, cur.id, pin) },
            {
                bootLockActive = false
                PinLock.markBootUnlocked(this)
            },
            if (multi)
                Runnable {
                    bootLockActive = true
                    showProfilePicker(true)
                }
            else null,
        )
    }

    /**
     * Full-screen profile switcher (Apple TV "Who's Watching?"): the Home Screen blurred and dimmed
     * behind, a centred title and a centred row of large avatars with a green check on the current
     * one, plus Add User.
     */
    fun showProfilePicker(onWake: Boolean) {
        dropPicker()
        popoverReturn =
            if (onWake) null
            else
                (if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.whoBar
                else avatarView)
        stopSway(null)
        val layer = FrameLayout(this)
        layer.setClickable(true)
        layer.setFocusable(false)
        layer.setClipChildren(false)
        addBlurredBackdrop(layer, -0x4d000000)

        val col = LinearLayout(this)
        col.setOrientation(LinearLayout.VERTICAL)
        col.setGravity(Gravity.CENTER_HORIZONTAL)
        col.setClipChildren(false)
        col.setClipToPadding(false)
        val title = text(30f, Ui.font(this, "display"), 1f)
        title!!.setText(
            if (onWake) I18n.resourceString(this, R.string.text_who_s_watching)
            else I18n.resourceString(this, R.string.text_switch_profile)
        )
        title.setLetterSpacing(-0.02f)
        val tlp =
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        tlp.bottomMargin = dp(34f)
        col.addView(title, tlp)

        val row = LinearLayout(this)
        row.setOrientation(LinearLayout.HORIZONTAL)
        row.setGravity(Gravity.CENTER)
        row.setClipChildren(false)
        row.setClipToPadding(false)
        profileAvatarSize = dp(120f)
        val ps = Profiles.list(this)
        val cur = Profiles.current(this)!!.id
        val cells = ArrayList<View?>()
        for (p in ps) {
            val locked = PinLock.hasProfilePin(this, p!!.id)
            val label = (if (locked) "\uD83D\uDD12 " else "") + I18n.profileName(this, p.name)
            val cell =
                profileCell(Profiles.avatar(this, p, profileAvatarSize), label, false, p.id == cur)
            cell.setTag(p.id)
            val requirePin = bootLockActive
            cell.setOnClickListener({ v ->
                PinLock.guardProfileSwitch(
                    this,
                    p,
                    requirePin,
                    {
                        bootLockActive = false
                        PinLock.markBootUnlocked(this)
                        switchProfile(p.id!!)
                        popoverReturn = null
                        closeProfilePicker()
                    },
                )
            })
            // Long-press OK (like the Menu key): Change Emoji, Rename, Change Colour, Delete.
            cell.setOnLongClickListener({ v ->
                if (!bootLockActive) profileMenu(v)
                true
            })
            cells.add(cell)
        }
        if (Profiles.canAdd(this) && !bootLockActive) {
            val add =
                profileCell(null, I18n.resourceString(this, R.string.text_add_user), true, false)
            add.setOnClickListener({ v ->
                askName(
                    I18n.resourceString(this, R.string.text_new_profile),
                    "",
                    { name ->
                        if (Profiles.add(this, name) != null) {
                            refreshAvatar()
                            showProfilePicker(false)
                        }
                    },
                )
            })
            cells.add(add)
        }
        // Each cell is as wide as its circle grown on focus plus room for the name, so they never
        // overlap.
        for (c in cells) {
            val clp =
                LinearLayout.LayoutParams(
                    profileAvatarSize + dp(44f),
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            clp.rightMargin = dp(10f)
            clp.leftMargin = clp.rightMargin
            row.addView(c, clp)
        }
        profileAvatarSize = 0
        col.addView(row)
        pickerCells = cells
        layer.addView(
            col,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )

        root!!.addView(layer, match())
        pickerLayer = layer
        blockUnderPicker(layer)
        val oldFocus = getCurrentFocus()
        if (oldFocus != null && !isDescendantOf(oldFocus, layer)) oldFocus.clearFocus()
        layer.setAlpha(0f)
        col.setScaleX(0.96f)
        col.setScaleY(0.96f)
        layer
            .animate()!!
            .alpha(1f)
            .setDuration((if (onWake) 380 else 260).toLong())
            .withEndAction({ hideUnderOverlay(layer) })
            .start()
        col.animate()!!
            .scaleX(1f)
            .scaleY(1f)
            .setDuration((if (onWake) 420 else 300).toLong())
            .setInterpolator(EASE)
            .start()
        var focus: View? = if (cells.isEmpty()) null else cells.get(0)
        for (c in cells) if (cur == c!!.getTag()) focus = c
        if (focus != null) {
            focus.requestFocus()
            // Rebuilt from a dialog (Add User / Rename): take focus once the dialog has gone.
            val f = focus
            handler.postDelayed(
                {
                    if (pickerLayer === layer && !pickerCells.contains(getCurrentFocus()))
                        f.requestFocus()
                },
                350,
            )
        }
    }

    // ---------------------------------------------------------------- Search

    /** Opens search over the blurred Home Screen; q (adb hook, voice) starts with that text. */
    fun showSearch(q: String?) {
        dropPicker()
        closeMenu()
        stopSway(null)
        if (
            (Scenes.isScenesLook(this) &&
                sceneHome != null &&
                sceneHome!!.searchBtn != null &&
                sceneHome!!.searchBtn!!.getVisibility() == View.VISIBLE)
        ) {
            popoverReturn = sceneHome!!.searchBtn
        } else if (
            !Scenes.isScenesLook(this) &&
                searchButton != null &&
                searchButton!!.getVisibility() == View.VISIBLE
        ) {
            popoverReturn = searchButton
        } else {
            popoverReturn =
                if (Scenes.isScenesLook(this) && sceneHome != null) sceneHome!!.moonBtn
                else ccButton
        }
        search = SearchPanel(this)
        pickerLayer = search!!.layer
        pickerCells = ArrayList<View?>()
        root!!.addView(search!!.layer, match())
        search!!.firstKey()!!.requestFocus() // only possible once the layer is attached
        val opened = search
        search!!.layer!!.setAlpha(0f)
        // Once search covers the screen, the Home layers under it stop drawing (the backdrop is a
        // snapshot).
        search!!
            .layer!!
            .animate()!!
            .alpha(1f)
            .setDuration(200)
            .withEndAction({
                if (search != opened) return@withEndAction
                hiddenUnderSearch.clear()
                for (i in 0 until root!!.getChildCount()) {
                    val c = root!!.getChildAt(i)
                    if (
                        c !== opened!!.layer &&
                            c !== launchOverlay &&
                            c!!.getVisibility() == View.VISIBLE
                    ) {
                        c.setVisibility(View.INVISIBLE)
                        hiddenUnderSearch.add(c)
                    }
                }
            })
            .start()
        if (q != null && !q.isEmpty()) search!!.setQuery(q)
    }

    /**
     * The remote shortcut for Search: hold Back on Home. A short press must still behave exactly as
     * before, so Back is held back until it is released (or held long enough), then replayed.
     */
    fun holdBackSearch(ev: KeyEvent): Boolean {
        if (ev.getKeyCode() != KeyEvent.KEYCODE_BACK || replayingBack) return false
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            if (ev.getRepeatCount() == 0) {
                backDown = KeyEvent(ev)
                handler.removeCallbacks(backHold)
                handler.postDelayed(backHold, BACK_HOLD_MS)
            }
            return true
        }
        handler.removeCallbacks(backHold)
        val d = backDown
        backDown = null
        if (d == null) return true
        replayingBack = true
        try {
            dispatchKeyEvent(d)
            dispatchKeyEvent(ev)
        } finally {
            replayingBack = false
        }
        return true
    }

    /**
     * Keyboard shortcuts on Home (a USB/Bluetooth keyboard, not the remote): typing a letter or
     * digit opens Search with it typed; "/", Ctrl+F and Ctrl+K open it empty.
     */
    fun keyboardSearch(ev: KeyEvent): Boolean {
        if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0) return false
        val dev = ev.getDevice()
        if (
            dev == null ||
                dev.getKeyboardType() != android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC
        )
            return false
        val k = ev.getKeyCode()
        val shortcut =
            ((ev.isCtrlPressed() && (k == KeyEvent.KEYCODE_F || k == KeyEvent.KEYCODE_K)) ||
                (k == KeyEvent.KEYCODE_SLASH && !ev.isCtrlPressed() && !ev.isAltPressed()))
        val ch =
            if (ev.isCtrlPressed() || ev.isAltPressed() || ev.isMetaPressed()) 0
            else ev.getUnicodeChar()
        if (!shortcut && !Character.isLetterOrDigit(ch)) return false
        swallowUp = true // the key's release must not reach the search screen
        showSearch(if (shortcut) null else (ch.toChar()).toString().toLowerCase())
        return true
    }

    fun closeSearch() {
        if (search == null) return
        val l = search!!.layer
        releaseSearch()
        if (pickerLayer === l) {
            pickerLayer = null
            l!!
                .animate()!!
                .alpha(0f)
                .setDuration(200)
                .withEndAction({ root!!.removeView(l) })
                .start()
        }
        if (popoverReturn != null && popoverReturn!!.isAttachedToWindow())
            popoverReturn!!.requestFocus()
        else goTop()
        popoverReturn = null
    }

    fun hideUnderOverlay(activeLayer: FrameLayout?) {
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

    fun restoreUnderOverlay() {
        unblockUnderPicker()
        for (c in hiddenUnderSearch) {
            if (c != null) c.setVisibility(View.VISIBLE)
        }
        hiddenUnderSearch.clear()
    }

    fun blockUnderPicker(activeLayer: FrameLayout?) {
        unblockUnderPicker()
        if (activeLayer == null || root == null) return
        for (i in 0 until root!!.getChildCount()) {
            val c = root!!.getChildAt(i)
            if (c !== activeLayer && c !== launchOverlay && c is ViewGroup) {
                val vg = c as ViewGroup?
                if (vg!!.getDescendantFocusability() != ViewGroup.FOCUS_BLOCK_DESCENDANTS) {
                    vg.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
                    blockedUnderPicker.add(vg)
                }
            }
        }
    }

    fun unblockUnderPicker() {
        for (vg in blockedUnderPicker) {
            if (vg != null) vg.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS)
        }
        blockedUnderPicker.clear()
    }

    fun releaseSearch() {
        restoreUnderOverlay()
        if (search == null) return
        search!!.release()
        search = null
    }

    /** Removes whichever overlay is open (stopping search's work if it was search). */
    fun dropPicker() {
        detachNotificationsPanel()
        controlCenterOpen = false
        restoreUnderOverlay()
        pickerCells.clear()
        if (pickerLayer == null) return
        val old = pickerLayer
        pickerLayer = null
        if (search != null && old === search!!.layer) releaseSearch()
        root!!.removeView(old)
        releaseOverlayTreeResources(old)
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

    fun statusFocused(): Boolean {
        val f = getCurrentFocus()
        return f != null &&
            (f === ccButton ||
                f === avatarView ||
                f === refreshButton ||
                f === searchButton ||
                f === classicWeatherButton)
    }

    /** Directional focus inside a popover: nearest cell whose centre lies in that direction. */
    fun pickerMove(keyCode: Int): Boolean {
        val cur = getCurrentFocus()
        if (!pickerCells.contains(cur)) {
            if (!pickerCells.isEmpty()) pickerCells.get(0)!!.requestFocus()
            return true
        }
        val a = IntArray(2)
        cur!!.getLocationOnScreen(a)
        val ax = a[0] + cur.getWidth() * cur.getScaleX() / 2f
        val ay = a[1] + cur.getHeight() * cur.getScaleY() / 2f
        var best: View? = null
        var bestScore = java.lang.Float.MAX_VALUE
        for (v in pickerCells) {
            if (v === cur || !v!!.isAttachedToWindow() || !v.isShown()) continue
            if (
                ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) &&
                    !NotificationsPanel.isVisibleInScrollViewport(v))
            )
                continue
            val b = IntArray(2)
            v.getLocationOnScreen(b)
            val dx = b[0] + v.getWidth() * v.getScaleX() / 2f - ax
            val dy = b[1] + v.getHeight() * v.getScaleY() / 2f - ay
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
            if (main <= dp(4f)) continue
            val score = main + Math.abs(cross) * 2.2f
            if (score < bestScore) {
                bestScore = score
                best = v
            }
        }
        if (best == null && controlCenterOpen && keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            best = ControlPanelOverlay.findBottomRowClosest(pickerCells, cur, ax, dp(24f).toFloat())
        }
        if (controlCenterOpen) {
            best = ControlPanelOverlay.redirectMediaEntry(cur, best)
        }
        if (best != null) best.requestFocus()
        return true
    }

    /** Avatar (or glass +) with the name below; the current profile gets a green check. */
    fun profileCell(avatar: Bitmap?, name: String?, isAdd: Boolean, current: Boolean): View {
        return HomeTiles.profile(this, avatar, name!!, isAdd, current)
    }

    fun closeProfilePicker() {
        detachNotificationsPanel()
        restoreUnderOverlay()
        pickerCells.clear()
        if (pickerLayer == null) return
        val l = pickerLayer
        pickerLayer = null
        l!!
            .animate()!!
            .alpha(0f)
            .setDuration(220)
            .withEndAction({
                root!!.removeView(l)
                releaseOverlayTreeResources(l)
            })
            .start()
        weatherOpen = false
        controlCenterOpen = false
        weatherCard!!.animate()!!.alpha(weatherAlpha()).setDuration(220).start()
        if (popoverReturn != null && popoverReturn!!.isAttachedToWindow())
            popoverReturn!!.requestFocus()
        else goTop()
        popoverReturn = null
    }

    /** Menu on a profile: Rename, Change Colour, Delete. */
    fun profileMenu(cell: View?) {
        if (cell == null || !(cell.getTag() is String)) return
        val id = cell.getTag() as String?
        var p: Profiles.Profile? = null
        for (x in Profiles.list(this)) if (x!!.id == id) p = x
        if (p == null) return
        val prof = p
        val l = ArrayList<String?>()
        val act = ArrayList<Runnable?>()
        l.add(I18n.resourceString(this, R.string.text_rename_f9a6a6))
        act.add({
            askName(
                I18n.resourceString(this, R.string.text_rename_profile),
                prof.name,
                { name ->
                    prof.name = name
                    Profiles.update(this, prof)
                    refreshAvatar()
                    showProfilePicker(false)
                },
            )
        })
        l.add(I18n.resourceString(this, R.string.text_change_emoji))
        act.add({
            val free = Profiles.freeEmojis(this, prof.id)
            val items = arrayOfNulls<String?>(free.size)
            var cur = -1
            for (i in free.indices) {
                items[i] = free.get(i) + "   " + Profiles.emojiName(this, free.get(i))
                if (free.get(i) == prof.emoji) cur = i
            }
            GlassChoices(this, I18n.resourceString(this, R.string.text_emoji))
                .setSingleChoiceItems(
                    items,
                    cur,
                    { d, w ->
                        prof.emoji = free.get(w)
                        Profiles.update(this, prof)
                        refreshAvatar()
                        d!!.dismiss()
                        showProfilePicker(false)
                    },
                )
                .show()
        })
        l.add(I18n.resourceString(this, R.string.text_change_colour))
        act.add({
            GlassChoices(this, I18n.resourceString(this, R.string.text_colour))
                .setSingleChoiceItems(
                    Profiles.colorNames(this),
                    prof.color,
                    { d, w ->
                        prof.color = w
                        Profiles.update(this, prof)
                        refreshAvatar()
                        d!!.dismiss()
                        showProfilePicker(false)
                    },
                )
                .show()
        })
        if (!PinLock.hasProfilePin(this, prof.id)) {
            l.add(I18n.resourceString(this, R.string.profile_pin_set))
            act.add({
                PinLock.promptSetPin(
                    this,
                    I18n.resourceString(
                        this,
                        R.string.profile_pin_set_title,
                        I18n.profileName(this, prof.name),
                    ),
                    { pin ->
                        PinLock.setProfilePin(this, prof.id, pin)
                        toast(I18n.resourceString(this, R.string.profile_pin_saved))
                        showProfilePicker(false)
                    },
                )
            })
        } else {
            l.add(I18n.resourceString(this, R.string.profile_pin_change))
            act.add({
                PinLock.promptVerifyPin(
                    this,
                    I18n.profileName(this, prof.name),
                    I18n.resourceString(this, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                    {
                        PinLock.promptSetPin(
                            this,
                            I18n.resourceString(this, R.string.profile_pin_change),
                            { newPin ->
                                PinLock.setProfilePin(this, prof.id, newPin)
                                toast(I18n.resourceString(this, R.string.profile_pin_saved))
                                showProfilePicker(false)
                            },
                        )
                    },
                )
            })
            l.add(I18n.resourceString(this, R.string.profile_pin_remove))
            act.add({
                PinLock.promptVerifyPin(
                    this,
                    I18n.profileName(this, prof.name),
                    I18n.resourceString(this, R.string.pin_enter_current_sub),
                    { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                    {
                        PinLock.clearProfilePin(this, prof.id)
                        toast(I18n.resourceString(this, R.string.profile_pin_removed))
                        showProfilePicker(false)
                    },
                )
            })
        }
        var del = -1
        if (Profiles.list(this).size > 1) {
            del = l.size
            l.add(I18n.resourceString(this, R.string.text_delete))
            act.add({
                val showDeleteConfirm = Runnable {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle(
                            I18n.resourceString(this, R.string.message_delete_profile, prof.name)
                        )!!
                        .setMessage(
                            I18n.resourceString(
                                this,
                                R.string.text_its_layout_and_continue_watching_list_wi,
                            )
                        )!!
                        .setPositiveButton(
                            I18n.resourceString(this, R.string.text_delete),
                            { d, w ->
                                val wasCurrent = Profiles.current(this)!!.id == prof.id
                                Profiles.delete(this, prof.id)
                                if (wasCurrent) switchProfile(Profiles.current(this)!!.id!!)
                                else refreshAvatar()
                                showProfilePicker(false)
                            },
                        )!!
                        .setNegativeButton(I18n.resourceString(this, R.string.text_cancel), null)!!
                        .show()
                }
                if (PinLock.hasProfilePin(this, prof.id)) {
                    PinLock.promptVerifyPin(
                        this,
                        I18n.profileName(this, prof.name),
                        I18n.resourceString(this, R.string.pin_enter_current_sub),
                        { pin -> PinLock.verifyProfilePin(this, prof.id, pin) },
                        showDeleteConfirm,
                    )
                } else {
                    showDeleteConfirm.run()
                }
            })
        }
        showMenu(cell, I18n.profileName(this, prof.name), l, act, del)
    }

    fun interface NameResult {
        fun ok(name: String?)
    }

    fun askName(title: String?, current: String?, r: NameResult?) {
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

    fun refreshAvatar() {
        val multi = Profiles.list(this).size > 1
        if (avatarView != null) {
            avatarView!!.setImageBitmap(Profiles.avatar(this, Profiles.current(this)!!, avatarSize))
            avatarView!!.setVisibility(if (multi) View.VISIBLE else View.GONE)
        }
        if (sceneHome != null) sceneHome!!.refreshWhoBar()
    }

    /** Switch to a profile: its layout, background, top-shelf tab and Continue Watching. */
    fun switchProfile(id: String) {
        if (id == Profiles.current(this)!!.id && prefs != null) {
            refreshAvatar()
            return
        }
        Profiles.setCurrent(this, id)
        prefs = Profiles.homePrefs(this)
        refreshAvatar()
        folderMode = false
        moveIndex = -1
        val mode = prefs!!.getString("shelf_mode", "suggest")
        shelfMode = mode
        styleTabs()
        heroItems = ArrayList<Suggestions.Item?>()
        heroIndex = 0
        heroVersion = -1
        heroFront!!.setImageDrawable(null)
        heroBack!!.setImageDrawable(null)

        val scenesMode = Scenes.isScenesLook(this) && sceneHome != null
        if (scenesMode) {
            loadApps()
            shelfEntry = null
            if (glassBg == null || glassBg!!.isRecycled()) {
                val curSceneBg = sceneHome!!.sceneView!!.currentBgBitmap
                if (curSceneBg != null && !curSceneBg.isRecycled()) {
                    glassBg = Ui.glassBackdrop(curSceneBg, 192, 108)
                }
            }
            sceneHome!!.refreshWhoBar()
            sceneHome!!.refreshKeepWatching()
            sceneHome!!.rebuildDock()
            LiquidGlass.clearBakedCaches()
            invalidateGlass()
            sceneHome!!.focusDock(0)
        } else {
            wallStyle = prefs!!.getString("wallpaper", "aurora")
            setWallpaper(wallStyle)
            setHeroShown(false)
            loadApps()
            buildGrid()
            shelfEntry = null
            focusIndex(0)
            loadHero()
        }
    }

    /**
     * tvOS-style context menu: a dark Liquid Glass panel beside the focused card, title on top,
     * rows below; the focused row becomes a white pill with dark text. Back closes it.
     */
    fun showMenu(
        anchor: View?,
        title: String?,
        labels: List<String?>?,
        actions: List<Runnable?>?,
        destructive: Int,
    ) {
        closeMenu()
        menuReturnFocus = anchor
        stopSway(null)
        menuLayer = FrameLayout(this)
        GlassMenus.actions(
            this,
            menuLayer!!,
            anchor,
            title!!,
            labels.orEmpty().map { it.orEmpty() },
            actions.orEmpty().map { requireNotNull(it) },
            destructive,
        )
    }

    fun closeMenu() {
        if (menuLayer == null) return
        val m = menuLayer
        menuLayer = null
        m!!.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS)
        m.animate()!!.alpha(0f).setDuration(150).withEndAction({ root!!.removeView(m) }).start()
        if (menuReturnFocus != null && menuReturnFocus!!.isAttachedToWindow())
            menuReturnFocus!!.requestFocus()
        menuReturnFocus = null
    }

    fun startSafe(i: Intent) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            toast(I18n.resourceString(this, R.string.message_not_available_on_tv))
        }
    }

    // ---------------------------------------------------------------- move mode

    fun startMove(index: Int) {
        stopSway(null)
        moveIndex = index
        focusIndex(index)
        startWiggle(tiles.get(index))
        toast(I18n.resourceString(this, R.string.message_use_arrows_to_move))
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

    /** Window position of every visible card, keyed by app, for the move animation. */
    fun tilePositions(): Map<String?, IntArray?>? {
        val m = LinkedHashMap<String?, IntArray?>()
        for (i in tiles.indices) {
            val loc = IntArray(2)
            tiles.get(i)!!.getLocationInWindow(loc)
            m.put(shown.get(i)!!.key, loc)
        }
        return m
    }

    /**
     * tvOS-style reflow: after the grid is rebuilt in its new order, every card starts at its old
     * on-screen position and glides to its new slot, so neighbours visibly make room.
     */
    fun slideFrom(before: Map<String?, IntArray?>?) {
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

    fun endMove() {
        stopWiggle()
        moveIndex = -1
    }

    fun startWiggle(v: View?) {
        stopWiggle()
        wiggle = ObjectAnimator.ofFloat<View?>(v, View.ROTATION, -1.5f, 1.5f)
        wiggle!!.setDuration(130)
        wiggle!!.setRepeatCount(ValueAnimator.INFINITE)
        wiggle!!.setRepeatMode(ValueAnimator.REVERSE)
        wiggle!!.start()
    }

    fun stopWiggle() {
        if (wiggle != null) {
            wiggle!!.cancel()
            val t = wiggle!!.getTarget()
            if (t is View) (t as View).setRotation(0f)
            wiggle = null
        }
    }

    // ---------------------------------------------------------------- helpers

    fun text(sp: Float, tf: Typeface?, alpha: Float): TextView? {
        val t = TextView(this)
        Ui.textSize(t, sp)
        t.setTypeface(tf)
        t.setTextColor(Color.WHITE)
        t.setAlpha(alpha)
        t.setShadowLayer(10f, 0f, 2f, -0x67000000)
        return t
    }

    fun match(): FrameLayout.LayoutParams {
        return FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
    }

    /** Design units (1/960 of the screen width), so layout follows the display's resolution. */
    fun dp(v: Float): Int {
        return Math.round(v * unit)
    }

    fun toast(s: String?) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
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
        private fun isModalNavigation(code: Int): Boolean {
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
